package org.fogofwarlabs.sc4j.smogfront.client.net;

import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSessionFactory;
import org.fogofwarlabs.sc4j.net.NetworkAddress;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuPage;
import org.fogofwarlabs.sc4j.smogfront.net.SmogfrontRoomRules;
import org.jetbrains.annotations.NotNull;

/**
 * Shows the rooms of the local network ({@link LanRoomSource}) and beside them the chosen one.
 */
public final class LanRoomsScene extends RoomListScene<NetworkAddress> {
    private static final @NotNull String NAME = "lan-rooms";

    private static final int DETAILS_WIDTH = 300;
    private static final int ROOMS_WIDTH = MenuPage.INNER_WIDTH - DETAILS_WIDTH - MenuPage.GAP;

    /**
     * Creates a {@link LanRoomsScene} instance that is not open.
     *
     * @param shared  the shared services of the game's scenes
     * @param title   the scene a game returns to
     * @param back    the scene Back returns to
     * @param factory the factory of the rooms this machine hosts and joins
     */
    public LanRoomsScene(@NotNull SmogfrontClient shared, @NotNull ClientScene title, @NotNull ClientScene back,
                         @NotNull RoomSessionFactory factory) {
        super(shared, NAME, title, back, factory);
    }


    /**
     * Creates the source of the rooms, which starts to search. Called when the scene opens and after a failed attempt to host or join.
     *
     * @param factory the factory of the rooms this machine hosts and joins
     * @param rules   the rules of a hosted room
     * @return the created source
     */
    @Override
    protected @NotNull RoomSource<NetworkAddress> createSource(@NotNull RoomSessionFactory factory, @NotNull SmogfrontRoomRules rules) {
        return new LanRoomSource(this.getShared().getClient().getRun(), factory, rules, this.getShared().getTexts());
    }

    /**
     * Adds the panels of the page, with {@link #addRooms} and {@link #addDetails} among them.
     * <p>
     * Adds the panels of the rooms and of the chosen one.
     *
     * @param page the page
     */
    @Override
    protected void fillPage(@NotNull MenuPage page) {
        this.addRooms(page, MenuPage.LEFT, MenuPage.TOP, ROOMS_WIDTH, MenuPage.INNER_HEIGHT);
        this.addDetails(page, MenuPage.LEFT + ROOMS_WIDTH + MenuPage.GAP, MenuPage.TOP, DETAILS_WIDTH, MenuPage.INNER_HEIGHT);
    }
}
