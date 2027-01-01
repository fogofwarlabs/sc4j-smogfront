package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Lets the caster hold the target device for the duration of the ability wherever it goes ({@link DeviceSystem#seize}): a stopped device
 * that may start runs again at once, and the caster earns the income of its type. The effect {@value #NAME}.
 */
public final class SeizeDeviceEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "seize-device";

    /**
     * Creates a {@link SeizeDeviceEffect} instance.
     */
    public SeizeDeviceEffect() {
    }

    /**
     * Checks whether the effect may take place for a use, beyond the checks of the ability system (owner, completion, energy, cooldown, target
     * filter). Previews ask it too, so it changes nothing.
     * <p>
     * A caster that holds a device is refused with {@link ActionVerdict#BUSY}, a target that is no free device with
     * {@link ActionVerdict#INVALID_TARGET}.
     *
     * @param cast the use: the caster, the ability and the target
     * @return {@link ActionVerdict#ALLOWED} if the effect may take place, else why not
     */
    @Override
    public @NotNull ActionVerdict check(@NotNull AbilityCast cast) {
        DeviceSystem devices = cast.getGame().getSystem(DeviceSystem.KEY);
        Unit target = cast.getTarget().findUnit();

        if (devices.findDevice(cast.getCaster()) != null) {
            return ActionVerdict.BUSY;
        }

        if (target == null || devices.findHolder(target) != null || !devices.canStop(target) && !devices.isStopped(target)) {
            return ActionVerdict.INVALID_TARGET;
        }

        return ActionVerdict.ALLOWED;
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
            cast.getGame().getSystem(DeviceSystem.KEY).seize(cast.getCaster(), target, AbilityProperties.getValue(cast, AbilityProperties.DURATION));
        }
    }
}
