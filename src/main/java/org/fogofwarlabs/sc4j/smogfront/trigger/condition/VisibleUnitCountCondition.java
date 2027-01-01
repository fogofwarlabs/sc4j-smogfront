package org.fogofwarlabs.sc4j.smogfront.trigger.condition;

import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.Comparison;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerCondition;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerUnitFilter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.jetbrains.annotations.NotNull;

/**
 * Compares the number of units of a filter that the player whose triggers run sees.
 * <p>
 * A unit counts if it is in the game and the player sees it ({@link VisibilitySystem#isUnitVisible}): a unit out of sight or hidden in smog does
 * not count.
 */
public final class VisibleUnitCountCondition implements TriggerCondition {
    private final @NotNull TriggerUnitFilter units;

    private final @NotNull Comparison comparison;
    private final int amount;

    /**
     * Creates a {@link VisibleUnitCountCondition} instance.
     *
     * @param units      the filter of the counted units
     * @param comparison how the number of units compares with the amount
     * @param amount     the amount
     */
    public VisibleUnitCountCondition(@NotNull TriggerUnitFilter units, @NotNull Comparison comparison, int amount) {
        this.units = units;

        this.comparison = comparison;
        this.amount     = amount;
    }

    /**
     * @return the filter of the counted units
     */
    public @NotNull TriggerUnitFilter getUnits() {
        return this.units;
    }

    /**
     * @return how the number of units compares with the amount
     */
    public @NotNull Comparison getComparison() {
        return this.comparison;
    }

    /**
     * @return the amount
     */
    public int getAmount() {
        return this.amount;
    }


    /**
     * Tests the condition for the player whose triggers run.
     *
     * @param context the context of the evaluation
     * @return {@code true} if the number of units the player sees compares with the amount as asked, {@code false} otherwise
     */
    @Override
    public boolean test(@NotNull TriggerContext context) {
        Player current = context.findCurrentPlayer();

        if (current == null) {
            return false;
        }

        Game game = context.getGame();
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        WorldRegion area = this.units.findCurrentRegion(context);
        int count = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.isInGame() && this.units.matches(context, table, area, unit) && visibility.isUnitVisible(current, unit)) {
                count++;
            }
        }

        return this.comparison.test(count, this.amount);
    }
}
