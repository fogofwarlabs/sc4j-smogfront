package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.engine.ability.AbilityCastEvent;
import org.fogofwarlabs.sc4j.engine.ability.AbilitySystem;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.cargo.CargoSystem;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.PlayerProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.UnitLifecycleState;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.event.Delivery;
import org.fogofwarlabs.sc4j.engine.event.StandardPresentationEventBus;
import org.fogofwarlabs.sc4j.engine.file.GameFileFormat;
import org.fogofwarlabs.sc4j.engine.file.GameFileStart;
import org.fogofwarlabs.sc4j.engine.file.GameRecording;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.ControlStatus;
import org.fogofwarlabs.sc4j.smogfront.ability.MinuteEnergySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontStatuses;
import org.fogofwarlabs.sc4j.smogfront.air.AirProperties;
import org.fogofwarlabs.sc4j.smogfront.air.FlightSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The situations of the scenario task that show the rules of tier 3: the tech requirements refused before and allowed after
 * ({@code tier3-tech}), air movement over a wall, a building and standing units, and air units in smog ({@code tier3-air}), which units hit
 * air units and fights of air units ({@code tier3-anti-air}), the energy and abilities of the Proctor ({@code tier3-proctor}) and of the
 * Rigger ({@code tier3-rigger}), and the Skyhook carrying units and lifting a wreck ({@code tier3-skyhook}). The situations play on the
 * first map, in the open field near its middle.
 */
final class Tier3Scenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("tier3-tech", "tier3-air", "tier3-anti-air", "tier3-proctor", "tier3-rigger",
                                                                "tier3-skyhook");
    /**
     * The name of the situation that plays a tier 3 game through commands and can record it.
     */
    static final @NotNull String REPLAY = "tier3-replay";

    private static final int CELL = 32;
    private static final int SECOND = 20;
    private static final int MINUTE = 60 * SECOND;

    private static final int OPEN_X = 1000;
    private static final int OPEN_Y = 1100;
    private static final int FIGHT_Y = OPEN_Y - 8 * CELL;

    private static final int BASIN_X = 1536;
    private static final int BASIN_Y = 1536;
    private static final int EDGE_SEARCH = 20;

    private static final int RICH = 10000;
    private static final int PERCENT = 100;

    private static final int BULWARK_DAMAGE = 150;
    private static final int PASSENGER_ENERGY = 100;
    private static final int PASSENGER_SLOW = 50;

    private static final int CAST_LIMIT = 10 * SECOND;
    private static final int MOVE_LIMIT = 2 * MINUTE;
    private static final int FIGHT_LIMIT = 2 * MINUTE;
    private static final int MEASURE_TICKS = 2 * SECOND;
    private static final int REST_TICKS = 10;
    private static final int CLIMB_STEP = 10;
    private static final int FALL_STEP = 5;

    private static final int REPLAY_TICKS = 12 * MINUTE;
    private static final int CHECKPOINT_INTERVAL = 100;

    private final @NotNull SmogfrontContent content;

    /**
     * Creates a {@link Tier3Scenarios} instance.
     *
     * @param content the game's content
     */
    Tier3Scenarios(@NotNull SmogfrontContent content) {
        this.content = content;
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
        this.setRich(field, field.getSeren());
        this.setRich(field, field.getFaber());

        switch (name) {
            case "tier3-tech" -> this.runTech(field, lines);
            case "tier3-air" -> this.runAir(field, lines);
            case "tier3-anti-air" -> this.runAntiAir(field, lines);
            case "tier3-proctor" -> this.runProctor(field, lines);
            case "tier3-rigger" -> this.runRigger(field, lines);
            case "tier3-skyhook" -> this.runSkyhook(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No tier 3 situation is named {0}.", name);
        }
    }

    /**
     * Plays a game of a Seren computer player against a Faber one, with {@link Tier3ReplayScript} giving the tier 3 commands of both sides, for
     * {@value #REPLAY_TICKS} ticks or until it ends, and reports what Faber had in the air, carried and cast, what the script did, the units
     * of both sides at the end and the state hash at the end. The game is recorded to the file if one is given.
     *
     * @param run   the run of the mod, with its replay formats
     * @param games the games of the run's game definition
     * @param map   the map of the game
     * @param seed  the seed of the game's random generator
     * @param file  the file the replay is written to, or {@code null} to record nothing
     * @param lines receives the lines of the report
     * @throws ModException if the mod records no replays or the file cannot be written
     */
    void runReplay(@NotNull ModRun run, @NotNull SmogfrontGames games, @NotNull MapReference map, long seed, @Nullable LocalFile file,
                   @NotNull List<@NotNull String> lines) throws ModException {
        List<PlayerSlot> players = List.of(new PlayerSlot(SmogfrontGames.PERSON_SLOT, ControllerKind.COMPUTER, Team.NONE,
                                                          SmogfrontGames.PERSON_SLOT, this.content.getSeren()),
                                           new PlayerSlot(SmogfrontGames.OPPONENT_SLOT, ControllerKind.COMPUTER, Team.NONE,
                                                          SmogfrontGames.OPPONENT_SLOT, this.content.getFaber()));

        Game game = games.createGame(games.createRoomSetup(map, players, seed));
        Player seren = this.findPlayer(game, SmogfrontGames.PERSON_SLOT);
        Player faber = this.findPlayer(game, SmogfrontGames.OPPONENT_SLOT);

        Tier3ReplayScript script = new Tier3ReplayScript(this.content, seren, faber);
        Simulation simulation = new Simulation(game, script);
        StandardPresentationEventBus events = new StandardPresentationEventBus();
        GameRecording recording = file == null ? null : this.createRecording(run, game);

        CargoSystem cargo = game.getSystem(CargoSystem.KEY);
        WreckLiftSystem lifts = game.getSystem(WreckLiftSystem.KEY);
        FlightSystem flight = game.getSystem(FlightSystem.KEY);
        TypeTable<UnitType> unitTable = game.getContent().getTable(UnitType.KIND);

        Map<String, String> takeOffs = new TreeMap<>();
        List<String> castNotes = new ArrayList<>();
        int gyros = 0;
        int skyhooks = 0;
        int riggers = 0;
        int largestCargo = 0;
        boolean lifted = false;

        simulation.setRecorder(recording);
        events.attach(simulation);
        events.addListener(AbilityCastEvent.TYPE, event -> castNotes.add(this.describeCast(event, simulation.getTick() - 1)), Delivery.PREDICTED);

        while (!game.getOutcome().isGameOver() && simulation.getTick() < REPLAY_TICKS) {
            simulation.tick();
            simulation.getEffects().play();

            EntityPool<Unit> pool = game.getPool(Unit.KIND);

            for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
                if (unit.findOwner() != faber && unit.findOwner() != seren) {
                    continue;
                }

                int altitude = flight.getAltitude(unit);
                String name = unit.findType().getId().getName();

                if (altitude > 0 && altitude < unitTable.get(AirProperties.FLIGHT_HEIGHT, unit.findType()) &&
                    unit.getLifecycleState() != UnitLifecycleState.DYING && !takeOffs.containsKey(name)) {
                    takeOffs.put(name, "tick " + simulation.getTick() + " at " + unit.getPositionX() + "," + unit.getPositionY());
                }

                if (cargo.getCapacity(unit) > 0) {
                    largestCargo = Math.max(largestCargo, cargo.getPassengerCount(unit));
                    lifted |= lifts.findLiftedType(unit) != null;
                }
            }

            gyros    = Math.max(gyros, this.countOwned(game, faber, "gyro"));
            skyhooks = Math.max(skyhooks, this.countOwned(game, faber, "skyhook"));
            riggers  = Math.max(riggers, this.countOwned(game, faber, "rigger"));
        }

        if (file != null && recording != null) {
            try {
                file.write(recording.write());
            } catch (IOException exception) {
                throw ModException.create(exception, "The replay cannot be written: {0}", exception.getMessage());
            }
        }

        lines.add("ticks " + game.getClock().getTick() + ", game over " + game.getOutcome().isGameOver() + "; Faber most at once: Gyros " + gyros +
                  ", Skyhooks " + skyhooks + ", Riggers " + riggers + "; largest cargo " + largestCargo + "; casts of both " + castNotes.size() +
                  "; wreck lifted " + lifted);
        lines.addAll(script.getNotes());
        lines.add("casts: " + castNotes);
        lines.add("first take-off of each air unit: " + takeOffs);
        lines.add("Seren at the end: " + this.describeUnits(game, seren));
        lines.add("Faber at the end: " + this.describeUnits(game, faber));
        lines.add("end hash " + Long.toHexString(game.computeSharedStateHash()) + (file != null ? ", recorded to " + file : ""));
    }

    /**
     * Reports the altitude of a new Swift as it takes off, at its flight height, and while it dies.
     */
    private void runFlight(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        FlightSystem flight = field.getGame().getSystem(FlightSystem.KEY);
        Unit swift = field.spawn(field.getSeren(), "swift", OPEN_X, OPEN_Y + 6 * CELL);
        StringBuilder climb = new StringBuilder();

        for (int tick = 0; tick <= FlightSystem.TAKE_OFF_TICKS + CLIMB_STEP; tick += CLIMB_STEP) {
            climb.append(tick == 0 ? "" : ", ").append(flight.getAltitude(swift));
            field.run(CLIMB_STEP);
        }

        field.getGame().getUnitLifecycle().remove(swift, RemovalCause.DEATH);

        StringBuilder fall = new StringBuilder().append(flight.getAltitude(swift));

        for (field.run(FALL_STEP); swift.getLifecycleState() == UnitLifecycleState.DYING; field.run(FALL_STEP)) {
            fall.append(", ").append(flight.getAltitude(swift));
        }

        lines.add("Swift altitude every 10 ticks from its spawn: " + climb + "; while it dies, every 5 ticks: " + fall);
    }

    /**
     * Asks for each tier 3 building, unit and research before and after what it needs, and reports the energy bonus of the Capacitors.
     */
    private void runTech(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        Player seren = field.getSeren();
        Player faber = field.getFaber();

        Unit tender = field.spawn(seren, "tender", OPEN_X, OPEN_Y);
        Unit garrison = field.spawn(seren, "garrison", OPEN_X - 6 * CELL, OPEN_Y + 6 * CELL);

        field.spawn(seren, "dome", OPEN_X - 12 * CELL, OPEN_Y + 6 * CELL);
        field.spawn(faber, "crawler", OPEN_X + 16 * CELL, OPEN_Y - 8 * CELL);

        lines.add("Observatory without Arsenal: " + this.checkBuild(field, tender, "observatory") + ", Airdock: " +
                  this.checkBuild(field, tender, "airdock"));
        lines.add("Proctor without Observatory: " + this.checkTrain(field, garrison, "proctor"));

        field.spawn(seren, "arsenal", OPEN_X + 6 * CELL, OPEN_Y + 8 * CELL);
        field.spawn(seren, "observatory", OPEN_X - 6 * CELL, OPEN_Y - 6 * CELL);

        Unit airdock = field.spawn(seren, "airdock", OPEN_X + 6 * CELL, OPEN_Y - 8 * CELL);

        lines.add("with Arsenal: Observatory " + this.checkBuild(field, tender, "observatory") + ", Airdock " +
                  this.checkBuild(field, tender, "airdock"));
        lines.add("with Observatory: Proctor " + this.checkTrain(field, garrison, "proctor") + "; Airdock: Aerostat " +
                  this.checkTrain(field, airdock, "aerostat") + ", Swift " + this.checkTrain(field, airdock, "swift"));

        Unit crawler = field.findUnits(faber, "crawler").getFirst();
        Unit workshop = field.spawn(faber, "workshop", OPEN_X + 16 * CELL, OPEN_Y + 6 * CELL);
        Unit hauler = field.spawn(faber, "hauler", OPEN_X + 12 * CELL, OPEN_Y + 2 * CELL);

        OrderType fitFlak = this.getOrder(game, "fit-flak");
        TechType refit2 = this.getTech(game, "refit-2");
        TechType refit3 = this.getTech(game, "refit-3");
        TechType flak = this.getTech(game, "flak");

        lines.add("Refit III before Refit II: " + this.checkResearch(field, crawler, refit3) + "; Gantry: " +
                  this.checkTrain(field, crawler, "gantry-packed") + "; Rigger: " + this.checkTrain(field, workshop, "rigger") +
                  "; flak swap order before Flak: " + field.order(hauler, fitFlak, OrderTarget.NONE));

        field.run(REST_TICKS);

        lines.add("the Hauler " + REST_TICKS + " ticks later: " + field.describe(hauler));

        this.setResearched(game, faber, refit2);

        lines.add("after Refit II: Refit III " + this.checkResearch(field, crawler, refit3));

        this.setResearched(game, faber, refit3);
        this.setResearched(game, faber, flak);

        Unit gantry = field.spawn(faber, "gantry", OPEN_X + 24 * CELL, OPEN_Y + 6 * CELL);

        lines.add("after Refit III: Gantry " + this.checkTrain(field, crawler, "gantry-packed") + ", Rigger " +
                  this.checkTrain(field, workshop, "rigger") + ", Gyro " + this.checkTrain(field, gantry, "gyro") + ", Skyhook " +
                  this.checkTrain(field, gantry, "skyhook") + "; after Flak: flak swap " + field.order(hauler, fitFlak, OrderTarget.NONE));

        field.run(10 * SECOND);

        lines.add("the Hauler after the swap: " + field.describe(hauler));

        EnergySystem energy = game.getSystem(EnergySystem.KEY);
        Unit proctor = field.spawn(seren, "proctor", OPEN_X, OPEN_Y + 3 * CELL);
        int before = energy.getMaximumEnergy(proctor) / FixedPointUtils.ONE;

        this.setResearched(game, seren, this.getTech(game, "capacitors"));

        lines.add("Proctor energy limit " + before + ", after Capacitors " + energy.getMaximumEnergy(proctor) / FixedPointUtils.ONE);
    }

    /**
     * Flies an Aerostat and drives a Bulwark across a wall, a building and a row of Runts, and reports their ways; then reports whether a
     * Faber unit outside the smog sees an air unit and a ground unit in it.
     */
    private void runAir(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Player seren = field.getSeren();
        int fromX = OPEN_X - 8 * CELL;
        int toX = OPEN_X + 16 * CELL;

        field.block(OPEN_X - 2 * CELL, OPEN_Y - 8 * CELL, OPEN_X, OPEN_Y + 8 * CELL);
        field.spawn(field.getFaber(), "workshop", OPEN_X + 6 * CELL, OPEN_Y);

        List<Unit> runts = field.spawnBlock(field.getFaber(), "runt", 5, 5, OPEN_X - 5 * CELL, OPEN_Y - 2 * CELL, CELL);
        Unit aerostat = field.spawn(seren, "aerostat", fromX, OPEN_Y);
        Unit bulwark = field.spawn(seren, "bulwark", fromX, OPEN_Y + 2 * CELL);
        int runtX = runts.getFirst().getPositionX();
        int runtY = runts.getFirst().getPositionY();

        field.order(aerostat, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(toX, OPEN_Y));
        field.order(bulwark, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(toX, OPEN_Y + 2 * CELL));

        int[] arrived = {-1, -1};
        int[] deviation = {0, 0};
        Unit[] movers = {aerostat, bulwark};
        int[] lanes = {OPEN_Y, OPEN_Y + 2 * CELL};

        for (int tick = 1; tick <= MOVE_LIMIT && (arrived[0] < 0 || arrived[1] < 0); tick++) {
            field.run(1);

            for (int index = 0; index < movers.length; index++) {
                deviation[index] = Math.max(deviation[index], Math.abs(movers[index].getPositionY() - lanes[index]));

                if (arrived[index] < 0 && field.getDistance(movers[index], toX, lanes[index]) <= CELL) {
                    arrived[index] = tick;
                }
            }
        }

        lines.add("Aerostat over a wall, a Workshop and 5 Runts: " + (toX - fromX) / CELL + " cells in " + arrived[0] + " ticks, off its line " +
                  "at most " + deviation[0] + "; first Runt moved " + (Math.abs(runts.getFirst().getPositionX() - runtX) +
                                                                       Math.abs(runts.getFirst().getPositionY() - runtY)));
        lines.add("Bulwark on the ground: " + (arrived[1] < 0 ? "not arrived in " + MOVE_LIMIT : "arrived in " + arrived[1]) + " ticks, off " +
                  "its line at most " + deviation[1]);

        this.runFlight(field, lines);

        VisibilitySystem visibility = field.getGame().getSystem(VisibilitySystem.KEY);
        SmogSystem smog = field.getGame().getSystem(SmogSystem.KEY);
        int edge = this.findSmogEdge(field);
        Unit air = field.spawn(seren, "skyhook", edge - 3 * CELL, BASIN_Y);
        Unit ground = field.spawn(seren, "tender", edge - 3 * CELL, BASIN_Y + 2 * CELL);
        Unit hidden = field.spawn(field.getFaber(), "gleaner", edge - 7 * CELL, BASIN_Y);

        field.spawn(field.getFaber(), "gleaner", edge + 2 * CELL, BASIN_Y);
        field.run(2);

        lines.add("an air unit and a ground unit 3 cells inside the smog, an enemy 2 cells outside and one deeper in: Faber detects the air " +
                  "unit " + visibility.isDetected(field.getFaber(), air) + ", the ground unit " + visibility.isDetected(field.getFaber(), ground) +
                  "; an enemy 4 cells deeper in the smog is detected " + visibility.isDetected(seren, hidden) + " (smog at the air unit " +
                  smog.isSmog(air.getPositionX(), air.getPositionY()) + ", at the ground unit " +
                  smog.isSmog(ground.getPositionX(), ground.getPositionY()) + ")");

        field.getGame().getUnitLifecycle().remove(ground, RemovalCause.REMOVED);
        field.run(2);

        lines.add("without the ground unit (the air unit alone): the deeper enemy is detected " + visibility.isDetected(seren, hidden));

        field.getGame().getUnitLifecycle().remove(hidden, RemovalCause.REMOVED);

        ground = field.spawn(seren, "tender", edge - 3 * CELL, BASIN_Y + 2 * CELL);

        field.run(2);

        lines.add("without the deeper enemy, which shares the cloud: the enemy outside detects the ground unit " +
                  visibility.isDetected(field.getFaber(), ground) + ", the air unit " + visibility.isDetected(field.getFaber(), air));
    }

    /**
     * Reports which units hit air units and which air units hit the ground, then lets groups fight.
     */
    private void runAntiAir(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        String[] serenTypes = {"warden", "bulwark", "zenith", "redoubt", "aerostat", "swift"};
        String[] faberTypes = {"runt", "jack", "hauler", "hauler-flak", "picket", "gyro", "skyhook"};
        List<Unit> seren = new ArrayList<>();
        List<Unit> faber = new ArrayList<>();

        for (int index = 0; index < serenTypes.length; index++) {
            seren.add(field.spawn(field.getSeren(), serenTypes[index], OPEN_X + index * 3 * CELL, OPEN_Y));
        }

        for (int index = 0; index < faberTypes.length; index++) {
            faber.add(field.spawn(field.getFaber(), faberTypes[index], OPEN_X + index * 3 * CELL, OPEN_Y + 6 * CELL));
        }

        for (Unit attacker : seren) {
            lines.add(this.describeTargets(combat, attacker, faber));
        }

        for (Unit attacker : faber) {
            lines.add(this.describeTargets(combat, attacker, seren));
        }

        this.remove(field, seren);
        this.remove(field, faber);
        this.stopStacks(field);

        int edge = this.findSmogEdge(field);

        this.reportAttack(field, lines, "aerostat", "jack", OPEN_X, FIGHT_Y);
        this.reportAttack(field, lines, "gyro", "warden", OPEN_X, FIGHT_Y);
        this.reportAttack(field, lines, "aerostat", "jack", edge - 6 * CELL, BASIN_Y);
        this.fight(field, lines, "swift", 6, "gyro", 6);
        this.fight(field, lines, "swift", 4, "jack", 2);
        this.fight(field, lines, "warden", 6, "gyro", 4);
        this.fight(field, lines, "aerostat", 2, "hauler-flak", 3);
        this.fight(field, lines, "aerostat", 2, "jack", 4);
        this.fight(field, lines, "bulwark", 3, "gyro", 4);
    }

    /**
     * Reports the energy of a Proctor over time and each of its abilities: energy before and after, the effect and the cooldown.
     */
    private void runProctor(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        EnergySystem energy = game.getSystem(EnergySystem.KEY);
        AbilitySystem abilities = game.getSystem(AbilitySystem.KEY);
        StatusSystem status = game.getSystem(StatusSystem.KEY);
        CombatSystem combat = game.getSystem(CombatSystem.KEY);

        Unit proctor = field.spawn(field.getSeren(), "proctor", OPEN_X, OPEN_Y);
        int start = MinuteEnergySystem.getPoints(energy, proctor);

        field.run(MINUTE);

        int minute = MinuteEnergySystem.getPoints(energy, proctor);

        field.run(4 * MINUTE);

        lines.add("energy at the start " + start + ", after 1 minute " + minute + ", after 5 minutes " +
                  MinuteEnergySystem.getPoints(energy, proctor) + " of " + energy.getMaximumEnergy(proctor) / FixedPointUtils.ONE);

        OrderType wave = this.getOrder(game, "pressure-wave");
        List<Unit> gleaners = field.spawnBlock(field.getFaber(), "gleaner", 6, 3, OPEN_X + 5 * CELL, OPEN_Y - CELL, CELL);
        Unit outside = field.spawn(field.getFaber(), "gleaner", OPEN_X + 5 * CELL, OPEN_Y + 8 * CELL);
        int[] startX = new int[gleaners.size()];
        int[] startY = new int[gleaners.size()];
        int hitPoints = combat.getHitPoints(gleaners.getFirst()) / FixedPointUtils.ONE;

        for (int index = 0; index < gleaners.size(); index++) {
            startX[index] = gleaners.get(index).getPositionX();
            startY[index] = gleaners.get(index).getPositionY();
        }

        int before = MinuteEnergySystem.getPoints(energy, proctor);
        int middleX = OPEN_X + 6 * CELL;

        lines.add("pressure wave order " + field.order(proctor, wave, OrderTarget.ofPoint(middleX, OPEN_Y)));

        int ticks = field.runUntilCast(proctor, CAST_LIMIT);
        int pushed = 0;

        for (int index = 0; index < gleaners.size(); index++) {
            pushed += Math.abs(gleaners.get(index).getPositionX() - startX[index]) + Math.abs(gleaners.get(index).getPositionY() - startY[index]);
        }

        lines.add("pressure wave cast after " + ticks + " ticks: energy " + before + " -> " + MinuteEnergySystem.getPoints(energy, proctor) +
                  ", Gleaners pushed " + pushed / gleaners.size() + " on average, hit points " + hitPoints + " -> " +
                  combat.getHitPoints(gleaners.getFirst()) / FixedPointUtils.ONE + ", speed " +
                  (PERCENT - status.getStrength(gleaners.getFirst(), SmogfrontStatuses.SLOW)) + "% for " +
                  status.getRemainingTime(gleaners.getFirst(), SmogfrontStatuses.SLOW) + " ticks; cooldown " + abilities.getCooldown(proctor, wave) +
                  ", second wave now " + abilities.check(proctor, wave, OrderTarget.ofPoint(middleX, OPEN_Y)));

        int slowed = this.measureRun(field, gleaners.getFirst());
        int free = this.measureRun(field, outside);

        lines.add("in " + MEASURE_TICKS + " ticks a slowed Gleaner runs " + slowed + ", one outside the wave " + free);

        field.run(abilities.getCooldown(proctor, wave));

        lines.add("after the cooldown: second wave " + abilities.check(proctor, wave, OrderTarget.ofPoint(middleX, OPEN_Y)) + " (energy " +
                  MinuteEnergySystem.getPoints(energy, proctor) + ")");

        OrderType repair = this.getOrder(game, "emergency-repair");
        Unit bulwark = field.spawn(field.getSeren(), "bulwark", OPEN_X - 3 * CELL, OPEN_Y);
        Unit warden = field.spawn(field.getSeren(), "warden", OPEN_X - 3 * CELL, OPEN_Y + 2 * CELL);

        energy.setEnergy(proctor, energy.getMaximumEnergy(proctor));
        combat.setHitPoints(bulwark, combat.getMaximumHitPoints(bulwark) - BULWARK_DAMAGE * FixedPointUtils.ONE);
        combat.setHitPoints(warden, FixedPointUtils.ONE);

        before = MinuteEnergySystem.getPoints(energy, proctor);

        int bulwarkBefore = combat.getHitPoints(bulwark) / FixedPointUtils.ONE;

        lines.add("emergency repair on a Warden (infantry): " + abilities.check(proctor, repair, OrderTarget.ofUnit(warden)));
        lines.add("emergency repair order " + field.order(proctor, repair, OrderTarget.ofUnit(bulwark)));

        ticks = field.runUntilCast(proctor, CAST_LIMIT);

        lines.add("emergency repair after " + ticks + " ticks: Bulwark hit points " + bulwarkBefore + " -> " +
                  combat.getHitPoints(bulwark) / FixedPointUtils.ONE + " of " + combat.getMaximumHitPoints(bulwark) / FixedPointUtils.ONE +
                  ", energy " + before + " -> " + MinuteEnergySystem.getPoints(energy, proctor));

        this.runRemoteStop(field, lines, proctor);
    }

    /**
     * Lets a Proctor stop a Stack a Faber Tap holds and reports the Stack while the stop lasts and after.
     */
    private void runRemoteStop(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, @NotNull Unit proctor) {
        Game game = field.getGame();
        EnergySystem energy = game.getSystem(EnergySystem.KEY);
        DeviceSystem devices = game.getSystem(DeviceSystem.KEY);

        OrderType stop = this.getOrder(game, "remote-stop");
        Unit stack = this.findStack(field);
        Unit tap = field.spawn(field.getFaber(), "tap", stack.getPositionX() + 3 * CELL, stack.getPositionY());

        field.run(2);
        energy.setEnergy(proctor, energy.getMaximumEnergy(proctor));
        game.getSystem(MovementSystem.KEY).place(proctor, stack.getPositionX() - 10 * CELL, stack.getPositionY());

        int before = MinuteEnergySystem.getPoints(energy, proctor);

        lines.add("Tap holds the Stack " + (devices.findHolder(stack) == tap) + ", Stack " + this.describeStack(field, stack) +
                  "; remote stop order " + field.order(proctor, stop, OrderTarget.ofUnit(stack)));

        int ticks = field.runUntilCast(proctor, CAST_LIMIT);

        lines.add("remote stop after " + ticks + " ticks: energy " + before + " -> " + MinuteEnergySystem.getPoints(energy, proctor) + ", Stack " +
                  this.describeStack(field, stack) + ", blocked " + devices.getBlockTime(stack) + " ticks");

        int stoppedTicks = 0;

        while (stoppedTicks < 2 * MINUTE && devices.isStopped(stack)) {
            field.run(1);
            stoppedTicks++;
        }

        lines.add("the Tap started the Stack again after " + stoppedTicks + " ticks (block 600 + restart 240)");
    }

    /**
     * Reports the Rigger's abilities: hijack and the return of the unit, overcharge, rebuild of a wreck and rig of a Stack.
     */
    private void runRigger(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        EnergySystem energy = game.getSystem(EnergySystem.KEY);
        AbilitySystem abilities = game.getSystem(AbilitySystem.KEY);
        StatusSystem status = game.getSystem(StatusSystem.KEY);

        Unit rigger = field.spawn(field.getFaber(), "rigger", OPEN_X, OPEN_Y);
        OrderType hijack = this.getOrder(game, "hijack");
        Unit bulwark = field.spawn(field.getSeren(), "bulwark", OPEN_X + 5 * CELL, OPEN_Y);
        Unit warden = field.spawn(field.getSeren(), "warden", OPEN_X + 4 * CELL, OPEN_Y + 3 * CELL);
        Unit garrison = field.spawn(field.getSeren(), "garrison", OPEN_X - 6 * CELL, OPEN_Y + 6 * CELL);

        energy.setEnergy(rigger, energy.getMaximumEnergy(rigger));

        lines.add("hijack on a Warden " + abilities.check(rigger, hijack, OrderTarget.ofUnit(warden)) +
                  ", on a Garrison " + abilities.check(rigger, hijack, OrderTarget.ofUnit(garrison)));

        game.getUnitLifecycle().remove(warden, RemovalCause.REMOVED);

        int before = MinuteEnergySystem.getPoints(energy, rigger);

        lines.add("hijack order " + field.order(rigger, hijack, OrderTarget.ofUnit(bulwark)));

        int ticks = field.runUntilCast(rigger, CAST_LIMIT);

        lines.add("hijack after " + ticks + " ticks: energy " + before + " -> " + MinuteEnergySystem.getPoints(energy, rigger) + ", Bulwark owner " +
                  this.describeOwner(field, bulwark) + " for " + status.getRemainingTime(bulwark, SmogfrontStatuses.CONTROL) + " ticks");

        int held = 0;

        while (held < MINUTE && bulwark.findOwner() == field.getFaber()) {
            field.run(1);
            held++;
        }

        lines.add("the Bulwark went back to " + this.describeOwner(field, bulwark) + " after " + held + " more ticks");

        game.getUnitLifecycle().remove(bulwark, RemovalCause.REMOVED);

        OrderType overcharge = this.getOrder(game, "overcharge");
        Unit jack = field.spawn(field.getFaber(), "jack", OPEN_X, OPEN_Y + 6 * CELL);
        int normal = this.measureRun(field, jack);

        energy.setEnergy(rigger, energy.getMaximumEnergy(rigger));
        field.order(rigger, overcharge, OrderTarget.ofUnit(jack));

        ticks = field.runUntilCast(rigger, CAST_LIMIT);

        lines.add("overcharge after " + ticks + " ticks: haste " + status.getStrength(jack, SmogfrontStatuses.HASTE) + "% for " +
                  status.getRemainingTime(jack, SmogfrontStatuses.HASTE) + " ticks; a Jack runs " + normal + " in " + MEASURE_TICKS +
                  " ticks, overcharged " + this.measureRun(field, jack));

        this.runRebuild(field, lines, rigger);
        this.runRig(field, lines, rigger);
    }

    /**
     * Lets a Rigger rebuild the wreck of a Gyro and reports the cost and the hit points of the new Gyro.
     */
    private void runRebuild(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, @NotNull Unit rigger) {
        Game game = field.getGame();
        EnergySystem energy = game.getSystem(EnergySystem.KEY);
        CombatSystem combat = game.getSystem(CombatSystem.KEY);

        OrderType rebuild = this.getOrder(game, "rebuild");
        Unit gyro = field.spawn(field.getFaber(), "gyro", rigger.getPositionX() + 2 * CELL, rigger.getPositionY());

        combat.dealDamage(gyro, combat.getMaximumHitPoints(gyro), null);
        field.run(2 * SECOND);

        Unit wreck = this.findWreck(field, "gyro-wreck");

        energy.setEnergy(rigger, energy.getMaximumEnergy(rigger));

        int alloy = field.getAlloy(field.getFaber());
        int gyros = field.findUnits(field.getFaber(), "gyro").size();
        int wrecks = this.countUnits(field, "gyro-wreck");

        lines.add("rebuild order " + field.order(rigger, rebuild, OrderTarget.ofUnit(wreck)));

        int ticks = field.runUntilCast(rigger, CAST_LIMIT);
        List<Unit> rebuilt = field.findUnits(field.getFaber(), "gyro");
        Unit made = rebuilt.isEmpty() ? null : rebuilt.getFirst();
        String hitPoints = made != null
                           ? combat.getHitPoints(made) / FixedPointUtils.ONE + " of " + combat.getMaximumHitPoints(made) / FixedPointUtils.ONE
                           : "none";

        lines.add("rebuild after " + ticks + " ticks: Gyros " + gyros + " -> " + rebuilt.size() + ", alloy paid " +
                  (alloy - field.getAlloy(field.getFaber())) + ", hit points " + hitPoints + ", Gyro wrecks " + wrecks + " -> " +
                  this.countUnits(field, "gyro-wreck"));
    }

    /**
     * Lets a Rigger rig a free Stack and reports the condensate it earns and the end of the rig.
     */
    private void runRig(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, @NotNull Unit rigger) {
        Game game = field.getGame();
        EnergySystem energy = game.getSystem(EnergySystem.KEY);
        DeviceSystem devices = game.getSystem(DeviceSystem.KEY);
        EconomySystem economy = game.getSystem(EconomySystem.KEY);

        OrderType rig = this.getOrder(game, "rig");
        Unit stack = this.findStack(field);

        energy.setEnergy(rigger, energy.getMaximumEnergy(rigger));
        game.getSystem(MovementSystem.KEY).place(rigger, stack.getPositionX() - 5 * CELL, stack.getPositionY());
        lines.add("rig order " + field.order(rigger, rig, OrderTarget.ofUnit(stack)) + ", Stack " + this.describeStack(field, stack));

        int ticks = field.runUntilCast(rigger, CAST_LIMIT);
        int condensate = economy.getAmount(field.getFaber(), this.content.getCondensate());

        lines.add("rig after " + ticks + " ticks: the Rigger holds the Stack " + (devices.findHolder(stack) == rigger) + " for " +
                  devices.getSeizeTime(rigger) + " ticks, Stack " + this.describeStack(field, stack));

        field.run(MINUTE / 2);

        lines.add("condensate in 30 s while the Rigger drives away " +
                  (economy.getAmount(field.getFaber(), this.content.getCondensate()) - condensate));

        field.order(rigger, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(OPEN_X, OPEN_Y));
        field.run(MINUTE);

        lines.add("after 90 s the Rigger holds the Stack " + (devices.findHolder(stack) == rigger));
    }

    /**
     * Lets a Skyhook load units, unload them at a point, die with cargo and lift a wreck to a Smelter, and reports each step.
     */
    private void runSkyhook(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        CargoSystem cargo = game.getSystem(CargoSystem.KEY);
        WreckLiftSystem lifts = game.getSystem(WreckLiftSystem.KEY);
        EconomySystem economy = game.getSystem(EconomySystem.KEY);
        CombatSystem combat = game.getSystem(CombatSystem.KEY);

        Player faber = field.getFaber();
        OrderType load = this.getOrder(game, "load");
        OrderType unload = this.getOrder(game, "unload");
        OrderType lift = this.getOrder(game, "lift");

        field.spawn(faber, "crawler", OPEN_X - 12 * CELL, OPEN_Y - 12 * CELL);

        Unit skyhook = field.spawn(faber, "skyhook", OPEN_X, OPEN_Y);
        List<Unit> runts = field.spawnBlock(faber, "runt", 3, 3, OPEN_X + 4 * CELL, OPEN_Y + 2 * CELL, CELL);
        Unit hauler = field.spawn(faber, "hauler", OPEN_X - 4 * CELL, OPEN_Y + 3 * CELL);
        Unit jack = field.spawn(faber, "jack", OPEN_X - 4 * CELL, OPEN_Y - 3 * CELL);
        int supply = this.getSupplyUsed(field, faber);

        field.order(skyhook, load, OrderTarget.ofUnit(runts.get(0)));
        field.order(skyhook, load, OrderTarget.ofUnit(runts.get(1)), true);
        field.order(runts.get(2), load, OrderTarget.ofUnit(skyhook));
        field.order(hauler, load, OrderTarget.ofUnit(skyhook));
        field.run(20 * SECOND);

        lines.add("loaded: " + cargo.getPassengerCount(skyhook) + " units, load " + cargo.getLoad(skyhook) + " of " +
                  cargo.getCapacity(skyhook) + ", supply used " + supply + " -> " + this.getSupplyUsed(field, faber) +
                  "; a Jack (2) now " + cargo.checkLoad(jack, skyhook));

        int toX = OPEN_X + 14 * CELL;
        int toY = OPEN_Y - 6 * CELL;

        field.order(skyhook, unload, OrderTarget.ofPoint(toX, toY));
        field.run(30 * SECOND);

        List<Unit> dropped = field.findUnits(faber, "runt");
        int farthest = dropped.isEmpty() ? -1 : field.findLargestDistance(dropped, toX, toY);

        lines.add("unloaded at " + (toX - OPEN_X) / CELL + "," + (toY - OPEN_Y) / CELL + " cells: cargo left " + cargo.getPassengerCount(skyhook) +
                  ", Runts " + dropped.size() + " farthest " + farthest + " from the point, Haulers " + field.findUnits(faber, "hauler").size() +
                  ", supply used " + this.getSupplyUsed(field, faber));

        field.order(skyhook, load, OrderTarget.ofUnit(dropped.get(0)));
        field.order(skyhook, load, OrderTarget.ofUnit(dropped.get(1)), true);
        field.run(20 * SECOND);

        int carried = cargo.getPassengerCount(skyhook);
        int before = this.getSupplyUsed(field, faber);

        combat.dealDamage(skyhook, combat.getMaximumHitPoints(skyhook), null);
        field.run(2 * SECOND);

        lines.add("Skyhook killed with " + carried + " units: Runts " + dropped.size() + " -> " + field.findUnits(faber, "runt").size() +
                  ", supply used " + before + " -> " + this.getSupplyUsed(field, faber));

        Unit rigger = field.spawn(faber, "rigger", OPEN_X + 6 * CELL, OPEN_Y - 4 * CELL);
        Unit carrier = field.spawn(faber, "skyhook", OPEN_X - 6 * CELL, OPEN_Y - 4 * CELL);

        field.order(carrier, load, OrderTarget.ofUnit(rigger));
        field.run(15 * SECOND);

        int held = cargo.getPassengerCount(carrier);

        field.order(carrier, unload, OrderTarget.ofPoint(OPEN_X - 10 * CELL, OPEN_Y + 6 * CELL));
        field.run(20 * SECOND);

        lines.add("Skyhook and a Rigger 12 cells away: loaded " + held + ", after unloading 10 cells away cargo left " +
                  cargo.getPassengerCount(carrier) + ", Riggers on the ground " + field.findUnits(faber, "rigger").size());

        Unit lifter = field.spawn(faber, "skyhook", OPEN_X, OPEN_Y);
        Unit smelter = field.spawn(faber, "smelter", OPEN_X + 20 * CELL, OPEN_Y + 8 * CELL);
        Unit doomed = field.spawn(faber, "hauler", OPEN_X - 8 * CELL, OPEN_Y + 10 * CELL);

        combat.dealDamage(doomed, combat.getMaximumHitPoints(doomed), null);
        field.run(2 * SECOND);

        Unit wreck = this.findWreck(field, "hauler-wreck");
        int amount = game.getSystem(WreckSystem.KEY).getFullAmount(wreck);
        int alloy = economy.getAmount(faber, this.content.getAlloy());

        lines.add("lift order " + field.order(lifter, lift, OrderTarget.ofUnit(wreck)));

        int ticks = 0;
        int lifted = -1;
        int delivered = 0;
        int handedIn = 0;

        while (ticks < MOVE_LIMIT && delivered == 0) {
            int stepAlloy = economy.getAmount(faber, this.content.getAlloy());
            boolean holding = lifts.findLiftedType(lifter) != null;

            field.run(1);
            ticks++;

            if (lifted < 0 && lifts.findLiftedType(lifter) != null) {
                lifted = ticks;
            }

            if (holding && lifts.findLiftedType(lifter) == null) {
                delivered = economy.getAmount(faber, this.content.getAlloy()) - stepAlloy;
                handedIn  = field.getDistance(lifter, smelter.getPositionX(), smelter.getPositionY()) / CELL;
            }
        }

        lines.add("wreck of " + amount + " alloy lifted after " + lifted + " ticks and brought to the Smelter " +
                  field.getDistance(smelter, OPEN_X - 8 * CELL, OPEN_Y + 10 * CELL) / CELL + " cells away after " + ticks + " ticks: alloy +" +
                  delivered + " (rule: 1.5 times at a Smelter, " + amount * 3 / 2 + "), handed in " + handedIn + " cells from the Smelter " +
                  "(alloy " + alloy + " before the order)");

        this.runPassengers(field, lines);
        this.runDrop(field, lines);
    }

    /**
     * Lets a Skyhook carry a worker with a move order and a Rigger with a slow, a used ability and a Stack, and reports what they keep on
     * board and after they are set down; then reports whether a Hauler that swaps its module and a controlled Jack board.
     */
    private void runPassengers(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        CargoSystem cargo = game.getSystem(CargoSystem.KEY);
        EnergySystem energy = game.getSystem(EnergySystem.KEY);
        AbilitySystem abilities = game.getSystem(AbilitySystem.KEY);
        StatusSystem status = game.getSystem(StatusSystem.KEY);
        DeviceSystem devices = game.getSystem(DeviceSystem.KEY);
        OrderSystem orders = game.getSystem(OrderSystem.KEY);

        Player faber = field.getFaber();
        OrderType overcharge = this.getOrder(game, "overcharge");

        Unit stack = this.findStack(field);
        Unit skyhook = field.spawn(faber, "skyhook", OPEN_X, OPEN_Y - 12 * CELL);
        Unit rigger = field.spawn(faber, "rigger", OPEN_X + 2 * CELL, OPEN_Y - 12 * CELL);
        Unit runt = field.spawn(faber, "runt", OPEN_X + 2 * CELL, OPEN_Y - 10 * CELL);
        Unit hauler = field.spawn(faber, "hauler", OPEN_X - 4 * CELL, OPEN_Y - 10 * CELL);
        Unit jack = field.spawn(faber, "jack", OPEN_X - 4 * CELL, OPEN_Y - 14 * CELL);

        energy.setEnergy(rigger, PASSENGER_ENERGY * FixedPointUtils.ONE);
        abilities.setCooldown(rigger, overcharge, MINUTE);
        status.apply(rigger, SmogfrontStatuses.SLOW, PASSENGER_SLOW, MINUTE, null);
        devices.seize(rigger, stack, MINUTE);
        field.order(runt, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(OPEN_X + 20 * CELL, OPEN_Y - 10 * CELL));
        field.run(2);

        boolean loaded = cargo.load(rigger, skyhook) && cargo.load(runt, skyhook);

        field.run(10 * SECOND);

        lines.add("on board " + loaded + " for 10 s: Rigger on the map " + rigger.isInWorld() + ", energy " +
                  MinuteEnergySystem.getPoints(energy, rigger) + ", cooldown " + abilities.getCooldown(rigger, overcharge) + ", slow for " +
                  status.getRemainingTime(rigger, SmogfrontStatuses.SLOW) + " ticks, holds a Stack " +
                  (devices.findHolder(stack) == rigger) + "; Runt order " + this.describeOrder(orders, runt) + "; move order for the Runt " +
                  field.order(runt, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(OPEN_X, OPEN_Y)));

        int count = cargo.unloadAll(skyhook, OPEN_X, OPEN_Y - 12 * CELL);
        int runtX = runt.getPositionX();
        int runtY = runt.getPositionY();

        field.run(3 * SECOND);

        lines.add("set down " + count + ": Runt order " + this.describeOrder(orders, runt) + ", moved " +
                  field.getDistance(runt, runtX, runtY) + " in 3 s, Rigger energy " + MinuteEnergySystem.getPoints(energy, rigger) +
                  ", overcharge now " + abilities.check(rigger, overcharge, OrderTarget.ofUnit(jack)));

        ControlStatus.control(game, jack, field.getSeren(), MINUTE);
        ControlStatus.control(game, jack, faber, MINUTE);
        this.setResearched(game, faber, this.getTech(game, "flak"));
        field.spawn(faber, "workshop", OPEN_X - 6 * CELL, OPEN_Y - 8 * CELL);
        field.order(hauler, this.getOrder(game, "fit-flak"), OrderTarget.NONE);
        field.run(2);

        lines.add("a controlled Jack boards " + cargo.checkLoad(jack, skyhook) + ", a Hauler in a module swap " + cargo.checkLoad(hauler, skyhook));
    }

    /**
     * Lets a Skyhook carry a Jack that a Runt follows and a Hauler away and set them down, and reports the order of the Runt, whether the Hauler
     * takes a module swap on board, and how far the Jack is from the place where it was set down after it killed an enemy near it.
     */
    private void runDrop(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        CargoSystem cargo = game.getSystem(CargoSystem.KEY);
        OrderSystem orders = game.getSystem(OrderSystem.KEY);

        Player faber = field.getFaber();
        OrderType move = this.content.getOrders().getType(StandardOrder.MOVE);
        int fromY = OPEN_Y + 16 * CELL;
        int toX = OPEN_X + 24 * CELL;

        Unit skyhook = field.spawn(faber, "skyhook", OPEN_X, fromY);
        Unit jack = field.spawn(faber, "jack", OPEN_X + 2 * CELL, fromY);
        Unit hauler = field.spawn(faber, "hauler", OPEN_X - 3 * CELL, fromY);
        Unit runt = field.spawn(faber, "runt", OPEN_X + 6 * CELL, fromY);

        field.order(runt, move, OrderTarget.ofUnit(jack));
        field.run(2);

        String following = this.describeOrder(orders, runt);
        boolean loaded = cargo.load(jack, skyhook) && cargo.load(hauler, skyhook);

        field.run(2);

        lines.add("a Runt follows a Jack: order " + following + ", after the Jack boarded " + loaded + " " + this.describeOrder(orders, runt) +
                  "; module swap of a Hauler on board " + field.order(hauler, this.getOrder(game, "fit-flak"), OrderTarget.NONE));

        field.order(skyhook, this.getOrder(game, "unload"), OrderTarget.ofPoint(toX, fromY));
        field.run(20 * SECOND);

        int dropX = jack.getPositionX();
        int dropY = jack.getPositionY();
        int carried = field.getDistance(jack, OPEN_X + 2 * CELL, fromY) / CELL;
        Unit enemy = field.spawn(field.getSeren(), "tender", dropX + 6 * CELL, dropY);
        int ticks = 0;

        while (ticks < FIGHT_LIMIT && enemy.isInGame()) {
            field.run(1);
            ticks++;
        }

        field.run(10 * SECOND);

        lines.add("Jack set down " + carried + " cells away, cargo left " + cargo.getPassengerCount(skyhook) +
                  ": Tender 6 cells from it killed " + !enemy.isInGame() + " after " + ticks +
                  " ticks, 10 s later the Jack is " + field.getDistance(jack, dropX, dropY) + " from the place where it was set down");
    }

    private @NotNull String describeOrder(@NotNull OrderSystem orders, @NotNull Unit unit) {
        OrderType order = orders.findOrderType(unit);

        return order != null ? order.getId().getName() : "none";
    }

    /**
     * Finds the first x coordinate right of the middle basin that has no smog.
     */
    private int findSmogEdge(@NotNull ScenarioField field) {
        SmogSystem smog = field.getGame().getSystem(SmogSystem.KEY);

        for (int cells = 0; cells < EDGE_SEARCH; cells++) {
            if (!smog.isSmog(BASIN_X + cells * CELL, BASIN_Y)) {
                return BASIN_X + cells * CELL;
            }
        }

        throw Exceptions.newIllegalStateException("The smog of the middle basin reaches beyond {0} cells.", EDGE_SEARCH);
    }

    /**
     * Lets groups of two unit types meet in the middle between them and fight, and reports who is left.
     */
    private void fight(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, @NotNull String serenType, int serenCount,
                       @NotNull String faberType, int faberCount) {
        int y = FIGHT_Y;
        List<Unit> seren = field.spawnBlock(field.getSeren(), serenType, serenCount, 3, OPEN_X, y, 2 * CELL);
        List<Unit> faber = field.spawnBlock(field.getFaber(), faberType, faberCount, 3, OPEN_X + 9 * CELL, y, 2 * CELL);

        int middleX = OPEN_X + 5 * CELL;
        boolean smog = field.getGame().getSystem(SmogSystem.KEY).isSmog(middleX, y);

        field.orderAll(seren, this.content.getOrders().getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(middleX, y));
        field.orderAll(faber, this.content.getOrders().getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(middleX, y));

        int ticks = 0;

        while (ticks < FIGHT_LIMIT && this.countAlive(field, seren, serenType) > 0 && this.countAlive(field, faber, faberType) > 0) {
            field.run(1);
            ticks++;
        }

        int serenLeft = this.countAlive(field, seren, serenType);
        int faberLeft = this.countAlive(field, faber, faberType);

        lines.add("fight " + serenCount + " " + serenType + " vs " + faberCount + " " + faberType + (smog ? " in smog" : "") + ": after " +
                  ticks + " ticks " + serenLeft + " vs " + faberLeft + " left");

        this.remove(field, seren);
        this.remove(field, faber);
    }

    /**
     * Orders a unit to attack a unit of the other side 3 cells away and reports the target's hit points 5 seconds later.
     */
    private void reportAttack(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, @NotNull String attackerType,
                              @NotNull String targetType, int x, int y) {
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        Unit attacker = field.spawn(field.getSeren(), attackerType, x, y);
        Unit target = field.spawn(field.getFaber(), targetType, x + 3 * CELL, y);
        boolean smog = field.getGame().getSystem(SmogSystem.KEY).isSmog(target.getPositionX(), target.getPositionY());

        int before = combat.getHitPoints(target) / FixedPointUtils.ONE;
        ActionVerdict verdict = field.order(attacker, this.content.getOrders().getType(StandardOrder.ATTACK), OrderTarget.ofUnit(target));

        field.run(5 * SECOND);

        lines.add(attackerType + " attack order on a " + targetType + " 3 cells away" + (smog ? " in smog " : " ") + verdict + ": hit points " +
                  before + " -> " + combat.getHitPoints(target) / FixedPointUtils.ONE + " in 5 s, attacker " + field.describe(attacker));

        this.remove(field, List.of(attacker, target));
    }

    private @NotNull String describeTargets(@NotNull CombatSystem combat, @NotNull Unit attacker, @NotNull List<@NotNull Unit> targets) {
        StringBuilder text = new StringBuilder(this.describeType(attacker)).append(" hits:");

        for (Unit target : targets) {
            if (combat.canAttack(attacker, target)) {
                text.append(' ').append(this.describeType(target));
            }
        }

        return text.toString();
    }

    private @NotNull String describeType(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null ? type.getId().getName() : "none";
    }

    private int countAlive(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> units, @NotNull String type) {
        UnitType unitType = field.getType(type);
        int alive = 0;

        for (Unit unit : units) {
            if (unit.isInGame() && unit.findType() == unitType && field.getGame().getSystem(CombatSystem.KEY).getHitPoints(unit) > 0) {
                alive++;
            }
        }

        return alive;
    }

    /**
     * Takes the units of a list that are still in the game out of it.
     */
    private void remove(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> units) {
        for (Unit unit : units) {
            if (unit.isInGame()) {
                field.getGame().getUnitLifecycle().remove(unit, RemovalCause.REMOVED);
            }
        }
    }

    /**
     * Describes a use of an ability: its name, its tick and its point, that of the caster for an ability without target.
     */
    private @NotNull String describeCast(@NotNull AbilityCastEvent event, int tick) {
        OrderTarget target = event.getTarget();
        int x = target.isNone() ? event.getCaster().getPositionX() : target.getX();
        int y = target.isNone() ? event.getCaster().getPositionY() : target.getY();

        return event.getAbility().getId().getName() + " " + tick + " at " + x + "," + y;
    }

    /**
     * Stops every Stack of the map for an hour, so that no smog grows over the fights.
     */
    private void stopStacks(@NotNull ScenarioField field) {
        EntityPool<Unit> pool = field.getGame().getPool(Unit.KIND);
        DeviceSystem devices = field.getGame().getSystem(DeviceSystem.KEY);
        UnitType stack = field.getType("stack");

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findType() == stack) {
                devices.stopFor(unit, 60 * MINUTE);
            }
        }
    }

    /**
     * Orders a unit to run 30 cells to the right and returns the distance it ran in {@value #MEASURE_TICKS} ticks; the unit is stopped
     * afterwards.
     */
    private int measureRun(@NotNull ScenarioField field, @NotNull Unit unit) {
        int x = unit.getPositionX();
        int y = unit.getPositionY();

        field.order(unit, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(x + 30 * CELL, y));
        field.run(MEASURE_TICKS);

        int distance = field.getDistance(unit, x, y);

        field.order(unit, this.content.getOrders().getType(StandardOrder.STOP), OrderTarget.NONE);
        field.runUntilRest(List.of(unit), REST_TICKS, SECOND);

        return distance;
    }

    private @NotNull ActionVerdict checkBuild(@NotNull ScenarioField field, @NotNull Unit worker, @NotNull String type) {
        Player owner = worker.findOwner();

        if (owner == null) {
            return ActionVerdict.NOT_OWNED;
        }

        Game game = field.getGame();

        return game.getPlayerActions().checkConstruction(game.getPlayerActions().getRequest(owner), worker, field.getType(type));
    }

    private @NotNull ActionVerdict checkTrain(@NotNull ScenarioField field, @NotNull Unit producer, @NotNull String type) {
        Player owner = producer.findOwner();

        if (owner == null) {
            return ActionVerdict.NOT_OWNED;
        }

        Game game = field.getGame();

        return game.getPlayerActions().checkTraining(game.getPlayerActions().getRequest(owner), producer, field.getType(type));
    }

    private @NotNull ActionVerdict checkResearch(@NotNull ScenarioField field, @NotNull Unit producer, @NotNull TechType tech) {
        Player owner = producer.findOwner();

        if (owner == null) {
            return ActionVerdict.NOT_OWNED;
        }

        Game game = field.getGame();

        return game.getPlayerActions().checkResearch(game.getPlayerActions().getRequest(owner), producer, tech);
    }

    private void setResearched(@NotNull Game game, @NotNull Player player, @NotNull TechType tech) {
        game.getContent().getPlayerTable(TechType.KIND).set(PlayerProperties.TECH_RESEARCHED, player, tech, true);
    }

    private void setRich(@NotNull ScenarioField field, @NotNull Player player) {
        EconomySystem economy = field.getGame().getSystem(EconomySystem.KEY);

        economy.setAmount(player, this.content.getAlloy(), RICH);
        economy.setAmount(player, this.content.getCondensate(), RICH);
    }

    private int getSupplyUsed(@NotNull ScenarioField field, @NotNull Player player) {
        return field.getGame().getSystem(EconomySystem.KEY).getCapacityUsed(player, this.content.getSupply(), this.content.getFaber());
    }

    private @NotNull String describeOwner(@NotNull ScenarioField field, @NotNull Unit unit) {
        return unit.findOwner() == field.getSeren() ? "Seren" : unit.findOwner() == field.getFaber() ? "Faber" : "none";
    }

    private @NotNull String describeStack(@NotNull ScenarioField field, @NotNull Unit stack) {
        return field.getGame().getSystem(DeviceSystem.KEY).isStopped(stack) ? "stopped" : "running";
    }

    private @NotNull OrderType getOrder(@NotNull Game game, @NotNull String name) {
        for (OrderType order : game.getContent().getDefinition().getTypes(OrderType.KIND).getTypes()) {
            if (order.getId().getName().equals(name)) {
                return order;
            }
        }

        throw Exceptions.newIllegalArgumentException("The content has no order type {0}.", name);
    }

    private @NotNull TechType getTech(@NotNull Game game, @NotNull String name) {
        for (TechType tech : game.getContent().getDefinition().getTypes(TechType.KIND).getTypes()) {
            if (tech.getId().getName().equals(name)) {
                return tech;
            }
        }

        throw Exceptions.newIllegalArgumentException("The content has no tech {0}.", name);
    }

    private @NotNull Unit findStack(@NotNull ScenarioField field) {
        Unit found = this.findUnit(field, "stack");

        return found != null ? found : this.findWreck(field, "stack-stopped");
    }

    private @NotNull Unit findWreck(@NotNull ScenarioField field, @NotNull String type) {
        Unit found = this.findUnit(field, type);

        if (found == null) {
            throw Exceptions.newIllegalStateException("The game has no unit of the type {0}.", type);
        }

        return found;
    }

    private int countUnits(@NotNull ScenarioField field, @NotNull String type) {
        EntityPool<Unit> pool = field.getGame().getPool(Unit.KIND);
        UnitType unitType = field.getType(type);
        int count = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findType() == unitType) {
                count++;
            }
        }

        return count;
    }

    private @Nullable Unit findUnit(@NotNull ScenarioField field, @NotNull String type) {
        EntityPool<Unit> pool = field.getGame().getPool(Unit.KIND);
        UnitType unitType = field.getType(type);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findType() == unitType) {
                return unit;
            }
        }

        return null;
    }

    private @NotNull GameRecording createRecording(@NotNull ModRun run, @NotNull Game game) throws ModException {
        GameFileFormat<?> format = run.getReplays().findWritingFormat();
        GameRecording recording = format == null ? null : format.createRecording(GameFileStart.of(game), CHECKPOINT_INTERVAL);

        if (recording == null) {
            throw ModException.create("The mod records no replays.");
        }

        return recording;
    }

    private @NotNull Player findPlayer(@NotNull Game game, int slotIndex) {
        for (Player player : game.getPlayers()) {
            PlayerSlot slot = game.findSlot(player);

            if (slot != null && slot.getSlotIndex() == slotIndex) {
                return player;
            }
        }

        throw Exceptions.newIllegalStateException("The game has no player in the slot {0}.", slotIndex);
    }

    private @NotNull String describeUnits(@NotNull Game game, @NotNull Player owner) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        Map<String, Integer> counts = new TreeMap<>();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findOwner() == owner) {
                counts.merge(unit.findType().getId().getName(), 1, Integer::sum);
            }
        }

        return counts.toString();
    }

    private int countOwned(@NotNull Game game, @NotNull Player owner, @NotNull String type) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        int count = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findOwner() == owner && unit.findType().getId().getName().equals(type)) {
                count++;
            }
        }

        return count;
    }
}
