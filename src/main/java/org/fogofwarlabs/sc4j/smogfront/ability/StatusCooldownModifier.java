package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.WeaponType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatModifier;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Shortens the cooldown of the weapons of a unit by its haste ({@link SmogfrontStatuses#HASTE}): the modifier of
 * {@link Stat#WEAPON_COOLDOWN} of Smogfront games. A query without a unit keeps its value; a cooldown stays at least one tick.
 */
public final class StatusCooldownModifier implements StatModifier<WeaponType> {
    private static final int PERCENT = 100;

    /**
     * Creates a {@link StatusCooldownModifier} instance.
     */
    public StatusCooldownModifier() {
    }

    /**
     * Applies this modifier to a value.
     * <p>
     * Divides the cooldown by the haste factor of the query's unit; a query without a unit keeps its value.
     *
     * @param query the query: the game content, the player, the subject if any ({@link StatQuery#findSubject()}) and the unit the value is for
     * @param value the value before this modifier
     * @return the value after this modifier
     */
    @Override
    public int apply(@NotNull StatQuery<WeaponType> query, int value) {
        Unit unit = query.findUnit();
        int haste = unit != null ? query.getGame().getSystem(StatusSystem.KEY).getStrength(unit, SmogfrontStatuses.HASTE) : 0;

        return haste > 0 ? Math.max(1, value * PERCENT / (PERCENT + haste)) : value;
    }
}
