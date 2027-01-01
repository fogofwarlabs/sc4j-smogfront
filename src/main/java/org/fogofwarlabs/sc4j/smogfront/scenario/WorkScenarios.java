package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.action.PlayerActions;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.ResearchSystem;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.fogofwarlabs.sc4j.smogfront.work.BuildCrews;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WorkerSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * The situations of the scenario task that show the rules of the work of the units: the wrecks of destroyed units ({@code wreck}), the
 * workers that gather from them ({@code salvage}) and deliver to a Smelter ({@code smelter}), the repairs ({@code repair}), the workers
 * that build one building together ({@code crew}), the modules and their swaps ({@code modules}), the production and the research of a
 * building that is locked down or packed ({@code hold}), the Vent under a locked Extractor ({@code locked-vent}), the other mode of a unit as
 * something to train or to build and a cancelled mode switch ({@code mode-rules}), the hit points of a building under construction and
 * of a unit that switches its mode ({@code site-health}), the build orders a worker carries out in turn ({@code build-chain}) and the wrecks
 * that rust away ({@code wreck-rust}).
 */
final class WorkScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("wreck", "salvage", "smelter", "repair", "crew", "modules", "hold",
                                                                "locked-vent", "mode-rules", "site-health");
    /**
     * The names of the situations that run after those of the traffic of the units ({@link TrafficScenarios#NAMES}), in the order they run.
     */
    static final @NotNull List<@NotNull String> LATE_NAMES = List.of("build-chain", "wreck-rust");

    private static final int CELL = 32;
    private static final int WRECK_REACH = 40;
    private static final int VENT_REACH = 5;

    private static final int REST_TICKS = 10;
    private static final int ATTACK_TICKS = 240;

    private static final int ACTION_LIMIT = 600;
    private static final int SWITCH_LIMIT = 1500;
    private static final int RESEARCH_LIMIT = 2000;
    private static final int REPAIR_LIMIT = 3000;
    private static final int SALVAGE_LIMIT = 6000;

    private static final int START_AMOUNT = 1000;
    private static final int RICH_AMOUNT = 5000;

    private static final int MIDDLE_X = 1392;
    private static final int MIDDLE_Y = 1168;

    private static final int FABER_X = 2400;
    private static final int FABER_Y = 2400;

    private static final int SMELTER_X = 2144;
    private static final int SMELTER_Y = 2400;

    private static final int HUSK_X = 1456;
    private static final int HUSK_Y = 1456;

    private static final int STACK_X = 2192;
    private static final int STACK_Y = 2192;

    private static final int WRECK_X = 800;
    private static final int SEREN_WRECK_Y = 1008;
    private static final int SEREN_WRECK_STEP = 160;
    private static final int FABER_WRECK_Y = 2000;
    private static final int FABER_WRECK_STEP = 224;

    private static final int CREW_X = 944;
    private static final int CREW_STEP = 160;
    private static final int CREW_SIZE = 5;

    private static final int VENT_X = 1344;
    private static final int VENT_Y = 480;

    private static final int CHAIN_X = 944;
    private static final int CHAIN_STEP = 160;
    private static final int CHAIN_ROW = 320;

    private static final int SITE_X = 944;
    private static final int SITE_STEP = 160;
    private static final int SITE_DAMAGE = 100;
    private static final int HEARTH_OFFSET = 320;

    private final @NotNull SmogfrontContent content;

    /**
     * Creates a {@link WorkScenarios} instance.
     *
     * @param content the game's content
     */
    WorkScenarios(@NotNull SmogfrontContent content) {
        this.content = content;
    }


    /**
     * Runs a situation in a game of its own.
     *
     * @param name  the name of the situation, one of {@link #NAMES} or {@link #LATE_NAMES}
     * @param field the field of the game
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        switch (name) {
            case "wreck" -> this.runWreck(field, lines);
            case "salvage" -> this.runSalvage(field, lines);
            case "smelter" -> this.runSmelter(field, lines);
            case "repair" -> this.runRepair(field, lines);
            case "crew" -> this.runCrew(field, lines);
            case "modules" -> this.runModules(field, lines);
            case "hold" -> this.runHold(field, lines);
            case "locked-vent" -> this.runLockedVent(field, lines);
            case "mode-rules" -> this.runModeRules(field, lines);
            case "site-health" -> this.runSiteHealth(field, lines);
            case "build-chain" -> this.runBuildChain(field, lines);
            case "wreck-rust" -> this.runWreckRust(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Destroys one unit of each of a list of types and reports the wreck each leaves, then walks a Warden over a wreck and builds a Habitat
     * on one.
     */
    private void runWreck(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);
        List<String> seren = List.of("tender", "warden", "bulwark", "zenith", "scrubber", "habitat");
        List<String> faber = List.of("gleaner", "runt", "jack", "hauler", "ram", "yard-packed", "yard", "smelter");
        List<Unit> killed = new ArrayList<>();

        for (int index = 0; index < seren.size(); index++) {
            killed.add(field.spawn(field.getSeren(), seren.get(index), WRECK_X + index * SEREN_WRECK_STEP, SEREN_WRECK_Y));
        }

        for (int index = 0; index < faber.size(); index++) {
            killed.add(field.spawn(field.getFaber(), faber.get(index), WRECK_X + index * FABER_WRECK_STEP, FABER_WRECK_Y));
        }

        field.run(2);

        for (Unit unit : killed) {
            game.getUnitLifecycle().remove(unit, RemovalCause.DEATH);
        }

        field.run(40);

        for (int index = 0; index < killed.size(); index++) {
            String name = index < seren.size() ? seren.get(index) : faber.get(index - seren.size());
            UnitType type = field.getType(name);
            Unit wreck = this.findWreckAt(field, index < seren.size()
                                                 ? WRECK_X + index * SEREN_WRECK_STEP
                                                 : WRECK_X + (index - seren.size()) * FABER_WRECK_STEP,
                                          index < seren.size() ? SEREN_WRECK_Y : FABER_WRECK_Y);

            lines.add(name + " (alloy " + game.getSystem(ProductionSystem.KEY).getCost(type).getAmount(this.content.getAlloy()) + "): " +
                      (wreck != null ? this.getName(wreck) + " with " + harvest.getResourceAmount(wreck) + " alloy at " +
                                       wreck.getPositionX() + "," + wreck.getPositionY() : "no wreck"));
        }

        Unit ramWreck = this.findWreckAt(field, WRECK_X + 4 * FABER_WRECK_STEP, FABER_WRECK_Y);
        Unit bulwarkWreck = this.findWreckAt(field, WRECK_X + 2 * SEREN_WRECK_STEP, SEREN_WRECK_Y);

        if (ramWreck == null || bulwarkWreck == null) {
            lines.add("a wreck is missing");

            return;
        }

        Player owner = ramWreck.findOwner();
        Unit warden = field.spawn(field.getSeren(), "warden", bulwarkWreck.getPositionX() - 200, bulwarkWreck.getPositionY());
        int nearest = Integer.MAX_VALUE;

        field.order(warden, this.content.getOrders().getType(StandardOrder.MOVE),
                    OrderTarget.ofPoint(bulwarkWreck.getPositionX() + 200, SEREN_WRECK_Y));

        for (int tick = 0; tick < 300; tick++) {
            field.run(1);
            nearest = Math.min(nearest, field.getDistance(warden, bulwarkWreck.getPositionX(), bulwarkWreck.getPositionY()));
        }

        lines.add("the wrecks belong to the player " + (owner != null ? owner.getIndex() : -1) + " (no person); a warden walked from 200 left " +
                  "of the bulwark wreck to 200 right of it: nearest to its middle " + nearest + ", " + field.describe(warden));

        Unit tender = field.spawn(field.getSeren(), "tender", bulwarkWreck.getPositionX(), bulwarkWreck.getPositionY() + 120);
        int siteX = bulwarkWreck.getPositionX() / CELL * CELL + CELL / 2;
        int siteY = bulwarkWreck.getPositionY() / CELL * CELL + CELL / 2;

        field.setAlloy(field.getSeren(), START_AMOUNT);
        lines.add("habitat on the bulwark wreck: build order " + field.build(tender, "habitat", siteX, siteY));

        Unit habitat = field.runUntilNew(field.getSeren(), "habitat", ACTION_LIMIT);

        field.run(WreckSystem.COVER_CHECK_TICKS + 1);
        lines.add("habitat placed " + (habitat != null) + ", the wreck under it is " + (bulwarkWreck.isInGame() ? "still there" : "gone"));
    }

    /**
     * Leaves two wrecks of Rams near a Gleaner and reports that it does not start by itself, what it brings home from the first on an order,
     * that it goes on with the second and what it gathers after it; then orders a Tender to gather a wreck.
     */
    private void runSalvage(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        StandardOrders orders = this.content.getOrders();
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);
        WorkerSystem workers = game.getSystem(WorkerSystem.KEY);
        WreckSystem wrecks = game.getSystem(WreckSystem.KEY);

        this.removeAll(field, field.getFaber(), "gleaner");

        Unit first = field.spawn(field.getFaber(), "ram", FABER_X, FABER_Y);
        Unit second = field.spawn(field.getFaber(), "ram", FABER_X - 200, FABER_Y + 60);
        Unit gleaner = field.spawn(field.getFaber(), "gleaner", FABER_X + 90, FABER_Y + 90);

        game.getUnitLifecycle().remove(first, RemovalCause.DEATH);
        game.getUnitLifecycle().remove(second, RemovalCause.DEATH);
        field.run(200);

        Unit firstWreck = this.findWreckAt(field, FABER_X, FABER_Y);
        Unit secondWreck = this.findWreckAt(field, FABER_X - 200, FABER_Y + 60);

        if (firstWreck == null || secondWreck == null) {
            lines.add("a wreck is missing");

            return;
        }

        Unit idleTarget = harvest.findGatherTarget(gleaner);

        lines.add("two ram wrecks with " + harvest.getResourceAmount(firstWreck) + " and " + harvest.getResourceAmount(secondWreck) +
                  " alloy; a gleaner 127 from the first for 200 ticks: " + field.describe(gleaner) + ", gathers from " +
                  (idleTarget != null ? this.getName(idleTarget) : "nothing"));

        int alloy = field.getAlloy(field.getFaber());
        int startTick = field.getTick();
        int gleanerX = gleaner.getPositionX();
        int gleanerY = gleaner.getPositionY();

        lines.add("gather order on the first wreck: " + field.order(gleaner, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(firstWreck)));
        this.runUntil(field, () -> harvest.getCarriedAmount(gleaner) > 0, ACTION_LIMIT);
        lines.add("it came from " + gleanerX + "," + gleanerY + " and took its first load of " + harvest.getCarriedAmount(gleaner) + " at " +
                  (gleaner.getPositionX() - FABER_X) + "," + (gleaner.getPositionY() - FABER_Y) + " from the middle of the wreck (box 46 x 44) " +
                  (field.getTick() - startTick) + " ticks later, salvaging " + workers.isSalvaging(gleaner));
        this.runUntil(field, () -> !firstWreck.isInGame(), SALVAGE_LIMIT);
        lines.add("first wreck gone after " + (field.getTick() - startTick) + " ticks; alloy " + alloy + " -> " + field.getAlloy(field.getFaber()) +
                  " and " + harvest.getCarriedAmount(gleaner) + " carried");
        field.run(60);

        Unit nextTarget = harvest.findGatherTarget(gleaner);

        lines.add("the gleaner goes on with " +
                  (nextTarget == secondWreck ? "the second wreck" : nextTarget != null ? this.getName(nextTarget) : "nothing"));
        this.runUntil(field, () -> !secondWreck.isInGame(), SALVAGE_LIMIT);
        field.run(400);

        Unit lastTarget = harvest.findGatherTarget(gleaner);

        lines.add("second wreck gone in tick " + field.getTick() + " less 400; alloy " + alloy + " -> " + field.getAlloy(field.getFaber()) +
                  "; 400 ticks later the gleaner gathers from " + (lastTarget != null ? this.getName(lastTarget) : "nothing") +
                  ", salvaging " + workers.isSalvaging(gleaner));

        this.removeAll(field, field.getSeren(), "tender");

        Unit bulwark = field.spawn(field.getSeren(), "bulwark", 700, 700);
        Unit tender = field.spawn(field.getSeren(), "tender", 760, 760);

        game.getUnitLifecycle().remove(bulwark, RemovalCause.DEATH);
        field.run(40);

        Unit bulwarkWreck = this.findWreckAt(field, 700, 700);

        if (bulwarkWreck == null) {
            lines.add("the bulwark left no wreck");

            return;
        }

        ActionVerdict verdict = field.order(tender, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(bulwarkWreck));

        field.run(200);

        Unit tenderTarget = harvest.findGatherTarget(tender);

        lines.add("a tender with a gather order on a bulwark wreck: " + verdict + ", can salvage " + workers.canSalvage(tender) + ", gathers from " +
                  (tenderTarget != null ? this.getName(tenderTarget) : "nothing") + "; the wreck still holds " +
                  harvest.getResourceAmount(bulwarkWreck) + " of " + wrecks.getFullAmount(bulwarkWreck));
    }

    /**
     * Lets a Gleaner bring a wreck to a Smelter that stands nearer than the Crawler and reports the alloy, then lets it gather from a Husk
     * next to another Smelter.
     */
    private void runSmelter(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        StandardOrders orders = this.content.getOrders();
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);

        this.removeAll(field, field.getFaber(), "gleaner");

        Unit crawler = field.findUnits(field.getFaber(), "crawler").get(0);
        Unit smelter = field.spawn(field.getFaber(), "smelter", SMELTER_X, SMELTER_Y);
        Unit ram = field.spawn(field.getFaber(), "ram", SMELTER_X, SMELTER_Y + 160);
        Unit gleaner = field.spawn(field.getFaber(), "gleaner", SMELTER_X + 90, SMELTER_Y + 250);

        game.getUnitLifecycle().remove(ram, RemovalCause.DEATH);
        field.run(40);

        Unit wreck = this.findWreckAt(field, SMELTER_X, SMELTER_Y + 160);

        if (wreck == null) {
            lines.add("the ram left no wreck");

            return;
        }

        Unit dropOff = harvest.findDropOff(gleaner);
        int full = harvest.getResourceAmount(wreck);
        int alloy = field.getAlloy(field.getFaber());

        lines.add("ram wreck with " + full + " alloy, smelter " + field.getDistance(smelter, wreck.getPositionX(), wreck.getPositionY()) +
                  " away, crawler " + field.getDistance(crawler, wreck.getPositionX(), wreck.getPositionY()) +
                  " away; the drop-off of the gleaner is the " + (dropOff != null ? this.getName(dropOff) : "none"));
        field.order(gleaner, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(wreck));
        this.runUntil(field, () -> harvest.getCarriedAmount(gleaner) > 0, ACTION_LIMIT);
        this.runUntil(field, () -> harvest.getCarriedAmount(gleaner) == 0, ACTION_LIMIT);
        lines.add("first load of 8 brought in tick " + field.getTick() + ": alloy " + alloy + " -> " + field.getAlloy(field.getFaber()));
        this.runUntil(field, () -> !wreck.isInGame(), SALVAGE_LIMIT);
        this.runUntil(field, () -> harvest.getCarriedAmount(gleaner) == 0, ACTION_LIMIT);
        lines.add("wreck gone in tick " + field.getTick() + ": alloy " + alloy + " -> " + field.getAlloy(field.getFaber()) + " (" + full +
                  " in 13 loads of 8 and one of 1)");

        this.removeAll(field, field.getFaber(), "gleaner");

        Unit husk = harvest.findResourceContainer(this.content.getAlloy(), HUSK_X, HUSK_Y, 64, UnitFilter.ANY);
        Unit farSmelter = field.spawn(field.getFaber(), "smelter", HUSK_X - 176, HUSK_Y);
        Unit second = field.spawn(field.getFaber(), "gleaner", HUSK_X - 100, HUSK_Y + 100);

        if (husk == null) {
            lines.add("no husk at 1456,1456");

            return;
        }

        int before = field.getAlloy(field.getFaber());
        int huskBefore = harvest.getResourceAmount(husk);

        field.order(second, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(husk));
        field.run(1200);
        lines.add("a gleaner between a husk and a smelter " + field.getDistance(farSmelter, HUSK_X, HUSK_Y) + " from it for 1200 ticks: husk " +
                  huskBefore + " -> " + harvest.getResourceAmount(husk) + ", alloy " + before + " -> " + field.getAlloy(field.getFaber()) +
                  ", carried " + harvest.getCarriedAmount(second));
    }

    /**
     * Repairs a Bulwark and a Habitat that have half their hit points with one and two Tenders, and a Ram with a Gleaner and with a Hauler
     * with the repair arm, and reports times, costs and refusals.
     */
    private void runRepair(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        RepairSystem repairs = game.getSystem(RepairSystem.KEY);
        OrderType repair = this.content.getRepairOrder();

        this.removeAll(field, field.getSeren(), "tender");
        this.removeAll(field, field.getFaber(), "gleaner");
        field.run(5);

        Unit bulwark = field.spawn(field.getSeren(), "bulwark", MIDDLE_X, MIDDLE_Y);
        Unit nextBulwark = field.spawn(field.getSeren(), "bulwark", MIDDLE_X + 120, MIDDLE_Y + 60);
        Unit warden = field.spawn(field.getSeren(), "warden", MIDDLE_X, MIDDLE_Y - 100);
        Unit tender = field.spawn(field.getSeren(), "tender", MIDDLE_X - 80, MIDDLE_Y);
        Unit helper = field.spawn(field.getSeren(), "tender", MIDDLE_X - 80, MIDDLE_Y + 40);
        Unit whole = field.spawn(field.getSeren(), "habitat", MIDDLE_X - 16 - 256, MIDDLE_Y);
        Unit enemy = field.spawn(field.getFaber(), "ram", FABER_X, FABER_Y + 200);

        field.setAlloy(field.getSeren(), START_AMOUNT);
        this.halve(combat, bulwark);
        this.halve(combat, nextBulwark);
        this.halve(combat, warden);
        field.run(200);
        lines.add("bulwark with " + this.getHitPoints(combat, bulwark) + " of 320 hit points, an idle tender 80 from it for 200 ticks: " +
                  this.getHitPoints(combat, bulwark) + " hit points, alloy " + field.getAlloy(field.getSeren()) + ", " + field.describe(tender));
        lines.add("repair of the warden: " + repairs.checkRepair(tender, warden) + ", of the whole habitat: " +
                  repairs.checkRepair(tender, whole) + ", of an enemy ram: " + repairs.checkRepair(tender, enemy) + ", repair cost of a bulwark " +
                  repairs.getRepairCost(field.getType("bulwark")) + ", of a habitat " + repairs.getRepairCost(field.getType("habitat")) +
                  ", of a ram " + repairs.getRepairCost(field.getType("ram")));

        int tick = field.getTick();

        lines.add("repair of the bulwark: " + repairs.checkRepair(tender, bulwark) + ", order " +
                  field.order(tender, repair, OrderTarget.ofUnit(bulwark)));
        this.runUntil(field, () -> combat.getHitPoints(bulwark) >= combat.getMaximumHitPoints(bulwark), REPAIR_LIMIT);

        int firstTicks = field.getTick() - tick;
        int firstAlloy = field.getAlloy(field.getSeren());

        this.runUntil(field, () -> combat.getHitPoints(nextBulwark) >= combat.getMaximumHitPoints(nextBulwark), REPAIR_LIMIT);
        field.run(20);
        lines.add("one tender: the bulwark is whole after " + firstTicks + " ticks (build time 600), alloy 1000 -> " + firstAlloy +
                  "; it went on with the bulwark 134 away, whole after " + (field.getTick() - 20 - tick) + " ticks, alloy " +
                  field.getAlloy(field.getSeren()) + "; then " + field.describe(tender));

        Unit habitat = field.spawn(field.getSeren(), "habitat", MIDDLE_X - 16, MIDDLE_Y + 240);

        this.halve(combat, habitat);
        field.setAlloy(field.getSeren(), START_AMOUNT);
        tick = field.getTick();
        field.order(tender, repair, OrderTarget.ofUnit(habitat));
        this.runUntil(field, () -> repairs.isRepairing(tender), ACTION_LIMIT);

        int arrivedTick = field.getTick();

        this.runUntil(field, () -> combat.getHitPoints(habitat) >= combat.getMaximumHitPoints(habitat), REPAIR_LIMIT);
        lines.add("one tender: a habitat with 250 of 500 hit points is whole " + (field.getTick() - tick) + " ticks after the order, " +
                  (field.getTick() - arrivedTick) + " ticks after the first hit points (build time 400), alloy 1000 -> " +
                  field.getAlloy(field.getSeren()));

        field.order(helper, this.content.getOrders().getType(StandardOrder.MOVE),
                    OrderTarget.ofPoint(tender.getPositionX(), tender.getPositionY() + 30));
        field.run(100);
        this.halve(combat, habitat);
        field.setAlloy(field.getSeren(), START_AMOUNT);
        tick = field.getTick();
        field.order(tender, repair, OrderTarget.ofUnit(habitat));
        field.order(helper, repair, OrderTarget.ofUnit(habitat));
        this.runUntil(field, () -> combat.getHitPoints(habitat) >= combat.getMaximumHitPoints(habitat), REPAIR_LIMIT);
        lines.add("two tenders: the habitat is whole after " + (field.getTick() - tick) + " ticks, alloy 1000 -> " +
                  field.getAlloy(field.getSeren()));

        field.run(5);
        this.halve(combat, habitat);
        field.setAlloy(field.getSeren(), 0);
        lines.add("without alloy: repair of the habitat " + repairs.checkRepair(tender, habitat));
        field.setAlloy(field.getSeren(), 5);
        tick = field.getTick();
        field.order(tender, repair, OrderTarget.ofUnit(habitat));
        field.run(400);
        lines.add("with 5 alloy for 400 ticks: the habitat has " + this.getHitPoints(combat, habitat) + " hit points, alloy " +
                  field.getAlloy(field.getSeren()) + ", " + field.describe(tender));

        Unit ram = field.spawn(field.getFaber(), "ram", FABER_X, FABER_Y);
        Unit gleaner = field.spawn(field.getFaber(), "gleaner", FABER_X - 90, FABER_Y);
        Unit hauler = field.spawn(field.getFaber(), "hauler-repair", FABER_X + 100, FABER_Y);

        this.halve(combat, ram);
        field.setAlloy(field.getFaber(), START_AMOUNT);
        field.run(5);
        tick = field.getTick();
        lines.add("gleaner on a ram with 210 of 420 hit points: " + field.order(gleaner, repair, OrderTarget.ofUnit(ram)));
        this.runUntil(field, () -> combat.getHitPoints(ram) >= combat.getMaximumHitPoints(ram), REPAIR_LIMIT);
        lines.add("the ram is whole after " + (field.getTick() - tick) + " ticks (build time 600), alloy 1000 -> " +
                  field.getAlloy(field.getFaber()));
        field.run(5);
        this.halve(combat, ram);
        field.setAlloy(field.getFaber(), START_AMOUNT);
        tick = field.getTick();
        lines.add("hauler with the repair arm on the ram: " + field.order(hauler, repair, OrderTarget.ofUnit(ram)));
        this.runUntil(field, () -> combat.getHitPoints(ram) >= combat.getMaximumHitPoints(ram), REPAIR_LIMIT);
        lines.add("the ram is whole after " + (field.getTick() - tick) + " ticks, alloy 1000 -> " + field.getAlloy(field.getFaber()));
        field.run(5);
        this.halve(combat, ram);

        Unit rockets = field.spawn(field.getFaber(), "hauler", FABER_X + 100, FABER_Y + 100);

        lines.add("repair of the ram by a hauler with rockets: " + repairs.checkRepair(rockets, ram) + ", order " +
                  field.order(rockets, repair, OrderTarget.ofUnit(ram)));
    }

    /**
     * Builds a Habitat with one to five Tenders and reports how long each construction takes.
     */
    private void runCrew(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        ConstructionSystem construction = game.getSystem(ConstructionSystem.KEY);
        BuildCrews crews = game.getSystem(BuildCrews.KEY);
        OrderType repair = this.content.getRepairOrder();

        this.removeAll(field, field.getSeren(), "tender");
        field.setAlloy(field.getSeren(), RICH_AMOUNT);

        for (int builders = 1; builders <= CREW_SIZE; builders++) {
            int siteX = CREW_X + (builders - 1) * CREW_STEP;
            int siteY = MIDDLE_Y;
            List<Unit> tenders = field.spawnBlock(field.getSeren(), "tender", builders, CREW_SIZE, siteX - 60, siteY + 90, 30);
            List<Unit> before = field.findUnits(field.getSeren(), "habitat");
            ActionVerdict verdict = field.build(tenders.get(0), "habitat", siteX, siteY);

            this.runUntil(field, () -> field.findUnits(field.getSeren(), "habitat").size() > before.size(), ACTION_LIMIT);

            List<Unit> after = new ArrayList<>(field.findUnits(field.getSeren(), "habitat"));

            after.removeAll(before);

            if (after.isEmpty()) {
                lines.add(builders + " tenders: build order " + verdict + ", no habitat was placed");

                return;
            }

            Unit habitat = after.get(0);
            int placedTick = field.getTick();
            String joined = "";

            for (int index = 1; index < tenders.size(); index++) {
                joined += (index > 1 ? ", " : "") + field.order(tenders.get(index), repair, OrderTarget.ofUnit(habitat));
            }

            List<Unit> helpers = tenders.subList(1, tenders.size());

            this.runUntil(field, () -> helpers.stream().allMatch(helper -> crews.findSite(helper) == habitat), 300);

            int joinedTick = field.getTick();
            int remaining = construction.getConstructionRemainingTime(habitat);

            this.runUntil(field, habitat::isComplete, 1200);
            field.run(5);
            lines.add(builders + " tenders" + (joined.isEmpty() ? "" : " (help orders " + joined + ")") + ": all at the site " +
                      (joinedTick - placedTick) + " ticks after it was placed with " + remaining + " ticks of 400 left, complete " +
                      (field.getTick() - 5 - joinedTick) + " ticks later, " + (field.getTick() - 5 - placedTick) + " ticks in all" +
                      (helpers.isEmpty() ? "" : "; then the first helper is " + field.describe(helpers.get(0))));
            this.removeAll(field, field.getSeren(), "tender");
        }
    }

    /**
     * Trains a Jack, checks the sensor and the cutter at the Yard, measures what its autocannon and its cutter do to a Habitat, and reports
     * the research, the swaps of the Jack and the Hauler, their refusals, and the sight of the sensor.
     */
    private void runModules(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        EconomySystem economy = game.getSystem(EconomySystem.KEY);
        TransformationSystem transformations = game.getSystem(TransformationSystem.KEY);
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        PlayerActions actions = game.getPlayerActions();
        StandardOrders orders = this.content.getOrders();
        Player faber = field.getFaber();

        this.removeAll(field, faber, "gleaner");
        field.setAlloy(faber, RICH_AMOUNT);
        economy.setAmount(faber, this.content.getCondensate(), RICH_AMOUNT);

        Unit yard = field.spawn(faber, "yard", FABER_X - 96, FABER_Y);

        field.run(2);
        lines.add("yard trains a jack: " + field.train(yard, "jack"));

        Unit trained = field.runUntilNew(faber, "jack", ACTION_LIMIT);

        lines.add("the jack that left the yard in tick " + field.getTick() + " is a " + (trained != null ? this.getName(trained) : "none") +
                  " (" + (trained != null ? this.content.getName(field.getType(this.getName(trained))) : "") + ")");

        OrderType fitCutter = this.findOrder("fit-cutter");
        OrderType fitSensor = this.findOrder("fit-sensor");

        if (trained != null) {
            lines.add("next to the yard without research: the sensor " + ModeUtils.checkOrder(game, trained, fitSensor) + ", the cutter " +
                      ModeUtils.checkOrder(game, trained, fitCutter));
        }

        Unit habitat = field.spawn(field.getSeren(), "habitat", MIDDLE_X, MIDDLE_Y - 16);
        Unit workshop = field.spawn(faber, "workshop", MIDDLE_X, MIDDLE_Y + 400);
        Unit jack = field.spawn(faber, "jack", MIDDLE_X, MIDDLE_Y + 90);
        OrderType fitAutocannon = this.findOrder("fit-autocannon");
        OrderType fitRepairArm = this.findOrder("fit-repair-arm");
        OrderTarget none = OrderTarget.ofPoint(jack.getPositionX(), jack.getPositionY());

        field.order(jack, orders.getType(StandardOrder.ATTACK), OrderTarget.ofUnit(habitat));
        this.runUntil(field, () -> combat.getHitPoints(habitat) < combat.getMaximumHitPoints(habitat), 300);

        int hitPoints = this.getHitPoints(combat, habitat);

        field.run(ATTACK_TICKS);
        lines.add("autocannon on a habitat (armor 1) for 240 ticks after the first hit: " + (hitPoints - this.getHitPoints(combat, habitat)) +
                  " hit points, from " + field.getDistance(jack, habitat.getPositionX(), habitat.getPositionY()) + " from its middle (box 47)");
        game.getUnitLifecycle().remove(habitat, RemovalCause.REMOVED);
        field.run(5);
        lines.add("cutter before its research: " + ModeUtils.checkOrder(game, jack, fitCutter));

        int alloy = field.getAlloy(faber);
        int condensate = economy.getAmount(faber, this.content.getCondensate());
        int tick = field.getTick();

        lines.add("workshop researches the cutter: " + actions.research(actions.getRequest(faber), workshop, this.findTech("cutter")) +
                  ", alloy " + alloy + " -> " + field.getAlloy(faber) + ", condensate " + condensate + " -> " +
                  economy.getAmount(faber, this.content.getCondensate()));
        this.runUntil(field, () -> !game.getSystem(ResearchSystem.KEY).isResearching(workshop), RESEARCH_LIMIT);
        lines.add("research done after " + (field.getTick() - tick) + " ticks");
        actions.research(actions.getRequest(faber), workshop, this.findTech("repair-arm"));
        this.runUntil(field, () -> !game.getSystem(ResearchSystem.KEY).isResearching(workshop), RESEARCH_LIMIT);

        lines.add("cutter " + field.getDistance(jack, workshop.getPositionX(), workshop.getPositionY()) + " from the middle of the workshop: " +
                  ModeUtils.checkOrder(game, jack, fitCutter));
        field.order(jack, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(MIDDLE_X, MIDDLE_Y + 260));
        field.runUntilRest(List.of(jack), REST_TICKS, ACTION_LIMIT);
        field.setAlloy(faber, 20);
        lines.add(field.getDistance(jack, workshop.getPositionX(), workshop.getPositionY()) + " from its middle with 20 alloy: " +
                  ModeUtils.checkOrder(game, jack, fitCutter));
        field.setAlloy(faber, START_AMOUNT);
        tick = field.getTick();
        lines.add("with 1000 alloy: " + ModeUtils.checkOrder(game, jack, fitCutter) + ", order " + field.order(jack, fitCutter, none));
        field.run(2);

        ActionVerdict moved = field.order(jack, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(MIDDLE_X + 300, MIDDLE_Y + 260));
        int x = jack.getPositionX();

        field.run(60);
        lines.add("alloy 1000 -> " + field.getAlloy(faber) + "; a move order during the swap: " + moved + ", moved " +
                  Math.abs(jack.getPositionX() - x) + " in 60 ticks, switching " + transformations.isTransforming(jack));
        this.runUntil(field, () -> !transformations.isTransforming(jack), ACTION_LIMIT);
        lines.add("the swap ended after " + (field.getTick() - tick) + " ticks: " + this.getName(jack) + ", " + field.describe(jack));

        Unit target = field.spawn(field.getSeren(), "habitat", MIDDLE_X - 240, MIDDLE_Y + 260);

        field.run(2);
        field.order(jack, orders.getType(StandardOrder.ATTACK), OrderTarget.ofUnit(target));
        this.runUntil(field, () -> combat.getHitPoints(target) < combat.getMaximumHitPoints(target), ACTION_LIMIT);

        int cutterStart = this.getHitPoints(combat, target);

        field.run(ATTACK_TICKS);
        lines.add("cutter on a habitat for 240 ticks after the first hit: " + (cutterStart - this.getHitPoints(combat, target)) +
                  " hit points, from " + field.getDistance(jack, target.getPositionX(), target.getPositionY()) + " from its middle (box 47)");

        field.order(jack, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(MIDDLE_X, MIDDLE_Y + 260));
        field.runUntilRest(List.of(jack), REST_TICKS, ACTION_LIMIT);
        tick = field.getTick();
        field.order(jack, fitSensor, none);
        this.runUntil(field, () -> this.getName(jack).equals("jack-sensor"), ACTION_LIMIT);
        lines.add("cutter to sensor: " + this.getName(jack) + " after " + (field.getTick() - tick) + " ticks, alloy " + field.getAlloy(faber));

        Unit plain = field.spawn(faber, "jack", STACK_X - 60, STACK_Y - 200);

        field.order(jack, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(STACK_X + 60, STACK_Y - 200));
        field.runUntilRest(List.of(jack), REST_TICKS, 3000);
        field.run(40);
        lines.add("sensor: " + this.getName(jack) + " can attack " + combat.canAttack(jack, target) + "; 208 from a stack in its smog: sight " +
                  visibility.getSightRange(jack) + ", the jack with the autocannon beside it " + visibility.getSightRange(plain) +
                  ", smog there " + game.getSystem(SmogSystem.KEY).isSmog(jack.getPositionX(), jack.getPositionY()));

        Unit hauler = field.spawn(faber, "hauler", MIDDLE_X + 120, MIDDLE_Y + 260);

        field.setAlloy(faber, START_AMOUNT);
        field.run(5);
        tick = field.getTick();
        lines.add("hauler next to the workshop, repair arm: " + ModeUtils.checkOrder(game, hauler, fitRepairArm) + ", order " +
                  field.order(hauler, fitRepairArm, none));
        this.runUntil(field, () -> this.getName(hauler).equals("hauler-repair"), ACTION_LIMIT);
        lines.add("the hauler is a " + this.getName(hauler) + " after " + (field.getTick() - tick) + " ticks, alloy 1000 -> " +
                  field.getAlloy(faber) + ", can attack " + combat.canAttack(hauler, target));
        field.order(hauler, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(STACK_X + 60, STACK_Y - 290));
        field.runUntilRest(List.of(hauler), REST_TICKS, 3000);
        lines.add("far from the workshop, next to the hauler with the repair arm: the sensor jack to the autocannon " +
                  ModeUtils.checkOrder(game, jack, fitAutocannon) + ", a jack 400 away to the cutter " +
                  ModeUtils.checkOrder(game, field.spawn(faber, "jack", STACK_X + 60, STACK_Y - 700), fitCutter));
        field.order(jack, fitAutocannon, none);
        this.runUntil(field, () -> this.getName(jack).equals("jack"), ACTION_LIMIT);
        lines.add("the jack is a " + this.getName(jack) + " again, alloy " + field.getAlloy(faber));
    }

    /**
     * Locks a Dome down while it trains and an Arsenal while it researches, packs a Crawler while it trains, and reports the time each had
     * left before and after.
     */
    private void runHold(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        ProductionSystem production = game.getSystem(ProductionSystem.KEY);
        ResearchSystem research = game.getSystem(ResearchSystem.KEY);
        EconomySystem economy = game.getSystem(EconomySystem.KEY);
        TransformationSystem transformations = game.getSystem(TransformationSystem.KEY);
        PlayerActions actions = game.getPlayerActions();
        Player seren = field.getSeren();
        Player faber = field.getFaber();
        Unit dome = field.findUnits(seren, "dome").get(0);
        Unit crawler = field.findUnits(faber, "crawler").get(0);
        Unit arsenal = field.spawn(seren, "arsenal", MIDDLE_X - 16, MIDDLE_Y);
        OrderTarget none = OrderTarget.ofPoint(dome.getPositionX(), dome.getPositionY());

        this.removeAll(field, seren, "tender");
        this.removeAll(field, faber, "gleaner");
        field.setAlloy(seren, START_AMOUNT);
        field.setAlloy(faber, START_AMOUNT);
        economy.setAmount(seren, this.content.getCondensate(), START_AMOUNT);
        field.run(2);

        lines.add("dome trains a tender: " + field.train(dome, "tender") + ", arsenal starts an upgrade: " +
                  actions.upgrade(actions.getRequest(seren), arsenal, this.content.getUpgrades().get(0)) + ", crawler trains a gleaner: " +
                  field.train(crawler, "gleaner"));
        field.run(100);

        int alloy = field.getAlloy(seren);

        lines.add("after 100 ticks: tender " + production.getQueueRemainingTime(dome) + " ticks left, upgrade " +
                  research.getResearchRemainingTime(arsenal) + ", gleaner " + production.getQueueRemainingTime(crawler) +
                  "; lock-down of the dome " + field.order(dome, this.findOrder("lock-down"), none) + ", of the arsenal " +
                  field.order(arsenal, this.findOrder("lock-down"), none) + ", pack of the crawler " +
                  field.order(crawler, this.findOrder("pack"), none));
        this.runUntil(field, () -> !transformations.isTransforming(dome) && !transformations.isTransforming(arsenal) &&
                                   !transformations.isTransforming(crawler), ACTION_LIMIT);
        lines.add("in tick " + field.getTick() + ": " + this.getName(dome) + ", " + this.getName(arsenal) + ", " + this.getName(crawler) +
                  "; tender " + production.getQueueRemainingTime(dome) + " left, upgrade " + research.getResearchRemainingTime(arsenal) +
                  ", gleaner " + production.getQueueRemainingTime(crawler));
        field.run(300);
        lines.add("300 ticks later: tender " + production.getQueueRemainingTime(dome) + " left (queue " + production.getQueueLength(dome) +
                  "), upgrade " + research.getResearchRemainingTime(arsenal) + " (researching " + research.isResearching(arsenal) + "), gleaner " +
                  production.getQueueRemainingTime(crawler) + " (queue " + production.getQueueLength(crawler) + "); alloy of seren " + alloy +
                  " -> " + field.getAlloy(seren) + ", tenders " + field.findUnits(seren, "tender").size() + ", gleaners " +
                  field.findUnits(faber, "gleaner").size());

        int tick = field.getTick();

        lines.add("unlock of the dome " + field.order(dome, this.findOrder("unlock"), none) + ", of the arsenal " +
                  field.order(arsenal, this.findOrder("unlock"), none) + ", deploy of the crawler " +
                  field.order(crawler, this.findOrder("deploy"), OrderTarget.ofPoint(crawler.getPositionX(), crawler.getPositionY())));
        this.runUntil(field, () -> !transformations.isTransforming(dome) && !transformations.isTransforming(arsenal), ACTION_LIMIT);

        int openTick = field.getTick();

        lines.add(this.getName(dome) + " and " + this.getName(arsenal) + " open " + (openTick - tick) + " ticks later: tender " +
                  production.getQueueRemainingTime(dome) + " left, upgrade " + research.getResearchRemainingTime(arsenal));
        this.runUntil(field, () -> !transformations.isTransforming(crawler), ACTION_LIMIT);

        int deployedTick = field.getTick();

        lines.add(this.getName(crawler) + " deployed " + (deployedTick - tick) + " ticks after the order: gleaner " +
                  production.getQueueRemainingTime(crawler) + " left");
        this.runUntil(field, () -> !field.findUnits(faber, "gleaner").isEmpty(), ACTION_LIMIT);
        lines.add("the gleaner came " + (field.getTick() - deployedTick) + " ticks after the crawler was deployed");
        this.runUntil(field, () -> !field.findUnits(seren, "tender").isEmpty(), ACTION_LIMIT);
        lines.add("the tender came " + (field.getTick() - openTick) + " ticks after the dome opened");
        this.runUntil(field, () -> !research.isResearching(arsenal), 3000);
        lines.add("the upgrade was done " + (field.getTick() - openTick) + " ticks after the arsenal opened");
    }

    /**
     * Puts an Extractor on a Vent, locks it down and opens it again, and reports the smog around the Vent each time.
     */
    private void runLockedVent(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        TransformationSystem transformations = game.getSystem(TransformationSystem.KEY);
        EconomySystem economy = game.getSystem(EconomySystem.KEY);
        Player seren = field.getSeren();
        OrderTarget none = OrderTarget.ofPoint(VENT_X, VENT_Y);

        field.run(5);
        lines.add("open vent: smog cells within 5 cells " + this.countSmog(game, VENT_X, VENT_Y, VENT_REACH));

        Unit extractor = field.spawn(seren, "extractor", VENT_X, VENT_Y);

        field.run(5);

        int condensate = economy.getAmount(seren, this.content.getCondensate());

        field.run(200);
        lines.add("extractor on it: smog cells " + this.countSmog(game, VENT_X, VENT_Y, VENT_REACH) + ", condensate in 200 ticks +" +
                  (economy.getAmount(seren, this.content.getCondensate()) - condensate));
        lines.add("lock-down: " + field.order(extractor, this.findOrder("lock-down"), none));
        this.runUntil(field, () -> !transformations.isTransforming(extractor), ACTION_LIMIT);
        field.run(5);
        condensate = economy.getAmount(seren, this.content.getCondensate());
        field.run(200);
        lines.add(this.getName(extractor) + ": smog cells " + this.countSmog(game, VENT_X, VENT_Y, VENT_REACH) + ", condensate in 200 ticks +" +
                  (economy.getAmount(seren, this.content.getCondensate()) - condensate));
        lines.add("unlock: " + field.order(extractor, this.findOrder("unlock"), none));
        this.runUntil(field, () -> !transformations.isTransforming(extractor), ACTION_LIMIT);
        field.run(200);
        lines.add(this.getName(extractor) + ": smog cells 200 ticks later " + this.countSmog(game, VENT_X, VENT_Y, VENT_REACH));
    }

    /**
     * Asks units to train and to build the other mode of themselves, then cancels the lock-down of a Dome, the raise of a Den and the brace of a
     * Bulwark with a queued move order, and reports each verdict, the alloy, and what the units do afterwards.
     */
    private void runModeRules(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        TransformationSystem transformations = field.getGame().getSystem(TransformationSystem.KEY);
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);
        OrderType move = this.content.getOrders().getType(StandardOrder.MOVE);
        Player seren = field.getSeren();
        Player faber = field.getFaber();
        Unit dome = field.findUnits(seren, "dome").get(0);
        Unit caravan = field.spawn(faber, "caravan", FABER_X, FABER_Y);
        Unit vehicle = field.spawn(faber, "caravan-packed", FABER_X - 300, FABER_Y);
        Unit jack = field.spawn(faber, "jack", FABER_X - 200, FABER_Y + 200);

        field.setAlloy(seren, RICH_AMOUNT);
        field.setAlloy(faber, RICH_AMOUNT);
        field.run(2);

        lines.add("train the other mode: dome-locked at a dome " + field.train(dome, "dome-locked") + ", caravan-packed at a caravan " +
                  field.train(caravan, "caravan-packed") + ", jack-cutter at a jack " + field.train(jack, "jack-cutter"));
        lines.add("build the other mode: caravan with a packed caravan " +
                  field.build(vehicle, "caravan", vehicle.getPositionX(), vehicle.getPositionY()) + "; alloy 5000 -> " + field.getAlloy(seren) +
                  " and " + field.getAlloy(faber));

        Unit den = field.spawn(faber, "den", FABER_X, FABER_Y - 400);

        field.getGame().getSystem(EconomySystem.KEY).setAmount(faber, this.content.getCondensate(), RICH_AMOUNT);
        lines.add("train den-2 at a den " + field.train(den, "den-2"));

        lines.add("lock-down of the dome: " + field.order(dome, this.findOrder("lock-down"), OrderTarget.NONE));
        field.run(20);
        lines.add("20 ticks later: switching " + transformations.isTransforming(dome) + ", cancelled " + transformations.cancelTransformation(dome));
        field.run(20);
        lines.add("20 ticks after the cancel: " + this.getName(dome) + ", switching " + transformations.isTransforming(dome));

        int alloy = field.getAlloy(faber);

        lines.add("raise of the den: " + field.order(den, this.findOrder("raise-2"), OrderTarget.NONE));
        field.run(20);

        int paid = field.getAlloy(faber);

        lines.add("20 ticks later: switching " + transformations.isTransforming(den) + ", cancelled " + transformations.cancelTransformation(den) +
                  ", alloy " + alloy + " -> " + paid + " -> " + field.getAlloy(faber));
        field.run(20);
        lines.add("20 ticks after the cancel: " + this.getName(den) + ", switching " + transformations.isTransforming(den));

        Unit bulwark = field.spawn(seren, "bulwark", MIDDLE_X, MIDDLE_Y);

        lines.add("brace of a bulwark with a move queued: " + field.order(bulwark, this.findOrder("brace"), OrderTarget.NONE) + ", " +
                  field.order(bulwark, move, OrderTarget.ofPoint(MIDDLE_X + 200, MIDDLE_Y), true));
        field.run(10);
        lines.add("10 ticks later: switching " + transformations.isTransforming(bulwark) + ", cancelled " +
                  transformations.cancelTransformation(bulwark));
        field.run(20);
        lines.add("20 ticks after the cancel: " + this.getName(bulwark) + ", switching " + transformations.isTransforming(bulwark) + ", moves " +
                  (orderSystem.findOrderType(bulwark) == move));
    }

    /**
     * Builds a Habitat with a Tender and a Den with a Drover beside a Hearth, each once untouched and once with {@value #SITE_DAMAGE} damage at
     * a quarter of its construction, then raises a Den and deploys a Yard vehicle, and reports the hit points at the start, at half the
     * construction and when complete, and before and after each switch.
     */
    private void runSiteHealth(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Player seren = field.getSeren();

        this.removeAll(field, seren, "tender");
        field.setAlloy(seren, RICH_AMOUNT);
        field.getGame().getSystem(EconomySystem.KEY).setAmount(seren, this.content.getCondensate(), RICH_AMOUNT);

        lines.add("habitat by a tender: " + this.buildSite(field, "tender", "habitat", SITE_X, 0));
        lines.add("habitat by a tender, damaged: " + this.buildSite(field, "tender", "habitat", SITE_X + SITE_STEP, SITE_DAMAGE));

        field.spawn(seren, "hearth", SITE_X + SITE_STEP, MIDDLE_Y + HEARTH_OFFSET);
        lines.add("den by a drover: " + this.buildSite(field, "drover", "den", SITE_X + 2 * SITE_STEP, 0));
        lines.add("den by a drover, damaged: " + this.buildSite(field, "drover", "den", SITE_X + 3 * SITE_STEP, SITE_DAMAGE));

        Unit den = field.spawn(seren, "den", SITE_X + 4 * SITE_STEP, MIDDLE_Y);
        Unit yard = field.spawn(field.getFaber(), "yard-packed", FABER_X, FABER_Y);

        lines.add("den raise: " + this.runSwitch(field, den, "raise-2"));
        lines.add("yard deploy: " + this.runSwitch(field, yard, "deploy"));
    }

    /**
     * Has a new builder of the person place a building at a point on the middle row and describes the hit points of the site at the start, at
     * half the construction and when complete; a damage above {@code 0} is taken from the site at a quarter of the construction.
     */
    private @NotNull String buildSite(@NotNull ScenarioField field, @NotNull String builderType, @NotNull String siteType, int x, int damage) {
        Game game = field.getGame();
        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        ConstructionSystem construction = game.getSystem(ConstructionSystem.KEY);
        Player seren = field.getSeren();
        Unit builder = field.spawn(seren, builderType, x, MIDDLE_Y + SITE_STEP);
        List<Unit> before = field.findUnits(seren, siteType);
        ActionVerdict verdict = field.build(builder, siteType, x, MIDDLE_Y);

        this.runUntil(field, () -> field.findUnits(seren, siteType).size() > before.size(), SWITCH_LIMIT);

        List<Unit> after = new ArrayList<>(field.findUnits(seren, siteType));

        after.removeAll(before);

        if (after.isEmpty()) {
            return "build order " + verdict + ", nothing was placed";
        }

        Unit site = after.getFirst();
        int total = construction.getConstructionTotalTime(site);
        String start = this.describeHealth(combat, site);

        this.runUntil(field, () -> construction.getConstructionRemainingTime(site) <= total * 3 / 4, total);

        if (damage > 0) {
            combat.setHitPoints(site, combat.getHitPoints(site) - damage * FixedPointUtils.ONE);
        }

        this.runUntil(field, () -> construction.getConstructionRemainingTime(site) <= total / 2, total);

        String half = this.describeHealth(combat, site);

        this.runUntil(field, site::isComplete, total * 2);
        game.getUnitLifecycle().remove(builder, RemovalCause.REMOVED);

        return "start " + start + ", half " + half + ", complete " + site.isComplete() + " " + this.describeHealth(combat, site);
    }

    /**
     * Orders a unit to switch its mode and describes its hit points before and after, the verdict and the ticks the switch took.
     */
    private @NotNull String runSwitch(@NotNull ScenarioField field, @NotNull Unit unit, @NotNull String order) {
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        UnitType before = unit.findType();
        String health = this.describeHealth(combat, unit);
        ActionVerdict verdict = field.order(unit, field.getOrder(order), OrderTarget.NONE);
        int ticks = this.runUntil(field, () -> unit.findType() != before, SWITCH_LIMIT);

        return health + ", order " + verdict + ", after " + ticks + " ticks " + field.describe(unit) + " " + this.describeHealth(combat, unit);
    }

    /**
     * Describes the hit points of a unit out of its full hit points.
     */
    private @NotNull String describeHealth(@NotNull CombatSystem combat, @NotNull Unit unit) {
        float hitPoints = combat.getHitPoints(unit) / (float) FixedPointUtils.ONE;

        return String.format(Locale.ROOT, "%.1f/%d", hitPoints, combat.getMaximumHitPoints(unit) / FixedPointUtils.ONE);
    }

    /**
     * Orders an idle Tender to build a Habitat with two more queued behind it and reports where and when each is placed with the alloy before
     * and after; then orders another Tender to build two and gives it a move order without queueing once the first is placed.
     */
    private void runBuildChain(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);
        UnitType habitat = field.getType("habitat");
        Player seren = field.getSeren();

        this.removeAll(field, seren, "tender");
        this.removeAll(field, seren, "habitat");

        Unit worker = field.spawn(seren, "tender", CHAIN_X - 60, MIDDLE_Y + 90);

        field.setAlloy(seren, START_AMOUNT);
        field.run(5);

        ActionVerdict first = field.build(worker, "habitat", CHAIN_X, MIDDLE_Y);
        ActionVerdict second = field.order(worker, orders.getType(StandardOrder.BUILD),
                                           OrderTarget.of(CHAIN_X + CHAIN_STEP, MIDDLE_Y, null, habitat), true);
        ActionVerdict third = field.order(worker, orders.getType(StandardOrder.BUILD),
                                          OrderTarget.of(CHAIN_X + 2 * CHAIN_STEP, MIDDLE_Y, null, habitat), true);

        lines.add("three habitats from " + CHAIN_X + "," + MIDDLE_Y + " in steps of " + CHAIN_STEP + ": " + first + ", queued " + second + ", " +
                  third + "; queued orders " + orderSystem.getQueuedOrderCount(worker) + ", alloy 1000 -> " + field.getAlloy(seren));

        List<Unit> seen = new ArrayList<>();
        int startTick = field.getTick();
        int alloy = field.getAlloy(seren);

        while (field.getTick() - startTick < 6000 && (seen.size() < 3 || !seen.get(seen.size() - 1).isComplete())) {
            field.run(1);

            for (Unit placed : field.findUnits(seren, "habitat")) {
                if (!seen.contains(placed)) {
                    seen.add(placed);
                    lines.add("habitat " + seen.size() + " placed at " + placed.getPositionX() + "," + placed.getPositionY() + " in tick " +
                              (field.getTick() - startTick) + ", alloy " + alloy + " -> " + field.getAlloy(seren) + ", queued orders " +
                              orderSystem.getQueuedOrderCount(worker));
                    alloy = field.getAlloy(seren);
                }
            }
        }

        field.run(20);
        lines.add("all complete " + seen.stream().allMatch(Unit::isComplete) + " in tick " + (field.getTick() - 20 - startTick) +
                  "; then " + field.describe(worker));

        Unit mover = field.spawn(seren, "tender", CHAIN_X - 60, MIDDLE_Y + CHAIN_ROW + 90);
        int before = field.findUnits(seren, "habitat").size();

        field.build(mover, "habitat", CHAIN_X, MIDDLE_Y + CHAIN_ROW);
        field.order(mover, orders.getType(StandardOrder.BUILD), OrderTarget.of(CHAIN_X + CHAIN_STEP, MIDDLE_Y + CHAIN_ROW, null, habitat), true);
        this.runUntil(field, () -> field.findUnits(seren, "habitat").size() > before, ACTION_LIMIT);

        ActionVerdict moved = field.order(mover, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(CHAIN_X - 200, MIDDLE_Y + CHAIN_ROW + 200));
        int queued = orderSystem.getQueuedOrderCount(mover);

        field.run(1500);
        lines.add("second tender: build and one queued, a move without queueing after the first was placed: " + moved + ", queued orders " +
                  queued + "; 1500 ticks later habitats in its row " + (field.findUnits(seren, "habitat").size() - before) + ", " +
                  field.describe(mover));
    }

    /**
     * Leaves two wrecks of Rams, lets a Gleaner salvage the second for a while, and reports when each rusts away.
     */
    private void runWreckRust(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);
        WreckSystem wrecks = game.getSystem(WreckSystem.KEY);

        this.removeAll(field, field.getFaber(), "gleaner");

        Unit lone = field.spawn(field.getFaber(), "ram", FABER_X, FABER_Y);
        Unit salvaged = field.spawn(field.getFaber(), "ram", FABER_X - 300, FABER_Y);

        game.getUnitLifecycle().remove(lone, RemovalCause.DEATH);
        game.getUnitLifecycle().remove(salvaged, RemovalCause.DEATH);
        this.runUntil(field, () -> this.findWreckAt(field, FABER_X, FABER_Y) != null, 200);

        Unit loneWreck = this.findWreckAt(field, FABER_X, FABER_Y);
        Unit salvagedWreck = this.findWreckAt(field, FABER_X - 300, FABER_Y);

        if (loneWreck == null || salvagedWreck == null) {
            lines.add("a wreck is missing");

            return;
        }

        int startTick = field.getTick();
        Unit gleaner = field.spawn(field.getFaber(), "gleaner", FABER_X - 300, FABER_Y + 120);

        field.run(1000);

        int remaining = wrecks.getRemainingTime(salvagedWreck);

        field.order(gleaner, this.content.getOrders().getType(StandardOrder.GATHER), OrderTarget.ofUnit(salvagedWreck));
        field.run(400);

        int salvageRemaining = wrecks.getRemainingTime(salvagedWreck);

        field.order(gleaner, this.content.getOrders().getType(StandardOrder.MOVE), OrderTarget.ofPoint(FABER_X - 300, FABER_Y + 300));
        lines.add("two ram wrecks; after 1000 ticks the second has " + remaining + " ticks left; a gleaner salvages it for 400 ticks: " +
                  salvageRemaining + " ticks left, alloy " + harvest.getResourceAmount(salvagedWreck) + " of " +
                  wrecks.getFullAmount(salvagedWreck) + ", the first has " + wrecks.getRemainingTime(loneWreck) + " left");
        this.runUntil(field, () -> !loneWreck.isInGame(), WreckSystem.RUST_TICKS);
        lines.add("the first wreck rusted away " + (field.getTick() - startTick) + " ticks after it appeared, the second has " +
                  wrecks.getRemainingTime(salvagedWreck) + " left");
        this.runUntil(field, () -> !salvagedWreck.isInGame(), WreckSystem.RUST_TICKS);
        lines.add("the second wreck rusted away " + (field.getTick() - startTick) + " ticks after it appeared");
    }

    /**
     * Runs ticks of the game until a condition holds.
     *
     * @return the ticks that ran
     */
    private int runUntil(@NotNull ScenarioField field, @NotNull BooleanSupplier condition, int limit) {
        int ticks = 0;

        while (ticks < limit && !condition.getAsBoolean()) {
            field.run(1);
            ticks++;
        }

        return ticks;
    }

    /**
     * Removes every unit of a player that has a type from the game.
     */
    private void removeAll(@NotNull ScenarioField field, @NotNull Player owner, @NotNull String type) {
        for (Unit unit : field.findUnits(owner, type)) {
            field.getGame().getUnitLifecycle().remove(unit, RemovalCause.REMOVED);
        }
    }

    /**
     * Finds a wreck whose position lies within {@value #WRECK_REACH} world units of a point in both directions.
     */
    private @Nullable Unit findWreckAt(@NotNull ScenarioField field, int x, int y) {
        EntityPool<Unit> pool = field.getGame().getPool(Unit.KIND);
        WreckSystem wrecks = field.getGame().getSystem(WreckSystem.KEY);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.isInGame() && wrecks.isWreck(unit) && Math.abs(unit.getPositionX() - x) <= WRECK_REACH &&
                Math.abs(unit.getPositionY() - y) <= WRECK_REACH) {
                return unit;
            }
        }

        return null;
    }

    private @NotNull OrderType findOrder(@NotNull String name) {
        for (OrderType order : this.content.getModeOrders()) {
            if (order.getId().getName().equals(name)) {
                return order;
            }
        }

        throw Exceptions.newIllegalArgumentException("The content has no mode order {0}.", name);
    }

    private @NotNull TechType findTech(@NotNull String name) {
        for (TechType tech : this.content.getTechs()) {
            if (tech.getId().getName().equals(name)) {
                return tech;
            }
        }

        throw Exceptions.newIllegalArgumentException("The content has no tech {0}.", name);
    }

    private @NotNull String getName(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null ? type.getId().getName() : "?";
    }

    private int getHitPoints(@NotNull CombatSystem combat, @NotNull Unit unit) {
        return combat.getHitPoints(unit) >> FixedPointUtils.FRACTION_BITS;
    }

    private void halve(@NotNull CombatSystem combat, @NotNull Unit unit) {
        combat.setHitPoints(unit, combat.getMaximumHitPoints(unit) / 2);
    }

    /**
     * Counts the cells with smog among the cells whose middle lies within a number of cells of a point in both directions.
     */
    private int countSmog(@NotNull Game game, int x, int y, int cells) {
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        int count = 0;

        for (int row = -cells; row <= cells; row++) {
            for (int column = -cells; column <= cells; column++) {
                if (smog.isSmog(x + column * CELL, y + row * CELL)) {
                    count++;
                }
            }
        }

        return count;
    }
}
