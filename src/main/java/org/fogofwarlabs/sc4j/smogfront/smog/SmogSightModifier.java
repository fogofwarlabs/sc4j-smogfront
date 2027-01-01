package org.fogofwarlabs.sc4j.smogfront.smog;

import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatModifier;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.jetbrains.annotations.NotNull;

/**
 * Changes the sight range of a unit by the smog where it stands ({@link SmogSystem#getSightRange}): the modifier of {@link Stat#SIGHT_RANGE}
 * of Smogfront games. A query without a unit keeps its value.
 */
public final class SmogSightModifier implements StatModifier<UnitType> {
    /**
     * Creates a {@link SmogSightModifier} instance.
     */
    public SmogSightModifier() {
    }

    /**
     * Applies this modifier to a value.
     * <p>
     * Gives the sight range of the query's unit where it stands, or the value for a query without a unit.
     *
     * @param query the query: the game content, the player, the subject if any ({@link StatQuery#findSubject()}) and the unit the value is for
     * @param value the value before this modifier
     * @return the value after this modifier
     */
    @Override
    public int apply(@NotNull StatQuery<UnitType> query, int value) {
        Unit unit = query.findUnit();
        UnitType type = unit != null ? unit.findType() : null;

        return unit != null && type != null ? query.getGame().getSystem(SmogSystem.KEY).getSightRange(unit, type, value) : value;
    }
}
