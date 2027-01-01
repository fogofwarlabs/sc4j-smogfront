package org.fogofwarlabs.sc4j.smogfront.net;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.lockstep.ConnectionState;
import org.fogofwarlabs.sc4j.engine.lockstep.TurnSchedule;
import org.fogofwarlabs.sc4j.engine.lockstep.WaitingTimes;
import org.fogofwarlabs.sc4j.engine.map.MapCatalog;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.net.lobby.*;
import org.fogofwarlabs.sc4j.engine.net.room.NetworkGameSettings;
import org.fogofwarlabs.sc4j.engine.net.transport.TransportTimeouts;
import org.fogofwarlabs.sc4j.engine.session.SessionRules;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevelUtils;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontRules;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the rules of a room of the game at its host. A room has a slot for every start location of the game's largest map; the slots no person can
 * take on the room's map stay closed ({@link CustomMapUtils#isSeatable}). A change is allowed by the engine's default checks if the room it leads to
 * is valid: its map is one of the game's, no slot off the map is open or played, no two slots that are not closed share a colour, and every slot has
 * no team or one of the {@value #TEAM_COUNT} teams ({@link #createTeam}). The game starts once every member has the map and is ready and at least
 * {@value #MINIMUM_PLAYERS} slots are played that are not all of one team, on a custom map once one slot is played. The setup takes the played
 * slots with their teams, factions and colours, the levels of the computer players of the room's options and the neutral slots of the map
 * ({@link SmogfrontGames#createRoomSetup}); on a custom map the map sets the teams and factions and adds its computer players
 * ({@link CustomMapUtils#createSlots(CustomMapData, List, Faction)}). The room lists its map under the name the menus show.
 */
public final class SmogfrontRoomRules extends StandardRoomRules {
    /**
     * The fewest played slots of a game.
     */
    public static final int MINIMUM_PLAYERS = 2;
    /**
     * The number of teams a slot can choose.
     */
    public static final int TEAM_COUNT = 4;
    /**
     * The choice of a slot that plays for itself, before the choices of the teams.
     */
    public static final int NO_TEAM = 0;

    /**
     * The ticks of one turn of a game's lockstep session.
     */
    public static final int TICKS_PER_TURN = 2;
    /**
     * The turns between the submission of a command and its execution.
     */
    public static final int LATENCY_TURNS = 2;

    /**
     * The time after which a person may drop a participant whose turns do not arrive while its connection is open, in milliseconds.
     */
    public static final long DROP_REQUEST_MILLISECONDS = 10_000;
    /**
     * The time after which a participant whose turns do not arrive while its connection is open is dropped, in milliseconds.
     */
    public static final long DROP_MILLISECONDS = 30_000;

    /**
     * Creates the settings of the network games of the rooms: the engine defaults at the tick rate of the games with the drop times of an open
     * connection {@value #DROP_REQUEST_MILLISECONDS} and {@value #DROP_MILLISECONDS} milliseconds.
     *
     * @return the created {@link NetworkGameSettings} instance
     */
    public static @NotNull NetworkGameSettings createNetworkSettings() {
        WaitingTimes waitingTimes = WaitingTimes.STANDARD.withDropTimes(ConnectionState.CONNECTED, DROP_REQUEST_MILLISECONDS, DROP_MILLISECONDS);

        return new NetworkGameSettings(TickRate.ofMillis(SmogfrontRules.TICK_MILLISECONDS))
                .withTimeouts(new TransportTimeouts(TransportTimeouts.DEFAULT_RESEND_MILLIS, waitingTimes));
    }

    /**
     * Returns the team of a team choice.
     *
     * @param choice {@link #NO_TEAM}, or the team from {@code 1} to {@value #TEAM_COUNT}
     * @return the team, {@link Team#NONE} for {@link #NO_TEAM}
     * @throws IllegalArgumentException if the choice is negative or above {@value #TEAM_COUNT}
     */
    public static @NotNull Team createTeam(int choice) {
        if (choice < NO_TEAM || choice > TEAM_COUNT) {
            throw Exceptions.newIllegalArgumentException("Invalid team choice: {0}", choice);
        }

        return choice == NO_TEAM ? Team.NONE : Team.of(choice);
    }

    /**
     * Returns the team choice of a slot.
     *
     * @param slot the slot
     * @return the team from {@code 1} to {@value #TEAM_COUNT}, or {@link #NO_TEAM} if the slot plays for itself
     */
    public static int getTeamChoice(@NotNull RoomSlot slot) {
        Team team = slot.getTeam();

        return team != Team.NONE ? team.getNumber() : NO_TEAM;
    }

    /**
     * Checks whether the played slots of a room are on at least two sides: two of them are not of the same team.
     *
     * @param room the room
     * @return {@code true} if two played slots are not of the same team, {@code false} otherwise
     */
    public static boolean hasSides(@NotNull RoomState room) {
        RoomSlot first = null;

        for (RoomSlot slot : room.getSlots()) {
            if (!slot.isPlayed()) {
                continue;
            }

            if (first == null) {
                first = slot;
            } else if (!slot.getTeam().isAlliedWith(first.getTeam())) {
                return true;
            }
        }

        return false;
    }


    private final @NotNull SmogfrontGames games;
    private final @NotNull MapCatalog catalog;

    /**
     * Creates a {@link SmogfrontRoomRules} instance.
     *
     * @param games   the game's setups, which name the factions and make the setup of a room
     * @param catalog the game's maps
     */
    public SmogfrontRoomRules(@NotNull SmogfrontGames games, @NotNull MapCatalog catalog) {
        this.games   = games;
        this.catalog = catalog;
    }

    /**
     * Creates the room of a new game on a map: a slot for every start location of the largest map, open with the first faction and its own
     * team and colour if a person can take it on the map ({@link CustomMapUtils#isSeatable}), else closed, and no member.
     *
     * @param map       the map of the room, one of the game's maps
     * @param observers the number of members the room takes beside its slots
     * @return the created {@link RoomState} instance
     * @throws IllegalArgumentException if the game has no such map or the observer count is negative
     */
    public @NotNull RoomState createRoom(@NotNull MapReference map, int observers) {
        MapModel model = this.catalog.require(map);
        Faction faction = this.games.getPlayableFactions().getFirst();
        List<RoomSlot> slots = new ArrayList<>();
        int slotCount = 0;
        int seatCount = 0;

        for (MapReference reference : this.catalog.getReferences()) {
            slotCount = Math.max(slotCount, this.catalog.require(reference).getStartLocations().size());
        }

        for (int index = 0; index < slotCount; index++) {
            RoomSlot slot = RoomSlot.open(index, Team.NONE, index).withFaction(faction);

            if (CustomMapUtils.isSeatable(model, index)) {
                slots.add(slot);

                seatCount++;
            } else {
                slots.add(slot.withState(SlotState.CLOSED));
            }
        }

        return RoomState.create(map, slots, seatCount + observers, GameOptions.DEFAULTS,
                                SessionRules.turnBased(new TurnSchedule(TICKS_PER_TURN, LATENCY_TURNS)));
    }

    /**
     * Checks a change that a member asks for, or the join of a member. The lobby refuses a host change ({@link RoomChange#isHostChange()}) of
     * another member than the host without a call of the rules. A guest whose join is refused is refused as if the room were full; if the join of
     * the host is refused, the room is not opened. A leave is not checked.
     * <p>
     * The change passes the engine's default checks and leads to a valid room ({@link #isValid}).
     *
     * @param room   the room
     * @param member the member that asks, or the joining member of a join
     * @param change the change
     * @return {@code true} if the host applies the change, {@code false} otherwise
     */
    @Override
    public boolean allows(@NotNull RoomState room, @NotNull RoomMember member, @NotNull RoomChange change) {
        return super.allows(room, member, change) && this.isValid(change.apply(room, member));
    }

    /**
     * Checks whether a room is one the game can start from: its map is one of the game's, every slot no person can take on the map is closed
     * ({@link CustomMapUtils#isSeatable}), the slots that are not closed have different colours, and every slot has no team or a chosen one.
     *
     * @param room the room
     * @return {@code true} if the room is valid, {@code false} otherwise
     */
    public boolean isValid(@NotNull RoomState room) {
        MapModel model = this.catalog.find(room.getMap());
        List<RoomSlot> slots = room.getSlots();

        if (model == null) {
            return false;
        }

        for (int index = 0; index < slots.size(); index++) {
            RoomSlot slot = slots.get(index);
            Team team = slot.getTeam();

            if (team != Team.NONE && (team.getNumber() <= NO_TEAM || team.getNumber() > TEAM_COUNT)) {
                return false;
            }

            if (slot.getState() == SlotState.CLOSED) {
                continue;
            }

            if (!CustomMapUtils.isSeatable(model, slot.getIndex())) {
                return false;
            }

            for (int other = 0; other < index; other++) {
                if (slots.get(other).getState() != SlotState.CLOSED && slots.get(other).getColorIndex() == slot.getColorIndex()) {
                    return false;
                }
            }
        }

        return true;
    }

    /**
     * Checks whether the room's game can start as far as the room goes; the lobby also waits until every member reaches every other.
     * <p>
     * Every member has the room's map and is ready, and at least {@value #MINIMUM_PLAYERS} slots are played that are not all of one team
     * ({@link #hasSides}); on a custom map, whose triggers decide the sides, at least one slot is played.
     *
     * @param room the room
     * @return {@code true} if the game can start, {@code false} otherwise
     */
    @Override
    public boolean isReadyToStart(@NotNull RoomState room) {
        int played = 0;

        for (RoomSlot slot : room.getSlots()) {
            if (slot.isPlayed()) {
                played++;
            }
        }

        if (CustomMapUtils.isCustom(this.catalog.find(room.getMap()))) {
            return played > 0 && super.isReadyToStart(room);
        }

        return played >= MINIMUM_PLAYERS && hasSides(room) && super.isReadyToStart(room);
    }

    /**
     * Creates the game setup of the room at the start. The slot options ({@link RoomSlot#getOptions()}) stay in the room; rules that need them
     * in the game put them into the setup.
     * <p>
     * The setup has the played slots with their teams, colours and factions, the levels of the computer players of the room's options
     * ({@link ComputerLevelUtils#OPTION}) and the neutral slots of the room's map. On a custom map the map sets the teams and factions of the played
     * slots and adds its computer players ({@link CustomMapUtils#createSlots(CustomMapData, List, Faction)}).
     *
     * @param room the room
     * @param seed the seed of the game's random generator
     * @return the created {@link GameSetup} instance, with a player slot for every slot a member plays
     */
    @Override
    public @NotNull GameSetup createSetup(@NotNull RoomState room, long seed) {
        Faction faction = this.games.getPlayableFactions().getFirst();
        CustomMapData data = CustomMapUtils.findData(this.catalog.find(room.getMap()));
        List<PlayerSlot> players = new ArrayList<>();

        for (RoomSlot slot : room.getSlots()) {
            if (slot.isPlayed()) {
                players.add(slot.createPlayerSlot(faction));
            }
        }

        if (data != null) {
            players = CustomMapUtils.createSlots(data, players, faction);
        }

        return this.games.createRoomSetup(room.getMap(), players, room.getOptions().get(ComputerLevelUtils.OPTION), seed);
    }

    /**
     * Names the room's map in the room's published description, which a room list shows, for example the title the map file holds. The host
     * refuses a change whose listed name the directory's room listing does not take.
     *
     * @param room the room
     * @return the name of the map as the menus show it, or the name of the room's map reference if the game has no such map
     */
    @Override
    public @NotNull String describeMap(@NotNull RoomState room) {
        MapModel model = this.catalog.find(room.getMap());

        return model != null ? model.getName() : room.getMap().getName();
    }
}
