package org.fogofwarlabs.sc4j.smogfront.map;

import org.fogofwarlabs.sc4j.engine.collision.CollisionSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.FactionProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.TypeDefinition;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.MapPopulator;
import org.fogofwarlabs.sc4j.engine.map.PreplacedUnit;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.movement.BoxPathfindingSystem;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.NamedUnits;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Puts a map into a new Smogfront game: the content settings of the map, the preplaced units in map order with their resources and, for each
 * player in index order with a faction and a start location, the town hall of the faction and its start units, which come out of the town hall
 * as the units it trains do (on a custom map only for the players whose slot says so), then the named units of a custom map.
 * <p>
 * Every unit is spawned complete at the free position the collision system finds; the path finding then reads the structures. A unit of a slot
 * the game does not have, or without a free position, is not placed.
 */
public final class SmogfrontMapPopulator implements MapPopulator {
    /**
     * Spawns a complete unit that comes out of another unit, if there is one, near a point.
     */
    private static @Nullable Unit spawnUnit(@NotNull Game game, @NotNull Player owner, @NotNull UnitType type,
                                            int x, int y, @Nullable Unit source) {
        CollisionSystem collision = game.getSystem(CollisionSystem.KEY);
        Unit spawned = game.getUnitLifecycle().spawn(
                owner, type, x, y,
                (unit, unitX, unitY, position) -> collision.findFreePosition(unit, unitX, unitY, source, position)
        );

        if (spawned != null) {
            game.getUnitLifecycle().complete(spawned);
        }

        return spawned;
    }


    /**
     * Creates a {@link SmogfrontMapPopulator} instance.
     */
    public SmogfrontMapPopulator() {
    }

    /**
     * Puts the content of a map into a new game.
     *
     * @param game the game, created and attached
     * @param map  the game's map
     */
    @Override
    public void populate(@NotNull Game game, @NotNull MapModel map) {
        map.getContentSettings().apply(game.getContent());

        for (PreplacedUnit preplaced : map.getPreplacedUnits()) {
            if (preplaced.getOwnerSlotIndex() < game.getPlayerCount()) {
                this.spawnPreplacedUnit(game, preplaced);
            }
        }

        for (Player player : game.getPlayers()) {
            PlayerSlot slot = game.findSlot(player);
            Faction faction = slot != null ? slot.findFaction() : null;
            StartLocation start = map.findStartLocation(player.getIndex());

            if (faction != null && start != null && CustomMapUtils.hasStartUnits(map, player.getIndex())) {
                this.spawnStartUnits(game, player, faction, start);
            }
        }

        game.getSystem(NamedUnits.KEY).place(game);
        BoxPathfindingSystem.of(game).readStructures();
    }

    /**
     * Spawns a preplaced unit and sets its resources.
     */
    private void spawnPreplacedUnit(@NotNull Game game, @NotNull PreplacedUnit preplaced) {
        Player owner = game.getPlayer(preplaced.getOwnerSlotIndex());
        Unit unit = spawnUnit(game, owner, preplaced.getType(), preplaced.getX(), preplaced.getY(), null);
        ResourceKind resourceKind = preplaced.findResourceKind();

        if (unit != null && resourceKind != null) {
            game.getSystem(HarvestSystem.KEY).setResources(unit, resourceKind, preplaced.getResourceAmount());
        }
    }

    /**
     * Spawns the town hall of a faction at a start location and its start units beside it.
     */
    private void spawnStartUnits(@NotNull Game game, @NotNull Player player, @NotNull Faction faction, @NotNull StartLocation start) {
        TypeDefinition<Faction> definition = game.getContent().getDefinition().getDefinition(faction);
        UnitType townHallType = definition.get(FactionProperties.TOWN_HALL);
        Unit townHall = townHallType != null ? spawnUnit(game, player, townHallType, start.getX(), start.getY(), null) : null;

        for (UnitType type : definition.get(FactionProperties.START_UNITS)) {
            spawnUnit(game, player, type, start.getX(), start.getY(), townHall);
        }
    }
}
