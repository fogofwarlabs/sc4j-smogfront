package org.fogofwarlabs.sc4j.smogfront.work;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Walks a worker that carries resources to its drop-off and delivers them there: the behavior of the return order.
 * <p>
 * The worker walks to its place at the side of the drop-off it comes from ({@link WorkPlaces}), delivers what it carries
 * ({@link WorkerSystem#deliver}) and gets the gather order on the container it gathers from, or on none if that one is empty or gone. A
 * worker that carries nothing gets the gather order at once. A worker whose drop-off is lost goes to the nearest other one. The
 * order ends when the worker's owner has no drop-off or there is no way to it.
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class WorkerReturnBehavior implements OrderBehavior<OrderContext> {
    private final @NotNull OrderType gatherOrder;

    /**
     * Creates a {@link WorkerReturnBehavior} instance.
     *
     * @param gatherOrder the order of a worker that gathers
     */
    public WorkerReturnBehavior(@NotNull OrderType gatherOrder) {
        this.gatherOrder = gatherOrder;
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Makes the drop-off of the worker the target of the order and forgets the worker's place.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();

        context.getOrders().setOrderTargetUnit(unit, game.getSystem(HarvestSystem.KEY).findDropOff(unit));
        game.getSystem(WorkPlaces.KEY).reset(unit);
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Walks the worker to its place at its drop-off, delivers there and sends the worker back to gather.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);

        if (harvest.getCarriedAmount(unit) == 0) {
            this.returnToGathering(context, harvest, unit);

            return;
        }

        Unit dropOff = orders.findOrderTargetUnit(unit);
        WorkerSystem workers = game.getSystem(WorkerSystem.KEY);

        if (dropOff == null || !workers.isDropOff(unit, dropOff)) {
            dropOff = harvest.findDropOff(unit);

            orders.setOrderTargetUnit(unit, dropOff);

            if (dropOff == null) {
                orders.finishOrder(unit);

                return;
            }
        }

        ApproachState state = game.getSystem(WorkPlaces.KEY).walk(unit, dropOff);

        if (state == ApproachState.NO_WAY) {
            orders.finishOrder(unit);
        } else if (state == ApproachState.ARRIVED) {
            workers.deliver(unit, dropOff);
            this.returnToGathering(context, harvest, unit);
        }
    }

    /**
     * Gives a worker the gather order on the container it gathers from, or on none if it has none.
     */
    private void returnToGathering(@NotNull OrderContext context, @NotNull HarvestSystem harvest, @NotNull Unit unit) {
        Unit container = harvest.findGatherTarget(unit);
        MutableOrderTarget target = context.getScratchTarget();

        if (container != null) {
            target.set(container.getPositionX(), container.getPositionY(), container);
        } else {
            target.setNone();
        }

        context.getOrders().assignOrder(unit, this.gatherOrder, target);
    }
}
