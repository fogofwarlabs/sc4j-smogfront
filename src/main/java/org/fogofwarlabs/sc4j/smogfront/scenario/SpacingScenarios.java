package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.fogofwarlabs.sc4j.engine.production.PlacementRules;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontPlacementRules;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The situations of the scenario task that show the spacing of the drop-offs from the Husks ({@link SmogfrontPlacementRules}): the sites of a
 * Dome, a Crawler and a Smelter one cell nearer to a Husk than the spacing and at the spacing, a Crawler that deploys in place and one sent
 * to a site too near ({@code spacing}); and the alloy per minute that 8 and 16 workers of each faction gather at their start on each map
 * ({@code start-income}).
 */
final class SpacingScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("spacing", "start-income");

    private static final int CELL = 32;
    private static final int HALF = 2;

    private static final int HUSK_X = 11 * CELL + CELL / HALF;
    private static final int HUSK_Y = 40 * CELL + CELL / HALF;
    private static final int HUSK_AMOUNT = 3000;
    private static final int HUSK_HALF = 48;
    private static final int DOME_HALF = 80;
    private static final int SMELTER_HALF_WIDTH = 32;
    private static final int CRAWLER_APPROACH = 13 * CELL;

    private static final int DEPLOY_LIMIT = 1200;
    private static final int BUILD_LIMIT = 600;
    private static final int RICH_ALLOY = 10000;

    private static final int WORKER_COUNT_SMALL = 8;
    private static final int WORKER_COUNT_LARGE = 16;
    private static final int START_WORKERS = 4;
    private static final int FIELD_REACH = 15 * CELL;
    private static final int AWAY_THRESHOLD = 2 * CELL;
    private static final int SPAWN_OFFSET = 112;
    private static final int SPAWN_ROW = 4;
    private static final int SPAWN_GAP = 30;

    private static final int WARM_UP_TICKS = 600;
    private static final int TICKS_PER_MINUTE = 1200;
    private static final int MEASURED_MINUTES = 3;
    private static final long SEED = 1;

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link SpacingScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    SpacingScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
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
            case "spacing" -> this.runSpacing(field, lines);
            case "start-income" -> this.runStartIncome(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Puts a Husk down on open ground and reports, one cell nearer than the spacing and at the spacing, the site check and the construction
     * check of a Dome east of it, the site check of a Crawler north of it and of a Smelter west of it and the deploy in place of a packed
     * Crawler on the north sites; then whether a Tender sent to build a Dome at each of the east sites builds it, and where a Crawler sent
     * from the north to the nearer north site deploys.
     */
    private void runSpacing(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);
        ConstructionSystem construction = game.getSystem(ConstructionSystem.KEY);
        PlacementRules rules = construction.getPlacementRules();
        DeploySites sites = game.getSystem(DeploySites.KEY);
        UnitBounds bounds = game.getUnitBounds();
        Unit mapHusk = harvest.findResourceContainer(this.content.getAlloy(), HUSK_X, HUSK_Y, Integer.MAX_VALUE / HALF, UnitFilter.ANY);
        Player neutral = mapHusk != null ? mapHusk.findOwner() : null;

        if (neutral == null) {
            throw Exceptions.newIllegalStateException("The map has no Husk with an owner.");
        }

        field.run(2);
        field.setAlloy(field.getSeren(), RICH_ALLOY);

        Unit husk = field.spawn(neutral, "husk", HUSK_X, HUSK_Y);
        Unit tender = field.spawn(field.getSeren(), "tender", HUSK_X + DOME_HALF, HUSK_Y + 4 * CELL);
        Unit packed = field.spawn(field.getFaber(), "crawler-packed", HUSK_X, HUSK_Y - CRAWLER_APPROACH);
        UnitType dome = field.getType("dome");
        UnitType crawler = field.getType("crawler-packed");
        UnitType smelter = field.getType("smelter-packed");
        UnitType structure = ModeUtils.findSiteStructure(game, crawler);
        MutablePoint center = new MutablePoint();

        if (structure == null) {
            throw Exceptions.newIllegalStateException("The packed Crawler turns into no structure.");
        }

        harvest.setResources(husk, this.content.getAlloy(), HUSK_AMOUNT);

        for (int gap = SmogfrontPlacementRules.SPACING_CELLS - 1; gap <= SmogfrontPlacementRules.SPACING_CELLS; gap++) {
            int domeX = HUSK_X + HUSK_HALF + gap * CELL + DOME_HALF;
            int crawlerY = HUSK_Y - HUSK_HALF - gap * CELL - DOME_HALF;
            int smelterX = HUSK_X - HUSK_HALF - gap * CELL - SMELTER_HALF_WIDTH;
            int refusedCells = this.countRefusedCells(rules, dome, domeX, HUSK_Y);

            sites.findSiteCenter(structure, HUSK_X, crawlerY, center);

            lines.add("gap " + gap + " cells: dome site " + rules.checkSite(tender, dome, domeX, HUSK_Y, null) + " (cells refused " + refusedCells +
                      "), dome construction " + construction.checkConstruction(tender, dome, domeX, HUSK_Y) + ", crawler site " +
                      sites.checkSite(packed, crawler, HUSK_X, crawlerY) + ", smelter site " +
                      sites.checkSite(packed, smelter, smelterX, HUSK_Y - CELL / HALF) + ", deploy in place " +
                      rules.checkSite(packed, structure, center.getX(), center.getY(), null));
        }

        for (int gap = SmogfrontPlacementRules.SPACING_CELLS - 1; gap <= SmogfrontPlacementRules.SPACING_CELLS; gap++) {
            ActionVerdict order = field.build(tender, "dome", HUSK_X + HUSK_HALF + gap * CELL + DOME_HALF, HUSK_Y);
            Unit built = field.runUntilNew(field.getSeren(), "dome", BUILD_LIMIT);
            String outcome = built != null
                             ? "dome placed, gap of its bounds to the husk " + bounds.getGap(built, husk)
                             : "no dome within " + BUILD_LIMIT + " ticks";

            lines.add("tender sent to build a dome at gap " + gap + ": order " + order + ", " + outcome);
        }

        int nearY = HUSK_Y - HUSK_HALF - (SmogfrontPlacementRules.SPACING_CELLS - 1) * CELL - DOME_HALF;
        ActionVerdict sent = field.order(packed, this.content.getDeployAtOrder(), OrderTarget.ofPoint(HUSK_X, nearY));
        int tick = 0;

        while (tick < DEPLOY_LIMIT && packed.isInGame() && packed.findType() == crawler) {
            field.run(1);
            tick++;
        }

        lines.add("crawler sent to the site at gap " + (SmogfrontPlacementRules.SPACING_CELLS - 1) + ": order " + sent + ", " +
                  field.describe(packed) + " after " + tick + " ticks, gap of its bounds to the husk " + bounds.getGap(packed, husk) +
                  ", refusal " + sites.getRefusal(packed));
    }

    /**
     * Counts the cells of the site grid under a building's footprint that the placement rules refuse for every viewer.
     */
    private int countRefusedCells(@NotNull PlacementRules rules, @NotNull UnitType type, int x, int y) {
        int left = (x - rules.getFootprintWidth(type) / HALF) / CELL;
        int top = (y - rules.getFootprintHeight(type) / HALF) / CELL;
        int refused = 0;

        for (int row = top; row < top + rules.getFootprintHeight(type) / CELL; row++) {
            for (int column = left; column < left + rules.getFootprintWidth(type) / CELL; column++) {
                if (!rules.checkCell(null, type, x, y, column, row, null).isAllowed()) {
                    refused++;
                }
            }
        }

        return refused;
    }

    /**
     * Lets 8 and then 16 workers of each faction gather at their start on each melee map, spread over the Husks of the main field nearest first,
     * and reports the gap between the town hall and each Husk of the field and the alloy per minute after a warm-up.
     */
    private void runStartIncome(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        SmogfrontGames games = new SmogfrontGames(field.getGame().getDefinition(), this.content, this.maps);

        for (MapReference map : this.maps.getReferences(false)) {
            for (int count : List.of(WORKER_COUNT_SMALL, WORKER_COUNT_LARGE)) {
                ScenarioField start = new ScenarioField(games, this.content, this.maps, map, SEED, ControllerKind.HUMAN);
                EconomySystem economy = start.getGame().getSystem(EconomySystem.KEY);
                List<Unit> serenField = this.prepareWorkers(start, start.getSeren(), "dome", "tender", count);
                List<Unit> faberField = this.prepareWorkers(start, start.getFaber(), "crawler", "gleaner", count);

                start.run(WARM_UP_TICKS);

                int serenAlloy = economy.getAmount(start.getSeren(), this.content.getAlloy());
                int faberAlloy = economy.getAmount(start.getFaber(), this.content.getAlloy());

                start.run(MEASURED_MINUTES * TICKS_PER_MINUTE);

                int serenRate = (economy.getAmount(start.getSeren(), this.content.getAlloy()) - serenAlloy) / MEASURED_MINUTES;
                int faberRate = (economy.getAmount(start.getFaber(), this.content.getAlloy()) - faberAlloy) / MEASURED_MINUTES;
                String gaps = count == WORKER_COUNT_SMALL
                              ? "; gaps of the field to the dome " + this.describeGaps(start, serenField, "dome") +
                                ", to the crawler " + this.describeGaps(start, faberField, "crawler")
                              : "";

                lines.add(map.getName() + ", " + count + " workers: alloy per minute seren " + serenRate + ", faber " + faberRate + gaps);
            }
        }
    }

    /**
     * Gives a player as many workers as asked, the start workers and others put down on the side of the town hall away from its field, and
     * sends them to the Husks of the field, nearest first, in turn.
     *
     * @return the Husks of the field, nearest first
     */
    private @NotNull List<@NotNull Unit> prepareWorkers(@NotNull ScenarioField field, @NotNull Player player, @NotNull String hallName,
                                                        @NotNull String workerName, int count) {
        Unit hall = field.findUnits(player, hallName).get(0);
        List<Unit> husks = this.findField(field, hall);
        List<Unit> workers = field.findUnits(player, workerName);
        long fieldX = 0;
        long fieldY = 0;

        if (husks.isEmpty()) {
            throw Exceptions.newIllegalStateException("The town hall at {0},{1} has no Husk near it.", hall.getPositionX(), hall.getPositionY());
        }

        for (Unit husk : husks) {
            fieldX += husk.getPositionX();
            fieldY += husk.getPositionY();
        }

        int awayX = Integer.signum((hall.getPositionX() - (int) (fieldX / husks.size())) / AWAY_THRESHOLD);
        int awayY = Integer.signum((hall.getPositionY() - (int) (fieldY / husks.size())) / AWAY_THRESHOLD);
        int extra = count - START_WORKERS;
        int spawnX = awayX >= 0 ? hall.getPositionX() + SPAWN_OFFSET : hall.getPositionX() - SPAWN_OFFSET - (SPAWN_ROW - 1) * SPAWN_GAP;
        int spawnY = awayY >= 0 ? hall.getPositionY() + SPAWN_OFFSET : hall.getPositionY() - SPAWN_OFFSET - (extra / SPAWN_ROW) * SPAWN_GAP;

        workers.addAll(field.spawnBlock(player, workerName, extra, SPAWN_ROW, spawnX, spawnY, SPAWN_GAP));

        for (int index = 0; index < workers.size(); index++) {
            field.order(workers.get(index), this.content.getOrders().getType(StandardOrder.GATHER),
                        OrderTarget.ofUnit(husks.get(index % husks.size())));
        }

        return husks;
    }

    /**
     * Collects the Husks within the reach of a field of a town hall, nearest first.
     */
    private @NotNull List<@NotNull Unit> findField(@NotNull ScenarioField field, @NotNull Unit hall) {
        HarvestSystem harvest = field.getGame().getSystem(HarvestSystem.KEY);
        List<Unit> husks = new ArrayList<>();

        for (Unit husk : field.findUnits(this.findNeutral(field), "husk")) {
            if (harvest.getResourceAmount(husk) > 0 &&
                IntegerMathUtils.isWithinDistance(husk.getPositionX(), husk.getPositionY(), hall.getPositionX(), hall.getPositionY(), FIELD_REACH)) {
                husks.add(husk);
            }
        }

        husks.sort(Comparator.comparingLong((Unit husk) -> IntegerMathUtils.getSquaredDistance(husk.getPositionX(), husk.getPositionY(),
                                                                                               hall.getPositionX(), hall.getPositionY()))
                             .thenComparingInt(Unit::getIndex));

        return husks;
    }

    /**
     * Finds the neutral player that owns the Husks of a field's map.
     */
    private @NotNull Player findNeutral(@NotNull ScenarioField field) {
        Unit husk = field.getGame().getSystem(HarvestSystem.KEY).findResourceContainer(this.content.getAlloy(), 0, 0, Integer.MAX_VALUE / HALF,
                                                                                       UnitFilter.ANY);
        Player owner = husk != null ? husk.findOwner() : null;

        if (owner == null) {
            throw Exceptions.newIllegalStateException("The map has no Husk with an owner.");
        }

        return owner;
    }

    /**
     * Describes the gaps in world units between the bounds of a town hall and the bounds of the Husks of its field.
     */
    private @NotNull String describeGaps(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> husks, @NotNull String hallName) {
        Player owner = hallName.equals("dome") ? field.getSeren() : field.getFaber();
        Unit hall = field.findUnits(owner, hallName).get(0);
        UnitBounds bounds = field.getGame().getUnitBounds();
        StringBuilder text = new StringBuilder();

        for (Unit husk : husks) {
            text.append(text.isEmpty() ? "" : "/").append(bounds.getGap(hall, husk));
        }

        return text.toString();
    }
}
