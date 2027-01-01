package org.fogofwarlabs.sc4j.smogfront.rules;

import org.fogofwarlabs.sc4j.engine.animation.AnimationServices;
import org.fogofwarlabs.sc4j.engine.animation.effect.*;
import org.fogofwarlabs.sc4j.engine.animation.system.AnimationSystem;
import org.fogofwarlabs.sc4j.engine.animation.system.ProjectileVisualBinding;
import org.fogofwarlabs.sc4j.engine.animation.system.StandardAnimationSystem;
import org.fogofwarlabs.sc4j.engine.computer.ComputerController;
import org.fogofwarlabs.sc4j.engine.computer.ComputerPlayerSystem;
import org.fogofwarlabs.sc4j.engine.computer.StandardComputerPlayerSystem;
import org.fogofwarlabs.sc4j.engine.content.economy.ResourceCost;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentRegistry;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderRegistry;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardRuleset;
import org.fogofwarlabs.sc4j.engine.rules.StandardRulesetSettings;
import org.fogofwarlabs.sc4j.engine.trigger.Comparison;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.engine.trigger.Trigger;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerUnitFilter;
import org.fogofwarlabs.sc4j.engine.trigger.action.OutcomeAction;
import org.fogofwarlabs.sc4j.engine.trigger.condition.OpponentsDefeatedCondition;
import org.fogofwarlabs.sc4j.engine.trigger.condition.UnitCountCondition;
import org.fogofwarlabs.sc4j.smogfront.animation.UnitAnimationBinding;
import org.fogofwarlabs.sc4j.smogfront.computer.SmogfrontComputerController;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMapPopulator;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapRules;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Defines the rules of Smogfront games on the engine default ruleset ({@link StandardRuleset}) and sets the order of the systems, the tick
 * phases and the behaviors of the orders, with these parts of the game's own:
 * <ul>
 *     <li>the sight, the smog, the combat and the movement ({@link CombatRules});</li>
 *     <li>the modes, the devices, the economy, the construction and the work ({@link EconomyRules});</li>
 *     <li>the abilities and the transport ({@link AbilityRules});</li>
 *     <li>the effects of the upgrades ({@link UpgradeEffectUtils});</li>
 *     <li>the computer players ({@link SmogfrontComputerController}), which play either faction at the level the setup gives their slot;</li>
 *     <li>the animation system, whose units play the kinds of the {@link UnitAnimationBinding};</li>
 *     <li>the outcome: a player without a building and without a building vehicle ({@link SmogfrontContent#getBaseTag()}) has lost, so has a
 *     player whose machine left the game ({@link PlayerDepartedEvent}), and a player whose opponents all lost has won.</li>
 * </ul>
 * One definition serves every game: a game is played on the map its setup names ({@link SmogfrontMaps}), runs {@value #TICK_MILLISECONDS}
 * milliseconds per tick at normal speed, and each player starts with {@value #START_ALLOY} alloy.
 */
public final class SmogfrontRules {
    /**
     * The nominal duration of one tick of the games, in milliseconds.
     */
    public static final int TICK_MILLISECONDS = 50;

    /**
     * The alloy every player starts with.
     */
    public static final int START_ALLOY = 100;
    /**
     * The most supply the units of one player use.
     */
    public static final int SUPPLY_LIMIT = 120;
    /**
     * The largest distance in world units between a worker and the footprint of the building it places; it reaches from the edge of a device
     * a worker cannot step on to the footprint of the building that stands on the device.
     */
    public static final int BUILD_REACH = 16;

    /**
     * Decides a defeat for the player of every departure the game hears ({@link PlayerDepartedEvent}); a decided player keeps its outcome.
     */
    private static void addDepartureListener(@NotNull Game game) {
        GameOutcome outcome = game.getOutcome();

        game.getEvents().addListener(PlayerDepartedEvent.TYPE, event -> outcome.decide(event.getPlayer(), PlayerOutcome.DEFEAT));
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    private final @NotNull StandardRuleset ruleset;

    private final @NotNull CombatRules combat;
    private final @NotNull EconomyRules economy;
    private final @NotNull AbilityRules abilities;
    private final @NotNull CustomMapRules customMaps;

    /**
     * Creates a {@link SmogfrontRules} instance over the game's content and maps.
     *
     * @param content the game's content
     * @param maps    the game's maps, which the game setups name
     */
    public SmogfrontRules(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        StandardRulesetSettings settings = new StandardRulesetSettings.Builder(content.getOrders())
                .setCommands(content.getCommands())
                .setRequirements(content.getRequirements())
                .setStartResources(ResourceCost.of(content.getAlloy(), START_ALLOY))
                .setBuildReach(BUILD_REACH)
                .addBehaviors(this::registerBehaviors)
                .setMapTriggers(this::createTriggers)
                .build();

        this.content = content;
        this.maps    = maps;

        this.ruleset = new StandardRuleset(settings);

        this.combat     = new CombatRules(content, settings);
        this.economy    = new EconomyRules(content, settings);
        this.abilities  = new AbilityRules(content);
        this.customMaps = new CustomMapRules(content.getAlloy());
    }

    /**
     * Defines Smogfront games on an open game definition: the tick rate, the maps and how they are put into a game
     * ({@link SmogfrontMapPopulator}), the engine default ruleset, the content with the effects of its upgrades, the modifiers, systems,
     * initializers and tick phases of the game's own rules ({@link CombatRules}, {@link EconomyRules}, {@link AbilityRules}) with the computer
     * player and animation systems, and the defeat of a player whose machine leaves. The tick phases run each tick after those of the ruleset.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void define(GameDefinition.@NotNull Builder builder) {
        ContentRegistry registry = builder.getContent();

        builder.setTickRate(TickRate.ofMillis(TICK_MILLISECONDS))
               .setMaps(this.maps.getCatalog())
               .setMapPopulator(new SmogfrontMapPopulator());

        this.ruleset.define(builder);
        this.content.register(registry);

        UpgradeEffectUtils.register(registry, this.content);
        this.combat.addModifiers(registry);
        this.abilities.addModifiers(registry);
        this.economy.addModifiers(registry);
        this.customMaps.addModifiers(registry);

        this.addSystems(builder);
        this.economy.addInitializers(builder);
        this.customMaps.addInitializers(builder);
        builder.addInitializer(SmogfrontRules::addDepartureListener);
        this.addTickPhases(builder);
    }

    /**
     * Registers the systems of the game's rules in the order the games create them.
     */
    private void addSystems(GameDefinition.@NotNull Builder builder) {
        this.economy.addModeSystems(builder);
        this.combat.addSmogSystems(builder);
        this.economy.addConstructionSystems(builder);
        this.combat.addCombatSystems(builder);
        this.economy.addWorkSystems(builder);
        this.combat.addVisibilitySystems(builder);

        builder.useSystem(ComputerPlayerSystem.KEY, context -> new StandardComputerPlayerSystem(this::createController))
               .useSystem(AnimationSystem.KEY, context -> this.createAnimations());

        this.abilities.addSystems(builder);
        this.combat.addAirSystems(builder);
        this.economy.addBandSystems(builder);
        this.customMaps.addSystems(builder);
    }

    /**
     * Appends the tick phases of the game's rules in the order they run; the path finding reads the structures after every other phase.
     */
    private void addTickPhases(GameDefinition.@NotNull Builder builder) {
        this.economy.addDevicePhases(builder);
        this.combat.addSmogPhases(builder);
        this.economy.addWorkPhases(builder);
        this.combat.addMovementPhases(builder);
        this.economy.addCheatPhases(builder);
        this.abilities.addTickPhases(builder);
        this.economy.addBandPhases(builder);
        this.combat.addPathPhases(builder);
        this.customMaps.addTickPhases(builder);
    }

    /**
     * Registers the behaviors of the game's own orders of a game and the game's own behaviors of orders of the engine. The behaviors of the
     * attack and hold orders are wrapped last ({@link CombatRules#registerFacingBehaviors}).
     *
     * @param game      the game
     * @param behaviors the behaviors of the game's order system
     */
    private void registerBehaviors(@NotNull Game game, @NotNull OrderRegistry<OrderBehavior<OrderContext>> behaviors) {
        this.economy.registerModeBehaviors(behaviors);
        this.combat.registerIdleBehaviors(game, behaviors);
        this.economy.registerRepairBehaviors(behaviors);
        this.combat.registerMoveBehaviors(game, behaviors);
        this.economy.registerWorkBehaviors(behaviors);
        this.abilities.registerBehaviors(game, behaviors);
        this.combat.registerFacingBehaviors(game, behaviors);
    }

    /**
     * Creates the triggers that decide a game on a map: the map's own triggers on a custom map, otherwise for the players of the map's start
     * locations: a player without a unit of the base tag loses, and a player whose opponents all lost wins.
     *
     * @param map the map of the game
     * @return the triggers, in run order
     */
    private @NotNull List<@NotNull Trigger> createTriggers(@NotNull MapModel map) {
        List<Trigger> customTriggers = CustomMapRules.findTriggers(map);

        if (customTriggers != null) {
            return customTriggers;
        }

        TriggerUnitFilter bases = new TriggerUnitFilter(PlayerSelector.CURRENT, null, this.content.getBaseTag(), null);
        Trigger.Builder defeat = new Trigger.Builder().addCondition(new UnitCountCondition(bases, Comparison.AT_MOST, 0))
                                                      .addAction(new OutcomeAction(PlayerSelector.CURRENT, PlayerOutcome.DEFEAT));
        Trigger.Builder victory = new Trigger.Builder().addCondition(new OpponentsDefeatedCondition(PlayerSelector.CURRENT))
                                                       .addAction(new OutcomeAction(PlayerSelector.CURRENT, PlayerOutcome.VICTORY));

        for (StartLocation location : map.getStartLocations()) {
            defeat.addPlayer(location.getSlotIndex());
            victory.addPlayer(location.getSlotIndex());
        }

        return List.of(defeat.build(), victory.build());
    }

    /**
     * Creates the controller of a computer player: the game's own computer player, or the one a custom map gives the slot
     * ({@link CustomMapRules#createController}).
     */
    private @NotNull ComputerController createController(@NotNull Game game, @NotNull Player player) {
        return this.customMaps.createController(game, player, (computerGame, computerPlayer) ->
                new SmogfrontComputerController(this.content, computerGame, computerPlayer));
    }

    /**
     * Creates the animation system of a game: the engine default system with the engine default services, the clip binding for the units and
     * the engine default binding for the projectiles.
     */
    private @NotNull StandardAnimationSystem createAnimations() {
        StandardMovementEffects movementEffects = new StandardMovementEffects(this.ruleset.getSettings().getMotionModel());
        AnimationServices services = new AnimationServices.Builder().add(SoundEffects.class, new StandardSoundEffects())
                                                                    .add(MovementEffects.class, movementEffects)
                                                                    .add(WeaponEffects.class, new StandardWeaponEffects())
                                                                    .build();

        return new StandardAnimationSystem.Builder().addBinding(new UnitAnimationBinding(this.content.getOrders()))
                                                    .addBinding(new ProjectileVisualBinding())
                                                    .setServices(services)
                                                    .build();
    }
}
