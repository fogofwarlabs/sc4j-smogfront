package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.base.file.LocalFolder;
import org.fogofwarlabs.sc4j.engine.file.*;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.mod.ModFiles;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.smogfront.campaign.*;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevel;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.editor.EditorMapCodec;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.trigger.CarriedValues;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentation;
import org.fogofwarlabs.sc4j.smogfront.trigger.action.NextMissionAction;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.BriefingStep;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapBriefing;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The situations of the scenario task that check the campaign: its file, the rules that open missions, the saved progress, and the missions of the
 * test campaign ({@link CampaignLibrary#TEST_CAMPAIGN}) played through their triggers. Progress files are written to a temporary folder, which is
 * removed at the end, never to the folder of the player.
 */
final class CampaignScenarios {
    /**
     * The name of the situation that can be recorded, a mission with carried values.
     */
    static final @NotNull String REPLAY = "campaign-replay";
    /**
     * The names of the other situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("campaign-file", "campaign-unlock", "campaign-progress", "campaign-carry",
                                                                "campaign-next", "campaign-difficulty", "campaign-loss", "campaign-briefing");

    private static final @NotNull String STRENGTH = "strength";
    private static final @NotNull String DEPOT = "depot";
    private static final @NotNull String GOAL = "goal";
    private static final @NotNull String DEPOT_PLACE = "depot-place";
    private static final @NotNull String HOLD_PLACE = "place";

    private static final int GAME_TICKS = 6000;
    private static final int EARLY_TICKS = 10;
    private static final int CHECKPOINT_INTERVAL = 100;
    private static final int FULL_STRENGTH = 3;
    private static final int EXTRA_UNITS = 3;

    private static final @NotNull String FOLDER_PREFIX = "campaign-";

    /**
     * A part of a situation that writes files to a folder.
     */
    @FunctionalInterface
    private interface FolderAction {
        /**
         * Runs the part.
         *
         * @param folder the folder the part writes its files to
         * @throws IOException if a file cannot be read or written
         */
        void run(@NotNull LocalFolder folder) throws IOException;
    }

    /**
     * Keeps the progress in memory and counts the saves.
     */
    private static final class MemoryStore implements CampaignProgressStore {
        private @NotNull CampaignProgress progress;
        private int saves;

        private MemoryStore() {
            this.progress = CampaignProgress.EMPTY;
            this.saves    = 0;
        }


        /**
         * Reads the progress of a campaign.
         *
         * @param campaignId the id of the campaign
         * @return the progress, {@link CampaignProgress#EMPTY} if none is kept or it cannot be read
         */
        @Override
        public @NotNull CampaignProgress load(@NotNull String campaignId) {
            return this.progress;
        }

        /**
         * Keeps the progress of a campaign in place of the one kept before.
         *
         * @param campaignId the id of the campaign
         * @param progress   the progress
         */
        @Override
        public void save(@NotNull String campaignId, @NotNull CampaignProgress progress) {
            this.progress = progress;
            this.saves++;
        }
    }

    private static void report(@NotNull List<@NotNull String> lines, boolean passed, @NotNull String text) {
        lines.add((passed ? "ok" : "FAIL") + ": " + text);
    }

    /**
     * Writes a campaign file with one act.
     */
    private static @NotNull String writeCampaign(@NotNull String missions) {
        return "{\"version\": 1, \"id\": \"checked\", \"acts\": [{\"id\": \"act\", \"name\": \"Act\", \"faction\": \"smogfront:seren\", " +
               "\"missions\": [" + missions + "]}]}";
    }

    private static @NotNull String writeMission(@NotNull String id, @NotNull String unlock) {
        return "{\"id\": \"" + id + "\", \"name\": \"Name\", \"summary\": \"Summary\", \"map\": \"test-mission-1.json\"" +
               (unlock.equals("null") ? "" : ", \"unlock\": " + unlock) + "}";
    }

    private static @NotNull CampaignMission getMission(@NotNull Campaign campaign, @NotNull String id) {
        CampaignMission mission = campaign.findMission(id);

        if (mission == null) {
            throw Exceptions.newIllegalStateException("The campaign has no mission {0}.", id);
        }

        return mission;
    }

    private static void checkOpen(@NotNull List<@NotNull String> lines, @NotNull CampaignPlay play, @NotNull String moment,
                                  @NotNull String @NotNull ... expected) {
        List<String> open = new ArrayList<>();

        for (CampaignMission mission : play.getCampaign().getMissions()) {
            if (play.isOpen(mission)) {
                open.add(mission.getId());
            }
        }

        report(lines, open.equals(List.of(expected)), moment + " open: " + open);
    }

    private static int countFiles(@NotNull LocalFolder folder) throws IOException {
        return folder.getFiles().size();
    }

    private static void runSimulation(@NotNull Simulation simulation, int ticks) {
        while (!simulation.getGame().getOutcome().isGameOver() && simulation.getTick() < ticks) {
            simulation.tick();
            simulation.getEffects().play();
        }
    }

    private static @NotNull Player getPerson(@NotNull Game game) {
        Player person = CustomMapUtils.findPlayer(game, SmogfrontGames.PERSON_SLOT);

        if (person == null) {
            throw Exceptions.newIllegalStateException("The game has no person.");
        }

        return person;
    }

    private static @NotNull PlayerOutcome getOutcome(@NotNull Game game) {
        return game.getOutcome().getOutcome(getPerson(game));
    }

    private static int countUnits(@NotNull Game game) {
        return SquadDriver.findUnits(game, getPerson(game)).size();
    }

    private static @Nullable String findChosenMission(@NotNull Game game) {
        NextMissionAction next = game.getSystem(TriggerPresentation.KEY).getNextMission();

        return next != null ? next.getMission() : null;
    }

    private static @NotNull MapBriefing getBriefing(@NotNull MapModel map) {
        CustomMapData data = CustomMapUtils.findData(map);

        return data != null ? data.getBriefing() : MapBriefing.EMPTY;
    }

    private static @NotNull String describe(@NotNull Game game) {
        return getOutcome(game) + " at tick " + game.getClock().getTick() + " with " + countUnits(game) + " units";
    }

    private static @NotNull String describe(@NotNull MapBriefing briefing) {
        StringBuilder text = new StringBuilder();

        for (BriefingStep step : briefing.getSteps()) {
            text.append(step.getPortrait()).append('|').append(step.getSpeaker()).append('|').append(step.getText().getTranslations()).append('|')
                .append(step.getSound() != null ? step.getSound().getId() : null).append('|').append(step.getObjectives()).append('\n');
        }

        return text.toString();
    }

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;
    private final @NotNull CampaignLibrary campaigns;

    /**
     * Creates a {@link CampaignScenarios} instance.
     *
     * @param content   the game's content
     * @param maps      the game's maps
     * @param campaigns the game's campaign files
     */
    CampaignScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps, @NotNull CampaignLibrary campaigns) {
        this.content   = content;
        this.maps      = maps;
        this.campaigns = campaigns;
    }


    /**
     * Runs a situation.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param files the files of the run, whose cache folder holds what the situation writes
     * @param games the games of the run's game definition
     * @param seed  the seed of the games' random generator
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull ModFiles files, @NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        try {
            switch (name) {
                case "campaign-file" -> this.runFile(lines);
                case "campaign-unlock" -> this.runUnlock(lines);
                case "campaign-progress" -> this.runInFolder(files, folder -> this.runProgress(folder, lines));
                case "campaign-carry" -> this.runInFolder(files, folder -> this.runCarry(folder, games, seed, lines));
                case "campaign-next" -> this.runInFolder(files, folder -> this.runNext(folder, games, seed, lines));
                case "campaign-difficulty" -> this.runDifficulty(games, seed, lines);
                case "campaign-loss" -> this.runLoss(games, seed, lines);
                case "campaign-briefing" -> this.runBriefing(lines);
                default -> throw Exceptions.newIllegalArgumentException("No campaign situation is named {0}.", name);
            }
        } catch (IOException exception) {
            throw Exceptions.newIllegalStateException(exception, "The campaign situation {0} failed: {1}", name, exception.getMessage());
        }
    }

    /**
     * Plays the second mission with carried values, records it and plays the replay, which must play the same. Writes the replay to a
     * file when asked.
     *
     * @param run   the mod's run, whose recording format records the game
     * @param games the games of the run's game definition
     * @param seed  the seed of the game's random generator
     * @param file  the replay file to write, or {@code null} for none
     * @param lines receives the lines of the report
     * @throws ModException if the mod records no replays or a file cannot be read or written
     */
    void runReplay(@NotNull ModRun run, @NotNull SmogfrontGames games, long seed, @Nullable LocalFile file,
                   @NotNull List<@NotNull String> lines) throws ModException {
        GameFileFormat<?> format = run.getReplays().findWritingFormat();

        try {
            Campaign campaign = this.campaigns.load(CampaignLibrary.TEST_CAMPAIGN);
            CarriedValues values = new CarriedValues(Map.of(STRENGTH, FULL_STRENGTH, DEPOT, 1));
            GameSetup setup = this.createSetup(games, new CampaignPlay(campaign, new MemoryStore()), getMission(campaign, "test-2"),
                                               ComputerLevel.HARD, values, seed);
            Game game = games.createGame(setup);
            Simulation simulation = new Simulation(game, new SquadDriver(this.content, List.of(HOLD_PLACE)));
            GameRecording recording = format != null ? format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL) : null;

            if (recording == null) {
                throw ModException.create("The mod records no replays.");
            }

            simulation.setRecorder(recording);
            runSimulation(simulation, GAME_TICKS);

            GamePlayback playback = format.readPlayback(recording.write());

            if (playback == null) {
                throw ModException.create("The mod plays no replays.");
            }

            PlaybackInputs inputs = playback.createInputs();
            Game played = games.createGame(playback.createSetup());
            Simulation repeated = new Simulation(played, inputs);

            runSimulation(repeated, playback.getEndTick());

            report(lines, CarriedValues.of(played.getSetup().getOptions()).getValues().equals(values.getValues()),
                   "the replay starts with the carried values " + CarriedValues.of(played.getSetup().getOptions()));
            report(lines, repeated.getTick() == simulation.getTick() && repeated.computeTickHash() == simulation.computeTickHash() &&
                          inputs.getMismatchCount() == 0 && getOutcome(played) == getOutcome(game), "the replay plays the same: " + describe(played));
            lines.add(describe(game) + ", hash " + Long.toHexString(simulation.computeTickHash()));

            if (file != null) {
                file.write(recording.write());
            }
        } catch (IOException exception) {
            throw ModException.create(exception, "The replay failed: {0}", exception.getMessage());
        }
    }

    private void runInFolder(@NotNull ModFiles files, @NotNull FolderAction action) throws IOException {
        LocalFolder folder = files.getCacheFolder().getFolder(FOLDER_PREFIX + UUID.randomUUID());

        folder.create();

        try {
            action.run(folder);
        } finally {
            folder.deleteTree();
        }
    }

    private void runFile(@NotNull List<@NotNull String> lines) throws IOException {
        Campaign shipped = this.campaigns.load(CampaignLibrary.CAMPAIGN);
        Campaign test = this.campaigns.load(CampaignLibrary.TEST_CAMPAIGN);
        CampaignMission first = test.getMissions().getFirst();
        boolean listed = false;

        report(lines, shipped.getActs().size() == 1 && shipped.getMissions().size() == 4, "the shipped campaign has 1 act with 4 missions");
        report(lines, test.getActs().size() == 2 && test.getMissions().size() == 3, "the test campaign has 2 acts with 3 missions");
        report(lines, first.getName().get("en").equals("Test Mission 1") && !first.getName().get("ko").equals(first.getName().get("en")) &&
                      !first.getSummary().get("ko").isEmpty(), "a mission has its texts in both languages");

        for (CampaignMission mission : test.getMissions()) {
            listed |= this.maps.getReferences().contains(mission.getMap());
        }

        report(lines, !listed, "the maps of the missions are not listed among the maps");

        this.checkError(lines, "{", "text that is no JSON");
        this.checkError(lines, writeCampaign("").replace("\"version\": 1", "\"version\": 2"), "an unknown version");
        this.checkError(lines, writeCampaign(writeMission("one", "null").replace("test-mission-1", "no-such-map")), "a missing map");
        this.checkError(lines, writeCampaign(writeMission("one", "null") + "," + writeMission("one", "null")), "an id used twice");
        this.checkError(lines, writeCampaign(writeMission("One !", "null")), "an invalid id");
        this.checkError(lines, writeCampaign(writeMission("one", "{\"all\": [\"two\"]}")), "a rule with an unknown mission");
        this.checkError(lines, writeCampaign(writeMission("one", "\"later\"")), "an unknown rule");
        this.checkError(lines, writeCampaign(writeMission("one", "{\"all\": [\"two\"]}") + "," + writeMission("two", "{\"all\": [\"one\"]}")),
                        "missions that wait for each other");
        this.checkError(lines, writeCampaign(writeMission("one", "null")).replace("smogfront:seren", "smogfront:nobody"), "an unknown faction");
    }

    private @NotNull Campaign read(@NotNull String text) throws IOException {
        return this.campaigns.getReader().read(text.getBytes(StandardCharsets.UTF_8), "checked.json");
    }

    private void checkError(@NotNull List<@NotNull String> lines, @NotNull String text, @NotNull String broken) {
        try {
            this.read(text);

            report(lines, false, broken + " is read without an error");
        } catch (IOException exception) {
            String message = String.valueOf(exception.getMessage());

            report(lines, message.contains("checked.json"), broken + " is refused: " + message);
        }
    }

    private void runUnlock(@NotNull List<@NotNull String> lines) throws IOException {
        Campaign campaign = this.read(writeCampaign(String.join(",", writeMission("one", "null"), writeMission("two", "null"),
                                                                writeMission("free", "\"start\""), writeMission("secret", "\"chosen\""),
                                                                writeMission("both", "{\"all\": [\"two\", \"free\"]}"),
                                                                writeMission("either", "{\"any\": [\"two\", \"free\"]}"))));
        MemoryStore store = new MemoryStore();
        CampaignPlay play = new CampaignPlay(campaign, store);

        checkOpen(lines, play, "at the start", "one", "free");

        play.complete(getMission(campaign, "free"), ComputerLevel.EASY, CarriedValues.EMPTY, null);
        checkOpen(lines, play, "after free", "one", "free", "either");

        play.complete(getMission(campaign, "one"), ComputerLevel.EASY, CarriedValues.EMPTY, "secret");
        checkOpen(lines, play, "after one, which chose secret", "one", "two", "free", "secret", "either");
        report(lines, play.findNext(getMission(campaign, "one")) == getMission(campaign, "secret"), "the chosen mission is the next one");

        play.complete(getMission(campaign, "two"), ComputerLevel.EASY, CarriedValues.EMPTY, "nowhere");
        checkOpen(lines, play, "after two, which chose a mission the campaign does not have", "one", "two", "free", "secret", "both", "either");
        report(lines, play.findNext(getMission(campaign, "two")) == getMission(campaign, "free"), "without a choice the next open mission follows");
        report(lines, play.findNext(getMission(campaign, "either")) == null, "nothing follows the last mission");
        report(lines, store.saves == 3, "every change was saved");
    }

    private void runProgress(@NotNull LocalFolder folder, @NotNull List<@NotNull String> lines) throws IOException {
        FileCampaignProgressStore store = new FileCampaignProgressStore(folder);
        Campaign campaign = this.campaigns.load(CampaignLibrary.TEST_CAMPAIGN);
        CampaignMission first = getMission(campaign, "test-1");
        CampaignPlay play = new CampaignPlay(campaign, store);
        LocalFile file = folder.getFile(campaign.getId() + ".json");

        report(lines, play.getProgress().getResults().isEmpty() && play.getProgress().getLastMission() == null,
               "without a file the progress is empty");

        play.start(first, ComputerLevel.HARD);
        play.complete(first, ComputerLevel.HARD, new CarriedValues(Map.of(STRENGTH, 2, DEPOT, 1)), "test-3");
        play.start(first, ComputerLevel.EASY);
        play.complete(first, ComputerLevel.EASY, new CarriedValues(Map.of(STRENGTH, FULL_STRENGTH, DEPOT, 1)), "test-3");

        CampaignPlay again = new CampaignPlay(campaign, store);
        MissionResult result = again.getProgress().findResult("test-1");

        report(lines, "test-1".equals(again.getProgress().getLastMission()) && again.getProgress().getDifficulty() == ComputerLevel.EASY,
               "the mission and the difficulty played last are kept");
        report(lines, result != null && result.getDifficulty() == ComputerLevel.HARD, "a won mission keeps its hardest difficulty");
        report(lines, result != null && result.getValues().get(STRENGTH) == FULL_STRENGTH && "test-3".equals(result.getNextMission()),
               "the carried values and the chosen mission of the last win are kept");
        report(lines, countFiles(folder) == 1, "only the progress file is left in the folder");

        String text = file.readText();

        for (String broken : List.of("", "{\"version\": 1", text.replace("\"version\": 1", "\"version\": 7"), text.replace("\"hard\"", "\"brutal\""),
                                     "[1, 2]")) {
            file.writeText(broken);

            CampaignProgress read = store.load(campaign.getId());

            report(lines, read.getResults().isEmpty() && read.getLastMission() == null,
                   "a broken file is an empty progress: " + broken.substring(0, Math.min(broken.length(), 20)).replaceAll("\\s+", " "));
        }

        store.save(campaign.getId(), again.getProgress());
        report(lines, store.load(campaign.getId()).findResult("test-1") != null, "a new save replaces a broken file");
    }

    private void runCarry(@NotNull LocalFolder folder, @NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) throws IOException {
        Campaign campaign = this.campaigns.load(CampaignLibrary.TEST_CAMPAIGN);
        CampaignMission first = getMission(campaign, "test-1");
        CampaignMission second = getMission(campaign, "test-2");
        CampaignPlay play = new CampaignPlay(campaign, new FileCampaignProgressStore(folder));
        Game won = this.playMission(games, play, first, ComputerLevel.EASY, seed, List.of(GOAL), GAME_TICKS);

        report(lines, getOutcome(won) == PlayerOutcome.VICTORY, "the first mission is won: " + describe(won));

        play.complete(first, ComputerLevel.EASY, CarriedValues.take(won), findChosenMission(won));

        CampaignPlay loaded = new CampaignPlay(campaign, new FileCampaignProgressStore(folder));
        CarriedValues values = loaded.getStartValues(second);

        report(lines, values.get(STRENGTH) > 0 && values.has(DEPOT) && values.get(DEPOT) == 0 && !values.has("over"),
               "only the values marked as carried go on: " + values);
        report(lines, loaded.findNext(first) == second, "the second mission is next");

        Game weak = this.playMission(games, new CampaignPlay(campaign, new MemoryStore()), second,
                                     ComputerLevel.NORMAL, seed, List.of(), EARLY_TICKS);
        Game strong = this.playMission(games, loaded, second, ComputerLevel.NORMAL, seed, List.of(), EARLY_TICKS);

        report(lines, EscortDriver.get(strong, STRENGTH, getPerson(strong)) == values.get(STRENGTH) &&
                      countUnits(strong) == countUnits(weak) + 2 * values.get(STRENGTH),
               "the second mission starts with them: " + countUnits(weak) + " units without, " + countUnits(strong) + " with");

        Game held = this.playMission(games, loaded, second, ComputerLevel.EASY, seed, List.of(HOLD_PLACE), GAME_TICKS);

        report(lines, getOutcome(held) == PlayerOutcome.VICTORY, "the second mission is won: " + describe(held));
        report(lines, CarriedValues.take(held).get(STRENGTH) == values.get(STRENGTH), "a value the second mission does not change goes on");
    }

    private void runNext(@NotNull LocalFolder folder, @NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) throws IOException {
        Campaign campaign = this.campaigns.load(CampaignLibrary.TEST_CAMPAIGN);
        CampaignMission first = getMission(campaign, "test-1");
        CampaignMission third = getMission(campaign, "test-3");
        CampaignPlay play = new CampaignPlay(campaign, new FileCampaignProgressStore(folder));

        report(lines, !play.isOpen(third), "a mission that is only chosen is locked at the start");

        Game won = this.playMission(games, play, first, ComputerLevel.EASY, seed, List.of(DEPOT_PLACE, GOAL), GAME_TICKS);

        report(lines, getOutcome(won) == PlayerOutcome.VICTORY && "test-3".equals(findChosenMission(won)),
               "a trigger of the first mission chose " + findChosenMission(won) + ": " + describe(won));

        play.complete(first, ComputerLevel.EASY, CarriedValues.take(won), findChosenMission(won));

        report(lines, play.isOpen(third) && play.findNext(first) == third, "the chosen mission is open and next");
        report(lines, play.getStartValues(third).get(DEPOT) == 1, "a carried switch goes on: " + play.getStartValues(third));
    }

    private void runDifficulty(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) throws IOException {
        Campaign campaign = this.campaigns.load(CampaignLibrary.TEST_CAMPAIGN);
        CampaignMission first = getMission(campaign, "test-1");
        CampaignPlay play = new CampaignPlay(campaign, new MemoryStore());
        int[] own = new int[ComputerLevel.values().length];
        int[] all = new int[own.length];

        for (ComputerLevel level : ComputerLevel.values()) {
            Game game = this.playMission(games, play, first, level, seed, List.of(), EARLY_TICKS);

            own[level.ordinal()] = countUnits(game);

            for (Player player : game.getPlayers()) {
                all[level.ordinal()] += SquadDriver.findUnits(game, player).size();
            }
        }

        report(lines, own[0] == own[1] + EXTRA_UNITS && own[1] == own[2], "a trigger gives more units on easy: " + Arrays.toString(own));
        report(lines, all[2] - own[2] == all[1] - own[1] + EXTRA_UNITS && all[0] - own[0] == all[1] - own[1],
               "a trigger adds enemies on hard: " + Arrays.toString(all));
    }

    private void runLoss(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) throws IOException {
        Campaign campaign = this.campaigns.load(CampaignLibrary.TEST_CAMPAIGN);
        Game lost = this.playMission(games, new CampaignPlay(campaign, new MemoryStore()), getMission(campaign, "test-2"),
                                     ComputerLevel.HARD, seed, List.of(), GAME_TICKS);

        report(lines, getOutcome(lost) == PlayerOutcome.DEFEAT, "a squad without carried units loses the second mission on hard: " + describe(lost));
    }

    /**
     * Plays a mission of the campaign until it is decided or the ticks are over.
     */
    private @NotNull Game playMission(@NotNull SmogfrontGames games, @NotNull CampaignPlay play, @NotNull CampaignMission mission,
                                      @NotNull ComputerLevel difficulty, long seed, @NotNull List<@NotNull String> locations, int ticks) {
        Game game = games.createGame(this.createSetup(games, play, mission, difficulty, play.getStartValues(mission), seed));
        Simulation simulation = new Simulation(game, new SquadDriver(this.content, locations));

        runSimulation(simulation, ticks);

        return game;
    }

    private @NotNull GameSetup createSetup(@NotNull SmogfrontGames games, @NotNull CampaignPlay play, @NotNull CampaignMission mission,
                                           @NotNull ComputerLevel difficulty, @NotNull CarriedValues values, long seed) {
        CustomMapData data = CustomMapUtils.findData(this.maps.getCatalog().require(mission.getMap()));

        if (data == null) {
            throw Exceptions.newIllegalStateException("The map of the mission {0} is not a custom map.", mission);
        }

        List<PlayerSlot> slots = CustomMapUtils.createSlots(data, ControllerKind.HUMAN, play.getCampaign().getAct(mission).getFaction());

        return games.createMissionSetup(mission.getMap(), slots, difficulty, values, seed);
    }

    private void runBriefing(@NotNull List<@NotNull String> lines) throws IOException {
        EditorMapCodec codec = new EditorMapCodec(this.content.getSchema(), this.maps.getFormat());
        CampaignMission first = this.campaigns.load(CampaignLibrary.TEST_CAMPAIGN).getMissions().getFirst();
        MapModel map = this.maps.getCatalog().require(first.getMap());
        byte[] saved = codec.write(codec.open(map));
        MapModel read = codec.read(saved, map.getName());
        MapBriefing before = getBriefing(map);
        MapBriefing after = getBriefing(read);

        report(lines, before.getSteps().size() == 3 && describe(before).equals(describe(after)),
               "the editor keeps the " + after.getSteps().size() + " steps of the briefing through save and open");
        report(lines, Arrays.equals(saved, codec.write(codec.open(read))), "opened again and saved the file is equal");

        BriefingStep step = after.getSteps().get(1);

        report(lines, step.getPortrait() != null && step.getSpeaker() != null && step.getObjectives().size() == 1 &&
                      !step.getText().get("ko").equals(step.getText().get("en")), "a step keeps its portrait, speaker, texts and objectives");

        String broken = new String(saved, StandardCharsets.UTF_8).replace("smogfront:mechanisms/stack-start", "smogfront:mechanisms/no-such-sound");

        try {
            codec.read(broken.getBytes(StandardCharsets.UTF_8), "checked.json");

            report(lines, false, "an unknown sound is read without an error");
        } catch (IOException exception) {
            report(lines, String.valueOf(exception.getMessage()).contains("checked.json"), "an unknown sound is refused: " + exception.getMessage());
        }
    }
}
