package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.file.GameFileFormat;
import org.fogofwarlabs.sc4j.engine.file.GameFileStart;
import org.fogofwarlabs.sc4j.engine.file.GameRecording;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.engine.simulation.TickInputs;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariable;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.rules.TeamOutcomeUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentation;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerVariableUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.action.ObjectivesAction;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The situations of the scenario task that play the custom map Pall Runner through its triggers with move orders ({@link CourseDriver}): one
 * runner that takes all twelve rooms without losing a life, one that runs out of lives, and a race of four in which one runs out of lives while
 * the others go on and the first at the goal wins.
 * <p>
 * Every situation first notes the dangers of the course in a game nobody drives in ({@link CourseChart}); the plant runs the same course in
 * every game.
 */
final class RunnerScenarios {
    /**
     * The rooms of the course.
     */
    static final int ROOM_COUNT = 12;

    /**
     * The name of the situation that can be recorded, the race.
     */
    static final @NotNull String REPLAY = "runner-replay";
    /**
     * The names of the other situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("runner-finish", "runner-out", "runner-race");

    private static final @NotNull String MAP_NAME = "Pall Runner";

    private static final int CHART_TICKS = 9000;
    private static final int GAME_TICKS = 12000;
    private static final int CHECKPOINT_INTERVAL = 100;

    private static @NotNull List<CourseDriver.@NotNull Runner> createRace() {
        return List.of(new CourseDriver.Runner(0, 200, true), new CourseDriver.Runner(2, 0, true), new CourseDriver.Runner(3, 0, false),
                       new CourseDriver.Runner(5, 600, true));
    }

    private static @NotNull Player getPlayer(@NotNull Game game, CourseDriver.@NotNull Runner runner) {
        Player player = CustomMapUtils.findPlayer(game, runner.getSlotIndex());

        if (player == null) {
            throw Exceptions.newIllegalStateException("The game has no player in the slot {0}.", runner.getSlotIndex());
        }

        return player;
    }

    private static int get(@NotNull Game game, @Nullable CustomMapData data, @NotNull String name, @NotNull Player player) {
        TriggerVariable variable = data != null ? data.findVariable(name) : null;

        return variable != null ? TriggerVariableUtils.get(game, variable, player) : -1;
    }

    private static @NotNull String describeObjectives(@NotNull Game game, @NotNull Player player) {
        ObjectivesAction objectives = game.getSystem(TriggerPresentation.KEY).getObjectives(player);
        MapText text = objectives != null ? objectives.getText() : null;

        return text != null ? text.toString() : "none";
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link RunnerScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    RunnerScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
    }


    /**
     * Runs a situation.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param games the games of the run's game definition
     * @param seed  the seed of the games' random generators
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        switch (name) {
            case "runner-finish" -> this.play(games, seed, List.of(new CourseDriver.Runner(0, 0, true)), null, lines);
            case "runner-out" -> this.play(games, seed, List.of(new CourseDriver.Runner(0, 0, false)), null, lines);
            case "runner-race" -> this.play(games, seed, createRace(), null, lines);
            default -> throw Exceptions.newIllegalArgumentException("No runner situation is named {0}.", name);
        }
    }

    /**
     * Plays the race and writes it to a replay file when asked.
     *
     * @param run   the mod's run, whose recording format records the game
     * @param games the games of the run's game definition
     * @param seed  the seed of the game's random generator
     * @param file  the replay file to write, or {@code null} for none
     * @param lines receives the lines of the report
     * @throws ModException if the mod records no replays or the file cannot be written
     */
    void runReplay(@NotNull ModRun run, @NotNull SmogfrontGames games, long seed, @Nullable LocalFile file, @NotNull List<@NotNull String> lines) throws ModException {
        GameFileFormat<?> format = file != null ? run.getReplays().findWritingFormat() : null;
        GameRecording recording = this.play(games, seed, createRace(), format, lines);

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

    private @Nullable GameRecording play(@NotNull SmogfrontGames games, long seed, @NotNull List<CourseDriver.@NotNull Runner> runners,
                                         @Nullable GameFileFormat<?> format, @NotNull List<@NotNull String> lines) {
        UnitType runt = this.findRunt();
        CourseChart chart = this.noteCourse(games, seed, runners, runt);

        Game game = this.createGame(games, seed, runners);
        Simulation simulation = new Simulation(game, new CourseDriver(this.content, runt, chart, runners));
        GameRecording recording = format == null ? null : format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL);
        CustomMapData data = CustomMapUtils.findData(game);
        int[] ends = new int[runners.size()];

        simulation.setRecorder(recording);

        while (!game.getOutcome().isGameOver() && simulation.getTick() < GAME_TICKS) {
            simulation.tick();
            simulation.getEffects().play();

            for (int index = 0; index < ends.length; index++) {
                if (ends[index] == 0 && game.getOutcome().getOutcome(getPlayer(game, runners.get(index))) != PlayerOutcome.PLAYING) {
                    ends[index] = simulation.getTick();
                }
            }
        }

        for (int index = 0; index < ends.length; index++) {
            CourseDriver.Runner runner = runners.get(index);
            Player player = getPlayer(game, runner);

            lines.add("slot " + runner.getSlotIndex() + (runner.isCareful() ? " careful" : " careless") + ": outcome " +
                      game.getOutcome().getOutcome(player) + " (team " + TeamOutcomeUtils.findTeamOutcome(game, player) + ") at tick " + ends[index] +
                      ", room " + get(game, data, "room", player) + ", lives " + get(game, data, "lives", player) + ", time " +
                      get(game, data, "time", player) + ", objectives " + describeObjectives(game, player) + ", rooms reached at " +
                      runner.getArrivals() + ", ways lost " + runner.getLostWays());
        }

        lines.add("game over " + game.getOutcome().isGameOver() + " at tick " + simulation.getTick() + ", hash " +
                  Long.toHexString(simulation.computeTickHash()));
        lines.add((this.isExpected(game, data, runners) ? "ok" : "FAIL") +
                  ": one careful runner wins in the last room, the careless ones lose all lives");

        return recording;
    }

    /**
     * Tells whether a race ended as its runners make it end: over, one winner in the last room if a runner is careful, everybody else defeated, and
     * no life left to a careless runner.
     */
    private boolean isExpected(@NotNull Game game, @Nullable CustomMapData data, @NotNull List<CourseDriver.@NotNull Runner> runners) {
        int winners = 0;
        boolean careful = false;
        boolean expected = game.getOutcome().isGameOver();

        for (CourseDriver.Runner runner : runners) {
            Player player = getPlayer(game, runner);
            PlayerOutcome outcome = TeamOutcomeUtils.findTeamOutcome(game, player);

            careful |= runner.isCareful();

            if (outcome == PlayerOutcome.VICTORY) {
                winners++;
                expected &= runner.isCareful() && get(game, data, "room", player) == ROOM_COUNT;
            } else {
                expected &= outcome == PlayerOutcome.DEFEAT && (runner.isCareful() || get(game, data, "lives", player) == 0);
            }
        }

        return expected && winners == (careful ? 1 : 0);
    }

    /**
     * Notes the course in a game of the same players nobody drives in, if a runner needs the chart.
     */
    private @Nullable CourseChart noteCourse(@NotNull SmogfrontGames games, long seed, @NotNull List<CourseDriver.@NotNull Runner> runners,
                                             @NotNull UnitType runt) {
        if (runners.stream().noneMatch(CourseDriver.Runner::isCareful)) {
            return null;
        }

        Game game = this.createGame(games, seed, runners);
        Simulation simulation = new Simulation(game, TickInputs.NONE);
        CourseChart chart = new CourseChart(game, runt);

        chart.note(game);

        while (chart.getTickCount() < CHART_TICKS) {
            simulation.tick();
            chart.note(game);
        }

        return chart;
    }

    private @NotNull Game createGame(@NotNull SmogfrontGames games, long seed, @NotNull List<CourseDriver.@NotNull Runner> runners) {
        MapReference reference = this.findMap();
        CustomMapData data = CustomMapUtils.findData(this.maps.getCatalog().require(reference));
        List<PlayerSlot> taken = new ArrayList<>();

        if (data == null) {
            throw Exceptions.newIllegalStateException("The map {0} is not a custom map.", MAP_NAME);
        }

        for (CourseDriver.Runner runner : runners) {
            taken.add(new PlayerSlot(runner.getSlotIndex(), ControllerKind.HUMAN, Team.NONE, runner.getSlotIndex(), null));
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

    private @NotNull UnitType findRunt() {
        for (UnitType type : this.content.getUnitTypes()) {
            if (type.getId().getName().equals("runt")) {
                return type;
            }
        }

        throw Exceptions.newIllegalStateException("The content has no Runt.");
    }
}
