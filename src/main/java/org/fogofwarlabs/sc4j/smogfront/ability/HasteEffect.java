package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Makes the target unit faster by the percentage of the ability ({@link AbilityProperties#PERCENT}) for its duration: its speed and the rate of
 * fire of its weapons ({@link SmogfrontStatuses#HASTE}). The effect {@value #NAME}.
 */
public final class HasteEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "haste";

    /**
     * Creates a {@link HasteEffect} instance.
     */
    public HasteEffect() {
    }

    /**
     * Lets the effect take place for a use the ability system allowed, after the energy is paid and the cooldown started.
     *
     * @param cast the use: the caster, the ability and the target
     */
    @Override
    public void apply(@NotNull AbilityCast cast) {
        Unit target = cast.getTarget().findUnit();

        if (target != null) {
            int percent = AbilityProperties.getValue(cast, AbilityProperties.PERCENT);
            int duration = AbilityProperties.getValue(cast, AbilityProperties.DURATION);

            cast.getGame().getSystem(StatusSystem.KEY).apply(target, SmogfrontStatuses.HASTE, percent, duration, cast.getCaster().findOwner());
        }
    }
}
