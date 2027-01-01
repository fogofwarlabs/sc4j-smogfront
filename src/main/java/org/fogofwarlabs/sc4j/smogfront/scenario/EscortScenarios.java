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
import org.fogofwarlabs.sc4j.smogfront.scenario.EscortDriver.Conduct;
import org.fogofwarlabs.sc4j.smogfront.scenario.EscortDriver.Leader;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The situations of the scenario task that play the custom map The Long Seal through its triggers with the orders of an {@link EscortDriver}:
 * careful escorts of one and of four persons and one with empty slots between the persons, which bring the core through the Far Lock, and
 * unprepared, careless and idle ones, which lose it.
 */
final class EscortScenarios {
    /**
     * The name of the situation that can be recorded, two persons on the short roads.
     */
    static final @NotNull String REPLAY = "seal-replay";
    /**
     * The names of the other situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("seal-one", "seal-one-short", "seal-four", "seal-gap", "seal-unprepared",
                                                                "seal-careless", "seal-careless-four", "seal-idle");

    private static final @NotNull String MAP_NAME = "The Long Seal";

    private static final int TICKS_PER_MINUTE = 1200;
    private static final int GAME_TICKS = 40000;
    private static final int SHORTEST_TICKS = 10 * TICKS_PER_MINUTE;
    private static final int LONGEST_TICKS = 20 * TICKS_PER_MINUTE;
    private static final int CHECKPOINT_INTERVAL = 100;

    private static @NotNull List<@NotNull Leader> createLeaders(@NotNull String name) {
        return switch (name) {
            case "seal-one" -> createLeaders(Conduct.CAREFUL, false, 0);
            case "seal-one-short" -> createLeaders(Conduct.CAREFUL, true, 0);
            case "seal-four" -> createLeaders(Conduct.CAREFUL, false, 0, 1, 2, 3);
            case "seal-gap" -> createLeaders(Conduct.CAREFUL, false, 1, 3);
            case "seal-unprepared" -> createLeaders(Conduct.UNPREPARED, false, 0);
            case "seal-careless" -> createLeaders(Conduct.CARELESS, true, 0);
            case "seal-careless-four" -> createLeaders(Conduct.CARELESS, true, 0, 1, 2, 3);
            case "seal-idle" -> createLeaders(Conduct.IDLE, true, 0);
            case REPLAY -> createLeaders(Conduct.CAREFUL, true, 0, 2);
            default -> throw Exceptions.newIllegalArgumentException("No escort situation is named {0}.", name);
        };
    }

    private static @NotNull List<@NotNull Leader> createLeaders(@NotNull Conduct conduct, boolean shortRoad, int @NotNull ... slots) {
        List<Leader> leaders = new ArrayList<>();

        for (int slot : slots) {
            leaders.add(new Leader(slot, conduct, shortRoad));
        }

        return leaders;
    }

    private static @NotNull String describe(@NotNull Game game, @NotNull EscortDriver driver, @NotNull List<@NotNull Leader> leaders) {
        Player first = getPlayer(game, leaders.getFirst());
        StringBuilder text = new StringBuilder("way ").append(EscortDriver.get(game, "way", first)).append(", core ")
                                                      .append(driver.findCore(game) != null ? EscortDriver.get(game, "health", first) : 0)
                                                      .append("%, laid bare ").append(EscortDriver.get(game, "bared", first)).append(", units");

        for (Leader leader : leaders) {
            text.append(' ').append(driver.findUnits(game, getPlayer(game, leader)).size());
        }

        return text.toString();
    }

    private static @NotNull Player getPlayer(@NotNull Game game, @NotNull Leader leader) {
        Player player = CustomMapUtils.findPlayer(game, leader.getSlotIndex());

        if (player == null) {
            throw Exceptions.newIllegalStateException("The game has no player in the slot {0}.", leader.getSlotIndex());
        }

        return player;
    }

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates an {@link EscortScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    EscortScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
    }


    /**
     * Runs a situation.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param games the games of the run's game definition
     * @param seed  the seed of the game's random generator
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        this.play(games, seed, createLeaders(name), null, lines);
    }

    /**
     * Plays the escort of two persons and writes it to a replay file when asked.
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
        GameRecording recording = this.play(games, seed, createLeaders(REPLAY), format, lines);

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

    private @Nullable GameRecording play(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull Leader> leaders,
                                         @Nullable GameFileFormat<?> format, @NotNull List<@NotNull String> lines) {
        Game game = this.createGame(games, seed, leaders);
        EscortDriver driver = new EscortDriver(this.content, leaders, seed);
        Simulation simulation = new Simulation(game, driver);
        GameRecording recording = format == null ? null : format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL);
        Player first = getPlayer(game, leaders.getFirst());
        int way = 0;

        simulation.setRecorder(recording);

        while (!game.getOutcome().isGameOver() && simulation.getTick() < GAME_TICKS) {
            simulation.tick();
            simulation.getEffects().play();

            if (EscortDriver.get(game, "way", first) != way) {
                way = EscortDriver.get(game, "way", first);

                lines.add("tick " + simulation.getTick() + ": " + describe(game, driver, leaders));
            }
        }

        boolean careful = leaders.getFirst().getConduct() == Conduct.CAREFUL;
        boolean expected = game.getOutcome().isGameOver() &&
                           (!careful || simulation.getTick() >= SHORTEST_TICKS && simulation.getTick() <= LONGEST_TICKS);

        for (Leader leader : leaders) {
            Player player = getPlayer(game, leader);
            PlayerOutcome outcome = game.getOutcome().getOutcome(player);

            expected &= outcome == (careful ? PlayerOutcome.VICTORY : PlayerOutcome.DEFEAT);

            lines.add("slot " + leader.getSlotIndex() + " " + leader.getConduct() + ": outcome " + outcome + ", kills " +
                      EscortDriver.get(game, "kills", player));
        }

        lines.add("game over " + game.getOutcome().isGameOver() + " at tick " + simulation.getTick() + ", " + describe(game, driver, leaders) +
                  ", hash " + Long.toHexString(simulation.computeTickHash()));
        lines.add((expected ? "ok" : "FAIL") + ": " + (careful
                                                       ? "a careful escort brings the core through within 10 to 20 minutes"
                                                       : "without care the core is lost"));

        return recording;
    }

    private @NotNull Game createGame(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull Leader> leaders) {
        MapReference reference = this.findMap();
        CustomMapData data = CustomMapUtils.findData(this.maps.getCatalog().require(reference));
        List<PlayerSlot> taken = new ArrayList<>();

        if (data == null) {
            throw Exceptions.newIllegalStateException("The map {0} is not a custom map.", MAP_NAME);
        }

        for (Leader leader : leaders) {
            taken.add(new PlayerSlot(leader.getSlotIndex(), ControllerKind.HUMAN, Team.NONE, leader.getSlotIndex(), null));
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
