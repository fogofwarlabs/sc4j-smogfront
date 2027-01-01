package org.fogofwarlabs.sc4j.smogfront.caligo;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.ability.AbilityProperties;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * Puts a cloud down at the point of the ability: a unit of the cloud type of the ability ({@link CaligoProperties#CLOUD}) that stays for the
 * duration of the ability ({@link CloudSystem#putDown}). The effect {@value #NAME}.
 */
public final class CloudEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "cloud";

    /**
     * Adds the effects of the Caligo abilities to the effects of the game's abilities.
     *
     * @param effects the effects by name, which receive the Caligo effects
     * @return the effects
     */
    public static @NotNull Map<@NotNull String, @NotNull AbilityEffect> addTo(@NotNull Map<@NotNull String, @NotNull AbilityEffect> effects) {
        effects.put(NAME, new CloudEffect());

        return effects;
    }


    /**
     * Creates a {@link CloudEffect} instance.
     */
    public CloudEffect() {
    }

    /**
     * Lets the effect take place for a use the ability system allowed, after the energy is paid and the cooldown started.
     * <p>
     * Puts the cloud of the ability down at the target for the owner of the caster.
     *
     * @param cast the use: the caster, the ability and the target
     */
    @Override
    public void apply(@NotNull AbilityCast cast) {
        Game game = cast.getGame();
        Player owner = cast.getCaster().findOwner();
        UnitType type = game.getContent().getDefinition().getDefinition(cast.getAbility()).get(CaligoProperties.CLOUD);

        if (owner == null || type == null) {
            return;
        }

        game.getSystem(CloudSystem.KEY).putDown(owner, type, cast.getTargetX(), cast.getTargetY(),
                                                AbilityProperties.getValue(cast, AbilityProperties.DURATION));
    }
}
