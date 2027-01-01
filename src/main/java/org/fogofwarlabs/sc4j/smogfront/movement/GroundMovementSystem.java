package org.fogofwarlabs.sc4j.smogfront.movement;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.collision.CollisionSystem;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.*;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The engine default movement ({@link StandardMovementSystem}), which follows the paths and calculates the steps, with a check of the step of
 * every ground unit before the collision phase: no step takes a unit into another one.
 * <p>
 * A unit is in the way of a ground unit when both collide and the collision system lets it block the unit ({@link CollisionSystem#isBlocking}).
 * A step runs into it when it takes the box of the unit deeper into the box of the other unit than it was before the step. Such a step is cut
 * to a half, then to a quarter; a unit that already stands in the box of the unit in the way steps straight towards its destination instead,
 * so that it leaves the box whatever its heading. If that does not help, the unit is held, and the unit in the way decides what it does; a
 * unit moves when its velocity is not {@code 0} and it is not held:
 * <ul>
 *     <li>the unit stops ({@link MovementSystem#stop}) when the unit in the way does not move and covers its destination, or does not move,
 *     is no structure and the destination lies within {@value #NEAR_SIZES} box of the unit;</li>
 *     <li>it waits up to {@value #WAIT_TICKS} ticks for a unit in the way that moves away from it;</li>
 *     <li>else it slides by the length of the step: along the larger axis of the step, else along the side of the unit in the way it faces,
 *     towards the end the step goes along, or for a step straight at that side towards the end it slid to before, else the nearer end;</li>
 *     <li>else it stays where it was, and its speed becomes {@code 0} after {@value #KEEP_SPEED_TICKS} such ticks, so that it is drawn
 *     standing.</li>
 * </ul>
 * Every {@value #SEARCH_INTERVAL} ticks from the {@value #SEARCH_DELAY}th tick a unit is held in a row, it searches a way past the units and
 * structures around it that do not move ({@link LocalWaySearch}): a short way towards the waypoint of its path, else a short way towards its
 * destination, else a long way towards its destination. It heads for the first point of that way for up to {@value #DETOUR_TICKS} ticks
 * ({@link BoxPathfindingSystem#setDetour}); when it reached the point or its time for the point is over, it searches the same kind of way again
 * from where it stands, until it sees the goal of the way, reaches its destination or finds no way. Steps on such a way do not end the ticks it
 * is held in a row. A unit held for {@value #GIVE_UP_TICKS} ticks within {@value #GIVE_UP_SIZES} boxes of its destination stops.
 * <p>
 * A ground unit that moved turns its heading at its turn rate from the heading it had before its motion step towards the direction of its
 * slide, else towards its movement direction, so that it faces where it goes.
 * <p>
 * A cut step or a slide never leaves passable ground ({@link BoxPathfindingSystem#isOnPassableGround}); a unit that stands on ground that is not
 * passable steps freely.
 * <p>
 * The ticks a unit is held in a row, the side it slides to and the kind of way it follows are kept in columns of the unit pool. Determinism
 * contract: the system draws no random value, checks the units in pool order, finds the units in the way in spatial index order and allocates
 * only when the unit pool grows.
 */
public final class GroundMovementSystem extends StandardMovementSystem {
    /**
     * The ticks a unit is held in a row after which it stops near its destination.
     */
    public static final int GIVE_UP_TICKS = 40;
    /**
     * The distance from its destination, in boxes of the unit, within which a unit held for {@value #GIVE_UP_TICKS} ticks stops.
     */
    public static final int GIVE_UP_SIZES = 3;
    /**
     * The distance from its destination, in boxes of the unit, within which a unit held by a standing unit that is no structure stops.
     */
    public static final int NEAR_SIZES = 1;
    /**
     * The ticks a unit waits at most for a unit in its way that moves away from it.
     */
    public static final int WAIT_TICKS = 12;
    /**
     * The ticks a held unit keeps its speed.
     */
    public static final int KEEP_SPEED_TICKS = 2;
    /**
     * The ticks a unit is held before it first searches a way past the units around it.
     */
    public static final int SEARCH_DELAY = 4;
    /**
     * The ticks between two searches of a held unit for a way past the units around it.
     */
    public static final int SEARCH_INTERVAL = 8;
    /**
     * The ticks a unit heads for the first point of a way past the units around it at most.
     */
    public static final int DETOUR_TICKS = 40;

    private static final @NotNull ColumnKey<IntColumn> HELD_TICKS = ColumnKey.ofInt("smogfront.movement.held-ticks", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> SLIDE_SIDE = ColumnKey.ofInt("smogfront.movement.slide-side", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> WAY = ColumnKey.ofInt("smogfront.movement.way", 0, ColumnReset.ON_ALLOCATE);

    private static final int NO_WAY = 0;
    private static final int WAY_TO_WAYPOINT = 1;
    private static final int NEAR_DESTINATION = 2;
    private static final int FAR_DESTINATION = 3;

    private static final int NEAR_STEP = 8;
    private static final int NEAR_REACH = 20;
    private static final int FAR_STEP = 16;
    private static final int FAR_REACH = 40;
    private static final int NEAR_GAIN = 40;
    private static final int FAR_GAIN = 16;

    private static final int HALF_STEP = 2;
    private static final int QUARTER_STEP = 4;
    private static final int SIDES = 2;

    private static final int FIRST_CAPACITY = 64;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The ground movement system is not attached.");
        }

        return value;
    }

    private final @NotNull MotionModel motionModel;

    private final @NotNull UnitFilter wayFilter;
    private final @NotNull UnitFilter obstacleFilter;
    private final @NotNull UnitList found;
    private final @NotNull LocalWaySearch nearSearch;
    private final @NotNull LocalWaySearch farSearch;
    private final @NotNull MutablePoint point;

    private int @NotNull [] startX;
    private int @NotNull [] startY;
    private int @NotNull [] startHeadings;

    private @Nullable Unit checkedUnit;

    private @Nullable Game game;
    private @Nullable UnitBounds bounds;
    private @Nullable UnitLayerRules layerRules;
    private @Nullable BoxPathfindingSystem pathfinding;

    private @Nullable IntColumn heldTicks;
    private @Nullable IntColumn slideSides;
    private @Nullable IntColumn ways;

    /**
     * Creates a {@link GroundMovementSystem} instance.
     *
     * @param motionModel the motion model that moves the units
     */
    public GroundMovementSystem(@NotNull MotionModel motionModel) {
        super(motionModel);

        this.motionModel = motionModel;

        this.wayFilter      = this::isInWay;
        this.obstacleFilter = this::isStillInWay;
        this.found          = new UnitList(FIRST_CAPACITY);
        this.nearSearch     = new LocalWaySearch(NEAR_STEP, NEAR_REACH, NEAR_GAIN);
        this.farSearch      = new LocalWaySearch(FAR_STEP, FAR_REACH, FAR_GAIN);
        this.point          = new MutablePoint();

        this.startX        = new int[FIRST_CAPACITY];
        this.startY        = new int[FIRST_CAPACITY];
        this.startHeadings = new int[FIRST_CAPACITY];

        this.checkedUnit = null;

        this.game        = null;
        this.bounds      = null;
        this.layerRules  = null;
        this.pathfinding = null;

        this.heldTicks  = null;
        this.slideSides = null;
        this.ways       = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares also the ticks each unit is held in a row, the side it slides to and the kind of way it follows.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        super.declareColumns(registrar);

        registrar.addColumn(Unit.KIND, HELD_TICKS);
        registrar.addColumn(Unit.KIND, SLIDE_SIDE);
        registrar.addColumn(Unit.KIND, WAY);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     * @throws IllegalStateException if the path finding system of the game is no {@link BoxPathfindingSystem}
     */
    @Override
    public void attach(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        super.attach(game);

        this.game        = game;
        this.bounds      = game.getUnitBounds();
        this.layerRules  = new UnitLayerRules(game.getContent());
        this.pathfinding = BoxPathfindingSystem.of(game);

        this.heldTicks  = pool.getColumn(HELD_TICKS);
        this.slideSides = pool.getColumn(SLIDE_SIDE);
        this.ways       = pool.getColumn(WAY);
    }


    /**
     * Sets the point a unit moves to; the motion starts in its next update.
     * <p>
     * A new destination ends the way past the units around the unit.
     *
     * @param unit the unit
     * @param x    the x coordinate of the destination
     * @param y    the y coordinate of the destination
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void setDestination(@NotNull Unit unit, int x, int y) {
        MotionState motion = this.findMotionState();

        if (motion.getMovementDestinationX(unit) != x || motion.getMovementDestinationY(unit) != y) {
            requireAttached(this.ways).set(unit.getIndex(), NO_WAY);
        }

        super.setDestination(unit, x, y);
    }

    /**
     * Stops a unit where it is: the destination becomes its position and its speed becomes {@code 0}.
     * <p>
     * Ends also the hold of the unit, the side it slides to and its way past the units around it.
     *
     * @param unit the unit
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void stop(@NotNull Unit unit) {
        super.stop(unit);

        requireAttached(this.heldTicks).set(unit.getIndex(), 0);
        requireAttached(this.slideSides).set(unit.getIndex(), 0);
        requireAttached(this.ways).set(unit.getIndex(), NO_WAY);
    }

    /**
     * Checks whether a unit could not move on in its last motion step because a unit stood in its way.
     *
     * @param unit the unit
     * @return {@code true} if the unit was held in its last motion step, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isHeld(@NotNull Unit unit) {
        return requireAttached(this.heldTicks).get(unit.getIndex()) != 0;
    }

    /**
     * Runs this phase of the current tick.
     * <p>
     * Notes where every unit stands and gives every ground unit that reached the point of its way the next point, runs the motion step of every
     * unit and then checks the step of every ground unit that moved, in pool order.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        MotionState motion = this.findMotionState();
        int capacity = pool.getCapacity() + 1;

        if (this.startX.length < capacity) {
            this.startX        = new int[capacity];
            this.startY        = new int[capacity];
            this.startHeadings = new int[capacity];
        }

        this.found.ensureCapacity(capacity);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            int index = unit.getIndex();

            this.startX[index]        = unit.getPositionX();
            this.startY[index]        = unit.getPositionY();
            this.startHeadings[index] = motion.getHeading(unit).getStep();

            if (this.isChecked(unit)) {
                this.continueWay(game, unit);
            }
        }

        super.run(game);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            int index = unit.getIndex();

            if (this.isChecked(unit)) {
                boolean slid = this.checkStep(game, unit, this.startX[index], this.startY[index]);

                this.faceStep(unit, this.startX[index], this.startY[index], this.startHeadings[index], slid);
            }
        }
    }


    /**
     * Checks whether the step of a unit is checked: a ground unit in the game with collision that can move and is no structure.
     */
    private boolean isChecked(@NotNull Unit unit) {
        UnitType type = unit.findType();
        UnitLayerRules rules = requireAttached(this.layerRules);

        return type != null && unit.isInGame() && requireAttached(this.bounds).isPlaced(unit) && rules.hasCollision(type) && rules.hasPathing(type) &&
               !requireAttached(this.game).getSystem(TrafficSystem.KEY).isStructure(unit) &&
               this.findMotionState().getTopSpeed(unit) != 0;
    }

    /**
     * Checks the step a unit took from a position: a step that runs into a unit in the way is cut, waits, turns into a slide or is taken back.
     *
     * @return {@code true} if the step turned into a slide, {@code false} otherwise
     */
    private boolean checkStep(@NotNull Game game, @NotNull Unit unit, int fromX, int fromY) {
        IntColumn held = requireAttached(this.heldTicks);
        int index = unit.getIndex();
        int toX = unit.getPositionX();
        int toY = unit.getPositionY();

        if (toX == fromX && toY == fromY) {
            return false;
        }

        Unit blocker = this.findInWay(unit, fromX, fromY, toX, toY);

        if (blocker == null) {
            if (!requireAttached(this.pathfinding).hasDetour(unit)) {
                held.set(index, 0);
            }

            return false;
        }

        int changeX = toX - fromX;
        int changeY = toY - fromY;

        if (this.tryStep(unit, fromX, fromY, fromX + changeX / HALF_STEP, fromY + changeY / HALF_STEP) ||
            this.tryStep(unit, fromX, fromY, fromX + changeX / QUARTER_STEP, fromY + changeY / QUARTER_STEP) ||
            this.getDepth(unit, fromX, fromY, blocker) > 0 &&
            this.stepToDestination(unit, fromX, fromY, Math.max(Math.abs(changeX), Math.abs(changeY)))) {
            return false;
        }

        boolean moving = this.isMoving(blocker);

        this.place(unit, fromX, fromY);

        if (!moving && this.isStopping(game, unit, blocker, held.get(index))) {
            this.stop(unit);

            return false;
        }

        boolean waiting = moving && held.get(index) < WAIT_TICKS && this.isMovingAway(blocker, unit);
        boolean slid = !waiting && this.slide(unit, blocker, fromX, fromY, changeX, changeY);

        held.set(index, held.get(index) + 1);

        if (!slid && held.get(index) > KEEP_SPEED_TICKS) {
            this.setSpeed(unit, 0);
        }

        if (held.get(index) >= SEARCH_DELAY && (held.get(index) - SEARCH_DELAY) % SEARCH_INTERVAL == 0) {
            this.searchDetour(game, unit);
        }

        return slid;
    }

    /**
     * Turns the heading of a unit that moved from a position at its turn rate from the heading it had before its motion step: towards the
     * direction of its slide, else towards its movement direction. The heading of a unit that did not move stays as its motion step left it.
     */
    private void faceStep(@NotNull Unit unit, int fromX, int fromY, int fromHeading, boolean slid) {
        int changeX = unit.getPositionX() - fromX;
        int changeY = unit.getPositionY() - fromY;

        if (changeX == 0 && changeY == 0) {
            return;
        }

        MotionState motion = this.findMotionState();
        DirectionResolution directions = motion.getDirectionResolution();
        DirectionResolution modelDirections = this.motionModel.getDirectionResolution();
        int direction = slid ? modelDirections.get(this.motionModel.calculateDirection(changeX, changeY)).toResolution(directions).getStep()
                             : motion.getMovementDirection(unit).getStep();

        motion.setHeading(unit, directions.get(directions.turnToward(fromHeading, direction, motion.getTurnRate(unit))));
    }

    /**
     * Moves a unit from a position to another one if that differs, lies on passable ground or the unit stands on ground that is not passable,
     * and no unit is in the way of the step.
     *
     * @return {@code true} if the unit moved, {@code false} otherwise
     */
    private boolean tryStep(@NotNull Unit unit, int fromX, int fromY, int x, int y) {
        BoxPathfindingSystem box = requireAttached(this.pathfinding);

        if (x == fromX && y == fromY || !box.isOnPassableGround(unit, x, y) && box.isOnPassableGround(unit, fromX, fromY) ||
            this.findInWay(unit, fromX, fromY, x, y) != null) {
            return false;
        }

        this.place(unit, x, y);

        return true;
    }

    /**
     * Moves a unit from a position straight towards its destination by a length, at most to the destination, if no unit is in the way of the
     * step: a unit that stands in the box of the unit in its way leaves it this way, whatever its heading.
     *
     * @return {@code true} if the unit moved, {@code false} otherwise
     */
    private boolean stepToDestination(@NotNull Unit unit, int fromX, int fromY, int length) {
        MotionState motion = this.findMotionState();
        long changeX = motion.getMovementDestinationX(unit) - fromX;
        long changeY = motion.getMovementDestinationY(unit) - fromY;
        long distance = DistanceUtils.sqrt(changeX * changeX + changeY * changeY);

        if (distance == 0) {
            return false;
        }

        long step = Math.min(distance, length);

        return this.tryStep(unit, fromX, fromY, fromX + (int) (changeX * step / distance), fromY + (int) (changeY * step / distance));
    }

    /**
     * Slides a unit whose step from a position ran into a unit in the way: along the larger axis of the step, then along the side of the unit in
     * the way it faces, by the length of the step: towards the end the step goes along, or for a step straight at that side towards the end it
     * slid to before, else the nearer end, and then towards the other end.
     *
     * @return {@code true} if the unit moved, {@code false} otherwise
     */
    private boolean slide(@NotNull Unit unit, @NotNull Unit blocker, int fromX, int fromY, int changeX, int changeY) {
        boolean horizontalFirst = Math.abs(changeX) >= Math.abs(changeY);

        if (horizontalFirst ? this.tryStep(unit, fromX, fromY, fromX + changeX, fromY) : this.tryStep(unit, fromX, fromY, fromX, fromY + changeY)) {
            return true;
        }

        UnitBounds attachedBounds = requireAttached(this.bounds);
        IntColumn sides = requireAttached(this.slideSides);
        int index = unit.getIndex();
        int shiftX = fromX - unit.getPositionX();
        int shiftY = fromY - unit.getPositionY();
        int left = attachedBounds.getLeft(unit) + shiftX;
        int top = attachedBounds.getTop(unit) + shiftY;
        int right = attachedBounds.getRight(unit) + shiftX;
        int bottom = attachedBounds.getBottom(unit) + shiftY;
        int overlapX = Math.min(right, attachedBounds.getRight(blocker)) - Math.max(left, attachedBounds.getLeft(blocker)) + 1;
        int overlapY = Math.min(bottom, attachedBounds.getBottom(blocker)) - Math.max(top, attachedBounds.getTop(blocker)) + 1;
        boolean alongY = overlapX < overlapY;
        int length = Math.max(Math.abs(changeX), Math.abs(changeY));
        int along = alongY ? changeY : changeX;
        int towardsLow = alongY ? bottom - attachedBounds.getTop(blocker) + 1 : right - attachedBounds.getLeft(blocker) + 1;
        int towardsHigh = alongY ? attachedBounds.getBottom(blocker) - top + 1 : attachedBounds.getRight(blocker) - left + 1;
        int side = sides.get(index);

        if (along != 0) {
            side = Integer.signum(along);
        } else if (side == 0) {
            side = towardsLow < towardsHigh || towardsLow == towardsHigh && index % SIDES == 0 ? -1 : 1;
        }

        for (int attempt = 0; attempt < (along != 0 ? 1 : SIDES); attempt++) {
            int distance = Math.min(length, side < 0 ? towardsLow : towardsHigh);
            int x = alongY ? fromX : fromX + side * distance;
            int y = alongY ? fromY + side * distance : fromY;

            if (this.tryStep(unit, fromX, fromY, x, y)) {
                sides.set(index, side);

                return true;
            }

            side = -side;
        }

        sides.set(index, 0);

        return false;
    }

    /**
     * Checks whether a unit held by a unit in its way that does not move stops: the unit in the way covers its destination, it is no structure
     * and the destination lies within {@value #NEAR_SIZES} box of the unit, or the unit was held for {@value #GIVE_UP_TICKS} ticks within
     * {@value #GIVE_UP_SIZES} boxes of its destination.
     */
    private boolean isStopping(@NotNull Game game, @NotNull Unit unit, @NotNull Unit blocker, int ticks) {
        UnitBounds attachedBounds = requireAttached(this.bounds);
        MotionState motion = this.findMotionState();
        int destinationX = motion.getMovementDestinationX(unit);
        int destinationY = motion.getMovementDestinationY(unit);
        int distance = Math.max(Math.abs(destinationX - unit.getPositionX()), Math.abs(destinationY - unit.getPositionY()));
        int size = Math.max(attachedBounds.getWidth(unit), attachedBounds.getHeight(unit));

        if (this.getDepth(unit, destinationX, destinationY, blocker) > 0) {
            return true;
        }

        if (!game.getSystem(TrafficSystem.KEY).isStructure(blocker) && distance <= NEAR_SIZES * size) {
            return true;
        }

        return ticks >= GIVE_UP_TICKS && distance <= GIVE_UP_SIZES * size;
    }

    /**
     * Searches a way for a held unit past the units and structures around it that do not move and gives it the first point of the way: a short
     * way towards the waypoint of its path, else a short way towards its destination, else a long way towards its destination.
     */
    private void searchDetour(@NotNull Game game, @NotNull Unit unit) {
        for (int way = WAY_TO_WAYPOINT; way <= FAR_DESTINATION; way++) {
            if (this.followWay(game, unit, way)) {
                return;
            }
        }
    }

    /**
     * Gives a unit that follows a way and reached its last point, or whose time for the point is over, the first point of the same kind of way
     * from where it stands; the unit ends its way once it sees the goal of the way, at its destination or when no such way is found.
     */
    private void continueWay(@NotNull Game game, @NotNull Unit unit) {
        BoxPathfindingSystem box = requireAttached(this.pathfinding);
        IntColumn kinds = requireAttached(this.ways);
        int way = kinds.get(unit.getIndex());

        if (way == NO_WAY || box.hasDetour(unit) && !box.isAtDetour(unit)) {
            return;
        }

        if (this.isAtDestination(unit) || !this.followWay(game, unit, way)) {
            kinds.set(unit.getIndex(), NO_WAY);
        }
    }

    /**
     * Searches a kind of way for a unit and gives the unit the first point of the way found in place of the way it had.
     *
     * @return {@code true} if a way was found, {@code false} otherwise
     */
    private boolean followWay(@NotNull Game game, @NotNull Unit unit, int way) {
        BoxPathfindingSystem box = requireAttached(this.pathfinding);
        MotionState motion = this.findMotionState();
        LocalWaySearch search = way == FAR_DESTINATION ? this.farSearch : this.nearSearch;
        int destinationX = motion.getMovementDestinationX(unit);
        int destinationY = motion.getMovementDestinationY(unit);
        boolean found;

        box.clearDetour(unit);

        if (way == WAY_TO_WAYPOINT) {
            found = box.getWaypoint(unit, this.point) && this.findWay(game, unit, search, this.point.getX(), this.point.getY());
        } else {
            found = this.findWay(game, unit, search, destinationX, destinationY);
        }

        if (!found) {
            return false;
        }

        box.setDetour(unit, this.point.getX(), this.point.getY(), destinationX, destinationY, game.getTick() + DETOUR_TICKS);
        requireAttached(this.ways).set(unit.getIndex(), search.isGoalInSight() ? NO_WAY : way);

        return true;
    }

    /**
     * Searches the first point of a way for a unit towards a goal over the lattice of a search, past the units in its way that do not move.
     *
     * @return {@code true} if the point was found and written to the scratch point, {@code false} otherwise
     */
    private boolean findWay(@NotNull Game game, @NotNull Unit unit, @NotNull LocalWaySearch search, int goalX, int goalY) {
        int range = search.getRange();

        this.checkedUnit = unit;

        try {
            game.getSystem(SpatialIndex.KEY).findInRectangle(unit.getPositionX() - range, unit.getPositionY() - range,
                                                             unit.getPositionX() + range, unit.getPositionY() + range,
                                                             this.obstacleFilter, this.found);
        } finally {
            this.checkedUnit = null;
        }

        return search.find(unit, requireAttached(this.bounds), requireAttached(this.pathfinding), this.found, goalX, goalY, this.point);
    }

    /**
     * Finds the first unit in the way, in spatial index order, that the step of a unit from one position to another takes it deeper into.
     */
    private @Nullable Unit findInWay(@NotNull Unit unit, int fromX, int fromY, int toX, int toY) {
        UnitBounds attachedBounds = requireAttached(this.bounds);
        int changeX = toX - unit.getPositionX();
        int changeY = toY - unit.getPositionY();

        this.checkedUnit = unit;

        try {
            requireAttached(this.game).getSystem(SpatialIndex.KEY).findInRectangle(attachedBounds.getLeft(unit) + changeX,
                                                                                   attachedBounds.getTop(unit) + changeY,
                                                                                   attachedBounds.getRight(unit) + changeX,
                                                                                   attachedBounds.getBottom(unit) + changeY,
                                                                                   this.wayFilter, this.found);
        } finally {
            this.checkedUnit = null;
        }

        for (int position = 0; position < this.found.size(); position++) {
            Unit other = this.found.get(position);

            if (this.getDepth(unit, toX, toY, other) > this.getDepth(unit, fromX, fromY, other)) {
                return other;
            }
        }

        return null;
    }

    /**
     * Returns how deep the box of a unit at a position lies in the box of another unit: the smaller overlap of the two axes, {@code 0} for
     * boxes that do not overlap.
     */
    private int getDepth(@NotNull Unit unit, int x, int y, @NotNull Unit other) {
        UnitBounds attachedBounds = requireAttached(this.bounds);
        int changeX = x - unit.getPositionX();
        int changeY = y - unit.getPositionY();
        int overlapX = Math.min(attachedBounds.getRight(unit) + changeX, attachedBounds.getRight(other)) -
                       Math.max(attachedBounds.getLeft(unit) + changeX, attachedBounds.getLeft(other)) + 1;
        int overlapY = Math.min(attachedBounds.getBottom(unit) + changeY, attachedBounds.getBottom(other)) -
                       Math.max(attachedBounds.getTop(unit) + changeY, attachedBounds.getTop(other)) + 1;

        return Math.max(0, Math.min(overlapX, overlapY));
    }

    /**
     * Checks whether a unit moves: its velocity is not {@code 0} and it is not held.
     */
    private boolean isMoving(@NotNull Unit unit) {
        MotionState motion = this.findMotionState();

        return (motion.getVelocityX(unit) != 0 || motion.getVelocityY(unit) != 0) && !this.isHeld(unit);
    }

    /**
     * Checks whether a moving unit moves away from another unit: its velocity points away from the other unit's position.
     */
    private boolean isMovingAway(@NotNull Unit unit, @NotNull Unit other) {
        MotionState motion = this.findMotionState();

        return (long) motion.getVelocityX(unit) * (unit.getPositionX() - other.getPositionX()) +
               (long) motion.getVelocityY(unit) * (unit.getPositionY() - other.getPositionY()) > 0;
    }

    /**
     * Checks whether another unit is in the way of the checked unit: both collide and it blocks the checked unit.
     */
    private boolean isInWay(@NotNull Unit other) {
        Unit unit = this.checkedUnit;
        Game attachedGame = requireAttached(this.game);

        return unit != null && other != unit && other.isInGame() && requireAttached(this.layerRules).isColliding(unit.findType(), other.findType()) &&
               attachedGame.getSystem(CollisionSystem.KEY).isBlocking(unit, other);
    }

    /**
     * Checks whether another unit is in the way of the checked unit and does not move.
     */
    private boolean isStillInWay(@NotNull Unit other) {
        return this.isInWay(other) && !this.isMoving(other);
    }
}
