package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.jetbrains.annotations.NotNull;

/**
 * Gives the target unit to the caster's owner for the duration of the ability; it then goes back to its owner ({@link ControlStatus#control}).
 * The effect {@value #NAME}.
 */
public final class ControlEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "control";

    /**
     * Creates a {@link ControlEffect} instance.
     */
    public ControlEffect() {
    }

    /**
     * Lets the effect take place for a use the ability system allowed, after the energy is paid and the cooldown started.
     *
     * @param cast the use: the caster, the ability and the target
     */
    @Override
    public void apply(@NotNull AbilityCast cast) {
        Unit target = cast.getTarget().findUnit();
        Player owner = cast.getCaster().findOwner();

        if (target != null && owner != null) {
            ControlStatus.control(cast.getGame(), target, owner, AbilityProperties.getValue(cast, AbilityProperties.DURATION));
        }
    }
}
