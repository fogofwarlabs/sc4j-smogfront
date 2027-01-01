package org.fogofwarlabs.sc4j.smogfront.game;

import org.fogofwarlabs.sc4j.engine.command.CommandRegistry;
import org.fogofwarlabs.sc4j.engine.command.CommandType;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.mod.ModGames;
import org.fogofwarlabs.sc4j.engine.net.lobby.LobbyMaps;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Gives the engine the games of Smogfront ({@link ModGames}): its maps, a game of computer players ({@link #createSetup}) and a game of a
 * setup in its start state, for the engine's default tasks and the rooms on a network.
 */
public final class SmogfrontModGames implements ModGames {
    private final @NotNull SmogfrontGames games;

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link SmogfrontModGames} instance.
     *
     * @param games   the games of the run's game definition
     * @param content the game's content
     * @param maps    the game's maps
     */
    public SmogfrontModGames(@NotNull SmogfrontGames games, @NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.games = games;

        this.content = content;
        this.maps    = maps;
    }

    /**
     * @return the maps the mod offers, in the order it lists them; the first is the default map
     */
    @Override
    public @NotNull List<@NotNull MapReference> getMaps() {
        return this.maps.getReferences();
    }

    /**
     * @return the maps of this machine as a network lobby offers, sends and keeps them
     */
    @Override
    public @NotNull LobbyMaps getLobbyMaps() {
        return this.maps;
    }

    /**
     * @return the codec of the wire form of a game setup
     */
    @Override
    public @NotNull GameSetupCodec getSetupCodec() {
        return new GameSetupCodec(List.of(this.content.getSeren(), this.content.getFaber(), this.content.getCaligo()), SmogfrontGames.SETUP_OPTIONS);
    }

    /**
     * @return the command types of the games by id
     */
    @Override
    public @NotNull CommandRegistry<? extends CommandType<?>> getCommands() {
        return this.content.getCommands().getRegistry();
    }

    /**
     * Creates the setup of a game of computer players on a map, every playing slot of the map taken.
     * <p>
     * Each start location of the map gets a computer player with its slot as team and colour; the slots take the factions of the computer
     * players in turn, Seren first.
     *
     * @param map  the map, one of {@link #getMaps()}
     * @param seed the seed of the game's random generator
     * @return the created {@link GameSetup} instance
     * @throws IllegalArgumentException if the mod has no such map
     */
    @Override
    public @NotNull GameSetup createSetup(@NotNull MapReference map, long seed) {
        List<Faction> factions = this.games.getComputerFactions();
        List<PlayerSlot> players = new ArrayList<>();

        for (StartLocation location : this.maps.getCatalog().require(map).getStartLocations()) {
            int slotIndex = location.getSlotIndex();

            players.add(new PlayerSlot(slotIndex, ControllerKind.COMPUTER, Team.NONE, slotIndex, factions.get(slotIndex % factions.size())));
        }

        return this.games.createRoomSetup(map, players, seed);
    }

    /**
     * Creates a game of a setup in its start state, ready for its first tick.
     *
     * @param setup the setup, whose map is one of the mod's
     * @return the created {@link Game} instance
     * @throws IllegalArgumentException if the mod has no map of the setup
     */
    @Override
    public @NotNull Game createGame(@NotNull GameSetup setup) {
        return this.games.createGame(setup);
    }
}
