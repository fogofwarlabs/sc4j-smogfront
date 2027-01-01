package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatModifier;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Changes the top speed and the acceleration of a unit by its slow and its haste ({@link SmogfrontStatuses}): the modifier of
 * {@link Stat#TOP_SPEED} and {@link Stat#ACCELERATION} of Smogfront games. A query without a unit keeps its value.
 */
public final class StatusSpeedModifier implements StatModifier<UnitType> {
    private static final int PERCENT = 100;

    /**
     * Creates a {@link StatusSpeedModifier} instance.
     */
    public StatusSpeedModifier() {
    }

    /**
     * Applies this modifier to a value.
     * <p>
     * Multiplies the value by the speed factor of the query's unit; a query without a unit keeps its value.
     *
     * @param query the query: the game content, the player, the subject if any ({@link StatQuery#findSubject()}) and the unit the value is for
     * @param value the value before this modifier
     * @return the value after this modifier
     */
    @Override
    public int apply(@NotNull StatQuery<UnitType> query, int value) {
        Unit unit = query.findUnit();

        if (unit == null) {
            return value;
        }

        StatusSystem statuses = query.getGame().getSystem(StatusSystem.KEY);
        int slow = statuses.getStrength(unit, SmogfrontStatuses.SLOW);
        int haste = statuses.getStrength(unit, SmogfrontStatuses.HASTE);

        return (int) ((long) value * Math.max(1, PERCENT - slow + haste) / PERCENT);
    }
}
