package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Stops the target device at once and keeps it from starting again for the duration of the ability ({@link DeviceSystem#stopFor}), whoever
 * holds it. The effect {@value #NAME}.
 */
public final class StopDeviceEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "stop-device";

    /**
     * Creates a {@link StopDeviceEffect} instance.
     */
    public StopDeviceEffect() {
    }

    /**
     * Checks whether the effect may take place for a use, beyond the checks of the ability system (owner, completion, energy, cooldown, target
     * filter). Previews ask it too, so it changes nothing.
     *
     * @param cast the use: the caster, the ability and the target
     * @return {@link ActionVerdict#ALLOWED} for a running device that can be stopped, else {@link ActionVerdict#INVALID_TARGET}
     */
    @Override
    public @NotNull ActionVerdict check(@NotNull AbilityCast cast) {
        Unit target = cast.getTarget().findUnit();

        return target != null && cast.getGame().getSystem(DeviceSystem.KEY).canStop(target) ? ActionVerdict.ALLOWED : ActionVerdict.INVALID_TARGET;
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
            cast.getGame().getSystem(DeviceSystem.KEY).stopFor(target, AbilityProperties.getValue(cast, AbilityProperties.DURATION));
        }
    }
}
