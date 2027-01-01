package org.fogofwarlabs.sc4j.smogfront.combat;

import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.movement.MotionModel;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.smogfront.turret.TurretSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Turns a unit to the unit it fires at: runs another order behavior and then, while the target unit of the order is one the unit can attack
 * and has in range, turns the unit to it at once ({@link #face}).
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing beyond what the wrapped behavior does.
 */
public final class FacingBehavior implements OrderBehavior<OrderContext> {
    /**
     * Turns a unit to another unit at once; a unit at the position of the other keeps its heading. A unit with a turret keeps its heading and
     * aims its turret at the other unit ({@link TurretSystem#aim}).
     *
     * @param game        the game of the units
     * @param motionModel the motion model of the game, which gives the direction to a point
     * @param unit        the unit to turn
     * @param target      the unit to turn to
     */
    public static void face(@NotNull Game game, @NotNull MotionModel motionModel, @NotNull Unit unit, @NotNull Unit target) {
        int horizontal = target.getPositionX() - unit.getPositionX();
        int vertical = target.getPositionY() - unit.getPositionY();

        if (horizontal == 0 && vertical == 0 || game.getSystem(TurretSystem.KEY).aim(unit, target)) {
            return;
        }

        int direction = motionModel.calculateDirection(horizontal, vertical);

        game.getSystem(MovementSystem.KEY).setHeading(unit, motionModel.getDirectionResolution().get(direction));
    }


    private final @NotNull OrderBehavior<OrderContext> behavior;

    private final @NotNull CombatSystem combat;
    private final @NotNull MotionModel motionModel;

    /**
     * Creates a {@link FacingBehavior} instance.
     *
     * @param behavior    the behavior that runs the order
     * @param combat      the combat system of the game
     * @param motionModel the motion model of the game, which gives the direction to a target
     */
    public FacingBehavior(@NotNull OrderBehavior<OrderContext> behavior, @NotNull CombatSystem combat, @NotNull MotionModel motionModel) {
        this.behavior = behavior;

        this.combat      = combat;
        this.motionModel = motionModel;
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Starts the wrapped behavior.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        this.behavior.start(context, unit);
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Runs the wrapped behavior, then turns the unit to the target unit of its order if it can attack it and has it in range.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        this.behavior.update(context, unit);

        if (!unit.isInGame()) {
            return;
        }

        Unit target = context.getOrders().findOrderTargetUnit(unit);

        if (target != null && this.combat.canAttack(unit, target) && this.combat.isInRange(unit, target)) {
            face(context.getGame(), this.motionModel, unit, target);
        }
    }
}
