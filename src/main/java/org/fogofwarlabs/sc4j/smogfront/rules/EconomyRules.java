package org.fogofwarlabs.sc4j.smogfront.rules;

import org.fogofwarlabs.sc4j.engine.content.registry.ContentRegistry;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.StandardEconomySystem;
import org.fogofwarlabs.sc4j.engine.game.GameDefinition;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderRegistry;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.*;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.rules.StandardRulesetSettings;
import org.fogofwarlabs.sc4j.engine.rules.requirement.RequirementSystem;
import org.fogofwarlabs.sc4j.smogfront.caligo.*;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.device.ShutdownBehavior;
import org.fogofwarlabs.sc4j.smogfront.mode.*;
import org.fogofwarlabs.sc4j.smogfront.work.*;
import org.jetbrains.annotations.NotNull;

/**
 * Registers the rules of the modes, the devices, the economy, the construction and the work of Smogfront games ({@link SmogfrontRules}):
 * <ul>
 *     <li>the transformations ({@link ModeTransformationSystem}) with the behavior of the orders that switch a mode ({@link ModeSwitchBehavior})
 *     and the module swaps ({@link ModuleSwaps});</li>
 *     <li>the requirements ({@link SmogfrontRequirements}): the declarative requirements of the pack's content behind the rules of the modes,
 *     the bands, the techs of the unit types and the supply limit of {@value SmogfrontRules#SUPPLY_LIMIT};</li>
 *     <li>the economy, whose supply counts up to the supply limit ({@link SupplyLimit}), so that no unit is made past it;</li>
 *     <li>the devices of the map ({@link DeviceSystem}): the buildings that stand on a device or capture one,
 *     their income once per second and the order of a worker that shuts a device down ({@link ShutdownBehavior});</li>
 *     <li>the placement rules ({@link SmogfrontPlacementRules}): the sites on and beside the devices, those of the condensers, and the
 *     drop-offs, which stand {@value SmogfrontPlacementRules#SPACING_CELLS} cells off the resource containers;</li>
 *     <li>the sites of the building vehicles ({@link DeploySites}): a producer that makes a vehicle for a site ({@link SiteBuildBehavior}) and a
 *     vehicle that drives to its site and deploys ({@link SiteDeployBehavior}), the hold on what a unit cannot make now ({@link ProductionHold}),
 *     and the rally points that give a trained unit its first order ({@link DispatchRallyPoints});</li>
 *     <li>the workers ({@link WorkerSystem}), which gather and carry resources at the side of the object they come from ({@link WorkPlaces},
 *     {@link WorkerGatherBehavior}, {@link WorkerReturnBehavior});</li>
 *     <li>the wrecks the destroyed units leave ({@link WreckSystem}), the repairs ({@link RepairSystem}, {@link RepairBehavior}) and the
 *     workers that build a building together ({@link BuildCrews});</li>
 *     <li>the cheats of a game with one person ({@link CheatSystem});</li>
 *     <li>the camps and bands ({@link BandSystem}): a camp keeps a band of its own unit type filled and gives its members the bonuses of its
 *     level ({@link BandModifier}); the base capacity of a faction that no unit provides ({@link BaseCapacity}); the units that regain hit
 *     points and get armor in smog ({@link SmogRegeneration}, {@link SmogArmorModifier}); the condensers that earn condensate from smog
 *     ({@link CondenserSystem}); the weapons that slow and hurt the units they hit ({@link TetherSystem}); and the clouds abilities put down
 *     ({@link CloudEffect}, {@link CloudSystem}).</li>
 * </ul>
 */
public final class EconomyRules {
    /**
     * The share of its hit points a building starts its construction with, in percent; it gains the rest as the construction advances.
     */
    public static final int CONSTRUCTION_START_PERCENT = 10;

    private static final int SECOND_MILLISECONDS = 1000;

    private final @NotNull SmogfrontContent content;
    private final @NotNull StandardRulesetSettings settings;

    /**
     * Creates an {@link EconomyRules} instance over the game's content.
     *
     * @param content  the game's content
     * @param settings the settings of the engine default ruleset of the games
     */
    public EconomyRules(@NotNull SmogfrontContent content, @NotNull StandardRulesetSettings settings) {
        this.content  = content;
        this.settings = settings;
    }


    /**
     * Adds the hit point, armor and weapon damage modifiers of the bands and the armor modifier of the units in smog to a content registry.
     *
     * @param registry the open content registry of a game definition, with the content registered
     * @throws IllegalStateException if the registration is closed
     */
    public void addModifiers(@NotNull ContentRegistry registry) {
        registry.addModifier(Stat.HIT_POINTS, BandModifier.ofHitPoints());
        registry.addModifier(Stat.ARMOR, BandModifier.ofArmor());
        registry.addModifier(Stat.ARMOR, new SmogArmorModifier());
        registry.addModifier(Stat.WEAPON_DAMAGE, BandModifier.ofDamage());
    }

    /**
     * Registers the economy, transformation and device systems, with the phase of the transformations after that of the orders that start them.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addModeSystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(EconomySystem.KEY, context -> new StandardEconomySystem())
               .useSystem(TransformationSystem.KEY, context -> new ModeTransformationSystem())
               .addTickPhaseAfter(OrderSystem.KEY, TransformationSystem.KEY)
               .useSystem(DeviceSystem.KEY, context -> new DeviceSystem(SECOND_MILLISECONDS / SmogfrontRules.TICK_MILLISECONDS,
                                                                        this.content.getShutdownOrder()));
    }

    /**
     * Registers the construction and requirement systems.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addConstructionSystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(ConstructionSystem.KEY, context -> this.createConstruction())
               .useSystem(RequirementSystem.KEY, context -> new SmogfrontRequirements(this.content.getRequirements(), this.content.getOrders(),
                                                                                      this.content.getSupply()));
    }

    /**
     * Creates the construction system of a game: the engine default system with the build order of the engine default ruleset, the placement
     * rules of the game ({@link SmogfrontPlacementRules}) and sites that start at {@value #CONSTRUCTION_START_PERCENT}% of their hit points.
     */
    private @NotNull StandardConstructionSystem createConstruction() {
        return new StandardConstructionSystem.Builder()
                .setBuildOrder(this.content.getOrders().getType(StandardOrder.BUILD))
                .setConstructionStartPercent(CONSTRUCTION_START_PERCENT)
                .setPlacementRulesFactory(SmogfrontPlacementRules::new)
                .build();
    }

    /**
     * Registers the site, production hold, production, rally point, worker, work place, wreck, repair, build crew, module swap and cheat
     * systems.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addWorkSystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(DeploySites.KEY, context -> new DeploySites(this.content.getVehicleOrder(), this.content.getDeployAtOrder()))
               .useSystem(ProductionHold.KEY, context -> new ProductionHold())
               .useSystem(ProductionSystem.KEY,
                          context -> new StandardProductionSystem.Builder(StandardProductionSystem.DEFAULT_QUEUE_CAPACITY).build())
               .useSystem(RallyPoints.KEY, context -> this.createRallyPoints())
               .useSystem(WorkerSystem.KEY, context -> this.createWorkers())
               .useSystem(WorkPlaces.KEY, context -> new WorkPlaces())
               .useSystem(WreckSystem.KEY, context -> new WreckSystem(this.content.getWreckTag(), this.content.getAlloy(),
                                                                      this.content.getOrders().getType(StandardOrder.GATHER),
                                                                      this.content.getOrders().getType(StandardOrder.RETURN_RESOURCES)))
               .useSystem(RepairSystem.KEY, context -> new RepairSystem(this.content.getRepairOrder(), this.content.getInfantryTag(),
                                                                        this.content.getAlloy()))
               .useSystem(BuildCrews.KEY, context -> new BuildCrews(this.content.getOrders().getType(StandardOrder.BUILD),
                                                                    this.content.getRepairOrder()))
               .useSystem(ModuleSwaps.KEY, context -> new ModuleSwaps())
               .useSystem(CheatSystem.KEY, context -> new CheatSystem(this.content.getAlloy(), this.content.getCondensate(),
                                                                      this.content.getSupply(), SmogfrontRules.SUPPLY_LIMIT));
    }

    /**
     * Creates the rally points of a game with the move and gather orders of the engine default ruleset: a made unit gets its first order by
     * where it goes.
     */
    private @NotNull DispatchRallyPoints createRallyPoints() {
        StandardOrders orders = this.content.getOrders();

        return new DispatchRallyPoints(orders.getType(StandardOrder.MOVE), orders.getType(StandardOrder.GATHER), this.content.getDeployAtOrder());
    }

    /**
     * Creates the worker system of a game with the gather, return and build orders and the resource search range of the engine default
     * ruleset, and the repair order of the content.
     */
    private @NotNull WorkerSystem createWorkers() {
        StandardOrders orders = this.content.getOrders();

        return new WorkerSystem(orders.getType(StandardOrder.GATHER), orders.getType(StandardOrder.RETURN_RESOURCES),
                                orders.getType(StandardOrder.BUILD), this.content.getRepairOrder(), this.settings.getResourceSearchRange());
    }

    /**
     * Registers the band, smog regeneration, condenser, tether and cloud systems.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addBandSystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(BandSystem.KEY, context -> new BandSystem())
               .useSystem(SmogRegeneration.KEY, context -> new SmogRegeneration())
               .useSystem(CondenserSystem.KEY, context -> new CondenserSystem(this.content.getCondensate()))
               .useSystem(TetherSystem.KEY, context -> new TetherSystem())
               .useSystem(CloudSystem.KEY, context -> new CloudSystem());
    }

    /**
     * Adds the initializers of the base capacity and the supply limit.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addInitializers(GameDefinition.@NotNull Builder builder) {
        builder.addInitializer(new BaseCapacity())
               .addInitializer(new SupplyLimit(this.content.getSupply(), SmogfrontRules.SUPPLY_LIMIT));
    }

    /**
     * Appends the tick phase of the devices.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addDevicePhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(DeviceSystem.KEY);
    }

    /**
     * Appends the tick phases of the workers and the wrecks.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addWorkPhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(WorkerSystem.KEY)
               .addTickPhase(WreckSystem.KEY);
    }

    /**
     * Appends the tick phase of the cheats.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addCheatPhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(CheatSystem.KEY);
    }

    /**
     * Appends the tick phases of the bands, the regeneration in smog, the condensers, the tethers and the clouds.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addBandPhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(BandSystem.KEY)
               .addTickPhase(SmogRegeneration.KEY)
               .addTickPhase(CondenserSystem.KEY)
               .addTickPhase(TetherSystem.KEY)
               .addTickPhase(CloudSystem.KEY);
    }

    /**
     * Registers the mode switch behavior ({@link ModeSwitchBehavior}) for every order that starts a transformation.
     *
     * @param behaviors the behaviors of the order system of a game
     */
    public void registerModeBehaviors(@NotNull OrderRegistry<OrderBehavior<OrderContext>> behaviors) {
        ModeSwitchBehavior switching = new ModeSwitchBehavior();

        for (OrderType order : this.content.getModeOrders()) {
            behaviors.register(order, switching);
        }
    }

    /**
     * Registers the shutdown and repair behaviors.
     *
     * @param behaviors the behaviors of the order system of a game
     */
    public void registerRepairBehaviors(@NotNull OrderRegistry<OrderBehavior<OrderContext>> behaviors) {
        behaviors.register(this.content.getShutdownOrder(), new ShutdownBehavior());
        behaviors.register(this.content.getRepairOrder(), new RepairBehavior());
    }

    /**
     * Registers the game's own behaviors of the gather and return orders of the engine and the behaviors of the two site orders.
     *
     * @param behaviors the behaviors of the order system of a game
     */
    public void registerWorkBehaviors(@NotNull OrderRegistry<OrderBehavior<OrderContext>> behaviors) {
        StandardOrders orders = this.content.getOrders();

        behaviors.register(orders.getType(StandardOrder.GATHER),
                           new WorkerGatherBehavior(orders.getType(StandardOrder.RETURN_RESOURCES), this.settings.getResourceSearchRange()));
        behaviors.register(orders.getType(StandardOrder.RETURN_RESOURCES), new WorkerReturnBehavior(orders.getType(StandardOrder.GATHER)));

        behaviors.register(this.content.getVehicleOrder(), new SiteBuildBehavior());
        behaviors.register(this.content.getDeployAtOrder(), new SiteDeployBehavior());
    }
}
