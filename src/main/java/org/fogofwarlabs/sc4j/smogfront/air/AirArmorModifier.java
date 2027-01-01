package org.fogofwarlabs.sc4j.smogfront.air;

import org.fogofwarlabs.sc4j.engine.content.definition.PlayerProperties;
import org.fogofwarlabs.sc4j.engine.content.table.PlayerTable;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatModifier;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.fogofwarlabs.sc4j.smogfront.ability.AbilityProperties;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Adds the armor of the researched air armor techs ({@link AbilityProperties#AIR_ARMOR_BONUS}) to the air units of a player: the modifier of
 * {@link Stat#ARMOR} of Smogfront games.
 */
public final class AirArmorModifier implements StatModifier<UnitType> {
    private final @NotNull List<@NotNull TechType> techs;

    /**
     * Creates an {@link AirArmorModifier} instance.
     *
     * @param techs the techs that add armor to air units
     */
    public AirArmorModifier(@NotNull List<@NotNull TechType> techs) {
        this.techs = List.copyOf(techs);
    }

    /**
     * Applies this modifier to a value.
     * <p>
     * Adds the armor of every air armor tech the player researched for an air unit type; any other unit type keeps its value.
     *
     * @param query the query: the game content, the player, the subject if any ({@link StatQuery#findSubject()}) and the unit the value is for
     * @param value the value before this modifier
     * @return the value after this modifier
     */
    @Override
    public int apply(@NotNull StatQuery<UnitType> query, int value) {
        Game game = query.getGame();
        TypeTable<UnitType> units = game.getContent().getTable(UnitType.KIND);

        if (!AirProperties.isAirborne(units, query.findUnitType())) {
            return value;
        }

        TypeTable<TechType> values = game.getContent().getTable(TechType.KIND);
        PlayerTable<TechType> researched = game.getContent().getPlayerTable(TechType.KIND);
        int armor = value;

        for (int index = 0; index < this.techs.size(); index++) {
            TechType tech = this.techs.get(index);

            if (researched.get(PlayerProperties.TECH_RESEARCHED, query.getPlayer(), tech)) {
                armor += values.get(AbilityProperties.AIR_ARMOR_BONUS, tech);
            }
        }

        return armor;
    }
}
