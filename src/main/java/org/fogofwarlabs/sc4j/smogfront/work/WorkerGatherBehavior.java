package org.fogofwarlabs.sc4j.smogfront.work;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Walks a worker to a resource container and gathers there: the behavior of the gather order.
 * <p>
 * When the order starts, its target becomes the container near the ordered one that the fewest other workers gather from
 * ({@link WorkerSystem#findLessUsed}). The worker walks to its place at the side of the container it comes from ({@link WorkPlaces}) and
 * gathers there until it carries resources; then it gets the return order. A worker whose container is empty or gone takes the nearest
 * other one that is no wreck within the search range of the order's target point. The order ends when there is no such container or no
 * way to it.
 * <p>
 * A worker whose order names a wreck salvages if its type gathers from wrecks ({@link WorkerSystem#canSalvage}); the order of any other
 * worker takes no wreck. A salvaging worker whose wreck is gone goes on with the next wreck near it ({@link WorkerSystem#findNextWreck})
 * and, when there is none, with the container it gathers from by itself ({@link WorkerSystem#findNearContainer}).
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class WorkerGatherBehavior implements OrderBehavior<OrderContext> {
    private final @NotNull OrderType returnOrder;
    private final int searchRange;

    /**
     * Creates a {@link WorkerGatherBehavior} instance.
     *
     * @param returnOrder the order of a worker that carries resources to a drop-off
     * @param searchRange the largest distance in world units at which a worker whose container is gone finds another one
     */
    public WorkerGatherBehavior(@NotNull OrderType returnOrder, int searchRange) {
        this.returnOrder = returnOrder;
        this.searchRange = searchRange;
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Replaces the target of the order by a less used resource container near it, makes it the container the worker gathers from and
     * forgets the worker's place. A wreck is kept as the target of a worker that salvages and dropped as that of any other worker; an order
     * on a container that is no wreck ends the salvaging of the worker.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        WorkerSystem workers = game.getSystem(WorkerSystem.KEY);
        Unit container = orders.findOrderTargetUnit(unit);

        if (container != null && game.getSystem(WreckSystem.KEY).isWreck(container)) {
            if (workers.canSalvage(unit)) {
                workers.startSalvage(unit, container);
            } else {
                container = null;

                orders.setOrderTargetUnit(unit, null);
            }
        } else if (container != null) {
            workers.endSalvage(unit);

            container = workers.findLessUsed(unit, container);

            orders.setOrderTargetUnit(unit, container);
            orders.setOrderTarget(unit, container.getPositionX(), container.getPositionY());
        }

        game.getSystem(HarvestSystem.KEY).setGatherTarget(unit, container);
        game.getSystem(WorkPlaces.KEY).reset(unit);
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Sends a worker that carries resources to its drop-off, walks another one to its place at its container and lets it gather there.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);

        if (harvest.getCarriedAmount(unit) > 0) {
            orders.assignOrder(unit, this.returnOrder, context.getScratchTarget().setNone());

            return;
        }

        WorkerSystem workers = game.getSystem(WorkerSystem.KEY);
        Unit container = harvest.findGatherTarget(unit);

        if (container == null) {
            container = this.findNext(workers, orders, unit);

            if (container == null) {
                orders.finishOrder(unit);

                return;
            }

            orders.setOrderTargetUnit(unit, container);
            harvest.setGatherTarget(unit, container);
        }

        ApproachState state = game.getSystem(WorkPlaces.KEY).walk(unit, container);
        boolean wreck = game.getSystem(WreckSystem.KEY).isWreck(container);

        if (state == ApproachState.NO_WAY) {
            orders.finishOrder(unit);
        } else if (state == ApproachState.ARRIVED && harvest.gather(unit, container)) {
            workers.setWreckLoad(unit, wreck);
            orders.assignOrder(unit, this.returnOrder, context.getScratchTarget().setNone());
        }
    }

    /**
     * Finds the container a worker without container goes on with: the next wreck of a salvaging worker, or else the container it gathers
     * from by itself and the end of its salvaging; for any other worker the nearest container that is no wreck within the search range of
     * the order's target point.
     */
    private @Nullable Unit findNext(@NotNull WorkerSystem workers, @NotNull OrderSystem orders, @NotNull Unit unit) {
        if (!workers.isSalvaging(unit)) {
            return workers.findContainer(orders.getOrderTargetX(unit), orders.getOrderTargetY(unit), this.searchRange, false);
        }

        Unit wreck = workers.findNextWreck(unit);

        if (wreck != null) {
            workers.startSalvage(unit, wreck);

            return wreck;
        }

        workers.endSalvage(unit);

        return workers.findNearContainer(unit);
    }
}
