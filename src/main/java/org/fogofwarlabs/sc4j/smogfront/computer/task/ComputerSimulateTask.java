package org.fogofwarlabs.sc4j.smogfront.computer.task;

import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.file.GameFileFormat;
import org.fogofwarlabs.sc4j.engine.file.GameFileStart;
import org.fogofwarlabs.sc4j.engine.file.GameRecording;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.mod.*;
import org.fogofwarlabs.sc4j.engine.mod.task.SimulateTask;
import org.fogofwarlabs.sc4j.engine.mod.task.TaskOutputUtils;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevel;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevelUtils;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Runs games of computer players without window, audio and input and reports how they played: the task
 * {@value #NAME}, which takes the place of the engine's task of that name and keeps its options. Beyond them the task takes the factions,
 * the teams and the levels of the slots of the map, a slot that a person who does nothing plays, and a number of games, which are played with
 * one seed after the other. The task logs one line per game with the outcome and, for each side, what {@link SideReport} observed.
 */
public final class ComputerSimulateTask implements ModTask {
    /**
     * The name of the task.
     */
    public static final @NotNull String NAME = "simulate";

    /**
     * The option that names the map, by name or by index; the first map without it.
     */
    public static final @NotNull String MAP_OPTION = "--map";
    /**
     * The option that gives the seed of the first game.
     */
    public static final @NotNull String SEED_OPTION = "--seed";
    /**
     * The option that gives the tick limit of a game.
     */
    public static final @NotNull String TICKS_OPTION = "--ticks";
    /**
     * The option that names the file the shared state hash of every tick of the first game is written to.
     */
    public static final @NotNull String TICK_HASHES_OPTION = "--tick-hashes";
    /**
     * The option that names the file the outcome of the first game is written to.
     */
    public static final @NotNull String OUTCOME_OPTION = "--outcome";
    /**
     * The option that names the file the replay of the first game is written to.
     */
    public static final @NotNull String RECORD_OPTION = "--record";
    /**
     * The option that gives the factions of the slots, by name with commas between them; Seren and Faber without it. A list shorter than
     * the slots of the map is gone through again from its start.
     */
    public static final @NotNull String FACTIONS_OPTION = "--factions";
    /**
     * The option that gives the levels of the slots, by name with commas between them; normal without it. A list shorter than the slots of
     * the map is gone through again from its start.
     */
    public static final @NotNull String LEVELS_OPTION = "--levels";
    /**
     * The option that gives the teams of the slots, numbers with commas between them, slots of one number allies; every slot a team of its
     * own without it. A list shorter than the slots of the map is gone through again from its start.
     */
    public static final @NotNull String TEAMS_OPTION = "--teams";
    /**
     * The option that gives the slot a person who does nothing plays; no slot without it.
     */
    public static final @NotNull String IDLE_OPTION = "--idle";
    /**
     * The option that gives the number of games; one without it.
     */
    public static final @NotNull String GAMES_OPTION = "--games";

    /**
     * The tick limit of a game without the option: an hour of game time.
     */
    public static final int DEFAULT_TICK_LIMIT = 72000;
    private static final int GAME_LIMIT = 1000;
    private static final int NO_SLOT = -1;

    private static final int CHECKPOINT_INTERVAL = 100;

    private static final @NotNull Set<@NotNull String> VALUE_OPTIONS = Set.of(MAP_OPTION, SEED_OPTION, TICKS_OPTION, TICK_HASHES_OPTION,
                                                                              OUTCOME_OPTION, RECORD_OPTION, FACTIONS_OPTION, LEVELS_OPTION,
                                                                              TEAMS_OPTION, IDLE_OPTION, GAMES_OPTION);

    /**
     * Reads the teams of the slots: the slot of the first slot with the same number for each slot, or the slot itself without the option.
     */
    private static int @NotNull [] readTeams(@Nullable String option, int slotCount) throws ModException {
        String[] names = option != null ? option.split(",") : new String[0];
        int[] numbers = new int[slotCount];
        int[] teams = new int[slotCount];

        for (int slot = 0; slot < slotCount; slot++) {
            try {
                numbers[slot] = names.length > 0 ? Integer.parseInt(names[slot % names.length].trim()) : slot;
            } catch (NumberFormatException exception) {
                throw ModException.create(exception, "The task {0} takes team numbers with commas between them, such as 0,0,1,1: {1}.", NAME,
                                          option);
            }

            teams[slot] = slot;

            for (int other = 0; other < slot; other++) {
                if (numbers[other] == numbers[slot]) {
                    teams[slot] = teams[other];

                    break;
                }
            }
        }

        return teams;
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link ComputerSimulateTask} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    public ComputerSimulateTask(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
    }

    /**
     * @return the name of the task on the command line, {@value #NAME}
     */
    @Override
    public @NotNull String getName() {
        return NAME;
    }


    /**
     * Runs the task until it is done.
     * <p>
     * Plays the games one after the other and logs a line per game. The files of the engine task's options are written for the first game.
     *
     * @param run     the mod's run: context, identity, game definition, games, resources, formats and services
     * @param request what the run is asked to start: a replay to play or a game to join
     * @throws ModException if an option is invalid, the mod has no such map, or a file cannot be written
     */
    @Override
    public void run(@NotNull ModRun run, @NotNull LaunchRequest request) throws ModException {
        ProgramOptions arguments = run.getContext().getArguments().parseOptions(NAME, VALUE_OPTIONS, Set.of());
        SmogfrontGames games = new SmogfrontGames(run.getGameDefinition(), this.content, this.maps);
        MapReference map = TaskOutputUtils.requireMap(NAME, run.requireGames(), arguments.find(MAP_OPTION));

        long seed = arguments.readLong(SEED_OPTION, SimulateTask.DEFAULT_SEED);
        int tickLimit = arguments.readInt(TICKS_OPTION, DEFAULT_TICK_LIMIT, 0, Integer.MAX_VALUE);
        int gameCount = arguments.readInt(GAMES_OPTION, 1, 1, GAME_LIMIT);

        int slotCount = this.maps.getCatalog().require(map).getStartLocations().size();
        int idleSlot = arguments.readInt(IDLE_OPTION, NO_SLOT, NO_SLOT, slotCount - 1);

        List<Faction> factions = this.readFactions(arguments.find(FACTIONS_OPTION));
        int levels = this.readLevels(arguments.find(LEVELS_OPTION), slotCount);
        int[] teams = readTeams(arguments.find(TEAMS_OPTION), slotCount);

        List<PlayerSlot> players = new ArrayList<>();

        for (int slot = 0; slot < slotCount; slot++) {
            Faction faction = factions.get(slot % factions.size());

            players.add(new PlayerSlot(slot, slot == idleSlot ? ControllerKind.HUMAN : ControllerKind.COMPUTER, Team.of(teams[slot]), slot, faction));
        }

        for (int index = 0; index < gameCount; index++) {
            this.play(run, arguments, games, games.createRoomSetup(map, players, levels, seed + index), tickLimit, index == 0);
        }
    }

    private @NotNull List<@NotNull Faction> readFactions(@Nullable String option) throws ModException {
        List<Faction> factions = new ArrayList<>();

        if (option == null) {
            return List.of(this.content.getSeren(), this.content.getFaber());
        }

        for (String name : option.split(",")) {
            if (name.equals(this.content.getSeren().getId().getName())) {
                factions.add(this.content.getSeren());
            } else if (name.equals(this.content.getFaber().getId().getName())) {
                factions.add(this.content.getFaber());
            } else if (name.equals(this.content.getCaligo().getId().getName())) {
                factions.add(this.content.getCaligo());
            }
        }

        if (factions.isEmpty() || factions.size() != option.split(",").length) {
            throw ModException.create("The task {0} takes factions with commas between them, such as seren,caligo: {1}.", NAME, option);
        }

        return factions;
    }

    private int readLevels(@Nullable String option, int slotCount) throws ModException {
        String[] names = option != null ? option.split(",") : new String[0];
        int levels = ComputerLevelUtils.DEFAULT;

        for (int slot = 0; slot < slotCount && names.length > 0; slot++) {
            ComputerLevel level = ComputerLevel.find(names[slot % names.length]);

            if (level == null) {
                throw ModException.create("The task {0} knows the levels easy, normal and hard: {1}.", NAME, names[slot % names.length]);
            }

            levels = ComputerLevelUtils.setLevel(levels, slot, level);
        }

        return levels;
    }

    private void play(@NotNull ModRun run, @NotNull ProgramOptions arguments, @NotNull SmogfrontGames games, @NotNull GameSetup setup,
                      int tickLimit, boolean first) throws ModException {
        Game game = games.createGame(setup);
        Simulation simulation = new Simulation(game);

        LocalFile hashFile = first ? arguments.findSaveFile(TICK_HASHES_OPTION) : null;
        LocalFile recordFile = first ? arguments.findSaveFile(RECORD_OPTION) : null;
        GameRecording recording = recordFile == null ? null : this.createRecording(run, game);

        UnitCatalog catalog = new UnitCatalog(this.content, game);
        List<Long> tickHashes = new ArrayList<>();
        List<SideReport> sides = new ArrayList<>();

        for (int index = 0; index < game.getPlayers().size(); index++) {
            PlayerSlot slot = game.findSlot(game.getPlayers().get(index));

            if (slot != null && slot.findFaction() != null) {
                sides.add(new SideReport(game, catalog, game.getPlayers().get(index)));
            }
        }

        simulation.setRecorder(recording);

        while (!game.getOutcome().isGameOver() && simulation.getTick() < tickLimit) {
            simulation.tick();

            if (hashFile != null) {
                tickHashes.add(simulation.computeSharedTickHash());
            }

            for (SideReport side : sides) {
                side.observe(game, this.content);
            }
        }

        try {
            if (first) {
                TaskOutputUtils.writeTickHashes(hashFile, tickHashes);
                TaskOutputUtils.writeOutcome(arguments.findSaveFile(OUTCOME_OPTION), game);
            }

            if (recordFile != null && recording != null) {
                recordFile.write(recording.write());
            }
        } catch (IOException exception) {
            throw ModException.create(exception, "The task {0} cannot write its files: {1}", NAME, exception.getMessage());
        }

        StringBuilder line = new StringBuilder();

        for (SideReport side : sides) {
            line.append(" | ").append(side.describe(game));
        }

        run.getContext().getLogger().info("TASK {0}: GAME seed={1} ticks={2} hash={3}{4}", NAME, Long.toString(setup.getSeed()),
                                          Integer.toString(game.getClock().getTick()), Long.toHexString(game.computeSharedStateHash()), line);
    }

    private @NotNull GameRecording createRecording(@NotNull ModRun run, @NotNull Game game) throws ModException {
        GameFileFormat<?> format = run.getReplays().findWritingFormat();
        GameRecording recording = format == null ? null : format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL);

        if (recording == null) {
            throw ModException.create("The task {0} records replays in the first replay format of the mod, which records no games: {1}.", NAME,
                                      format == null ? "none" : format.getName());
        }

        return recording;
    }
}
