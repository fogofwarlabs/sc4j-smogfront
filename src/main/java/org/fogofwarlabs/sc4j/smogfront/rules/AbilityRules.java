package org.fogofwarlabs.sc4j.smogfront.rules;

import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.ability.AbilitySystem;
import org.fogofwarlabs.sc4j.engine.ability.CastBehavior;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.cargo.CargoSystem;
import org.fogofwarlabs.sc4j.engine.cargo.LoadBehavior;
import org.fogofwarlabs.sc4j.engine.cargo.UnloadBehavior;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentRegistry;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.GameDefinition;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderRegistry;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.modifier.TechResearchedModifier;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.fogofwarlabs.sc4j.smogfront.ability.*;
import org.fogofwarlabs.sc4j.smogfront.caligo.CloudEffect;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.transport.LiftBehavior;
import org.fogofwarlabs.sc4j.smogfront.transport.TransportSystem;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * Registers the rules of the abilities and the transport of Smogfront games ({@link SmogfrontRules}):
 * <ul>
 *     <li>the energy of the units ({@link MinuteEnergySystem}), the abilities that use it ({@link SmogfrontAbilitySystem}) with their effects
 *     ({@link AbilityEffectUtils}, {@link CloudEffect}), and the statuses the effects put on units ({@link SmogfrontStatuses}), which change the
 *     speed and the weapon cooldown ({@link StatusSpeedModifier}, {@link StatusCooldownModifier});</li>
 *     <li>the units that carry other units ({@link TransportSystem}) and wrecks ({@link WreckLiftSystem}).</li>
 * </ul>
 */
public final class AbilityRules {
    private final @NotNull SmogfrontContent content;

    /**
     * Creates an {@link AbilityRules} instance over the game's content.
     *
     * @param content the game's content
     */
    public AbilityRules(@NotNull SmogfrontContent content) {
        this.content = content;
    }


    /**
     * Adds the modifiers of the statuses and of the techs that raise the maximum energy to a content registry.
     *
     * @param registry the open content registry of a game definition, with the content registered
     * @throws IllegalStateException if the registration is closed
     */
    public void addModifiers(@NotNull ContentRegistry registry) {
        registry.addModifier(Stat.TOP_SPEED, new StatusSpeedModifier());
        registry.addModifier(Stat.ACCELERATION, new StatusSpeedModifier());
        registry.addModifier(Stat.WEAPON_COOLDOWN, new StatusCooldownModifier());

        for (TechType tech : this.content.getTechs()) {
            Integer bonus = this.content.findValue(tech, AbilityProperties.ENERGY_BONUS);

            if (bonus != null && bonus > 0) {
                registry.addModifier(Stat.MAXIMUM_ENERGY, new TechResearchedModifier<>(tech, bonus));
            }
        }
    }

    /**
     * Registers the energy, status, ability and transport systems.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addSystems(GameDefinition.@NotNull Builder builder) {
        Map<String, AbilityEffect> effects = CloudEffect.addTo(AbilityEffectUtils.create(this.content.getAlloy(), this.content.getSupply()));

        builder.useSystem(EnergySystem.KEY, context -> new MinuteEnergySystem())
               .useSystem(StatusSystem.KEY, context -> SmogfrontStatuses.createSystem())
               .useSystem(AbilitySystem.KEY, context -> SmogfrontAbilitySystem.create(this.content, effects))
               .useSystem(CargoSystem.KEY, context -> new TransportSystem())
               .useSystem(WreckLiftSystem.KEY, context -> new WreckLiftSystem(this.content.getAlloy(), this.content.getLiftOrder()))
               .addEventListeners(SmogfrontStatuses::addListeners);
    }

    /**
     * Appends the tick phases of the energy and the statuses.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addTickPhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(EnergySystem.KEY)
               .addTickPhase(StatusSystem.KEY);
    }

    /**
     * Registers the behavior of every ability order and of the orders that load, unload and lift.
     *
     * @param game      the game
     * @param behaviors the behaviors of the game's order system
     */
    public void registerBehaviors(@NotNull Game game, @NotNull OrderRegistry<OrderBehavior<OrderContext>> behaviors) {
        CastBehavior casting = new CastBehavior(game.getSystem(AbilitySystem.KEY));
        CargoSystem cargo = game.getSystem(CargoSystem.KEY);

        for (OrderType order : this.content.getOrderTypes()) {
            if (SmogfrontAbilitySystem.isAbility(game, order)) {
                behaviors.register(order, casting);
            }
        }

        behaviors.register(this.content.getOrders().getType(StandardOrder.LOAD), new LoadBehavior(cargo, TransportSystem.REACH));
        behaviors.register(this.content.getOrders().getType(StandardOrder.UNLOAD), new UnloadBehavior(cargo, TransportSystem.REACH));
        behaviors.register(this.content.getLiftOrder(), new LiftBehavior());
    }
}
