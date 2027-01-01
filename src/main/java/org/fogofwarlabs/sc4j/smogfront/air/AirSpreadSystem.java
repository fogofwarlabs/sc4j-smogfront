package org.fogofwarlabs.sc4j.smogfront.air;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.smogfront.movement.DistanceUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Spreads the air units that rest: an air unit that stands at its destination drifts away from the other resting air units closer than its
 * spacing, by at most {@value #DRIFT} world units a tick, until they keep it. Air units that move may overlap.
 * <p>
 * The spacing of two air units is the sum of their radii, the radius of a unit being half the smaller side of its box. Each unit of a pair
 * takes half of the missing distance, straight away from the other one; two units closer than a quarter of their spacing part along one of
 * {@value #DIRECTIONS} directions chosen by their indexes, in opposite directions, so that units that arrive on one point spread over the
 * plane and not along a line. The drift moves the destination, the waypoint and the direction target of the unit with it, so that the unit
 * still stands at its destination, and stops at the edge of the map. A drift below one world unit is not taken, so that a spread group comes
 * to rest.
 * <p>
 * Determinism contract: the system keeps no state between ticks, draws no random value, visits the units in pool order, finds the units
 * around in spatial index order and allocates only when the unit pool grows.
 */
public final class AirSpreadSystem implements GameSystem, TickPhase {
    /**
     * The key of the air spread system of a game.
     */
    public static final @NotNull SystemKey<AirSpreadSystem> KEY = SystemKey.of("smogfront.air-spread", AirSpreadSystem.class);

    /**
     * The most world units a resting air unit drifts in one tick.
     */
    public static final int DRIFT = 2;
    /**
     * The number of directions two air units at the same position part along.
     */
    public static final int DIRECTIONS = 16;

    private static final int SCALE = 64;
    private static final int HALF = 2;
    private static final int NEAR_PARTS = 4;

    private static final int LOW_FACTOR = 0x9E3779B1;
    private static final int HIGH_FACTOR = 0x85EBCA6B;
    private static final int MIX_SHIFT = 13;

    private static final int @NotNull [] DIRECTION_X = {64, 59, 45, 24, 0, -24, -45, -59, -64, -59, -45, -24, 0, 24, 45, 59};
    private static final int @NotNull [] DIRECTION_Y = {0, 24, 45, 59, 64, 59, 45, 24, 0, -24, -45, -59, -64, -59, -45, -24};

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The air spread system is not attached.");
        }

        return value;
    }


    private final @NotNull UnitFilter restingFilter;
    private final @NotNull UnitList found;

    private @Nullable Unit searchedUnit;

    private @Nullable Game game;
    private @Nullable TypeTable<UnitType> unitTable;
    private @Nullable UnitBounds bounds;

    /**
     * Creates an {@link AirSpreadSystem} instance. It reads nothing from a game until it is attached.
     */
    public AirSpreadSystem() {
        this.restingFilter = this::isRestingNeighbour;
        this.found         = new UnitList(1);

        this.searchedUnit = null;

        this.game      = null;
        this.unitTable = null;
        this.bounds    = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.game      = game;
        this.unitTable = game.getContent().getTable(UnitType.KIND);
        this.bounds    = game.getUnitBounds();
    }

    /**
     * Runs this phase of the current tick.
     * <p>
     * Lets every resting air unit, in pool order, drift away from the resting air units closer than its spacing.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        this.found.ensureCapacity(pool.getCapacity());

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (this.isResting(unit)) {
                this.spread(game, unit);
            }
        }
    }

    /**
     * Moves a resting air unit away from the resting air units closer than its spacing.
     */
    private void spread(@NotNull Game game, @NotNull Unit unit) {
        int radius = this.getRadius(unit);
        int x = unit.getPositionX();
        int y = unit.getPositionY();

        this.searchedUnit = unit;

        try {
            game.getSystem(SpatialIndex.KEY).findInRectangle(x - radius, y - radius, x + radius, y + radius, this.restingFilter, this.found);
        } finally {
            this.searchedUnit = null;
        }

        long pushX = 0;
        long pushY = 0;

        for (int position = 0; position < this.found.size(); position++) {
            Unit other = this.found.get(position);
            long changeX = x - other.getPositionX();
            long changeY = y - other.getPositionY();
            long distance = DistanceUtils.sqrt(changeX * changeX + changeY * changeY);
            long spacing = radius + this.getRadius(other);
            long missing = spacing - distance;

            if (missing <= 0) {
                continue;
            }

            if (distance * NEAR_PARTS < spacing) {
                int low = Math.min(unit.getIndex(), other.getIndex());
                int high = Math.max(unit.getIndex(), other.getIndex());
                int mixed = low * LOW_FACTOR + high * HIGH_FACTOR;
                int direction = (mixed ^ mixed >>> MIX_SHIFT) & DIRECTIONS - 1;

                if (unit.getIndex() == high) {
                    direction = (direction + DIRECTIONS / HALF) % DIRECTIONS;
                }

                pushX += DIRECTION_X[direction] * missing / HALF;
                pushY += DIRECTION_Y[direction] * missing / HALF;
            } else {
                pushX += changeX * SCALE * missing / (distance * HALF);
                pushY += changeY * SCALE * missing / (distance * HALF);
            }
        }

        long length = DistanceUtils.sqrt(pushX * pushX + pushY * pushY);

        if (length < SCALE) {
            return;
        }

        long step = Math.min(length, (long) DRIFT * SCALE);
        int moveX = (int) (pushX * step / (length * SCALE));
        int moveY = (int) (pushY * step / (length * SCALE));
        GameTerrain terrain = game.findTerrain();

        if (terrain != null) {
            GridTopology walkGrid = terrain.getWalkGrid();

            moveX = Math.clamp(x + moveX, 0, walkGrid.getWorldWidth() - 1) - x;
            moveY = Math.clamp(y + moveY, 0, walkGrid.getWorldHeight() - 1) - y;
        }

        if (moveX != 0 || moveY != 0) {
            game.getSystem(MovementSystem.KEY).translate(unit, moveX, moveY);
        }
    }

    /**
     * Checks whether a unit is a resting air unit: an air unit in the game and placed that can move and stands at its destination.
     */
    private boolean isResting(@NotNull Unit unit) {
        UnitType type = unit.findType();
        Game attachedGame = requireAttached(this.game);
        MovementSystem movement = attachedGame.getSystem(MovementSystem.KEY);

        return type != null && unit.isInGame() && requireAttached(this.bounds).isPlaced(unit) &&
               AirProperties.isAirborne(requireAttached(this.unitTable), type) && movement.requireMotionState().getTopSpeed(unit) != 0 &&
               movement.isAtDestination(unit);
    }

    /**
     * Checks whether another unit is a resting air unit other than the searched unit.
     */
    private boolean isRestingNeighbour(@NotNull Unit other) {
        return other != this.searchedUnit && this.isResting(other);
    }

    /**
     * Returns the radius of a unit: half the smaller side of its box.
     */
    private int getRadius(@NotNull Unit unit) {
        UnitBounds attachedBounds = requireAttached(this.bounds);

        return Math.min(attachedBounds.getWidth(unit), attachedBounds.getHeight(unit)) / HALF;
    }
}
