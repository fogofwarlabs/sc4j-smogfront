package org.fogofwarlabs.sc4j.smogfront.combat;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.movement.MotionModel;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Guards from where the unit stands: the behavior of the idle order of the armed units and buildings that cannot move.
 * <p>
 * Each update keeps the target of the order while the unit can attack it, its owner sees it ({@link SmogfrontCombatSystem#isSeen}) and it is in
 * range, and else takes the nearest such unit in the range of its weapon, at least the minimum range away. The unit turns to its target
 * ({@link FacingBehavior#face}) and fires whenever its weapon is ready.
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class StandGuardBehavior implements OrderBehavior<OrderContext> {
    /**
     * The distance added to the acquisition range of a unit for the search of its targets, which measures from the unit's position while a
     * weapon's range measures from the unit's bounds.
     */
    public static final int SEARCH_MARGIN = 256;

    private final @NotNull SmogfrontCombatSystem combat;
    private final @NotNull MotionModel motionModel;

    private final @NotNull UnitFilter targetFilter;

    private @Nullable Unit searchingUnit;

    /**
     * Creates a {@link StandGuardBehavior} instance.
     *
     * @param combat      the combat system of the game
     * @param motionModel the motion model of the game, which gives the direction to a target
     */
    public StandGuardBehavior(@NotNull SmogfrontCombatSystem combat, @NotNull MotionModel motionModel) {
        this.combat      = combat;
        this.motionModel = motionModel;

        this.targetFilter = this::isTarget;

        this.searchingUnit = null;
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Clears the target of the order.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        context.getOrders().setOrderTargetUnit(unit, null);
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Keeps or takes a target in range, turns the unit to it and fires.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        Unit target = context.getOrders().findOrderTargetUnit(unit);

        if (target == null || !this.isTarget(unit, target)) {
            target = this.findTarget(context.getGame(), unit);
            context.getOrders().setOrderTargetUnit(unit, target);
        }

        if (target == null) {
            return;
        }

        FacingBehavior.face(context.getGame(), this.motionModel, unit, target);
        this.combat.fireWeapon(unit, target);
    }

    private @Nullable Unit findTarget(@NotNull Game game, @NotNull Unit unit) {
        UnitType type = unit.findType();

        if (type == null) {
            return null;
        }

        int range = game.getContent().getTable(UnitType.KIND).get(UnitProperties.TARGET_ACQUISITION_RANGE, type) + SEARCH_MARGIN;

        this.searchingUnit = unit;

        try {
            return game.getSystem(SpatialIndex.KEY).findNearest(unit.getPositionX(), unit.getPositionY(), range, this.targetFilter);
        } finally {
            this.searchingUnit = null;
        }
    }

    private boolean isTarget(@NotNull Unit candidate) {
        Unit unit = this.searchingUnit;

        return unit != null && candidate != unit && this.isTarget(unit, candidate);
    }

    private boolean isTarget(@NotNull Unit unit, @NotNull Unit candidate) {
        return this.combat.canAttack(unit, candidate) && this.combat.isSeen(unit, candidate) && this.combat.isInRange(unit, candidate);
    }
}
