package org.fogofwarlabs.sc4j.smogfront.combat;

import org.fogofwarlabs.sc4j.engine.combat.TargetPursuit;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.WeaponProperties;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.WeaponType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.rules.combat.WeaponMount;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.smogfront.movement.DistanceUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Guards the place where the unit stands: the behavior of the idle order of the armed units that can move.
 * <p>
 * The place where the unit stands when the order starts is its post ({@link GuardPosts}). From there the unit
 * <ul>
 *     <li>takes the nearest enemy it can attack inside the acquisition range of its type, goes after it and fires;</li>
 *     <li>fights back against a unit that fired at it within the last {@value #ATTACK_MEMORY} ticks, if it can attack that unit;</li>
 *     <li>gives its target up once it is more than the acquisition range and {@value #LEASH} world units away from its post without having
 *     the target in range, and walks back to the post; on the way back it fires only at what is in range or fires at it;</li>
 *     <li>steps out of the range of an attacker it cannot attack or could not reach, once per order, and makes the new place its post.</li>
 * </ul>
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class SentryBehavior implements OrderBehavior<OrderContext> {
    /**
     * The distance beyond the acquisition range of its type that a unit goes from its post after a target, in world units.
     */
    public static final int LEASH = 96;
    /**
     * The ticks for which a unit knows who fired at it.
     */
    public static final int ATTACK_MEMORY = 40;
    /**
     * The number of ticks after a shot at the unit for which a target it gives up beyond its leash counts as an attacker it could not reach.
     */
    public static final int CHASE_MEMORY = 240;

    /**
     * The distance a unit keeps from the range of an attacker it steps away from, in world units.
     */
    public static final int STEP_MARGIN = 48;

    private static final int POST_DISTANCE = 4;

    private final @NotNull SmogfrontCombatSystem combat;
    private final @NotNull ShotRecords shots;
    private final @NotNull TargetPursuit pursuit;

    /**
     * Creates a {@link SentryBehavior} instance.
     *
     * @param combat the combat system of the game
     * @param shots  the shot records of the game
     */
    public SentryBehavior(@NotNull SmogfrontCombatSystem combat, @NotNull ShotRecords shots) {
        this.combat  = combat;
        this.shots   = shots;
        this.pursuit = new TargetPursuit();
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Makes the place where the unit stands its post and clears the target of the order.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        context.getGame().getSystem(GuardPosts.KEY).takePost(unit);
        context.getOrders().setOrderTargetUnit(unit, null);
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Gives up a target that is gone or too far from the post, takes an attacker or the nearest enemy as the target, goes after the target
     * and fires, or walks back to the post. A target that cannot fire back gives way to an attacker or to an enemy in weapon range that can.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        OrderSystem orders = context.getOrders();
        GuardPosts posts = game.getSystem(GuardPosts.KEY);
        MovementSystem movement = game.getSystem(MovementSystem.KEY);
        Unit target = orders.findOrderTargetUnit(unit);

        if (target != null && !this.combat.canAttack(unit, target)) {
            target = null;
        }

        if (target != null && this.isBeyondLeash(game, posts, unit) && !this.combat.isInRange(unit, target)) {
            if (target == this.shots.findAttacker(unit, CHASE_MEMORY)) {
                this.stepOut(game, posts, unit, target);
            }

            posts.setState(unit, GuardPosts.RETURNING);
            target = null;
        }

        if (target == null) {
            target = this.findTarget(game, posts, unit);
        } else if (!this.combat.isThreat(unit, target)) {
            Unit threat = this.findTarget(game, posts, unit);
            boolean hitting = threat != null && threat == this.shots.findEnemyAttacker(unit, ATTACK_MEMORY);

            target = threat != null && this.combat.isThreat(unit, threat) && (hitting || this.combat.isInRange(unit, threat)) ? threat : target;
        }

        orders.setOrderTargetUnit(unit, target);

        if (target != null && this.pursuit.pursue(game, unit, target)) {
            if (posts.getState(unit) == GuardPosts.STANDING) {
                posts.setState(unit, GuardPosts.CHASING);
            }

            this.combat.fireWeapon(unit, target);

            return;
        }

        orders.setOrderTargetUnit(unit, null);
        this.returnToPost(posts, movement, unit);
    }

    /**
     * Finds the target of a unit without one: the enemy that fired at it, if the unit can attack and reach it, else the nearest enemy in the
     * acquisition range; a unit on its way back takes an enemy only if it is in range. An attacker the unit cannot attack, or one out of
     * range at a place the unit has no way to, makes it step out of the attacker's range.
     */
    private @Nullable Unit findTarget(@NotNull Game game, @NotNull GuardPosts posts, @NotNull Unit unit) {
        Unit attacker = this.shots.findEnemyAttacker(unit, ATTACK_MEMORY);
        boolean returning = posts.getState(unit) == GuardPosts.RETURNING;

        boolean inRange = attacker != null && this.combat.isInRange(unit, attacker);
        boolean reachable = attacker != null && this.combat.canAttack(unit, attacker) &&
                            (inRange || game.getSystem(PathfindingSystem.KEY).isReachable(unit, attacker.getPositionX(), attacker.getPositionY()));

        if (reachable && (!returning || inRange)) {
            return attacker;
        }

        if (attacker != null && !reachable) {
            this.stepOut(game, posts, unit, attacker);
        }

        Unit nearest = this.combat.findTarget(unit);

        return nearest != null && (!returning || this.combat.isInRange(unit, nearest)) ? nearest : null;
    }

    /**
     * Checks whether a unit is farther from its post than the acquisition range of its type and the leash.
     */
    private boolean isBeyondLeash(@NotNull Game game, @NotNull GuardPosts posts, @NotNull Unit unit) {
        UnitType type = unit.findType();
        long reach = LEASH + (type != null ? game.getContent().getTable(UnitType.KIND).get(UnitProperties.TARGET_ACQUISITION_RANGE, type) : 0);
        long distanceX = unit.getPositionX() - posts.getPostX(unit);
        long distanceY = unit.getPositionY() - posts.getPostY(unit);

        return distanceX * distanceX + distanceY * distanceY > reach * reach;
    }

    /**
     * Moves the post of a unit out of the range of an attacker, straight away from it, if the unit did not step out before; the unit then
     * walks to the new post. The attacker is forgotten.
     */
    private void stepOut(@NotNull Game game, @NotNull GuardPosts posts, @NotNull Unit unit, @NotNull Unit attacker) {
        this.shots.forgetAttacker(unit);

        if (posts.hasSteppedOut(unit)) {
            return;
        }

        WeaponMount mount = this.combat.findTargetMount(attacker, unit);

        if (mount == null && !this.combat.getMounts(attacker).isEmpty()) {
            mount = this.combat.getMounts(attacker).getFirst();
        }

        long range = mount != null ? game.getContent().getTable(WeaponType.KIND).get(WeaponProperties.MAXIMUM_RANGE, mount.getWeapon()) : 0;
        long distanceX = unit.getPositionX() - attacker.getPositionX();
        long distanceY = unit.getPositionY() - attacker.getPositionY();
        long distance = Math.max(1, DistanceUtils.sqrt(distanceX * distanceX + distanceY * distanceY));
        long wanted = range + STEP_MARGIN + game.getUnitBounds().getWidth(unit) + game.getUnitBounds().getWidth(attacker);

        if (wanted <= distance) {
            return;
        }

        GameTerrain terrain = game.findTerrain();
        GridTopology grid = terrain != null ? terrain.getWalkGrid() : null;
        long x = attacker.getPositionX() + distanceX * wanted / distance;
        long y = attacker.getPositionY() + distanceY * wanted / distance;

        if (distanceX == 0 && distanceY == 0) {
            x = unit.getPositionX() + wanted;
        }

        if (grid != null) {
            x = Math.max(0, Math.min(grid.getWorldWidth() - 1, x));
            y = Math.max(0, Math.min(grid.getWorldHeight() - 1, y));
        }

        posts.setPost(unit, (int) x, (int) y);
        posts.setState(unit, GuardPosts.RETURNING);
        posts.setSteppedOut(unit, true);
    }

    /**
     * Sends a unit without target to its post: a unit away from it heads there, and a unit that arrived or cannot go on stands.
     */
    private void returnToPost(@NotNull GuardPosts posts, @NotNull MovementSystem movement, @NotNull Unit unit) {
        MotionState motion = movement.requireMotionState();
        int postX = posts.getPostX(unit);
        int postY = posts.getPostY(unit);
        boolean heading = motion.getMovementDestinationX(unit) == postX && motion.getMovementDestinationY(unit) == postY;

        if (posts.getState(unit) == GuardPosts.STANDING) {
            return;
        }

        movement.setImmovable(unit, false);

        if (Math.abs(unit.getPositionX() - postX) <= POST_DISTANCE && Math.abs(unit.getPositionY() - postY) <= POST_DISTANCE ||
            heading && movement.isAtDestination(unit)) {
            movement.stop(unit);
            posts.setPost(unit, unit.getPositionX(), unit.getPositionY());
            posts.setState(unit, GuardPosts.STANDING);

            return;
        }

        posts.setState(unit, GuardPosts.RETURNING);

        if (!heading) {
            movement.setDestination(unit, postX, postY);
        }
    }
}
