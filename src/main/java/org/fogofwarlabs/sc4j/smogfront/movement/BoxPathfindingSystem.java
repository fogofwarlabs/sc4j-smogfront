package org.fogofwarlabs.sc4j.smogfront.movement;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.BooleanColumn;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.MovementLayerProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.MovementLayer;
import org.fogofwarlabs.sc4j.engine.content.type.TypeRegistry;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.event.EventChannel;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.UnitLayerRules;
import org.fogofwarlabs.sc4j.engine.path.PathFailedEvent;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.engine.state.StateScope;
import org.fogofwarlabs.sc4j.engine.state.snapshot.LocalStateRebuilder;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainChangeListener;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayer;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayerKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the paths of the ground units by their size: a path keeps the whole collision box of a unit clear of structures and blocked ground,
 * with {@value #CLEAR_MARGIN} world units of room, before the unit starts.
 * <p>
 * Every movement layer with pathing keeps a {@link ClearanceGrid}: the terrain the layer does not pass and the boxes of the placed obstacles
 * ({@link UnitLayerRules#isObstacle}), read at the end of each tick ({@link #run}), so that every query of a tick, and every query between two
 * ticks, sees the structures that stood when the last tick ended. The clearance a unit needs follows from the largest distance
 * from its position to an edge of its box ({@link ClearanceGrid#findRequirement}). A path is searched by {@link ClearancePathSearch}: a route
 * over the walk cells, a way over the fine cells in a corridor around it, pulled into at most {@value #WAYPOINT_CAPACITY} straight legs. A unit
 * never plans through a gap its box does not fit, takes a wider passage when one exists and passes a structure with room instead of along its
 * edge.
 * <p>
 * A destination whose fine cell leaves too little room becomes the nearest fine cell that leaves enough, within the search's reach; the
 * destination itself stays the last waypoint when it lies on an obstacle, as the place of a worker at a Husk, or when the box fits there and
 * the line there is clear ({@link #isClear}); otherwise the path ends at that fine cell and the unit stops there. A destination no way
 * reaches ends the path at the cell nearest to it.
 * <p>
 * A unit keeps its path while its destination stays. It goes on to the next waypoint within {@value #ARRIVAL_DISTANCE} world units of the
 * current one, or within {@value #LOOKAHEAD_DISTANCE} world units of it when the straight line to the next one keeps its room. A destination
 * that moved by at most {@value #LOOKAHEAD_DISTANCE} world units becomes the last waypoint if the last leg reaches it with room. When a
 * structure is placed or removed anywhere (the sum of the structure boxes changed), the unit checks the rest of its path once and searches a
 * new one if a leg lost its room or the rest of the path is more than {@value #DETOUR_PERCENT} percent of the straight distance; every
 * {@value #LEG_CHECK_TICKS} ticks a unit off blocked ground checks its current leg and searches a new path if a push took it off its room. These
 * checks allow one fine cell less clearance than a search, so that a unit a few world units beside its line keeps its path.
 * <p>
 * Whether a point is reachable at all is answered over the walk cells, whatever the size of the unit ({@link GroundAreas}). A path update that
 * leaves the unit without a path publishes {@link PathFailedEvent}.
 * <p>
 * A unit can be given a way around the units in its way ({@link #setDetour}): a point it heads for before its path, until it reaches the point
 * within {@value #ARRIVAL_DISTANCE} world units, its time for the point is over or its destination changes.
 * <p>
 * The paths and the ways around are kept in columns of the unit pool; the clearance is derived and read again when a snapshot is read.
 * Determinism contract: the system draws no random value, reads the structures in pool order, finds the obstacles in spatial index order and
 * allocates only when the unit pool or its list of obstacles grows.
 */
public final class BoxPathfindingSystem implements PathfindingSystem, TickPhase, TerrainChangeListener, LocalStateRebuilder {
    /**
     * The distance in world units within which a unit has reached a waypoint.
     */
    public static final int ARRIVAL_DISTANCE = 6;
    /**
     * The free space in world units a box keeps off obstacles on a path and on a clear line.
     */
    public static final int CLEAR_MARGIN = 2;
    /**
     * The distance in world units between two positions of a box tested on a line.
     */
    public static final int SAMPLE_DISTANCE = 4;
    /**
     * The number of waypoints a path holds at most; a longer path is searched again at its last stored waypoint.
     */
    public static final int WAYPOINT_CAPACITY = 32;
    /**
     * The distance in world units from the current waypoint within which a unit goes on to the next one when the line there keeps its room.
     */
    public static final int LOOKAHEAD_DISTANCE = 96;
    /**
     * The ticks between two checks of the current leg of a unit.
     */
    public static final int LEG_CHECK_TICKS = 8;
    /**
     * The length of the rest of a path, in percent of the straight distance, above which a unit searches again when a structure changed.
     */
    public static final int DETOUR_PERCENT = 130;

    /**
     * The room in world units a unit that stands somewhere keeps between its box and structures or blocked ground.
     */
    public static final int PLACE_ROOM = 16;

    private static final int PATH_MARGIN = 4;
    private static final int KEEP_TOLERANCE = 1;

    private static final int OPEN_END = 1;
    private static final int SHORT_END = 2;
    private static final int TRUNCATED = 4;

    private static final int PERCENT = 100;

    private static final @NotNull ColumnKey<BooleanColumn> HAS_PATH = ColumnKey.ofBoolean("smogfront.path.has-path", false, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> FLAGS = ColumnKey.ofInt("smogfront.path.flags", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> TARGET_X = ColumnKey.ofInt("smogfront.path.target-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> TARGET_Y = ColumnKey.ofInt("smogfront.path.target-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> COUNT = ColumnKey.ofInt("smogfront.path.count", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> INDEX = ColumnKey.ofInt("smogfront.path.index", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> SIGNATURE = ColumnKey.ofInt("smogfront.path.signature", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> WAYPOINTS_X = ColumnKey.ofInts("smogfront.path.waypoints-x", WAYPOINT_CAPACITY, 0,
                                                                                      ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> WAYPOINTS_Y = ColumnKey.ofInts("smogfront.path.waypoints-y", WAYPOINT_CAPACITY, 0,
                                                                                      ColumnReset.ON_ALLOCATE);

    private static final @NotNull ColumnKey<BooleanColumn> DETOUR = ColumnKey.ofBoolean("smogfront.path.detour", false, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> DETOUR_X = ColumnKey.ofInt("smogfront.path.detour-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> DETOUR_Y = ColumnKey.ofInt("smogfront.path.detour-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> DETOUR_UNTIL = ColumnKey.ofInt("smogfront.path.detour-until", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> DETOUR_TARGET_X = ColumnKey.ofInt("smogfront.path.detour-target-x", 0,
                                                                                         ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> DETOUR_TARGET_Y = ColumnKey.ofInt("smogfront.path.detour-target-y", 0,
                                                                                         ColumnReset.ON_ALLOCATE);

    private static final int FIRST_CAPACITY = 32;

    private static final int SLOT_MULTIPLIER = 0x9E3779B1;
    private static final int LEFT_MULTIPLIER = 0x85EBCA6B;
    private static final int TOP_MULTIPLIER = 0xC2B2AE35;
    private static final int RIGHT_MULTIPLIER = 0x27D4EB2F;
    private static final int BOTTOM_MULTIPLIER = 0x165667B1;
    private static final int MIX_SHIFT = 15;

    /**
     * Returns the path finding system of a game of this kind.
     *
     * @param game the game
     * @return the path finding system of the game
     * @throws IllegalStateException if the path finding system of the game is of another kind
     */
    public static @NotNull BoxPathfindingSystem of(@NotNull Game game) {
        if (game.getSystem(PathfindingSystem.KEY) instanceof BoxPathfindingSystem pathfinding) {
            return pathfinding;
        }

        throw Exceptions.newIllegalStateException("The path finding system is no path finding system of Smogfront: {0}",
                                                  game.getSystem(PathfindingSystem.KEY).getClass().getName());
    }

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The box path finding system is not attached.");
        }

        return value;
    }

    private final @NotNull ClearancePathSearch search;

    private final @NotNull UnitFilter obstacleFilter;
    private final @NotNull UnitList obstacles;

    private @Nullable Unit searchedUnit;

    private @Nullable UnitBounds bounds;
    private @Nullable SpatialIndex spatialIndex;
    private @Nullable UnitLayerRules layerRules;
    private @Nullable GameTerrain terrain;
    private @Nullable Game game;
    private @Nullable EventChannel<PathFailedEvent> failed;

    private @Nullable ClearanceGrid @NotNull [] grids;
    private @Nullable GroundAreas @NotNull [] areas;

    private boolean structuresRead;
    private int signature;
    private boolean @NotNull [] structurePlaced;
    private int @NotNull [] structureLeft;
    private int @NotNull [] structureTop;
    private int @NotNull [] structureRight;
    private int @NotNull [] structureBottom;

    private @Nullable BooleanColumn hasPath;
    private @Nullable IntColumn flags;
    private @Nullable IntColumn targetX;
    private @Nullable IntColumn targetY;
    private @Nullable IntColumn counts;
    private @Nullable IntColumn indexes;
    private @Nullable IntColumn signatures;
    private @Nullable IntColumn waypointsX;
    private @Nullable IntColumn waypointsY;

    private @Nullable BooleanColumn detours;
    private @Nullable IntColumn detourX;
    private @Nullable IntColumn detourY;
    private @Nullable IntColumn detourUntil;
    private @Nullable IntColumn detourTargetX;
    private @Nullable IntColumn detourTargetY;

    /**
     * Creates a {@link BoxPathfindingSystem} instance.
     */
    public BoxPathfindingSystem() {
        this.search = new ClearancePathSearch();

        this.obstacleFilter = this::isObstacle;
        this.obstacles      = new UnitList(FIRST_CAPACITY);

        this.searchedUnit = null;

        this.bounds       = null;
        this.spatialIndex = null;
        this.layerRules   = null;
        this.terrain      = null;
        this.game         = null;
        this.failed       = null;

        this.grids = new ClearanceGrid[0];
        this.areas = new GroundAreas[0];

        this.structuresRead  = false;
        this.signature       = 0;
        this.structurePlaced = new boolean[0];
        this.structureLeft   = new int[0];
        this.structureTop    = new int[0];
        this.structureRight  = new int[0];
        this.structureBottom = new int[0];

        this.hasPath    = null;
        this.flags      = null;
        this.targetX    = null;
        this.targetY    = null;
        this.counts     = null;
        this.indexes    = null;
        this.signatures = null;
        this.waypointsX = null;
        this.waypointsY = null;

        this.detours       = null;
        this.detourX       = null;
        this.detourY       = null;
        this.detourUntil   = null;
        this.detourTargetX = null;
        this.detourTargetY = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the path and the way around of each unit.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, HAS_PATH);
        registrar.addColumn(Unit.KIND, FLAGS);
        registrar.addColumn(Unit.KIND, TARGET_X);
        registrar.addColumn(Unit.KIND, TARGET_Y);
        registrar.addColumn(Unit.KIND, COUNT);
        registrar.addColumn(Unit.KIND, INDEX);
        registrar.addColumn(Unit.KIND, SIGNATURE);
        registrar.addColumn(Unit.KIND, WAYPOINTS_X);
        registrar.addColumn(Unit.KIND, WAYPOINTS_Y);

        registrar.addColumn(Unit.KIND, DETOUR);
        registrar.addColumn(Unit.KIND, DETOUR_X);
        registrar.addColumn(Unit.KIND, DETOUR_Y);
        registrar.addColumn(Unit.KIND, DETOUR_UNTIL);
        registrar.addColumn(Unit.KIND, DETOUR_TARGET_X);
        registrar.addColumn(Unit.KIND, DETOUR_TARGET_Y);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Creates the clearance of every movement layer with pathing and registers this system under the name of its key as a part that rebuilds
     * local state after a restore.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        this.bounds       = game.getUnitBounds();
        this.spatialIndex = game.getSystem(SpatialIndex.KEY);
        this.layerRules   = new UnitLayerRules(game.getContent());
        this.terrain      = game.findTerrain();
        this.game         = game;
        this.failed       = game.getEvents().getChannel(PathFailedEvent.TYPE);

        this.createGrids();
        this.resizeStructures(pool.getCapacity() + 1);

        this.hasPath    = pool.getColumn(HAS_PATH);
        this.flags      = pool.getColumn(FLAGS);
        this.targetX    = pool.getColumn(TARGET_X);
        this.targetY    = pool.getColumn(TARGET_Y);
        this.counts     = pool.getColumn(COUNT);
        this.indexes    = pool.getColumn(INDEX);
        this.signatures = pool.getColumn(SIGNATURE);
        this.waypointsX = pool.getColumn(WAYPOINTS_X);
        this.waypointsY = pool.getColumn(WAYPOINTS_Y);

        this.detours       = pool.getColumn(DETOUR);
        this.detourX       = pool.getColumn(DETOUR_X);
        this.detourY       = pool.getColumn(DETOUR_Y);
        this.detourUntil   = pool.getColumn(DETOUR_UNTIL);
        this.detourTargetX = pool.getColumn(DETOUR_TARGET_X);
        this.detourTargetY = pool.getColumn(DETOUR_TARGET_Y);

        pool.addCapacityListener((resized, previousCapacity) -> this.resizeStructures(resized.getCapacity() + 1));

        game.addStateContributor(PathfindingSystem.KEY.getName(), this, StateScope.LOCAL);
    }

    /**
     * Called when cells of a layer of the terrain changed.
     * <p>
     * Reads the blocked walk cells of the rectangle again into the clearance of the movement layer whose passability changed; the end of the
     * tick computes the clearance again. Does nothing before the system is attached.
     *
     * @param key         the key of the changed layer
     * @param firstColumn the first column of the rectangle that holds the changed cells
     * @param firstRow    the first row of the rectangle
     * @param lastColumn  the last column of the rectangle, inclusive
     * @param lastRow     the last row of the rectangle, inclusive
     */
    @Override
    public void onTerrainChanged(@NotNull TerrainLayerKey key, int firstColumn, int firstRow, int lastColumn, int lastRow) {
        GameTerrain attachedTerrain = this.terrain;

        if (attachedTerrain == null) {
            return;
        }

        TypeRegistry<MovementLayer> layers = requireAttached(this.game).getContent().getDefinition().getTypes(MovementLayer.KIND);

        for (int index = 0; index < this.grids.length; index++) {
            ClearanceGrid grid = this.grids[index];

            if (grid != null && key == attachedTerrain.getMapTerrain().findPassabilityKey(layers.get(index))) {
                grid.readTerrain(firstColumn, firstRow, lastColumn, lastRow);
            }
        }
    }


    /**
     * Updates the path of a unit to a destination: the unit keeps its current waypoint until it reaches it, then advances to the next one; a
     * unit without a usable path gets a new one. {@link #getWaypoint} reads the current waypoint.
     * <p>
     * Searches a path by the unit's size when the unit has none, its destination moved too far, a structure change cut it or its current leg
     * lost its room; a way around is kept while the destination stays, its time runs and the unit has not reached it. A unit that
     * reached the end of a path that stops short of its destination loses the path. An update that leaves the unit without a path publishes
     * {@link PathFailedEvent}.
     *
     * @param unit    the unit
     * @param targetX the x coordinate of the destination
     * @param targetY the y coordinate of the destination
     * @return {@code true} if the unit has a path afterwards, {@code false} if the destination cannot be reached
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public boolean updatePath(@NotNull Unit unit, int targetX, int targetY) {
        ClearanceGrid grid = this.findGrid(unit);

        if (grid != null && this.findPath(grid, unit, targetX, targetY)) {
            return true;
        }

        EventChannel<PathFailedEvent> channel = requireAttached(this.failed);

        if (channel.isListened()) {
            PathFailedEvent event = channel.prepare();

            event.set(unit, targetX, targetY);
            channel.publish(event);
        }

        return false;
    }

    /**
     * Checks whether a unit can reach a point over the terrain.
     * <p>
     * Tests whether the free walk cells nearest to the unit and to the point are connected ({@link GroundAreas}). A unit on a layer without
     * pathing reaches every point.
     *
     * @param unit    the unit
     * @param targetX the x coordinate of the point
     * @param targetY the y coordinate of the point
     * @return {@code true} if the point is reachable for the unit, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public boolean isReachable(@NotNull Unit unit, int targetX, int targetY) {
        if (this.findGrid(unit) == null) {
            return true;
        }

        GroundAreas layerAreas = this.areas[requireAttached(this.layerRules).getLayerIndex(unit.findType())];

        return layerAreas != null && layerAreas.isConnected(unit.getPositionX(), unit.getPositionY(), targetX, targetY);
    }

    /**
     * Reads the current waypoint of a unit's path.
     * <p>
     * Reads the way around of the unit, else the current waypoint of its path.
     *
     * @param unit     the unit
     * @param waypoint receives the waypoint
     * @return {@code true} if the unit has a path and the waypoint was written, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public boolean getWaypoint(@NotNull Unit unit, @NotNull MutablePoint waypoint) {
        int index = unit.getIndex();

        if (!requireAttached(this.hasPath).get(index)) {
            return false;
        }

        if (requireAttached(this.detours).get(index)) {
            waypoint.set(requireAttached(this.detourX).get(index), requireAttached(this.detourY).get(index));

            return true;
        }

        int current = requireAttached(this.indexes).get(index);

        waypoint.set(this.getStoredX(index, current), this.getStoredY(index, current));

        return true;
    }

    /**
     * Releases the path of a unit.
     *
     * @param unit the unit
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void releasePath(@NotNull Unit unit) {
        requireAttached(this.hasPath).set(unit.getIndex(), false);
        requireAttached(this.detours).set(unit.getIndex(), false);
    }

    /**
     * Checks whether a unit of its size has room to stand at a position, as far as the terrain and the obstacles of its movement layer tell.
     * <p>
     * No structure and no blocked ground lies within the collision box of the unit grown by {@value #PLACE_ROOM} world units, as far as the
     * clearance of its movement layer tells. A unit on a layer without clearance always has room.
     *
     * @param unit the unit
     * @param x    the x coordinate of the position
     * @param y    the y coordinate of the position
     * @return {@code true} if the unit has room at the position, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public boolean hasRoom(@NotNull Unit unit, int x, int y) {
        ClearanceGrid grid = this.findGrid(unit);

        return grid == null || grid.getClearance(grid.findCell(x, y)) >= this.findRequirement(grid, unit, PLACE_ROOM);
    }

    /**
     * Gives a unit a way around the units in its way: a point it heads for before the waypoint of its path, until it reaches the point
     * within {@value #ARRIVAL_DISTANCE} world units, the tick is reached or its destination is another than the given one.
     *
     * @param unit         the unit
     * @param x            the x coordinate of the point
     * @param y            the y coordinate of the point
     * @param destinationX the x coordinate of the destination of the unit
     * @param destinationY the y coordinate of the destination of the unit
     * @param untilTick    the tick at which the unit goes back to its path
     * @throws IllegalStateException if the system is not attached
     */
    public void setDetour(@NotNull Unit unit, int x, int y, int destinationX, int destinationY, int untilTick) {
        int index = unit.getIndex();

        requireAttached(this.detours).set(index, true);
        requireAttached(this.detourX).set(index, x);
        requireAttached(this.detourY).set(index, y);
        requireAttached(this.detourUntil).set(index, untilTick);
        requireAttached(this.detourTargetX).set(index, destinationX);
        requireAttached(this.detourTargetY).set(index, destinationY);
    }

    /**
     * Checks whether a unit heads for a way around the units in its way.
     *
     * @param unit the unit
     * @return {@code true} if the unit has a way around, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean hasDetour(@NotNull Unit unit) {
        return requireAttached(this.detours).get(unit.getIndex());
    }

    /**
     * Takes the way around from a unit, which heads for its path again.
     *
     * @param unit the unit
     * @throws IllegalStateException if the system is not attached
     */
    public void clearDetour(@NotNull Unit unit) {
        requireAttached(this.detours).set(unit.getIndex(), false);
    }

    /**
     * Checks whether a unit has a way around and stands within {@value #ARRIVAL_DISTANCE} world units of its point.
     *
     * @param unit the unit
     * @return {@code true} if the unit reached the point of its way around, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isAtDetour(@NotNull Unit unit) {
        int index = unit.getIndex();

        return requireAttached(this.detours).get(index) &&
               Math.abs(requireAttached(this.detourX).get(index) - unit.getPositionX()) <= ARRIVAL_DISTANCE &&
               Math.abs(requireAttached(this.detourY).get(index) - unit.getPositionY()) <= ARRIVAL_DISTANCE;
    }

    /**
     * Checks whether a unit of its size can walk straight from one position to another, as far as the terrain and the obstacles of its movement
     * layer tell.
     * <p>
     * The collision box of the unit, moved along the line, keeps {@value #CLEAR_MARGIN} world units off every obstacle of its movement layer and
     * covers only walk cells its layer passes. The box is tested every {@value #SAMPLE_DISTANCE} world units of the line, the blocked ground
     * along the edges of the box.
     *
     * @param unit  the unit
     * @param fromX the x coordinate of the start
     * @param fromY the y coordinate of the start
     * @param toX   the x coordinate of the end
     * @param toY   the y coordinate of the end
     * @return {@code true} if the straight walk is clear for the unit, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public boolean isClear(@NotNull Unit unit, int fromX, int fromY, int toX, int toY) {
        UnitBounds attachedBounds = requireAttached(this.bounds);
        int left = attachedBounds.getLeft(unit) - unit.getPositionX() - CLEAR_MARGIN;
        int top = attachedBounds.getTop(unit) - unit.getPositionY() - CLEAR_MARGIN;
        int right = attachedBounds.getRight(unit) - unit.getPositionX() + CLEAR_MARGIN;
        int bottom = attachedBounds.getBottom(unit) - unit.getPositionY() + CLEAR_MARGIN;

        this.collectObstacles(unit, Math.min(fromX, toX) + left, Math.min(fromY, toY) + top,
                              Math.max(fromX, toX) + right, Math.max(fromY, toY) + bottom);

        if (this.obstacles.isFull()) {
            return false;
        }

        int changeX = toX - fromX;
        int changeY = toY - fromY;
        int steps = Math.max(1, (Math.max(Math.abs(changeX), Math.abs(changeY)) + SAMPLE_DISTANCE - 1) / SAMPLE_DISTANCE);

        for (int step = 1; step <= steps; step++) {
            int x = fromX + (int) ((long) changeX * step / steps);
            int y = fromY + (int) ((long) changeY * step / steps);

            if (this.isBoxBlocked(unit, x + left, y + top, x + right, y + bottom)) {
                return false;
            }
        }

        return true;
    }

    /**
     * Checks whether the collision box of a unit at a position lies on the map and covers, along its edges, only walk cells its movement
     * layer passes.
     *
     * @param unit the unit
     * @param x    the x coordinate of the position
     * @param y    the y coordinate of the position
     * @return {@code true} if the ground under the box is passable, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isOnPassableGround(@NotNull Unit unit, int x, int y) {
        UnitBounds attachedBounds = requireAttached(this.bounds);
        int changeX = x - unit.getPositionX();
        int changeY = y - unit.getPositionY();

        return !this.isGroundBlocked(unit, attachedBounds.getLeft(unit) + changeX, attachedBounds.getTop(unit) + changeY,
                                     attachedBounds.getRight(unit) + changeX, attachedBounds.getBottom(unit) + changeY);
    }

    /**
     * Runs this phase of the current tick.
     * <p>
     * Reads the structures for the queries until the end of the next tick; the phase is the last of a tick.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        this.updateStructures();
    }

    /**
     * Rebuilds the local state from the shared state just read from a snapshot.
     * <p>
     * Reads the structures and the clearance again at once, so that a restored game answers as one that ran on.
     */
    @Override
    public void rebuildLocalState() {
        this.resizeStructures(this.structurePlaced.length);
        this.createGrids();
        this.updateStructures();
    }

    /**
     * Reads the structures of a game whose map was just populated, before anything asks for a path.
     *
     * @throws IllegalStateException if the system is not attached
     */
    public void readStructures() {
        this.updateStructures();
    }

    /**
     * Keeps the path of a unit to a destination or searches a new one, and ends a way around that is over.
     *
     * @return {@code true} if the unit has a path afterwards, {@code false} if it reached the end of a path that stops short of its destination
     */
    private boolean findPath(@NotNull ClearanceGrid grid, @NotNull Unit unit, int targetX, int targetY) {
        BooleanColumn having = requireAttached(this.hasPath);
        int index = unit.getIndex();
        int requirement = this.findRequirement(grid, unit, PATH_MARGIN);
        boolean usable = having.get(index);

        if (usable && (requireAttached(this.targetX).get(index) != targetX || requireAttached(this.targetY).get(index) != targetY)) {
            usable = this.retarget(grid, unit, targetX, targetY, requirement);
        }

        if (usable && requireAttached(this.signatures).get(index) != this.signature) {
            usable = this.isPathValid(grid, unit, requirement - KEEP_TOLERANCE);
            requireAttached(this.signatures).set(index, this.signature);
        }

        if (usable) {
            int current = this.advance(grid, unit, requirement);
            int last = requireAttached(this.counts).get(index) - 1;
            int pathFlags = requireAttached(this.flags).get(index);
            boolean arrived = current == last && this.isNear(unit, current, ARRIVAL_DISTANCE);

            if (arrived && (pathFlags & SHORT_END) != 0) {
                having.set(index, false);
                requireAttached(this.detours).set(index, false);

                return false;
            }

            boolean openLeg = current == last && (pathFlags & OPEN_END) != 0;
            boolean onRoom = grid.getClearance(grid.findCell(unit.getPositionX(), unit.getPositionY())) > 0;

            if (arrived && (pathFlags & TRUNCATED) != 0 ||
                !openLeg && onRoom && (requireAttached(this.game).getTick() + index) % LEG_CHECK_TICKS == 0 &&
                !grid.isSegmentClear(unit.getPositionX(), unit.getPositionY(),
                                     this.getStoredX(index, current), this.getStoredY(index, current), requirement - KEEP_TOLERANCE)) {
                usable = false;
            }
        }

        if (!usable && !this.plan(grid, unit, targetX, targetY, requirement)) {
            having.set(index, false);
            requireAttached(this.detours).set(index, false);

            return false;
        }

        this.updateDetour(unit, targetX, targetY);

        return true;
    }

    /**
     * Searches a new path for a unit and stores it. A unit with no room to start from near its position, deep on a structure or on blocked
     * ground, heads straight for its destination until it stands where a search can start.
     *
     * @return {@code true} if the unit has a path afterwards, {@code false} if it is at the end of a path that stops short of its destination
     */
    private boolean plan(@NotNull ClearanceGrid grid, @NotNull Unit unit, int destinationX, int destinationY, int requirement) {
        int index = unit.getIndex();

        boolean found = this.search.search(grid, unit.getPositionX(), unit.getPositionY(), destinationX, destinationY, requirement);
        int count = found ? this.search.getWaypointCount() : 0;
        int lastX = found ? this.search.getWaypointX(count - 1) : unit.getPositionX();
        int lastY = found ? this.search.getWaypointY(count - 1) : unit.getPositionY();
        int pathFlags = 0;
        boolean reached = found && lastX == destinationX && lastY == destinationY;

        if (!reached) {
            boolean onObstacle = this.isOnObstacle(unit, destinationX, destinationY);

            if (!found || this.search.isComplete() && (onObstacle || this.isClear(unit, lastX, lastY, destinationX, destinationY))) {
                pathFlags = onObstacle ? OPEN_END : 0;
                count++;
            } else {
                pathFlags = SHORT_END;
            }
        }

        if (count > WAYPOINT_CAPACITY) {
            pathFlags = TRUNCATED;
            count     = WAYPOINT_CAPACITY;
        }

        for (int position = 0; position < count; position++) {
            boolean destination = position == (found ? this.search.getWaypointCount() : 0);

            requireAttached(this.waypointsX).set(index, position, destination ? destinationX : this.search.getWaypointX(position));
            requireAttached(this.waypointsY).set(index, position, destination ? destinationY : this.search.getWaypointY(position));
        }

        requireAttached(this.hasPath).set(index, true);
        requireAttached(this.flags).set(index, pathFlags);
        requireAttached(this.targetX).set(index, destinationX);
        requireAttached(this.targetY).set(index, destinationY);
        requireAttached(this.counts).set(index, count);
        requireAttached(this.indexes).set(index, 0);
        requireAttached(this.signatures).set(index, this.signature);

        int current = this.advance(grid, unit, requirement);

        return !((pathFlags & SHORT_END) != 0 && current == count - 1 && this.isNear(unit, current, ARRIVAL_DISTANCE));
    }

    /**
     * Moves the end of a path to a new destination near the old one if the path ends at the old destination, the new one leaves the unit's box
     * room and the last leg reaches it with room.
     *
     * @return {@code true} if the path ends at the new destination, {@code false} if the unit needs a new path
     */
    private boolean retarget(@NotNull ClearanceGrid grid, @NotNull Unit unit, int destinationX, int destinationY, int requirement) {
        int index = unit.getIndex();
        int last = requireAttached(this.counts).get(index) - 1;

        if (requireAttached(this.flags).get(index) != 0 ||
            Math.abs(requireAttached(this.targetX).get(index) - destinationX) > LOOKAHEAD_DISTANCE ||
            Math.abs(requireAttached(this.targetY).get(index) - destinationY) > LOOKAHEAD_DISTANCE ||
            grid.getClearance(grid.findCell(destinationX, destinationY)) < requirement) {
            return false;
        }

        boolean onLastLeg = requireAttached(this.indexes).get(index) >= last;
        int legX = onLastLeg ? unit.getPositionX() : this.getStoredX(index, last - 1);
        int legY = onLastLeg ? unit.getPositionY() : this.getStoredY(index, last - 1);

        if (!grid.isSegmentClear(legX, legY, destinationX, destinationY, requirement)) {
            return false;
        }

        requireAttached(this.waypointsX).set(index, last, destinationX);
        requireAttached(this.waypointsY).set(index, last, destinationY);
        requireAttached(this.targetX).set(index, destinationX);
        requireAttached(this.targetY).set(index, destinationY);

        return true;
    }

    /**
     * Checks whether the rest of a path still keeps the unit's room after a structure change and is not much longer than the straight
     * distance to its end.
     */
    private boolean isPathValid(@NotNull ClearanceGrid grid, @NotNull Unit unit, int requirement) {
        int index = unit.getIndex();
        int last = requireAttached(this.counts).get(index) - 1;
        boolean openEnd = (requireAttached(this.flags).get(index) & OPEN_END) != 0;
        int fromX = unit.getPositionX();
        int fromY = unit.getPositionY();
        long length = 0;

        for (int position = requireAttached(this.indexes).get(index); position <= last; position++) {
            int x = this.getStoredX(index, position);
            int y = this.getStoredY(index, position);

            if (!(openEnd && position == last) && !grid.isSegmentClear(fromX, fromY, x, y, requirement)) {
                return false;
            }

            length += DistanceUtils.sqrt((long) (x - fromX) * (x - fromX) + (long) (y - fromY) * (y - fromY));
            fromX = x;
            fromY = y;
        }

        long straightX = fromX - unit.getPositionX();
        long straightY = fromY - unit.getPositionY();

        return length * PERCENT <= DistanceUtils.sqrt(straightX * straightX + straightY * straightY) * DETOUR_PERCENT + LOOKAHEAD_DISTANCE * PERCENT;
    }

    /**
     * Advances a unit's path past the waypoints it reached: within the arrival distance of the current waypoint, or within the lookahead
     * distance if the line to the next one keeps the unit's room.
     *
     * @return the current waypoint afterwards
     */
    private int advance(@NotNull ClearanceGrid grid, @NotNull Unit unit, int requirement) {
        int index = unit.getIndex();
        int current = requireAttached(this.indexes).get(index);
        int last = requireAttached(this.counts).get(index) - 1;
        boolean openEnd = (requireAttached(this.flags).get(index) & OPEN_END) != 0;

        while (current < last) {
            if (!this.isNear(unit, current, ARRIVAL_DISTANCE) &&
                !(this.isNear(unit, current, LOOKAHEAD_DISTANCE) && !(openEnd && current + 1 == last) &&
                  grid.isSegmentClear(unit.getPositionX(), unit.getPositionY(),
                                      this.getStoredX(index, current + 1), this.getStoredY(index, current + 1), requirement))) {
                break;
            }

            current++;
        }

        requireAttached(this.indexes).set(index, current);

        return current;
    }

    private boolean isNear(@NotNull Unit unit, int position, int distance) {
        int index = unit.getIndex();

        return Math.abs(this.getStoredX(index, position) - unit.getPositionX()) <= distance &&
               Math.abs(this.getStoredY(index, position) - unit.getPositionY()) <= distance;
    }

    private int getStoredX(int index, int position) {
        return requireAttached(this.waypointsX).get(index, position);
    }

    private int getStoredY(int index, int position) {
        return requireAttached(this.waypointsY).get(index, position);
    }

    /**
     * Returns the clearance a unit needs for its box with some room on every side.
     */
    private int findRequirement(@NotNull ClearanceGrid grid, @NotNull Unit unit, int margin) {
        UnitBounds attachedBounds = requireAttached(this.bounds);
        int x = unit.getPositionX();
        int y = unit.getPositionY();
        int extent = Math.max(Math.max(x - attachedBounds.getLeft(unit), attachedBounds.getRight(unit) - x),
                              Math.max(y - attachedBounds.getTop(unit), attachedBounds.getBottom(unit) - y));

        return grid.findRequirement(extent, margin);
    }

    /**
     * Returns the clearance of the movement layer of a unit, or {@code null} for a layer without pathing. Reads the structures if none were
     * read since the game was created or the unit pool grew.
     */
    private @Nullable ClearanceGrid findGrid(@NotNull Unit unit) {
        UnitType type = unit.findType();
        UnitLayerRules rules = requireAttached(this.layerRules);

        if (type == null || !rules.hasPathing(type)) {
            return null;
        }

        int layer = rules.getLayerIndex(type);
        ClearanceGrid grid = layer < this.grids.length ? this.grids[layer] : null;

        if (grid != null && !this.structuresRead) {
            this.updateStructures();
        }

        return grid;
    }

    /**
     * Creates the clearance of every movement layer with pathing over the walk grid of the terrain.
     */
    private void createGrids() {
        Game attachedGame = requireAttached(this.game);
        GameTerrain attachedTerrain = this.terrain;
        TypeRegistry<MovementLayer> layers = attachedGame.getContent().getDefinition().getTypes(MovementLayer.KIND);
        TypeTable<MovementLayer> layerTable = attachedGame.getContent().getTable(MovementLayer.KIND);

        this.grids = new ClearanceGrid[layers.getCount()];
        this.areas = new GroundAreas[layers.getCount()];

        if (attachedTerrain == null) {
            return;
        }

        GridTopology walkGrid = attachedTerrain.getWalkGrid();

        for (int index = 0; index < layers.getCount(); index++) {
            if (layerTable.get(MovementLayerProperties.PATHING, layers.get(index))) {
                TerrainLayer passability = attachedTerrain.findPassability(layers.get(index));
                ClearanceGrid grid = new ClearanceGrid(walkGrid, passability);

                this.grids[index] = grid;
                this.areas[index] = new GroundAreas(walkGrid, grid);
            }
        }
    }

    /**
     * Resizes the structure slots and forgets every structure until they are read again.
     */
    private void resizeStructures(int slotCount) {
        for (ClearanceGrid grid : this.grids) {
            if (grid != null) {
                for (int slot = 0; slot < this.structurePlaced.length; slot++) {
                    if (this.structurePlaced[slot]) {
                        grid.removeStructure(this.structureLeft[slot], this.structureTop[slot],
                                             this.structureRight[slot], this.structureBottom[slot]);
                    }
                }
            }
        }

        this.structuresRead  = false;
        this.signature       = 0;
        this.structurePlaced = new boolean[slotCount];
        this.structureLeft   = new int[slotCount];
        this.structureTop    = new int[slotCount];
        this.structureRight  = new int[slotCount];
        this.structureBottom = new int[slotCount];
    }

    /**
     * Reads the obstacles of the unit pool into the clearance of every layer, keeps the sum of their boxes and computes the clearance again
     * where it changed.
     */
    private void updateStructures() {
        Game attachedGame = requireAttached(this.game);
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);
        UnitBounds attachedBounds = requireAttached(this.bounds);
        int indexBase = pool.getIndexBase();

        this.structuresRead = true;

        for (int slot = 0; slot < this.structurePlaced.length; slot++) {
            int index = slot + indexBase;
            Unit unit = index < pool.getCapacity() + indexBase && pool.isAllocated(index) ? pool.get(index) : null;
            boolean placed = unit != null && this.isStructure(unit);
            int left = placed ? attachedBounds.getLeft(unit) : 0;
            int top = placed ? attachedBounds.getTop(unit) : 0;
            int right = placed ? attachedBounds.getRight(unit) : 0;
            int bottom = placed ? attachedBounds.getBottom(unit) : 0;

            if (placed == this.structurePlaced[slot] && left == this.structureLeft[slot] && top == this.structureTop[slot] &&
                right == this.structureRight[slot] && bottom == this.structureBottom[slot]) {
                continue;
            }

            for (ClearanceGrid grid : this.grids) {
                if (grid != null && this.structurePlaced[slot]) {
                    grid.removeStructure(this.structureLeft[slot], this.structureTop[slot], this.structureRight[slot], this.structureBottom[slot]);
                }

                if (grid != null && placed) {
                    grid.addStructure(left, top, right, bottom);
                }
            }

            if (this.structurePlaced[slot]) {
                this.signature -= this.mix(slot, this.structureLeft[slot], this.structureTop[slot],
                                           this.structureRight[slot], this.structureBottom[slot]);
            }

            if (placed) {
                this.signature += this.mix(slot, left, top, right, bottom);
            }

            this.structurePlaced[slot] = placed;
            this.structureLeft[slot]   = left;
            this.structureTop[slot]    = top;
            this.structureRight[slot]  = right;
            this.structureBottom[slot] = bottom;
        }

        for (ClearanceGrid grid : this.grids) {
            if (grid != null) {
                grid.update();
            }
        }
    }

    private int mix(int slot, int left, int top, int right, int bottom) {
        int value = slot * SLOT_MULTIPLIER;

        value = (value ^ left) * LEFT_MULTIPLIER;
        value = (value ^ top) * TOP_MULTIPLIER;
        value = (value ^ right) * RIGHT_MULTIPLIER;
        value = (value ^ bottom) * BOTTOM_MULTIPLIER;

        return value ^ (value >>> MIX_SHIFT);
    }

    private boolean isStructure(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null && unit.isInGame() && requireAttached(this.bounds).isPlaced(unit) && requireAttached(this.layerRules).isObstacle(type);
    }

    /**
     * Checks whether a point lies in the box of an obstacle of the movement layer of a unit.
     */
    private boolean isOnObstacle(@NotNull Unit unit, int x, int y) {
        this.collectObstacles(unit, x, y, x, y);

        return !this.obstacles.isEmpty();
    }

    /**
     * Ends the way around of a unit that reached it, whose time for it is over or whose destination changed.
     */
    private void updateDetour(@NotNull Unit unit, int targetX, int targetY) {
        BooleanColumn detouring = requireAttached(this.detours);
        int index = unit.getIndex();

        if (!detouring.get(index)) {
            return;
        }

        if (this.isAtDetour(unit) || requireAttached(this.game).getTick() >= requireAttached(this.detourUntil).get(index) ||
            requireAttached(this.detourTargetX).get(index) != targetX || requireAttached(this.detourTargetY).get(index) != targetY) {
            detouring.set(index, false);
        }
    }

    /**
     * Collects the obstacles of the movement layer of a unit whose bounds meet a rectangle, growing the list to the number of units.
     */
    private void collectObstacles(@NotNull Unit unit, int left, int top, int right, int bottom) {
        this.obstacles.ensureCapacity(requireAttached(this.game).getPool(Unit.KIND).getCapacity());
        this.searchedUnit = unit;

        try {
            requireAttached(this.spatialIndex).findInRectangle(left, top, right, bottom, this.obstacleFilter, this.obstacles);
        } finally {
            this.searchedUnit = null;
        }
    }

    private boolean isObstacle(@NotNull Unit other) {
        Unit unit = this.searchedUnit;
        UnitType type = other.findType();
        UnitLayerRules rules = requireAttached(this.layerRules);

        return unit != null && other != unit && requireAttached(this.bounds).isPlaced(other) && rules.isObstacle(type) &&
               rules.isColliding(unit.findType(), type);
    }

    /**
     * Checks whether a box at one position of a line meets a collected obstacle or lies on a walk cell, along its edges, that the movement
     * layer of the unit does not pass.
     */
    private boolean isBoxBlocked(@NotNull Unit unit, int left, int top, int right, int bottom) {
        UnitBounds attachedBounds = requireAttached(this.bounds);

        for (int position = 0; position < this.obstacles.size(); position++) {
            Unit obstacle = this.obstacles.get(position);

            if (attachedBounds.getLeft(obstacle) <= right && attachedBounds.getRight(obstacle) >= left &&
                attachedBounds.getTop(obstacle) <= bottom && attachedBounds.getBottom(obstacle) >= top) {
                return true;
            }
        }

        return this.isGroundBlocked(unit, left, top, right, bottom);
    }

    /**
     * Checks whether a box lies off the map or on a walk cell, along its edges, that the movement layer of a unit does not pass.
     */
    private boolean isGroundBlocked(@NotNull Unit unit, int left, int top, int right, int bottom) {
        GameTerrain attachedTerrain = this.terrain;
        UnitType type = unit.findType();
        UnitLayerRules rules = requireAttached(this.layerRules);

        if (attachedTerrain == null || type == null || !rules.hasPathing(type)) {
            return false;
        }

        GridTopology walkGrid = attachedTerrain.getWalkGrid();
        MovementLayer layer = requireAttached(this.game).getContent().getDefinition().getTypes(MovementLayer.KIND).get(rules.getLayerIndex(type));
        TerrainLayer passability = attachedTerrain.findPassability(layer);

        if (passability == null || left < 0 || top < 0 || right >= walkGrid.getWorldWidth() || bottom >= walkGrid.getWorldHeight()) {
            return true;
        }

        int firstColumn = left / walkGrid.getCellWidth();
        int lastColumn = right / walkGrid.getCellWidth();
        int firstRow = top / walkGrid.getCellHeight();
        int lastRow = bottom / walkGrid.getCellHeight();

        for (int column = firstColumn; column <= lastColumn; column++) {
            if (!passability.isSet(column, firstRow) || !passability.isSet(column, lastRow)) {
                return true;
            }
        }

        for (int row = firstRow; row <= lastRow; row++) {
            if (!passability.isSet(firstColumn, row) || !passability.isSet(lastColumn, row)) {
                return true;
            }
        }

        return false;
    }
}
