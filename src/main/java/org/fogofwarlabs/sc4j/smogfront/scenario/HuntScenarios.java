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
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariable;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.rules.TeamOutcomeUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerVariableUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The situations of the scenario task that play the custom map Smog Hunt to its end: games of computer players only, which count how often the
 * hiders and the seekers win a round and how long a round lasts, games of one person, and games in which people take every slot. The people are
 * driven by {@link HuntDriver}.
 */
final class HuntScenarios {
    /**
     * The name of the situation that can be recorded, a game of two people.
     */
    static final @NotNull String REPLAY = "hunt-replay";
    /**
     * The names of the other situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("hunt-win", "hunt-loss", "hunt-alone", "hunt-full", "hunt-crews",
                                                                "hunt-rounds");

    private static final @NotNull String MAP_NAME = "Smog Hunt";
    private static final int CREW_SIZE = 3;

    private static final int HIDERS_WON = 1;
    private static final int PHASE_HUNTING = 4;
    private static final int PHASE_RESTING = 5;

    private static final int ROUND_GAMES = 8;
    private static final int CAREFUL_WINS = 6;
    private static final int LEAST_ROUND_SHARE = 3;

    private static final int GAME_TICKS = 40000;
    private static final int CHECKPOINT_INTERVAL = 100;

    private static final int TICKS_PER_SECOND = 20;
    private static final int SECONDS_PER_MINUTE = 60;

    /**
     * Counts how the rounds of games ended.
     */
    private static final class RoundTally {
        private int rounds;
        private int hiderWins;
        private int allCaught;

        private int seconds;
        private int shortest;
        private int longest;

        private int hiderPoints;
        private int seekerPoints;

        private RoundTally() {
            this.rounds    = 0;
            this.hiderWins = 0;
            this.allCaught = 0;

            this.seconds  = 0;
            this.shortest = Integer.MAX_VALUE;
            this.longest  = 0;

            this.hiderPoints  = 0;
            this.seekerPoints = 0;
        }

        private void add(boolean hidersWon, boolean caught, int roundSeconds, int hiders, int seekers) {
            this.rounds++;
            this.hiderWins += hidersWon ? 1 : 0;
            this.allCaught += caught ? 1 : 0;

            this.seconds += roundSeconds;
            this.shortest = Math.min(this.shortest, roundSeconds);
            this.longest  = Math.max(this.longest, roundSeconds);

            this.hiderPoints += hiders;
            this.seekerPoints += seekers;
        }

        private @NotNull String describe() {
            return this.rounds + " rounds: hiders won " + this.hiderWins + ", seekers won " + (this.rounds - this.hiderWins) + " (" + this.allCaught +
                   " by catching all), hunt seconds " + this.shortest + " to " + this.longest + ", mean " + this.seconds / this.rounds +
                   ", mean points of hiders " + this.formatTenths(this.hiderPoints) + ", of seekers " +
                   this.formatTenths(this.seekerPoints);
        }

        private @NotNull String formatTenths(int points) {
            int tenths = points * 10 / this.rounds;

            return tenths / 10 + "." + tenths % 10;
        }
    }

    private static @NotNull List<HuntDriver.@NotNull Person> createPeople(int firstSlot, int count, boolean careful) {
        List<HuntDriver.Person> people = new ArrayList<>(count);

        for (int index = 0; index < count; index++) {
            people.add(new HuntDriver.Person(firstSlot + index, careful));
        }

        return people;
    }

    private static @NotNull Player getPlayer(@NotNull Game game, int slotIndex) {
        Player player = CustomMapUtils.findPlayer(game, slotIndex);

        if (player == null) {
            throw Exceptions.newIllegalStateException("The game has no player in the slot {0}.", slotIndex);
        }

        return player;
    }

    private static int get(@NotNull Game game, @Nullable CustomMapData data, @NotNull String name) {
        TriggerVariable variable = data != null ? data.findVariable(name) : null;

        return variable != null ? TriggerVariableUtils.get(game, variable, null) : -1;
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link HuntScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    HuntScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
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
            case "hunt-win" -> this.playCrew(games, seed, true, lines);
            case "hunt-loss" -> this.playCrew(games, seed, false, lines);
            case "hunt-alone" -> this.playAlone(games, seed, lines);
            case "hunt-full" -> this.playFull(games, seed, lines);
            case "hunt-crews" -> this.playRounds(games, seed, createPeople(0, 2 * CREW_SIZE, true), lines);
            case "hunt-rounds" -> this.playRounds(games, seed, List.of(), lines);
            default -> throw Exceptions.newIllegalArgumentException("No hunt situation is named {0}.", name);
        }
    }

    /**
     * Plays a game of two people, one in each crew, and writes it to a replay file when asked.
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
        Game game = this.createGame(games, seed, List.of(new HuntDriver.Person(0, true), new HuntDriver.Person(CREW_SIZE, true)));
        GameRecording recording = format == null ? null : format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL);

        this.play(game, List.of(new HuntDriver.Person(0, true), new HuntDriver.Person(CREW_SIZE, true)), recording, new RoundTally(), lines);
        lines.add((game.getOutcome().isGameOver() ? "ok" : "FAIL") + ": a game of two people ends");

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

    /**
     * Plays a crew of three people against computer players: careful people win, people who give no orders lose.
     */
    private void playCrew(@NotNull SmogfrontGames games, long seed, boolean careful, @NotNull List<@NotNull String> lines) {
        List<HuntDriver.Person> people = createPeople(0, CREW_SIZE, careful);
        Game game = this.createGame(games, seed, people);

        this.play(game, people, null, new RoundTally(), lines);

        PlayerOutcome outcome = TeamOutcomeUtils.findTeamOutcome(game, getPlayer(game, 0));
        PlayerOutcome expected = careful ? PlayerOutcome.VICTORY : PlayerOutcome.DEFEAT;

        lines.add((game.getOutcome().isGameOver() && outcome == expected ? "ok" : "FAIL") + ": the crew of " + (careful ? "careful" : "careless") +
                  " people ends with " + outcome);
    }

    /**
     * Plays games of one person, careful and careless, with computer players in every other slot, over several seeds.
     */
    private void playAlone(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        for (boolean careful : new boolean[]{true, false}) {
            int wins = 0;
            int ended = 0;

            for (int index = 0; index < ROUND_GAMES; index++) {
                List<HuntDriver.Person> people = createPeople(0, 1, careful);
                Game game = this.createGame(games, seed + index, people);

                this.play(game, people, null, new RoundTally(), lines);

                ended += game.getOutcome().isGameOver() ? 1 : 0;
                wins += TeamOutcomeUtils.findTeamOutcome(game, getPlayer(game, 0)) == PlayerOutcome.VICTORY ? 1 : 0;
            }

            boolean expected = ended == ROUND_GAMES && (careful ? wins >= CAREFUL_WINS : wins <= ROUND_GAMES - CAREFUL_WINS);

            lines.add((expected ? "ok" : "FAIL") + ": one " + (careful ? "careful" : "careless") + " person, games ended " + ended + " of " +
                      ROUND_GAMES + ", won " + wins);
        }
    }

    /**
     * Plays a game with a person in every slot, a careful crew against a careless one.
     */
    private void playFull(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        List<HuntDriver.Person> people = new ArrayList<>(createPeople(0, CREW_SIZE, false));

        people.addAll(createPeople(CREW_SIZE, CREW_SIZE, true));

        Game game = this.createGame(games, seed, people);

        this.play(game, people, null, new RoundTally(), lines);

        boolean expected = game.getOutcome().isGameOver();

        for (HuntDriver.Person person : people) {
            PlayerOutcome outcome = TeamOutcomeUtils.findTeamOutcome(game, getPlayer(game, person.getSlotIndex()));

            expected &= outcome == (person.isCareful() ? PlayerOutcome.VICTORY : PlayerOutcome.DEFEAT);
        }

        lines.add((expected ? "ok" : "FAIL") + ": the careful crew wins and the careless one loses");
    }

    /**
     * Plays games between crews of the same strength over several seeds and counts how their rounds ended.
     */
    private void playRounds(@NotNull SmogfrontGames games, long seed, @NotNull List<HuntDriver.@NotNull Person> people,
                            @NotNull List<@NotNull String> lines) {
        RoundTally tally = new RoundTally();
        int ended = 0;

        for (int index = 0; index < ROUND_GAMES; index++) {
            Game game = this.createGame(games, seed + index, people);

            this.play(game, people, null, tally, lines);

            ended += game.getOutcome().isGameOver() ? 1 : 0;
        }

        boolean balanced = tally.hiderWins * LEAST_ROUND_SHARE >= tally.rounds &&
                           tally.hiderWins * LEAST_ROUND_SHARE <= (LEAST_ROUND_SHARE - 1) * tally.rounds;

        lines.add(tally.describe());
        lines.add((ended == ROUND_GAMES && balanced ? "ok" : "FAIL") + ": games ended " + ended + " of " + ROUND_GAMES +
                  ", each side wins at least a third of the rounds");
    }

    private void play(@NotNull Game game, @NotNull List<HuntDriver.@NotNull Person> people, @Nullable GameRecording recording,
                      @NotNull RoundTally tally, @NotNull List<@NotNull String> lines) {
        Simulation simulation = new Simulation(game, new HuntDriver(this.content, people));
        CustomMapData data = CustomMapUtils.findData(game);

        StringBuilder rounds = new StringBuilder();
        int phase = 0;
        int start = 0;
        int startNorth = 0;
        int startSouth = 0;

        simulation.setRecorder(recording);

        while (!game.getOutcome().isGameOver() && simulation.getTick() < GAME_TICKS) {
            simulation.tick();
            simulation.getEffects().play();

            int next = get(game, data, "phase");

            if (next == PHASE_HUNTING && phase != PHASE_HUNTING) {
                start      = simulation.getTick();
                startNorth = get(game, data, "north");
                startSouth = get(game, data, "south");
            }

            if (next == PHASE_RESTING && phase == PHASE_HUNTING) {
                boolean northHides = get(game, data, "hiding") == 1;
                int north = get(game, data, "north") - startNorth;
                int south = get(game, data, "south") - startSouth;
                int seconds = (simulation.getTick() - start) / TICKS_PER_SECOND;
                boolean hidersWon = get(game, data, "winner") == HIDERS_WON;
                boolean caught = get(game, data, "left") <= 0;

                tally.add(hidersWon, caught, seconds, northHides ? north : south, northHides ? south : north);
                rounds.append(rounds.isEmpty() ? "" : ", ").append(northHides ? "N" : "S").append(" hides: ")
                      .append(hidersWon ? "shut " : caught ? "caught " : "time ").append(seconds).append(" s, out ")
                      .append(get(game, data, "out")).append(", left ").append(get(game, data, "left"));
            }

            phase = next;
        }

        lines.add("people " + people.size() + ", game over " + game.getOutcome().isGameOver() + " at tick " + simulation.getTick() + " (" +
                  simulation.getTick() / TICKS_PER_SECOND / SECONDS_PER_MINUTE + " min), north " + get(game, data, "north") + ", south " +
                  get(game, data, "south") + ", hash " + Long.toHexString(simulation.computeTickHash()));
        lines.add("rounds: " + rounds);
    }

    private @NotNull Game createGame(@NotNull SmogfrontGames games, long seed, @NotNull List<HuntDriver.@NotNull Person> people) {
        MapReference reference = this.findMap();
        CustomMapData data = CustomMapUtils.findData(this.maps.getCatalog().require(reference));
        List<PlayerSlot> taken = new ArrayList<>();

        if (data == null) {
            throw Exceptions.newIllegalStateException("The map {0} is not a custom map.", MAP_NAME);
        }

        for (HuntDriver.Person person : people) {
            taken.add(new PlayerSlot(person.getSlotIndex(), ControllerKind.HUMAN, Team.NONE, person.getSlotIndex(), null));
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
