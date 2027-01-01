package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.base.json.JsonReader;
import org.fogofwarlabs.sc4j.base.json.JsonWriterUtils;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.computer.ComputerController;
import org.fogofwarlabs.sc4j.engine.computer.ComputerPlayerSystem;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.event.Delivery;
import org.fogofwarlabs.sc4j.engine.event.StandardPresentationEventBus;
import org.fogofwarlabs.sc4j.engine.file.GameFileFormat;
import org.fogofwarlabs.sc4j.engine.file.GameFileStart;
import org.fogofwarlabs.sc4j.engine.file.GameRecording;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.lifecycle.DamageCredit;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.map.MapCatalog;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.engine.trigger.*;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.fogofwarlabs.sc4j.smogfront.trigger.*;
import org.fogofwarlabs.sc4j.smogfront.trigger.action.LeaderboardAction;
import org.fogofwarlabs.sc4j.smogfront.trigger.action.NextMissionAction;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;

/**
 * The situations of the scenario task that show the triggers of custom maps: the map format of the custom map Last Vent read, written and read
 * again with every trigger type it uses ({@code trigger-format}), each condition and action type in a game of its own on that map with the
 * map's triggers replaced ({@code trigger-types}), the map played to a victory with the waves killed as they leave their spawn
 * ({@code vent-victory}) and to a defeat with nobody defending ({@code vent-defeat}), both played twice with equal hashes
 * ({@code trigger-hash}), and the defeat recorded to a replay file when asked ({@link #REPLAY}).
 * <p>
 * The games seat the person in the slot 0 of the map as a person without commands and the map's computer players as map-controlled players.
 */
final class TriggerScenarios {
    /**
     * The name of the situation that records the defeat on Last Vent.
     */
    static final @NotNull String REPLAY = "vent-replay";
    /**
     * The names of the situations that run on a field of their own, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("trigger-format", "trigger-types", "vent-victory", "vent-defeat", "trigger-hash");

    private static final @NotNull String MAP_NAME = "Last Vent";
    private static final @NotNull String TEST_MAP_NAME = "Trigger Test ";

    private static final int VENT_TICKS = 12000;
    private static final int CHECKPOINT_INTERVAL = 100;
    private static final int SPAWN_EDGE = 2400;
    private static final int EVENT_SCALE = 100;

    private static final @NotNull String TEST_VARIABLES = """
                                                          [{"name": "a"}, {"name": "b"}, {"name": "c"},
                                                           {"name": "r"}, {"name": "s"}]""";

    /**
     * A condition or action check: a game whose map holds triggers, and the check run on it.
     */
    private static final class TypeCase {
        private final @NotNull String name;
        private final @NotNull String triggers;
        private final @NotNull Function<@NotNull TestGame, @NotNull String> check;

        private TypeCase(@NotNull String name, @NotNull String triggers, @NotNull Function<@NotNull TestGame, @NotNull String> check) {
            this.name     = name;
            this.triggers = triggers;
            this.check    = check;
        }
    }

    /**
     * The end of a game on Last Vent.
     */
    private static final class VentResult {
        private final int ticks;
        private final long hash;
        private final @NotNull String text;

        private VentResult(int ticks, long hash, @NotNull String text) {
            this.ticks = ticks;
            this.hash  = hash;
            this.text  = text;
        }
    }

    /**
     * A game of a custom map that runs through a simulation and keeps the trigger presentation events it posts.
     */
    private static final class TestGame {
        private final @NotNull CustomMapData data;
        private final @NotNull Game game;
        private final @NotNull Simulation simulation;

        private final @NotNull List<@NotNull String> events;
        private final @NotNull Map<TriggerPresentedEvent.@NotNull Kind, @NotNull Integer> eventCounts;

        private TestGame(@NotNull SmogfrontGames games, @NotNull MapReference reference, @NotNull MapModel map, long seed,
                         @Nullable Function<@NotNull Game, @Nullable GameRecording> recorder) {
            CustomMapData mapData = CustomMapUtils.findData(map);

            if (mapData == null) {
                throw Exceptions.newIllegalStateException("The map {0} is not a custom map.", reference.getName());
            }

            List<PlayerSlot> slots = CustomMapUtils.createSlots(mapData, ControllerKind.HUMAN, games.getPlayableFactions().get(0));

            this.data       = mapData;
            this.game       = games.createGame(games.createRoomSetup(reference, slots, seed));
            this.simulation = new Simulation(this.game);

            this.events      = new ArrayList<>();
            this.eventCounts = new TreeMap<>();

            StandardPresentationEventBus bus = new StandardPresentationEventBus();

            if (recorder != null) {
                this.simulation.setRecorder(recorder.apply(this.game));
            }

            bus.attach(this.simulation);
            bus.addListener(TriggerPresentedEvent.TYPE, this::record, Delivery.PREDICTED);
        }

        private @NotNull Player getPlayer(int slotIndex) {
            Player player = CustomMapUtils.findPlayer(this.game, slotIndex);

            if (player == null) {
                throw Exceptions.newIllegalStateException("The game has no player in the slot {0}.", slotIndex);
            }

            return player;
        }

        private @NotNull TriggerVariable findVariable(@NotNull String name) {
            TriggerVariable variable = this.data.findVariable(name);

            if (variable == null) {
                throw Exceptions.newIllegalStateException("The map has no variable {0}.", name);
            }

            return variable;
        }

        private int get(@NotNull String name) {
            TriggerVariable variable = this.findVariable(name);

            return TriggerVariableUtils.get(this.game, variable, this.getPlayer(0));
        }

        private int getTimer(int timer) {
            return ((StandardTriggerSystem) this.game.getSystem(TriggerSystem.KEY)).getTimers().get(timer);
        }

        private @NotNull TriggerPresentation getPresentation() {
            return this.game.getSystem(TriggerPresentation.KEY);
        }


        private void record(@NotNull TriggerPresentedEvent event) {
            MapText text = event.getText();
            String effect = event.getEffect() == null ? "" : String.valueOf(event.getEffect());
            String mark = event.getMark() == null
                          ? ""
                          : event.getMark() + " " + event.getWidth() + "x" + event.getHeight() + " " + event.getDuration();
            String units = event.getUnits().isEmpty() ? "" : event.getUnits().size() + " units";

            this.events.add(event.getKind() + ":" + (text == null ? "" : text.getText()) + effect + mark + units + "@" +
                            event.getX() / EVENT_SCALE + "," + event.getY() / EVENT_SCALE);
            this.eventCounts.merge(event.getKind(), 1, Integer::sum);
        }

        private void run(int ticks) {
            for (int tick = 0; tick < ticks; tick++) {
                this.simulation.tick();
                this.simulation.getEffects().play();
            }
        }

        private int runUntil(@NotNull String variable, int value, int limit) {
            for (int tick = 0; tick < limit; tick++) {
                if (this.get(variable) == value) {
                    return this.simulation.getTick();
                }

                this.run(1);
            }

            return -1;
        }

        private @Nullable Unit findNamedUnit(@NotNull String name) {
            NamedUnit named = this.data.findNamedUnit(name);

            return named == null ? null : this.game.getSystem(NamedUnits.KEY).find(named);
        }

        private @NotNull List<@NotNull Unit> findUnits(@NotNull Player owner) {
            EntityPool<Unit> pool = this.game.getPool(Unit.KIND);
            List<Unit> units = new ArrayList<>();

            for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
                if (unit.findOwner() == owner && unit.isInGame()) {
                    units.add(unit);
                }
            }

            return units;
        }

        private @Nullable Unit findUnit(@NotNull Player owner, @NotNull String location) {
            RectangleRegion region = this.game.getMap().get(StandardMapData.KEY).findLocation(location);

            for (Unit unit : this.findUnits(owner)) {
                if (region != null && region.contains(unit.getPositionX(), unit.getPositionY())) {
                    return unit;
                }
            }

            return null;
        }

        private int getBasinDensity(@NotNull String location) {
            StandardMapData standard = this.game.getMap().get(StandardMapData.KEY);
            SmogSystem smog = this.game.getSystem(SmogSystem.KEY);
            RectangleRegion region = standard.findLocation(location);

            if (region == null) {
                return -1;
            }

            int x = (region.getLeft() + region.getRight()) / 2;
            int y = (region.getTop() + region.getBottom()) / 2;

            return smog.getBasinDensity(this.game.getMap().getTerrain().getTileGrid().findColumn(x, y),
                                        this.game.getMap().getTerrain().getTileGrid().findRow(x, y));
        }

        private int getSmogDensity(@NotNull String location) {
            StandardMapData standard = this.game.getMap().get(StandardMapData.KEY);
            RectangleRegion region = standard.findLocation(location);

            return region == null ? -1 : this.game.getSystem(SmogSystem.KEY).findDensity((region.getLeft() + region.getRight()) / 2,
                                                                                         (region.getTop() + region.getBottom()) / 2);
        }

        private @Nullable String findEvent(TriggerPresentedEvent.@NotNull Kind kind) {
            for (String event : this.events) {
                if (event.startsWith(kind + ":")) {
                    return event;
                }
            }

            return null;
        }

        private @NotNull String describeEvents() {
            return this.eventCounts.toString();
        }
    }

    private static @NotNull String createVerdict(boolean passed, @NotNull String detail) {
        return (passed ? "ok " : "FAIL ") + detail;
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    private int testMapCount;

    /**
     * Creates a {@link TriggerScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    TriggerScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;

        this.testMapCount = 0;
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
            case "trigger-format" -> this.runFormat(lines);
            case "trigger-types" -> this.runTypes(games, seed, lines);
            case "vent-victory" -> lines.add(this.playVent(games, seed, true, null).text);
            case "vent-defeat" -> lines.add(this.playVent(games, seed, false, null).text);
            case "trigger-hash" -> this.runHash(games, seed, lines);
            default -> throw Exceptions.newIllegalArgumentException("No trigger situation is named {0}.", name);
        }
    }

    /**
     * Plays the defeat on Last Vent and writes it to a replay file when asked.
     *
     * @param run   the mod's run, whose recording format records the game
     * @param games the games of the run's game definition
     * @param seed  the seed of the game's random generator
     * @param file  the replay file to write, or {@code null} for none
     * @param lines receives the lines of the report
     * @throws ModException if the mod records no replays or the file cannot be written
     */
    void runReplay(@NotNull ModRun run, @NotNull SmogfrontGames games, long seed, @Nullable LocalFile file, @NotNull List<@NotNull String> lines) throws ModException {
        GameRecording[] recording = new GameRecording[1];
        VentResult result = this.playVent(games, seed, false, game -> {
            if (file == null) {
                return null;
            }

            GameFileFormat<?> format = run.getReplays().findWritingFormat();

            recording[0] = format == null ? null : format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL);

            return recording[0];
        });

        if (file != null) {
            if (recording[0] == null) {
                throw ModException.create("The mod records no replays.");
            }

            try {
                file.write(recording[0].write());
            } catch (IOException exception) {
                throw ModException.create(exception, "The replay cannot be written: {0}", exception.getMessage());
            }
        }

        lines.add(result.text);
    }

    private void runFormat(@NotNull List<@NotNull String> lines) {
        MapCatalog catalog = this.maps.getCatalog();
        MapReference reference = this.findVent();
        CustomMapFormat format = this.maps.getFormat();
        int meleeCustom = 0;

        try {
            byte[] contents = catalog.findContents(reference);

            if (contents == null) {
                throw Exceptions.newIllegalStateException("The map {0} has no contents.", MAP_NAME);
            }

            MapModel read = format.read(contents, MAP_NAME);
            byte[] written = format.write(read);
            MapModel again = format.read(written, MAP_NAME + " written");
            byte[] rewritten = format.write(again);

            CustomMapData data = CustomMapUtils.findData(again);
            StandardMapData standard = again.get(StandardMapData.KEY);

            Set<String> used = this.findUsedTypes(written);
            Set<String> unused = new TreeSet<>();
            int typeCount = 0;

            for (TriggerTypeDescriptor descriptor : format.getTriggerTypes().getConditions()) {
                typeCount++;

                if (!used.contains("condition:" + descriptor.getName())) {
                    unused.add("condition:" + descriptor.getName());
                }
            }

            for (TriggerTypeDescriptor descriptor : format.getTriggerTypes().getActions()) {
                typeCount++;

                if (!used.contains("action:" + descriptor.getName())) {
                    unused.add("action:" + descriptor.getName());
                }
            }

            for (MapReference melee : this.maps.getReferences(false)) {
                meleeCustom += CustomMapUtils.isCustom(catalog.require(melee)) ? 1 : 0;
            }

            lines.add("written twice equal " + Arrays.equals(written, rewritten) + " (" + written.length + " bytes); triggers " +
                      standard.getTriggers().size() + ", locations " + standard.getLocations().size() + ", players " +
                      (data == null ? -1 : data.getPlayers().size()) + ", forces " + (data == null ? -1 : data.getForces().size()) + ", variables " +
                      (data == null ? -1 : data.getVariables().size()) + ", counters " + (data == null ? -1 : data.getCounters().size()) +
                      ", named units " + (data == null ? -1 : data.getNamedUnits().size()) + ", texts " +
                      (data == null ? -1 : data.getTexts().size()));
            lines.add("types used " + (typeCount - unused.size()) + " of " + typeCount + "; unused " + unused);
            lines.add("custom maps " + this.maps.getReferences(true).size() + ", melee maps " + this.maps.getReferences(false).size() +
                      ", melee maps read as custom " + meleeCustom);
        } catch (IOException exception) {
            lines.add("FAIL format: " + exception.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private @NotNull Set<@NotNull String> findUsedTypes(byte @NotNull [] contents) throws IOException {
        Map<String, Object> root = (Map<String, Object>) JsonReader.parse(contents);
        Set<String> used = new TreeSet<>();

        if (root == null) {
            return used;
        }

        for (Object trigger : (List<Object>) root.get("triggers")) {
            Map<String, Object> fields = (Map<String, Object>) trigger;

            for (Object condition : (List<Object>) fields.get("conditions")) {
                used.add("condition:" + ((Map<String, Object>) condition).get("type"));
            }

            for (Object action : (List<Object>) fields.get("actions")) {
                used.add("action:" + ((Map<String, Object>) action).get("type"));
            }
        }

        return used;
    }

    private void runHash(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        VentResult firstDefeat = this.playVent(games, seed, false, null);
        VentResult secondDefeat = this.playVent(games, seed, false, null);
        VentResult firstVictory = this.playVent(games, seed, true, null);
        VentResult secondVictory = this.playVent(games, seed, true, null);

        lines.add("defeat " + Long.toHexString(firstDefeat.hash) + " / " + Long.toHexString(secondDefeat.hash) + " equal " +
                  (firstDefeat.hash == secondDefeat.hash && firstDefeat.ticks == secondDefeat.ticks));
        lines.add("victory " + Long.toHexString(firstVictory.hash) + " / " + Long.toHexString(secondVictory.hash) + " equal " +
                  (firstVictory.hash == secondVictory.hash && firstVictory.ticks == secondVictory.ticks));
    }

    /**
     * Plays Last Vent until the game is over or {@value #VENT_TICKS} ticks passed, killing the enemy units once they leave their spawn if the
     * person defends.
     */
    private @NotNull VentResult playVent(@NotNull SmogfrontGames games, long seed, boolean defend,
                                         @Nullable Function<@NotNull Game, @Nullable GameRecording> recorder) {
        MapReference reference = this.findVent();
        TestGame test = new TestGame(games, reference, this.maps.getCatalog().require(reference), seed, recorder);
        Game game = test.game;
        Player person = test.getPlayer(0);
        Player smog = test.getPlayer(1);

        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        DamageCredit credit = new DamageCredit();

        List<String> waves = new ArrayList<>();
        int wave = 0;
        int lowestLives = test.get("lives");

        credit.set(null, person, null);

        while (!game.getOutcome().isGameOver() && test.simulation.getTick() < VENT_TICKS) {
            test.run(1);

            if (test.get("wave") != wave) {
                wave = test.get("wave");
                waves.add(wave + "@" + test.simulation.getTick());
            }

            lowestLives = Math.min(lowestLives, test.get("lives"));

            if (!defend) {
                continue;
            }

            EntityPool<Unit> pool = game.getPool(Unit.KIND);
            List<Unit> leaving = new ArrayList<>();

            for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
                if (unit.findOwner() == smog && unit.isInGame() && (unit.getPositionX() < SPAWN_EDGE || unit.getPositionY() < SPAWN_EDGE)) {
                    leaving.add(unit);
                }
            }

            for (Unit unit : leaving) {
                combat.setHitPoints(unit, 0);
                game.getUnitLifecycle().remove(unit, RemovalCause.DEATH, credit);
            }
        }

        TriggerPresentation presentation = game.getSystem(TriggerPresentation.KEY);
        TriggerEventCounters counters = game.getSystem(TriggerEventCounters.KEY);
        NextMissionAction next = presentation.getNextMission();
        Unit relay = test.findNamedUnit("relay");

        int ticks = test.simulation.getTick();
        long hash = test.simulation.computeTickHash();
        String text = "ticks " + ticks + ", outcome " + game.getOutcome().getOutcome(person) + "/" + game.getOutcome().getOutcome(smog) +
                      ", over " + game.getOutcome().isGameOver() + ", waves " + waves + ", lives " + test.get("lives") + " (lowest " +
                      lowestLives + "), kills " + counters.getKills(person, null) + ", enemy deaths " + counters.getDeaths(smog, null) +
                      ", next mission " + (next == null ? "none" : next.getMission()) + ", relay owner " +
                      (relay == null ? "none" : relay.findOwner().getIndex()) + ", spawn basin " + test.getBasinDensity("spawn") +
                      ", spawn smog " + test.getSmogDensity("spawn") + ", events " + test.describeEvents() + ", hash " + Long.toHexString(hash);

        return new VentResult(ticks, hash, text);
    }

    private void runTypes(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        int passed = 0;
        int failed = 0;

        for (TypeCase typeCase : this.createCases()) {
            String verdict;

            try {
                TestGame test = this.createTestGame(games, seed, typeCase.triggers);

                verdict = typeCase.check.apply(test);
            } catch (IOException | RuntimeException exception) {
                verdict = "FAIL " + exception;
            }

            if (verdict.startsWith("ok")) {
                passed++;
            } else {
                failed++;
            }

            lines.add(typeCase.name + ": " + verdict);
        }

        lines.add("cases passed " + passed + ", failed " + failed);
    }

    @SuppressWarnings("unchecked")
    private @NotNull TestGame createTestGame(@NotNull SmogfrontGames games, long seed, @NotNull String triggers) throws IOException {
        MapCatalog catalog = this.maps.getCatalog();
        byte[] vent = catalog.findContents(this.findVent());

        if (vent == null) {
            throw Exceptions.newIllegalStateException("The map {0} has no contents.", MAP_NAME);
        }

        Map<String, Object> root = new LinkedHashMap<>((Map<String, Object>) JsonReader.parse(vent));
        List<Object> variables = new ArrayList<>((List<Object>) root.get("variables"));
        String name = TEST_MAP_NAME + ++this.testMapCount;

        variables.addAll((List<Object>) JsonReader.parse(TEST_VARIABLES.getBytes(StandardCharsets.UTF_8)));
        root.put("name", name);
        root.put("variables", variables);
        root.put("triggers", JsonReader.parse(triggers.getBytes(StandardCharsets.UTF_8)));

        byte[] contents = JsonWriterUtils.write(root).getBytes(StandardCharsets.UTF_8);
        MapModel map = this.maps.getFormat().read(contents, name);
        MapReference reference = catalog.add(name, contents, map);

        return new TestGame(games, reference, map, seed, null);
    }

    private @NotNull MapReference findVent() {
        for (MapReference reference : this.maps.getReferences(true)) {
            if (reference.getName().equals(MAP_NAME)) {
                return reference;
            }
        }

        throw Exceptions.newIllegalStateException("The game has no map {0}.", MAP_NAME);
    }

    private @NotNull List<@NotNull TypeCase> createCases() {
        List<TypeCase> cases = new ArrayList<>();

        cases.add(new TypeCase("always, never", """
                                                [{"players": [0], "conditions": [{"type": "always"}], "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]},
                                                 {"players": [0], "conditions": [{"type": "never"}], "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]}]""",
                               test -> {
                                   test.run(5);

                                   return createVerdict(test.get("a") == 1 && test.get("b") == 0, "a " + test.get("a") + ", b " + test.get("b"));
                               }));
        cases.add(new TypeCase("elapsed-ticks", """
                                                [{"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 30}],
                                                  "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]}]""", test -> {
            test.run(20);

            int early = test.get("a");

            test.run(20);

            return createVerdict(early == 0 && test.get("a") == 1, "at 20 " + early + ", at 40 " + test.get("a"));
        }));
        cases.add(new TypeCase("variable, set-variable, randomize-variable", """
                                                                             [{"players": [0], "conditions": [{"type": "always"}],
                                                                               "actions": [{"type": "set-variable", "variable": "a", "operation": "set", "amount": 5},
                                                                                           {"type": "set-variable", "variable": "a", "operation": "add", "amount": 3},
                                                                                           {"type": "set-variable", "variable": "a", "operation": "subtract", "amount": 2},
                                                                                           {"type": "randomize-variable", "variable": "r", "minimum": 10, "maximum": 20}]},
                                                                              {"players": [0], "conditions": [{"type": "variable", "variable": "a", "comparison": "exactly", "amount": 6}],
                                                                               "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]}]""", test -> {
            test.run(5);

            int random = test.get("r");

            return createVerdict(test.get("a") == 6 && test.get("b") == 1 && random >= 10 && random <= 20,
                                 "a " + test.get("a") + ", b " + test.get("b") + ", r " + random);
        }));
        cases.add(new TypeCase("switch", """
                                         [{"players": [0], "conditions": [{"type": "always"}], "actions": [{"type": "set-variable", "variable": "s", "amount": 1}]},
                                          {"players": [0], "conditions": [{"type": "switch", "variable": "s", "state": "set"}],
                                           "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]},
                                          {"players": [0], "conditions": [{"type": "switch", "variable": "s", "state": "cleared"}],
                                           "actions": [{"type": "set-variable", "variable": "c", "amount": 1}]}]""", test -> {
            test.run(5);

            return createVerdict(test.get("b") == 1 && test.get("c") == 0, "b " + test.get("b") + ", c " + test.get("c"));
        }));
        cases.add(new TypeCase("timer, set-timer, pause-timer, resume-timer, wait", """
                                                                                    [{"players": [0], "conditions": [{"type": "always"}],
                                                                                      "actions": [{"type": "set-timer", "timer": 0, "amount": 40}, {"type": "pause-timer", "timer": 0},
                                                                                                  {"type": "wait", "amount": 20}, {"type": "resume-timer", "timer": 0}]},
                                                                                     {"players": [0], "conditions": [{"type": "timer", "timer": 0, "comparison": "at-most", "amount": 0}],
                                                                                      "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]}]""", test -> {
            test.run(15);

            int paused = test.getTimer(0);
            int early = test.get("b");

            test.run(85);

            return createVerdict(paused == 40 && early == 0 && test.get("b") == 1, "timer at 15 " + paused + ", b at 15 " + early + ", b at 100 " +
                                                                                   test.get("b"));
        }));
        cases.add(new TypeCase("countdown, show-countdown, hide-countdown", """
                                                                            [{"players": [0], "conditions": [{"type": "always"}],
                                                                              "actions": [{"type": "set-timer", "timer": 0, "amount": 30}, {"type": "show-countdown", "timer": 0, "label": "@next-wave"}]},
                                                                             {"players": [0], "conditions": [{"type": "countdown", "comparison": "at-most", "amount": 10}],
                                                                              "actions": [{"type": "hide-countdown"}, {"type": "set-variable", "variable": "a", "amount": 1}]}]""", test -> {
            test.run(5);

            boolean shown = test.getPresentation().getCountdown() != null;

            test.run(35);

            return createVerdict(shown && test.getPresentation().getCountdown() == null && test.get("a") == 1,
                                 "shown at 5 " + shown + ", hidden at 40 " + (test.getPresentation().getCountdown() == null) + ", a " +
                                 test.get("a") + ", events " + test.describeEvents());
        }));
        cases.add(new TypeCase("resource-amount, set-resource", """
                                                                [{"players": [0], "conditions": [{"type": "always"}],
                                                                  "actions": [{"type": "set-resource", "resourceKind": "smogfront:alloy", "operation": "set", "amount": 300},
                                                                              {"type": "set-resource", "resourceKind": "smogfront:alloy", "operation": "add", "amount": 100},
                                                                              {"type": "set-resource", "resourceKind": "smogfront:alloy", "operation": "subtract", "amount": 50}]},
                                                                 {"players": [0], "conditions": [{"type": "resource-amount", "resourceKind": "smogfront:alloy", "amount": 350}],
                                                                  "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]}]""", test -> {
            test.run(3);

            int alloy = test.game.getSystem(EconomySystem.KEY).getAmount(test.getPlayer(0), this.content.getAlloy());

            return createVerdict(alloy == 350 && test.get("a") == 1, "alloy " + alloy + ", a " + test.get("a"));
        }));
        cases.add(new TypeCase("unit-count, create-units, remove-units", """
                                                                         [{"players": [0], "conditions": [{"type": "always"}],
                                                                           "actions": [{"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "spawn", "amount": 3}]},
                                                                          {"players": [0], "conditions": [{"type": "unit-count", "player": 1, "location": "spawn", "comparison": "exactly", "amount": 3}],
                                                                           "actions": [{"type": "set-variable", "variable": "a", "amount": 1},
                                                                                       {"type": "remove-units", "player": 1, "location": "spawn", "amount": 1}]},
                                                                          {"players": [0], "conditions": [{"type": "unit-count", "player": 1, "comparison": "exactly", "amount": 2}],
                                                                           "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]}]""", test -> {
            test.run(3);

            int count = test.findUnits(test.getPlayer(1)).size();

            return createVerdict(test.get("a") == 1 && test.get("b") == 1 && count == 2, "a " + test.get("a") + ", b " + test.get("b") + ", units " +
                                                                                         count);
        }));
        cases.add(new TypeCase("unit-count-most, unit-count-least", """
                                                                    [{"players": [0], "conditions": [{"type": "always"}],
                                                                      "actions": [{"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "hill", "amount": 2},
                                                                                  {"type": "create-units", "player": 0, "unitType": "smogfront:warden", "location": "hill", "amount": 3}]},
                                                                     {"players": [0], "conditions": [{"type": "unit-count-most", "player": "all", "location": "hill"}],
                                                                      "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]},
                                                                     {"players": [0], "conditions": [{"type": "unit-count-least", "player": "all", "location": "hill"}],
                                                                      "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]}]""", test -> {
            test.run(3);

            return createVerdict(test.get("a") == 1 && test.get("b") == 0, "most " + test.get("a") + ", least " + test.get("b"));
        }));
        cases.add(new TypeCase("kills, deaths, kill-units, entry counter", """
                                                                           [{"players": [0], "conditions": [{"type": "always"}],
                                                                             "actions": [{"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "spawn", "amount": 2},
                                                                                         {"type": "kill-units", "player": 1, "location": "spawn", "amount": 1},
                                                                                         {"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "breach", "amount": 2}]},
                                                                            {"players": [0], "conditions": [{"type": "deaths", "player": 1, "comparison": "exactly", "amount": 1}],
                                                                             "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]},
                                                                            {"players": [0], "conditions": [{"type": "kills", "player": "current", "amount": 1}],
                                                                             "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]}]""", test -> {
            test.run(3);

            Player person = test.getPlayer(0);
            Player smog = test.getPlayer(1);
            Unit victim = test.findUnit(smog, "spawn");
            DamageCredit credit = new DamageCredit();

            credit.set(null, person, null);

            if (victim != null) {
                test.game.getSystem(CombatSystem.KEY).setHitPoints(victim, 0);
                test.game.getUnitLifecycle().remove(victim, RemovalCause.DEATH, credit);
            }

            test.run(3);

            TriggerEventCounters counters = test.game.getSystem(TriggerEventCounters.KEY);
            int deaths = counters.getDeaths(smog, null);
            int kills = counters.getKills(person, null);

            return createVerdict(test.get("a") == 1 && test.get("b") == 1 && deaths == 2 && kills == 1 && test.get("breaches") == 2,
                                 "a " + test.get("a") + ", b " + test.get("b") + ", deaths " + deaths + ", kills " + kills + ", breaches " +
                                 test.get("breaches"));
        }));
        cases.add(new TypeCase("smog-level, set-smog", """
                                                       [{"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 100}],
                                                         "actions": [{"type": "set-smog", "location": "spawn", "amount": 250}]},
                                                        {"players": [0], "conditions": [{"type": "smog-level", "location": "spawn", "amount": 50}],
                                                         "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]}]""", test -> {
            test.run(99);

            int before = test.getSmogDensity("spawn");

            test.run(3);

            int basin = test.getBasinDensity("spawn");
            int tick = test.runUntil("a", 1, 4000);

            return createVerdict(before < 50 && basin == 250 && tick > 102, "density at 99 " + before + ", basin " + basin +
                                                                            ", smog at least 50 at tick " + tick + ", density " +
                                                                            test.getSmogDensity("spawn"));
        }));
        cases.add(new TypeCase("visible-unit-count", """
                                                     [{"players": [0], "conditions": [{"type": "always"}],
                                                       "actions": [{"type": "create-units", "player": 0, "unitType": "smogfront:warden", "location": "spawn", "amount": 1},
                                                                   {"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "spawn", "amount": 2}]},
                                                      {"players": [0], "conditions": [{"type": "visible-unit-count", "unitType": "smogfront:prowler", "location": "spawn", "amount": 2}],
                                                       "actions": [{"type": "set-variable", "variable": "a", "amount": 1},
                                                                   {"type": "set-smog", "location": "spawn", "amount": 250, "instant": true},
                                                                   {"type": "remove-units", "player": 0, "unitType": "smogfront:warden"}]},
                                                      {"players": [0], "conditions": [{"type": "variable", "variable": "a", "amount": 1},
                                                                                      {"type": "unit-count", "player": 1, "unitType": "smogfront:prowler", "amount": 2},
                                                                                      {"type": "visible-unit-count", "player": 1, "comparison": "at-most", "amount": 0}],
                                                       "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]}]""", test -> {
            test.run(10);

            return createVerdict(test.get("a") == 1 && test.get("b") == 1, "seen " + test.get("a") + ", hidden " + test.get("b"));
        }));
        cases.add(new TypeCase("controller", """
                                             [{"players": [0], "conditions": [{"type": "controller", "controller": "human"}],
                                               "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]},
                                              {"players": [0], "conditions": [{"type": "controller", "controller": "computer"}],
                                               "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]},
                                              {"players": [0], "conditions": [{"type": "controller", "player": 1, "controller": "computer"}],
                                               "actions": [{"type": "set-variable", "variable": "b", "operation": "add", "amount": 2}]}]""", test -> {
            test.run(3);

            return createVerdict(test.get("a") == 1 && test.get("b") == 2, "a " + test.get("a") + ", b " + test.get("b"));
        }));
        cases.add(new TypeCase("owner-of, give-units", """
                                                       [{"players": [0], "conditions": [{"type": "owner-of", "unit": "relay", "player": "neutral"}],
                                                         "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]},
                                                        {"players": [0], "conditions": [{"type": "always"}],
                                                         "actions": [{"type": "give-units", "player": 2, "unitType": "smogfront:habitat", "location": "hill", "targetPlayer": 0}]},
                                                        {"players": [0], "conditions": [{"type": "owner-of", "unit": "relay", "player": "current", "location": "hill"}],
                                                         "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]}]""", test -> {
            test.run(3);

            Unit relay = test.findNamedUnit("relay");

            return createVerdict(test.get("a") == 1 && test.get("b") == 1 && relay != null && relay.findOwner() == test.getPlayer(0),
                                 "a " + test.get("a") + ", b " + test.get("b") + ", owner " + (relay == null ? "none" : relay.findOwner().getIndex()));
        }));
        cases.add(new TypeCase("unit-health, modify-units health", """
                                                                   [{"players": [0], "conditions": [{"type": "always"}],
                                                                     "actions": [{"type": "modify-units", "unit": "core", "property": "health", "amount": 40}]},
                                                                    {"players": [0], "conditions": [{"type": "unit-health", "unit": "core", "comparison": "at-most", "amount": 45}],
                                                                     "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]},
                                                                    {"players": [0], "conditions": [{"type": "unit-health", "unit": "core", "comparison": "at-least", "amount": 41}],
                                                                     "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]}]""", test -> {
            test.run(3);

            Unit core = test.findNamedUnit("core");
            CombatSystem combat = test.game.getSystem(CombatSystem.KEY);
            int hitPoints = core == null ? -1 : combat.getHitPoints(core);
            int maximum = core == null ? -1 : combat.getMaximumHitPoints(core);

            return createVerdict(test.get("a") == 1 && test.get("b") == 0 && hitPoints == maximum * 40 / 100,
                                 "a " + test.get("a") + ", b " + test.get("b") + ", hit points " + hitPoints + " of " + maximum);
        }));
        cases.add(new TypeCase("modify-units invincible", """
                                                          [{"players": [0], "conditions": [{"type": "always"}],
                                                            "actions": [{"type": "modify-units", "unit": "core", "property": "invincible", "amount": 1},
                                                                        {"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "breach",
                                                                         "amount": 4}]}]""", test -> {
            test.run(400);

            return this.describeCore(test, true);
        }));
        cases.add(new TypeCase("core without invincible", """
                                                          [{"players": [0], "conditions": [{"type": "always"}],
                                                            "actions": [{"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "breach",
                                                                         "amount": 4}]}]""", test -> {
            test.run(400);

            return this.describeCore(test, false);
        }));
        cases.add(new TypeCase("order-units", """
                                              [{"players": [0], "conditions": [{"type": "always"}],
                                                "actions": [{"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "spawn", "amount": 2},
                                                            {"type": "order-units", "player": 1, "location": "spawn", "order": "smogfront:move",
                                                             "destination": "hill"}]}]""", test -> {
            test.run(2);

            OrderSystem orders = test.game.getSystem(OrderSystem.KEY);
            List<String> found = new ArrayList<>();

            for (Unit unit : test.findUnits(test.getPlayer(1))) {
                OrderType order = orders.findOrderType(unit);

                found.add(order == null ? "none" : order.getId().getName());
            }

            return createVerdict(found.equals(List.of("move", "move")), "orders " + found);
        }));
        cases.add(new TypeCase("move-location, minimap-ping, center-view", """
                                                                           [{"players": [0], "conditions": [{"type": "always"}],
                                                                             "actions": [{"type": "create-units", "player": 1, "unitType": "smogfront:prowler", "location": "hill", "amount": 1},
                                                                                         {"type": "move-location", "destination": "front", "player": 1, "location": "hill"},
                                                                                         {"type": "minimap-ping", "location": "front"}, {"type": "center-view", "location": "front"}]}]""", test -> {
            test.run(3);

            String ping = test.findEvent(TriggerPresentedEvent.Kind.PING);
            String camera = test.findEvent(TriggerPresentedEvent.Kind.CAMERA);

            return createVerdict(ping != null && camera != null && ping.contains("@15") && camera.contains("@15"),
                                 "ping " + ping + ", camera " + camera);
        }));
        cases.add(new TypeCase("show-effect, mark-ground, select-units", """
                                                                         [{"players": [0], "conditions": [{"type": "always"}],
                                                                           "actions": [{"type": "show-effect", "effect": "smoke", "location": "front"},
                                                                                       {"type": "mark-ground", "location": "front", "mark": "warning", "duration": 30},
                                                                                       {"type": "create-units", "player": 0, "unitType": "smogfront:prowler", "location": "front", "amount": 2},
                                                                                       {"type": "select-units", "player": 0, "unitType": "smogfront:prowler", "location": "front"}]}]""", test -> {
            test.run(3);

            String effect = test.findEvent(TriggerPresentedEvent.Kind.EFFECT);
            String mark = test.findEvent(TriggerPresentedEvent.Kind.MARK);
            String selection = test.findEvent(TriggerPresentedEvent.Kind.SELECTION);

            return createVerdict(effect != null && effect.contains("SMOKE") && mark != null && mark.contains("WARNING") && mark.contains(" 30@") &&
                                 selection != null && selection.contains("2 units"),
                                 "effect " + effect + ", mark " + mark + ", selection " + selection);
        }));
        cases.add(new TypeCase("variable-most, variable-least", """
                                                                [{"players": [0], "conditions": [{"type": "always"}],
                                                                  "actions": [{"type": "set-variable", "variable": "tick-sound", "player": 1, "amount": 1}]},
                                                                 {"players": [0], "conditions": [{"type": "variable-most", "variable": "tick-sound"}],
                                                                  "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]},
                                                                 {"players": [1], "conditions": [{"type": "variable-most", "variable": "tick-sound"}],
                                                                  "actions": [{"type": "set-variable", "variable": "b", "amount": 1}]},
                                                                 {"players": [0], "conditions": [{"type": "variable-least", "variable": "tick-sound"}],
                                                                  "actions": [{"type": "set-variable", "variable": "c", "amount": 1}]}]""", test -> {
            test.run(3);

            return createVerdict(test.get("a") == 0 && test.get("b") == 1 && test.get("c") == 1,
                                 "most of player 0 " + test.get("a") + ", of player 1 " + test.get("b") + ", least of player 0 " + test.get("c"));
        }));
        cases.add(new TypeCase("show-label", """
                                             [{"players": [0], "conditions": [{"type": "always"}],
                                               "actions": [{"type": "show-label", "location": "front", "text": "@kills"},
                                                           {"type": "show-label", "location": "hill", "text": "@next-wave"},
                                                           {"type": "show-label", "location": "hill", "text": "@intro", "player": 0}]},
                                              {"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 20}],
                                               "actions": [{"type": "show-label", "location": "front"}]}]""", test -> {
            test.run(5);

            List<String> early = test.getPresentation().getLabels().stream().map(label -> String.valueOf(label.getText())).toList();

            test.run(25);

            List<String> late = test.getPresentation().getLabels().stream().map(label -> String.valueOf(label.getText())).toList();

            return createVerdict(early.equals(List.of("@kills", "@intro")) && late.equals(List.of("@intro")), "labels " + early + ", then " + late);
        }));
        cases.add(new TypeCase("reveal-map", """
                                             [{"players": [0], "conditions": [{"type": "always"}], "actions": [{"type": "reveal-map", "player": "current", "state": "on"}]},
                                              {"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 20}],
                                               "actions": [{"type": "reveal-map", "player": "current", "state": "off"}]}]""", test -> {
            CheatSystem cheats = test.game.getSystem(CheatSystem.KEY);

            test.run(5);

            boolean revealed = cheats.isRevealed(test.getPlayer(0));
            boolean others = cheats.isRevealed(test.getPlayer(1));

            test.run(25);

            boolean hidden = !cheats.isRevealed(test.getPlayer(0));

            return createVerdict(revealed && !others && hidden && !cheats.isUsed(),
                                 "revealed " + revealed + ", for another player " + others + ", hidden again " + hidden +
                                 ", counted as a cheat " + cheats.isUsed());
        }));
        cases.add(new TypeCase("reveal-map without hidden units", """
                                                                  [{"players": [0], "conditions": [{"type": "always"}],
                                                                    "actions": [{"type": "reveal-map", "player": "current", "state": "on", "units": "detected"}]},
                                                                   {"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 20}],
                                                                    "actions": [{"type": "reveal-map", "player": "current", "state": "off"}]}]""", test -> {
            CheatSystem cheats = test.game.getSystem(CheatSystem.KEY);

            test.run(5);

            boolean ground = cheats.isGroundRevealed(test.getPlayer(0));
            boolean units = cheats.isRevealed(test.getPlayer(0));

            test.run(25);

            boolean hidden = !cheats.isGroundRevealed(test.getPlayer(0));

            return createVerdict(ground && !units && hidden, "ground shown " + ground + ", hidden units shown " + units + ", hidden again " + hidden);
        }));
        cases.add(new TypeCase("share-vision", """
                                               [{"players": [0], "conditions": [{"type": "always"}], "actions": [{"type": "share-vision", "player": 1, "state": "on"}]},
                                                {"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 20}],
                                                 "actions": [{"type": "share-vision", "player": 1, "state": "off"}]}]""", test -> {
            PlayerRelations relations = test.game.getRelations();

            test.run(5);

            boolean shared = relations.sharesVision(test.getPlayer(0), test.getPlayer(1));
            boolean returned = relations.sharesVision(test.getPlayer(1), test.getPlayer(0));

            test.run(25);

            boolean ended = !relations.sharesVision(test.getPlayer(0), test.getPlayer(1));

            return createVerdict(shared && !returned && ended, "shared " + shared + ", the other way " + returned + ", ended " + ended);
        }));
        cases.add(new TypeCase("set-smog at once", """
                                                   [{"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 10}],
                                                     "actions": [{"type": "set-smog", "location": "spawn", "amount": 250, "instant": true}]},
                                                    {"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 20}],
                                                     "actions": [{"type": "set-smog", "location": "spawn", "amount": 0, "instant": true}]}]""", test -> {
            test.run(9);

            int before = test.getSmogDensity("spawn");

            test.run(3);

            int filled = test.getSmogDensity("spawn");

            test.run(10);

            int cleared = test.getSmogDensity("spawn");

            return createVerdict(before < 50 && filled > 200 && cleared < 50,
                                 "density before " + before + ", filled " + filled + ", cleared " + cleared);
        }));
        cases.add(new TypeCase("leaderboard of some players", """
                                                              [{"players": [0], "conditions": [{"type": "always"}],
                                                                "actions": [{"type": "leaderboard", "title": "@kills", "source": "variable", "variable": "lives",
                                                                             "player": "current"}]}]""", test -> {
            test.run(3);

            LeaderboardAction leaderboard = test.getPresentation().getLeaderboard();
            TriggerContext context = new ViewerTriggerContext(test.game, test.getPlayer(0));
            boolean shown = leaderboard != null && leaderboard.getPlayer().selects(context, test.getPlayer(0));
            boolean others = leaderboard != null && leaderboard.getPlayer().selects(context, test.getPlayer(1));

            return createVerdict(shown && !others, "player 0 listed " + shown + ", player 1 listed " + others);
        }));
        cases.add(new TypeCase("display-message, play-sound, transmission", """
                                                                            [{"players": [0], "conditions": [{"type": "always"}],
                                                                              "actions": [{"type": "display-message", "text": "@wave-coming"}, {"type": "play-sound", "sound": "smogfront:abilities/rouse"},
                                                                                          {"type": "transmission", "portrait": "smogfront:warden", "text": "@intro", "duration": 40},
                                                                                          {"type": "set-variable", "variable": "a", "amount": 1}]}]""", test -> {
            test.run(10);

            int early = test.get("a");

            test.run(50);

            String message = test.findEvent(TriggerPresentedEvent.Kind.MESSAGE);
            String sound = test.findEvent(TriggerPresentedEvent.Kind.SOUND);
            String transmission = test.findEvent(TriggerPresentedEvent.Kind.TRANSMISSION);

            return createVerdict(message != null && sound != null && transmission != null && early == 0 && test.get("a") == 1,
                                 "message " + message + ", sound " + sound + ", transmission " + transmission + ", a at 10 " + early + ", at 60 " +
                                 test.get("a"));
        }));
        cases.add(new TypeCase("objectives, leaderboard, hide-leaderboard", """
                                                                            [{"players": [0], "conditions": [{"type": "always"}],
                                                                              "actions": [{"type": "objectives", "text": "@objectives"},
                                                                                          {"type": "leaderboard", "title": "@kills", "source": "variable", "variable": "lives", "goal": 20}]},
                                                                             {"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 20}],
                                                                              "actions": [{"type": "objectives"}, {"type": "hide-leaderboard"}]}]""", test -> {
            test.run(5);

            TriggerPresentation presentation = test.getPresentation();
            LeaderboardAction leaderboard = presentation.getLeaderboard();
            boolean objectives = presentation.getObjectives(test.getPlayer(0)) != null;
            int value = leaderboard == null ? -1 : leaderboard.getValue(test.game, test.getPlayer(0));

            test.run(25);

            boolean cleared = presentation.getObjectives(test.getPlayer(0)) == null && presentation.getLeaderboard() == null;

            return createVerdict(objectives && value == 10 && cleared, "objectives " + objectives + ", leaderboard value " + value + ", cleared " +
                                                                       cleared + ", events " + test.describeEvents());
        }));
        cases.add(new TypeCase("computer", """
                                           [{"players": [0], "conditions": [{"type": "always"}], "actions": [{"type": "computer", "player": 1, "state": "on"}]},
                                            {"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 10}], "actions": [{"type": "computer", "player": 1}]},
                                            {"players": [0], "conditions": [{"type": "elapsed-ticks", "amount": 20}],
                                             "actions": [{"type": "computer", "player": 1, "state": "off"}]}]""", test -> {
            ComputerController controller = test.game.getSystem(ComputerPlayerSystem.KEY).findController(test.getPlayer(1));

            if (!(controller instanceof MapComputerController mapController)) {
                return "FAIL controller " + controller;
            }

            boolean start = mapController.isOn();

            test.run(5);

            boolean on = mapController.isOn();

            test.run(25);

            return createVerdict(!start && on && !mapController.isOn(), "at start " + start + ", at 5 " + on + ", at 30 " + mapController.isOn());
        }));
        cases.add(new TypeCase("pause-game", """
                                             [{"players": [0], "conditions": [{"type": "always"}], "actions": [{"type": "pause-game"}]}]""", test -> {
            test.run(5);

            return createVerdict(test.game.getClock().isPaused(), "paused " + test.game.getClock().isPaused());
        }));
        cases.add(new TypeCase("pause-game, resume-game", """
                                                          [{"players": [0], "conditions": [{"type": "always"}], "actions": [{"type": "pause-game"}, {"type": "resume-game"}]}]""", test -> {
            test.run(5);

            return createVerdict(!test.game.getClock().isPaused(), "paused " + test.game.getClock().isPaused());
        }));
        cases.add(new TypeCase("set-next-mission, comment", """
                                                            [{"players": [0], "conditions": [{"type": "always"}],
                                                              "actions": [{"type": "comment", "text": "note"}, {"type": "set-next-mission", "mission": "last-vent"},
                                                                          {"type": "set-variable", "variable": "a", "amount": 1}]}]""", test -> {
            test.run(3);

            NextMissionAction next = test.getPresentation().getNextMission();

            return createVerdict(next != null && next.getMission().equals("last-vent") && test.get("a") == 1,
                                 "next " + (next == null ? "none" : next.getMission()) + ", a " + test.get("a"));
        }));
        cases.add(new TypeCase("repeat-trigger", """
                                                 [{"players": [0], "conditions": [{"type": "always"}],
                                                   "actions": [{"type": "set-variable", "variable": "a", "operation": "add", "amount": 1}, {"type": "wait", "amount": 10},
                                                               {"type": "repeat-trigger"}]}]""", test -> {
            test.run(55);

            return createVerdict(test.get("a") >= 4 && test.get("a") <= 6, "runs in 55 ticks " + test.get("a"));
        }));
        cases.add(new TypeCase("set-relation", """
                                               [{"players": [0], "conditions": [{"type": "always"}],
                                                 "actions": [{"type": "set-relation", "player": 0, "otherPlayer": 1, "relation": "ally"}]}]""", test -> {
            test.run(3);

            PlayerRelation relation = test.game.getRelations().getRelation(test.getPlayer(0), test.getPlayer(1));

            return createVerdict(relation == PlayerRelation.ALLY, "relation " + relation);
        }));
        cases.add(this.createOutcomeCase("victory", PlayerOutcome.VICTORY, PlayerOutcome.DEFEAT));
        cases.add(this.createOutcomeCase("defeat", PlayerOutcome.DEFEAT, PlayerOutcome.VICTORY));
        cases.add(this.createOutcomeCase("draw", PlayerOutcome.DRAW, PlayerOutcome.DRAW));
        cases.add(new TypeCase("opponents-defeated", """
                                                     [{"players": [0], "conditions": [{"type": "always"}], "actions": [{"type": "defeat", "player": 1}]},
                                                      {"players": [0], "conditions": [{"type": "opponents-defeated", "player": "current"}],
                                                       "actions": [{"type": "set-variable", "variable": "a", "amount": 1}]}]""", test -> {
            test.run(3);

            return createVerdict(test.get("a") == 1 && test.game.getOutcome().getOutcome(test.getPlayer(0)) == PlayerOutcome.PLAYING,
                                 "a " + test.get("a") + ", person " + test.game.getOutcome().getOutcome(test.getPlayer(0)));
        }));
        cases.add(new TypeCase("players forms", """
                                                [{"players": [0], "conditions": [{"type": "always"}],
                                                  "actions": [{"type": "set-variable", "variable": "tick-sound", "player": "all", "amount": 1},
                                                              {"type": "set-variable", "variable": "tick-sound", "operation": "add",
                                                               "player": {"type": "force", "force": 2}, "amount": 1},
                                                              {"type": "display-message", "player": "enemies", "text": "x"},
                                                              {"type": "display-message", "player": "allies", "text": "y"}]}]""", test -> {
            test.run(3);

            TriggerVariables variables = test.game.getSystem(TriggerVariables.KEY);
            TriggerVariable tickSound = test.findVariable("tick-sound");
            int person = variables.get(test.getPlayer(0), tickSound);
            int smog = variables.get(test.getPlayer(1), tickSound);

            return createVerdict(person == 1 && smog == 2 && test.describeEvents().equals("{MESSAGE=1}"),
                                 "player switch " + person + "/" + smog + ", events " + test.describeEvents());
        }));

        return cases;
    }

    private @NotNull TypeCase createOutcomeCase(@NotNull String name, @NotNull PlayerOutcome person, @NotNull PlayerOutcome smog) {
        return new TypeCase(name, "[{\"players\": [0], \"conditions\": [{\"type\": \"always\"}], \"actions\": [{\"type\": \"" + name + "\"}]}]",
                            test -> {
                                test.run(3);

                                PlayerOutcome personOutcome = test.game.getOutcome().getOutcome(test.getPlayer(0));
                                PlayerOutcome smogOutcome = test.game.getOutcome().getOutcome(test.getPlayer(1));

                                return createVerdict(personOutcome == person && smogOutcome == smog && test.game.getOutcome().isGameOver(),
                                                     "outcomes " + personOutcome + "/" + smogOutcome + ", over " +
                                                     test.game.getOutcome().isGameOver());
                            });
    }

    private @NotNull String describeCore(@NotNull TestGame test, boolean invincible) {
        Unit core = test.findNamedUnit("core");
        CombatSystem combat = test.game.getSystem(CombatSystem.KEY);
        int hitPoints = core == null || !core.isInGame() ? 0 : combat.getHitPoints(core);
        int maximum = core == null || !core.isInGame() ? 0 : combat.getMaximumHitPoints(core);

        return createVerdict(invincible ? hitPoints == maximum && maximum > 0 : hitPoints < maximum || core == null,
                             "core hit points " + hitPoints + " of " + maximum);
    }
}
