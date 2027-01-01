package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Gives the target unit the amount of the ability in hit points ({@link AbilityProperties#AMOUNT}), up to its full hit points: the effect
 * {@value #NAME}. A target without missing hit points is refused ({@link RepairSystem#NOT_DAMAGED}).
 */
public final class HealEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "heal";

    /**
     * Creates a {@link HealEffect} instance.
     */
    public HealEffect() {
    }

    /**
     * Checks whether the effect may take place for a use, beyond the checks of the ability system (owner, completion, energy, cooldown, target
     * filter). Previews ask it too, so it changes nothing.
     * <p>
     * A cast without target is refused with {@link ActionVerdict#INVALID_TARGET}, a target that misses no hit points with
     * {@link RepairSystem#NOT_DAMAGED}.
     *
     * @param cast the use: the caster, the ability and the target
     * @return {@link ActionVerdict#ALLOWED} if the effect may take place, else why not
     */
    @Override
    public @NotNull ActionVerdict check(@NotNull AbilityCast cast) {
        Unit target = cast.getTarget().findUnit();
        CombatSystem combat = cast.getGame().getSystem(CombatSystem.KEY);

        if (target == null) {
            return ActionVerdict.INVALID_TARGET;
        }

        boolean damaged = combat.getHitPoints(target) < combat.getMaximumHitPoints(target);

        return damaged ? ActionVerdict.ALLOWED : RepairSystem.NOT_DAMAGED;
    }

    /**
     * Lets the effect take place for a use the ability system allowed, after the energy is paid and the cooldown started.
     *
     * @param cast the use: the caster, the ability and the target
     */
    @Override
    public void apply(@NotNull AbilityCast cast) {
        Unit target = cast.getTarget().findUnit();
        CombatSystem combat = cast.getGame().getSystem(CombatSystem.KEY);

        if (target != null) {
            int healed = combat.getHitPoints(target) + AbilityProperties.getValue(cast, AbilityProperties.AMOUNT) * FixedPointUtils.ONE;

            combat.setHitPoints(target, Math.min(combat.getMaximumHitPoints(target), healed));
        }
    }
}
