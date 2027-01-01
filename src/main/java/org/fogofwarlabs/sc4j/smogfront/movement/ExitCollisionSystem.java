package org.fogofwarlabs.sc4j.smogfront.movement;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.collision.StandardCollisionSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.value.CollisionShape;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.production.RallyPoints;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The engine default collision system, which puts the unit a structure made down on the side of the structure where the unit is going and
 * keeps standing units in place.
 * <p>
 * A search for a free position for a unit that comes out of a structure starts at the point beside the structure's collision box that is
 * nearest to where the unit goes, {@value #EXIT_GAP} world units away from the box: the building site of the structure's front queue entry
 * ({@link DeploySites#findQueuedSite}), else the structure's rally point, else the middle of the map.
 * <p>
 * A unit that stands ({@link TrafficSystem#isStanding}) is not pushed ({@link #isPushable}): a moving unit is pushed off it and steers around it.
 * <p>
 * Determinism contract: the system adds no random value and no allocation to the engine default system.
 */
public final class ExitCollisionSystem extends StandardCollisionSystem {
    /**
     * The free space between a structure and the unit it made, in world units.
     */
    public static final int EXIT_GAP = 4;

    private static final int HALF = 2;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The collision system is not attached.");
        }

        return value;
    }

    private final @NotNull MutablePoint rallyPoint;
    private final @NotNull MutablePoint exit;

    private @Nullable Game game;

    /**
     * Creates an {@link ExitCollisionSystem} instance.
     *
     * @param searchDistance the largest distance in world units from the requested position at which a free position is searched
     */
    public ExitCollisionSystem(int searchDistance) {
        super(searchDistance);

        this.rallyPoint = new MutablePoint();
        this.exit       = new MutablePoint();

        this.game = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        super.attach(game);

        this.game = game;
    }


    /**
     * Checks whether the phase pushes a unit when it overlaps another.
     *
     * @param unit the unit
     * @return {@code true} if the engine default system pushes the unit and the unit does not stand, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public boolean isPushable(@NotNull Unit unit) {
        return super.isPushable(unit) && !requireAttached(this.game).getSystem(TrafficSystem.KEY).isStanding(unit);
    }

    /**
     * Finds a free position for a unit that comes out of another unit near a position, such as a unit a producer makes or a unit that exits a
     * container ({@link org.fogofwarlabs.sc4j.engine.lifecycle.UnitLifecycle#exitContainer}): a position the unit can stand at, within the
     * implementation's search area.
     * <p>
     * A search for a unit that comes out of a structure starts beside the structure on the side of the building site of its front queue entry,
     * else of its rally point, else of the middle of the map. A search with any other source, or without a free position there, is one around
     * the position without a source.
     *
     * @param unit     the unit to put down
     * @param x        the x coordinate to search around
     * @param y        the y coordinate to search around
     * @param source   the unit the unit comes out of, or {@code null} for none
     * @param position receives the found position
     * @return {@code true} if a free position was found and written, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public boolean findFreePosition(@NotNull Unit unit, int x, int y, @Nullable Unit source, @NotNull MutablePoint position) {
        if (source != null && requireAttached(this.game).getSystem(TrafficSystem.KEY).isStructure(source) &&
            this.findExit(source, unit, this.exit) && this.findFreePosition(unit, this.exit.getX(), this.exit.getY(), position)) {
            return true;
        }

        return this.findFreePosition(unit, x, y, position);
    }


    /**
     * Finds the position beside a structure where a unit it made leaves it: the position nearest to the building site of the structure's
     * front queue entry, else to its rally point, else to the middle of the map, at which the collision box of the unit lies the exit gap
     * away from that of the structure.
     *
     * @return {@code true} if the position was written, {@code false} for a unit without type
     */
    private boolean findExit(@NotNull Unit producer, @NotNull Unit unit, @NotNull MutablePoint position) {
        Game attachedGame = requireAttached(this.game);
        UnitBounds bounds = attachedGame.getUnitBounds();
        UnitType type = unit.findType();

        if (type == null) {
            return false;
        }

        if (!attachedGame.getSystem(DeploySites.KEY).findQueuedSite(producer, 0, this.rallyPoint) &&
            !attachedGame.getSystem(RallyPoints.KEY).getRallyPoint(producer, this.rallyPoint)) {
            GameTerrain terrain = attachedGame.findTerrain();
            GridTopology grid = terrain != null ? terrain.getWalkGrid() : null;

            if (grid == null) {
                return false;
            }

            this.rallyPoint.set(grid.getWorldWidth() / HALF, grid.getWorldHeight() / HALF);
        }

        CollisionShape shape = attachedGame.getContent().getTable(UnitType.KIND).get(UnitProperties.COLLISION, type);
        int left = bounds.getLeft(producer) - shape.getRight() - 1 - EXIT_GAP;
        int top = bounds.getTop(producer) - shape.getDown() - 1 - EXIT_GAP;
        int right = bounds.getRight(producer) + shape.getLeft() + 1 + EXIT_GAP;
        int bottom = bounds.getBottom(producer) + shape.getUp() + 1 + EXIT_GAP;
        int x = Math.max(left, Math.min(right, this.rallyPoint.getX()));
        int y = Math.max(top, Math.min(bottom, this.rallyPoint.getY()));

        if (x > left && x < right && y > top && y < bottom) {
            int nearest = Math.min(Math.min(x - left, right - x), Math.min(y - top, bottom - y));

            if (nearest == x - left) {
                x = left;
            } else if (nearest == right - x) {
                x = right;
            } else if (nearest == y - top) {
                y = top;
            } else {
                y = bottom;
            }
        }

        position.set(x, y);

        return true;
    }
}
