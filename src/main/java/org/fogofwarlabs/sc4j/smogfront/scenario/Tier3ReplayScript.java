package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.action.PlayerActions;
import org.fogofwarlabs.sc4j.engine.cargo.CargoSystem;
import org.fogofwarlabs.sc4j.engine.command.CommandSink;
import org.fogofwarlabs.sc4j.engine.content.definition.PlayerProperties;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.fogofwarlabs.sc4j.engine.production.PlacementRules;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.simulation.TickInputs;
import org.fogofwarlabs.sc4j.smogfront.ability.MinuteEnergySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontAbilitySystem;
import org.fogofwarlabs.sc4j.smogfront.cheat.Cheat;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Supplier;

/**
 * Gives the tier 3 commands of both sides of the recorded tier 3 game ({@link Tier3Scenarios#REPLAY}), whose two computer players play the
 * rest of the game.
 * <p>
 * Both players take the supply cheat at the start, and the resources of a scripted order that lacks them right before it, so that the
 * computer player cannot spend them first. Faber researches Refit II and III, builds a Workshop and a Gantry if it has none, three Gyros, a
 * Skyhook and a Rigger. Seren builds a Garrison, a Foundry, an Arsenal, an Observatory and an Airdock if it has none, a Proctor, three Swifts
 * and two Aerostats, and sends them to the Faber base once they are all there; the Gyros set out for the Seren base at the same time. The
 * Skyhook takes two Gleaners in, sets them down and lifts a wreck once one lies on the map. The Rigger overcharges the Skyhook, hijacks an
 * enemy machine that comes near and rigs a Stack; the Proctor sends a pressure wave at Faber units near it.
 * <p>
 * Determinism contract: the commands depend only on the tick and the state of the game before it.
 */
final class Tier3ReplayScript implements TickInputs {
    private static final int CELL = 32;
    private static final int STEP = 10;
    private static final int RETRY_TICKS = 600;
    private static final int VEHICLE_TICKS = 200;

    private static final int FUND_ALLOY = 300;
    private static final int FUND_CONDENSATE = 200;

    private static final int SITE_RADIUS = 20;
    private static final int SITE_STEP = 2;

    private static final int GYROS = 3;
    private static final int SWIFTS = 3;
    private static final int AEROSTATS = 2;
    private static final int CARGO = 2;

    private static final int UNLOAD_SHIFT = 8 * CELL;
    private static final int HIJACK_REACH = 10 * CELL;
    private static final int WAVE_REACH = 7 * CELL;

    private static final int OVERCHARGE_ENERGY = 50;
    private static final int HIJACK_ENERGY = 100;
    private static final int RIG_ENERGY = 75;
    private static final int WAVE_ENERGY = 75;

    private static final @NotNull String PACKED = "-packed";
    private static final @NotNull List<@NotNull String> FABER_VEHICLES = List.of("workshop", "gantry");
    private static final @NotNull List<@NotNull String> SEREN_BUILDINGS = List.of("garrison", "foundry", "arsenal", "observatory", "airdock");
    private static final @NotNull List<@NotNull String> SEREN_PREREQUISITES = List.of("dome", "garrison", "foundry", "arsenal", "arsenal");

    private final @NotNull SmogfrontContent content;
    private final @NotNull Player seren;
    private final @NotNull Player faber;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull MutableOrderTarget target;

    private final @NotNull List<@NotNull String> notes;
    private final @NotNull Set<@NotNull String> noted;

    private boolean cheated;
    private int faberBuildTick;
    private final int @NotNull [] serenBuildTicks;
    private boolean attacked;
    private boolean overcharged;
    private boolean hijacked;
    private boolean rigged;
    private boolean loaded;
    private boolean unloaded;
    private boolean lifted;

    /**
     * Creates a {@link Tier3ReplayScript} instance.
     *
     * @param content the game's content
     * @param seren   the Seren player, also played by the computer
     * @param faber   the Faber player
     */
    Tier3ReplayScript(@NotNull SmogfrontContent content, @NotNull Player seren, @NotNull Player faber) {
        this.content = content;
        this.seren   = seren;
        this.faber   = faber;

        this.command = content.getCommands().getOrderCommand();
        this.target  = new MutableOrderTarget();

        this.notes = new ArrayList<>();
        this.noted = new HashSet<>();

        this.cheated         = false;
        this.faberBuildTick  = -VEHICLE_TICKS;
        this.serenBuildTicks = new int[SEREN_BUILDINGS.size()];
        this.attacked        = false;
        this.overcharged     = false;
        this.hijacked        = false;
        this.rigged          = false;
        this.loaded          = false;
        this.unloaded        = false;
        this.lifted          = false;

        Arrays.fill(this.serenBuildTicks, -RETRY_TICKS);
    }


    /**
     * @return what the script did and was refused, each the first time, with its tick
     */
    @NotNull List<@NotNull String> getNotes() {
        return this.notes;
    }

    /**
     * Hands over the commands of a tick: the cheats first, then every {@value #STEP} ticks the next steps of both plans.
     *
     * @param game the game in its state before the tick's commands
     * @param tick the tick
     * @param sink the sink of the commands, which executes them
     */
    @Override
    public void submitInputs(@NotNull Game game, int tick, @NotNull CommandSink sink) {
        if (!this.cheated) {
            for (Player player : List.of(this.seren, this.faber)) {
                this.cheat(sink, player, Cheat.NO_SUPPLY_LIMIT, 0);
            }

            this.cheated = true;

            return;
        }

        if (tick % STEP != 0) {
            return;
        }

        Unit crawler = this.findUnit(game, this.faber, "crawler");

        if (crawler != null) {
            this.buildFaber(game, tick, sink, crawler);
        }

        this.buildSeren(game, tick, sink);
        this.train(game, sink);
        this.attack(game, sink);
        this.useSkyhook(game, sink);
        this.useRigger(game, sink);
        this.useProctor(game, sink);
    }

    /**
     * Researches Refit II and III at the Crawler and has it build a Workshop and a Gantry if the player has none, each at the first free site
     * near it.
     */
    private void buildFaber(@NotNull Game game, int tick, @NotNull CommandSink sink, @NotNull Unit crawler) {
        TechType refit2 = this.getTech(game, "refit-2");
        TechType refit3 = this.getTech(game, "refit-3");

        if (!this.isResearched(game, refit2)) {
            this.research(game, sink, crawler, refit2);

            return;
        }

        if (!this.isResearched(game, refit3)) {
            this.research(game, sink, crawler, refit3);
        }

        if (tick - this.faberBuildTick < VEHICLE_TICKS) {
            return;
        }

        Map<String, Integer> wanted = new HashMap<>();

        for (String name : FABER_VEHICLES) {
            int count = wanted.merge(name, 1, Integer::sum);

            if (this.countUnits(game, this.faber, name) + this.countUnits(game, this.faber, name + PACKED) >= count) {
                continue;
            }

            if ((!name.equals("gantry") || this.isResearched(game, refit3)) && this.orderVehicle(game, sink, crawler, name + PACKED)) {
                this.faberBuildTick = tick;
            }

            return;
        }
    }

    /**
     * Has a Tender of its own build each Seren building of the plan that is missing once what it needs stands complete, at the first free
     * site near the Dome.
     */
    private void buildSeren(@NotNull Game game, int tick, @NotNull CommandSink sink) {
        Unit dome = this.findUnit(game, this.seren, "dome");
        Unit tender = this.findUnit(game, this.seren, "tender");

        for (int index = 0; index < SEREN_BUILDINGS.size() && dome != null && tender != null; index++) {
            String name = SEREN_BUILDINGS.get(index);
            Unit prerequisite = this.findUnit(game, this.seren, SEREN_PREREQUISITES.get(index));

            if (this.findUnit(game, this.seren, name) == null && prerequisite != null && prerequisite.isComplete() &&
                tick - this.serenBuildTicks[index] >= RETRY_TICKS && this.construct(game, sink, tender, dome, name)) {
                this.serenBuildTicks[index] = tick;
            }

            tender = this.findNext(game, tender);
        }
    }

    /**
     * Keeps a Skyhook and {@value #GYROS} Gyros coming from the deployed Gantry, a Rigger from the deployed Workshop, a Proctor from the
     * Garrison, and {@value #SWIFTS} Swifts and {@value #AEROSTATS} Aerostats from the Airdock, one at a time at each producer.
     */
    private void train(@NotNull Game game, @NotNull CommandSink sink) {
        Unit gantry = this.findUnit(game, this.faber, "gantry");
        Unit workshop = this.findUnit(game, this.faber, "workshop");
        Unit garrison = this.findUnit(game, this.seren, "garrison");
        Unit airdock = this.findUnit(game, this.seren, "airdock");

        if (gantry != null && this.countUnits(game, this.faber, "skyhook") == 0) {
            this.trainUnit(game, sink, gantry, "skyhook");
        } else if (gantry != null && this.countUnits(game, this.faber, "gyro") < GYROS) {
            this.trainUnit(game, sink, gantry, "gyro");
        }

        if (workshop != null && this.countUnits(game, this.faber, "rigger") == 0) {
            this.trainUnit(game, sink, workshop, "rigger");
        }

        if (garrison != null && this.findUnit(game, this.seren, "observatory") != null && this.countUnits(game, this.seren, "proctor") == 0) {
            this.trainUnit(game, sink, garrison, "proctor");
        }

        if (airdock != null && this.countUnits(game, this.seren, "swift") < SWIFTS) {
            this.trainUnit(game, sink, airdock, "swift");
        } else if (airdock != null && this.countUnits(game, this.seren, "aerostat") < AEROSTATS) {
            this.trainUnit(game, sink, airdock, "aerostat");
        }
    }

    /**
     * Sends the Seren air units and the Proctor to the Crawler and the Gyros to the Dome, all on attack-move, once the Seren air force and the
     * Gyros are all there.
     */
    private void attack(@NotNull Game game, @NotNull CommandSink sink) {
        Unit dome = this.findUnit(game, this.seren, "dome");
        Unit crawler = this.findUnit(game, this.faber, "crawler");

        if (this.attacked || dome == null || crawler == null || this.countUnits(game, this.faber, "gyro") < GYROS ||
            this.countUnits(game, this.seren, "swift") < SWIFTS || this.countUnits(game, this.seren, "aerostat") < AEROSTATS) {
            return;
        }

        OrderType attackMove = this.content.getOrders().getType(StandardOrder.ATTACK_MOVE);
        OrderTarget serenBase = OrderTarget.ofPoint(dome.getPositionX(), dome.getPositionY());
        OrderTarget faberBase = OrderTarget.ofPoint(crawler.getPositionX(), crawler.getPositionY());

        for (String name : List.of("swift", "aerostat", "proctor")) {
            for (Unit unit = this.findUnit(game, this.seren, name); unit != null; unit = this.findNext(game, unit)) {
                this.submit(game, sink, unit, attackMove, faberBase, false);
            }
        }

        for (Unit gyro = this.findUnit(game, this.faber, "gyro"); gyro != null; gyro = this.findNext(game, gyro)) {
            this.submit(game, sink, gyro, attackMove, serenBase, false);
        }

        this.note(game, "air forces sent from " + this.describe(dome) + " and " + this.describe(crawler));
        this.attacked = true;
    }

    /**
     * Has the Skyhook load two Gleaners, set them down and lift a wreck.
     */
    private void useSkyhook(@NotNull Game game, @NotNull CommandSink sink) {
        CargoSystem cargo = game.getSystem(CargoSystem.KEY);
        Unit skyhook = this.findUnit(game, this.faber, "skyhook");

        if (skyhook == null || !skyhook.isComplete()) {
            return;
        }

        if (!this.loaded) {
            Unit first = this.findUnit(game, this.faber, "gleaner");
            Unit second = first == null ? null : this.findNext(game, first);

            if (first != null && second != null) {
                this.submit(game, sink, skyhook, this.getOrder(game, "load"), OrderTarget.ofUnit(first), false);
                this.submit(game, sink, skyhook, this.getOrder(game, "load"), OrderTarget.ofUnit(second), true);
                this.note(game, "skyhook loads two gleaners from " + this.describe(skyhook));
                this.loaded = true;
            }
        } else if (!this.unloaded && cargo.getPassengerCount(skyhook) >= CARGO) {
            this.target.setPoint(skyhook.getPositionX() + UNLOAD_SHIFT, skyhook.getPositionY());
            this.submit(game, sink, skyhook, this.getOrder(game, "unload"), this.target, false);
            this.note(game, "skyhook unloads at " + this.describe(skyhook));
            this.unloaded = true;
        } else if (this.unloaded && !this.lifted && cargo.getPassengerCount(skyhook) == 0) {
            Unit wreck = this.findWreck(game);

            if (wreck != null && game.getSystem(WreckLiftSystem.KEY).checkLift(skyhook, wreck).isAllowed()) {
                this.submit(game, sink, skyhook, this.getOrder(game, "lift"), OrderTarget.ofUnit(wreck), false);
                this.note(game, "skyhook lifts " + this.describe(wreck));
                this.lifted = true;
            }
        }
    }

    /**
     * Has the Rigger overcharge the Skyhook, hijack the first enemy machine that comes within {@value #HIJACK_REACH} world units, and rig the
     * Stack nearest to it, each once its energy allows.
     */
    private void useRigger(@NotNull Game game, @NotNull CommandSink sink) {
        Unit rigger = this.findUnit(game, this.faber, "rigger");
        Unit skyhook = this.findUnit(game, this.faber, "skyhook");

        if (rigger == null || !rigger.isComplete()) {
            return;
        }

        int energy = MinuteEnergySystem.getPoints(game.getSystem(EnergySystem.KEY), rigger);
        OrderType hijack = this.getOrder(game, "hijack");
        Unit victim = this.findTarget(game, rigger, hijack, this.seren, HIJACK_REACH);

        if (!this.overcharged && skyhook != null && energy >= OVERCHARGE_ENERGY) {
            this.submit(game, sink, rigger, this.getOrder(game, "overcharge"), OrderTarget.ofUnit(skyhook), false);
            this.note(game, "rigger overcharges the skyhook");
            this.overcharged = true;
        } else if (this.overcharged && !this.hijacked && victim != null && energy >= HIJACK_ENERGY) {
            this.submit(game, sink, rigger, hijack, OrderTarget.ofUnit(victim), false);
            this.note(game, "rigger hijacks " + this.describe(victim));
            this.hijacked = true;
        } else if (this.hijacked && !this.rigged && energy >= RIG_ENERGY) {
            Unit stack = this.findNearest(game, rigger, "stack");

            if (stack != null) {
                this.submit(game, sink, rigger, this.getOrder(game, "rig"), OrderTarget.ofUnit(stack), false);
                this.note(game, "rigger rigs " + this.describe(stack));
                this.rigged = true;
            }
        }
    }

    /**
     * Has the Proctor send a pressure wave at the first Faber unit within {@value #WAVE_REACH} world units whenever it may.
     */
    private void useProctor(@NotNull Game game, @NotNull CommandSink sink) {
        Unit proctor = this.findUnit(game, this.seren, "proctor");

        if (proctor == null || !proctor.isComplete() || MinuteEnergySystem.getPoints(game.getSystem(EnergySystem.KEY), proctor) < WAVE_ENERGY) {
            return;
        }

        OrderType wave = this.getOrder(game, "pressure-wave");
        Unit victim = this.findTarget(game, proctor, wave, this.faber, WAVE_REACH);

        if (victim != null) {
            this.target.setPoint(victim.getPositionX(), victim.getPositionY());
            this.submit(game, sink, proctor, wave, this.target, false);
            this.note(game, "proctor sends a pressure wave at " + this.describe(victim));
        }
    }

    private @Nullable Unit findTarget(@NotNull Game game, @NotNull Unit caster, @NotNull OrderType ability, @NotNull Player enemy, int reach) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(game);
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findOwner() == enemy &&
                IntegerMathUtils.isWithinDistance(caster.getPositionX(), caster.getPositionY(), unit.getPositionX(), unit.getPositionY(), reach) &&
                abilities.isSelected(caster, ability, unit) && abilities.check(caster, ability, OrderTarget.ofUnit(unit)).isAllowed()) {
                return unit;
            }
        }

        return null;
    }

    private boolean orderVehicle(@NotNull Game game, @NotNull CommandSink sink, @NotNull Unit crawler, @NotNull String type) {
        DeploySites sites = game.getSystem(DeploySites.KEY);
        PlayerActions actions = game.getPlayerActions();
        UnitType vehicle = this.getType(game, type);

        if (!this.afford(sink, this.faber, () -> actions.checkTraining(actions.getRequest(this.faber), crawler, vehicle)).isAllowed()) {
            return false;
        }

        for (int radius = SITE_STEP * 2; radius <= SITE_RADIUS; radius += SITE_STEP) {
            for (int offsetY = -radius; offsetY <= radius; offsetY += SITE_STEP) {
                for (int offsetX = -radius; offsetX <= radius; offsetX += SITE_STEP) {
                    int x = crawler.getPositionX() + offsetX * CELL;
                    int y = crawler.getPositionY() + offsetY * CELL;

                    if (Math.max(Math.abs(offsetX), Math.abs(offsetY)) == radius && sites.checkSite(crawler, vehicle, x, y).isAllowed()) {
                        this.target.setPoint(x, y).setOperand(vehicle);
                        this.submit(game, sink, crawler, sites.getVehicleOrder(), this.target, false);
                        this.note(game, type + " ordered at " + x + "," + y);

                        return true;
                    }
                }
            }
        }

        return false;
    }

    private boolean construct(@NotNull Game game, @NotNull CommandSink sink, @NotNull Unit tender, @NotNull Unit dome, @NotNull String type) {
        PlayerActions actions = game.getPlayerActions();
        PlacementRules rules = game.getSystem(ConstructionSystem.KEY).getPlacementRules();
        UnitType building = this.getType(game, type);
        ActionVerdict verdict = this.afford(sink, this.seren, () -> actions.checkConstruction(actions.getRequest(this.seren), tender, building));

        this.note(game, type + " " + verdict);

        if (!verdict.isAllowed()) {
            return false;
        }

        for (int radius = SITE_STEP * 4; radius <= SITE_RADIUS; radius += SITE_STEP) {
            for (int offsetY = -radius; offsetY <= radius; offsetY += SITE_STEP) {
                for (int offsetX = -radius; offsetX <= radius; offsetX += SITE_STEP) {
                    int x = dome.getPositionX() + offsetX * CELL;
                    int y = dome.getPositionY() + offsetY * CELL;

                    if (Math.max(Math.abs(offsetX), Math.abs(offsetY)) == radius && rules.checkSite(tender, building, x, y, this.seren).isAllowed()) {
                        sink.submit(this.seren, this.content.getCommands().getConstructCommand(),
                                    this.content.getCommands().getConstructCommand().create(game, tender, building, x, y, false));
                        this.note(game, type + " ordered at " + x + "," + y);

                        return true;
                    }
                }
            }
        }

        return false;
    }

    private void research(@NotNull Game game, @NotNull CommandSink sink, @NotNull Unit producer, @NotNull TechType tech) {
        PlayerActions actions = game.getPlayerActions();
        ActionVerdict verdict = this.afford(sink, this.faber, () -> actions.checkResearch(actions.getRequest(this.faber), producer, tech));

        this.note(game, tech.getId().getName() + " " + verdict);

        if (verdict.isAllowed()) {
            sink.submit(this.faber, this.content.getCommands().getResearchTechCommand(),
                        this.content.getCommands().getResearchTechCommand().create(game, producer, tech));
        }
    }

    private void trainUnit(@NotNull Game game, @NotNull CommandSink sink, @NotNull Unit producer, @NotNull String type) {
        Player owner = producer.findOwner();
        PlayerActions actions = game.getPlayerActions();
        UnitType unitType = this.getType(game, type);

        if (owner == null || !producer.isComplete() || game.getSystem(ProductionSystem.KEY).getQueueLength(producer) > 0) {
            return;
        }

        ActionVerdict verdict = this.afford(sink, owner, () -> actions.checkTraining(actions.getRequest(owner), producer, unitType));

        if (verdict.isAllowed()) {
            sink.submit(owner, this.content.getCommands().getTrainCommand(),
                        this.content.getCommands().getTrainCommand().create(game, producer, unitType));
        }

        this.note(game, type + " " + verdict);
    }

    private @NotNull String describe(@NotNull Unit unit) {
        return unit.findType().getId().getName() + "@" + unit.getPositionX() + "," + unit.getPositionY();
    }

    private void note(@NotNull Game game, @NotNull String note) {
        if (this.noted.add(note)) {
            this.notes.add(game.getClock().getTick() + ": " + note);
        }
    }

    /**
     * Checks an action and, if only resources are missing, gives the player the resources of one scripted order and checks it again.
     */
    private @NotNull ActionVerdict afford(@NotNull CommandSink sink, @NotNull Player player, @NotNull Supplier<@NotNull ActionVerdict> check) {
        ActionVerdict verdict = check.get();

        if (verdict.getReason() != ActionVerdict.Reason.MISSING_RESOURCE) {
            return verdict;
        }

        this.cheat(sink, player, Cheat.ALLOY, FUND_ALLOY);
        this.cheat(sink, player, Cheat.CONDENSATE, FUND_CONDENSATE);

        return check.get();
    }

    private void cheat(@NotNull CommandSink sink, @NotNull Player player, @NotNull Cheat cheat, int amount) {
        sink.submit(player, this.content.getCheatCommand(), this.content.getCheatCommand().create(cheat, amount));
    }

    private void submit(@NotNull Game game, @NotNull CommandSink sink, @NotNull Unit unit,
                        @NotNull OrderType order, @NotNull OrderTarget target, boolean queued) {
        Player owner = unit.findOwner();

        if (owner != null) {
            sink.submit(owner, this.command, this.command.create(game, unit, order, target, queued));
        }
    }

    private boolean isResearched(@NotNull Game game, @NotNull TechType tech) {
        return game.getContent().getPlayerTable(TechType.KIND).get(PlayerProperties.TECH_RESEARCHED, this.faber, tech);
    }

    private int countUnits(@NotNull Game game, @NotNull Player owner, @NotNull String type) {
        int count = 0;

        for (Unit unit = this.findUnit(game, owner, type); unit != null; unit = this.findNext(game, unit)) {
            count++;
        }

        return count;
    }

    private @Nullable Unit findNext(@NotNull Game game, @NotNull Unit previous) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        for (Unit unit = pool.findNextUsed(previous); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findType() == previous.findType() && unit.findOwner() == previous.findOwner()) {
                return unit;
            }
        }

        return null;
    }

    private @Nullable Unit findUnit(@NotNull Game game, @Nullable Player owner, @NotNull String type) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        UnitType unitType = this.getType(game, type);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findType() == unitType && unit.findOwner() == owner) {
                return unit;
            }
        }

        return null;
    }

    private @Nullable Unit findNearest(@NotNull Game game, @NotNull Unit from, @NotNull String type) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        UnitType unitType = this.getType(game, type);
        Unit nearest = null;
        long nearestDistance = Long.MAX_VALUE;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            long distance = IntegerMathUtils.getSquaredDistance(from.getPositionX(), from.getPositionY(), unit.getPositionX(), unit.getPositionY());

            if (unit.findType() == unitType && distance < nearestDistance) {
                nearest         = unit;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    private @Nullable Unit findWreck(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        WreckSystem wrecks = game.getSystem(WreckSystem.KEY);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (wrecks.isWreck(unit)) {
                return unit;
            }
        }

        return null;
    }

    private @NotNull UnitType getType(@NotNull Game game, @NotNull String name) {
        for (UnitType type : game.getContent().getDefinition().getTypes(UnitType.KIND).getTypes()) {
            if (type.getId().getName().equals(name)) {
                return type;
            }
        }

        throw Exceptions.newIllegalArgumentException("The content has no unit type {0}.", name);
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
}
