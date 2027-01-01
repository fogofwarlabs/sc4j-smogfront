package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.engine.file.GameFileFormat;
import org.fogofwarlabs.sc4j.engine.file.GameFileStart;
import org.fogofwarlabs.sc4j.engine.file.GameRecording;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The situations of the scenario task that play the custom map Stack Barons through its triggers with orders ({@link BaronDriver}): a careful
 * person against three computers, who wins, a careless one, who does not, four persons, of whom a careful one wins, and four computers.
 */
final class BaronScenarios {
    /**
     * The name of the situation that can be recorded, the careful person against three computers.
     */
    static final @NotNull String REPLAY = "baron-replay";
    /**
     * The names of the other situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("baron-careful", "baron-careless", "baron-four", "baron-computers");

    private static final @NotNull String MAP_NAME = "Stack Barons";
    private static final int BARON_COUNT = 4;

    private static final int GAME_TICKS = 30000;
    private static final int REPORT_INTERVAL = 2400;
    private static final int CHECKPOINT_INTERVAL = 100;

    /**
     * Tells whether a game ended as its persons make it end: over with one winner, who is a careful person if one plays and never a careless one.
     */
    private static boolean isExpected(@NotNull Game game, @NotNull List<BaronDriver.@NotNull Baron> barons, int winner) {
        boolean careful = barons.stream().anyMatch(BaronDriver.Baron::isCareful);
        boolean expected = game.getOutcome().isGameOver() && winner >= 0;

        for (BaronDriver.Baron baron : barons) {
            expected &= baron.isCareful() || baron.getSlotIndex() != winner;
        }

        return expected && (!careful || barons.stream().anyMatch(baron -> baron.isCareful() && baron.getSlotIndex() == winner));
    }

    private static @NotNull String describe(@NotNull Game game) {
        StringBuilder text = new StringBuilder();

        for (int slotIndex = 0; slotIndex < BARON_COUNT; slotIndex++) {
            Player player = getPlayer(game, slotIndex);

            text.append(slotIndex > 0 ? "; " : "").append("slot ").append(slotIndex).append(" bank ").append(BaronDriver.get(game, player, "banked"))
                .append(" cash ").append(BaronDriver.get(game, player, "cash")).append(" pay ").append(BaronDriver.get(game, player, "pay"))
                .append(" stacks ").append(BaronDriver.get(game, player, "stacks")).append(" army ").append(BaronDriver.get(game, player, "army"))
                .append(game.getOutcome().isGameOver() ? " " + game.getOutcome().getOutcome(player) : "");
        }

        return text.toString();
    }

    private static @NotNull Player getPlayer(@NotNull Game game, int slotIndex) {
        Player player = CustomMapUtils.findPlayer(game, slotIndex);

        if (player == null) {
            throw Exceptions.newIllegalStateException("The game has no player in the slot {0}.", slotIndex);
        }

        return player;
    }

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link BaronScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    BaronScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
    }


    /**
     * Runs a situation.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param games the games of the run's game definition
     * @param seed  the seed of the game's random generator, which also picks the corner of a single person
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        int slotIndex = (int) Math.floorMod(seed - 1, (long) BARON_COUNT);

        switch (name) {
            case "baron-careful" -> this.play(games, seed, List.of(new BaronDriver.Baron(slotIndex, true)), null, lines);
            case "baron-careless" -> this.play(games, seed, List.of(new BaronDriver.Baron(slotIndex, false)), null, lines);
            case "baron-four" -> this.play(games, seed, List.of(new BaronDriver.Baron(0, false), new BaronDriver.Baron(1, true),
                                                                new BaronDriver.Baron(2, false), new BaronDriver.Baron(3, true)), null, lines);
            case "baron-computers" -> this.play(games, seed, List.of(), null, lines);
            default -> throw Exceptions.newIllegalArgumentException("No baron situation is named {0}.", name);
        }
    }

    /**
     * Plays the careful person against three computers and writes the game to a replay file when asked.
     *
     * @param run   the mod's run, whose recording format records the game
     * @param games the games of the run's game definition
     * @param seed  the seed of the game's random generator
     * @param file  the replay file to write, or {@code null} for none
     * @param lines receives the lines of the report
     * @throws ModException if the mod records no replays or the file cannot be written
     */
    void runReplay(@NotNull ModRun run, @NotNull SmogfrontGames games, long seed, @Nullable LocalFile file,
                   @NotNull List<@NotNull String> lines) throws ModException {
        GameFileFormat<?> format = file != null ? run.getReplays().findWritingFormat() : null;
        GameRecording recording = this.play(games, seed, List.of(new BaronDriver.Baron(0, true)), format, lines);

        if (file == null) {
            return;
        }

        if (recording == null) {
            throw ModException.create("The mod records no replays.");
        }

        try {
            file.write(recording.write());
        } catch (IOException exception) {
            throw ModException.create(exception, "The replay cannot be written: {0}", exception.getMessage());
        }
    }

    private @Nullable GameRecording play(@NotNull SmogfrontGames games, long seed, @NotNull List<BaronDriver.@NotNull Baron> barons,
                                         @Nullable GameFileFormat<?> format, @NotNull List<@NotNull String> lines) {
        Game game = this.createGame(games, seed, barons);
        Simulation simulation = new Simulation(game, new BaronDriver(this.content, barons));
        GameRecording recording = format == null ? null : format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL);
        int winner = -1;

        simulation.setRecorder(recording);

        while (!game.getOutcome().isGameOver() && simulation.getTick() < GAME_TICKS) {
            simulation.tick();
            simulation.getEffects().play();

            if (simulation.getTick() % REPORT_INTERVAL == 0) {
                lines.add("tick " + simulation.getTick() + ": " + describe(game));
            }
        }

        for (int slotIndex = 0; slotIndex < BARON_COUNT; slotIndex++) {
            if (game.getOutcome().getOutcome(getPlayer(game, slotIndex)) == PlayerOutcome.VICTORY) {
                winner = slotIndex;
            }
        }

        lines.add("end: " + describe(game));
        lines.add("game over " + game.getOutcome().isGameOver() + " at tick " + simulation.getTick() + ", winner slot " + winner + ", hash " +
                  Long.toHexString(simulation.computeTickHash()));
        lines.add((isExpected(game, barons, winner) ? "ok" : "FAIL") +
                  ": the game ends with one winner, a careful person if there is one and no careless one");

        return recording;
    }

    private @NotNull Game createGame(@NotNull SmogfrontGames games, long seed, @NotNull List<BaronDriver.@NotNull Baron> barons) {
        MapReference reference = this.findMap();
        CustomMapData data = CustomMapUtils.findData(this.maps.getCatalog().require(reference));
        List<PlayerSlot> taken = new ArrayList<>();

        if (data == null) {
            throw Exceptions.newIllegalStateException("The map {0} is not a custom map.", MAP_NAME);
        }

        for (BaronDriver.Baron baron : barons) {
            taken.add(new PlayerSlot(baron.getSlotIndex(), ControllerKind.HUMAN, Team.NONE, baron.getSlotIndex(), null));
        }

        List<PlayerSlot> slots = CustomMapUtils.createSlots(data, taken, games.getPlayableFactions().getFirst());

        return games.createGame(games.createRoomSetup(reference, slots, seed));
    }

    private @NotNull MapReference findMap() {
        for (MapReference reference : this.maps.getReferences(true)) {
            if (reference.getName().equals(MAP_NAME)) {
                return reference;
            }
        }

        throw Exceptions.newIllegalStateException("The game has no map {0}.", MAP_NAME);
    }
}
