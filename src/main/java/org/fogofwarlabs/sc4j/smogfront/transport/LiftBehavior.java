package org.fogofwarlabs.sc4j.smogfront.transport;

import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Runs the lift order ({@link WreckLiftSystem#getLiftOrder}): a unit without wreck goes to its target wreck and lifts it; a unit with a wreck
 * goes to its target if that is a drop-off of its owner, else to the nearest one, and hands the wreck in.
 * <p>
 * A unit within {@value TransportSystem#REACH} world units of its goal acts at once; a unit that stands at its goal without reaching it gives up.
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class LiftBehavior implements OrderBehavior<OrderContext> {
    private static final int HALF = 2;

    private static void end(@NotNull OrderContext context, @NotNull Unit unit) {
        context.getGame().getSystem(MovementSystem.KEY).stop(unit);
        context.getOrders().finishOrder(unit);
    }


    /**
     * Creates a {@link LiftBehavior} instance.
     */
    public LiftBehavior() {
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
        WreckLiftSystem lifts = game.getSystem(WreckLiftSystem.KEY);
        Unit target = orders.findOrderTargetUnit(unit);

        if (lifts.findLiftedType(unit) == null) {
            if (target == null || !lifts.checkLift(unit, target).isAllowed()) {
                end(context, unit);
            } else if (game.getUnitBounds().getGap(unit, target) <= TransportSystem.REACH) {
                lifts.lift(unit, target);
                orders.setOrderTargetUnit(unit, null);
            } else {
                this.approach(context, unit, target);
            }

            return;
        }

        Unit depot = target != null && lifts.isDepot(unit, target) ? target : lifts.findDepot(unit);

        if (depot == null) {
            end(context, unit);
        } else if (game.getUnitBounds().getGap(unit, depot) <= TransportSystem.REACH) {
            lifts.deliver(unit, depot);
            end(context, unit);
        } else {
            orders.setOrderTargetUnit(unit, depot);
            this.approach(context, unit, depot);
        }
    }

    /**
     * Sends a unit towards a goal: a unit whose destination lies more than half the reach off the goal heads for the goal, and a unit that
     * stands at a destination at the goal without reaching it ends its order.
     */
    private void approach(@NotNull OrderContext context, @NotNull Unit unit, @NotNull Unit goal) {
        MovementSystem movement = context.getGame().getSystem(MovementSystem.KEY);
        MotionState motion = movement.requireMotionState();
        long horizontal = (long) goal.getPositionX() - motion.getMovementDestinationX(unit);
        long vertical = (long) goal.getPositionY() - motion.getMovementDestinationY(unit);
        long margin = TransportSystem.REACH / HALF;

        if (horizontal * horizontal + vertical * vertical > margin * margin) {
            movement.setDestination(unit, goal.getPositionX(), goal.getPositionY());
        } else if (motion.getCurrentSpeed(unit) == 0 && movement.isAtDestination(unit)) {
            end(context, unit);
        }
    }
}
