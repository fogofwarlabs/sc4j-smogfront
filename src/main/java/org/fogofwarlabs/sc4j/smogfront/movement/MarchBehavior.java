package org.fogofwarlabs.sc4j.smogfront.movement;

import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.jetbrains.annotations.NotNull;

/**
 * Moves a unit to a point or after another unit: the behavior of the move order.
 * <p>
 * A unit sent to a point takes a place of its own near the point ({@link TrafficSystem#beginTrip}), which becomes the target point of its
 * order, and goes there without stopping for anything on the way. It takes another place when a unit rests on its place as it comes near,
 * up to {@value TrafficSystem#YIELD_LIMIT} times, and then stops where it is. When it makes no progress, it takes another path and passes
 * the units in its way for a while, then takes a place nearer to itself, and stops where it is when that does not help or the place cannot
 * be reached. A unit sent to a unit that is no structure follows it and stays {@value #FOLLOW_DISTANCE} world units behind for as long as
 * the other unit is on the map.
 * <p>
 * Other behaviors that send a unit to a point use the trip of this behavior ({@link #depart}, {@link #travel}, {@link #resume}).
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class MarchBehavior implements OrderBehavior<OrderContext> {
    /**
     * The distance from its place within which a unit has arrived, in world units.
     */
    public static final int ARRIVAL_DISTANCE = 1;
    /**
     * The largest gap between a following unit and the unit it follows at which the follower stands still, in world units.
     */
    public static final int FOLLOW_DISTANCE = 24;

    private static final int PLACE_CHECK_INTERVAL = 4;
    private static final int PLACE_CHECK_SIZES = 3;

    private final @NotNull MutablePoint place;

    /**
     * Creates a {@link MarchBehavior} instance.
     */
    public MarchBehavior() {
        this.place = new MutablePoint();
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Sends the unit after the target unit of the order if that is no structure, else on its trip to the target point.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        TrafficSystem traffic = game.getSystem(TrafficSystem.KEY);
        Unit leader = context.getOrders().findOrderTargetUnit(unit);

        if (leader != null && leader != unit && leader.isInWorld() && !traffic.isStructure(leader)) {
            traffic.endTrip(unit);
            game.getSystem(MovementSystem.KEY).setTargetUnit(unit, leader);

            return;
        }

        context.getOrders().setOrderTargetUnit(unit, null);
        this.depart(context, unit);
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Keeps a following unit behind its leader and ends the order when the leader left the map; ends the order of a unit on a trip when the
     * trip is over.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        MovementSystem movement = game.getSystem(MovementSystem.KEY);
        Unit leader = context.getOrders().findOrderTargetUnit(unit);

        if (leader == null) {
            if (this.travel(context, unit)) {
                context.getOrders().finishOrder(unit);
            }

            return;
        }

        if (!leader.isInWorld()) {
            movement.stop(unit);
            context.getOrders().finishOrder(unit);
        } else if (game.getUnitBounds().getGap(unit, leader) <= FOLLOW_DISTANCE) {
            movement.stop(unit);
        } else {
            movement.setTargetUnit(unit, leader);
        }
    }


    /**
     * Sends a unit on its trip to the target point of its order: the unit heads for the point and takes its place near it in the next update
     * of its trip ({@link #travel}), when the units sent with it have started their trips too; the place then becomes the target point of the
     * order. A unit asked to step aside to the point ({@link TrafficSystem#isStepRequested}) heads for the point itself.
     *
     * @param context the context of the dispatch
     * @param unit    the unit
     */
    public void depart(@NotNull OrderContext context, @NotNull Unit unit) {
        OrderSystem orders = context.getOrders();
        TrafficSystem traffic = context.getGame().getSystem(TrafficSystem.KEY);
        int x = orders.getOrderTargetX(unit);
        int y = orders.getOrderTargetY(unit);

        if (traffic.isStepRequested(unit, x, y)) {
            traffic.beginStepAside(unit, x, y);
        } else {
            traffic.beginTrip(unit, x, y);
        }

        context.getGame().getSystem(MovementSystem.KEY).setDestination(unit, x, y);
    }

    /**
     * Sends a unit that left the way of its trip, such as for a fight, to its place again.
     *
     * @param context the context of the dispatch
     * @param unit    the unit
     */
    public void resume(@NotNull OrderContext context, @NotNull Unit unit) {
        TrafficSystem traffic = context.getGame().getSystem(TrafficSystem.KEY);

        if (traffic.isPending(unit)) {
            traffic.takePlace(unit, this.place);
        } else {
            traffic.retakePlace(unit, this.place);
        }

        this.head(context, unit);
    }

    /**
     * Runs the trip of a unit for one tick: gives a unit that waits for its place its place, and checks its arrival, its place and its
     * progress, except while the unit waits for a standing unit in its way or goes around it ({@link TrafficSystem#isRedirected}).
     *
     * @param context the context of the dispatch
     * @param unit    the unit
     * @return {@code true} if the trip is over and the unit stands, at its place or where it gave up, {@code false} while the unit travels
     */
    public boolean travel(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        MovementSystem movement = game.getSystem(MovementSystem.KEY);
        TrafficSystem traffic = game.getSystem(TrafficSystem.KEY);
        UnitBounds bounds = game.getUnitBounds();

        if (traffic.isPending(unit)) {
            traffic.takePlace(unit, this.place);
            this.head(context, unit);
        }

        if (traffic.isRedirected(unit)) {
            return false;
        }

        int placeX = orders.getOrderTargetX(unit);
        int placeY = orders.getOrderTargetY(unit);
        long distanceX = placeX - unit.getPositionX();
        long distanceY = placeY - unit.getPositionY();
        long distance = distanceX * distanceX + distanceY * distanceY;
        boolean over = distance <= (long) ARRIVAL_DISTANCE * ARRIVAL_DISTANCE || movement.isAtDestination(unit) ||
                       !game.getSystem(PathfindingSystem.KEY).isReachable(unit, placeX, placeY);

        if (!over) {
            long near = (long) PLACE_CHECK_SIZES * Math.max(bounds.getWidth(unit), bounds.getHeight(unit));
            TripProgress progress = traffic.checkProgress(unit);

            if (progress == TripProgress.STUCK) {
                over = true;
            } else if (progress == TripProgress.BLOCKED) {
                game.getSystem(PathfindingSystem.KEY).releasePath(unit);

                if (traffic.getReplanCount(unit) > 1) {
                    traffic.changePlace(unit, this.place);
                    this.head(context, unit);
                } else {
                    movement.setDestination(unit, placeX, placeY);
                }
            } else if (distance <= near * near && (game.getTick() + unit.getIndex()) % PLACE_CHECK_INTERVAL == 0 && traffic.isPlaceTaken(unit)) {
                if (traffic.yieldPlace(unit, this.place)) {
                    this.head(context, unit);
                } else {
                    over = true;
                }
            }
        }

        if (over) {
            movement.stop(unit);
            traffic.endTrip(unit);
        }

        return over;
    }


    /**
     * Makes the place this behavior just took for a unit the target point of the unit's order and its destination.
     */
    private void head(@NotNull OrderContext context, @NotNull Unit unit) {
        context.getOrders().setOrderTarget(unit, this.place.getX(), this.place.getY());
        context.getGame().getSystem(MovementSystem.KEY).setDestination(unit, this.place.getX(), this.place.getY());
    }
}
