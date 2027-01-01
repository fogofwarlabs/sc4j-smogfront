package org.fogofwarlabs.sc4j.smogfront.trigger.condition;

import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerCondition;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerUnitFilter;
import org.jetbrains.annotations.NotNull;

/**
 * Tests whether the player whose triggers run has the most or the fewest units of a filter among the players of the filter.
 * <p>
 * The units count as the filter counts them, for each owner. The most holds when the player has at least one unit and no other player of the
 * filter has more; the fewest holds when no other player of the filter has fewer.
 */
public final class UnitRankCondition implements TriggerCondition {
    private final @NotNull TriggerUnitFilter units;
    private final boolean most;

    /**
     * Creates a {@link UnitRankCondition} instance.
     *
     * @param units the filter of the counted units, whose players the player whose triggers run is ranked among
     * @param most  {@code true} to test for the most units, {@code false} for the fewest
     */
    public UnitRankCondition(@NotNull TriggerUnitFilter units, boolean most) {
        this.units = units;
        this.most  = most;
    }

    /**
     * @return the filter of the counted units, whose players the player whose triggers run is ranked among
     */
    public @NotNull TriggerUnitFilter getUnits() {
        return this.units;
    }

    /**
     * @return {@code true} if the condition tests for the most units, {@code false} for the fewest
     */
    public boolean isMost() {
        return this.most;
    }


    /**
     * Tests the condition for the player whose triggers run.
     *
     * @param context the context of the evaluation
     * @return {@code true} if the player has the most or the fewest units as asked, {@code false} otherwise
     */
    @Override
    public boolean test(@NotNull TriggerContext context) {
        Player current = context.findCurrentPlayer();

        if (current == null) {
            return false;
        }

        Game game = context.getGame();
        PlayerSelector others = this.units.getPlayer();
        TriggerUnitFilter counted = new TriggerUnitFilter((evaluated, player) -> player == current || others.selects(evaluated, player),
                                                          this.units.findUnitType(), this.units.findUnitTag(), this.units.findRegion());
        int[] counts = new int[game.getPlayerCount()];
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        WorldRegion area = counted.findCurrentRegion(context);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            Player owner = unit.findOwner();

            if (owner != null && owner.getIndex() < counts.length && counted.matches(context, table, area, unit)) {
                counts[owner.getIndex()]++;
            }
        }

        int own = counts[current.getIndex()];

        for (int index = 0; index < counts.length; index++) {
            if (index == current.getIndex() || !others.selects(context, game.getPlayer(index))) {
                continue;
            }

            if (this.most ? counts[index] > own : counts[index] < own) {
                return false;
            }
        }

        return !this.most || own > 0;
    }
}
