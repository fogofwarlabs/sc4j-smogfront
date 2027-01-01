package org.fogofwarlabs.sc4j.smogfront.caligo;

import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatModifier;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Adds the smog armor of a unit's type ({@link CaligoProperties#SMOG_ARMOR}) to the armor of a unit that stands in smog
 * ({@link SmogSystem#isSmog}). A query without a unit keeps its value.
 */
public final class SmogArmorModifier implements StatModifier<UnitType> {
    /**
     * Creates a {@link SmogArmorModifier} instance.
     */
    public SmogArmorModifier() {
    }

    /**
     * Applies this modifier to a value.
     * <p>
     * Adds the smog armor of the type of the query's unit if the unit stands in smog.
     *
     * @param query the query: the game content, the player, the subject if any ({@link StatQuery#findSubject()}) and the unit the value is for
     * @param value the value before this modifier
     * @return the value after this modifier
     */
    @Override
    public int apply(@NotNull StatQuery<UnitType> query, int value) {
        Unit unit = query.findUnit();
        UnitType type = unit != null ? unit.findType() : null;

        if (unit == null || type == null) {
            return value;
        }

        Game game = query.getGame();
        int armor = game.getContent().getTable(UnitType.KIND).get(CaligoProperties.SMOG_ARMOR, type);

        return armor != 0 && game.getSystem(SmogSystem.KEY).isSmog(unit.getPositionX(), unit.getPositionY()) ? value + armor : value;
    }
}
