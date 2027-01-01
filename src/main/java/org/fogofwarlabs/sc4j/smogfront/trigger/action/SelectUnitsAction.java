package org.fogofwarlabs.sc4j.smogfront.trigger.action;

import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.RunningTrigger;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerAction;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerUnitFilter;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Makes the units of a filter the selection of their owners ({@link TriggerPresentation#selectUnits}). The selection of a player without a unit
 * of the filter stays.
 */
public final class SelectUnitsAction implements TriggerAction {
    private final @NotNull TriggerUnitFilter units;

    /**
     * Creates a {@link SelectUnitsAction} instance.
     *
     * @param units the filter of the selected units
     */
    public SelectUnitsAction(@NotNull TriggerUnitFilter units) {
        this.units = units;
    }

    /**
     * @return the filter of the selected units
     */
    public @NotNull TriggerUnitFilter getUnits() {
        return this.units;
    }


    /**
     * Runs the action for the player whose triggers run.
     *
     * @param context the context of the evaluation
     * @param trigger the running trigger
     * @return {@code true}: the action finishes at once
     */
    @Override
    public boolean execute(@NotNull TriggerContext context, @NotNull RunningTrigger trigger) {
        Game game = context.getGame();
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        WorldRegion area = this.units.findCurrentRegion(context);
        Map<Player, List<Unit>> found = new LinkedHashMap<>();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            Player owner = unit.findOwner();

            if (owner != null && unit.isInGame() && this.units.matches(context, table, area, unit)) {
                found.computeIfAbsent(owner, player -> new ArrayList<>()).add(unit);
            }
        }

        found.forEach((owner, units) -> game.getSystem(TriggerPresentation.KEY).selectUnits(owner, units));

        return true;
    }
}
