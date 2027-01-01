package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.file.GameFileFormat;
import org.fogofwarlabs.sc4j.engine.file.GameFileStart;
import org.fogofwarlabs.sc4j.engine.file.GameRecording;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.map.MapCatalog;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.combat.ShotRecords;
import org.fogofwarlabs.sc4j.smogfront.combat.SmogfrontCombatSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.rules.TeamOutcomeUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.*;

/**
 * The situations of the scenario task that show team games, on the map of two teams of two: the relations and the shared vision of allies,
 * allies that do not take each other on ({@code team-allies}), the victory of a team once both enemies are defeated, also for an ally that
 * fell before and is knocked out ({@code team-victory}, {@link TeamOutcomeUtils}), and a game of four computer players in two teams with the
 * hits of allies on allies, the structures in an ally's start area and the outcome ({@link #GAME}), which the task records to a replay file
 * when asked.
 * <p>
 * The setups seat slots 0 and 1 in one team and slots 2 and 3 in the other, Seren on the even slots and Faber on the odd ones.
 */
final class TeamScenarios {
    /**
     * The name of the situation of the game of computer players.
     */
    static final @NotNull String GAME = "team-game";
    /**
     * The names of the situations that run on a field of their own, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("team-allies", "team-victory");

    private static final @NotNull String MAP_NAME = "Bitterfen";

    private static final int SLOT_COUNT = 4;
    private static final int TEAM_SIZE = 2;

    private static final int CELL = 32;
    private static final int SECOND = 20;
    private static final int MINUTE = 60 * SECOND;

    private static final int ALLY_X = 40 * CELL;
    private static final int ALLY_Y = 26 * CELL;
    private static final int SCOUT_X = 40 * CELL;
    private static final int SCOUT_Y = 100 * CELL;
    private static final int UNIT_GAP = 48;

    private static final int SETTLE_TICKS = 20;
    private static final int WATCH_TICKS = 100;
    private static final int OUTCOME_TICKS = 40;

    private static final int GAME_TICKS = 12 * MINUTE;
    private static final int HIT_WINDOW = 10;
    private static final int AREA_INTERVAL = 200;
    private static final int START_AREA = 16 * CELL;
    private static final int CHECKPOINT_INTERVAL = 100;

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link TeamScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    TeamScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
    }


    /**
     * Runs a situation in a game of its own.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param games the games of the run's game definition
     * @param seed  the seed of the game's random generator
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        switch (name) {
            case "team-allies" -> this.runAllies(new ScenarioField(games, this.content, this.createSetup(games, ControllerKind.HUMAN, seed)), lines);
            case "team-victory" -> this.runVictory(games, seed, lines);
            default -> throw Exceptions.newIllegalArgumentException("No team situation is named {0}.", name);
        }
    }

    /**
     * Creates the setup of a game of two teams of two on the map of two teams: slots 0 and 1 in one team, slots 2 and 3 in the other, Seren on
     * the even slots and Faber on the odd ones, each slot controlled as given.
     */
    private @NotNull GameSetup createSetup(@NotNull SmogfrontGames games, @NotNull ControllerKind controller, long seed) {
        List<PlayerSlot> players = new ArrayList<>();

        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            Faction faction = slot % TEAM_SIZE == 0 ? this.content.getSeren() : this.content.getFaber();

            players.add(new PlayerSlot(slot, controller, Team.of(slot / TEAM_SIZE), slot, faction));
        }

        return games.createRoomSetup(this.findMap(), players, seed);
    }

    private @NotNull MapReference findMap() {
        MapCatalog catalog = this.maps.getCatalog();

        for (MapReference reference : catalog.getReferences()) {
            if (catalog.require(reference).getName().equals(MAP_NAME)) {
                return reference;
            }
        }

        throw Exceptions.newIllegalStateException("The game has no map {0}.", MAP_NAME);
    }

    /**
     * Reports the relations and the shared vision of the four players, whether an own Warden takes an allied Runt beside it on and the shots
     * of both, then puts a Runt of the ally far from the person's units and reports what the person and an enemy see of it.
     */
    private void runAllies(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        PlayerRelations relations = game.getRelations();
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(game);
        ShotRecords records = game.getSystem(ShotRecords.KEY);
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);

        Player person = game.getPlayer(0);
        Player ally = game.getPlayer(1);
        Player enemy = game.getPlayer(2);
        Player otherEnemy = game.getPlayer(3);

        lines.add("relations: 0 and 1 allies " + relations.isAlly(person, ally) + "/" + relations.isAlly(ally, person) + ", 2 and 3 allies " +
                  relations.isAlly(enemy, otherEnemy) + ", 0 and 2 enemies " + relations.isEnemy(person, enemy) + ", 1 and 3 enemies " +
                  relations.isEnemy(ally, otherEnemy) + "; vision shared 1 to 0 " + relations.sharesVision(ally, person) + ", 0 to 2 " +
                  relations.sharesVision(person, enemy));

        Unit runt = field.spawn(ally, "runt", ALLY_X, ALLY_Y);
        Unit warden = field.spawn(person, "warden", ALLY_X + UNIT_GAP, ALLY_Y);

        field.run(WATCH_TICKS);

        lines.add("a warden beside an allied runt for " + WATCH_TICKS + " ticks: takes it on " + combat.canAcquire(warden, runt) +
                  ", the runt takes the warden on " + combat.canAcquire(runt, warden) + ", shots " + records.getShotCount(warden) + " and " +
                  records.getShotCount(runt));

        boolean seenBefore = visibility.isVisible(person, SCOUT_X, SCOUT_Y);
        Unit scout = field.spawn(ally, "runt", SCOUT_X, SCOUT_Y);

        field.run(SETTLE_TICKS);

        lines.add("the ground at " + SCOUT_X + "," + SCOUT_Y + " seen by the person before an allied runt stands there " + seenBefore + ", after " +
                  visibility.isVisible(person, SCOUT_X, SCOUT_Y) + "; the runt seen by the person " + visibility.isUnitVisible(person, scout) +
                  ", by the enemy of slot 2 " + visibility.isUnitVisible(enemy, scout));
    }

    /**
     * Destroys both players of the second team and reports every outcome; then, in a new game, destroys the ally of the person first and both
     * enemies after, and reports the outcomes after each step.
     */
    private void runVictory(@NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        ScenarioField field = new ScenarioField(games, this.content, this.createSetup(games, ControllerKind.HUMAN, seed));
        Game game = field.getGame();

        field.run(SETTLE_TICKS);
        field.destroyAll(game.getPlayer(2));
        field.destroyAll(game.getPlayer(3));
        field.run(OUTCOME_TICKS);

        lines.add("both enemies destroyed: " + this.describeOutcomes(game) + ", game over " + game.getOutcome().isGameOver());

        ScenarioField second = new ScenarioField(games, this.content, this.createSetup(games, ControllerKind.HUMAN, seed));
        Game secondGame = second.getGame();

        second.run(SETTLE_TICKS);
        second.destroyAll(secondGame.getPlayer(1));
        second.run(OUTCOME_TICKS);

        lines.add("the ally destroyed first: " + this.describeOutcomes(secondGame) + ", game over " + secondGame.getOutcome().isGameOver());

        second.destroyAll(secondGame.getPlayer(2));
        second.destroyAll(secondGame.getPlayer(3));
        second.run(OUTCOME_TICKS);

        lines.add("then both enemies destroyed: " + this.describeOutcomes(secondGame) + ", game over " + secondGame.getOutcome().isGameOver());
    }

    private @NotNull String describeOutcomes(@NotNull Game game) {
        StringBuilder text = new StringBuilder();

        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            Player player = game.getPlayer(slot);

            text.append(slot == 0 ? "" : ", ").append(slot).append(' ').append(game.getOutcome().getOutcome(player)).append(" (team ")
                .append(TeamOutcomeUtils.findTeamOutcome(game, player)).append(TeamOutcomeUtils.isKnockedOut(game, player) ? ", knocked out)" : ")");
        }

        return text.toString();
    }

    /**
     * Plays a game of four computer players in two teams for {@value #GAME_TICKS} ticks or until it ends, and reports the hits of a unit on a
     * unit of an ally, the structures and building vehicles each player had within {@value #START_AREA} world units of an ally's start
     * location, the outcome and the state hash at the end. The game is recorded to the file if one is given.
     *
     * @param run   the run of the mod, with its replay formats
     * @param games the games of the run's game definition
     * @param seed  the seed of the game's random generator
     * @param file  the file the replay is written to, or {@code null} to record nothing
     * @param lines receives the lines of the report
     * @throws ModException if the mod records no replays or the file cannot be written
     */
    void runGame(@NotNull ModRun run, @NotNull SmogfrontGames games, long seed, @Nullable LocalFile file, @NotNull List<@NotNull String> lines) throws ModException {
        Game game = games.createGame(this.createSetup(games, ControllerKind.COMPUTER, seed));
        Simulation simulation = new Simulation(game);
        GameRecording recording = file == null ? null : this.createRecording(run, game);

        ShotRecords records = game.getSystem(ShotRecords.KEY);
        PlayerRelations relations = game.getRelations();

        Map<String, Integer> allyAreas = new TreeMap<>();
        int allyHits = 0;

        simulation.setRecorder(recording);

        while (!game.getOutcome().isGameOver() && simulation.getTick() < GAME_TICKS) {
            simulation.tick();

            if (simulation.getTick() % HIT_WINDOW == 0) {
                allyHits += this.countAllyHits(game, records, relations);
            }

            if (simulation.getTick() % AREA_INTERVAL == 0) {
                this.noteAllyAreaStructures(game, relations, allyAreas);
            }
        }

        if (file != null && recording != null) {
            try {
                file.write(recording.write());
            } catch (IOException exception) {
                throw ModException.create(exception, "The replay cannot be written: {0}", exception.getMessage());
            }
        }

        lines.add("ticks " + game.getClock().getTick() + ", game over " + game.getOutcome().isGameOver() + ", outcomes " +
                  this.describeOutcomes(game));
        lines.add("hits of a unit on an allied unit " + allyHits + "; structures in an ally's start area (player and type: most at once) " +
                  allyAreas);
        lines.add("end hash " + Long.toHexString(game.computeSharedStateHash()) + (file != null ? ", recorded to " + file : ""));
    }

    /**
     * Counts the units hit by a unit of an ally of their owner within the last {@value #HIT_WINDOW} ticks.
     */
    private int countAllyHits(@NotNull Game game, @NotNull ShotRecords records, @NotNull PlayerRelations relations) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        int hits = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            Unit attacker = unit.isInGame() ? records.findAttacker(unit, HIT_WINDOW - 1) : null;
            Player owner = unit.findOwner();
            Player attackerOwner = attacker != null ? attacker.findOwner() : null;

            if (owner != null && attackerOwner != null && owner != attackerOwner && relations.isAlly(attackerOwner, owner)) {
                hits++;
            }
        }

        return hits;
    }

    /**
     * Notes for each player and type the most structures and building vehicles it has at once within {@value #START_AREA} world units of the
     * start location of an ally.
     */
    private void noteAllyAreaStructures(@NotNull Game game, @NotNull PlayerRelations relations,
                                        @NotNull Map<@NotNull String, @NotNull Integer> notes) {
        MapModel map = game.findMap();
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        Map<String, Integer> counts = new TreeMap<>();

        if (map == null) {
            return;
        }

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            Player owner = unit.findOwner();
            Set<UnitTag> tags = this.content.findValue(unit.findType(), UnitProperties.TAGS);

            if (!unit.isInGame() || owner == null || tags == null || !tags.contains(this.content.getBaseTag())) {
                continue;
            }

            for (Player other : game.getPlayers()) {
                PlayerSlot slot = game.findSlot(other);
                StartLocation start = slot != null ? map.findStartLocation(slot.getSlotIndex()) : null;

                if (other != owner && start != null && relations.isAlly(owner, other) && this.isNear(unit, start)) {
                    counts.merge(owner.getIndex() + " " + unit.findType().getId().getName(), 1, Integer::sum);
                }
            }
        }

        for (Map.Entry<String, Integer> count : counts.entrySet()) {
            notes.merge(count.getKey(), count.getValue(), Math::max);
        }
    }

    private boolean isNear(@NotNull Unit unit, @NotNull StartLocation start) {
        long x = unit.getPositionX() - start.getX();
        long y = unit.getPositionY() - start.getY();

        return x * x + y * y <= (long) START_AREA * START_AREA;
    }

    private @NotNull GameRecording createRecording(@NotNull ModRun run, @NotNull Game game) throws ModException {
        GameFileFormat<?> format = run.getReplays().findWritingFormat();
        GameRecording recording = format == null ? null : format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL);

        if (recording == null) {
            throw ModException.create("The mod records no replays.");
        }

        return recording;
    }
}
