package org.fogofwarlabs.sc4j.smogfront.mode;

import org.fogofwarlabs.sc4j.engine.action.ActionRequest;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Makes a unit for a site: the behavior of the order that tells a producer to make the unit type of the order's operand for the site at the
 * order's target point.
 * <p>
 * When the order starts, the site is checked for the structure the unit type turns into ({@link DeploySites#checkSite}), the unit type is
 * added to the producer's queue, which spends its cost, and the new queue entry gets the site. The unit drives to the site when it is made
 * ({@link SiteDeployBehavior}). A refused site or queue entry leaves the refusal with the producer ({@link DeploySites#getRefusal}). The
 * order ends in the next tick, so that orders queued after it follow at once.
 * <p>
 * Determinism contract: the behavior draws no random value.
 */
public final class SiteBuildBehavior implements OrderBehavior<OrderContext> {
    /**
     * Creates a {@link SiteBuildBehavior} instance.
     */
    public SiteBuildBehavior() {
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Checks the site, adds the unit type of the operand to the queue of the unit and gives the new entry the site.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        DeploySites sites = game.getSystem(DeploySites.KEY);
        ProductionSystem production = game.getSystem(ProductionSystem.KEY);
        int x = orders.getOrderTargetX(unit);
        int y = orders.getOrderTargetY(unit);

        sites.setRefusal(unit, DeploySites.NO_REFUSAL);

        if (!(orders.findOrderOperand(unit) instanceof UnitType type)) {
            return;
        }

        ActionVerdict verdict = sites.checkSite(unit, type, x, y);

        if (verdict.isAllowed()) {
            Player owner = unit.findOwner();

            verdict = owner != null ? production.enqueue(ActionRequest.of(owner), unit, type, OrderTarget.ofPoint(x, y)) : ActionVerdict.NOT_OWNED;
        }

        if (!verdict.isAllowed()) {
            sites.setRefusal(unit, verdict);
        }
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Ends the order.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        context.getOrders().finishOrder(unit);
    }
}
