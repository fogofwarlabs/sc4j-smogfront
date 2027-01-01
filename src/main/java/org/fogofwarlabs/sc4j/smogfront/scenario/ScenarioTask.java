package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.action.PlayerActions;
import org.fogofwarlabs.sc4j.engine.animation.system.AnimationSystem;
import org.fogofwarlabs.sc4j.engine.animation.system.VisualState;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.command.CommandInput;
import org.fogofwarlabs.sc4j.engine.command.CommandOutput;
import org.fogofwarlabs.sc4j.engine.content.type.AnimationKind;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.mod.*;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.animation.UnitAnimationBinding;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignLibrary;
import org.fogofwarlabs.sc4j.smogfront.cheat.Cheat;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatCommandType;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatSystem;
import org.fogofwarlabs.sc4j.smogfront.combat.SentryBehavior;
import org.fogofwarlabs.sc4j.smogfront.combat.ShotRecords;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Runs scripted situations of the rules headless ({@value #NAME}): each puts units down in a game of its own ({@link ScenarioField}), gives
 * them orders as a player gives them, runs the game and logs positions and counts. Its arguments:
 * {@snippet lang = "text":
 * --name <scenario>   the situation to run (default: every situation in turn)
 * --seed <number>     the seed of the game's random generator (default 1)
 * --record <file>     writes the replay of the game of tier3-replay, team-game, vent-replay, runner-replay,
 *                     seal-replay, baron-replay, hunt-replay or campaign-replay
 *}
 * The situations: {@code group}, {@code cross}, {@code gap}, {@code detour}, {@code crawler}, {@code mining}, {@code husk-empty},
 * {@code worker-group}, {@code side-husk}, {@code side-dome}, {@code side-crawler}, {@code side-shared}, {@code side-stack}, {@code build},
 * {@code attack-ground}, {@code plain-move}, {@code raid}, {@code rifle}, {@code leash}, {@code fight-back}, {@code target-priority},
 * {@code step-out}, {@code walled}, {@code exit}, {@code rally}, {@code faber}, {@code faber-queue}, {@code faber-blocked}, {@code cheats},
 * {@code cheat-lose} and {@code cheats-two-persons}, those of the work of the units ({@link WorkScenarios#NAMES}, {@link WorkScenarios#LATE_NAMES}),
 * those of the traffic of the units ({@link TrafficScenarios#NAMES}), those of the smog ({@link SmogScenarios#NAMES}), those of the way of the units
 * past buildings and standing units ({@link MovementScenarios#NAMES}) and those of the spacing of the drop-offs from the Husks
 * ({@link SpacingScenarios#NAMES}), those of the Caligo ({@link CaligoScenarios#NAMES}), those of the attack order on units that are no enemies
 * ({@link ForceAttackScenarios#NAMES}), those of the target of a unit when an enemy that can fire back is out of weapon range
 * ({@link TargetScenarios#NAMES}), those of the paths of units by their size and the spreading of air units at rest ({@link PathScenarios#NAMES}),
 * those of team games ({@link TeamScenarios#NAMES} and {@value TeamScenarios#GAME}, a game of computer players in two teams that can be recorded),
 * those of tier 3 ({@link Tier3Scenarios#NAMES} and {@value Tier3Scenarios#REPLAY}, a game played through commands that can be recorded),
 * those of the triggers of custom maps ({@link TriggerScenarios#NAMES} and {@value TriggerScenarios#REPLAY}, a game of a custom map that can be
 * recorded), those of the custom map Pall Runner ({@link RunnerScenarios#NAMES} and {@value RunnerScenarios#REPLAY}, a race that can be recorded),
 * those of the custom map The Long Seal ({@link EscortScenarios#NAMES} and {@value EscortScenarios#REPLAY}, an escort that can be recorded),
 * those of the custom map Stack Barons ({@link BaronScenarios#NAMES} and {@value BaronScenarios#REPLAY}, a game that can be recorded),
 * those of the custom map Smog Hunt ({@link HuntScenarios#NAMES} and {@value HuntScenarios#REPLAY}, a game that can be recorded),
 * those of the campaign ({@link CampaignScenarios#NAMES} and {@value CampaignScenarios#REPLAY}, a mission with carried values that can be recorded),
 * the missions of the campaign from start to end ({@link MissionScenarios#NAMES}),
 * those of the map editor ({@link EditorScenarios#NAMES}, maps saved and opened again, edits taken back), and those of the trigger window
 * ({@link TriggerEditorScenarios#NAMES}). The situations whose name starts with {@code cheat} and does not end with {@code two-persons} run with a
 * computer player as the opponent, the others with a second person who gives no orders. Two runs of the same situation and seed log the same lines.
 */
public final class ScenarioTask implements ModTask {
    /**
     * The name of the task.
     */
    public static final @NotNull String NAME = "scenario";

    /**
     * The option that names the situation.
     */
    public static final @NotNull String NAME_OPTION = "--name";
    /**
     * The option that gives the seed.
     */
    public static final @NotNull String SEED_OPTION = "--seed";
    /**
     * The option that names the file the replay of a situation that can be recorded is written to.
     */
    public static final @NotNull String RECORD_OPTION = "--record";

    private static final int TICKS_PER_MINUTE = 1200;
    private static final int SETTLE_TICKS = 40;
    private static final int REST_TICKS = 40;
    private static final int VEHICLE_REST_TICKS = 60;
    private static final int NEAR_DISTANCE = 120;
    private static final int HUSK_RANGE = 2000;

    private static final int TRAIN_LIMIT = 600;
    private static final int VEHICLE_LIMIT = 900;
    private static final int BUILD_LIMIT = 1200;
    private static final int SWITCH_LIMIT = 1200;

    private static final int TRAIN_ALLOY = 2000;
    private static final int BUILD_ALLOY = 1000;
    private static final int FABER_ALLOY = 1000;
    private static final int CHEAT_RICH = 5000;

    private static final int GROUP_TARGET_X = 1400;
    private static final int GROUP_TARGET_Y = 1150;

    private static final int CROSS_WEST_X = 1040;
    private static final int CROSS_EAST_X = 1440;
    private static final int CROSS_Y = 1160;

    private static final int DETOUR_WARDEN_X = 1400;
    private static final int DETOUR_WARDEN_Y = 500;
    private static final int DETOUR_CRAWLER_X = 1500;
    private static final int DETOUR_CRAWLER_Y = 800;

    private static final int ATTACK_TARGET_X = 1800;
    private static final int ATTACK_TARGET_Y = 1160;

    private static final int PASS_TARGET_X = 1600;
    private static final int PASS_Y = 1150;

    private static final int WORKER_TARGET_X = 700;
    private static final int WORKER_TARGET_Y = 420;

    private static final int POST_X = 1000;
    private static final int POST_Y = 1150;

    private static final int HABITAT_X = 688;
    private static final int HABITAT_Y = 688;

    private static final int SIDE_X = 1392;
    private static final int SIDE_Y = 1168;
    private static final int SIDE_DISTANCE = 256;
    private static final int SIDE_TICKS = 600;
    private static final int SIDE_ROW_STEP = 30;
    private static final int SIDE_HUSK_RANGE = 4000;
    private static final int SIDE_HUSK_ALLOY = 1500;

    private static final int @NotNull [] SIDE_OFFSETS_X = {0, SIDE_DISTANCE, 0, -SIDE_DISTANCE};
    private static final int @NotNull [] SIDE_OFFSETS_Y = {-SIDE_DISTANCE, 0, SIDE_DISTANCE, 0};

    private static final @NotNull List<@NotNull String> SIDE_NAMES = List.of("north", "east", "south", "west");

    private static final @NotNull String CHEAT_PREFIX = "cheat";
    private static final @NotNull String TWO_PERSONS_SUFFIX = "two-persons";

    private static final @NotNull List<@NotNull String> OWN_NAMES = List.of("group", "cross", "gap", "detour", "crawler", "mining", "husk-empty",
                                                                            "worker-group", "side-husk", "side-dome", "side-crawler",
                                                                            "side-shared", "side-stack", "build", "attack-ground",
                                                                            "plain-move", "raid", "rifle", "leash", "fight-back",
                                                                            "target-priority", "step-out", "walled", "exit", "rally", "faber",
                                                                            "faber-queue", "faber-blocked", "cheats", "cheat-lose",
                                                                            "cheats-two-persons");
    private static final @NotNull List<@NotNull String> SCENARIOS;

    static {
        List<String> scenarios = new ArrayList<>(OWN_NAMES);

        scenarios.addAll(WorkScenarios.NAMES);
        scenarios.addAll(TrafficScenarios.NAMES);
        scenarios.addAll(WorkScenarios.LATE_NAMES);
        scenarios.addAll(SmogScenarios.NAMES);
        scenarios.addAll(MovementScenarios.NAMES);
        scenarios.addAll(SpacingScenarios.NAMES);
        scenarios.addAll(CaligoScenarios.NAMES);
        scenarios.addAll(Tier3Scenarios.NAMES);
        scenarios.addAll(ForceAttackScenarios.NAMES);
        scenarios.addAll(TargetScenarios.NAMES);
        scenarios.addAll(TeamScenarios.NAMES);
        scenarios.addAll(PathScenarios.NAMES);
        scenarios.add(TeamScenarios.GAME);
        scenarios.add(Tier3Scenarios.REPLAY);
        scenarios.addAll(TriggerScenarios.NAMES);
        scenarios.add(TriggerScenarios.REPLAY);
        scenarios.addAll(RunnerScenarios.NAMES);
        scenarios.add(RunnerScenarios.REPLAY);
        scenarios.addAll(EscortScenarios.NAMES);
        scenarios.add(EscortScenarios.REPLAY);
        scenarios.addAll(BaronScenarios.NAMES);
        scenarios.add(BaronScenarios.REPLAY);
        scenarios.addAll(HuntScenarios.NAMES);
        scenarios.add(HuntScenarios.REPLAY);
        scenarios.addAll(CampaignScenarios.NAMES);
        scenarios.add(CampaignScenarios.REPLAY);
        scenarios.addAll(MissionScenarios.NAMES);
        scenarios.addAll(EditorScenarios.NAMES);
        scenarios.addAll(TriggerEditorScenarios.NAMES);

        SCENARIOS = List.copyOf(scenarios);
    }

    /**
     * Checks whether an animation is one of the shots of an engagement: the attack animation or one of the refire kinds.
     */
    private static boolean isAttacking(@Nullable AnimationKind kind) {
        return kind == AnimationKind.ATTACK || kind != null && (kind.getId().getName().equals(UnitAnimationBinding.REFIRE) ||
                                                                kind.getId().getName().equals(UnitAnimationBinding.REFIRE_AGAIN));
    }

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    private final @NotNull WorkScenarios work;
    private final @NotNull TrafficScenarios traffic;
    private final @NotNull SmogScenarios smog;
    private final @NotNull MovementScenarios movement;
    private final @NotNull SpacingScenarios spacing;
    private final @NotNull CaligoScenarios caligo;
    private final @NotNull Tier3Scenarios tier3;

    private final @NotNull ForceAttackScenarios forceAttack;
    private final @NotNull TargetScenarios targets;
    private final @NotNull TeamScenarios teams;
    private final @NotNull PathScenarios paths;
    private final @NotNull TriggerScenarios triggers;
    private final @NotNull RunnerScenarios runners;
    private final @NotNull EscortScenarios escorts;
    private final @NotNull BaronScenarios barons;
    private final @NotNull HuntScenarios hunts;
    private final @NotNull CampaignScenarios campaigns;
    private final @NotNull MissionScenarios missions;
    private final @NotNull EditorScenarios editor;
    private final @NotNull TriggerEditorScenarios triggerEditor;

    /**
     * Creates a {@link ScenarioTask} instance.
     *
     * @param content   the game's content
     * @param maps      the game's maps
     * @param campaigns the game's campaign files
     */
    public ScenarioTask(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps, @NotNull CampaignLibrary campaigns) {
        this.content = content;
        this.maps    = maps;

        this.work     = new WorkScenarios(content);
        this.traffic  = new TrafficScenarios(content);
        this.smog     = new SmogScenarios(content, maps);
        this.movement = new MovementScenarios(content);
        this.spacing  = new SpacingScenarios(content, maps);
        this.caligo   = new CaligoScenarios(content, maps);
        this.tier3    = new Tier3Scenarios(content);

        this.forceAttack   = new ForceAttackScenarios(content);
        this.targets       = new TargetScenarios(content);
        this.teams         = new TeamScenarios(content, maps);
        this.paths         = new PathScenarios(content);
        this.triggers      = new TriggerScenarios(content, maps);
        this.runners       = new RunnerScenarios(content, maps);
        this.escorts       = new EscortScenarios(content, maps);
        this.barons        = new BaronScenarios(content, maps);
        this.hunts         = new HuntScenarios(content, maps);
        this.campaigns     = new CampaignScenarios(content, maps, campaigns);
        this.missions      = new MissionScenarios(content, maps, campaigns);
        this.editor        = new EditorScenarios(content, maps);
        this.triggerEditor = new TriggerEditorScenarios(content, maps);
    }


    /**
     * @return the name of the task on the command line, such as {@code simulate}: lower case letters, digits and single hyphens
     */
    @Override
    public @NotNull String getName() {
        return NAME;
    }


    /**
     * Runs the task until it is done.
     * <p>
     * Runs the situation its arguments name, or every situation in turn, each in a game of its own on the game's first map.
     *
     * @param run     the mod's run: context, identity, game definition, games, resources, formats and services
     * @param request what the run is asked to start: a replay to play or a game to join
     * @throws ModException if the task refuses its arguments or the launch request, or fails
     */
    @Override
    public void run(@NotNull ModRun run, @NotNull LaunchRequest request) throws ModException {
        ProgramOptions arguments = run.getContext().getArguments().parseOptions(NAME, Set.of(NAME_OPTION, SEED_OPTION, RECORD_OPTION), Set.of());
        String name = arguments.find(NAME_OPTION);
        long seed = arguments.readLong(SEED_OPTION, 1L);

        if (name != null && !SCENARIOS.contains(name)) {
            throw ModException.create("The task {0} has no situation {1}; its situations are {2}.", NAME, name, SCENARIOS);
        }

        SmogfrontGames games = new SmogfrontGames(run.getGameDefinition(), this.content, this.maps);
        MapReference map = this.maps.getCatalog().getReferences().get(0);

        for (String scenario : SCENARIOS) {
            if (name != null && !name.equals(scenario)) {
                continue;
            }

            boolean computer = scenario.startsWith(CHEAT_PREFIX) && !scenario.endsWith(TWO_PERSONS_SUFFIX);
            List<String> lines = new ArrayList<>();

            if (scenario.equals(Tier3Scenarios.REPLAY)) {
                this.tier3.runReplay(run, games, map, seed, arguments.findSaveFile(RECORD_OPTION), lines);
            } else if (scenario.equals(TeamScenarios.GAME)) {
                this.teams.runGame(run, games, seed, arguments.findSaveFile(RECORD_OPTION), lines);
            } else if (TeamScenarios.NAMES.contains(scenario)) {
                this.teams.run(scenario, games, seed, lines);
            } else if (scenario.equals(TriggerScenarios.REPLAY)) {
                this.triggers.runReplay(run, games, seed, arguments.findSaveFile(RECORD_OPTION), lines);
            } else if (TriggerScenarios.NAMES.contains(scenario)) {
                this.triggers.run(scenario, games, seed, lines);
            } else if (scenario.equals(RunnerScenarios.REPLAY)) {
                this.runners.runReplay(run, games, seed, arguments.findSaveFile(RECORD_OPTION), lines);
            } else if (RunnerScenarios.NAMES.contains(scenario)) {
                this.runners.run(scenario, games, seed, lines);
            } else if (scenario.equals(EscortScenarios.REPLAY)) {
                this.escorts.runReplay(run, games, seed, arguments.findSaveFile(RECORD_OPTION), lines);
            } else if (EscortScenarios.NAMES.contains(scenario)) {
                this.escorts.run(scenario, games, seed, lines);
            } else if (scenario.equals(BaronScenarios.REPLAY)) {
                this.barons.runReplay(run, games, seed, arguments.findSaveFile(RECORD_OPTION), lines);
            } else if (BaronScenarios.NAMES.contains(scenario)) {
                this.barons.run(scenario, games, seed, lines);
            } else if (scenario.equals(HuntScenarios.REPLAY)) {
                this.hunts.runReplay(run, games, seed, arguments.findSaveFile(RECORD_OPTION), lines);
            } else if (HuntScenarios.NAMES.contains(scenario)) {
                this.hunts.run(scenario, games, seed, lines);
            } else if (scenario.equals(CampaignScenarios.REPLAY)) {
                this.campaigns.runReplay(run, games, seed, arguments.findSaveFile(RECORD_OPTION), lines);
            } else if (CampaignScenarios.NAMES.contains(scenario)) {
                this.campaigns.run(scenario, run.getContext().getFiles(), games, seed, lines);
            } else if (MissionScenarios.NAMES.contains(scenario)) {
                this.missions.run(scenario, games, seed, lines);
            } else if (EditorScenarios.NAMES.contains(scenario)) {
                this.editor.run(scenario, lines);
            } else if (TriggerEditorScenarios.NAMES.contains(scenario)) {
                this.triggerEditor.run(scenario, run.getContext(), lines);
            } else {
                this.runScenario(scenario, new ScenarioField(games, this.content, this.maps, map, seed,
                                                             computer ? ControllerKind.COMPUTER : ControllerKind.HUMAN), lines);
            }

            for (String line : lines) {
                run.getContext().getLogger().info("SCENARIO {0}: {1}", scenario, line);
            }
        }
    }

    private void runScenario(@NotNull String scenario, @NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        switch (scenario) {
            case "group" -> this.runGroup(field, lines);
            case "cross" -> this.runCross(field, lines);
            case "gap" -> this.runGap(field, lines);
            case "detour" -> this.runDetour(field, lines);
            case "crawler" -> this.runCrawler(field, lines);
            case "mining" -> this.runMining(field, lines);
            case "husk-empty" -> this.runHuskEmpty(field, lines);
            case "worker-group" -> this.runWorkerGroup(field, lines);
            case "side-husk" -> this.runSides(field, lines, "husk", false);
            case "side-dome" -> this.runSides(field, lines, "dome", false);
            case "side-crawler" -> this.runSides(field, lines, "crawler", false);
            case "side-shared" -> this.runSides(field, lines, "husk", true);
            case "side-stack" -> this.runStackSides(field, lines);
            case "build" -> this.runBuild(field, lines);
            case "attack-ground" -> this.runAttackGround(field, lines);
            case "plain-move" -> this.runPlainMove(field, lines);
            case "raid" -> this.runRaid(field, lines);
            case "rifle" -> this.runRifle(field, lines);
            case "leash" -> this.runLeash(field, lines);
            case "fight-back" -> this.runFightBack(field, lines);
            case "target-priority" -> this.runTargetPriority(field, lines);
            case "step-out" -> this.runStepOut(field, lines, false);
            case "walled" -> this.runStepOut(field, lines, true);
            case "exit" -> this.runExit(field, lines);
            case "rally" -> this.runRally(field, lines);
            case "faber" -> this.runFaber(field, lines);
            case "faber-queue" -> this.runFaberQueue(field, lines);
            case "faber-blocked" -> this.runFaberBlocked(field, lines);
            case "cheats" -> this.runCheats(field, lines);
            case "cheat-lose" -> this.runCheatLose(field, lines);
            case "cheats-two-persons" -> this.runCheatsRefused(field, lines);
            default -> {
                if (TrafficScenarios.NAMES.contains(scenario)) {
                    this.traffic.run(scenario, field, lines);
                } else if (SmogScenarios.NAMES.contains(scenario)) {
                    this.smog.run(scenario, field, lines);
                } else if (MovementScenarios.NAMES.contains(scenario)) {
                    this.movement.run(scenario, field, lines);
                } else if (SpacingScenarios.NAMES.contains(scenario)) {
                    this.spacing.run(scenario, field, lines);
                } else if (CaligoScenarios.NAMES.contains(scenario)) {
                    this.caligo.run(scenario, field, lines);
                } else if (Tier3Scenarios.NAMES.contains(scenario)) {
                    this.tier3.run(scenario, field, lines);
                } else if (ForceAttackScenarios.NAMES.contains(scenario)) {
                    this.forceAttack.run(scenario, field, lines);
                } else if (TargetScenarios.NAMES.contains(scenario)) {
                    this.targets.run(scenario, field, lines);
                } else if (PathScenarios.NAMES.contains(scenario)) {
                    this.paths.run(scenario, field, lines);
                } else {
                    this.work.run(scenario, field, lines);
                }
            }
        }
    }

    /**
     * Sends 24 Wardens to one point and reports when they came to rest, how many pairs of them overlap and how far the farthest stands from
     * the point.
     */
    private void runGroup(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        List<Unit> units = field.spawnBlock(field.getSeren(), "warden", 24, 6, 1000, 1050, 40);

        field.run(SETTLE_TICKS);
        field.orderAll(units, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(GROUP_TARGET_X, GROUP_TARGET_Y));

        int restTick = field.runUntilRest(units, REST_TICKS, 1200);

        lines.add("24 wardens to 1400,1150: at rest after " + restTick + " ticks, overlapping pairs " + field.countOverlaps(units, 0) +
                  ", pairs overlapping more than 2 " + field.countOverlaps(units, 2) + ", farthest " +
                  field.findLargestDistance(units, GROUP_TARGET_X, GROUP_TARGET_Y) + ", idle " +
                  field.countOrder(units, orders.getType(StandardOrder.GUARD)));
    }

    /**
     * Sends two groups of 12 Wardens of one player to each other's place and reports how many arrived.
     */
    private void runCross(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        List<Unit> west = field.spawnBlock(field.getSeren(), "warden", 12, 3, 1000, 1100, 40);
        List<Unit> east = field.spawnBlock(field.getSeren(), "warden", 12, 3, 1400, 1100, 40);
        List<Unit> all = new ArrayList<>(west);

        all.addAll(east);
        field.run(SETTLE_TICKS);
        field.orderAll(west, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(CROSS_EAST_X, CROSS_Y));
        field.orderAll(east, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(CROSS_WEST_X, CROSS_Y));

        int restTick = field.runUntilRest(all, REST_TICKS, 1600);

        lines.add("two groups of 12 through each other: at rest after " + restTick + " ticks, west group near its point " +
                  field.countNear(west, CROSS_EAST_X, CROSS_Y, NEAR_DISTANCE) + "/12, east group near its point " +
                  field.countNear(east, CROSS_WEST_X, CROSS_Y, NEAR_DISTANCE) + "/12, overlapping pairs " + field.countOverlaps(all, 0));
    }

    /**
     * Sends 12 Wardens through a gap of two cells in a wall and reports how many arrived.
     */
    private void runGap(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();

        field.block(1200, 800, 1231, 1119);
        field.block(1200, 1184, 1231, 1500);

        List<Unit> units = field.spawnBlock(field.getSeren(), "warden", 12, 3, 1000, 1100, 40);

        field.run(SETTLE_TICKS);
        field.orderAll(units, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(GROUP_TARGET_X, GROUP_TARGET_Y));

        int restTick = field.runUntilRest(units, REST_TICKS, 2400);

        lines.add("12 wardens through a gap of 2 cells: at rest after " + restTick + " ticks, near the point " +
                  field.countNear(units, GROUP_TARGET_X, GROUP_TARGET_Y, NEAR_DISTANCE) + "/12, overlapping pairs " + field.countOverlaps(units, 0) +
                  ", pairs overlapping more than 2 " + field.countOverlaps(units, 2));
    }

    /**
     * Sends a Warden and a packed Crawler to a point behind a long wall, each by a way that first leads away from the point, and reports
     * whether they arrived.
     */
    private void runDetour(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();

        field.block(1200, 0, 1231, 1500);

        Unit warden = field.spawn(field.getSeren(), "warden", 1100, 500);
        Unit crawler = field.spawn(field.getFaber(), "crawler-packed", 1000, 800);

        field.run(20);
        field.order(warden, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(DETOUR_WARDEN_X, DETOUR_WARDEN_Y));
        field.order(crawler, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(DETOUR_CRAWLER_X, DETOUR_CRAWLER_Y));

        int restTick = field.runUntilRest(List.of(warden, crawler), VEHICLE_REST_TICKS, 6000);

        lines.add("around a wall that ends 1000 below: at rest after " + restTick + " ticks, warden " +
                  field.getDistance(warden, DETOUR_WARDEN_X, DETOUR_WARDEN_Y) + " from its point, packed crawler " +
                  field.getDistance(crawler, DETOUR_CRAWLER_X, DETOUR_CRAWLER_Y) + " from its point, " +
                  field.describe(warden) + " " + field.describe(crawler));
    }

    /**
     * Sends a packed Crawler from one base to the other and reports whether it arrived.
     */
    private void runCrawler(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Unit crawler = field.spawn(field.getFaber(), "crawler-packed", 2400, 2400);

        field.run(20);
        lines.add("order " + field.order(crawler, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(700, 700)));

        int restTick = field.runUntilRest(List.of(crawler), VEHICLE_REST_TICKS, 12000);

        lines.add("packed crawler 2400,2400 to 700,700: at rest after " + restTick + " ticks, " + field.describe(crawler));
    }

    /**
     * Lets eight Tenders gather for three minutes and reports the alloy gathered per minute and the workers found without work.
     */
    private void runMining(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        EconomySystem economy = field.getGame().getSystem(EconomySystem.KEY);
        HarvestSystem harvest = field.getGame().getSystem(HarvestSystem.KEY);

        field.spawnBlock(field.getSeren(), "tender", 4, 4, 380, 560, 30);

        List<Unit> workers = field.findUnits(field.getSeren(), "tender");
        Unit dome = field.findUnits(field.getSeren(), "dome").get(0);
        Unit husk = harvest.findResourceContainer(this.content.getAlloy(), dome.getPositionX(), dome.getPositionY(), HUSK_RANGE, UnitFilter.ANY);
        int idleSamples = 0;

        field.run(1);

        int startAlloy = economy.getAmount(field.getSeren(), this.content.getAlloy());
        int autonomous = field.countOrder(workers, orders.getType(StandardOrder.GATHER)) +
                         field.countOrder(workers, orders.getType(StandardOrder.RETURN_RESOURCES));

        if (husk != null && autonomous < workers.size()) {
            field.orderAll(workers, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(husk));
        }

        for (int minute = 1; minute <= 3; minute++) {
            for (int tick = 0; tick < TICKS_PER_MINUTE; tick++) {
                field.run(1);
                idleSamples += field.countOrder(workers, orders.getType(StandardOrder.IDLE));
            }

            lines.add("minute " + minute + ": alloy " + (economy.getAmount(field.getSeren(), this.content.getAlloy()) - startAlloy));
        }

        lines.add(workers.size() + " tenders, " + autonomous + " gathering by themselves after the first tick: alloy per minute " +
                  (economy.getAmount(field.getSeren(), this.content.getAlloy()) - startAlloy) / 3 + ", idle worker ticks " + idleSamples);
    }

    /**
     * Sends four Wardens with an attack order on the ground past three unarmed enemy vehicles that stand off the straight line and inside
     * the acquisition range, and reports which of them were attacked.
     */
    private void runAttackGround(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        List<Unit> units = field.spawnBlock(field.getSeren(), "warden", 4, 2, 900, 1140, 40);
        List<Unit> enemies = List.of(field.spawn(field.getFaber(), "picket-packed", 1100, 1010),
                                     field.spawn(field.getFaber(), "picket-packed", 1300, 1310),
                                     field.spawn(field.getFaber(), "picket-packed", 1500, 1010));

        field.run(20);
        field.orderAll(units, orders.getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(ATTACK_TARGET_X, ATTACK_TARGET_Y));

        int doneTick = field.runUntilDone(units, orders.getType(StandardOrder.ATTACK_MOVE), 6000);
        int attacked = 0;

        for (Unit enemy : enemies) {
            if (!enemy.isInGame() || combat.getHitPoints(enemy) < combat.getMaximumHitPoints(enemy)) {
                attacked++;
            }
        }

        lines.add("attack on the ground past three enemies off the line: attacked " + attacked + "/3, order done after " + doneTick +
                  " ticks, near the point " + field.countNear(units, ATTACK_TARGET_X, ATTACK_TARGET_Y, NEAR_DISTANCE) +
                  "/4, overlapping pairs " + field.countOverlaps(units, 0));
    }

    /**
     * Sends a Warden with a move order past an unarmed enemy vehicle and reports whether it stopped on the way.
     */
    private void runPlainMove(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        Unit unit = field.spawn(field.getSeren(), "warden", 900, PASS_Y);
        Unit enemy = field.spawn(field.getFaber(), "picket-packed", 1200, 1050);

        field.run(20);
        field.order(unit, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(PASS_TARGET_X, PASS_Y));

        int stoppedTicks = 0;
        int ticks = 0;

        while (ticks < 1200 && Math.abs(unit.getPositionX() - PASS_TARGET_X) > 40) {
            int x = unit.getPositionX();

            field.run(1);
            ticks++;

            if (ticks > 10 && unit.getPositionX() == x) {
                stoppedTicks++;
            }
        }

        lines.add("move past an enemy: arrived after " + ticks + " ticks, ticks without progress " + stoppedTicks + ", enemy hit points " +
                  combat.getHitPoints(enemy) + "/" + combat.getMaximumHitPoints(enemy) + ", " + field.describe(unit));
    }

    /**
     * Empties the Husk the workers of the start gather from and reports where they gather afterwards.
     */
    private void runHuskEmpty(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        HarvestSystem harvest = field.getGame().getSystem(HarvestSystem.KEY);
        List<Unit> workers = field.findUnits(field.getSeren(), "tender");

        field.run(100);

        Unit husk = harvest.findGatherTarget(workers.get(0));
        int idleSamples = 0;
        int onEmpty = 0;

        if (husk == null) {
            lines.add("the first worker gathers from no husk");

            return;
        }

        harvest.setResources(husk, this.content.getAlloy(), 8);

        for (int tick = 0; tick < 600; tick++) {
            field.run(1);
            idleSamples += field.countOrder(workers, orders.getType(StandardOrder.IDLE));
        }

        for (Unit worker : workers) {
            if (harvest.findGatherTarget(worker) == husk) {
                onEmpty++;
            }
        }

        lines.add("husk at " + husk.getPositionX() + "," + husk.getPositionY() + " emptied: in the game " + husk.isInGame() + ", workers " +
                  workers.size() + ", gathering or returning " +
                  (field.countOrder(workers, orders.getType(StandardOrder.GATHER)) +
                   field.countOrder(workers, orders.getType(StandardOrder.RETURN_RESOURCES))) +
                  ", still on the empty husk " + onEmpty + ", idle worker ticks " + idleSamples);
    }

    /**
     * Sends the four gathering workers of the start to one point and reports where they came to rest.
     */
    private void runWorkerGroup(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        List<Unit> workers = field.findUnits(field.getSeren(), "tender");

        field.run(240);

        StringBuilder before = new StringBuilder();

        for (Unit worker : workers) {
            before.append(' ').append(worker.getPositionX()).append(',').append(worker.getPositionY());
        }

        field.orderAll(workers, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(WORKER_TARGET_X, WORKER_TARGET_Y));

        int restTick = field.runUntilRest(workers, REST_TICKS, 1200);
        StringBuilder after = new StringBuilder();

        for (Unit worker : workers) {
            after.append(' ').append(field.describe(worker));
        }

        lines.add("four gathering workers from" + before + " to 700,420: at rest after " + restTick + " ticks, farthest " +
                  field.findLargestDistance(workers, WORKER_TARGET_X, WORKER_TARGET_Y) + ", overlapping pairs " +
                  field.countOverlaps(workers, 0) + "," + after);
    }

    /**
     * Starts four workers north, east, south and west of an object they work at, a Husk to gather from or a drop-off to carry Alloy to, or
     * all four in a row west of it, and reports where each one stops and how far it walked against the gap between it and the object at
     * the start.
     */
    private void runSides(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, @NotNull String targetType, boolean row) {
        Game game = field.getGame();
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);
        OrderSystem orderSystem = game.getSystem(OrderSystem.KEY);
        UnitBounds bounds = game.getUnitBounds();
        StandardOrders orders = this.content.getOrders();
        boolean gathering = targetType.equals("husk");
        Player owner = targetType.equals("crawler") ? field.getFaber() : field.getSeren();
        Unit husk = harvest.findResourceContainer(this.content.getAlloy(), SIDE_X, SIDE_Y, SIDE_HUSK_RANGE, UnitFilter.ANY);
        Player huskOwner = husk != null ? husk.findOwner() : null;

        if (husk == null || huskOwner == null) {
            throw Exceptions.newIllegalStateException("The map has no Husk with an owner.");
        }

        field.run(2);

        Unit target = field.spawn(gathering ? huskOwner : owner, targetType, SIDE_X, SIDE_Y);
        List<Unit> workers = new ArrayList<>();

        if (gathering) {
            harvest.setResources(target, this.content.getAlloy(), SIDE_HUSK_ALLOY);
        }

        for (int side = 0; side < SIDE_NAMES.size(); side++) {
            int offsetX = row ? -SIDE_DISTANCE - side * SIDE_ROW_STEP : SIDE_OFFSETS_X[side];
            int offsetY = row ? 0 : SIDE_OFFSETS_Y[side];
            Unit worker = field.spawn(owner, owner == field.getFaber() ? "gleaner" : "tender", SIDE_X + offsetX, SIDE_Y + offsetY);

            workers.add(worker);

            if (gathering) {
                field.order(worker, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(target));
            } else {
                boolean carrying = false;

                harvest.setGatherTarget(worker, husk);

                while (!carrying) {
                    carrying = harvest.gather(worker, husk);
                }

                orderSystem.assignOrder(worker, orders.getType(StandardOrder.RETURN_RESOURCES), OrderTarget.NONE);
            }
        }

        double[] walked = new double[workers.size()];
        int[] startX = new int[workers.size()];
        int[] startY = new int[workers.size()];
        int[] stopX = new int[workers.size()];
        int[] stopY = new int[workers.size()];
        int[] stopTick = new int[workers.size()];
        int[] startGap = new int[workers.size()];
        boolean[] done = new boolean[workers.size()];

        for (int index = 0; index < workers.size(); index++) {
            startX[index] = workers.get(index).getPositionX();
            startY[index] = workers.get(index).getPositionY();
            stopX[index]  = startX[index];
            stopY[index]  = startY[index];

            startGap[index] = bounds.getGap(workers.get(index), target);
        }

        for (int tick = 1; tick <= SIDE_TICKS; tick++) {
            field.run(1);

            for (int index = 0; index < workers.size(); index++) {
                Unit worker = workers.get(index);

                if (done[index]) {
                    continue;
                }

                if (gathering == harvest.getCarriedAmount(worker) > 0) {
                    done[index] = true;

                    continue;
                }

                if (worker.getPositionX() != stopX[index] || worker.getPositionY() != stopY[index]) {
                    walked[index] += Math.hypot(worker.getPositionX() - stopX[index], worker.getPositionY() - stopY[index]);
                    stopX[index]    = worker.getPositionX();
                    stopY[index]    = worker.getPositionY();
                    stopTick[index] = tick;
                }
            }
        }

        for (int index = 0; index < workers.size(); index++) {
            String side = (stopY[index] < bounds.getTop(target) ? "north" : stopY[index] > bounds.getBottom(target) ? "south" : "") +
                          (stopX[index] < bounds.getLeft(target) ? "west" : stopX[index] > bounds.getRight(target) ? "east" : "");
            String start = row ? index + 1 + " of a row in the west" : "from the " + SIDE_NAMES.get(index);

            lines.add(targetType + ", worker " + start + ": " + (done[index] ? "worked" : "did not work") + " at " + (stopX[index] - SIDE_X) +
                      "," + (stopY[index] - SIDE_Y) + " from its middle (" + side + " side) after " + stopTick[index] +
                      " ticks, walked " + Math.round(walked[index]) + ", gap at the start " + startGap[index]);
        }
    }

    /**
     * Starts four Tenders north, east, south and west of a Stack with the order to shut it down, and reports where each one stands when
     * the Stack is stopped.
     */
    private void runStackSides(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        DeviceSystem devices = game.getSystem(DeviceSystem.KEY);
        UnitBounds bounds = game.getUnitBounds();
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        UnitType stackType = field.getType("stack");
        Unit stack = null;

        for (Unit unit = pool.findFirstUsed(); unit != null && stack == null; unit = pool.findNextUsed(unit)) {
            if (unit.findType() == stackType) {
                stack = unit;
            }
        }

        if (stack == null) {
            throw Exceptions.newIllegalStateException("The map has no Stack.");
        }

        field.run(2);

        List<Unit> workers = new ArrayList<>();

        for (int side = 0; side < SIDE_NAMES.size(); side++) {
            Unit worker = field.spawn(field.getSeren(), "tender", stack.getPositionX() + SIDE_OFFSETS_X[side],
                                      stack.getPositionY() + SIDE_OFFSETS_Y[side]);

            workers.add(worker);
            lines.add("shutdown order of the worker in the " + SIDE_NAMES.get(side) + " " +
                      field.order(worker, devices.getShutdownOrder(), OrderTarget.ofUnit(stack)));
        }

        int ticks = 0;

        while (ticks < SIDE_TICKS && !devices.isStopped(stack)) {
            field.run(1);
            ticks++;
        }

        for (int index = 0; index < workers.size(); index++) {
            Unit worker = workers.get(index);
            String side = (worker.getPositionY() < bounds.getTop(stack) ? "north" : worker.getPositionY() > bounds.getBottom(stack) ? "south" : "") +
                          (worker.getPositionX() < bounds.getLeft(stack) ? "west" : worker.getPositionX() > bounds.getRight(stack) ? "east" : "");

            lines.add("stack stopped " + devices.isStopped(stack) + " after " + ticks + " ticks: the worker from the " + SIDE_NAMES.get(index) +
                      " stands at " + (worker.getPositionX() - stack.getPositionX()) + "," + (worker.getPositionY() - stack.getPositionY()) +
                      " from its middle (" + side + " side), gap " + bounds.getGap(worker, stack));
        }
    }

    /**
     * Lets a gathering Tender build a Habitat on a site where six idle Wardens stand and reports whether the Wardens left the site and
     * what the Tender does when the building is done.
     */
    private void runBuild(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        HarvestSystem harvest = field.getGame().getSystem(HarvestSystem.KEY);
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);
        Unit worker = field.findUnits(field.getSeren(), "tender").get(0);
        List<Unit> wardens = field.spawnBlock(field.getSeren(), "warden", 6, 3, 658, 672, 30);

        field.setAlloy(field.getSeren(), BUILD_ALLOY);
        field.run(100);

        Unit husk = harvest.findGatherTarget(worker);
        String start = worker.getPositionX() + "," + worker.getPositionY();

        lines.add("build order " + field.build(worker, "habitat", HABITAT_X, HABITAT_Y) + ", wardens on the site " + wardens.size());

        Unit habitat = field.runUntilNew(field.getSeren(), "habitat", BUILD_LIMIT);

        if (habitat == null) {
            lines.add("no habitat was placed, " + field.describe(worker));

            return;
        }

        int placedTick = field.getTick();

        lines.add("the worker came from " + start + " and stood at " + worker.getPositionX() + "," + worker.getPositionY() +
                  " when it placed the habitat");
        field.run(100);
        lines.add("habitat placed at " + habitat.getPositionX() + "," + habitat.getPositionY() + " in tick " + placedTick +
                  ": wardens overlapping it 100 ticks later " + field.countOverlapping(wardens, habitat) + ", overlapping pairs of wardens " +
                  field.countOverlaps(wardens, 0) + ", wardens idle " + field.countOrder(wardens, orders.getType(StandardOrder.GUARD)));

        int doneTick = 0;

        while (doneTick < BUILD_LIMIT && !habitat.isComplete()) {
            field.run(1);
            doneTick++;
        }

        field.run(5);

        OrderType order = orderSystem.findOrderType(worker);

        lines.add("habitat complete " + habitat.isComplete() + ": the worker's order is " + (order != null ? order.getId().getName() : "none") +
                  ", on the husk it gathered before " + (husk != null && harvest.findGatherTarget(worker) == husk) + ", gap to the habitat " +
                  field.getGame().getUnitBounds().getGap(worker, habitat) + ", " + field.describe(worker));
    }

    /**
     * Sends two Wardens with an attack order on the ground from one base into the other, where the workers of the opponent gather, and
     * reports what they do there every 250 ticks.
     */
    private void runRaid(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        List<Unit> wardens = field.spawnBlock(field.getSeren(), "warden", 2, 2, 800, 700, 40);
        Unit crawler = field.findUnits(field.getFaber(), "crawler").get(0);

        field.run(20);
        field.orderAll(wardens, this.content.getOrders().getType(StandardOrder.ATTACK_MOVE),
                       OrderTarget.ofPoint(crawler.getPositionX(), crawler.getPositionY()));

        for (int step = 1; step <= 14; step++) {
            field.run(250);

            StringBuilder line = new StringBuilder("tick " + field.getTick() + ":");

            for (Unit warden : wardens) {
                Unit target = warden.isInGame() ? orderSystem.findOrderTargetUnit(warden) : null;

                line.append(' ').append(field.describe(warden)).append(" target ").append(field.describe(target));
            }

            line.append(", gleaners left ").append(field.findUnits(field.getFaber(), "gleaner").size()).append(", crawler hit points ")
                .append(crawler.isInGame() ? combat.getHitPoints(crawler) / FixedPointUtils.ONE : 0);
            lines.add(line.toString());
        }
    }

    /**
     * Sends four Wardens with an attack order on the ground past an enemy Smelter close in front while four Runts fire at them from behind, and
     * reports every 25 ticks what the Wardens attack, how many of the four Runts are left and the hit points of the Smelter; two more Runts
     * come from behind while the Wardens attack the Smelter.
     */
    private void runTargetPriority(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        List<Unit> wardens = field.spawnBlock(field.getSeren(), "warden", 4, 2, 1000, 1130, 40);
        Unit smelter = field.spawn(field.getFaber(), "smelter", 1160, 1150);
        List<Unit> runts = field.spawnBlock(field.getFaber(), "runt", 4, 2, 820, 1130, 40);
        boolean[] gone = new boolean[runts.size()];

        field.orderAll(wardens, this.content.getOrders().getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(1500, 1150));

        for (int step = 1; step <= 12; step++) {
            if (step == 8) {
                lines.add("two more runts come from behind");
                field.spawnBlock(field.getFaber(), "runt", 2, 2, 900, 1150, 40);
            }

            field.run(25);

            StringBuilder line = new StringBuilder("tick " + field.getTick() + ": warden targets");

            for (Unit warden : wardens) {
                Unit target = warden.isInGame() ? orderSystem.findOrderTargetUnit(warden) : null;
                UnitType type = target != null ? target.findType() : null;

                line.append(' ').append(warden.isInGame() ? type != null ? type.getId().getName() : "none" : "dead");
            }

            int runtsLeft = 0;

            for (int index = 0; index < runts.size(); index++) {
                gone[index] |= !runts.get(index).isInGame();
                runtsLeft += gone[index] ? 0 : 1;
            }

            line.append(", runts left ").append(runtsLeft).append(", smelter hit points ")
                .append(smelter.isInGame() ? combat.getHitPoints(smelter) / FixedPointUtils.ONE : 0);
            lines.add(line.toString());
        }
    }

    /**
     * Lets a Warden fire at an unarmed enemy vehicle in range and reports the animation it plays at each shot, the ticks it plays no attack
     * animation between the shots, and how long it keeps attacking after the enemy left the game.
     */
    private void runRifle(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        VisualState visuals = game.getSystem(AnimationSystem.KEY).findVisuals(Unit.KIND);
        Unit warden = field.spawn(field.getSeren(), "warden", 1000, 1150);
        Unit enemy = field.spawn(field.getFaber(), "picket-packed", 1110, 1150);
        ShotRecords records = game.getSystem(ShotRecords.KEY);
        StringBuilder shots = new StringBuilder();
        int idleTicks = 0;
        int lastCount = 0;

        if (visuals == null) {
            throw Exceptions.newIllegalStateException("The game keeps no visuals of units.");
        }

        for (int tick = 0; tick < 130; tick++) {
            field.run(1);

            AnimationKind kind = visuals.findAnimationKind(warden);
            int count = records.getShotCount(warden);

            if (count != lastCount) {
                shots.append(' ').append(count).append(':').append(kind != null ? kind.getId().getName() : "none");
                lastCount = count;
            } else if (count > 0 && !isAttacking(kind)) {
                idleTicks++;
            }
        }

        lines.add("animation at each shot (shot:kind)" + shots + "; ticks without an attack animation between the shots " + idleTicks);

        game.getUnitLifecycle().remove(enemy, RemovalCause.REMOVED);

        int kept = 0;
        AnimationKind shown = visuals.findAnimationKind(warden);

        while (kept < 200 && isAttacking(shown)) {
            field.run(1);
            kept++;
            shown = visuals.findAnimationKind(warden);
        }

        lines.add("enemy gone: the warden keeps its attack animation for " + kept + " ticks, then plays " +
                  (shown != null ? shown.getId().getName() : "none"));
    }

    /**
     * Lets an idle Warden chase an unarmed enemy vehicle that drives away and reports how far it went from its post and where it ended.
     */
    private void runLeash(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        Unit warden = field.spawn(field.getSeren(), "warden", POST_X, POST_Y);

        field.run(5);

        Unit enemy = field.spawn(field.getFaber(), "caravan-packed", 1190, 1150);

        field.run(40);
        lines.add("enemy inside the acquisition range: enemy hit points " + combat.getHitPoints(enemy) + "/" + combat.getMaximumHitPoints(enemy) +
                  ", warden " + field.getDistance(warden, POST_X, POST_Y) + " from its post");
        field.order(enemy, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(2300, 1150));

        int farthest = 0;

        for (int tick = 0; tick < 900; tick++) {
            field.run(1);
            farthest = Math.max(farthest, field.getDistance(warden, POST_X, POST_Y));
        }

        lines.add("enemy drives away: warden went at most " + farthest + " from its post (acquisition range 224 + leash " +
                  SentryBehavior.LEASH + "), ends " + field.getDistance(warden, POST_X, POST_Y) + " from it, " + field.describe(warden) +
                  ", enemy in the game " + enemy.isInGame());
    }

    /**
     * Lets a set-up Zenith of the enemy, which has the sight of the Wardens, fire at six idle Wardens from outside their acquisition range and
     * reports whether they fought back.
     */
    private void runFightBack(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        List<Unit> wardens = field.spawnBlock(field.getSeren(), "warden", 6, 2, 1000, 1070, 80);

        field.getGame().getRelations().setSharedVision(field.getSeren(), field.getFaber(), true);
        field.run(5);

        Unit zenith = field.spawn(field.getFaber(), "zenith-set", 1400, 1150);
        int firstHitTick = -1;
        int ticks = 0;

        while (ticks < 1500 && zenith.isInGame()) {
            field.run(1);
            ticks++;

            if (firstHitTick < 0 && combat.getHitPoints(zenith) < combat.getMaximumHitPoints(zenith)) {
                firstHitTick = ticks;
            }
        }

        int alive = 0;

        for (Unit warden : wardens) {
            alive += warden.isInGame() ? 1 : 0;
        }

        lines.add("zenith 320 or more away from six wardens (acquisition range 224): first hit on the zenith in tick " + firstHitTick +
                  ", zenith in the game after " + ticks + " ticks " + zenith.isInGame() + ", wardens left " + alive + "/6");
    }

    /**
     * Lets a set-up Zenith of the enemy, which has the sight of the unit, fire at an idle unit that cannot get at it, beyond the leash or
     * behind a wall, and reports whether the unit stepped out of the Zenith's range.
     */
    private void runStepOut(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, boolean walled) {
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        Unit unit = field.spawn(field.getSeren(), walled ? "warden" : "bulwark", 1000, 1150);
        int zenithX = walled ? 1300 : 1430;

        if (walled) {
            field.block(1180, 1030, 1195, 1270);
            field.block(1420, 1030, 1435, 1270);
            field.block(1180, 1030, 1435, 1045);
            field.block(1180, 1255, 1435, 1270);
        }

        field.getGame().getRelations().setSharedVision(field.getSeren(), field.getFaber(), true);
        field.run(5);

        Unit zenith = field.spawn(field.getFaber(), "zenith-set", zenithX, 1150);
        int nearest = Integer.MAX_VALUE;

        for (int tick = 0; tick < 600; tick++) {
            field.run(1);
            nearest = Math.min(nearest, unit.isInGame() ? field.getDistance(unit, zenithX, 1150) : nearest);
        }

        int hitPoints = unit.isInGame() ? combat.getHitPoints(unit) : 0;

        field.run(600);
        lines.add((walled ? "warden and a zenith behind a wall" : "bulwark and a zenith beyond its leash") + " (zenith range 384): came as near as " +
                  nearest + ", ends " + (unit.isInGame() ? field.getDistance(unit, zenithX, 1150) : -1) + " away, hit points " +
                  (unit.isInGame() ? combat.getHitPoints(unit) : 0) + "/" + combat.getMaximumHitPoints(unit) + ", lost in the last 600 ticks " +
                  (hitPoints - (unit.isInGame() ? combat.getHitPoints(unit) : 0)) + ", zenith in the game " + zenith.isInGame() + ", " +
                  field.describe(unit));
    }

    /**
     * Lets the Dome train a Tender without rally point and with a rally point on each side, and reports where each Tender left the Dome.
     */
    private void runExit(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        PlayerActions actions = field.getGame().getPlayerActions();
        Unit dome = field.findUnits(field.getSeren(), "dome").get(0);
        String[] names = {"none", "north", "east", "south", "west"};
        int[] offsetsX = {0, 0, 600, 0, -400};
        int[] offsetsY = {0, -400, 0, 600, 0};

        field.setAlloy(field.getSeren(), TRAIN_ALLOY);

        for (int index = 0; index < names.length; index++) {
            if (index > 0) {
                actions.setRallyPoint(actions.getRequest(field.getSeren()), dome, dome.getPositionX() + offsetsX[index],
                                      dome.getPositionY() + offsetsY[index]);
            }

            field.train(dome, "tender");

            Unit made = field.runUntilNew(field.getSeren(), "tender", TRAIN_LIMIT);

            if (made == null) {
                lines.add("rally point " + names[index] + ": no tender was made");

                continue;
            }

            int exitX = made.getPositionX() - dome.getPositionX();
            int exitY = made.getPositionY() - dome.getPositionY();

            field.run(200);
            lines.add("rally point " + names[index] + ": the tender left the dome at " + exitX + "," + exitY +
                      " from its middle (box 79), 200 ticks later " + field.describe(made));
        }
    }

    /**
     * Lets the Dome train Tenders with its rally point on a Husk and on an own unit, and reports what each Tender does.
     */
    private void runRally(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        PlayerActions actions = field.getGame().getPlayerActions();
        HarvestSystem harvest = field.getGame().getSystem(HarvestSystem.KEY);
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);
        Unit dome = field.findUnits(field.getSeren(), "dome").get(0);
        Unit husk = harvest.findResourceContainer(this.content.getAlloy(), dome.getPositionX(), dome.getPositionY(), HUSK_RANGE, UnitFilter.ANY);
        Unit warden = field.spawn(field.getSeren(), "warden", 800, 600);

        field.setAlloy(field.getSeren(), TRAIN_ALLOY);

        if (husk == null) {
            lines.add("no husk near the dome");

            return;
        }

        actions.setRallyTarget(actions.getRequest(field.getSeren()), dome, husk);
        field.train(dome, "tender");

        Unit gatherer = field.runUntilNew(field.getSeren(), "tender", TRAIN_LIMIT);

        field.run(5);

        OrderType gathererOrder = gatherer != null ? orderSystem.findOrderType(gatherer) : null;
        Unit gathered = gatherer != null ? harvest.findGatherTarget(gatherer) : null;

        lines.add("rally point on a husk: the new tender's order is " + (gathererOrder != null ? gathererOrder.getId().getName() : "none") +
                  ", it gathers from a husk " + (gathered != null && harvest.getResourceAmount(gathered) > 0));

        actions.setRallyTarget(actions.getRequest(field.getSeren()), dome, warden);
        field.train(dome, "tender");

        Unit follower = field.runUntilNew(field.getSeren(), "tender", TRAIN_LIMIT);

        field.order(warden, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(1100, 900));
        field.run(400);

        OrderType followerOrder = follower != null ? orderSystem.findOrderType(follower) : null;

        lines.add("rally point on an own warden that then walks to 1100,900: the new tender's order is " +
                  (followerOrder != null ? followerOrder.getId().getName() : "none") + ", it is " +
                  (follower != null ? field.getDistance(follower, warden.getPositionX(), warden.getPositionY()) : -1) + " from the warden at " +
                  warden.getPositionX() + "," + warden.getPositionY());
    }

    /**
     * Orders the Crawler to make a Yard for a site where four idle Runts stand, and a Tap for a site away from and then next to a Stack, and
     * reports the cost, the refusal and where the vehicles deployed.
     */
    private void runFaber(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        DeploySites sites = field.getGame().getSystem(DeploySites.KEY);
        Unit crawler = field.findUnits(field.getFaber(), "crawler").get(0);
        List<Unit> runts = field.spawnBlock(field.getFaber(), "runt", 4, 2, 2280, 2420, 40);

        field.setAlloy(field.getFaber(), FABER_ALLOY);
        field.run(5);

        ActionVerdict verdict = field.order(crawler, this.content.getVehicleOrder(),
                                            OrderTarget.of(2304, 2432, null, field.getType("yard-packed")));

        lines.add("yard for the site 2304,2432: order " + verdict + ", refusal " + sites.getRefusal(crawler) + ", alloy 1000 -> " +
                  field.getAlloy(field.getFaber()) + ", queue " + field.getGame().getSystem(ProductionSystem.KEY).getQueueLength(crawler));

        Unit vehicle = field.runUntilNew(field.getFaber(), "yard-packed", VEHICLE_LIMIT);

        if (vehicle != null) {
            lines.add("vehicle made in tick " + field.getTick() + " at " + (vehicle.getPositionX() - crawler.getPositionX()) + "," +
                      (vehicle.getPositionY() - crawler.getPositionY()) + " from the crawler's middle (box 79), " + field.describe(vehicle));
        }

        Unit yard = field.runUntilNew(field.getFaber(), "yard", 1500);

        if (yard == null) {
            lines.add("no yard was deployed: " + field.describe(vehicle) + ", refusal " + (vehicle != null ? sites.getRefusal(vehicle) : -1));

            return;
        }

        int deployedTick = field.getTick();
        UnitBounds bounds = field.getGame().getUnitBounds();

        field.run(100);
        lines.add("yard deployed in tick " + deployedTick + ", middle of its collision box " +
                  (bounds.getLeft(yard) + bounds.getRight(yard) + 1) / 2 + "," + (bounds.getTop(yard) + bounds.getBottom(yard) + 1) / 2 +
                  ", runts overlapping it 100 ticks later " + field.countOverlapping(runts, yard) + "/4, overlapping pairs of runts " +
                  field.countOverlaps(runts, 0));

        int alloy = field.getAlloy(field.getFaber());

        verdict = field.order(crawler, this.content.getVehicleOrder(), OrderTarget.of(2400, 2800, null, field.getType("tap-packed")));
        field.run(2);
        lines.add("tap for a site away from a stack: order " + verdict + ", refusal " + sites.getRefusal(crawler) + ", alloy " + alloy + " -> " +
                  field.getAlloy(field.getFaber()));

        verdict = field.order(crawler, this.content.getVehicleOrder(), OrderTarget.of(2320, 2192, null, field.getType("tap-packed")));
        field.run(2);
        lines.add("tap for a site next to a stack: order " + verdict + ", refusal " + sites.getRefusal(crawler) + ", alloy " + alloy + " -> " +
                  field.getAlloy(field.getFaber()));

        Unit tap = field.runUntilNew(field.getFaber(), "tap", 2400);

        lines.add("tap deployed " + (tap != null) + " in tick " + field.getTick() + ", " + field.describe(tap));
    }

    /**
     * Orders the Crawler to make two Caravans for two sites, the second order queued behind the first, and reports where they deployed.
     */
    private void runFaberQueue(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Unit crawler = field.findUnits(field.getFaber(), "crawler").get(0);
        UnitType caravan = field.getType("caravan-packed");

        field.setAlloy(field.getFaber(), FABER_ALLOY);
        field.run(5);
        lines.add("first site 2400,2688: order " + field.order(crawler, this.content.getVehicleOrder(), OrderTarget.of(2400, 2688, null, caravan)) +
                  ", second site 2400,2560 next to it queued: order " +
                  field.order(crawler, this.content.getVehicleOrder(), OrderTarget.of(2400, 2560, null, caravan), true));
        field.run(5);
        lines.add("alloy 1000 -> " + field.getAlloy(field.getFaber()) + ", queue " +
                  field.getGame().getSystem(ProductionSystem.KEY).getQueueLength(crawler));

        for (int index = 0; index < 2; index++) {
            Unit deployed = field.runUntilNew(field.getFaber(), "caravan", 3000);

            lines.add("caravan " + (index + 1) + " deployed " + (deployed != null) + " in tick " + field.getTick() + ", " + field.describe(deployed));
        }
    }

    /**
     * Orders the Crawler to make a Caravan for a site that is taken when the vehicle arrives, and reports where it deployed.
     */
    private void runFaberBlocked(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        DeploySites sites = field.getGame().getSystem(DeploySites.KEY);
        Unit crawler = field.findUnits(field.getFaber(), "crawler").get(0);

        field.setAlloy(field.getFaber(), FABER_ALLOY);
        field.run(5);
        lines.add("site 2400,2432: order " + field.order(crawler, this.content.getVehicleOrder(),
                                                         OrderTarget.of(2400, 2432, null, field.getType("caravan-packed"))));

        Unit vehicle = field.runUntilNew(field.getFaber(), "caravan-packed", VEHICLE_LIMIT);

        field.spawn(field.getFaber(), "picket", 2400, 2432);

        Unit caravan = field.runUntilNew(field.getFaber(), "caravan", 2400);

        lines.add("a picket stands on the site when the vehicle arrives: caravan deployed " + (caravan != null) + " in tick " + field.getTick() +
                  ", " + field.describe(caravan != null ? caravan : vehicle) + ", refusal " + (vehicle != null ? sites.getRefusal(vehicle) : -1));
    }

    /**
     * Applies every cheat but the losing one for the person of a game against a computer player, each through its encoded command, and
     * reports what changed.
     */
    private void runCheats(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        CheatSystem cheats = game.getSystem(CheatSystem.KEY);
        EconomySystem economy = game.getSystem(EconomySystem.KEY);
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        Player seren = field.getSeren();
        Unit dome = field.findUnits(seren, "dome").get(0);
        Unit crawler = field.findUnits(field.getFaber(), "crawler").get(0);

        field.run(5);
        lines.add("cheats allowed " + cheats.isAllowed() + ", used " + cheats.isUsed());

        int alloy = field.getAlloy(seren);
        int condensate = economy.getAmount(seren, this.content.getCondensate());

        this.cheat(field, Cheat.ALLOY, 1000);
        this.cheat(field, Cheat.CONDENSATE, 500);
        lines.add("alloy " + alloy + " -> " + field.getAlloy(seren) + ", condensate " + condensate + " -> " +
                  economy.getAmount(seren, this.content.getCondensate()) + ", used " + cheats.isUsed());

        boolean seen = visibility.isVisible(seren, crawler.getPositionX(), crawler.getPositionY());
        boolean unitSeen = visibility.isUnitVisible(seren, crawler);

        this.cheat(field, Cheat.REVEAL, 0);
        lines.add("enemy base visible " + seen + " -> " + visibility.isVisible(seren, crawler.getPositionX(), crawler.getPositionY()) +
                  ", enemy crawler visible " + unitSeen + " -> " + visibility.isUnitVisible(seren, crawler));

        field.train(dome, "tender");

        int startTick = field.getTick();

        field.runUntilNew(seren, "tender", TRAIN_LIMIT);

        int plainTicks = field.getTick() - startTick;

        this.cheat(field, Cheat.FAST, 0);
        field.train(dome, "tender");

        startTick = field.getTick();

        field.runUntilNew(seren, "tender", TRAIN_LIMIT);
        lines.add("a tender trained in " + plainTicks + " ticks, in fast mode in " + (field.getTick() - startTick) + " ticks");

        Unit worker = field.findUnits(seren, "tender").get(0);

        field.build(worker, "habitat", HABITAT_X, HABITAT_Y);

        Unit habitat = field.runUntilNew(seren, "habitat", BUILD_LIMIT);
        int buildTicks = 0;

        while (habitat != null && buildTicks < BUILD_LIMIT && !habitat.isComplete()) {
            field.run(1);
            buildTicks++;
        }

        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);

        lines.add("a habitat (build time 400) built in fast mode in " + buildTicks + " ticks" +
                  (habitat != null ? ", hit points " + combat.getHitPoints(habitat) / FixedPointUtils.ONE + " of " +
                                     combat.getMaximumHitPoints(habitat) / FixedPointUtils.ONE : ""));

        if (habitat != null) {
            lines.add("a habitat lock-down (switch time 30) in fast mode: " + this.runSwitch(field, habitat, "lock-down"));
        }

        int[] open = CaligoScenarios.findOpen(game);
        Unit den = field.spawn(seren, "den", open[0], open[1]);

        field.setAlloy(seren, CHEAT_RICH);
        economy.setAmount(seren, this.content.getCondensate(), CHEAT_RICH);
        lines.add("a den raise (switch time 600) in fast mode: " + this.runSwitch(field, den, "raise-2"));

        int supply = economy.getCapacityProvided(seren, this.content.getSupply(), this.content.getSeren());

        this.cheat(field, Cheat.NO_SUPPLY_LIMIT, 0);
        lines.add("supply provided " + supply + " -> " + economy.getCapacityProvided(seren, this.content.getSupply(), this.content.getSeren()) +
                  ", no supply limit " + cheats.hasNoSupplyLimit(seren));

        this.cheat(field, Cheat.WIN, 0);
        lines.add("after the win cheat: the person " + game.getOutcome().getOutcome(seren) + ", the opponent " +
                  game.getOutcome().getOutcome(field.getFaber()) + ", game over " + game.getOutcome().isGameOver());
    }

    /**
     * Orders a unit to start a mode switch and describes the verdict and the ticks until the unit has turned into another type.
     */
    private @NotNull String runSwitch(@NotNull ScenarioField field, @NotNull Unit unit, @NotNull String order) {
        UnitType before = unit.findType();
        ActionVerdict verdict = field.order(unit, field.getOrder(order), OrderTarget.NONE);
        int ticks = 0;

        while (unit.findType() == before && ticks < SWITCH_LIMIT) {
            field.run(1);
            ticks++;
        }

        return verdict + ", done in " + ticks + " ticks";
    }

    /**
     * Applies the losing cheat for the person of a game against a computer player and reports the outcome.
     */
    private void runCheatLose(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();

        field.run(5);
        this.cheat(field, Cheat.LOSE, 0);
        field.run(5);
        lines.add("after the lose cheat: the person " + game.getOutcome().getOutcome(field.getSeren()) + ", the opponent " +
                  game.getOutcome().getOutcome(field.getFaber()) + ", used " + game.getSystem(CheatSystem.KEY).isUsed());
    }

    /**
     * Applies cheats in a game of two persons and reports that nothing changed.
     */
    private void runCheatsRefused(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        CheatSystem cheats = game.getSystem(CheatSystem.KEY);
        int alloy = field.getAlloy(field.getSeren());

        field.run(5);

        for (Cheat cheat : Cheat.values()) {
            this.cheat(field, cheat, 1000);
        }

        field.run(5);
        lines.add("cheats allowed " + cheats.isAllowed() + ": alloy " + alloy + " -> " + field.getAlloy(field.getSeren()) + ", the person " +
                  game.getOutcome().getOutcome(field.getSeren()) + ", used " + cheats.isUsed());
    }

    /**
     * Issues a cheat for the Seren player: writes the command, reads it back and executes what was read.
     */
    private void cheat(@NotNull ScenarioField field, @NotNull Cheat cheat, int amount) {
        CheatCommandType type = this.content.getCheatCommand();
        CommandOutput output = new CommandOutput();

        type.write(type.create(cheat, amount), output);

        try {
            type.execute(field.getGame(), field.getSeren(), type.read(new CommandInput(output.toByteArray())));
        } catch (IOException exception) {
            throw Exceptions.newIllegalStateException(exception, "The cheat command {0} cannot be read back.", cheat);
        }
    }
}
