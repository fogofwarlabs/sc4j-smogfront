package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.client.command.StandardSelectionRules;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.jetbrains.annotations.NotNull;

/**
 * Holds the selection rules of the game: the engine default rules without the marks abilities put down, such as clouds, which nobody selects.
 */
public final class SmogfrontSelectionRules extends StandardSelectionRules {
    private final @NotNull TypeTable<UnitType> types;
    private final @NotNull UnitTag marker;

    /**
     * Creates a {@link SmogfrontSelectionRules} instance.
     *
     * @param view   the view of the game, whose local player selects
     * @param types  the unit types of the game
     * @param marker the unit tag of the marks abilities put down
     */
    public SmogfrontSelectionRules(@NotNull GameView view, @NotNull TypeTable<UnitType> types, @NotNull UnitTag marker) {
        super(view);

        this.types  = types;
        this.marker = marker;
    }

    /**
     * Tells whether the local player may select a unit at all: the unit is in the game and placed, has an owner, the viewed player sees it and
     * it is no mark.
     *
     * @param unit the unit
     * @return {@code true} if the unit may be selected, {@code false} otherwise
     */
    @Override
    public boolean isListable(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return super.isListable(unit) && (type == null || !this.types.has(UnitProperties.TAGS, type, this.marker));
    }
}
