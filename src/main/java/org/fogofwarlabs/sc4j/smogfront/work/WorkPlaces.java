package org.fogofwarlabs.sc4j.smogfront.work;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.collision.CollisionSystem;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityRefColumn;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the place each worker takes at the object it works at, a resource container, a drop-off or a device, and walks the worker there
 * ({@link #walk}).
 * <p>
 * The place lies on the outline around the object on which the bounds of the worker stand {@value #MARGIN} world units off the bounds of the
 * object. It is the point of the outline nearest to the worker, so a worker works at the side it comes from. If another worker of the same
 * object holds that point, or the worker cannot stand there, the worker takes the nearest free one of the {@value #NEIGHBOR_COUNT} points
 * to each side of it along the outline, one worker size apart. A worker is in reach of the object while the gap between their bounds is at
 * most {@value #REACH} world units, and it does not walk on once the gap is at most {@value #CLOSE_REACH}; its place is then where it
 * stands.
 * <p>
 * The system keeps the object, the place and the state of the walk of each worker in columns of the unit pool.
 * <p>
 * Determinism contract: the system draws no random value, visits units in pool order and allocates nothing after it is attached.
 */
public final class WorkPlaces implements GameSystem {
    /**
     * The key of the work places of a game.
     */
    public static final @NotNull SystemKey<WorkPlaces> KEY = SystemKey.of("smogfront.work-places", WorkPlaces.class);

    /**
     * The largest gap in world units between the bounds of a worker and an object at which the worker works at the object: one cell.
     */
    public static final int REACH = 32;
    /**
     * The largest gap in world units between the bounds of a worker and an object at which the worker does not walk on to its place.
     */
    public static final int CLOSE_REACH = 4;
    /**
     * The distance in world units between the bounds of an object and the bounds of a worker at its place.
     */
    public static final int MARGIN = 2;
    /**
     * The number of places to each side of the nearest one that a worker takes in its stead.
     */
    public static final int NEIGHBOR_COUNT = 3;
    /**
     * The number of times a worker whose walk ended out of reach of its object takes a place again.
     */
    public static final int RETRY_COUNT = 3;

    private static final int NONE = 0;
    private static final int ARRIVED = 1;
    private static final int FIRST_WALK = 2;
    private static final int LAST_WALK = FIRST_WALK + RETRY_COUNT;

    private static final int CANDIDATE_COUNT = 2 * NEIGHBOR_COUNT + 1;
    private static final int HALF = 2;

    private static final @NotNull ColumnKey<EntityRefColumn<Unit>> OBJECT = EntityRefColumn.key("smogfront.work.place-object", Unit.KIND,
                                                                                                ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> PLACE_X = ColumnKey.ofInt("smogfront.work.place-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> PLACE_Y = ColumnKey.ofInt("smogfront.work.place-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> STATE = ColumnKey.ofInt("smogfront.work.place-state", NONE, ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The work places are not attached.");
        }

        return value;
    }

    /**
     * Finds the position along an outline, clockwise from its top left corner, of the point of the outline nearest to a point.
     */
    private static int findOutlinePosition(int x, int y, int left, int top, int right, int bottom) {
        int nearX = Math.max(left, Math.min(right, x));
        int nearY = Math.max(top, Math.min(bottom, y));
        int toLeft = nearX - left;
        int toTop = nearY - top;
        int toRight = right - nearX;
        int toBottom = bottom - nearY;
        int nearest = Math.min(Math.min(toLeft, toRight), Math.min(toTop, toBottom));

        if (nearest == toTop) {
            return toLeft;
        }

        if (nearest == toRight) {
            return right - left + toTop;
        }

        if (nearest == toBottom) {
            return right - left + bottom - top + toRight;
        }

        return HALF * (right - left) + bottom - top + toBottom;
    }

    /**
     * Sets a point to the point of an outline at a position along it, clockwise from its top left corner.
     */
    private static void setOutlinePoint(int position, int left, int top, int right, int bottom, @NotNull MutablePoint point) {
        int width = right - left;
        int height = bottom - top;
        int rest = Math.floorMod(position, HALF * (width + height));

        if (rest < width) {
            point.set(left + rest, top);
        } else if (rest < width + height) {
            point.set(right, top + rest - width);
        } else if (rest < HALF * width + height) {
            point.set(right - (rest - width - height), bottom);
        } else {
            point.set(left, bottom - (rest - HALF * width - height));
        }
    }


    private final @NotNull MutablePoint scratchPoint;
    private final @NotNull MutablePoint scratchFree;

    private final int @NotNull [] candidateX;
    private final int @NotNull [] candidateY;
    private final boolean @NotNull [] candidateTaken;

    private @Nullable Game game;

    private @Nullable EntityRefColumn<Unit> objects;
    private @Nullable IntColumn placeX;
    private @Nullable IntColumn placeY;
    private @Nullable IntColumn states;

    /**
     * Creates a {@link WorkPlaces} instance.
     */
    public WorkPlaces() {
        this.scratchPoint = new MutablePoint();
        this.scratchFree  = new MutablePoint();

        this.candidateX     = new int[CANDIDATE_COUNT];
        this.candidateY     = new int[CANDIDATE_COUNT];
        this.candidateTaken = new boolean[CANDIDATE_COUNT];

        this.game = null;

        this.objects = null;
        this.placeX  = null;
        this.placeY  = null;
        this.states  = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the object, the place and the state of the walk of each worker.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, OBJECT);
        registrar.addColumn(Unit.KIND, PLACE_X);
        registrar.addColumn(Unit.KIND, PLACE_Y);
        registrar.addColumn(Unit.KIND, STATE);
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

        this.objects = pool.getColumn(OBJECT);
        this.placeX  = pool.getColumn(PLACE_X);
        this.placeY  = pool.getColumn(PLACE_Y);
        this.states  = pool.getColumn(STATE);
    }


    /**
     * Checks whether a worker stands in reach of an object.
     *
     * @param worker the worker
     * @param object the object
     * @return {@code true} if the gap between the bounds of the two is at most {@value #REACH} world units, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isInReach(@NotNull Unit worker, @NotNull Unit object) {
        return requireAttached(this.game).getUnitBounds().getGap(worker, object) <= REACH;
    }

    /**
     * Forgets the place of a worker, so that its next walk takes a place by where the worker then stands.
     *
     * @param worker the worker
     * @throws IllegalStateException if the system is not attached
     */
    public void reset(@NotNull Unit worker) {
        requireAttached(this.objects).set(worker.getIndex(), null);
        requireAttached(this.states).set(worker.getIndex(), NONE);
    }

    /**
     * Walks a worker to its place at an object for one tick. A worker without a place at the object takes one first. A worker whose walk
     * ended out of reach of the object takes a place again, up to {@value #RETRY_COUNT} times.
     *
     * @param worker the worker
     * @param object the object the worker works at
     * @return whether the worker stands at the object, is on its way or has no way to the object
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull ApproachState walk(@NotNull Unit worker, @NotNull Unit object) {
        Game attachedGame = requireAttached(this.game);
        EntityRefColumn<Unit> attachedObjects = requireAttached(this.objects);
        IntColumn attachedStates = requireAttached(this.states);
        MovementSystem movement = attachedGame.getSystem(MovementSystem.KEY);
        MotionState motion = movement.requireMotionState();

        int index = worker.getIndex();
        int gap = attachedGame.getUnitBounds().getGap(worker, object);

        if (attachedObjects.get(index) != object) {
            attachedObjects.set(index, object);
            attachedStates.set(index, NONE);
        }

        int state = attachedStates.get(index);

        if (state == ARRIVED) {
            if (gap <= REACH) {
                return ApproachState.ARRIVED;
            }

            state = NONE;
        }

        if (gap <= CLOSE_REACH) {
            if (motion.getCurrentSpeed(worker) != 0 || !movement.isAtDestination(worker)) {
                movement.stop(worker);
            }

            requireAttached(this.placeX).set(index, worker.getPositionX());
            requireAttached(this.placeY).set(index, worker.getPositionY());
            attachedStates.set(index, ARRIVED);

            return ApproachState.ARRIVED;
        }

        if (state >= FIRST_WALK) {
            if (!movement.isAtDestination(worker)) {
                return ApproachState.WALKING;
            }

            if (gap <= REACH) {
                attachedStates.set(index, ARRIVED);

                return ApproachState.ARRIVED;
            }

            if (state == LAST_WALK) {
                return ApproachState.NO_WAY;
            }
        }

        this.findPlace(worker, object, this.scratchPoint);

        int x = this.scratchPoint.getX();
        int y = this.scratchPoint.getY();

        if (!attachedGame.getSystem(PathfindingSystem.KEY).isReachable(worker, x, y)) {
            return ApproachState.NO_WAY;
        }

        requireAttached(this.placeX).set(index, x);
        requireAttached(this.placeY).set(index, y);
        attachedStates.set(index, state >= FIRST_WALK ? state + 1 : FIRST_WALK);
        movement.setDestination(worker, x, y);

        return ApproachState.WALKING;
    }

    /**
     * Finds the place a worker takes at an object by where the worker stands.
     */
    private void findPlace(@NotNull Unit worker, @NotNull Unit object, @NotNull MutablePoint place) {
        Game attachedGame = requireAttached(this.game);
        UnitBounds bounds = attachedGame.getUnitBounds();
        CollisionSystem collision = attachedGame.getSystem(CollisionSystem.KEY);

        int x = worker.getPositionX();
        int y = worker.getPositionY();
        int left = bounds.getLeft(object) - (bounds.getRight(worker) - x) - MARGIN;
        int top = bounds.getTop(object) - (bounds.getBottom(worker) - y) - MARGIN;
        int right = bounds.getRight(object) + (x - bounds.getLeft(worker)) + MARGIN;
        int bottom = bounds.getBottom(object) + (y - bounds.getTop(worker)) + MARGIN;

        int step = Math.max(bounds.getWidth(worker), bounds.getHeight(worker)) + MARGIN;
        int nearest = findOutlinePosition(x, y, left, top, right, bottom);
        int count = Math.min(CANDIDATE_COUNT, (right - left + bottom - top) / step);

        setOutlinePoint(nearest, left, top, right, bottom, place);

        for (int candidate = 0; candidate < count; candidate++) {
            int offset = (candidate + 1) / HALF * (candidate % HALF == 1 ? step : -step);

            setOutlinePoint(nearest + offset, left, top, right, bottom, this.scratchFree);

            this.candidateX[candidate]     = this.scratchFree.getX();
            this.candidateY[candidate]     = this.scratchFree.getY();
            this.candidateTaken[candidate] = false;
        }

        this.markTaken(worker, object, count, step);

        for (int candidate = 0; candidate < count; candidate++) {
            int pointX = this.candidateX[candidate];
            int pointY = this.candidateY[candidate];

            if (this.candidateTaken[candidate] || !collision.findFreePosition(worker, pointX, pointY, this.scratchFree)) {
                continue;
            }

            if (Math.abs(this.scratchFree.getX() - pointX) <= step / HALF && Math.abs(this.scratchFree.getY() - pointY) <= step / HALF) {
                place.set(this.scratchFree.getX(), this.scratchFree.getY());

                return;
            }
        }
    }

    /**
     * Marks the candidate places that another worker of the same object holds: one that stands at the object, or is on its way to its place,
     * and whose place lies less than a step from the candidate.
     */
    private void markTaken(@NotNull Unit worker, @NotNull Unit object, int count, int step) {
        Game attachedGame = requireAttached(this.game);
        EntityRefColumn<Unit> attachedObjects = requireAttached(this.objects);
        IntColumn attachedX = requireAttached(this.placeX);
        IntColumn attachedY = requireAttached(this.placeY);
        IntColumn attachedStates = requireAttached(this.states);
        MotionState motion = attachedGame.getSystem(MovementSystem.KEY).requireMotionState();
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            int index = other.getIndex();

            if (other == worker || !other.isInWorld() || attachedObjects.get(index) != object || attachedStates.get(index) == NONE) {
                continue;
            }

            int x = attachedX.get(index);
            int y = attachedY.get(index);
            boolean holds = motion.getMovementDestinationX(other) == x && motion.getMovementDestinationY(other) == y;

            if (attachedStates.get(index) == ARRIVED) {
                holds = this.isInReach(other, object);
            }

            if (!holds) {
                continue;
            }

            for (int candidate = 0; candidate < count; candidate++) {
                if (Math.abs(this.candidateX[candidate] - x) < step && Math.abs(this.candidateY[candidate] - y) < step) {
                    this.candidateTaken[candidate] = true;
                }
            }
        }
    }
}
