package org.fogofwarlabs.sc4j.smogfront.movement;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.collision.CollisionSystem;
import org.fogofwarlabs.sc4j.engine.collision.UnitBlockingEvent;
import org.fogofwarlabs.sc4j.engine.column.BooleanColumn;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitEnteredContainerEvent;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitSpawnedEvent;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitTypeChangedEvent;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.movement.UnitLayerRules;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the units of a game out of each other's way, beside the pushing of the collision system:
 * <ul>
 *     <li>a unit that is sent to a point gets a place of its own near the point ({@link #beginTrip}, {@link #takePlace}): a free place of a
 *     lattice of the unit's size around the point, where no structure stands, no other unit stands or is going to stand, the ground is
 *     passable and reachable, and the box keeps {@value BoxPathfindingSystem#PLACE_ROOM} world units off structures and blocked ground
 *     ({@link BoxPathfindingSystem#hasRoom}). The units of one player that are sent to the same point in the same tick are a group: each takes
 *     the free place nearest to where it stands in the group, with the group drawn together to the room its units need, so that the group
 *     arrives side by side without crossing and comes to rest;</li>
 *     <li>a trip is watched ({@link #checkProgress}): a unit that came no nearer to the next point of its path for {@value #STALL_TICKS} ticks
 *     takes another place or path and passes the units in its way for {@value #PASS_TICKS} ticks, and stops after {@value #REPLAN_LIMIT} such
 *     changes;</li>
 *     <li>a worker that gathers or carries resources passes every unit that is no structure and is passed by it ({@link UnitBlockingEvent});</li>
 *     <li>a unit that stands idle where a structure appears, by construction or by a unit that turns into one, walks off the structure's
 *     ground;</li>
 *     <li>a unit that stands ({@link #isStanding}) is not pushed by other units ({@link ExitCollisionSystem}); a unit that passes the units in
 *     its way passes only units that move;</li>
 *     <li>each tick ({@link #run}), a unit on a trip looks {@value #LOOK_DISTANCE} world units ahead along the way to its next waypoint for a
 *     standing unit in its way that is not of its own group. An idle unit of its owner is asked to step aside: it walks to the free position
 *     nearest to the side of the way it stands on, out of the way, and stays there. The unit on the trip stops {@value #WAIT_DISTANCE} world
 *     units before the standing unit and waits until the way is clear, up to {@value #STEP_WAIT_TICKS} ticks for a unit that steps aside and
 *     {@value #WAIT_TICKS} ticks for any other; it then goes around the standing unit by two points beside it, behind and past it, on the
 *     side the standing unit leaves more room on, and goes on to its place. A trip waits at most {@value #REDIRECT_LIMIT} times;</li>
 *     <li>an idle unit that overlaps another standing unit by more than {@value #STACK_TOLERANCE} world units steps aside to the nearest free
 *     position.</li>
 * </ul>
 * The trip of each unit is kept in columns of the unit pool: the point it was sent to, its place, its progress, its wait or way around a
 * standing unit, and whether it steps aside.
 * <p>
 * Determinism contract: the system draws no random value; it visits units in pool order, finds units in spatial index order and places in a
 * fixed order, and allocates only when its scratch lists grow.
 */
public final class TrafficSystem implements GameSystem, TickPhase {
    /**
     * The key of the traffic system of a game.
     */
    public static final @NotNull SystemKey<TrafficSystem> KEY = SystemKey.of("smogfront.traffic", TrafficSystem.class);

    /**
     * The ticks without progress after which a unit on a trip takes another place or path.
     */
    public static final int STALL_TICKS = 20;
    /**
     * The ticks a unit without progress passes the units in its way.
     */
    public static final int PASS_TICKS = 40;
    /**
     * The changes of place or path after which a unit without progress stops.
     */
    public static final int REPLAN_LIMIT = 2;
    /**
     * The times a unit on a trip leaves its place to a unit that rests there.
     */
    public static final int YIELD_LIMIT = 4;

    /**
     * The places a unit without progress moves its place towards itself.
     */
    public static final int CHANGE_STEPS = 2;

    /**
     * The free space between two neighbouring places of the lattice, in world units.
     */
    public static final int PLACE_GAP = 4;
    /**
     * The rings of the lattice around a point that are searched for a free place.
     */
    public static final int RING_LIMIT = 12;

    /**
     * The gap in world units ahead of a unit on a trip within which it asks a standing unit in its way to step aside.
     */
    public static final int LOOK_DISTANCE = 48;
    /**
     * The gap in world units ahead of a unit on a trip at which it stops for a standing unit in its way.
     */
    public static final int WAIT_DISTANCE = 8;
    /**
     * The ticks a unit on a trip waits for a unit that steps aside before it goes around it.
     */
    public static final int STEP_WAIT_TICKS = 30;
    /**
     * The ticks a unit on a trip waits for a standing unit that does not step aside before it goes around it.
     */
    public static final int WAIT_TICKS = 6;
    /**
     * The times a unit on a trip waits for standing units in its way.
     */
    public static final int REDIRECT_LIMIT = 4;
    /**
     * The overlap in world units of two standing units above which an idle one steps aside.
     */
    public static final int STACK_TOLERANCE = 2;
    /**
     * The ticks between two checks of an idle unit for another standing unit it overlaps.
     */
    public static final int STACK_INTERVAL = 8;

    private static final @NotNull ColumnKey<BooleanColumn> ON_TRIP = ColumnKey.ofBoolean("smogfront.traffic.on-trip", false, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<BooleanColumn> PENDING = ColumnKey.ofBoolean("smogfront.traffic.pending", false, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> BEGIN_TICK = ColumnKey.ofInt("smogfront.traffic.begin-tick", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> GOAL_X = ColumnKey.ofInt("smogfront.traffic.goal-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> GOAL_Y = ColumnKey.ofInt("smogfront.traffic.goal-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> PLACE_X = ColumnKey.ofInt("smogfront.traffic.place-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> PLACE_Y = ColumnKey.ofInt("smogfront.traffic.place-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> PROGRESS_TICK = ColumnKey.ofInt("smogfront.traffic.progress-tick", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> BEST_DISTANCE = ColumnKey.ofInt("smogfront.traffic.best-distance", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> PROGRESS_X = ColumnKey.ofInt("smogfront.traffic.progress-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> PROGRESS_Y = ColumnKey.ofInt("smogfront.traffic.progress-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> REPLAN_COUNT = ColumnKey.ofInt("smogfront.traffic.replan-count", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> YIELD_COUNT = ColumnKey.ofInt("smogfront.traffic.yield-count", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> PASS_UNTIL = ColumnKey.ofInt("smogfront.traffic.pass-until", 0, ColumnReset.ON_ALLOCATE);

    private static final @NotNull ColumnKey<IntColumn> REDIRECT = ColumnKey.ofInt("smogfront.traffic.redirect", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> REDIRECT_COUNT = ColumnKey.ofInt("smogfront.traffic.redirect-count", 0,
                                                                                        ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> REDIRECT_UNTIL = ColumnKey.ofInt("smogfront.traffic.redirect-until", 0,
                                                                                        ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> REDIRECT_X = ColumnKey.ofInt("smogfront.traffic.redirect-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> REDIRECT_Y = ColumnKey.ofInt("smogfront.traffic.redirect-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> AHEAD_X = ColumnKey.ofInt("smogfront.traffic.ahead-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> AHEAD_Y = ColumnKey.ofInt("smogfront.traffic.ahead-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> DETOUR_X = ColumnKey.ofInt("smogfront.traffic.detour-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> DETOUR_Y = ColumnKey.ofInt("smogfront.traffic.detour-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<BooleanColumn> STEP = ColumnKey.ofBoolean("smogfront.traffic.step", false, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> STEP_TICK = ColumnKey.ofInt("smogfront.traffic.step-tick", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> STEP_X = ColumnKey.ofInt("smogfront.traffic.step-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> STEP_Y = ColumnKey.ofInt("smogfront.traffic.step-y", 0, ColumnReset.ON_ALLOCATE);

    private static final int NOT_REDIRECTED = 0;
    private static final int WAITING = 1;
    private static final int FIRST_LEG = 2;
    private static final int SECOND_LEG = 3;

    private static final int CLEAR_DISTANCE = 2 * WAIT_DISTANCE;
    private static final int DETOUR_GAP = 6;
    private static final int DETOUR_ARRIVAL = 8;
    private static final int DETOUR_TICKS = 60;
    private static final int STEP_GAP = 6;
    private static final int STEP_TRIES = 4;
    private static final int STEP_START_TICKS = 3;
    private static final int NO_PROGRESS_POINT = Integer.MIN_VALUE;

    private static final int PROGRESS_STEP = 4;
    private static final int SCALE_ONE = 1024;
    private static final int ROOM_NUMERATOR = 3;
    private static final int ROOM_DENOMINATOR = 4;
    private static final int BOX_VALUES = 4;
    private static final int FIRST_CAPACITY = 64;
    private static final int HALF = 2;
    private static final int SIDES = 2;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The traffic system is not attached.");
        }

        return value;
    }

    private final @NotNull OrderType moveOrder;
    private final @NotNull OrderType gatherOrder;
    private final @NotNull OrderType returnOrder;

    private final @NotNull MutablePoint scratchPoint;
    private final @NotNull MutableOrderTarget scratchTarget;
    private final @NotNull UnitFilter wayFilter;
    private final @NotNull UnitList found;

    private @Nullable Unit searchedUnit;
    private @Nullable Unit blocker;
    private long wayX;
    private long wayY;
    private long wayLength;
    private long blockerAlong;
    private long blockerSide;
    private long blockerGap;

    private @Nullable Game game;

    private @Nullable UnitLayerRules layerRules;
    private @Nullable TypeTable<UnitType> unitTable;

    private @Nullable BooleanColumn onTrip;
    private @Nullable BooleanColumn pending;
    private @Nullable IntColumn beginTicks;
    private @Nullable IntColumn goalX;
    private @Nullable IntColumn goalY;
    private @Nullable IntColumn placeX;
    private @Nullable IntColumn placeY;
    private @Nullable IntColumn progressTicks;
    private @Nullable IntColumn bestDistances;
    private @Nullable IntColumn progressX;
    private @Nullable IntColumn progressY;
    private @Nullable IntColumn replanCounts;
    private @Nullable IntColumn yieldCounts;
    private @Nullable IntColumn passUntil;

    private @Nullable IntColumn redirects;
    private @Nullable IntColumn redirectCounts;
    private @Nullable IntColumn redirectUntil;
    private @Nullable IntColumn redirectX;
    private @Nullable IntColumn redirectY;
    private @Nullable IntColumn aheadX;
    private @Nullable IntColumn aheadY;
    private @Nullable IntColumn detourX;
    private @Nullable IntColumn detourY;
    private @Nullable BooleanColumn steps;
    private @Nullable IntColumn stepTicks;
    private @Nullable IntColumn stepX;
    private @Nullable IntColumn stepY;

    private int @NotNull [] claims;
    private int claimCount;

    /**
     * Creates a {@link TrafficSystem} instance.
     *
     * @param moveOrder   the order that sends a unit off the ground of a new structure
     * @param gatherOrder the order of a worker that gathers
     * @param returnOrder the order of a worker that carries resources to a drop-off
     */
    public TrafficSystem(@NotNull OrderType moveOrder, @NotNull OrderType gatherOrder, @NotNull OrderType returnOrder) {
        this.moveOrder   = moveOrder;
        this.gatherOrder = gatherOrder;
        this.returnOrder = returnOrder;

        this.scratchPoint  = new MutablePoint();
        this.scratchTarget = new MutableOrderTarget();
        this.wayFilter     = this::isWayBlocker;
        this.found         = new UnitList(FIRST_CAPACITY);

        this.searchedUnit = null;
        this.blocker      = null;
        this.wayX         = 0;
        this.wayY         = 0;
        this.wayLength    = 0;
        this.blockerAlong = 0;
        this.blockerSide  = 0;
        this.blockerGap   = 0;

        this.game = null;

        this.layerRules = null;
        this.unitTable  = null;

        this.onTrip        = null;
        this.pending       = null;
        this.beginTicks    = null;
        this.goalX         = null;
        this.goalY         = null;
        this.placeX        = null;
        this.placeY        = null;
        this.progressTicks = null;
        this.bestDistances = null;
        this.progressX     = null;
        this.progressY     = null;
        this.replanCounts  = null;
        this.yieldCounts   = null;
        this.passUntil     = null;

        this.redirects      = null;
        this.redirectCounts = null;
        this.redirectUntil  = null;
        this.redirectX      = null;
        this.redirectY      = null;
        this.aheadX         = null;
        this.aheadY         = null;
        this.detourX        = null;
        this.detourY        = null;
        this.steps          = null;
        this.stepTicks      = null;
        this.stepX          = null;
        this.stepY          = null;

        this.claims     = new int[FIRST_CAPACITY * BOX_VALUES];
        this.claimCount = 0;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the trip of each unit: the point it was sent to, its place, its progress, its wait or way around a standing unit, and whether
     * it steps aside.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, ON_TRIP);
        registrar.addColumn(Unit.KIND, PENDING);
        registrar.addColumn(Unit.KIND, BEGIN_TICK);
        registrar.addColumn(Unit.KIND, GOAL_X);
        registrar.addColumn(Unit.KIND, GOAL_Y);
        registrar.addColumn(Unit.KIND, PLACE_X);
        registrar.addColumn(Unit.KIND, PLACE_Y);
        registrar.addColumn(Unit.KIND, PROGRESS_TICK);
        registrar.addColumn(Unit.KIND, BEST_DISTANCE);
        registrar.addColumn(Unit.KIND, PROGRESS_X);
        registrar.addColumn(Unit.KIND, PROGRESS_Y);
        registrar.addColumn(Unit.KIND, REPLAN_COUNT);
        registrar.addColumn(Unit.KIND, YIELD_COUNT);
        registrar.addColumn(Unit.KIND, PASS_UNTIL);

        registrar.addColumn(Unit.KIND, REDIRECT);
        registrar.addColumn(Unit.KIND, REDIRECT_COUNT);
        registrar.addColumn(Unit.KIND, REDIRECT_UNTIL);
        registrar.addColumn(Unit.KIND, REDIRECT_X);
        registrar.addColumn(Unit.KIND, REDIRECT_Y);
        registrar.addColumn(Unit.KIND, AHEAD_X);
        registrar.addColumn(Unit.KIND, AHEAD_Y);
        registrar.addColumn(Unit.KIND, DETOUR_X);
        registrar.addColumn(Unit.KIND, DETOUR_Y);
        registrar.addColumn(Unit.KIND, STEP);
        registrar.addColumn(Unit.KIND, STEP_TICK);
        registrar.addColumn(Unit.KIND, STEP_X);
        registrar.addColumn(Unit.KIND, STEP_Y);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        this.game = game;

        this.layerRules = new UnitLayerRules(game.getContent());
        this.unitTable  = game.getContent().getTable(UnitType.KIND);

        this.onTrip        = pool.getColumn(ON_TRIP);
        this.pending       = pool.getColumn(PENDING);
        this.beginTicks    = pool.getColumn(BEGIN_TICK);
        this.goalX         = pool.getColumn(GOAL_X);
        this.goalY         = pool.getColumn(GOAL_Y);
        this.placeX        = pool.getColumn(PLACE_X);
        this.placeY        = pool.getColumn(PLACE_Y);
        this.progressTicks = pool.getColumn(PROGRESS_TICK);
        this.bestDistances = pool.getColumn(BEST_DISTANCE);
        this.progressX     = pool.getColumn(PROGRESS_X);
        this.progressY     = pool.getColumn(PROGRESS_Y);
        this.replanCounts  = pool.getColumn(REPLAN_COUNT);
        this.yieldCounts   = pool.getColumn(YIELD_COUNT);
        this.passUntil     = pool.getColumn(PASS_UNTIL);

        this.redirects      = pool.getColumn(REDIRECT);
        this.redirectCounts = pool.getColumn(REDIRECT_COUNT);
        this.redirectUntil  = pool.getColumn(REDIRECT_UNTIL);
        this.redirectX      = pool.getColumn(REDIRECT_X);
        this.redirectY      = pool.getColumn(REDIRECT_Y);
        this.aheadX         = pool.getColumn(AHEAD_X);
        this.aheadY         = pool.getColumn(AHEAD_Y);
        this.detourX        = pool.getColumn(DETOUR_X);
        this.detourY        = pool.getColumn(DETOUR_Y);
        this.steps          = pool.getColumn(STEP);
        this.stepTicks      = pool.getColumn(STEP_TICK);
        this.stepX          = pool.getColumn(STEP_X);
        this.stepY          = pool.getColumn(STEP_Y);

        game.getEvents().addListener(UnitSpawnedEvent.TYPE, event -> this.clearGround(event.getUnit()));
        game.getEvents().addListener(UnitTypeChangedEvent.TYPE, event -> this.clearGround(event.getUnit()));
        game.getEvents().addListener(UnitBlockingEvent.TYPE, this::onUnitBlocking);
        game.getEvents().addListener(UnitEnteredContainerEvent.TYPE, event -> this.endTrip(event.getUnit()));
    }


    /**
     * Checks whether a unit is a structure.
     *
     * @param unit the unit
     * @return {@code true} if the type of the unit has the structure tag, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isStructure(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null && requireAttached(this.unitTable).has(UnitProperties.TAGS, type, UnitTag.STRUCTURE);
    }

    /**
     * Checks whether a unit is a worker that gathers or carries resources to a drop-off.
     *
     * @param unit the unit
     * @return {@code true} if the current order of the unit is the gather order or the return order, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isHauling(@NotNull Unit unit) {
        OrderType order = requireAttached(this.game).getSystem(OrderSystem.KEY).findOrderType(unit);

        return order != null && (order == this.gatherOrder || order == this.returnOrder);
    }

    /**
     * Checks whether a unit stands: a unit in the game with collision that is no structure, does not gather or carry resources, does not wait
     * on its trip for a standing unit in its way ({@link #isRedirected}), and cannot move or stands at its destination.
     *
     * @param unit the unit
     * @return {@code true} if the unit stands, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isStanding(@NotNull Unit unit) {
        Game attachedGame = requireAttached(this.game);
        UnitType type = unit.findType();

        if (type == null || !unit.isInGame() || !attachedGame.getUnitBounds().isPlaced(unit) ||
            !requireAttached(this.layerRules).hasCollision(type) || this.isStructure(unit) || this.isHauling(unit) || this.isRedirected(unit)) {
            return false;
        }

        MovementSystem movement = attachedGame.getSystem(MovementSystem.KEY);

        return movement.requireMotionState().getTopSpeed(unit) == 0 || movement.isAtDestination(unit);
    }

    /**
     * Checks whether a unit on a trip waits for a standing unit in its way or goes around it, so that its destination is not its place.
     *
     * @param unit the unit
     * @return {@code true} if the unit waits or goes around, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isRedirected(@NotNull Unit unit) {
        return requireAttached(this.redirects).get(unit.getIndex()) != NOT_REDIRECTED;
    }

    /**
     * Checks whether a unit was asked to step aside to a position and has not started its trip there yet.
     *
     * @param unit the unit
     * @param x    the x coordinate of the position
     * @param y    the y coordinate of the position
     * @return {@code true} if the unit was asked to step aside to the position, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isStepRequested(@NotNull Unit unit, int x, int y) {
        int index = unit.getIndex();

        return requireAttached(this.steps).get(index) && !requireAttached(this.onTrip).get(index) && requireAttached(this.stepX).get(index) == x &&
               requireAttached(this.stepY).get(index) == y;
    }

    /**
     * Checks whether a unit passes the units in its way because it made no progress on its trip.
     *
     * @param unit the unit
     * @return {@code true} if the unit is on a trip and the time it passes other units runs, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isPassing(@NotNull Unit unit) {
        int index = unit.getIndex();

        return requireAttached(this.onTrip).get(index) && requireAttached(this.game).getTick() < requireAttached(this.passUntil).get(index);
    }

    /**
     * Checks whether a unit started a trip and has not taken its place yet.
     *
     * @param unit the unit
     * @return {@code true} if the unit waits for its place, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isPending(@NotNull Unit unit) {
        return requireAttached(this.pending).get(unit.getIndex());
    }

    /**
     * Returns the number of times a unit on a trip was found without progress.
     *
     * @param unit the unit
     * @return the number of times since the trip began
     * @throws IllegalStateException if the system is not attached
     */
    public int getReplanCount(@NotNull Unit unit) {
        return requireAttached(this.replanCounts).get(unit.getIndex());
    }


    /**
     * Starts the trip of a unit to a point. The unit has no place yet; it takes one when every unit of its group has started its trip
     * ({@link #isPending}, {@link #takePlace}).
     *
     * @param unit the unit
     * @param x    the x coordinate of the point the unit is sent to
     * @param y    the y coordinate of the point the unit is sent to
     * @throws IllegalStateException if the system is not attached
     */
    public void beginTrip(@NotNull Unit unit, int x, int y) {
        int index = unit.getIndex();

        requireAttached(this.onTrip).set(index, false);
        requireAttached(this.pending).set(index, true);
        requireAttached(this.beginTicks).set(index, requireAttached(this.game).getTick());
        requireAttached(this.goalX).set(index, x);
        requireAttached(this.goalY).set(index, y);
        requireAttached(this.replanCounts).set(index, 0);
        requireAttached(this.yieldCounts).set(index, 0);
        requireAttached(this.redirects).set(index, NOT_REDIRECTED);
        requireAttached(this.redirectCounts).set(index, 0);
        requireAttached(this.steps).set(index, false);
    }

    /**
     * Starts the trip of a unit to a place it takes as it is, without a search: the unit claims its collision box at the place.
     *
     * @param unit the unit
     * @param x    the x coordinate of the place
     * @param y    the y coordinate of the place
     * @throws IllegalStateException if the system is not attached
     */
    public void beginDirectTrip(@NotNull Unit unit, int x, int y) {
        int index = unit.getIndex();

        this.beginTrip(unit, x, y);

        requireAttached(this.pending).set(index, false);
        requireAttached(this.onTrip).set(index, true);
        requireAttached(this.placeX).set(index, x);
        requireAttached(this.placeY).set(index, y);
        requireAttached(this.progressTicks).set(index, requireAttached(this.game).getTick());
        requireAttached(this.bestDistances).set(index, Math.abs(x - unit.getPositionX()) + Math.abs(y - unit.getPositionY()));
        requireAttached(this.progressX).set(index, x);
        requireAttached(this.progressY).set(index, y);
    }

    /**
     * Starts the trip of a unit that steps aside to a position: a trip without a search for a place ({@link #beginDirectTrip}) during which
     * the unit counts as stepping aside.
     *
     * @param unit the unit
     * @param x    the x coordinate of the position
     * @param y    the y coordinate of the position
     * @throws IllegalStateException if the system is not attached
     */
    public void beginStepAside(@NotNull Unit unit, int x, int y) {
        this.beginDirectTrip(unit, x, y);

        requireAttached(this.steps).set(unit.getIndex(), true);
    }

    /**
     * Gives a unit that started a trip its place near the point it was sent to: the free place nearest to where the unit stands in its
     * group, the units of its owner that started a trip to the same point in the same tick, with the group drawn together around the point.
     *
     * @param unit  the unit
     * @param place receives the place of the unit, or the point itself if the searched rings have no free place
     * @throws IllegalStateException if the system is not attached
     */
    public void takePlace(@NotNull Unit unit, @NotNull MutablePoint place) {
        int index = unit.getIndex();

        this.findGroupPosition(unit, this.scratchPoint);

        requireAttached(this.pending).set(index, false);
        requireAttached(this.onTrip).set(index, false);

        this.takePlace(unit, this.scratchPoint.getX(), this.scratchPoint.getY(), place);
    }

    /**
     * Finds the place of a unit nearest to a wanted position and starts the watch of its progress.
     */
    private void takePlace(@NotNull Unit unit, int wantedX, int wantedY, @NotNull MutablePoint place) {
        int index = unit.getIndex();
        int x = requireAttached(this.goalX).get(index);
        int y = requireAttached(this.goalY).get(index);

        if (!this.findPlace(unit, x, y, wantedX, wantedY, place)) {
            place.set(x, y);
        }

        requireAttached(this.onTrip).set(index, true);
        requireAttached(this.placeX).set(index, place.getX());
        requireAttached(this.placeY).set(index, place.getY());
        requireAttached(this.progressTicks).set(index, requireAttached(this.game).getTick());
        requireAttached(this.bestDistances).set(index, Math.abs(place.getX() - unit.getPositionX()) + Math.abs(place.getY() - unit.getPositionY()));
        requireAttached(this.progressX).set(index, place.getX());
        requireAttached(this.progressY).set(index, place.getY());
    }

    /**
     * Gives a unit that left the way to its place the place again, or the free place nearest to it if another unit claimed it meanwhile.
     *
     * @param unit  the unit
     * @param place receives the place of the unit, or the point it was sent to if the searched rings have no free place
     * @throws IllegalStateException if the system is not attached
     */
    public void retakePlace(@NotNull Unit unit, @NotNull MutablePoint place) {
        int index = unit.getIndex();
        int wantedX = requireAttached(this.placeX).get(index);
        int wantedY = requireAttached(this.placeY).get(index);

        requireAttached(this.onTrip).set(index, false);

        this.takePlace(unit, wantedX, wantedY, place);
    }

    /**
     * Gives a unit on a trip another place near the point it was sent to: the free place nearest to a position up to
     * {@value #CHANGE_STEPS} places from its place towards the unit.
     *
     * @param unit  the unit
     * @param place receives the new place of the unit, or the point it was sent to if the searched rings have no free place
     * @throws IllegalStateException if the system is not attached
     */
    public void changePlace(@NotNull Unit unit, @NotNull MutablePoint place) {
        UnitBounds bounds = requireAttached(this.game).getUnitBounds();
        int index = unit.getIndex();
        int oldX = requireAttached(this.placeX).get(index);
        int oldY = requireAttached(this.placeY).get(index);
        int limitX = CHANGE_STEPS * (bounds.getWidth(unit) + PLACE_GAP);
        int limitY = CHANGE_STEPS * (bounds.getHeight(unit) + PLACE_GAP);
        int wantedX = oldX + Math.max(-limitX, Math.min(limitX, unit.getPositionX() - oldX));
        int wantedY = oldY + Math.max(-limitY, Math.min(limitY, unit.getPositionY() - oldY));

        requireAttached(this.onTrip).set(index, false);

        this.takePlace(unit, wantedX, wantedY, place);
    }

    /**
     * Ends the trip of a unit, which gives its place up.
     *
     * @param unit the unit
     * @throws IllegalStateException if the system is not attached
     */
    public void endTrip(@NotNull Unit unit) {
        int index = unit.getIndex();

        requireAttached(this.pending).set(index, false);
        requireAttached(this.onTrip).set(index, false);
        requireAttached(this.redirects).set(index, NOT_REDIRECTED);
        requireAttached(this.steps).set(index, false);
    }

    /**
     * Checks the progress of a unit on a trip: whether it came nearer to the next point of its path, or to its place if it has no path, or
     * went on to another point of the path within the last {@value #STALL_TICKS} ticks. A unit without progress is reported
     * {@link TripProgress#BLOCKED} up to {@value #REPLAN_LIMIT} times, each of which starts the count of ticks again and lets the unit pass
     * the units in its way for {@value #PASS_TICKS} ticks, and {@link TripProgress#STUCK} after that.
     *
     * @param unit the unit
     * @return the progress of the unit
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull TripProgress checkProgress(@NotNull Unit unit) {
        IntColumn ticks = requireAttached(this.progressTicks);
        IntColumn distances = requireAttached(this.bestDistances);
        IntColumn replans = requireAttached(this.replanCounts);
        IntColumn lastX = requireAttached(this.progressX);
        IntColumn lastY = requireAttached(this.progressY);
        int index = unit.getIndex();
        int tick = requireAttached(this.game).getTick();
        int nextX = requireAttached(this.placeX).get(index);
        int nextY = requireAttached(this.placeY).get(index);

        if (requireAttached(this.game).getSystem(PathfindingSystem.KEY).getWaypoint(unit, this.scratchPoint)) {
            nextX = this.scratchPoint.getX();
            nextY = this.scratchPoint.getY();
        }

        int distance = Math.abs(nextX - unit.getPositionX()) + Math.abs(nextY - unit.getPositionY());
        boolean wentOn = nextX != lastX.get(index) || nextY != lastY.get(index);

        if (wentOn || distance <= distances.get(index) - PROGRESS_STEP) {
            distances.set(index, distance);
            ticks.set(index, tick);
            lastX.set(index, nextX);
            lastY.set(index, nextY);

            return TripProgress.MOVING;
        }

        if (tick - ticks.get(index) <= STALL_TICKS) {
            return TripProgress.MOVING;
        }

        if (replans.get(index) >= REPLAN_LIMIT) {
            return TripProgress.STUCK;
        }

        replans.set(index, replans.get(index) + 1);
        distances.set(index, distance);
        ticks.set(index, tick);
        requireAttached(this.passUntil).set(index, tick + PASS_TICKS);

        return TripProgress.BLOCKED;
    }

    /**
     * Lets a unit on a trip leave its place to a unit that rests there and take the free place nearest to it, up to {@value #YIELD_LIMIT}
     * times a trip.
     *
     * @param unit  the unit
     * @param place receives the new place of the unit if it left its place
     * @return {@code true} if the unit took another place, {@code false} if it left its place as often as it may
     * @throws IllegalStateException if the system is not attached
     */
    public boolean yieldPlace(@NotNull Unit unit, @NotNull MutablePoint place) {
        IntColumn yields = requireAttached(this.yieldCounts);
        int index = unit.getIndex();

        if (yields.get(index) >= YIELD_LIMIT) {
            return false;
        }

        yields.set(index, yields.get(index) + 1);
        this.retakePlace(unit, place);

        return true;
    }

    /**
     * Checks whether another unit rests on the place of a unit on a trip.
     *
     * @param unit the unit
     * @return {@code true} if the collision box of a unit that stands and is on no trip overlaps the place, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isPlaceTaken(@NotNull Unit unit) {
        Game attachedGame = requireAttached(this.game);
        UnitBounds bounds = attachedGame.getUnitBounds();
        MotionState motion = attachedGame.getSystem(MovementSystem.KEY).requireMotionState();
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);
        int changeX = requireAttached(this.placeX).get(unit.getIndex()) - unit.getPositionX();
        int changeY = requireAttached(this.placeY).get(unit.getIndex()) - unit.getPositionY();
        int left = bounds.getLeft(unit) + changeX;
        int top = bounds.getTop(unit) + changeY;
        int right = bounds.getRight(unit) + changeX;
        int bottom = bounds.getBottom(unit) + changeY;

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            if (other == unit || !other.isInWorld() || motion.getCurrentSpeed(other) != 0 || requireAttached(this.onTrip).get(other.getIndex()) ||
                !this.isInWay(unit, other)) {
                continue;
            }

            if (bounds.getLeft(other) <= right && bounds.getRight(other) >= left &&
                bounds.getTop(other) <= bottom && bounds.getBottom(other) >= top) {
                return true;
            }
        }

        return false;
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * In pool order: leads a unit that waits for a standing unit or goes around it on, lets a unit on a trip look ahead for standing units in
     * its way, and sends an idle unit that overlaps another standing unit aside, every {@value #STACK_INTERVAL} ticks.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        OrderSystem orders = game.getSystem(OrderSystem.KEY);
        MovementSystem movement = game.getSystem(MovementSystem.KEY);
        MotionState motion = movement.requireMotionState();
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        BooleanColumn trips = requireAttached(this.onTrip);
        int tick = game.getTick();

        this.found.ensureCapacity(pool.getCapacity());

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();
            int index = unit.getIndex();

            if (type == null || !unit.isInGame()) {
                continue;
            }

            if (requireAttached(this.steps).get(index) && !trips.get(index) && tick - requireAttached(this.stepTicks).get(index) > STEP_START_TICKS) {
                requireAttached(this.steps).set(index, false);
            }

            if (this.isRedirected(unit)) {
                this.followRedirect(game, unit);
            } else if (trips.get(index) && !requireAttached(this.pending).get(index) && !movement.isAtDestination(unit) &&
                       motion.getMovementDestinationX(unit) == requireAttached(this.placeX).get(index) &&
                       motion.getMovementDestinationY(unit) == requireAttached(this.placeY).get(index) &&
                       requireAttached(this.redirectCounts).get(index) < REDIRECT_LIMIT && !requireAttached(this.steps).get(index) &&
                       !this.isPassing(unit) && !this.isHauling(unit)) {
                this.lookAhead(game, unit);
            } else if ((tick + index) % STACK_INTERVAL == 0 && orders.findOrderType(unit) == table.get(UnitProperties.IDLE_ORDER, type) &&
                       motion.getTopSpeed(unit) != 0 && this.isStanding(unit)) {
                this.leaveStack(game, unit);
            }
        }
    }


    /**
     * Answers whether another unit blocks the movement of a unit, also when a place is searched for a unit.
     * <p>
     * A unit passes every unit it does not collide with, such as a unit on another movement layer: a ground unit put down under a flyer stands
     * where it was put. A worker that gathers or carries passes every unit that is no structure, and every unit that is no structure passes
     * it. A unit on a trip that made no progress passes the units that do not stand, and they pass it, for a while ({@link #isPassing}).
     */
    private void onUnitBlocking(@NotNull UnitBlockingEvent event) {
        Unit unit = event.getUnit();
        Unit otherUnit = event.getOtherUnit();

        if (!requireAttached(this.layerRules).isColliding(unit.findType(), otherUnit.findType())) {
            event.setBlocking(false);

            return;
        }

        if (this.isStructure(unit) || this.isStructure(otherUnit)) {
            return;
        }

        if (this.isHauling(unit) || this.isHauling(otherUnit) ||
            this.isPassing(unit) && !this.isStanding(otherUnit) || this.isPassing(otherUnit) && !this.isStanding(unit)) {
            event.setBlocking(false);
        }
    }

    /**
     * Sends every unit that stands idle on the ground of a structure to the nearest free position beside it: a unit that can move, runs the
     * idle order of its type and whose collision box overlaps that of the structure.
     */
    private void clearGround(@NotNull Unit structure) {
        Game attachedGame = this.game;

        if (attachedGame == null || !structure.isInGame() && structure.findType() == null || !this.isStructure(structure)) {
            return;
        }

        UnitBounds bounds = attachedGame.getUnitBounds();
        OrderSystem orders = attachedGame.getSystem(OrderSystem.KEY);
        MotionState motion = attachedGame.getSystem(MovementSystem.KEY).requireMotionState();
        CollisionSystem collision = attachedGame.getSystem(CollisionSystem.KEY);
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);
        int left = bounds.getLeft(structure);
        int top = bounds.getTop(structure);
        int right = bounds.getRight(structure);
        int bottom = bounds.getBottom(structure);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();

            if (unit == structure || type == null || !unit.isInWorld() || this.isStructure(unit) || motion.getTopSpeed(unit) == 0 ||
                orders.findOrderType(unit) != table.get(UnitProperties.IDLE_ORDER, type)) {
                continue;
            }

            if (bounds.getLeft(unit) > right || bounds.getRight(unit) < left || bounds.getTop(unit) > bottom || bounds.getBottom(unit) < top) {
                continue;
            }

            int toLeft = bounds.getRight(unit) - left + 1 + PLACE_GAP;
            int toRight = right - bounds.getLeft(unit) + 1 + PLACE_GAP;
            int toTop = bounds.getBottom(unit) - top + 1 + PLACE_GAP;
            int toBottom = bottom - bounds.getTop(unit) + 1 + PLACE_GAP;
            int nearest = Math.min(Math.min(toLeft, toRight), Math.min(toTop, toBottom));
            int x = unit.getPositionX() + (nearest == toLeft ? -toLeft : nearest == toRight ? toRight : 0);
            int y = unit.getPositionY() + (nearest == toLeft || nearest == toRight ? 0 : nearest == toTop ? -toTop : toBottom);

            if (collision.findFreePosition(unit, x, y, this.scratchPoint)) {
                orders.assignOrder(unit, this.moveOrder, this.scratchTarget.setPoint(this.scratchPoint.getX(), this.scratchPoint.getY()));
            }
        }
    }

    /**
     * Lets a unit on a trip look ahead along the way to its next waypoint: the nearest standing unit in its way that is an idle unit of its
     * owner is asked to step aside, and the unit waits when that standing unit is {@value #WAIT_DISTANCE} world units ahead or nearer.
     */
    private void lookAhead(@NotNull Game game, @NotNull Unit unit) {
        int index = unit.getIndex();
        int headX = requireAttached(this.placeX).get(index);
        int headY = requireAttached(this.placeY).get(index);

        if (game.getSystem(PathfindingSystem.KEY).getWaypoint(unit, this.scratchPoint)) {
            headX = this.scratchPoint.getX();
            headY = this.scratchPoint.getY();
        }

        Unit standing = this.findWayBlocker(game, unit, headX, headY, LOOK_DISTANCE);

        if (standing == null) {
            return;
        }

        boolean stepping = requireAttached(this.steps).get(standing.getIndex());

        if (!stepping && this.canStepAside(game, unit, standing, headX, headY)) {
            stepping = this.requestStepAside(game, unit, standing);
        }

        if (this.blockerGap <= WAIT_DISTANCE) {
            this.startWait(game, unit, headX, headY, stepping ? STEP_WAIT_TICKS : WAIT_TICKS);
        }
    }

    /**
     * Leads a unit that waits for a standing unit or goes around it on: a waiting unit goes on when its way is clear and goes around the
     * standing unit when its wait is over; a unit that goes around heads for its second point, then for its place, when it reached the point
     * before or its time for the point is over. The lead ends for a unit whose destination another rule changed; a waiting unit
     * that was pushed waits where it stands.
     */
    private void followRedirect(@NotNull Game game, @NotNull Unit unit) {
        MovementSystem movement = game.getSystem(MovementSystem.KEY);
        MotionState motion = movement.requireMotionState();
        IntColumn stages = requireAttached(this.redirects);
        IntColumn untilTicks = requireAttached(this.redirectUntil);
        IntColumn pointsX = requireAttached(this.redirectX);
        IntColumn pointsY = requireAttached(this.redirectY);
        int index = unit.getIndex();
        int tick = game.getTick();
        int destinationX = motion.getMovementDestinationX(unit);
        int destinationY = motion.getMovementDestinationY(unit);
        boolean moved = destinationX != pointsX.get(index) || destinationY != pointsY.get(index);

        if (moved && stages.get(index) == WAITING && movement.isAtDestination(unit)) {
            pointsX.set(index, destinationX);
            pointsY.set(index, destinationY);
        } else if (moved || !requireAttached(this.onTrip).get(index)) {
            stages.set(index, NOT_REDIRECTED);

            return;
        }

        if (stages.get(index) == WAITING) {
            int headX = requireAttached(this.aheadX).get(index);
            int headY = requireAttached(this.aheadY).get(index);
            Unit standing = this.findWayBlocker(game, unit, headX, headY, CLEAR_DISTANCE);

            if (standing == null) {
                this.resume(game, unit);
            } else if (!requireAttached(this.steps).get(standing.getIndex()) && this.canStepAside(game, unit, standing, headX, headY) &&
                       this.requestStepAside(game, unit, standing)) {
                untilTicks.set(index, Math.max(untilTicks.get(index), tick + STEP_WAIT_TICKS));
            } else if (tick >= untilTicks.get(index) && !this.startDetour(game, unit, standing)) {
                this.resume(game, unit);
            }

            return;
        }

        boolean arrived = Math.abs(unit.getPositionX() - pointsX.get(index)) <= DETOUR_ARRIVAL &&
                          Math.abs(unit.getPositionY() - pointsY.get(index)) <= DETOUR_ARRIVAL || movement.isAtDestination(unit);

        if (!arrived && tick < untilTicks.get(index)) {
            return;
        }

        if (stages.get(index) == FIRST_LEG) {
            int x = requireAttached(this.detourX).get(index);
            int y = requireAttached(this.detourY).get(index);

            stages.set(index, SECOND_LEG);
            untilTicks.set(index, tick + DETOUR_TICKS);
            pointsX.set(index, x);
            pointsY.set(index, y);
            movement.setDestination(unit, x, y);
        } else {
            this.resume(game, unit);
        }
    }

    /**
     * Stops a unit on a trip to wait for a standing unit in its way: its destination becomes its position.
     */
    private void startWait(@NotNull Game game, @NotNull Unit unit, int headX, int headY, int ticks) {
        int index = unit.getIndex();

        game.getSystem(MovementSystem.KEY).setDestination(unit, unit.getPositionX(), unit.getPositionY());

        requireAttached(this.redirects).set(index, WAITING);
        requireAttached(this.redirectCounts).set(index, requireAttached(this.redirectCounts).get(index) + 1);
        requireAttached(this.redirectUntil).set(index, game.getTick() + ticks);
        requireAttached(this.redirectX).set(index, unit.getPositionX());
        requireAttached(this.redirectY).set(index, unit.getPositionY());
        requireAttached(this.aheadX).set(index, headX);
        requireAttached(this.aheadY).set(index, headY);
    }

    /**
     * Sends a waiting unit around the standing unit found last in its way: to a point beside the standing unit and behind it, then to a point
     * beside it and past it, on the side away from the standing unit's middle, or on the other side if the first has no room.
     *
     * @return {@code true} if the unit goes around, {@code false} if neither side has room for its collision box
     */
    private boolean startDetour(@NotNull Game game, @NotNull Unit unit, @NotNull Unit standing) {
        UnitBounds bounds = game.getUnitBounds();
        long unitAlong = this.findHalfAlong(bounds, unit);
        long standingAlong = this.findHalfAlong(bounds, standing);
        long across = this.findHalfAcross(bounds, unit) + this.findHalfAcross(bounds, standing) + DETOUR_GAP;
        long behind = Math.max(0, this.blockerAlong - standingAlong - unitAlong - DETOUR_GAP);
        long past = this.blockerAlong + standingAlong + unitAlong + DETOUR_GAP;
        int firstSide = this.blockerSide > 0 || this.blockerSide == 0 && unit.getIndex() > standing.getIndex() ? -1 : 1;
        int index = unit.getIndex();

        for (int attempt = 0; attempt < SIDES; attempt++) {
            long side = this.blockerSide + (attempt == 0 ? firstSide : -firstSide) * across;
            int firstX = this.findWayX(unit, behind, side);
            int firstY = this.findWayY(unit, behind, side);
            int secondX = this.findWayX(unit, past, side);
            int secondY = this.findWayY(unit, past, side);
            int middleX = (firstX + secondX) / HALF;
            int middleY = (firstY + secondY) / HALF;

            if (!this.isSpaceFree(game, unit, firstX, firstY) || !this.isSpaceFree(game, unit, middleX, middleY) ||
                !this.isSpaceFree(game, unit, secondX, secondY)) {
                continue;
            }

            requireAttached(this.redirects).set(index, FIRST_LEG);
            requireAttached(this.redirectUntil).set(index, game.getTick() + DETOUR_TICKS);
            requireAttached(this.redirectX).set(index, firstX);
            requireAttached(this.redirectY).set(index, firstY);
            requireAttached(this.detourX).set(index, secondX);
            requireAttached(this.detourY).set(index, secondY);
            game.getSystem(MovementSystem.KEY).setDestination(unit, firstX, firstY);

            return true;
        }

        return false;
    }

    /**
     * Sends a unit that waited or went around a standing unit on to its place, with the watch of its progress started again.
     */
    private void resume(@NotNull Game game, @NotNull Unit unit) {
        int index = unit.getIndex();

        requireAttached(this.redirects).set(index, NOT_REDIRECTED);
        requireAttached(this.progressTicks).set(index, game.getTick());
        requireAttached(this.progressX).set(index, NO_PROGRESS_POINT);
        requireAttached(this.progressY).set(index, NO_PROGRESS_POINT);
        game.getSystem(MovementSystem.KEY).setDestination(unit, requireAttached(this.placeX).get(index), requireAttached(this.placeY).get(index));
    }

    /**
     * Checks whether a standing unit, the one found last in the way of a unit on a trip towards a point, steps aside for the unit: it has the
     * same owner, runs the idle order of its type and can move, and the unit passes it or stops on it: the point is a waypoint before the
     * unit's place, the place lies beyond the standing unit by at least the length of the unit's box, or the unit's box at its place meets
     * the standing unit.
     */
    private boolean canStepAside(@NotNull Game game, @NotNull Unit unit, @NotNull Unit standing, int headX, int headY) {
        UnitBounds bounds = game.getUnitBounds();
        UnitType type = standing.findType();
        int index = unit.getIndex();
        int shiftX = requireAttached(this.placeX).get(index) - unit.getPositionX();
        int shiftY = requireAttached(this.placeY).get(index) - unit.getPositionY();
        boolean waypoint = headX != shiftX + unit.getPositionX() || headY != shiftY + unit.getPositionY();
        long passed = this.findHalfAlong(bounds, standing) + HALF * this.findHalfAlong(bounds, unit) + DETOUR_GAP;
        boolean beyond = this.wayLength - this.blockerAlong >= passed;
        boolean onPlace = bounds.getLeft(unit) + shiftX <= bounds.getRight(standing) && bounds.getRight(unit) + shiftX >= bounds.getLeft(standing) &&
                          bounds.getTop(unit) + shiftY <= bounds.getBottom(standing) && bounds.getBottom(unit) + shiftY >= bounds.getTop(standing);

        if (type == null || !waypoint && !beyond && !onPlace || standing.findOwner() != unit.findOwner()) {
            return false;
        }

        return game.getSystem(MovementSystem.KEY).requireMotionState().getTopSpeed(standing) != 0 &&
               game.getSystem(OrderSystem.KEY).findOrderType(standing) == requireAttached(this.unitTable).get(UnitProperties.IDLE_ORDER, type);
    }

    /**
     * Asks the standing unit found last in the way of a unit on a trip to step aside: it walks straight across the way, on the side it stands
     * on or else on the other side, to the first of {@value #STEP_TRIES} positions out of the way, each {@value #STEP_GAP} world units
     * farther than the last, where its box is free ({@link #isSpaceFree}) and the line there is clear for its box
     * ({@link BoxPathfindingSystem#isClear}).
     *
     * @return {@code true} if the standing unit steps aside, {@code false} if no such position was found
     */
    private boolean requestStepAside(@NotNull Game game, @NotNull Unit unit, @NotNull Unit standing) {
        UnitBounds bounds = game.getUnitBounds();
        PathfindingSystem pathfinding = game.getSystem(PathfindingSystem.KEY);
        long across = this.findHalfAcross(bounds, unit) + this.findHalfAcross(bounds, standing) + STEP_GAP;
        int firstSide = this.blockerSide > 0 || this.blockerSide == 0 && standing.getIndex() > unit.getIndex() ? 1 : -1;
        int fromX = standing.getPositionX();
        int fromY = standing.getPositionY();

        for (int attempt = 0; attempt < SIDES * STEP_TRIES; attempt++) {
            int side = attempt < STEP_TRIES ? firstSide : -firstSide;
            long shift = side * (across + (long) (attempt % STEP_TRIES) * STEP_GAP) - this.blockerSide;
            int x = (int) (fromX - this.wayY * shift / this.wayLength);
            int y = (int) (fromY + this.wayX * shift / this.wayLength);

            if (pathfinding.isClear(standing, fromX, fromY, x, y) && this.isSpaceFree(game, standing, x, y)) {
                this.sendAside(game, standing, x, y);

                return true;
            }
        }

        return false;
    }

    /**
     * Sends an idle unit that overlaps another standing unit to the nearest free position: a unit that overlaps one that does not run its
     * idle order, or one that comes earlier in pool order.
     */
    private void leaveStack(@NotNull Game game, @NotNull Unit unit) {
        UnitBounds bounds = game.getUnitBounds();

        this.searchedUnit = unit;

        try {
            game.getSystem(SpatialIndex.KEY).findInRectangle(bounds.getLeft(unit), bounds.getTop(unit),
                                                             bounds.getRight(unit), bounds.getBottom(unit),
                                                             this::isStackedOn, this.found);
        } finally {
            this.searchedUnit = null;
        }

        if (this.found.isEmpty() || !game.getSystem(CollisionSystem.KEY).findFreePosition(unit, unit.getPositionX(), unit.getPositionY(),
                                                                                          this.scratchPoint)) {
            return;
        }

        if (this.scratchPoint.getX() != unit.getPositionX() || this.scratchPoint.getY() != unit.getPositionY()) {
            this.sendAside(game, unit, this.scratchPoint.getX(), this.scratchPoint.getY());
        }
    }

    /**
     * Gives a unit the move order to a position it steps aside to ({@link #isStepRequested}).
     */
    private void sendAside(@NotNull Game game, @NotNull Unit unit, int x, int y) {
        int index = unit.getIndex();

        requireAttached(this.steps).set(index, true);
        requireAttached(this.stepTicks).set(index, game.getTick());
        requireAttached(this.stepX).set(index, x);
        requireAttached(this.stepY).set(index, y);
        game.getSystem(OrderSystem.KEY).assignOrder(unit, this.moveOrder, this.scratchTarget.setPoint(x, y));
    }

    /**
     * Finds the nearest unit in the way of a unit towards a point: a standing unit or one that steps aside, not of the unit's group, that the
     * unit's collision box, moved straight towards the point, meets within the reach and before the point; a unit the box meets where it
     * stands does not count. Keeps the way, the found unit, how far ahead its middle lies, how far to the side and the distance the box moves
     * until it meets the unit for the steps that follow.
     *
     * @return the unit in the way, or {@code null} for none
     */
    private @Nullable Unit findWayBlocker(@NotNull Game game, @NotNull Unit unit, int headX, int headY, int reach) {
        UnitBounds bounds = game.getUnitBounds();
        long changeX = headX - unit.getPositionX();
        long changeY = headY - unit.getPositionY();
        long length = DistanceUtils.sqrt(changeX * changeX + changeY * changeY);

        this.blocker = null;

        if (length == 0) {
            return null;
        }

        this.wayX      = changeX;
        this.wayY      = changeY;
        this.wayLength = length;

        int margin = reach + Math.max(bounds.getWidth(unit), bounds.getHeight(unit));
        int left = bounds.getLeft(unit) - margin;
        int top = bounds.getTop(unit) - margin;
        int right = bounds.getRight(unit) + margin;
        int bottom = bounds.getBottom(unit) + margin;

        this.searchedUnit = unit;

        try {
            game.getSystem(SpatialIndex.KEY).findInRectangle(left, top, right, bottom, this.wayFilter, this.found);
        } finally {
            this.searchedUnit = null;
        }

        for (int position = 0; position < this.found.size(); position++) {
            Unit other = this.found.get(position);
            long entryX = this.findEntry(bounds.getLeft(unit), bounds.getRight(unit), bounds.getLeft(other), bounds.getRight(other), changeX);
            long entryY = this.findEntry(bounds.getTop(unit), bounds.getBottom(unit), bounds.getTop(other), bounds.getBottom(other), changeY);
            long exitX = this.findExit(bounds.getLeft(unit), bounds.getRight(unit), bounds.getLeft(other), bounds.getRight(other), changeX);
            long exitY = this.findExit(bounds.getTop(unit), bounds.getBottom(unit), bounds.getTop(other), bounds.getBottom(other), changeY);
            long entry = Math.max(entryX, entryY);
            long gap = entry * length / SCALE_ONE;

            if (entry <= 0 || entry > Math.min(exitX, exitY) || entry > SCALE_ONE || gap > reach) {
                continue;
            }

            if (this.blocker == null || gap < this.blockerGap) {
                long relativeX = bounds.getCenterX(other) - bounds.getCenterX(unit);
                long relativeY = bounds.getCenterY(other) - bounds.getCenterY(unit);

                this.blocker      = other;
                this.blockerAlong = (relativeX * changeX + relativeY * changeY) / length;
                this.blockerSide  = (relativeY * changeX - relativeX * changeY) / length;
                this.blockerGap   = gap;
            }
        }

        return this.blocker;
    }

    /**
     * Returns the share of a move, in parts of {@value #SCALE_ONE}, after which an interval moved along one axis first overlaps another one:
     * {@link Long#MIN_VALUE} if the intervals overlap all along a move without change on the axis, {@link Long#MAX_VALUE} if they never do.
     */
    private long findEntry(int first, int last, int otherFirst, int otherLast, long change) {
        if (change == 0) {
            return first <= otherLast && last >= otherFirst ? Long.MIN_VALUE : Long.MAX_VALUE;
        }

        long distance = change > 0 ? otherFirst - last : first - otherLast;

        return Math.floorDiv(distance * SCALE_ONE + Math.abs(change) - 1, Math.abs(change));
    }

    /**
     * Returns the share of a move, in parts of {@value #SCALE_ONE}, up to which an interval moved along one axis still overlaps another one:
     * {@link Long#MAX_VALUE} for a move without change on the axis.
     */
    private long findExit(int first, int last, int otherFirst, int otherLast, long change) {
        if (change == 0) {
            return Long.MAX_VALUE;
        }

        long distance = change > 0 ? otherLast - first : last - otherFirst;

        return Math.floorDiv(distance * SCALE_ONE, Math.abs(change));
    }

    /**
     * Checks whether another unit can block the way of the searched unit: it stands or steps aside, collides with the searched unit, is not
     * passed by it and is not of its group.
     */
    private boolean isWayBlocker(@NotNull Unit other) {
        Unit unit = this.searchedUnit;
        Game attachedGame = requireAttached(this.game);

        return unit != null && other != unit && (this.isStanding(other) || requireAttached(this.steps).get(other.getIndex())) &&
               requireAttached(this.layerRules).isColliding(unit.findType(), other.findType()) && !this.isGroupMate(unit, other) &&
               attachedGame.getSystem(CollisionSystem.KEY).isBlocking(unit, other);
    }

    /**
     * Checks whether another standing unit lies under the searched idle unit, overlapping it by more than {@value #STACK_TOLERANCE} world
     * units on both axes, and makes the searched unit the one to leave: the other does not run its idle order or comes earlier in pool order.
     */
    private boolean isStackedOn(@NotNull Unit other) {
        Unit unit = this.searchedUnit;
        Game attachedGame = requireAttached(this.game);
        UnitType type = other.findType();

        if (unit == null || other == unit || type == null || !this.isStanding(other) ||
            !requireAttached(this.layerRules).isColliding(unit.findType(), type) ||
            !attachedGame.getSystem(CollisionSystem.KEY).isBlocking(unit, other)) {
            return false;
        }

        UnitBounds bounds = attachedGame.getUnitBounds();
        int overlapX = Math.min(bounds.getRight(unit), bounds.getRight(other)) - Math.max(bounds.getLeft(unit), bounds.getLeft(other)) + 1;
        int overlapY = Math.min(bounds.getBottom(unit), bounds.getBottom(other)) - Math.max(bounds.getTop(unit), bounds.getTop(other)) + 1;
        OrderType idleOrder = requireAttached(this.unitTable).get(UnitProperties.IDLE_ORDER, type);
        boolean otherIdle = attachedGame.getSystem(OrderSystem.KEY).findOrderType(other) == idleOrder;

        return overlapX > STACK_TOLERANCE && overlapY > STACK_TOLERANCE && (!otherIdle || other.getIndex() < unit.getIndex());
    }

    /**
     * Checks whether the collision box of a unit at a position meets no structure, standing unit or unit that steps aside that blocks it, and
     * lies on ground its movement layer passes.
     */
    private boolean isSpaceFree(@NotNull Game game, @NotNull Unit unit, int x, int y) {
        UnitBounds bounds = game.getUnitBounds();
        int left = bounds.getLeft(unit) + x - unit.getPositionX();
        int top = bounds.getTop(unit) + y - unit.getPositionY();
        int right = bounds.getRight(unit) + x - unit.getPositionX();
        int bottom = bounds.getBottom(unit) + y - unit.getPositionY();

        this.searchedUnit = unit;

        try {
            game.getSystem(SpatialIndex.KEY).findInRectangle(left, top, right, bottom, this::isSpaceBlocker, this.found);
        } finally {
            this.searchedUnit = null;
        }

        return this.found.isEmpty() && this.isPassable(game, unit, left, top, right, bottom);
    }

    private boolean isSpaceBlocker(@NotNull Unit other) {
        Unit unit = this.searchedUnit;
        Game attachedGame = requireAttached(this.game);

        return unit != null && other != unit && requireAttached(this.layerRules).isColliding(unit.findType(), other.findType()) &&
               (this.isStructure(other) || this.isStanding(other) || requireAttached(this.steps).get(other.getIndex())) &&
               attachedGame.getSystem(CollisionSystem.KEY).isBlocking(unit, other);
    }

    /**
     * Checks whether another unit belongs to the group of a unit by its last trip: it has the same owner and began a trip to the same point
     * in the same tick.
     */
    private boolean isGroupMate(@NotNull Unit unit, @NotNull Unit other) {
        int index = unit.getIndex();
        int otherIndex = other.getIndex();

        return other.findOwner() == unit.findOwner() &&
               requireAttached(this.beginTicks).get(otherIndex) == requireAttached(this.beginTicks).get(index) &&
               requireAttached(this.goalX).get(otherIndex) == requireAttached(this.goalX).get(index) &&
               requireAttached(this.goalY).get(otherIndex) == requireAttached(this.goalY).get(index);
    }

    /**
     * Returns half the length of the collision box of a unit across the way found last.
     */
    private long findHalfAcross(@NotNull UnitBounds bounds, @NotNull Unit unit) {
        return (Math.abs(this.wayY) * bounds.getWidth(unit) + Math.abs(this.wayX) * bounds.getHeight(unit)) / (HALF * this.wayLength);
    }

    /**
     * Returns half the length of the collision box of a unit along the way found last.
     */
    private long findHalfAlong(@NotNull UnitBounds bounds, @NotNull Unit unit) {
        return (Math.abs(this.wayX) * bounds.getWidth(unit) + Math.abs(this.wayY) * bounds.getHeight(unit)) / (HALF * this.wayLength);
    }

    /**
     * Returns the x coordinate of the position of a unit whose box middle lies a distance along the way found last and a distance to its
     * side from the middle of the unit's box.
     */
    private int findWayX(@NotNull Unit unit, long along, long side) {
        return (int) (unit.getPositionX() + (this.wayX * along - this.wayY * side) / this.wayLength);
    }

    /**
     * Returns the y coordinate of the position of a unit whose box middle lies a distance along the way found last and a distance to its
     * side from the middle of the unit's box.
     */
    private int findWayY(@NotNull Unit unit, long along, long side) {
        return (int) (unit.getPositionY() + (this.wayY * along + this.wayX * side) / this.wayLength);
    }

    /**
     * Finds the position a unit heads for in its group: the point the group was sent to, moved by the distance of the unit from the middle
     * of the group, with the distances made shorter until the group fits the room its units need around the point.
     */
    private void findGroupPosition(@NotNull Unit unit, @NotNull MutablePoint position) {
        Game attachedGame = requireAttached(this.game);
        UnitBounds bounds = attachedGame.getUnitBounds();
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);
        IntColumn ticks = requireAttached(this.beginTicks);
        IntColumn goalsX = requireAttached(this.goalX);
        IntColumn goalsY = requireAttached(this.goalY);
        int index = unit.getIndex();
        int tick = ticks.get(index);
        int x = goalsX.get(index);
        int y = goalsY.get(index);
        long sumX = 0;
        long sumY = 0;
        long room = 0;
        int count = 0;

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            if (this.isInGroup(unit, other, tick, x, y)) {
                sumX += other.getPositionX();
                sumY += other.getPositionY();
                room += (long) (bounds.getWidth(other) + PLACE_GAP) * (bounds.getHeight(other) + PLACE_GAP);
                count++;
            }
        }

        if (count <= 1) {
            position.set(x, y);

            return;
        }

        long middleX = sumX / count;
        long middleY = sumY / count;
        long farthest = 1;

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            if (this.isInGroup(unit, other, tick, x, y)) {
                long distanceX = other.getPositionX() - middleX;
                long distanceY = other.getPositionY() - middleY;

                farthest = Math.max(farthest, distanceX * distanceX + distanceY * distanceY);
            }
        }

        long scale = SCALE_ONE;
        long wanted = room * ROOM_NUMERATOR / ROOM_DENOMINATOR;

        if (farthest > wanted) {
            scale = DistanceUtils.sqrt(wanted * SCALE_ONE * SCALE_ONE / farthest);
        }

        position.set((int) (x + (unit.getPositionX() - middleX) * scale / SCALE_ONE),
                     (int) (y + (unit.getPositionY() - middleY) * scale / SCALE_ONE));
    }

    /**
     * Checks whether another unit belongs to the group of a unit: it has the same owner and started a trip to the same point in the same
     * tick.
     */
    private boolean isInGroup(@NotNull Unit unit, @NotNull Unit other, int tick, int x, int y) {
        int index = other.getIndex();

        return other.isInGame() && other.findOwner() == unit.findOwner() &&
               (requireAttached(this.pending).get(index) || requireAttached(this.onTrip).get(index)) &&
               requireAttached(this.beginTicks).get(index) == tick && requireAttached(this.goalX).get(index) == x &&
               requireAttached(this.goalY).get(index) == y;
    }

    /**
     * Finds the free place of the lattice around a point that is nearest to a wanted position: the nearest one of the innermost ring of
     * places around the wanted position that has a free place, among the places of the searched rings around the point; of two places equally
     * near, the one nearer to the unit.
     *
     * @return {@code true} if a place was found and written, {@code false} if the searched rings have none
     */
    private boolean findPlace(@NotNull Unit unit, int x, int y, int wantedX, int wantedY, @NotNull MutablePoint place) {
        UnitBounds bounds = requireAttached(this.game).getUnitBounds();
        int stepX = bounds.getWidth(unit) + PLACE_GAP;
        int stepY = bounds.getHeight(unit) + PLACE_GAP;
        int wantedColumn = Math.max(-RING_LIMIT, Math.min(RING_LIMIT, Math.floorDiv(wantedX - x + stepX / 2, stepX)));
        int wantedRow = Math.max(-RING_LIMIT, Math.min(RING_LIMIT, Math.floorDiv(wantedY - y + stepY / 2, stepY)));

        this.collectClaims(unit, x - (RING_LIMIT + 1) * stepX, y - (RING_LIMIT + 1) * stepY,
                           x + (RING_LIMIT + 1) * stepX, y + (RING_LIMIT + 1) * stepY);

        for (int ring = 0; ring <= 2 * RING_LIMIT; ring++) {
            long nearest = Long.MAX_VALUE;
            long shortest = Long.MAX_VALUE;

            for (int row = wantedRow - ring; row <= wantedRow + ring; row++) {
                int columnStep = Math.abs(row - wantedRow) == ring ? 1 : Math.max(1, 2 * ring);

                for (int column = wantedColumn - ring; column <= wantedColumn + ring; column += columnStep) {
                    if (Math.abs(column) > RING_LIMIT || Math.abs(row) > RING_LIMIT) {
                        continue;
                    }

                    int placeX = x + column * stepX;
                    int placeY = y + row * stepY;
                    long distanceX = placeX - wantedX;
                    long distanceY = placeY - wantedY;
                    long wayX = placeX - unit.getPositionX();
                    long wayY = placeY - unit.getPositionY();
                    long distance = distanceX * distanceX + distanceY * distanceY;
                    long way = wayX * wayX + wayY * wayY;

                    if ((distance < nearest || distance == nearest && way < shortest) && this.isFree(unit, placeX, placeY)) {
                        nearest  = distance;
                        shortest = way;
                        place.set(placeX, placeY);
                    }
                }
            }

            if (nearest != Long.MAX_VALUE) {
                return true;
            }
        }

        return false;
    }

    /**
     * Collects the boxes other units claim inside a rectangle: the collision box of each unit in the way at its place if it is on a trip and
     * heads there, else where it stands; a unit that moves elsewhere or waits for its place claims nothing.
     */
    private void collectClaims(@NotNull Unit unit, int left, int top, int right, int bottom) {
        Game attachedGame = requireAttached(this.game);
        UnitBounds bounds = attachedGame.getUnitBounds();
        MotionState motion = attachedGame.getSystem(MovementSystem.KEY).requireMotionState();
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);
        BooleanColumn trips = requireAttached(this.onTrip);
        BooleanColumn waiting = requireAttached(this.pending);
        IntColumn placesX = requireAttached(this.placeX);
        IntColumn placesY = requireAttached(this.placeY);

        this.claimCount = 0;

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            if (other == unit || !other.isInWorld() || !this.isInWay(unit, other)) {
                continue;
            }

            int index = other.getIndex();
            int changeX = 0;
            int changeY = 0;

            if (trips.get(index) && motion.getMovementDestinationX(other) == placesX.get(index) &&
                motion.getMovementDestinationY(other) == placesY.get(index)) {
                changeX = placesX.get(index) - other.getPositionX();
                changeY = placesY.get(index) - other.getPositionY();
            } else if (waiting.get(index) || motion.getCurrentSpeed(other) != 0) {
                continue;
            }

            int claimLeft = bounds.getLeft(other) + changeX;
            int claimTop = bounds.getTop(other) + changeY;
            int claimRight = bounds.getRight(other) + changeX;
            int claimBottom = bounds.getBottom(other) + changeY;

            if (claimLeft > right || claimRight < left || claimTop > bottom || claimBottom < top) {
                continue;
            }

            if ((this.claimCount + 1) * BOX_VALUES > this.claims.length) {
                int[] grown = new int[this.claims.length * 2];

                System.arraycopy(this.claims, 0, grown, 0, this.claims.length);
                this.claims = grown;
            }

            int offset = this.claimCount * BOX_VALUES;

            this.claims[offset]     = claimLeft;
            this.claims[offset + 1] = claimTop;
            this.claims[offset + 2] = claimRight;
            this.claims[offset + 3] = claimBottom;
            this.claimCount++;
        }
    }

    /**
     * Checks whether another unit can be in the way of a unit: it collides with the unit's movement layer and does not pass it as a worker
     * that gathers or carries.
     */
    private boolean isInWay(@NotNull Unit unit, @NotNull Unit other) {
        return requireAttached(this.layerRules).isColliding(unit.findType(), other.findType()) && (this.isStructure(other) || !this.isHauling(other));
    }

    /**
     * Checks whether a unit can stand at a position: its collision box there is on the map, overlaps no collected claim, lies on ground its
     * movement layer passes, and the unit can reach the position.
     */
    private boolean isFree(@NotNull Unit unit, int x, int y) {
        Game attachedGame = requireAttached(this.game);
        UnitBounds bounds = attachedGame.getUnitBounds();
        int left = bounds.getLeft(unit) + x - unit.getPositionX();
        int top = bounds.getTop(unit) + y - unit.getPositionY();
        int right = bounds.getRight(unit) + x - unit.getPositionX();
        int bottom = bounds.getBottom(unit) + y - unit.getPositionY();

        for (int claim = 0; claim < this.claimCount; claim++) {
            int offset = claim * BOX_VALUES;

            if (this.claims[offset] <= right + PLACE_GAP / 2 && this.claims[offset + 2] >= left - PLACE_GAP / 2 &&
                this.claims[offset + 1] <= bottom + PLACE_GAP / 2 && this.claims[offset + 3] >= top - PLACE_GAP / 2) {
                return false;
            }
        }

        PathfindingSystem pathfinding = attachedGame.getSystem(PathfindingSystem.KEY);

        return this.isPassable(attachedGame, unit, left, top, right, bottom) && pathfinding.isReachable(unit, x, y) &&
               pathfinding.hasRoom(unit, x, y);
    }

    /**
     * Checks whether the movement layer of a unit passes every walk cell under a rectangle of the map.
     */
    private boolean isPassable(@NotNull Game game, @NotNull Unit unit, int left, int top, int right, int bottom) {
        GameTerrain terrain = game.findTerrain();
        UnitType type = unit.findType();

        if (terrain == null || type == null || !requireAttached(this.layerRules).hasPathing(type)) {
            return true;
        }

        GridTopology walkGrid = terrain.getWalkGrid();
        TypeRegistry<MovementLayer> layers = game.getContent().getDefinition().getTypes(MovementLayer.KIND);
        MovementLayer layer = layers.get(requireAttached(this.layerRules).getLayerIndex(type));
        TerrainLayer passability = terrain.findPassability(layer);

        if (passability == null || left < 0 || top < 0 || right >= walkGrid.getWorldWidth() || bottom >= walkGrid.getWorldHeight()) {
            return false;
        }

        for (int row = top / walkGrid.getCellHeight(); row <= bottom / walkGrid.getCellHeight(); row++) {
            for (int column = left / walkGrid.getCellWidth(); column <= right / walkGrid.getCellWidth(); column++) {
                if (!passability.isSet(column, row)) {
                    return false;
                }
            }
        }

        return true;
    }
}
