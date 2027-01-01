package org.fogofwarlabs.sc4j.smogfront.mode;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.smogfront.movement.TrafficSystem;
import org.fogofwarlabs.sc4j.smogfront.movement.TripProgress;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Drives a unit to a site and turns it into its structure there: the behavior of the order that sends a unit that can turn into a structure
 * to the site at the order's target point.
 * <p>
 * The site is checked when the order starts and again when the unit arrives or cannot get on ({@link DeploySites#findFreeSite}): a site
 * that does not take the structure is replaced by the nearest one that does within {@value DeploySites#SEARCH_CELLS} cells, which becomes
 * the target point of the order. On the site the unit turns in place to the structure heading ({@link ModeUtils#faceStructureHeading})
 * and keeps the order meanwhile, so the site stays the target point of its order; then it gets the mode order of the structure
 * ({@link ModeSwitchBehavior}). A unit without a site that takes its structure, or without a way to the site, stops and keeps the refusal
 * ({@link DeploySites#getRefusal}).
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class SiteDeployBehavior implements OrderBehavior<OrderContext> {
    /**
     * The distance from its position on the site within which a unit starts to turn into its structure, in world units.
     */
    public static final int ARRIVAL_DISTANCE = 6;

    /**
     * Finds the structure a unit turns into on a site.
     */
    private static @Nullable UnitType findStructure(@NotNull OrderContext context, @NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null ? ModeUtils.findSiteStructure(context.getGame(), type) : null;
    }


    private final @NotNull MutablePoint site;
    private final @NotNull MutablePoint position;

    /**
     * Creates a {@link SiteDeployBehavior} instance.
     */
    public SiteDeployBehavior() {
        this.site     = new MutablePoint();
        this.position = new MutablePoint();
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Takes the site and sends the unit there; a unit without a site keeps the refusal, and its order ends in its first update.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        DeploySites sites = context.getGame().getSystem(DeploySites.KEY);

        sites.setRefusal(unit, DeploySites.NO_REFUSAL);
        context.getOrders().setOrderTargetUnit(unit, null);

        if (findStructure(context, unit) == null) {
            sites.setRefusal(unit, DeploySites.SITE_REFUSED);
        } else {
            this.head(context, unit);
        }
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Checks the site again when the unit arrives, turns the unit there to the structure heading and then gives it the mode order of the
     * structure; a unit without progress takes another path, then another site if its site does not take the structure any more, or gives up.
     * The progress of a unit that waits for a standing unit in its way or goes around it ({@link TrafficSystem#isRedirected}) is not checked.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        MovementSystem movement = game.getSystem(MovementSystem.KEY);
        UnitType structure = findStructure(context, unit);
        OrderType order = structure != null ? game.getContent().getTable(UnitType.KIND).get(ModeProperties.MODE_ORDER, structure) : null;

        if (structure == null || order == null || game.getSystem(DeploySites.KEY).getRefusal(unit) != DeploySites.NO_REFUSAL) {
            this.giveUp(context, unit);

            return;
        }

        game.getSystem(DeploySites.KEY).findUnitPosition(structure, orders.getOrderTargetX(unit), orders.getOrderTargetY(unit), this.position);

        boolean arrived = Math.abs(unit.getPositionX() - this.position.getX()) <= ARRIVAL_DISTANCE &&
                          Math.abs(unit.getPositionY() - this.position.getY()) <= ARRIVAL_DISTANCE;

        if (arrived) {
            int x = orders.getOrderTargetX(unit);
            int y = orders.getOrderTargetY(unit);

            if (!this.head(context, unit)) {
                this.giveUp(context, unit);
            } else if (orders.getOrderTargetX(unit) == x && orders.getOrderTargetY(unit) == y) {
                movement.place(unit, this.position.getX(), this.position.getY());
                game.getSystem(TrafficSystem.KEY).endTrip(unit);

                if (ModeUtils.faceStructureHeading(game, unit)) {
                    orders.assignOrder(unit, order, context.getScratchTarget().setNone());
                }
            }

            return;
        }

        if (game.getSystem(TrafficSystem.KEY).isRedirected(unit)) {
            return;
        }

        TripProgress progress = movement.isAtDestination(unit) ? TripProgress.STUCK : game.getSystem(TrafficSystem.KEY).checkProgress(unit);

        if (progress == TripProgress.STUCK) {
            int x = orders.getOrderTargetX(unit);
            int y = orders.getOrderTargetY(unit);

            if (!this.head(context, unit)) {
                this.giveUp(context, unit);
            } else if (orders.getOrderTargetX(unit) == x && orders.getOrderTargetY(unit) == y) {
                game.getSystem(DeploySites.KEY).setRefusal(unit, DeploySites.NO_WAY);
                this.giveUp(context, unit);
            }
        } else if (progress == TripProgress.BLOCKED) {
            game.getSystem(PathfindingSystem.KEY).releasePath(unit);
            movement.setDestination(unit, this.position.getX(), this.position.getY());
        }
    }

    /**
     * Takes the site of a unit for the target point of its order and sends the unit to its position there: the site becomes the target point
     * of the order. A unit without such a site, or without a way to it, keeps the refusal.
     *
     * @return {@code true} if the unit heads for a site, {@code false} if it has none
     */
    private boolean head(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        DeploySites sites = game.getSystem(DeploySites.KEY);
        UnitType type = unit.findType();
        UnitType structure = findStructure(context, unit);

        if (type == null || structure == null) {
            return false;
        }

        ActionVerdict verdict = sites.findFreeSite(unit, type, orders.getOrderTargetX(unit), orders.getOrderTargetY(unit), this.site);

        if (!verdict.isAllowed()) {
            sites.setRefusal(unit, verdict);

            return false;
        }

        sites.findUnitPosition(structure, this.site.getX(), this.site.getY(), this.position);

        if (!game.getSystem(PathfindingSystem.KEY).isReachable(unit, this.position.getX(), this.position.getY())) {
            sites.setRefusal(unit, DeploySites.NO_WAY);

            return false;
        }

        orders.setOrderTarget(unit, this.site.getX(), this.site.getY());
        game.getSystem(TrafficSystem.KEY).beginDirectTrip(unit, this.position.getX(), this.position.getY());
        game.getSystem(MovementSystem.KEY).setDestination(unit, this.position.getX(), this.position.getY());

        return true;
    }

    /**
     * Stops a unit where it is and ends its order.
     */
    private void giveUp(@NotNull OrderContext context, @NotNull Unit unit) {
        context.getGame().getSystem(MovementSystem.KEY).stop(unit);
        context.getGame().getSystem(TrafficSystem.KEY).endTrip(unit);
        context.getOrders().finishOrder(unit);
    }
}
