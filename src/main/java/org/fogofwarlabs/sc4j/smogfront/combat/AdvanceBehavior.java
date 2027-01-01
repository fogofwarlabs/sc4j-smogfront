package org.fogofwarlabs.sc4j.smogfront.combat;

import org.fogofwarlabs.sc4j.engine.combat.TargetPursuit;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.smogfront.movement.MarchBehavior;
import org.jetbrains.annotations.NotNull;

/**
 * Moves a unit to a point and fights on the way: the behavior of the attack-move order.
 * <p>
 * The unit goes to its place near the point like a unit that is moved there ({@link MarchBehavior}). On the way it takes a unit that fired
 * at it within the last {@value SentryBehavior#ATTACK_MEMORY} ticks and that it can attack, else the nearest enemy inside the acquisition
 * range of its type, one in weapon range that can fire back first ({@link SmogfrontCombatSystem#findTarget}), goes after that target and
 * fires until it cannot attack it any more, and then goes on to its place. A target that cannot fire back, such as a building, gives way to
 * an attacker or to an enemy in weapon range that can fire back ({@link SmogfrontCombatSystem#findThreat}); the unit does not leave it for a
 * threat it cannot hit from where it stands. The order ends when the trip is over and the unit has no target. Whether the unit left its
 * way for a target is kept with its guard post ({@link GuardPosts}).
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class AdvanceBehavior implements OrderBehavior<OrderContext> {
    private final @NotNull SmogfrontCombatSystem combat;
    private final @NotNull ShotRecords shots;
    private final @NotNull TargetPursuit pursuit;
    private final @NotNull MarchBehavior march;

    /**
     * Creates an {@link AdvanceBehavior} instance.
     *
     * @param combat the combat system of the game
     * @param shots  the shot records of the game
     * @param march  the behavior whose trip takes the unit to its point
     */
    public AdvanceBehavior(@NotNull SmogfrontCombatSystem combat, @NotNull ShotRecords shots, @NotNull MarchBehavior march) {
        this.combat  = combat;
        this.shots   = shots;
        this.pursuit = new TargetPursuit();
        this.march   = march;
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Clears the target of the order and sends the unit on its trip to the target point.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        context.getOrders().setOrderTargetUnit(unit, null);
        context.getGame().getSystem(GuardPosts.KEY).setState(unit, GuardPosts.STANDING);
        this.march.depart(context, unit);
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Fights the target of the unit or takes a new one; a unit without target travels on, and its order ends with its trip.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        if (!this.engage(context, unit) && this.march.travel(context, unit)) {
            context.getOrders().finishOrder(unit);
        }
    }

    /**
     * Lets a unit fight for one tick: keeps its target while it can attack it, else takes an attacker or the nearest enemy, goes after the
     * target and fires. A target that cannot fire back gives way to an attacker or to the nearest enemy in weapon range that can. A unit that
     * lost its target heads for its place again.
     *
     * @return {@code true} if the unit has a target, {@code false} if it has none and travels on
     */
    private boolean engage(@NotNull OrderContext context, @NotNull Unit unit) {
        OrderSystem orders = context.getOrders();
        GuardPosts posts = context.getGame().getSystem(GuardPosts.KEY);
        Unit target = orders.findOrderTargetUnit(unit);

        if (target != null && !this.combat.canAttack(unit, target)) {
            target = null;
        }

        if (target == null || !this.combat.isThreat(unit, target)) {
            Unit attacker = this.shots.findAttacker(unit, SentryBehavior.ATTACK_MEMORY);

            if (attacker != null && attacker != target && this.combat.canAttack(unit, attacker)) {
                target = attacker;
            } else if (target == null) {
                target = this.combat.findTarget(unit);
            } else {
                Unit threat = this.combat.findThreat(unit);

                target = threat != null ? threat : target;
            }
        }

        if (target != null && !this.pursuit.pursue(context.getGame(), unit, target)) {
            target = null;
        }

        orders.setOrderTargetUnit(unit, target);

        if (target == null) {
            if (posts.getState(unit) == GuardPosts.CHASING) {
                posts.setState(unit, GuardPosts.STANDING);
                context.getGame().getSystem(MovementSystem.KEY).setImmovable(unit, false);
                this.march.resume(context, unit);
            }

            return false;
        }

        posts.setState(unit, GuardPosts.CHASING);
        this.combat.fireWeapon(unit, target);

        return true;
    }
}
