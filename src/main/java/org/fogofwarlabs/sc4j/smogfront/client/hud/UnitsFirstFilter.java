package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.client.command.SelectionFilter;
import org.fogofwarlabs.sc4j.engine.client.command.SelectionRules;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Keeps a selection free of a mix of units and structures: a chosen structure stays only while no unit is chosen. A box around a base so
 * selects the units in it, and the structures only when it holds no unit.
 */
public final class UnitsFirstFilter extends SelectionFilter<Unit> {
    private final @NotNull TypeTable<UnitType> types;

    /**
     * Creates a {@link UnitsFirstFilter} instance.
     *
     * @param capacity the most units a selection holds
     * @param rules    the selection rules
     * @param types    the unit types of the game
     * @throws IllegalArgumentException if the capacity is not positive
     */
    public UnitsFirstFilter(int capacity, @NotNull SelectionRules<Unit> rules, @NotNull TypeTable<UnitType> types) {
        super(capacity, rules);

        this.types = types;
    }

    private boolean isStructure(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null && this.types.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE);
    }


    /**
     * Chooses the units of a box. Each candidate stands for its main unit; the units that may be selected and join a multiple selection are
     * taken. If none does, the last unit that may be selected is the result alone.
     * <p>
     * Structures are taken only if no unit is.
     *
     * @param listed the units inside the box, in the game's search order
     * @return the chosen units, at most {@link #getCapacity}
     */
    @Override
    public @NotNull List<Unit> filterBox(@NotNull List<Unit> listed) {
        return this.preferUnits(super.filterBox(listed));
    }

    /**
     * Adds units to a selection. The added units join only if the first selected unit and the first added unit both join a multiple selection;
     * once the selection is full, an added unit replaces only an earlier added unit with a lower key.
     * <p>
     * The structures leave a merged selection that holds a unit.
     *
     * @param selection the current selection in order
     * @param added     the chosen units to add
     * @return the merged selection, or the current selection itself if nothing can be added
     */
    @Override
    public @NotNull List<Unit> merge(@NotNull List<Unit> selection, @NotNull List<Unit> added) {
        return this.preferUnits(super.merge(selection, added));
    }

    private @NotNull List<@NotNull Unit> preferUnits(@NotNull List<@NotNull Unit> chosen) {
        List<Unit> units = chosen.stream().filter(unit -> !this.isStructure(unit)).toList();

        return units.isEmpty() || units.size() == chosen.size() ? chosen : units;
    }
}
