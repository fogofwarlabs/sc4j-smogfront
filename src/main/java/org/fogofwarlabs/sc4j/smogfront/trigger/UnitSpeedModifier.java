package org.fogofwarlabs.sc4j.smogfront.trigger;

import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatModifier;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.jetbrains.annotations.NotNull;

/**
 * Changes the top speed of a unit by the speed a map gave it ({@link UnitMobility}): a modifier of {@link Stat#TOP_SPEED}. A query without a unit
 * keeps its value.
 */
public final class UnitSpeedModifier implements StatModifier<UnitType> {
    /**
     * Creates a {@link UnitSpeedModifier} instance.
     */
    public UnitSpeedModifier() {
    }

    /**
     * Applies this modifier to a value.
     *
     * @param query the query: the game content, the player, the subject if any ({@link StatQuery#findSubject()}) and the unit the value is for
     * @param value the value before this modifier
     * @return the value times the speed of the query's unit, or the value for a query without a unit
     */
    @Override
    public int apply(@NotNull StatQuery<UnitType> query, int value) {
        Unit unit = query.findUnit();

        if (unit == null) {
            return value;
        }

        int percent = query.getGame().getSystem(UnitMobility.KEY).getSpeed(unit);

        return percent != UnitMobility.NORMAL_SPEED ? (int) ((long) value * percent / UnitMobility.NORMAL_SPEED) : value;
    }
}
