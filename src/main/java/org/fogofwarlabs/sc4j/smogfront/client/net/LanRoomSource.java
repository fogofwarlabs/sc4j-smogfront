package org.fogofwarlabs.sc4j.smogfront.client.net;

import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSession;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSessionFactory;
import org.fogofwarlabs.sc4j.net.NetworkAddress;
import org.fogofwarlabs.sc4j.net.discovery.FoundRoom;
import org.fogofwarlabs.sc4j.net.discovery.LanRoomNetwork;
import org.fogofwarlabs.sc4j.net.discovery.RoomNetworkState;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.net.SmogfrontRoomRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Finds and opens the rooms of the local network ({@link LanRoomNetwork}).
 */
public final class LanRoomSource implements RoomSource<NetworkAddress> {
    private final @NotNull RoomSessionFactory factory;
    private final @NotNull SmogfrontRoomRules rules;
    private final @NotNull GameTexts texts;

    private final @NotNull LanRoomNetwork network;
    private boolean searched;

    /**
     * Creates a {@link LanRoomSource} instance and starts its first search.
     *
     * @param run     the mod's run, whose rooms of the local network the source shows
     * @param factory the factory of the room sessions
     * @param rules   the rules of a hosted room
     * @param texts   the game's texts
     */
    public LanRoomSource(@NotNull ModRun run, @NotNull RoomSessionFactory factory, @NotNull SmogfrontRoomRules rules, @NotNull GameTexts texts) {
        this.factory = factory;
        this.rules   = rules;
        this.texts   = texts;

        this.network  = run.createLanRooms();
        this.searched = false;
    }

    /**
     * @return the name of the network, the title of its screen
     */
    @Override
    public @NotNull String getTitle() {
        return this.texts.get(GameText.NETWORK_LOCAL);
    }

    /**
     * @return the short line that says what the source does or why it finds nothing, such as that it is connecting
     */
    @Override
    public @NotNull String getStatus() {
        int count = this.getRooms().size();

        if (this.network.getState() == RoomNetworkState.FAILED) {
            return this.texts.get(GameText.NETWORK_LOCAL_UNAVAILABLE);
        }

        if (!this.searched) {
            return this.texts.get(GameText.NETWORK_SEARCHING);
        }

        if (count == 0) {
            return this.texts.get(GameText.NETWORK_NO_ROOMS);
        }

        return count == 1 ? this.texts.get(GameText.NETWORK_ONE_ROOM) : this.texts.format(GameText.NETWORK_ROOMS, count);
    }

    /**
     * @return the name of the account the person plays under, or {@code null} for the name the person typed
     */
    @Override
    public @Nullable String findAccountName() {
        return null;
    }

    /**
     * @return {@code true} if a room can be created or joined on the network, {@code false} otherwise
     */
    @Override
    public boolean isReady() {
        return this.network.getState() == RoomNetworkState.READY;
    }

    /**
     * @return the rooms the last search found, those this machine can join first
     */
    @Override
    public @NotNull List<@NotNull FoundRoom<NetworkAddress>> getRooms() {
        return this.network.getRooms();
    }


    /**
     * Carries out the work of the source: its network and its searches.
     */
    @Override
    public void update() {
        this.searched = this.network.update() || this.searched;
    }

    /**
     * Starts a new search at once.
     */
    @Override
    public void refresh() {
        this.network.refresh();
    }

    /**
     * Creates a room on the network with this machine as its host.
     *
     * @param name      the name of the person at this machine
     * @param roomName  the name of the room
     * @param password  the password a guest must give, empty for none
     * @param map       the map of the room
     * @param observers the number of members the room takes beside its slots
     * @return the created {@link RoomSession} instance, closed by the caller
     * @throws IOException if the room cannot be opened on the network, for example while another room of this computer holds the port
     */
    @Override
    public @NotNull RoomSession<NetworkAddress> host(@NotNull String name, @NotNull String roomName, @NotNull String password,
                                                     @NotNull MapReference map, int observers) throws IOException {
        return this.factory.host(this.network, this.rules, this.rules.createRoom(map, observers), name, password, roomName);
    }

    /**
     * Joins a room the source found.
     *
     * @param name     the name of the person at this machine
     * @param found    the room
     * @param password the typed password, empty for a room without one
     * @return the created {@link RoomSession} instance, closed by the caller
     * @throws IOException if the network cannot be opened
     */
    @Override
    public @NotNull RoomSession<NetworkAddress> join(@NotNull String name, @NotNull FoundRoom<NetworkAddress> found, @NotNull String password) throws IOException {
        return this.factory.join(this.network, found, password, name);
    }


    /**
     * Closes the source: its searches and what it still holds of its network.
     */
    @Override
    public void close() {
        this.network.close();
    }
}
