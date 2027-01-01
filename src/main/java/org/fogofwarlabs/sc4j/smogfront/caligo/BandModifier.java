package org.fogofwarlabs.sc4j.smogfront.caligo;

import org.fogofwarlabs.sc4j.engine.content.property.IntProperty;
import org.fogofwarlabs.sc4j.engine.content.type.ContentType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatModifier;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.jetbrains.annotations.NotNull;

/**
 * Changes a stat of a member of a band by a bonus of its camp's type ({@link BandSystem#findCamp}): the hit points by a share
 * ({@link CaligoProperties#BAND_HIT_POINTS}), the armor and the damage of each hit by an amount ({@link CaligoProperties#BAND_ARMOR},
 * {@link CaligoProperties#BAND_DAMAGE}). A query without a unit, and a unit without camp, keep their value.
 *
 * @param <S> the subject type of the stat
 */
public final class BandModifier<S extends ContentType> implements StatModifier<S> {
    private static final int PERCENT = 100;

    /**
     * Creates a {@link BandModifier} instance for the hit points of the members.
     *
     * @return the created {@link BandModifier} instance
     */
    public static @NotNull BandModifier<UnitType> ofHitPoints() {
        return new BandModifier<>(CaligoProperties.BAND_HIT_POINTS, true);
    }

    /**
     * Creates a {@link BandModifier} instance for the armor of the members.
     *
     * @return the created {@link BandModifier} instance
     */
    public static @NotNull BandModifier<UnitType> ofArmor() {
        return new BandModifier<>(CaligoProperties.BAND_ARMOR, false);
    }

    /**
     * Creates a {@link BandModifier} instance for the damage of the weapons of the members.
     *
     * @param <S> the subject type of the damage stat
     * @return the created {@link BandModifier} instance
     */
    public static <S extends ContentType> @NotNull BandModifier<S> ofDamage() {
        return new BandModifier<>(CaligoProperties.BAND_DAMAGE, false);
    }


    private final @NotNull IntProperty bonus;
    private final boolean share;

    private BandModifier(@NotNull IntProperty bonus, boolean share) {
        this.bonus = bonus;
        this.share = share;
    }

    /**
     * Applies this modifier to a value.
     * <p>
     * Adds the bonus of the camp of the query's unit; a query without a unit and a unit without camp keep the value.
     *
     * @param query the query: the game content, the player, the subject if any ({@link StatQuery#findSubject()}) and the unit the value is for
     * @param value the value before this modifier
     * @return the value after this modifier
     */
    @Override
    public int apply(@NotNull StatQuery<S> query, int value) {
        Unit unit = query.findUnit();
        Unit camp = unit != null ? query.getGame().getSystem(BandSystem.KEY).findCamp(unit) : null;
        UnitType campType = camp != null ? camp.findType() : null;

        if (campType == null) {
            return value;
        }

        int amount = query.getGame().getContent().getTable(UnitType.KIND).get(this.bonus, campType);

        return this.share ? value + value * amount / PERCENT : value + amount;
    }
}
