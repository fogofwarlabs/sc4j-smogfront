package org.fogofwarlabs.sc4j.smogfront.rules;

import org.fogofwarlabs.sc4j.engine.collision.CollisionSystem;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.combat.StandardCombatSystem;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentRegistry;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.GameDefinition;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.movement.MotionModel;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.order.OrderRegistry;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.rules.StandardRulesetSettings;
import org.fogofwarlabs.sc4j.engine.visibility.StandardVisibilitySystem;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.AbilityProperties;
import org.fogofwarlabs.sc4j.smogfront.air.AirArmorModifier;
import org.fogofwarlabs.sc4j.smogfront.air.AirSpreadSystem;
import org.fogofwarlabs.sc4j.smogfront.air.FlightSystem;
import org.fogofwarlabs.sc4j.smogfront.cheat.RevealingVisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.combat.*;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.movement.*;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogConcealment;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogRangeModifier;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSightModifier;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.fogofwarlabs.sc4j.smogfront.turret.TurretSystem;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Registers the rules of the sight, the smog, the combat and the movement of Smogfront games ({@link SmogfrontRules}):
 * <ul>
 *     <li>the smog ({@link SmogSystem}) of the devices and the basins of the map, which cuts the sight range of the units that stand in it,
 *     while the cleaners add sight and weapon range ({@link SmogSightModifier}, {@link SmogRangeModifier}), and hides them from the players
 *     that do not see them there ({@link SmogConcealment}), and the sight of a player who revealed the map
 *     ({@link RevealingVisibilitySystem});</li>
 *     <li>the combat system with a hit that deals at least one point of damage, which lets an attack order hit a unit of any owner while units
 *     take on their own only enemies ({@link SmogfrontCombatSystem}), and the records of the shots and the attackers of each unit
 *     ({@link ShotRecords}), with the behaviors of a unit that guards its post ({@link SentryBehavior}, {@link GuardPosts}) and of one that
 *     attacks on its way ({@link AdvanceBehavior}), the idle order of the armed units and buildings that cannot move
 *     ({@link StandGuardBehavior}), and the turn of an attacking unit to its target ({@link FacingBehavior}), or of its turret
 *     ({@link TurretSystem});</li>
 *     <li>the movement, which never lets a ground unit step into another unit and leads it around the units in its way
 *     ({@link GroundMovementSystem}), the collision system with a search distance for the position of a trained unit of
 *     {@value #SPAWN_SEARCH_DISTANCE}, which puts a trained unit at the edge of its producer and keeps standing units in place
 *     ({@link ExitCollisionSystem}), the path finding that keeps the box of a unit clear of obstacles ({@link BoxPathfindingSystem}), and the
 *     traffic of the moving units ({@link TrafficSystem}) with the behavior of the move order ({@link MarchBehavior});</li>
 *     <li>the air units ({@link FlightSystem}), which spread at rest ({@link AirSpreadSystem}) and get armor from techs
 *     ({@link AirArmorModifier}).</li>
 * </ul>
 */
public final class CombatRules {
    /**
     * The largest distance in world units from a producer's position at which a free position for a trained unit is searched; it reaches past
     * the edge of the largest producer.
     */
    public static final int SPAWN_SEARCH_DISTANCE = 320;

    private final @NotNull SmogfrontContent content;
    private final @NotNull StandardRulesetSettings settings;

    /**
     * Creates a {@link CombatRules} instance over the game's content.
     *
     * @param content  the game's content
     * @param settings the settings of the engine default ruleset of the games
     */
    public CombatRules(@NotNull SmogfrontContent content, @NotNull StandardRulesetSettings settings) {
        this.content  = content;
        this.settings = settings;
    }


    /**
     * Adds the sight and weapon range modifiers of the smog and the armor modifier of the air armor techs to a content registry.
     *
     * @param registry the open content registry of a game definition, with the content registered
     * @throws IllegalStateException if the registration is closed
     */
    public void addModifiers(@NotNull ContentRegistry registry) {
        registry.addModifier(Stat.SIGHT_RANGE, new SmogSightModifier());
        registry.addModifier(Stat.WEAPON_RANGE, new SmogRangeModifier());
        registry.addModifier(Stat.ARMOR, new AirArmorModifier(this.collectAirArmorTechs()));
    }

    /**
     * Collects the techs of the content that add armor to air units ({@link AbilityProperties#AIR_ARMOR_BONUS}).
     */
    private @NotNull List<@NotNull TechType> collectAirArmorTechs() {
        List<TechType> techs = new ArrayList<>();

        for (TechType tech : this.content.getTechs()) {
            Integer bonus = this.content.findValue(tech, AbilityProperties.AIR_ARMOR_BONUS);

            if (bonus != null && bonus > 0) {
                techs.add(tech);
            }
        }

        return techs;
    }

    /**
     * Registers the smog system.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addSmogSystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(SmogSystem.KEY, context -> new SmogSystem());
    }

    /**
     * Registers the combat, shot record, turret, movement, collision, path finding, traffic and guard post systems.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addCombatSystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(CombatSystem.KEY, context -> this.createCombat())
               .useSystem(ShotRecords.KEY, context -> new ShotRecords())
               .useSystem(TurretSystem.KEY, context -> new TurretSystem(this.settings.getMotionModel()))
               .useSystem(MovementSystem.KEY, context -> new GroundMovementSystem(this.settings.getMotionModel()))
               .useSystem(CollisionSystem.KEY, context -> new ExitCollisionSystem(SPAWN_SEARCH_DISTANCE))
               .useSystem(PathfindingSystem.KEY, context -> new BoxPathfindingSystem())
               .useSystem(TrafficSystem.KEY, context -> this.createTraffic())
               .useSystem(GuardPosts.KEY, context -> new GuardPosts());
    }

    /**
     * Creates the combat system of a game: a hit deals at least one point of damage, and the attack order of the engine default ruleset attacks a
     * target of any owner.
     */
    private @NotNull SmogfrontCombatSystem createCombat() {
        return new SmogfrontCombatSystem(new StandardCombatSystem.Builder().setMinimumDamage(FixedPointUtils.ONE),
                                         this.content.getOrders().getType(StandardOrder.ATTACK));
    }

    /**
     * Creates the traffic system of a game with the move, gather and return orders of the engine default ruleset.
     */
    private @NotNull TrafficSystem createTraffic() {
        StandardOrders orders = this.content.getOrders();

        return new TrafficSystem(orders.getType(StandardOrder.MOVE), orders.getType(StandardOrder.GATHER),
                                 orders.getType(StandardOrder.RETURN_RESOURCES));
    }

    /**
     * Registers the visibility system and what hides units in smog.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addVisibilitySystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(VisibilitySystem.KEY, context -> new RevealingVisibilitySystem(new StandardVisibilitySystem()))
               .useSystem(SmogConcealment.KEY, context -> new SmogConcealment(context.getSetup().getPlayerCount()));
    }

    /**
     * Registers the flight system and the system that spreads the air units at rest.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addAirSystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(FlightSystem.KEY, context -> new FlightSystem())
               .useSystem(AirSpreadSystem.KEY, context -> new AirSpreadSystem());
    }

    /**
     * Appends the tick phase of the smog.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addSmogPhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(SmogSystem.KEY);
    }

    /**
     * Appends the tick phases of the turrets, the traffic and the air units at rest.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addMovementPhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(TurretSystem.KEY)
               .addTickPhase(TrafficSystem.KEY)
               .addTickPhase(AirSpreadSystem.KEY);
    }

    /**
     * Appends the tick phase of the path finding, which reads the structures at the end of a tick ({@link BoxPathfindingSystem#run}).
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addPathPhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(PathfindingSystem.KEY, BoxPathfindingSystem.class::cast);
    }

    /**
     * Registers the stand guard behavior of a game ({@link StandGuardBehavior}).
     *
     * @param game      the game
     * @param behaviors the behaviors of the game's order system
     */
    public void registerIdleBehaviors(@NotNull Game game, @NotNull OrderRegistry<OrderBehavior<OrderContext>> behaviors) {
        behaviors.register(this.content.getStandGuardOrder(), new StandGuardBehavior(SmogfrontCombatSystem.of(game), this.settings.getMotionModel()));
    }

    /**
     * Registers the game's own behaviors of the move, guard and attack-move orders of the engine. Those of the guard and attack-move orders
     * turn the unit to its target ({@link FacingBehavior}).
     *
     * @param game      the game
     * @param behaviors the behaviors of the game's order system
     */
    public void registerMoveBehaviors(@NotNull Game game, @NotNull OrderRegistry<OrderBehavior<OrderContext>> behaviors) {
        StandardOrders orders = this.content.getOrders();
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(game);
        ShotRecords shots = game.getSystem(ShotRecords.KEY);
        MotionModel motionModel = this.settings.getMotionModel();
        MarchBehavior march = new MarchBehavior();

        behaviors.register(orders.getType(StandardOrder.MOVE), march);
        behaviors.register(orders.getType(StandardOrder.GUARD), new FacingBehavior(new SentryBehavior(combat, shots), combat, motionModel));
        behaviors.register(orders.getType(StandardOrder.ATTACK_MOVE),
                           new FacingBehavior(new AdvanceBehavior(combat, shots, march), combat, motionModel));
    }

    /**
     * Lets the registered behaviors of the attack and hold orders turn the unit to its target ({@link FacingBehavior}).
     *
     * @param game      the game
     * @param behaviors the behaviors of the game's order system, with those of the attack and hold orders registered
     */
    public void registerFacingBehaviors(@NotNull Game game, @NotNull OrderRegistry<OrderBehavior<OrderContext>> behaviors) {
        StandardOrders orders = this.content.getOrders();
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(game);
        MotionModel motionModel = this.settings.getMotionModel();

        for (OrderType order : List.of(orders.getType(StandardOrder.ATTACK), orders.getType(StandardOrder.HOLD_POSITION))) {
            behaviors.register(order, new FacingBehavior(behaviors.get(order), combat, motionModel));
        }
    }
}
