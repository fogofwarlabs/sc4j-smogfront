package org.fogofwarlabs.sc4j.smogfront.work;

import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Walks a unit to a unit of its owner and repairs it, or helps to build it: the behavior of the repair order
 * ({@link RepairSystem#getRepairOrder()}), whose target is that unit.
 * <p>
 * The unit walks to its place at the side of the target it comes from ({@link WorkPlaces}) and repairs there ({@link RepairSystem#repair});
 * it loses the hit points it has paid for while it walks. When its target is whole or gone, it goes on with the nearest unit it repairs
 * near the target point of the order ({@link RepairSystem#findDamaged}). A worker at a building under construction is one of its builders
 * for as long as the construction lasts ({@link RepairSystem#isSite}, {@link BuildCrews#join}).
 * <p>
 * The order ends when there is nothing left to repair near its target point, when the unit repairs nothing or when there is no way to its
 * target.
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class RepairBehavior implements OrderBehavior<OrderContext> {
    /**
     * Creates a {@link RepairBehavior} instance.
     */
    public RepairBehavior() {
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Clears the work of the unit, ends its help at a building and forgets its place.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();

        game.getSystem(RepairSystem.KEY).clearWork(unit);
        game.getSystem(BuildCrews.KEY).leave(unit);
        game.getSystem(WorkPlaces.KEY).reset(unit);
    }

    /**
     * Runs the order of one unit for one tick.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        RepairSystem repairs = game.getSystem(RepairSystem.KEY);
        BuildCrews crews = game.getSystem(BuildCrews.KEY);
        Unit target = orders.findOrderTargetUnit(unit);

        if (!repairs.canRepair(unit)) {
            this.end(context, repairs, crews, unit);

            return;
        }

        if (target != null && repairs.isSite(unit, target)) {
            ApproachState state = game.getSystem(WorkPlaces.KEY).walk(unit, target);

            if (state == ApproachState.ARRIVED) {
                crews.join(unit, target);
            } else if (state == ApproachState.NO_WAY) {
                this.end(context, repairs, crews, unit);
            } else {
                crews.leave(unit);
            }

            return;
        }

        crews.leave(unit);

        if (target == null || !repairs.isRepairable(unit, target)) {
            target = repairs.findDamaged(unit, orders.getOrderTargetX(unit), orders.getOrderTargetY(unit));

            if (target == null) {
                this.end(context, repairs, crews, unit);

                return;
            }

            orders.setOrderTargetUnit(unit, target);
            repairs.clearWork(unit);
        }

        ApproachState state = game.getSystem(WorkPlaces.KEY).walk(unit, target);

        if (state == ApproachState.WALKING) {
            repairs.clearWork(unit);
        } else if (state == ApproachState.NO_WAY) {
            this.end(context, repairs, crews, unit);
        } else {
            repairs.repair(unit, target);
        }
    }

    private void end(@NotNull OrderContext context, @NotNull RepairSystem repairs, @NotNull BuildCrews crews, @NotNull Unit unit) {
        repairs.clearWork(unit);
        crews.leave(unit);
        context.getOrders().finishOrder(unit);
    }
}
