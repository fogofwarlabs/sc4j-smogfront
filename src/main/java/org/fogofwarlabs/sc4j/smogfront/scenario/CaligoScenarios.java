package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.WeaponProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.fogofwarlabs.sc4j.engine.production.PlacementRules;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.RallyPoints;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.rules.combat.WeaponMount;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.MinuteEnergySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontStatuses;
import org.fogofwarlabs.sc4j.smogfront.caligo.BandSystem;
import org.fogofwarlabs.sc4j.smogfront.caligo.CondenserSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The situations of the scenario task that show the rules of the Caligo: the start of a Hearth with its Drovers ({@code caligo-start}),
 * the bands, levels and losses of the camps ({@code caligo-bands}), the condensers in thin and thick smog ({@code caligo-condenser}), the
 * hit points regained in smog ({@code caligo-regeneration}), which units of the other factions see the Caligo in smog
 * ({@code caligo-stealth}), the slow of the harpoons ({@code caligo-tether}), the abilities of the casters ({@code caligo-abilities}), the
 * smog of a Smudge against one and two Scrubbers ({@code caligo-smudge}), fights of flyers ({@code caligo-air}), fights of equal cost
 * against each other faction in the open and in smog ({@code caligo-fights}), and the supply limit of every faction against queued units
 * and band refills ({@code supply-limit}). The situations play on the first map; the smog ones on its middle basin.
 */
final class CaligoScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("caligo-start", "caligo-bands", "caligo-condenser", "caligo-regeneration",
                                                                "caligo-stealth", "caligo-tether", "caligo-abilities", "caligo-smudge",
                                                                "caligo-air", "caligo-fights", "supply-limit");

    private static final int CELL = 32;
    private static final int HALF = 2;
    private static final int SECOND = 20;
    private static final int MINUTE = 60 * SECOND;
    private static final int START_TICKS = 2;

    private static final int OVER_SUPPLY = 160;
    private static final int NEAR_LIMIT = 116;
    private static final int FACTION_COUNT = 3;
    private static final int PRODUCERS = 3;
    private static final int QUEUED_PER_PRODUCER = 3;
    private static final int PRODUCER_CELLS = 5;
    private static final int LIMIT_ROW_CELLS = 6;
    private static final int LIMIT_SECONDS = 90;

    private static final int SCRUBBER_CELLS = 3;
    private static final int SCRUB_SECONDS = 20;

    private static final int BASIN_X = 1536;
    private static final int BASIN_Y = 1536;
    private static final int EDGE_SEARCH = 20;
    private static final int CLEAR_LIMIT = 12;
    private static final int SEARCH_STEP = 2;

    private static final int RICH = 10000;
    private static final int FIELD_REACH = 15 * CELL;
    private static final int DROVER_COUNT = 4;
    private static final int DROVER_ROW = 2;
    private static final int DROVER_OFFSET = 3 * CELL;
    private static final int START_MINUTES = 6;

    private static final int RAISE_LIMIT = 2 * MINUTE;
    private static final int FILL_LIMIT = 3 * MINUTE;

    private static final int CONDENSE_MINUTES = 2;

    private static final int WOUNDED_HIT_POINTS = 20;
    private static final int HEAL_SECONDS = 20;

    private static final int PURIFIER_OFFSET = 19 * CELL / HALF;

    private static final long FIGHT_SEED = 1L;
    private static final int FIGHT_GAP = 9 * CELL;
    private static final int FIGHT_LIMIT = 2 * MINUTE;
    private static final int FIGHT_STEP = 10;

    private static final int ROW = 4;
    private static final int SPACING = 34;

    private static final int PERCENT = 100;

    private static final int TETHER_TICKS = 3 * SECOND;
    private static final int RUN_CELLS = 30;
    private static final int HUNTED_HIT_POINTS = 2000;

    /**
     * Finds the middle of the widest square of ground without smog outside the start areas of the map, nearest to the basin middle among the
     * widest.
     *
     * @param game the game
     * @return the world x and y of the middle
     */
    static int @NotNull [] findOpen(@NotNull Game game) {
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        GameTerrain terrain = game.getTerrain();
        GridTopology tiles = terrain.getTileGrid();

        int[] best = {BASIN_X, BASIN_Y};
        int bestClear = -1;
        long bestDistance = Long.MAX_VALUE;

        for (int row = CLEAR_LIMIT; row < tiles.getRowCount() - CLEAR_LIMIT; row += SEARCH_STEP) {
            for (int column = CLEAR_LIMIT; column < tiles.getColumnCount() - CLEAR_LIMIT; column += SEARCH_STEP) {
                int clear = findClearance(terrain, smog, column, row);
                int x = tiles.getCenterX(column, row);
                int y = tiles.getCenterY(column, row);
                long distance = IntegerMathUtils.getSquaredDistance(x, y, BASIN_X, BASIN_Y);

                if (isInStartArea(game, x, y)) {
                    continue;
                }

                if (clear > bestClear || (clear == bestClear && distance < bestDistance)) {
                    best         = new int[]{x, y};
                    bestClear    = clear;
                    bestDistance = distance;
                }
            }
        }

        return best;
    }

    /**
     * Checks whether a world position lies in the start area of a start location of the game's map, where the smog of the map stays away
     * ({@link SmogSystem#START_CLEAR_RADIUS}) and the bases of the players stand.
     */
    private static boolean isInStartArea(@NotNull Game game, int x, int y) {
        MapModel map = game.findMap();

        for (StartLocation location : map != null ? map.getStartLocations() : List.<StartLocation>of()) {
            if (IntegerMathUtils.isWithinDistance(x, y, location.getX(), location.getY(),
                                                  SmogSystem.START_CLEAR_RADIUS + SmogSystem.START_FADE_WIDTH)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Returns the number of rings of cells around a cell, up to {@value #CLEAR_LIMIT}, whose cells are all passable ground without smog.
     */
    private static int findClearance(@NotNull GameTerrain terrain, @NotNull SmogSystem smog, int column, int row) {
        GridTopology tiles = terrain.getTileGrid();
        GridTopology walkCells = terrain.getWalkGrid();

        for (int ring = 0; ring < CLEAR_LIMIT; ring++) {
            for (int rowStep = -ring; rowStep <= ring; rowStep++) {
                for (int columnStep = -ring; columnStep <= ring; columnStep++) {
                    if (Math.max(Math.abs(rowStep), Math.abs(columnStep)) != ring) {
                        continue;
                    }

                    int x = tiles.getCenterX(column + columnStep, row + rowStep);
                    int y = tiles.getCenterY(column + columnStep, row + rowStep);

                    if (smog.isSmogCell(column + columnStep, row + rowStep) ||
                        !terrain.isPassable(MovementLayer.GROUND, walkCells.findColumn(x, y), walkCells.findRow(x, y))) {
                        return ring;
                    }
                }
            }
        }

        return CLEAR_LIMIT;
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link CaligoScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    CaligoScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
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
            case "caligo-start" -> this.runStart(field, lines);
            case "caligo-bands" -> this.runBands(field, lines);
            case "caligo-condenser" -> this.runCondenser(field, lines);
            case "caligo-regeneration" -> this.runRegeneration(field, lines);
            case "caligo-stealth" -> this.runStealth(field, lines);
            case "caligo-tether" -> this.runTether(field, lines);
            case "caligo-abilities" -> this.runAbilities(field, lines);
            case "caligo-smudge" -> this.runSmudge(field, lines);
            case "caligo-air" -> this.runAir(field, lines);
            case "caligo-fights" -> this.runFights(field, lines);
            case "supply-limit" -> this.runSupplyLimit(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Gives the first player, for each faction, supply far over the supply limit and the supply of {@value #NEAR_LIMIT} units in use, then
     * queues three units in each of three Garrisons and three Yards and sets up three Dens, lets them train for {@value #LIMIT_SECONDS} s
     * and reports the provided supply, the most supply in use and the units made of each faction; then raises a Den at the limit.
     */
    private void runSupplyLimit(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        Player player = field.getSeren();

        field.run(START_TICKS);
        field.setAlloy(player, RICH);

        int[] open = findOpen(game);
        int openX = open[0];
        int openY = open[1];

        List<Unit> garrisons = this.setUpLimit(field, player, this.content.getSeren(), "garrison", openX, openY - LIMIT_ROW_CELLS * CELL);
        List<Unit> yards = this.setUpLimit(field, player, this.content.getFaber(), "yard", openX, openY);
        List<Unit> dens = this.setUpLimit(field, player, this.content.getCaligo(), "den", openX, openY + LIMIT_ROW_CELLS * CELL);

        lines.add("seren: " + this.queueAll(field, garrisons, "warden") + "; faber: " + this.queueAll(field, yards, "runt"));

        int[] most = new int[FACTION_COUNT];

        for (int second = 0; second < LIMIT_SECONDS; second++) {
            field.run(SECOND);
            most[0] = Math.max(most[0], this.getSupply(field, player, this.content.getSeren()));
            most[1] = Math.max(most[1], this.getSupply(field, player, this.content.getFaber()));
            most[2] = Math.max(most[2], this.getSupply(field, player, this.content.getCaligo()));
        }

        EconomySystem economy = game.getSystem(EconomySystem.KEY);

        lines.add("seren: provided " + economy.getCapacityProvided(player, this.content.getSupply(), this.content.getSeren()) +
                  ", most used " + most[0] + ", wardens " + field.findUnits(player, "warden").size() + ", " +
                  this.describeQueues(field, garrisons));
        lines.add("faber: provided " + economy.getCapacityProvided(player, this.content.getSupply(), this.content.getFaber()) +
                  ", most used " + most[1] + ", runts " + field.findUnits(player, "runt").size() + ", " + this.describeQueues(field, yards));
        lines.add("caligo: provided " + economy.getCapacityProvided(player, this.content.getSupply(), this.content.getCaligo()) +
                  ", most used " + most[2] + ", prowlers " + field.findUnits(player, "prowler").size() + ", den raise at the limit: " +
                  field.order(dens.getFirst(), this.findOrder(game, "raise-2"), OrderTarget.NONE));
    }

    /**
     * Adds {@value #OVER_SUPPLY} provided supply of a faction to a player, sets the supply in use to {@value #NEAR_LIMIT} and sets up
     * producers in a row.
     */
    private @NotNull List<@NotNull Unit> setUpLimit(@NotNull ScenarioField field, @NotNull Player owner, @NotNull Faction faction,
                                                    @NotNull String producer, int x, int y) {
        EconomySystem economy = field.getGame().getSystem(EconomySystem.KEY);
        List<Unit> producers = new ArrayList<>(PRODUCERS);

        economy.addCapacityProvided(owner, this.content.getSupply(), faction, OVER_SUPPLY);
        economy.addCapacityUsed(owner, this.content.getSupply(), faction, NEAR_LIMIT - this.getSupply(field, owner, faction));

        for (int index = 0; index < PRODUCERS; index++) {
            producers.add(field.spawn(owner, producer, x + (index - 1) * PRODUCER_CELLS * CELL, y));
        }

        return producers;
    }

    /**
     * Describes the entries left in the queues of producers and the producers that wait for supply.
     */
    private @NotNull String describeQueues(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> producers) {
        ProductionSystem production = field.getGame().getSystem(ProductionSystem.KEY);
        int queued = 0;
        int waiting = 0;

        for (Unit producer : producers) {
            queued += production.getQueueLength(producer);
            waiting += production.isWaitingForCapacity(producer) ? 1 : 0;
        }

        return "entries left " + queued + ", producers waiting for supply " + waiting;
    }

    /**
     * Queues three units of a type in each producer and describes how many the producers took.
     */
    private @NotNull String queueAll(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> producers, @NotNull String type) {
        int taken = 0;

        for (Unit producer : producers) {
            for (int index = 0; index < QUEUED_PER_PRODUCER; index++) {
                taken += field.train(producer, type).isAllowed() ? 1 : 0;
            }
        }

        return type + " queued " + taken + " of " + QUEUED_PER_PRODUCER * producers.size();
    }

    /**
     * Turns the start of the first player into a Caligo start, a Hearth and four Drovers in place of the Dome and the Tenders, sends the
     * Drovers and every Drover the Hearth trains to the Husks, and reports the Drovers, the alloy and the used supply once a minute.
     */
    private void runStart(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        Player player = field.getSeren();
        EconomySystem economy = game.getSystem(EconomySystem.KEY);
        Unit dome = field.findUnits(player, "dome").getFirst();
        int hallX = dome.getPositionX();
        int hallY = dome.getPositionY();

        field.run(START_TICKS);

        for (Unit unit : new ArrayList<>(field.findUnits(player, "tender"))) {
            game.getUnitLifecycle().remove(unit, RemovalCause.REMOVED);
        }

        Unit hearth = field.spawn(player, "hearth", hallX, hallY);

        game.getUnitLifecycle().remove(dome, RemovalCause.REMOVED);

        List<Unit> husks = this.findField(field, hearth);
        List<Unit> drovers = field.spawnBlock(player, "drover", DROVER_COUNT, DROVER_ROW, hallX + DROVER_OFFSET, hallY + DROVER_OFFSET, SPACING);

        for (int index = 0; index < drovers.size(); index++) {
            field.order(drovers.get(index), this.content.getOrders().getType(StandardOrder.GATHER),
                        OrderTarget.ofUnit(husks.get(index % husks.size())));
        }

        game.getSystem(RallyPoints.KEY).setRallyTarget(hearth, husks.getFirst());

        BandSystem bands = game.getSystem(BandSystem.KEY);
        int first = economy.getAmount(player, this.content.getAlloy());
        int droverCost = game.getContent().getTable(UnitType.KIND).get(UnitProperties.COST, field.getType("drover"), this.content.getAlloy());

        lines.add("hearth at " + hallX + "," + hallY + ", husks in its field " + husks.size() + ", start alloy " + first + ", used supply " +
                  this.getSupply(field, player) + " of " + economy.getCapacityProvided(player, this.content.getSupply(), this.content.getCaligo()));

        for (int minute = 1; minute <= START_MINUTES; minute++) {
            field.run(MINUTE);

            int count = field.findUnits(player, "drover").size();
            int alloy = economy.getAmount(player, this.content.getAlloy());
            int spent = (count - drovers.size()) * droverCost + bands.countQueued(hearth) * droverCost;

            lines.add("minute " + minute + ": drovers " + count + " (band " + bands.countMembers(hearth) + " of " + bands.getBandSize(hearth) +
                      "), alloy " + alloy + ", gathered in all " + (alloy + spent - first));
        }
    }

    /**
     * Sets up a Den on open ground with plenty of resources, lets its band fill, raises it to levels 2 and 3, then takes the Den away and
     * sets up a Rack and a new Den, and reports the band, the stats of a member and the supply at each step.
     */
    private void runBands(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        Player player = field.getSeren();
        BandSystem bands = game.getSystem(BandSystem.KEY);

        field.run(START_TICKS);
        field.setAlloy(player, RICH);
        this.setCondensate(field, player, RICH);

        int[] open = findOpen(game);
        int openX = open[0];
        int openY = open[1];

        Unit den = field.spawn(player, "den", openX, openY);

        lines.add("den set up: band size " + bands.getBandSize(den) + ", level " + bands.getLevel(den) + ", used supply " +
                  this.getSupply(field, player));

        int filled = this.runUntilFull(field, bands, den);

        lines.add("den level 1 full after " + this.toSeconds(filled) + " s: " + this.describeBand(field, den) + ", alloy left " +
                  field.getAlloy(player));

        for (String raise : List.of("raise-2", "raise-3")) {
            int alloy = field.getAlloy(player);
            int condensate = this.getCondensate(field, player);
            UnitType before = den.findType();

            lines.add(raise + " ordered: " + field.order(den, this.findOrder(game, raise), OrderTarget.NONE) + ", paid alloy " +
                      (alloy - field.getAlloy(player)) + " condensate " + (condensate - this.getCondensate(field, player)));

            int raised = 0;

            while (den.findType() == before && raised < RAISE_LIMIT) {
                field.run(SECOND);
                raised += SECOND;
            }

            lines.add("raised to " + this.describeType(den) + " after " + this.toSeconds(raised) + " s: band size " + bands.getBandSize(den) +
                      ", used supply " + this.getSupply(field, player) + "; " + this.describeBand(field, den));

            filled = this.runUntilFull(field, bands, den);

            lines.add("full again after " + this.toSeconds(filled) + " s: " + this.describeBand(field, den));
        }

        List<Unit> members = field.findUnits(player, "prowler");

        game.getUnitLifecycle().remove(den, RemovalCause.REMOVED);
        field.run(BandSystem.REFILL_INTERVAL * HALF);
        lines.add("den lost: prowlers " + members.size() + " living " + this.countLiving(members) + ", with a camp " +
                  this.countWithCamp(bands, members) + ", " + this.describeMember(field, members.getFirst()) + ", used supply " +
                  this.getSupply(field, player));

        field.run(MINUTE);
        lines.add("a minute later: prowlers " + field.findUnits(player, "prowler").size());

        Unit newDen = field.spawn(player, "den", openX, openY + 4 * CELL);

        field.run(BandSystem.REFILL_INTERVAL * HALF);
        lines.add("new den: took in " + bands.countMembers(newDen) + " of the prowlers, queued " + bands.countQueued(newDen) + "; " +
                  this.describeMember(field, members.getFirst()));

        Unit rack = field.spawn(player, "rack", openX + 5 * CELL, openY);

        lines.add("rack trains a prowler: " + game.getSystem(ProductionSystem.KEY).checkTraining(rack, field.getType("prowler")) +
                  ", the new den trains another past its band: " +
                  game.getSystem(ProductionSystem.KEY).checkTraining(newDen, field.getType("prowler")));
        lines.add("kiln after the level 3 den was lost: " + this.checkConstruction(field, player, "kiln", openX, openY - 5 * CELL));
    }

    /**
     * Puts condensers down in the thick middle of the basin smog, near its thin edge and in the smog of a Hearth, reports the condensate
     * each earns per minute and the site checks of a condenser out of smog and one beside another.
     */
    private void runCondenser(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        Player player = field.getSeren();
        CondenserSystem condensers = game.getSystem(CondenserSystem.KEY);
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        PlacementRules rules = game.getSystem(ConstructionSystem.KEY).getPlacementRules();
        UnitType condenser = field.getType("condenser");

        field.run(START_TICKS);

        int edge = this.findEdge(game);
        int[] open = findOpen(game);
        Unit hearth = field.spawn(player, "hearth", open[0], open[1]);

        field.run(MINUTE);

        int[][] sites = {this.findSite(rules, condenser, BASIN_X, BASIN_Y), {edge - 2 * CELL, BASIN_Y}, {open[0] + 4 * CELL, open[1]}};
        String[] names = {"thick basin middle", "thin basin edge", "hearth smog"};

        for (int index = 0; index < sites.length; index++) {
            int x = sites[index][0];
            int y = sites[index][1];

            lines.add(names[index] + ": density " + smog.findDensity(x, y) + ", averaged " + condensers.getDensity(condenser, x, y) + ", site " +
                      rules.checkSite(null, condenser, x, y, null));
        }

        List<Unit> placed = new ArrayList<>();

        for (int[] site : sites) {
            placed.add(field.spawn(player, "condenser", site[0], site[1]));
        }

        int before = this.getCondensate(field, player);

        field.run(CONDENSE_MINUTES * MINUTE);

        lines.add("condensate per minute of the three together " + (this.getCondensate(field, player) - before) / CONDENSE_MINUTES +
                  "; each by its earnings: thick " + this.describeEarnings(condensers, placed.get(0)) + ", thin " +
                  this.describeEarnings(condensers, placed.get(1)) + ", hearth " + this.describeEarnings(condensers, placed.get(2)));

        int[] clear = findOpen(game);

        lines.add("site out of smog " + rules.checkSite(null, condenser, clear[0], clear[1], null) + ", site 3 cells from a condenser " +
                  rules.checkSite(null, condenser, sites[0][0] + 3 * CELL, sites[0][1], null) + "; hearth smog reach " +
                  smog.getReach(hearth) / CELL + " cells");
    }

    /**
     * Wounds Caligo units in smog and out of it and reports their hit points after {@value #HEAL_SECONDS} seconds.
     */
    private void runRegeneration(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        Player player = field.getSeren();

        field.run(START_TICKS);

        int[] open = findOpen(game);
        List<Unit> units = new ArrayList<>();
        List<String> places = new ArrayList<>();
        List<String> types = List.of("drover", "prowler", "harpooner", "pallbearer", "ashhorn", "den");

        for (int index = 0; index < types.size(); index++) {
            int offset = (index * 2 - types.size()) * CELL;

            units.add(field.spawn(player, types.get(index), BASIN_X + offset, BASIN_Y));
            places.add("smog");
            units.add(field.spawn(player, types.get(index), open[0] + offset, open[1]));
            places.add("open");
        }

        for (Unit unit : units) {
            combat.setHitPoints(unit, WOUNDED_HIT_POINTS << FixedPointUtils.FRACTION_BITS);
        }

        field.run(HEAL_SECONDS * SECOND);

        StringBuilder line = new StringBuilder("hit points after " + HEAL_SECONDS + " s from " + WOUNDED_HIT_POINTS + ":");

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);

            line.append(' ').append(this.describeType(unit)).append(' ').append(places.get(index)).append(' ')
                .append(combat.getHitPoints(unit) >> FixedPointUtils.FRACTION_BITS);
        }

        lines.add(line.toString());
    }

    /**
     * Puts a Caligo Drover and a Faber Gleaner, units without weapons whose shots would reveal them, just inside the edge of the basin
     * smog with observers of the other factions beside them outside the smog, in the smog, and with a detector, and reports who sees whom.
     */
    private void runStealth(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        Player seren = field.getSeren();
        Player faber = field.getFaber();

        field.run(START_TICKS);

        int edge = this.findEdge(game);
        Unit warden = field.spawn(seren, "warden", edge + CELL, BASIN_Y);
        Unit gleaner = field.spawn(faber, "gleaner", edge - CELL / HALF, BASIN_Y);

        field.run(START_TICKS * 2);
        lines.add("seren warden outside the smog (in smog " + this.isSmog(game, warden) + "): sees a gleaner in smog (" + this.isSmog(game, gleaner) +
                  ") beside it " + visibility.isUnitVisible(seren, gleaner) + " (gap " + game.getUnitBounds().getGap(warden, gleaner) + ")");
        game.getUnitLifecycle().remove(gleaner, RemovalCause.REMOVED);

        Unit drover = field.spawn(faber, "drover", edge - CELL / HALF, BASIN_Y);

        field.run(START_TICKS * 2);
        lines.add("the same warden: sees a drover in smog (" + this.isSmog(game, drover) + ") at the same place " +
                  visibility.isUnitVisible(seren, drover) + " (gap " + game.getUnitBounds().getGap(warden, drover) + ")");

        Unit inner = field.spawn(seren, "warden", edge - 3 * CELL, BASIN_Y);

        field.run(START_TICKS * 2);
        lines.add("seren warden in the same cloud 2.5 cells away: sees the drover " + visibility.isUnitVisible(seren, drover) + " (sight " +
                  visibility.getSightRange(inner) + ")");
        game.getUnitLifecycle().remove(inner, RemovalCause.REMOVED);

        Unit far = field.spawn(seren, "warden", edge - 7 * CELL, BASIN_Y);

        field.run(START_TICKS * 2);
        lines.add("seren warden in the same cloud 6.5 cells away: sees the drover " + visibility.isUnitVisible(seren, drover));
        game.getUnitLifecycle().remove(far, RemovalCause.REMOVED);

        Unit purifier = field.spawn(seren, "purifier", drover.getPositionX(), drover.getPositionY() + PURIFIER_OFFSET);

        field.run(START_TICKS * 2);
        lines.add("seren purifier 9.5 cells away: sees the drover " + visibility.isUnitVisible(seren, drover) + ", drover still in smog " +
                  game.getSystem(SmogSystem.KEY).isSmog(drover.getPositionX(), drover.getPositionY()));
        game.getUnitLifecycle().remove(purifier, RemovalCause.REMOVED);
        game.getUnitLifecycle().remove(warden, RemovalCause.REMOVED);
        game.getUnitLifecycle().remove(drover, RemovalCause.REMOVED);

        Unit hidden = field.spawn(seren, "drover", edge - CELL / HALF, BASIN_Y);
        Unit runt = field.spawn(faber, "runt", edge + CELL, BASIN_Y);

        field.run(START_TICKS * 2);
        lines.add("faber runt outside the smog beside a drover in smog: sees it " + visibility.isUnitVisible(faber, hidden) + " (gap " +
                  game.getUnitBounds().getGap(runt, hidden) + ")");
        game.getUnitLifecycle().remove(runt, RemovalCause.REMOVED);

        Unit inside = field.spawn(faber, "runt", edge - 7 * CELL, BASIN_Y);

        field.run(START_TICKS * 2);
        lines.add("faber runt in the same cloud 6.5 cells away (sight " + visibility.getSightRange(inside) + "): sees it " +
                  visibility.isUnitVisible(faber, hidden));
        game.getUnitLifecycle().remove(inside, RemovalCause.REMOVED);

        Unit sensor = field.spawn(faber, "jack-sensor", edge + 5 * CELL, BASIN_Y);

        field.run(START_TICKS * 2);
        lines.add("faber sensor jack outside the smog " + (sensor.getPositionX() - hidden.getPositionX()) / CELL + " cells away: sees it " +
                  visibility.isUnitVisible(faber, hidden));
    }

    /**
     * Lets a Harpooner fire at a fleeing Faber Hauler, beside a second Hauler that nobody fires at, and at a Seren Warden, and reports the
     * slow and how far each Hauler came.
     */
    private void runTether(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        StatusSystem status = game.getSystem(StatusSystem.KEY);
        StandardOrders orders = this.content.getOrders();

        field.run(START_TICKS);

        int[] open = findOpen(game);
        int openX = open[0];
        int openY = open[1];

        Unit harpooner = field.spawn(field.getSeren(), "harpooner", openX, openY);
        Unit hunted = field.spawn(field.getFaber(), "hauler", openX + 4 * CELL, openY);
        Unit free = field.spawn(field.getFaber(), "hauler", openX + 4 * CELL, openY + 8 * CELL);

        game.getSystem(CombatSystem.KEY).setHitPoints(hunted, HUNTED_HIT_POINTS << FixedPointUtils.FRACTION_BITS);
        field.order(harpooner, orders.getType(StandardOrder.ATTACK), OrderTarget.ofUnit(hunted));

        int waited = 0;

        while (status.getRemainingTime(hunted, SmogfrontStatuses.SLOW) == 0 && waited < MINUTE) {
            field.run(1);
            waited++;
        }

        lines.add("hauler tethered after " + waited + " ticks: slow " + (PERCENT - status.getStrength(hunted, SmogfrontStatuses.SLOW)) + "%, " +
                  status.getRemainingTime(hunted, SmogfrontStatuses.SLOW) + " ticks");
        field.order(hunted, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(hunted.getPositionX() + RUN_CELLS * CELL, hunted.getPositionY()));
        field.order(free, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(free.getPositionX() + RUN_CELLS * CELL, free.getPositionY()));

        int huntedStart = hunted.getPositionX();
        int freeStart = free.getPositionX();

        field.run(TETHER_TICKS);
        lines.add("in " + TETHER_TICKS / SECOND + " s the tethered hauler came " + (hunted.getPositionX() - huntedStart) / CELL +
                  " cells, the free one " + (free.getPositionX() - freeStart) / CELL + " cells");

        Unit warden = field.spawn(field.getFaber(), "warden", openX - 4 * CELL, openY + 2 * CELL);

        field.order(harpooner, orders.getType(StandardOrder.ATTACK), OrderTarget.ofUnit(warden));
        field.run(2 * SECOND);
        lines.add("warden hit by harpoons: slow ticks " + status.getRemainingTime(warden, SmogfrontStatuses.SLOW) + ", hit points " +
                  (game.getSystem(CombatSystem.KEY).getHitPoints(warden) >> FixedPointUtils.FRACTION_BITS));
    }

    /**
     * Lets a Smudge grow its smog on open ground, then deploys a Scrubber of the other player beside it and later a second one on its other
     * side, and reports the smog radius of the Smudge each time.
     */
    private void runSmudge(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        SmogSystem smog = game.getSystem(SmogSystem.KEY);

        field.run(START_TICKS);

        int[] open = findOpen(game);
        int openX = open[0];
        int openY = open[1];

        field.spawn(field.getSeren(), "smudge", openX, openY);
        field.run(MINUTE);
        lines.add("smudge after 60 s: smog radius " + this.findSmogRadius(smog, openX, openY) + " cells");

        field.spawn(field.getFaber(), "scrubber-deployed", openX, openY + SCRUBBER_CELLS * CELL);
        field.run(SCRUB_SECONDS * SECOND);
        lines.add("one scrubber 3 cells away for " + SCRUB_SECONDS + " s: smog radius " + this.findSmogRadius(smog, openX, openY) + " cells");

        field.spawn(field.getFaber(), "scrubber-deployed", openX, openY - SCRUBBER_CELLS * CELL);
        field.run(SCRUB_SECONDS * SECOND);
        lines.add("two scrubbers for " + SCRUB_SECONDS + " s: smog radius " + this.findSmogRadius(smog, openX, openY) + " cells");
    }

    /**
     * Lets the Caligo casters use their abilities on open ground against Faber units: a Pallbearer's smoke screen over a Prowler, a Vesper's
     * choke on Runts, its rouse on a Hauler and its deep smog, and a Nightjar's dive on Runts, and reports what each did.
     */
    private void runAbilities(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        Player caligo = field.getSeren();
        Player faber = field.getFaber();

        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        StatusSystem status = game.getSystem(StatusSystem.KEY);
        EnergySystem energy = game.getSystem(EnergySystem.KEY);
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        SmogSystem smog = game.getSystem(SmogSystem.KEY);

        field.run(START_TICKS);

        int[] open = findOpen(game);
        int openX = open[0];
        int openY = open[1];

        Unit pallbearer = field.spawn(caligo, "pallbearer", openX - 4 * CELL, openY);
        Unit prowler = field.spawn(caligo, "prowler", openX, openY);
        Unit watcher = field.spawn(faber, "gleaner", openX + 4 * CELL, openY);

        field.order(prowler, this.content.getOrders().getType(StandardOrder.HOLD_POSITION), OrderTarget.NONE);
        field.run(SECOND);
        lines.add("before the smoke screen: smog at the prowler " + this.isSmog(game, prowler) + ", faber sees it " +
                  visibility.isUnitVisible(faber, prowler));
        lines.add("smoke screen ordered: " + field.order(pallbearer, this.findOrder(game, "smoke-screen"), OrderTarget.ofPoint(openX, openY)));

        int waited = this.runUntil(field, () -> this.isSmog(game, prowler), MINUTE);

        field.run(SECOND);
        lines.add("smog at the prowler after " + this.toSeconds(waited) + " s; faber gleaner 6 cells away sees it " +
                  visibility.isUnitVisible(faber, prowler) + "; smog radius " + this.findSmogRadius(smog, openX, openY) + " cells");
        lines.add("smoke screen again at once: " + field.order(pallbearer, this.findOrder(game, "smoke-screen"), OrderTarget.ofPoint(openX, openY)));
        field.run(18 * SECOND);
        lines.add("20 s after the cast: smog radius " + this.findSmogRadius(smog, openX, openY) + " cells");
        field.run(10 * SECOND);
        lines.add("30 s after the cast: smog radius " + this.findSmogRadius(smog, openX, openY) + " cells");

        this.removeLiving(game, List.of(watcher, prowler));

        Unit vesper = field.spawn(caligo, "vesper", openX, openY + 6 * CELL);
        List<Unit> runts = field.spawnBlock(faber, "runt", 3, 3, openX + 5 * CELL, openY + 6 * CELL, SPACING);

        field.orderAll(runts, this.content.getOrders().getType(StandardOrder.HOLD_POSITION), OrderTarget.NONE);
        energy.setEnergy(vesper, energy.getMaximumEnergy(vesper));
        lines.add("vesper energy " + MinuteEnergySystem.getPoints(energy, vesper) + ", choke ordered: " +
                  field.order(vesper, this.findOrder(game, "choke"), OrderTarget.ofPoint(openX + 6 * CELL, openY + 6 * CELL)));
        field.run(2 * SECOND);
        lines.add("2 s into the choke: runt hit points " + this.describeHitPoints(combat, runts) + ", runt speed " +
                  (PERCENT - status.getStrength(runts.getFirst(), SmogfrontStatuses.SLOW)) + "%, vesper energy " +
                  MinuteEnergySystem.getPoints(energy, vesper));
        field.run(8 * SECOND);
        lines.add("10 s after: runt hit points " + this.describeHitPoints(combat, runts));

        this.removeLiving(game, runts);

        Unit hauler = field.spawn(faber, "hauler", openX + 5 * CELL, openY + 6 * CELL);

        energy.setEnergy(vesper, energy.getMaximumEnergy(vesper));
        lines.add("rouse machine on a hauler: " + field.order(vesper, this.findOrder(game, "rouse-machine"), OrderTarget.ofUnit(hauler)));
        field.run(2 * SECOND);
        lines.add("hauler owner after 2 s: " + (hauler.findOwner() == caligo ? "caligo" : "faber"));
        field.run(20 * SECOND);
        lines.add("hauler owner after 22 s: " + (hauler.findOwner() == caligo ? "caligo" : "faber"));
        game.getUnitLifecycle().remove(hauler, RemovalCause.REMOVED);

        energy.setEnergy(vesper, energy.getMaximumEnergy(vesper));
        lines.add("deep smog ordered: " + field.order(vesper, this.findOrder(game, "deep-smog"), OrderTarget.ofPoint(openX, openY - 8 * CELL)));
        field.run(15 * SECOND);
        lines.add("deep smog radius after 15 s " + this.findSmogRadius(smog, openX, openY - 8 * CELL) + " cells");

        Unit nightjar = field.spawn(caligo, "nightjar", openX - 6 * CELL, openY + 14 * CELL);
        List<Unit> targets = field.spawnBlock(faber, "runt", 3, 3, openX, openY + 14 * CELL, SPACING);

        field.orderAll(targets, this.content.getOrders().getType(StandardOrder.HOLD_POSITION), OrderTarget.NONE);
        lines.add("nightjar energy " + MinuteEnergySystem.getPoints(energy, nightjar) + ", dive ordered: " +
                  field.order(nightjar, this.findOrder(game, "dive"), OrderTarget.ofPoint(openX + CELL, openY + 14 * CELL)));
        field.run(3 * SECOND);
        lines.add("after the dive: runt hit points " + this.describeHitPoints(combat, targets) + ", runt speed " +
                  (PERCENT - status.getStrength(targets.getFirst(), SmogfrontStatuses.SLOW)) + "%");
    }

    /**
     * Lets the Caligo flyers and the Harpooners meet flyers and ground units of the other factions in the open and reports the outcome.
     */
    private void runAir(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        List<String[]> fights = List.of(
                new String[]{"harpooner:4", "gyro:4"},
                new String[]{"harpooner:4", "swift:3"},
                new String[]{"nightjar:2", "swift:3"},
                new String[]{"nightjar:2", "gyro:4"},
                new String[]{"moth:5", "runt:6"},
                new String[]{"moth:5", "warden:4"},
                new String[]{"prowler:8", "gyro:5"}
        );

        for (String[] fight : fights) {
            lines.add(this.fight(field, fight[0], fight[1], false));
        }
    }

    /**
     * Lets groups of equal cost fight in the open and in the basin smog: Caligo against Seren and against Faber, and reports the winner, the
     * survivors and the share of the cost each side keeps.
     */
    private void runFights(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        List<String[]> fights = List.of(
                new String[]{"prowler:12", "warden:8"},
                new String[]{"prowler:12", "runt:15"},
                new String[]{"harpooner:6", "jack:8"},
                new String[]{"harpooner:6", "hauler:3"},
                new String[]{"harpooner:6", "warden:8"},
                new String[]{"ashhorn:2", "ram:2"},
                new String[]{"ashhorn:2", "bulwark:3"},
                new String[]{"prowler:6,harpooner:3,ashhorn:1", "warden:9,bulwark:1"},
                new String[]{"prowler:6,harpooner:3,ashhorn:1", "runt:8,jack:4,ram:1"}
        );

        for (String[] fight : fights) {
            for (boolean smoggy : List.of(false, true)) {
                lines.add(this.fight(field, fight[0], fight[1], smoggy));
            }
        }
    }

    /**
     * Runs one fight in a fresh game and describes its outcome.
     */
    private @NotNull String fight(@NotNull ScenarioField template, @NotNull String caligo, @NotNull String other, boolean smoggy) {
        SmogfrontGames games = new SmogfrontGames(template.getGame().getDefinition(), this.content, this.maps);
        ScenarioField field = new ScenarioField(games, this.content, this.maps, this.maps.getCatalog().getReferences().getFirst(), FIGHT_SEED,
                                                ControllerKind.HUMAN);
        Game game = field.getGame();
        Player caligoPlayer = other.contains("warden") || other.contains("bulwark") ? field.getFaber() : field.getSeren();
        Player otherPlayer = caligoPlayer == field.getSeren() ? field.getFaber() : field.getSeren();

        field.run(START_TICKS);

        int[] open = findOpen(game);
        int middleX = smoggy ? BASIN_X : open[0];
        int middleY = smoggy ? BASIN_Y : open[1];

        List<Unit> caligoUnits = this.spawnGroup(field, caligoPlayer, caligo, middleX - FIGHT_GAP / HALF, middleY);
        List<Unit> otherUnits = this.spawnGroup(field, otherPlayer, other, middleX + FIGHT_GAP / HALF, middleY);

        List<UnitType> caligoTypes = this.findTypes(caligoUnits);
        List<UnitType> otherTypes = this.findTypes(otherUnits);
        int caligoCost = this.getValue(field, caligoUnits, caligoTypes);
        int otherCost = this.getValue(field, otherUnits, otherTypes);

        boolean inSmog = game.getSystem(SmogSystem.KEY).isSmog(middleX - FIGHT_GAP / HALF, middleY) &&
                         game.getSystem(SmogSystem.KEY).isSmog(middleX + FIGHT_GAP / HALF, middleY);

        field.orderAll(caligoUnits, this.content.getOrders().getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(middleX + FIGHT_GAP, middleY));
        field.orderAll(otherUnits, this.content.getOrders().getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(middleX - FIGHT_GAP, middleY));

        int ticks = 0;

        while (ticks < FIGHT_LIMIT && this.countLiving(caligoUnits, caligoTypes) > 0 && this.countLiving(otherUnits, otherTypes) > 0) {
            field.run(FIGHT_STEP);
            ticks += FIGHT_STEP;
        }

        int caligoLeft = this.getValue(field, caligoUnits, caligoTypes);
        int otherLeft = this.getValue(field, otherUnits, otherTypes);

        return (smoggy ? "smog" + (inSmog ? "" : " (not all in smog)") : "open") + ": " + caligo + " (" + caligoCost + ") vs " + other + " (" +
               otherCost + "): after " + this.toSeconds(ticks) + " s caligo left " + this.countLiving(caligoUnits, caligoTypes) + " units " +
               caligoLeft * PERCENT / Math.max(1, caligoCost) + "% value, other left " + this.countLiving(otherUnits, otherTypes) + " units " +
               otherLeft * PERCENT / Math.max(1, otherCost) + "% value";
    }

    /**
     * Puts down a group described as {@code type:count,type:count} in rows west or east of a point.
     */
    private @NotNull List<@NotNull Unit> spawnGroup(@NotNull ScenarioField field, @NotNull Player owner, @NotNull String group, int x, int y) {
        List<Unit> units = new ArrayList<>();
        int row = 0;

        for (String part : group.split(",")) {
            String[] entry = part.split(":");
            int count = Integer.parseInt(entry[1]);
            int size = entry[0].equals("ashhorn") || entry[0].equals("ram") || entry[0].equals("hauler") ? SPACING * HALF : SPACING;

            units.addAll(field.spawnBlock(owner, entry[0], count, ROW, x - ROW * size / HALF, y - 3 * SPACING + row * SPACING, size));
            row += (count + ROW - 1) / ROW * size / SPACING;
        }

        return units;
    }

    /**
     * Returns the cost of the living units of a list, alloy and condensate together, each in the share of its hit points it has left.
     */
    private int getValue(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> units, @NotNull List<@Nullable UnitType> types) {
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        TypeTable<UnitType> table = field.getGame().getContent().getTable(UnitType.KIND);
        long value = 0;

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitType type = unit.findType();

            if (type == null || !unit.isInGame() || type != types.get(index)) {
                continue;
            }

            int alloy = table.get(UnitProperties.COST, type, this.content.getAlloy());
            int cost = alloy + table.get(UnitProperties.COST, type, this.content.getCondensate());

            value += (long) cost * combat.getHitPoints(unit) / Math.max(1, combat.getMaximumHitPoints(unit));
        }

        return (int) value;
    }

    private int runUntilFull(@NotNull ScenarioField field, @NotNull BandSystem bands, @NotNull Unit camp) {
        int ticks = 0;

        while (bands.countMembers(camp) < bands.getBandSize(camp) && ticks < FILL_LIMIT) {
            field.run(SECOND);
            ticks += SECOND;
        }

        return ticks;
    }

    private @NotNull String describeBand(@NotNull ScenarioField field, @NotNull Unit camp) {
        BandSystem bands = field.getGame().getSystem(BandSystem.KEY);
        List<Unit> members = new ArrayList<>();

        for (Unit unit : field.findUnits(field.getSeren(), "prowler")) {
            if (bands.findCamp(unit) == camp) {
                members.add(unit);
            }
        }

        String member = members.isEmpty() ? "" : ", " + this.describeMember(field, members.getFirst());

        return "members " + members.size() + " of " + bands.getBandSize(camp) + member;
    }

    private @NotNull String describeMember(@NotNull ScenarioField field, @NotNull Unit member) {
        Game game = field.getGame();
        CombatSystem combat = game.getSystem(CombatSystem.KEY);

        return "member hit points " + (combat.getHitPoints(member) >> FixedPointUtils.FRACTION_BITS) + " of " +
               (combat.getMaximumHitPoints(member) >> FixedPointUtils.FRACTION_BITS) + ", armor " + this.getArmor(game, member) + ", damage " +
               this.getDamage(game, member);
    }

    /**
     * Returns the armor of a unit after the content's modifiers.
     */
    private int getArmor(@NotNull Game game, @NotNull Unit unit) {
        UnitType type = unit.findType();
        Player owner = unit.findOwner();

        if (type == null || owner == null) {
            return 0;
        }

        int base = game.getContent().getTable(UnitType.KIND).get(UnitProperties.ARMOR, type);

        return game.getContent().getDefinition().getRules().apply(Stat.ARMOR, new StatQuery<UnitType>(game).set(owner, type, type, unit), base);
    }

    /**
     * Returns the damage of a hit of the first weapon of a unit after the content's modifiers.
     */
    private int getDamage(@NotNull Game game, @NotNull Unit unit) {
        UnitType type = unit.findType();
        Player owner = unit.findOwner();
        List<WeaponMount> mounts = type != null ? game.getContent().getTable(UnitType.KIND).get(UnitProperties.WEAPONS, type) : List.of();

        if (type == null || owner == null || mounts.isEmpty()) {
            return 0;
        }

        WeaponType weapon = mounts.getFirst().getWeapon();
        int base = game.getContent().getTable(WeaponType.KIND).get(WeaponProperties.DAMAGE, weapon);
        StatQuery<WeaponType> query = new StatQuery<WeaponType>(game).set(owner, weapon, type, unit);

        return game.getContent().getDefinition().getRules().apply(Stat.WEAPON_DAMAGE, query, base);
    }

    /**
     * Finds an order type of the content by its name.
     */
    private @NotNull OrderType findOrder(@NotNull Game game, @NotNull String name) {
        for (OrderType order : game.getContent().getDefinition().getTypes(OrderType.KIND).getTypes()) {
            if (order.getId().getName().equals(name)) {
                return order;
            }
        }

        throw Exceptions.newIllegalArgumentException("The content has no order {0}.", name);
    }

    private @NotNull String describeType(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null ? type.getId().getName() : "none";
    }

    private @NotNull String checkConstruction(@NotNull ScenarioField field, @NotNull Player player, @NotNull String building, int x, int y) {
        Unit builder = field.spawn(player, "drover", x, y);

        return field.getGame().getSystem(ConstructionSystem.KEY).checkConstruction(builder, field.getType(building), x + 3 * CELL, y).toString();
    }

    private int runUntil(@NotNull ScenarioField field, @NotNull BooleanSupplier condition, int limit) {
        int ticks = 0;

        while (!condition.getAsBoolean() && ticks < limit) {
            field.run(1);
            ticks++;
        }

        return ticks;
    }

    /**
     * Returns the number of cells east of a point that are in smog in a row, the point's cell included.
     */
    private int findSmogRadius(@NotNull SmogSystem smog, int x, int y) {
        int cells = 0;

        while (cells < CLEAR_LIMIT * HALF && smog.isSmog(x + cells * CELL, y)) {
            cells++;
        }

        return cells;
    }

    private @NotNull String describeHitPoints(@NotNull CombatSystem combat, @NotNull List<@NotNull Unit> units) {
        List<String> values = new ArrayList<>();

        for (Unit unit : units) {
            values.add(unit.isInGame() ? String.valueOf(combat.getHitPoints(unit) >> FixedPointUtils.FRACTION_BITS) : "dead");
        }

        return String.join(" ", values);
    }

    private void removeLiving(@NotNull Game game, @NotNull List<@NotNull Unit> units) {
        for (Unit unit : units) {
            if (unit.isInGame()) {
                game.getUnitLifecycle().remove(unit, RemovalCause.REMOVED);
            }
        }
    }

    private boolean isSmog(@NotNull Game game, @NotNull Unit unit) {
        return game.getSystem(SmogSystem.KEY).isSmog(unit.getPositionX(), unit.getPositionY());
    }

    /**
     * Lists the types of units in the order of the list, so that a unit slot taken over by another unit, a wreck for example, is told apart.
     */
    private @NotNull List<@Nullable UnitType> findTypes(@NotNull List<@NotNull Unit> units) {
        List<UnitType> types = new ArrayList<>(units.size());

        for (Unit unit : units) {
            types.add(unit.findType());
        }

        return types;
    }

    private int countLiving(@NotNull List<@NotNull Unit> units) {
        int count = 0;

        for (Unit unit : units) {
            if (unit.isInGame()) {
                count++;
            }
        }

        return count;
    }

    private int countLiving(@NotNull List<@NotNull Unit> units, @NotNull List<@Nullable UnitType> types) {
        int count = 0;

        for (int index = 0; index < units.size(); index++) {
            if (units.get(index).isInGame() && units.get(index).findType() == types.get(index)) {
                count++;
            }
        }

        return count;
    }

    private int countWithCamp(@NotNull BandSystem bands, @NotNull List<@NotNull Unit> units) {
        int count = 0;

        for (Unit unit : units) {
            if (unit.isInGame() && bands.findCamp(unit) != null) {
                count++;
            }
        }

        return count;
    }

    private int getSupply(@NotNull ScenarioField field, @NotNull Player player) {
        return this.getSupply(field, player, this.content.getCaligo());
    }

    private int getSupply(@NotNull ScenarioField field, @NotNull Player player, @NotNull Faction faction) {
        return field.getGame().getSystem(EconomySystem.KEY).getCapacityUsed(player, this.content.getSupply(), faction);
    }

    private int getCondensate(@NotNull ScenarioField field, @NotNull Player player) {
        return field.getGame().getSystem(EconomySystem.KEY).getAmount(player, this.content.getCondensate());
    }

    private void setCondensate(@NotNull ScenarioField field, @NotNull Player player, int amount) {
        field.getGame().getSystem(EconomySystem.KEY).setAmount(player, this.content.getCondensate(), amount);
    }

    private @NotNull String describeEarnings(@NotNull CondenserSystem condensers, @NotNull Unit condenser) {
        return String.format("%.1f", condensers.getEarnings(condenser) / (float) SmogSystem.FULL_DENSITY);
    }

    private @NotNull String toSeconds(int ticks) {
        return String.valueOf(ticks / SECOND);
    }

    /**
     * Finds the site nearest to a point, in steps of a cell, where a unit type may be placed.
     *
     * @return the world x and y of the site, the point itself if there is none
     */
    private int @NotNull [] findSite(@NotNull PlacementRules rules, @NotNull UnitType type, int x, int y) {
        for (int ring = 0; ring < CLEAR_LIMIT; ring++) {
            for (int rowStep = -ring; rowStep <= ring; rowStep++) {
                for (int columnStep = -ring; columnStep <= ring; columnStep++) {
                    int siteX = x + columnStep * CELL;
                    int siteY = y + rowStep * CELL;

                    if (Math.max(Math.abs(rowStep), Math.abs(columnStep)) == ring && rules.checkSite(null, type, siteX, siteY, null).isAllowed()) {
                        return new int[]{siteX, siteY};
                    }
                }
            }
        }

        return new int[]{x, y};
    }

    /**
     * Finds the first world x east of the basin middle that is not in smog.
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
     * Collects the Husks within the reach of a field of a town hall, nearest first.
     */
    private @NotNull List<@NotNull Unit> findField(@NotNull ScenarioField field, @NotNull Unit hall) {
        HarvestSystem harvest = field.getGame().getSystem(HarvestSystem.KEY);
        Unit any = harvest.findResourceContainer(this.content.getAlloy(), 0, 0, Integer.MAX_VALUE / HALF, UnitFilter.ANY);
        Player neutral = any != null ? any.findOwner() : null;
        List<Unit> husks = new ArrayList<>();

        if (neutral == null) {
            throw Exceptions.newIllegalStateException("The map has no Husk with an owner.");
        }

        for (Unit husk : field.findUnits(neutral, "husk")) {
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
}
