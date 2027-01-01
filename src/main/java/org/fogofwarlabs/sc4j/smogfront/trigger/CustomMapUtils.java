package org.fogofwarlabs.sc4j.smogfront.trigger;

import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapForce;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapPlayer;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapPlayerController;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the custom map data of a map or of the map of a game ({@link CustomMapData}), seats the players of a custom map and ends the game of
 * its map-controlled players.
 */
public final class CustomMapUtils {
    /**
     * Finds the data of a custom map.
     *
     * @param map the map, or {@code null} for none
     * @return the data, or {@code null} if the map is not a custom map ({@link CustomMapData#isCustom()})
     */
    public static @Nullable CustomMapData findData(@Nullable MapModel map) {
        CustomMapData data = map != null ? map.find(CustomMapData.KEY) : null;

        return data != null && data.isCustom() ? data : null;
    }

    /**
     * Finds the data of the custom map of a game.
     *
     * @param game the game
     * @return the data, or {@code null} if the game has no map or its map is not a custom map
     */
    public static @Nullable CustomMapData findData(@NotNull Game game) {
        return findData(game.findMap());
    }

    /**
     * Tests whether a map is a custom map.
     *
     * @param map the map, or {@code null} for none
     * @return {@code true} if only the map's own triggers decide its games, {@code false} otherwise
     */
    public static boolean isCustom(@Nullable MapModel map) {
        return findData(map) != null;
    }

    /**
     * Tests whether a player of a map gets the town hall and start units of its faction: every player of a melee map, and a player of a custom
     * map whose slot says so or is not declared.
     *
     * @param map       the map
     * @param slotIndex the slot index of the player
     * @return {@code true} if the player gets its start units, {@code false} otherwise
     */
    public static boolean hasStartUnits(@NotNull MapModel map, int slotIndex) {
        CustomMapData data = findData(map);
        MapPlayer player = data != null ? data.findPlayer(slotIndex) : null;

        return player == null || player.hasStartUnits();
    }

    /**
     * Tests whether a person can take a slot of a map: a slot with a start location on a melee map, and a person slot on a custom map.
     *
     * @param map       the map
     * @param slotIndex the slot index
     * @return {@code true} if a person can take the slot, {@code false} otherwise
     */
    public static boolean isSeatable(@NotNull MapModel map, int slotIndex) {
        CustomMapData data = findData(map);

        if (data == null) {
            return map.findStartLocation(slotIndex) != null;
        }

        MapPlayer player = data.findPlayer(slotIndex);

        return player != null && player.getController().isSeatable();
    }

    /**
     * Creates the played slots of a game of a custom map for one person: the first slot of the map that a person can take gets the person's
     * controller, the others are filled as slots that nobody took ({@link #createSlots(CustomMapData, List, Faction)}).
     *
     * @param data           the data of the custom map
     * @param person         the controller of the person's slot, {@link ControllerKind#HUMAN} for a person at this machine
     * @param defaultFaction the faction of a slot whose faction the map leaves open
     * @return the slots in the map's order
     */
    public static @NotNull List<@NotNull PlayerSlot> createSlots(@NotNull CustomMapData data,
                                                                 @NotNull ControllerKind person,
                                                                 @NotNull Faction defaultFaction) {
        List<PlayerSlot> people = new ArrayList<>(1);

        for (MapPlayer player : data.getPlayers()) {
            if (people.isEmpty() && player.getController().isSeatable()) {
                people.add(new PlayerSlot(player.getSlotIndex(), person, Team.NONE, player.getSlotIndex(), defaultFaction));
            }
        }

        return createSlots(data, people, defaultFaction);
    }

    /**
     * Creates the played slots of a game of a custom map for the slots the players took, for example in a room: a person slot of the map that a
     * player took keeps the player's controller and colour, a slot a player took that is no person slot of the map is left out, and every
     * computer slot of the map gets a map-controlled computer player in the colour of its slot. A person slot nobody took gets one too if its
     * controller is {@link MapPlayerController#HUMAN_OR_COMPUTER}, else it stays empty. A slot plays the map's faction, else the faction the
     * player chose, else the default faction, and the team of its force.
     *
     * @param data           the data of the custom map
     * @param taken          the slots the players took, each with its controller, colour and chosen faction
     * @param defaultFaction the faction of a computer slot whose faction the map leaves open
     * @return the slots in the map's order
     */
    public static @NotNull List<@NotNull PlayerSlot> createSlots(@NotNull CustomMapData data,
                                                                 @NotNull List<@NotNull PlayerSlot> taken,
                                                                 @NotNull Faction defaultFaction) {
        List<PlayerSlot> slots = new ArrayList<>();

        for (MapPlayer player : data.getPlayers()) {
            int slotIndex = player.getSlotIndex();
            MapForce force = player.getForce();
            Team team = force != null ? Team.of(force.getNumber() - 1) : Team.NONE;
            Faction faction = player.getFaction();
            PlayerSlot seat = player.getController().isSeatable() ? findSlot(taken, slotIndex) : null;

            if (seat != null) {
                Faction played = faction != null ? faction : seat.findFaction();

                slots.add(new PlayerSlot(slotIndex, seat.getControllerKind(), team, seat.getColorIndex(), played != null ? played : defaultFaction));
            } else if (player.getController() != MapPlayerController.HUMAN) {
                slots.add(new PlayerSlot(slotIndex, ControllerKind.COMPUTER, team, slotIndex, faction != null ? faction : defaultFaction));
            }
        }

        return slots;
    }

    private static @Nullable PlayerSlot findSlot(@NotNull List<@NotNull PlayerSlot> slots, int slotIndex) {
        for (PlayerSlot slot : slots) {
            if (slot.getSlotIndex() == slotIndex) {
                return slot;
            }
        }

        return null;
    }

    /**
     * Tests whether the triggers of a map play a slot: a computer slot, and a slot for a person or a computer that no person took.
     *
     * @param mapPlayer the slot of the map
     * @param slot      the played slot of the game
     * @return {@code true} if the map's triggers play the slot, {@code false} otherwise
     */
    public static boolean isMapControlled(@NotNull MapPlayer mapPlayer, @NotNull PlayerSlot slot) {
        return switch (mapPlayer.getController()) {
            case HUMAN -> false;
            case HUMAN_OR_COMPUTER -> slot.getControllerKind() == ControllerKind.COMPUTER;
            case COMPUTER -> true;
        };
    }

    private static boolean isMapControlled(@NotNull Game game, @NotNull MapPlayer mapPlayer, @NotNull Player player) {
        PlayerSlot slot = game.findSlot(player);

        return slot != null && isMapControlled(mapPlayer, slot);
    }

    /**
     * Finds the player of a slot.
     *
     * @param game      the game
     * @param slotIndex the slot index
     * @return the player, or {@code null} if the game has no player in the slot
     */
    public static @Nullable Player findPlayer(@NotNull Game game, int slotIndex) {
        for (Player player : game.getPlayers()) {
            PlayerSlot slot = game.findSlot(player);

            if (slot != null && slot.getSlotIndex() == slotIndex) {
                return player;
            }
        }

        return null;
    }

    /**
     * Decides the map-controlled players of a game of a custom map once every person player is decided, so the game ends: an ally
     * of a person gets the outcome of that person; the others lose if a person won, draw if a person drew, and win otherwise.
     *
     * @param game the game
     */
    public static void settleMapPlayers(@NotNull Game game) {
        CustomMapData data = findData(game);

        if (data == null) {
            return;
        }

        GameOutcome outcomes = game.getOutcome();
        PlayerOutcome mapOutcome = PlayerOutcome.VICTORY;

        for (MapPlayer mapPlayer : data.getPlayers()) {
            Player player = findPlayer(game, mapPlayer.getSlotIndex());

            if (player == null || isMapControlled(game, mapPlayer, player) || !outcomes.getParticipants().contains(player)) {
                continue;
            }

            PlayerOutcome outcome = outcomes.getOutcome(player);

            if (outcome == PlayerOutcome.PLAYING) {
                return;
            }

            if (outcome == PlayerOutcome.VICTORY) {
                mapOutcome = PlayerOutcome.DEFEAT;
            } else if (outcome == PlayerOutcome.DRAW && mapOutcome == PlayerOutcome.VICTORY) {
                mapOutcome = PlayerOutcome.DRAW;
            }
        }

        for (MapPlayer mapPlayer : data.getPlayers()) {
            Player player = findPlayer(game, mapPlayer.getSlotIndex());

            if (player != null && isMapControlled(game, mapPlayer, player) && outcomes.getParticipants().contains(player)) {
                outcomes.decide(player, findAlliedOutcome(game, data, player, mapOutcome));
            }
        }
    }

    /**
     * Returns the outcome of the first person allied with a map-controlled player, or another outcome if no person is.
     */
    private static @NotNull PlayerOutcome findAlliedOutcome(@NotNull Game game, @NotNull CustomMapData data, @NotNull Player player,
                                                            @NotNull PlayerOutcome otherwise) {
        GameOutcome outcomes = game.getOutcome();

        for (MapPlayer mapPlayer : data.getPlayers()) {
            Player person = findPlayer(game, mapPlayer.getSlotIndex());

            if (person != null && person != player && !isMapControlled(game, mapPlayer, person) && outcomes.getParticipants().contains(person) &&
                game.getRelations().isAlly(person, player)) {
                return outcomes.getOutcome(person);
            }
        }

        return otherwise;
    }

    private CustomMapUtils() {
    }
}
