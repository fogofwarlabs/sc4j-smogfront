package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.type.MovementLayer;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.combat.ShotRecords;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The situations of the scenario task that show the rules of the smog: how far the smog of a running, a captured and a stopped Stack reaches
 * over time ({@code smog-reach}), how a Purifier and a deployed Scrubber clear it, how the basin smog creeps back and how a sensor Jack thins
 * it ({@code smog-clean}), which units the smog hides from which side ({@code smog-hide}), how long a shot from the smog shows the attacker
 * ({@code smog-reveal}), how a sensor Jack and a Purifier find units in smog ({@code smog-detect}), the sight and the weapon range of the
 * units in smog and in a cleaner's radius ({@code smog-sight}), the share of the ground in smog over a game of two computer players on
 * each melee map ({@code smog-share}), and how the Seren find and fight units in smog ({@link SerenSmogScenarios}, {@code smog-seren}). The other
 * situations play on the middle basin and the Stacks of Ash Basin.
 */
final class SmogScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("smog-reach", "smog-clean", "smog-hide", "smog-reveal", "smog-detect",
                                                                "smog-sight", "smog-share", "smog-seren");

    private static final int CELL = 32;

    private static final int BASIN_X = 1536;
    private static final int BASIN_Y = 1536;
    private static final int EDGE_SEARCH = 20;

    private static final int SECONDS = 20;
    private static final int MINUTE = 60 * SECONDS;
    private static final int REACH_MINUTES = 6;
    private static final int START_TICKS = 2;

    private static final int SHUTDOWN_LIMIT = 2 * MINUTE;
    private static final int WORKER_COUNT = 4;
    private static final int WORKER_GAP = 80;

    private static final int TAP_GAP = 96;

    private static final int CLEAN_SAMPLES = 5;
    private static final int CLEAN_STEP = 20;
    private static final int CREEP_SAMPLES = 8;
    private static final int CREEP_STEP = 15 * SECONDS;
    private static final int COUNT_RADIUS = 9 * CELL;
    private static final int SCRUBBER_OFFSET = 6 * CELL;
    private static final int SCRUBBER_RADIUS = 7 * CELL;

    private static final int FAR_CELLS = 5;
    private static final int MIDDLE_CELLS = 3;
    private static final int NEAR_CELLS = 2;
    private static final int INSIDE_CELLS = 6;
    private static final int ATTACK_INSIDE = 3;
    private static final int ATTACK_OUTSIDE = 1;
    private static final int ATTACK_LIMIT = 10 * SECONDS;
    private static final int RETURN_FIRE_TICKS = 20;
    private static final int HIDE_LIMIT = 10 * SECONDS;

    private static final int PURIFIER_GAP = 304;
    private static final int SENSOR_CELLS = 11;

    private static final int SHARE_MINUTES = 10;
    private static final int SHARE_STEP = 5;
    private static final long SHARE_SEED = 1;
    private static final float PERCENT = 100;

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;
    private final @NotNull SerenSmogScenarios seren;

    /**
     * Creates a {@link SmogScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    SmogScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
        this.seren   = new SerenSmogScenarios(content, maps);
    }


    /**
     * Runs a situation in a game of its own.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param field the field of the game
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        switch (name) {
            case "smog-reach" -> this.runReach(field, lines);
            case "smog-clean" -> this.runClean(field, lines);
            case "smog-hide" -> this.runHide(field, lines);
            case "smog-reveal" -> this.runReveal(field, lines);
            case "smog-detect" -> this.runDetect(field, lines);
            case "smog-sight" -> this.runSight(field, lines);
            case "smog-share" -> this.runShare(field, lines);
            case "smog-seren" -> this.seren.run(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Lets three Stacks run free, captured by a Tap and stopped by Tenders, and reports the reach of their smog once a minute.
     */
    private void runReach(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        DeviceSystem devices = game.getSystem(DeviceSystem.KEY);
        List<Unit> stacks = this.findUnits(game, field.getType("stack"));

        if (stacks.size() < 3) {
            throw Exceptions.newIllegalStateException("The map has {0} Stacks, not 3 or more.", stacks.size());
        }

        Unit free = stacks.get(0);
        Unit captured = stacks.get(1);
        Unit stopped = stacks.get(2);
        Unit tap = field.spawn(field.getFaber(), "tap", captured.getPositionX() + TAP_GAP, captured.getPositionY());

        lines.add("stacks at " + this.describe(free) + " (free), " + this.describe(captured) + " (captured by the tap " +
                  (devices.findHolder(captured) == tap) + "), " + this.describe(stopped) + " (stopped by " + WORKER_COUNT + " tenders)");

        for (int index = 0; index < WORKER_COUNT; index++) {
            Unit worker = field.spawn(field.getSeren(), "tender", stopped.getPositionX() + (index % 2 * 2 - 1) * WORKER_GAP,
                                      stopped.getPositionY() + (index / 2 * 2 - 1) * WORKER_GAP);

            field.order(worker, devices.getShutdownOrder(), OrderTarget.ofUnit(stopped));
        }

        field.run(START_TICKS);

        int stoppedTick = -1;

        for (int minute = 0; minute <= REACH_MINUTES; minute++) {
            lines.add("minute " + minute + ": reach of the free stack " + this.toCells(smog.getReach(free)) + " cells, of the captured stack " +
                      this.toCells(smog.getReach(captured)) + " cells, of the stopped stack " + this.toCells(smog.getReach(stopped)) +
                      " cells (stopped " + devices.isStopped(stopped) + ")");

            for (int tick = 0; tick < MINUTE && minute < REACH_MINUTES; tick++) {
                field.run(1);

                if (stoppedTick < 0 && devices.isStopped(stopped)) {
                    stoppedTick = field.getTick();
                }
            }
        }

        lines.add("the stopped stack stopped at tick " + stoppedTick + " (limit " + SHUTDOWN_LIMIT + ")");
    }

    /**
     * Puts a Purifier in the middle of a smog basin and reports the cells in smog around it over the next seconds, then removes it and reports
     * how the basin smog creeps back; then deploys a Scrubber beside a Stack and reports the smog around the Scrubber; then puts a sensor Jack
     * in the middle of the basin and reports how it thins the smog.
     */
    private void runClean(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        SmogSystem smog = game.getSystem(SmogSystem.KEY);

        field.run(START_TICKS);

        lines.add("basin cells in smog within 9 cells of the middle before the purifier " + this.countSmog(game, BASIN_X, BASIN_Y, COUNT_RADIUS) +
                  ", density in the middle " + smog.findDensity(BASIN_X, BASIN_Y));

        Unit purifier = field.spawn(field.getSeren(), "purifier", BASIN_X, BASIN_Y);

        for (int sample = 1; sample <= CLEAN_SAMPLES; sample++) {
            field.run(CLEAN_STEP);
            lines.add("purifier " + sample * CLEAN_STEP + " ticks: cells in smog within 9 cells " +
                      this.countSmog(game, BASIN_X, BASIN_Y, COUNT_RADIUS) + ", density in the middle " + smog.findDensity(BASIN_X, BASIN_Y));
        }

        game.getUnitLifecycle().remove(purifier, RemovalCause.REMOVED);

        for (int sample = 1; sample <= CREEP_SAMPLES; sample++) {
            field.run(CREEP_STEP);
            lines.add("purifier gone " + sample * CREEP_STEP / SECONDS + " s: cells in smog within 9 cells " +
                      this.countSmog(game, BASIN_X, BASIN_Y, COUNT_RADIUS) + ", density in the middle " + smog.findDensity(BASIN_X, BASIN_Y));
        }

        Unit stack = this.findUnits(game, field.getType("stack")).get(0);
        int scrubberX = stack.getPositionX() + SCRUBBER_OFFSET;
        int scrubberY = stack.getPositionY();

        lines.add("stack smog within 7 cells of the scrubber's place before it " + this.countSmog(game, scrubberX, scrubberY, SCRUBBER_RADIUS) +
                  " (stack reach " + this.toCells(smog.getReach(stack)) + " cells)");

        field.spawn(field.getSeren(), "scrubber-deployed", scrubberX, scrubberY);

        for (int sample = 1; sample <= CLEAN_SAMPLES; sample++) {
            field.run(CLEAN_STEP);
            lines.add("scrubber " + sample * CLEAN_STEP + " ticks: stack smog within 7 cells " +
                      this.countSmog(game, scrubberX, scrubberY, SCRUBBER_RADIUS));
        }

        field.run(2 * MINUTE);
        lines.add("scrubber 2 min later: stack smog within 7 cells " + this.countSmog(game, scrubberX, scrubberY, SCRUBBER_RADIUS) +
                  " (stack reach " + this.toCells(smog.getReach(stack)) + " cells)");

        lines.add("basin before the sensor jack: cells in smog within 9 cells " + this.countSmog(game, BASIN_X, BASIN_Y, COUNT_RADIUS) +
                  ", density in the middle " + smog.findDensity(BASIN_X, BASIN_Y));
        field.spawn(field.getFaber(), "jack-sensor", BASIN_X, BASIN_Y);

        for (int sample = 1; sample <= CLEAN_SAMPLES; sample++) {
            field.run(CLEAN_STEP);
            lines.add("sensor jack " + sample * CLEAN_STEP + " ticks: cells in smog within 9 cells " +
                      this.countSmog(game, BASIN_X, BASIN_Y, COUNT_RADIUS) + ", density in the middle " + smog.findDensity(BASIN_X, BASIN_Y));
        }
    }

    /**
     * Puts a Faber Jack in the smog near the edge of a basin and Seren Wardens outside it 5, 3 and 2 cells away, then a Seren Warden in the
     * smog beside a Faber Jack, and reports who sees whom and the gap between the bounds of the near Wardens and the Jack.
     */
    private void runHide(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        Player seren = field.getSeren();
        Player faber = field.getFaber();

        field.run(START_TICKS);

        int edge = this.findEdge(game);
        Unit jack = field.spawn(faber, "jack", edge - ATTACK_INSIDE * CELL, BASIN_Y);
        Unit farWarden = field.spawn(seren, "warden", jack.getPositionX() + FAR_CELLS * CELL, BASIN_Y);

        field.run(START_TICKS);

        lines.add("smog edge " + this.toCells(edge - BASIN_X) + " cells east of the basin middle; jack in smog " + this.isSmog(game, jack) +
                  ", warden at 5 cells in smog " + this.isSmog(game, farWarden));
        lines.add("warden at 5 cells outside the smog: sees the jack's place " +
                  visibility.isVisible(seren, jack.getPositionX(), jack.getPositionY()) + ", sees the jack " + visibility.isUnitVisible(seren, jack));

        Unit middleWarden = field.spawn(seren, "warden", jack.getPositionX() + MIDDLE_CELLS * CELL, BASIN_Y - CELL);

        field.run(START_TICKS);
        lines.add("warden at 3 cells: sees the jack " + visibility.isUnitVisible(seren, jack) + " (gap " +
                  game.getUnitBounds().getGap(middleWarden, jack) + ")");

        game.getUnitLifecycle().remove(middleWarden, RemovalCause.REMOVED);

        Unit nearWarden = field.spawn(seren, "warden", jack.getPositionX() + NEAR_CELLS * CELL, BASIN_Y - CELL);

        field.run(START_TICKS);
        lines.add("warden at 2 cells: sees the jack " + visibility.isUnitVisible(seren, jack) + " (gap " +
                  game.getUnitBounds().getGap(nearWarden, jack) + ")");

        game.getUnitLifecycle().remove(farWarden, RemovalCause.REMOVED);
        game.getUnitLifecycle().remove(nearWarden, RemovalCause.REMOVED);

        Unit innerJack = field.spawn(faber, "jack", BASIN_X - INSIDE_CELLS * CELL, BASIN_Y + CELL);
        Unit innerWarden = field.spawn(seren, "warden", BASIN_X, BASIN_Y + CELL);

        field.run(START_TICKS);
        lines.add("jack and warden 6 cells apart in one cloud: jack sight " + visibility.getSightRange(innerJack) + ", sees the warden " +
                  visibility.isUnitVisible(faber, innerWarden) + "; warden sight " + visibility.getSightRange(innerWarden) + ", sees the jack " +
                  visibility.isUnitVisible(seren, innerJack));
    }

    /**
     * Lets a Faber Jack in the smog fire at a Seren Warden outside it and reports when the Jack shows, whether the Warden fires back, and how
     * long after its last shot the Jack hides again.
     */
    private void runReveal(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        ShotRecords records = game.getSystem(ShotRecords.KEY);
        Player seren = field.getSeren();

        field.run(START_TICKS);

        int edge = this.findEdge(game);
        Unit jack = field.spawn(field.getFaber(), "jack", edge - ATTACK_INSIDE * CELL, BASIN_Y);
        Unit warden = field.spawn(seren, "warden", edge + ATTACK_OUTSIDE * CELL, BASIN_Y);

        field.run(START_TICKS);
        lines.add("before the attack: the warden detects the jack " + visibility.isDetected(seren, jack) + ", gap " +
                  game.getUnitBounds().getGap(jack, warden));

        field.order(jack, this.content.getOrders().getType(StandardOrder.ATTACK), OrderTarget.ofUnit(warden));

        int ticks = 0;

        while (ticks < ATTACK_LIMIT && records.getShotCount(jack) == 0) {
            field.run(1);
            ticks++;
        }

        lines.add("the jack fired after " + ticks + " ticks; the warden detects the jack " + visibility.isDetected(seren, jack) + ", sees it " +
                  visibility.isUnitVisible(seren, jack));

        int lastShotTick = field.getTick();
        int shotCount = records.getShotCount(jack);

        for (int tick = 0; tick < RETURN_FIRE_TICKS; tick++) {
            field.run(1);

            if (records.getShotCount(jack) != shotCount) {
                shotCount    = records.getShotCount(jack);
                lastShotTick = field.getTick();
            }
        }

        lines.add("the warden fired back " + records.getShotCount(warden) + " shots within " + RETURN_FIRE_TICKS + " ticks");

        game.getUnitLifecycle().remove(warden, RemovalCause.REMOVED);

        int hiddenTick = -1;

        for (int tick = 0; tick < HIDE_LIMIT && hiddenTick < 0; tick++) {
            field.run(1);

            if (!visibility.isDetected(seren, jack)) {
                hiddenTick = field.getTick();
            }
        }

        lines.add("the jack's last shot at tick " + lastShotTick + ", hidden again at tick " + hiddenTick + ": shown " + (hiddenTick - lastShotTick) +
                  " ticks after its last shot");
    }

    /**
     * Puts a Seren Warden in the smog and a Faber Jack and a sensor Jack outside it at 11 cells, then a Faber Jack in the smog and a Seren
     * Purifier and a Warden 9.5 cells from it, and reports which of them find the unit in the smog.
     */
    private void runDetect(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        Player seren = field.getSeren();
        Player faber = field.getFaber();

        field.run(START_TICKS);

        int edge = this.findEdge(game);
        int observerX = edge + CELL;
        Unit warden = field.spawn(seren, "warden", observerX - SENSOR_CELLS * CELL, BASIN_Y);
        Unit jack = field.spawn(faber, "jack", observerX, BASIN_Y);

        field.run(START_TICKS);
        lines.add("warden in smog " + this.isSmog(game, warden) + ", jack outside " + !this.isSmog(game, jack) +
                  " at 11 cells: the jack sees the warden " + visibility.isUnitVisible(faber, warden));

        game.getUnitLifecycle().remove(jack, RemovalCause.REMOVED);

        Unit sensor = field.spawn(faber, "jack-sensor", observerX, BASIN_Y);

        field.run(START_TICKS);
        lines.add("sensor jack at the same place: sight " + visibility.getSightRange(sensor) + ", sees the warden " +
                  visibility.isUnitVisible(faber, warden));

        game.getUnitLifecycle().remove(sensor, RemovalCause.REMOVED);
        game.getUnitLifecycle().remove(warden, RemovalCause.REMOVED);

        Unit hidden = field.spawn(faber, "jack", BASIN_X, BASIN_Y);
        Unit watcher = field.spawn(seren, "warden", BASIN_X - PURIFIER_GAP, BASIN_Y + CELL);

        field.run(START_TICKS);
        lines.add("jack in smog " + this.isSmog(game, hidden) + ", warden 9.5 cells away: sees the jack " + visibility.isUnitVisible(seren, hidden));

        game.getUnitLifecycle().remove(watcher, RemovalCause.REMOVED);

        Unit purifier = field.spawn(seren, "purifier", BASIN_X + PURIFIER_GAP, BASIN_Y);

        field.run(3 * CLEAN_STEP);
        lines.add("purifier 9.5 cells away: sight " + visibility.getSightRange(purifier) + ", jack still in smog " + this.isSmog(game, hidden) +
                  ", sees the jack " + visibility.isUnitVisible(seren, hidden));
    }

    /**
     * Reports the sight of a Seren Warden and a Faber Jack outside and inside the smog, and the sight and the weapon range of a Warden in the
     * radius of a Purifier and of a deployed Scrubber.
     */
    private void runSight(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        Player seren = field.getSeren();

        field.run(START_TICKS);

        int edge = this.findEdge(game);
        Unit outerWarden = field.spawn(seren, "warden", edge + 2 * CELL, BASIN_Y);
        Unit innerWarden = field.spawn(seren, "warden", BASIN_X, BASIN_Y - 2 * CELL);
        Unit innerJack = field.spawn(field.getFaber(), "jack", BASIN_X, BASIN_Y + 2 * CELL);

        field.run(START_TICKS);
        lines.add("warden in smog " + this.isSmog(game, outerWarden) + ": sight " + visibility.getSightRange(outerWarden) + "; warden in smog " +
                  this.isSmog(game, innerWarden) + ": sight " + visibility.getSightRange(innerWarden) + "; jack in smog " +
                  this.isSmog(game, innerJack) + ": sight " + visibility.getSightRange(innerJack));

        Unit purifier = field.spawn(seren, "purifier", outerWarden.getPositionX() + 3 * CELL, outerWarden.getPositionY());

        field.run(3 * CLEAN_STEP);
        lines.add("warden in the purifier's radius: sight " + visibility.getSightRange(outerWarden) + ", weapon range bonus " +
                  smog.getWeaponRange(outerWarden, 0) + "; the purifier's own sight " + visibility.getSightRange(purifier));

        game.getUnitLifecycle().remove(purifier, RemovalCause.REMOVED);

        Unit stack = this.findUnits(game, field.getType("stack")).get(0);
        Unit scrubbed = field.spawn(seren, "warden", stack.getPositionX() + SCRUBBER_OFFSET, stack.getPositionY() + CELL);

        field.run(START_TICKS);
        lines.add("warden in stack smog " + this.isSmog(game, scrubbed) + ": sight " + visibility.getSightRange(scrubbed));

        field.spawn(seren, "scrubber-deployed", scrubbed.getPositionX(), scrubbed.getPositionY() - CELL);
        field.run(3 * CLEAN_STEP);
        lines.add("warden beside a deployed scrubber: in smog " + this.isSmog(game, scrubbed) + ", sight " + visibility.getSightRange(scrubbed) +
                  ", weapon range bonus " + smog.getWeaponRange(scrubbed, 0));
    }

    /**
     * Plays a game of two computer players, Seren and Faber, on each melee map and reports the share of the ground in smog at the start and every
     * {@value #SHARE_STEP} minutes up to {@value #SHARE_MINUTES} minutes.
     */
    private void runShare(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        SmogfrontGames games = new SmogfrontGames(field.getGame().getDefinition(), this.content, this.maps);

        for (MapReference map : this.maps.getReferences(false)) {
            Game game = games.createGame(games.createComputerSetup(map, SHARE_SEED));
            Simulation simulation = new Simulation(game);
            StringBuilder line = new StringBuilder(map.getName()).append(':');

            for (int minute = 0; minute <= SHARE_MINUTES; minute += SHARE_STEP) {
                int ticks = minute == 0 ? START_TICKS : SHARE_STEP * MINUTE;

                for (int tick = 0; tick < ticks; tick++) {
                    simulation.tick();
                }

                line.append(" minute ").append(minute).append(' ').append(this.findShare(game)).append('%');
            }

            lines.add(line.toString());
        }
    }

    /**
     * Finds the share of the cells whose centre the ground passes that are in smog.
     *
     * @return the share in percent, with one decimal
     */
    private @NotNull String findShare(@NotNull Game game) {
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        GameTerrain terrain = game.findTerrain();
        int ground = 0;
        int smogged = 0;

        if (terrain == null) {
            return "0";
        }

        GridTopology tiles = terrain.getTileGrid();
        GridTopology walkCells = terrain.getWalkGrid();

        for (int row = 0; row < tiles.getRowCount(); row++) {
            for (int column = 0; column < tiles.getColumnCount(); column++) {
                int x = tiles.getCenterX(column, row);
                int y = tiles.getCenterY(column, row);

                if (terrain.isPassable(MovementLayer.GROUND, walkCells.findColumn(x, y), walkCells.findRow(x, y))) {
                    ground++;

                    if (smog.isSmogCell(column, row)) {
                        smogged++;
                    }
                }
            }
        }

        return String.format("%.1f", ground > 0 ? smogged * PERCENT / ground : 0);
    }

    /**
     * Finds the world x of the centre of the first cell east of the basin middle, on its row, that is not in smog.
     */
    private int findEdge(@NotNull Game game) {
        SmogSystem smog = game.getSystem(SmogSystem.KEY);

        for (int cells = 0; cells < EDGE_SEARCH; cells++) {
            if (!smog.isSmog(BASIN_X + cells * CELL, BASIN_Y)) {
                return BASIN_X + cells * CELL;
            }
        }

        throw Exceptions.newIllegalStateException("The smog of the middle basin reaches beyond {0} cells.", EDGE_SEARCH);
    }

    /**
     * Collects the units of a type in the game, in pool order.
     */
    private @NotNull List<@NotNull Unit> findUnits(@NotNull Game game, @NotNull UnitType type) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        List<Unit> units = new ArrayList<>();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findType() == type) {
                units.add(unit);
            }
        }

        return units;
    }

    /**
     * Counts the cells in smog whose centre lies within a distance of a point.
     */
    private int countSmog(@NotNull Game game, int x, int y, int distance) {
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        GameTerrain terrain = game.findTerrain();
        GridTopology tiles = terrain != null ? terrain.getTileGrid() : null;
        int count = 0;

        if (tiles == null) {
            return 0;
        }

        for (int row = 0; row < tiles.getRowCount(); row++) {
            for (int column = 0; column < tiles.getColumnCount(); column++) {
                long horizontal = tiles.getCenterX(column, row) - x;
                long vertical = tiles.getCenterY(column, row) - y;

                if (horizontal * horizontal + vertical * vertical <= (long) distance * distance && smog.isSmogCell(column, row)) {
                    count++;
                }
            }
        }

        return count;
    }

    private boolean isSmog(@NotNull Game game, @NotNull Unit unit) {
        return game.getSystem(SmogSystem.KEY).isSmog(unit.getPositionX(), unit.getPositionY());
    }

    private @NotNull String toCells(int distance) {
        return String.valueOf((float) distance / CELL);
    }

    private @NotNull String describe(@Nullable Unit unit) {
        return unit != null ? unit.getPositionX() / CELL + "," + unit.getPositionY() / CELL : "none";
    }
}
