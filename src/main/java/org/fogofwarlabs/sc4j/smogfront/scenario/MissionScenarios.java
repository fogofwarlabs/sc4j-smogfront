package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerOutcome;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.engine.simulation.TickInputs;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariable;
import org.fogofwarlabs.sc4j.smogfront.campaign.Campaign;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignLibrary;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignMission;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevel;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.rules.TeamOutcomeUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.CarriedValues;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerVariableUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Plays the missions of the campaign from their start to their end: each on every difficulty with a person who plays it ({@link MissionDriver}),
 * and each with a person who gives no orders. The person who plays has to win, except on the hard Quiet Machine, which only has to end.
 */
final class MissionScenarios {
    /**
     * The names of the situations, in the order they run: {@code mission-<id>-<difficulty>} and {@code mission-<id>-idle}.
     */
    static final @NotNull List<@NotNull String> NAMES;

    private static final @NotNull String PREFIX = "mission-";
    private static final @NotNull String IDLE = "idle";
    private static final @NotNull List<@NotNull String> MISSIONS = List.of("first-air", "grey-road", "lockdown", "quiet-machine");
    private static final @NotNull String EITHER_END = PREFIX + "quiet-machine-hard";
    private static final @NotNull Map<@NotNull String, @NotNull Integer> CARRIED = Map.of("patrol", 1, "scrubbers", 2, "foundry", 1);

    private static final @NotNull List<MissionDriver.@NotNull Stop> ROAD = List.of(new MissionDriver.Stop("edge-one", "bank-one", 0),
                                                                                   new MissionDriver.Stop("pump", null, 2),
                                                                                   new MissionDriver.Stop("edge-two", "bank-two", 0),
                                                                                   new MissionDriver.Stop("wreck", null, 0),
                                                                                   new MissionDriver.Stop("edge-three", "bank-three", 0),
                                                                                   new MissionDriver.Stop("vent-spot", null, 0));

    private static final int MARCH_FIGHTERS = 28;
    private static final int HARD_FIGHTERS = 36;

    private static final int TICKS_PER_MINUTE = 1200;
    private static final int SECONDS_PER_MINUTE = 60;
    private static final int REPORT_INTERVAL = TICKS_PER_MINUTE / 2;
    private static final int GAME_TICKS = 45 * TICKS_PER_MINUTE;
    private static final int IDLE_TICKS = 16 * TICKS_PER_MINUTE;

    static {
        List<String> names = new ArrayList<>();

        for (String mission : MISSIONS) {
            for (ComputerLevel level : ComputerLevel.values()) {
                names.add(PREFIX + mission + "-" + level.getName());
            }

            names.add(PREFIX + mission + "-" + IDLE);
        }

        NAMES = List.copyOf(names);
    }

    private static @NotNull Player getPerson(@NotNull Game game) {
        Player person = CustomMapUtils.findPlayer(game, SmogfrontGames.PERSON_SLOT);

        if (person == null) {
            throw Exceptions.newIllegalStateException("The game has no person.");
        }

        return person;
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;
    private final @NotNull CampaignLibrary campaigns;

    /**
     * Creates a {@link MissionScenarios} instance.
     *
     * @param content   the game's content
     * @param maps      the game's maps
     * @param campaigns the game's campaign files
     */
    MissionScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps, @NotNull CampaignLibrary campaigns) {
        this.content   = content;
        this.maps      = maps;
        this.campaigns = campaigns;
    }


    /**
     * Runs a situation.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param games the games of the run's game definition
     * @param seed  the seed of the games' random generator
     * @param lines receives the lines of the report
     * @throws IllegalStateException if the campaign file cannot be read or has no such mission
     */
    void run(@NotNull String name, @NotNull SmogfrontGames games, long seed, @NotNull List<@NotNull String> lines) {
        int split = name.lastIndexOf('-');
        String id = name.substring(PREFIX.length(), split);
        String conduct = name.substring(split + 1);
        boolean idle = conduct.equals(IDLE);

        ComputerLevel level = ComputerLevel.NORMAL;

        for (ComputerLevel other : ComputerLevel.values()) {
            level = other.getName().equals(conduct) ? other : level;
        }

        Game game = this.createGame(games, id, level, seed);
        Simulation simulation = new Simulation(game, idle ? TickInputs.NONE : this.createDriver(id, level));
        Player person = getPerson(game);

        int step = 0;

        while (!game.getOutcome().isGameOver() && simulation.getTick() < (idle ? IDLE_TICKS : GAME_TICKS)) {
            simulation.tick();
            simulation.getEffects().play();

            int reached = EscortDriver.get(game, "step", person);

            if (reached != step || simulation.getTick() % REPORT_INTERVAL == 0) {
                step = reached;

                lines.add(this.describe(game, person, step));
            }
        }

        PlayerOutcome outcome = TeamOutcomeUtils.findTeamOutcome(game, person);
        boolean passed = idle ? outcome != PlayerOutcome.VICTORY
                              : outcome == PlayerOutcome.VICTORY || outcome == PlayerOutcome.DEFEAT && name.equals(EITHER_END);

        lines.add((passed ? "ok: " : "FAIL: ") + outcome + ", " + this.describe(game, person, step) + ", carries " + CarriedValues.take(game) +
                  ", hash " + Long.toHexString(simulation.computeTickHash()));
    }

    private @NotNull MissionDriver createDriver(@NotNull String id, @NotNull ComputerLevel level) {
        return switch (id) {
            case "grey-road" -> MissionDriver.forColumn(this.content, ROAD, "extractor");
            case "quiet-machine" -> MissionDriver.forStack(this.content, "stack-place", level == ComputerLevel.HARD ? HARD_FIGHTERS : MARCH_FIGHTERS);
            default -> MissionDriver.forBase(this.content);
        };
    }

    private @NotNull Game createGame(@NotNull SmogfrontGames games, @NotNull String id, @NotNull ComputerLevel level, long seed) {
        try {
            Campaign campaign = this.campaigns.load(CampaignLibrary.CAMPAIGN);
            CampaignMission mission = campaign.findMission(id);
            CustomMapData data = mission != null ? CustomMapUtils.findData(this.maps.getCatalog().require(mission.getMap())) : null;

            if (mission == null || data == null) {
                throw Exceptions.newIllegalStateException("The campaign has no mission {0} with a custom map.", id);
            }

            List<PlayerSlot> slots = CustomMapUtils.createSlots(data, ControllerKind.HUMAN, campaign.getAct(mission).getFaction());

            return games.createGame(games.createMissionSetup(mission.getMap(), slots, level, new CarriedValues(CARRIED), seed));
        } catch (IOException exception) {
            throw Exceptions.newIllegalStateException(exception, "The campaign file cannot be read: {0}", exception.getMessage());
        }
    }

    private @NotNull String describe(@NotNull Game game, @NotNull Player person, int step) {
        StringBuilder text = new StringBuilder();
        int seconds = game.getClock().getTick() * SECONDS_PER_MINUTE / TICKS_PER_MINUTE;

        text.append(seconds / SECONDS_PER_MINUTE).append(':').append(seconds % SECONDS_PER_MINUTE < 10 ? "0" : "")
            .append(seconds % SECONDS_PER_MINUTE).append(" step ").append(step);

        CustomMapData data = CustomMapUtils.findData(game);

        for (TriggerVariable variable : data != null ? data.getVariables() : List.<TriggerVariable>of()) {
            int value = TriggerVariableUtils.get(game, variable, person);

            if (value > 0 && !variable.getName().equals("step")) {
                text.append(' ').append(variable.getName()).append('=').append(value);
            }
        }

        for (Player player : game.getPlayers()) {
            Map<String, Integer> counts = new TreeMap<>();

            for (Unit unit : SquadDriver.findUnits(game, player)) {
                counts.merge(unit.findType().getId().getName(), 1, Integer::sum);
            }

            if (player == person || game.getRelations().isEnemy(person, player)) {
                int alloy = game.getSystem(EconomySystem.KEY).getAmount(player, this.content.getAlloy());

                text.append(player == person ? ", own " : ", enemy ").append(alloy).append(' ').append(counts);
            }
        }

        return text.toString();
    }
}
