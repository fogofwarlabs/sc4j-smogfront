package org.fogofwarlabs.sc4j.smogfront.client.net;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.beaconlink.api.*;
import org.fogofwarlabs.sc4j.beaconlink.api.community.CommunitySession;
import org.fogofwarlabs.sc4j.beaconlink.api.community.PlayerStatus;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.net.lobby.RoomState;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSession;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSessionFactory;
import org.fogofwarlabs.sc4j.net.discovery.FoundRoom;
import org.fogofwarlabs.sc4j.net.discovery.RoomNetworkState;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.net.SmogfrontRoomRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Finds and opens the rooms of Beacon.Link ({@link LinkRoomNetwork}), which the run offers when it was started with first peers. Its status says
 * whether it is connecting, connected or without peers. In a run with a Beacon.Link account the person plays under the account's name.
 */
public final class LinkRoomSource implements RoomSource<LinkParticipant> {
    /**
     * The name of the network.
     */
    public static final @NotNull String TITLE = "Beacon.Link";

    private static final @NotNull String CLOSED = "The run has no Beacon.Link.";

    /**
     * Shows the person at this machine in a game, if a room runs over Beacon.Link.
     *
     * @param room the room whose game starts
     */
    public static void showInGame(@NotNull RoomSession<?> room) {
        setStatus(room, PlayerStatus.IN_GAME);
    }

    private static void setStatus(@NotNull RoomSession<?> room, @NotNull PlayerStatus status) {
        if (room.getNetwork() instanceof LinkNetwork network) {
            network.getSession().getCommunity().setStatus(status);
        }
    }


    private final @NotNull RoomSessionFactory factory;
    private final @NotNull SmogfrontRoomRules rules;
    private final @NotNull GameTexts texts;
    private final @Nullable LinkAccount account;
    private final @Nullable LinkRoomNetwork network;

    /**
     * Creates a {@link LinkRoomSource} instance and connects to Beacon.Link, if the run offers Beacon.Link.
     *
     * @param run     the mod's run, which offers Beacon.Link
     * @param factory the factory of the room sessions
     * @param rules   the rules of a hosted room
     * @param texts   the game's texts
     */
    public LinkRoomSource(@NotNull ModRun run, @NotNull RoomSessionFactory factory, @NotNull SmogfrontRoomRules rules, @NotNull GameTexts texts) {
        BeaconLink beaconLink = run.getServices().findBeaconLink();

        this.factory = factory;
        this.rules   = rules;
        this.texts   = texts;
        this.account = beaconLink == null ? null : beaconLink.findAccount();
        this.network = beaconLink == null ? null : new LinkRoomNetwork(beaconLink);
    }

    /**
     * @return the name of the network, the title of its screen
     */
    @Override
    public @NotNull String getTitle() {
        return TITLE;
    }

    /**
     * Returns the short line that says what the source does or why it finds nothing, such as that it is connecting.
     * <p>
     * Beacon.Link is off without a session, connecting until a peer registered the session, without peers when none can be reached, and
     * connected otherwise.
     *
     * @return the line
     */
    @Override
    public @NotNull String getStatus() {
        BeaconLinkSession current = this.findSession();

        if (current == null) {
            return this.texts.get(GameText.NETWORK_LINK_OFF);
        }

        if (current.isRegistered()) {
            return this.texts.get(GameText.NETWORK_CONNECTED);
        }

        return this.texts.get(current.findFailure() != null ? GameText.NETWORK_NO_PEERS : GameText.NETWORK_CONNECTING);
    }

    /**
     * @return the name of the account the person plays under, or {@code null} for the name the person typed
     */
    @Override
    public @Nullable String findAccountName() {
        LinkAccount current = this.account;

        return current != null ? current.getTaggedName() : null;
    }

    /**
     * @return {@code true} if a room can be created or joined on the network, {@code false} otherwise
     */
    @Override
    public boolean isReady() {
        return this.network != null && this.network.getState() == RoomNetworkState.READY;
    }

    /**
     * @return the rooms the last search found, those this machine can join first
     */
    @Override
    public @NotNull List<@NotNull FoundRoom<LinkParticipant>> getRooms() {
        return this.network == null ? List.of() : this.network.getRooms();
    }

    /**
     * Returns the community of the session: its players, channels and friends.
     *
     * @return the community, or {@code null} until a peer registered the session
     */
    public @Nullable CommunitySession findCommunity() {
        BeaconLinkSession current = this.findSession();

        return current != null && current.isRegistered() ? current.getCommunity() : null;
    }

    private @Nullable BeaconLinkSession findSession() {
        return this.network == null ? null : this.network.findSession();
    }


    /**
     * Carries out the work of the source: its network and its searches.
     */
    @Override
    public void update() {
        if (this.network != null) {
            this.network.update();
        }
    }

    /**
     * Starts a new search at once.
     */
    @Override
    public void refresh() {
        if (this.network != null) {
            this.network.refresh();
        }
    }

    /**
     * Finds the name the person plays under: the name of the run's Beacon.Link account, or the chosen name in a run without an account.
     */
    private @NotNull String findName(@NotNull String chosen) {
        LinkAccount current = this.account;

        return current != null ? current.getName() : chosen;
    }

    private @NotNull LinkRoomNetwork requireNetwork() throws IOException {
        if (this.network == null) {
            throw Exceptions.newIOException(CLOSED);
        }

        return this.network;
    }

    /**
     * Creates a room on the network with this machine as its host.
     *
     * @param name      the name of the person at this machine, used in a run without a Beacon.Link account
     * @param roomName  the name of the room
     * @param password  the password a guest must give, empty for none
     * @param map       the map of the room
     * @param observers the number of members the room takes beside its slots
     * @return the created {@link RoomSession} instance, closed by the caller
     * @throws IOException           if the room cannot be opened on the network or the run has no Beacon.Link
     * @throws IllegalStateException if Beacon.Link is not connected
     */
    @Override
    public @NotNull RoomSession<LinkParticipant> host(@NotNull String name, @NotNull String roomName, @NotNull String password,
                                                      @NotNull MapReference map, int observers) throws IOException {
        RoomState state = this.rules.createRoom(map, observers);
        RoomSession<LinkParticipant> room = this.factory.host(this.requireNetwork(), this.rules, state, this.findName(name), password, roomName);

        setStatus(room, PlayerStatus.IN_ROOM);

        return room;
    }

    /**
     * Joins a room the source found.
     *
     * @param name     the name of the person at this machine, used in a run without a Beacon.Link account
     * @param found    the room
     * @param password the typed password, empty for a room without one
     * @return the created {@link RoomSession} instance, closed by the caller
     * @throws IOException           if the room cannot be joined or the run has no Beacon.Link
     * @throws IllegalStateException if Beacon.Link is not connected
     */
    @Override
    public @NotNull RoomSession<LinkParticipant> join(@NotNull String name, @NotNull FoundRoom<LinkParticipant> found, @NotNull String password) throws IOException {
        RoomSession<LinkParticipant> room = this.factory.join(this.requireNetwork(), found, password, this.findName(name));

        setStatus(room, PlayerStatus.IN_ROOM);

        return room;
    }


    /**
     * Closes the source: its searches and what it still holds of its network.
     */
    @Override
    public void close() {
        if (this.network != null) {
            this.network.close();
        }
    }
}
