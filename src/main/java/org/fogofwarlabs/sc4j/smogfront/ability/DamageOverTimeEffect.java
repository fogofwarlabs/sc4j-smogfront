package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Lets the target unit lose the amount of the ability in hit points each second for the duration of the ability
 * ({@link SmogfrontStatuses#DAMAGE}). The effect {@value #NAME}.
 */
public final class DamageOverTimeEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "damage-over-time";

    /**
     * Creates a {@link DamageOverTimeEffect} instance.
     */
    public DamageOverTimeEffect() {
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
            int amount = AbilityProperties.getValue(cast, AbilityProperties.AMOUNT);
            int duration = AbilityProperties.getValue(cast, AbilityProperties.DURATION);

            cast.getGame().getSystem(StatusSystem.KEY).apply(target, SmogfrontStatuses.DAMAGE, amount, duration, cast.getCaster().findOwner());
        }
    }
}
