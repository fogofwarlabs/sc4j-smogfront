package org.fogofwarlabs.sc4j.smogfront.trigger;

import org.fogofwarlabs.sc4j.engine.computer.ComputerController;
import org.fogofwarlabs.sc4j.engine.computer.ComputerControllerFactory;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentRegistry;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.GameDefinition;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.Trigger;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariable;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariables;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapForce;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Adds the rules of custom maps to a game definition: the trigger services (event counters, named units, invincibility,
 * presentation), the map-controlled computer players, the start resources and shared vision of the map's players, and the carried values of its
 * variables.
 * <p>
 * A game whose map is not a custom map ({@link CustomMapUtils#findData}) keeps the game's own rules: the services attach without
 * state.
 */
public final class CustomMapRules {
    /**
     * Returns the triggers of a custom map: only the map's own triggers.
     *
     * @param map the map
     * @return the map's own triggers, or {@code null} if the map is not a custom map
     */
    public static @Nullable List<@NotNull Trigger> findTriggers(@NotNull MapModel map) {
        StandardMapData data = CustomMapUtils.isCustom(map) ? map.find(StandardMapData.KEY) : null;

        return data != null ? data.getTriggers() : null;
    }

    private static void carryValues(@NotNull Game game) {
        CustomMapData data = CustomMapUtils.findData(game);
        CarriedValues carried = CarriedValues.of(game.getSetup().getOptions());

        for (TriggerVariable variable : data != null ? data.getCarriedVariables() : List.<TriggerVariable>of()) {
            if (carried.has(variable.getName())) {
                game.getSystem(TriggerVariables.KEY).set(variable, carried.get(variable.getName()));
            }
        }
    }


    private final @NotNull ResourceKind startResource;

    /**
     * Creates a {@link CustomMapRules} instance.
     *
     * @param startResource the resource of the start resources of the map's players
     */
    public CustomMapRules(@NotNull ResourceKind startResource) {
        this.startResource = startResource;
    }

    /**
     * Adds the trigger services. Called after the ruleset defined its systems.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addSystems(GameDefinition.@NotNull Builder builder) {
        builder.useSystem(TriggerEventCounters.KEY, context -> new StandardTriggerEventCounters())
               .useSystem(UnitInvincibility.KEY, context -> new StandardUnitInvincibility())
               .useSystem(UnitMobility.KEY, context -> new StandardUnitMobility())
               .useSystem(NamedUnits.KEY, context -> new StandardNamedUnits())
               .useSystem(TriggerPresentation.KEY, context -> new StandardTriggerPresentation());
    }

    /**
     * Adds the modifier of the speeds the map gives units to a content registry.
     *
     * @param registry the open content registry of a game definition
     * @throws IllegalStateException if the registration is closed
     */
    public void addModifiers(@NotNull ContentRegistry registry) {
        registry.addModifier(Stat.TOP_SPEED, new UnitSpeedModifier());
    }

    /**
     * Appends the tick phase of the event counters.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addTickPhases(GameDefinition.@NotNull Builder builder) {
        builder.addTickPhase(TriggerEventCounters.KEY);
    }

    /**
     * Adds the initializers of a custom map: its players get their start resources and share the vision of their forces, and its carried
     * variables get the values of the earlier missions.
     *
     * @param builder the open game definition builder of the games
     * @throws IllegalStateException if the builder is closed
     */
    public void addInitializers(GameDefinition.@NotNull Builder builder) {
        builder.addInitializer(this::preparePlayers).addInitializer(CustomMapRules::carryValues);
    }

    /**
     * Creates the controller of a computer player: in a game of a custom map, a map-controlled player that starts turned off
     * ({@link MapComputerController}), which wraps the game's own computer player if the slot has a faction.
     *
     * @param game     the game
     * @param player   the computer player
     * @param computer the factory of the game's own computer players
     * @return the controller
     */
    public @NotNull ComputerController createController(@NotNull Game game, @NotNull Player player, @NotNull ComputerControllerFactory computer) {
        if (CustomMapUtils.findData(game) == null) {
            return computer.create(game, player);
        }

        PlayerSlot slot = game.findSlot(player);

        return new MapComputerController(player, slot != null && slot.findFaction() != null ? computer.create(game, player) : null);
    }

    private void preparePlayers(@NotNull Game game) {
        CustomMapData data = CustomMapUtils.findData(game);

        if (data == null) {
            return;
        }

        EconomySystem economy = game.getSystem(EconomySystem.KEY);

        for (MapPlayer mapPlayer : data.getPlayers()) {
            Player player = CustomMapUtils.findPlayer(game, mapPlayer.getSlotIndex());

            if (player != null && mapPlayer.getStartResources() != MapPlayer.RULES_START_RESOURCES) {
                economy.setAmount(player, this.startResource, mapPlayer.getStartResources());
            }
        }

        for (MapPlayer mapPlayer : data.getPlayers()) {
            Player player = CustomMapUtils.findPlayer(game, mapPlayer.getSlotIndex());
            MapForce force = mapPlayer.getForce();

            for (MapPlayer other : data.getPlayers()) {
                Player otherPlayer = CustomMapUtils.findPlayer(game, other.getSlotIndex());

                if (player != null && otherPlayer != null && player != otherPlayer && force != null && force == other.getForce()) {
                    game.getRelations().setSharedVision(player, otherPlayer, force.isSharedVision());
                }
            }
        }
    }
}
