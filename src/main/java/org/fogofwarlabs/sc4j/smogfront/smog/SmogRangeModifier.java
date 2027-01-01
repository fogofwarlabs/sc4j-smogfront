package org.fogofwarlabs.sc4j.smogfront.smog;

import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.WeaponType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatModifier;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.jetbrains.annotations.NotNull;

/**
 * Adds the range bonus of the cleaners of a unit's owner where the unit stands to the range of its weapons ({@link SmogSystem#getWeaponRange}):
 * the modifier of {@link Stat#WEAPON_RANGE} of Smogfront games. A query without a unit keeps its value.
 */
public final class SmogRangeModifier implements StatModifier<WeaponType> {
    /**
     * Creates a {@link SmogRangeModifier} instance.
     */
    public SmogRangeModifier() {
    }

    /**
     * Applies this modifier to a value.
     * <p>
     * Gives the weapon range of the query's unit where it stands, or the value for a query without a unit.
     *
     * @param query the query: the game content, the player, the subject if any ({@link StatQuery#findSubject()}) and the unit the value is for
     * @param value the value before this modifier
     * @return the value after this modifier
     */
    @Override
    public int apply(@NotNull StatQuery<WeaponType> query, int value) {
        Unit unit = query.findUnit();

        return unit != null ? query.getGame().getSystem(SmogSystem.KEY).getWeaponRange(unit, value) : value;
    }
}
