package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.army.ArmyPart;
import org.fogofwarlabs.sc4j.smogfront.computer.army.ArmyStatus;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.ResourceField;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Decides which structure a computer player orders next and where it stands. At each decision the part goes through its wishes in a fixed
 * order and pursues the first that is due: a town hall while it has none, the first producers, income from condensate, a further base, the
 * structures of the next tier, more producers while resources pile up, armed structures and smog cleaners, at a base in smog and at the rally
 * place when smog lies in front of it, at most one for each base. A faction whose town hall makes the structures wants its second base first,
 * since a town hall adds a producer of structures. Producers and armed structures stand toward the enemy, the rest behind the town hall. A
 * field at which an ordered town hall was not placed is left out of the further bases for a time. A faction whose army comes in bands wants
 * only income from smog and further bases here; its camps are the job of the {@link CampPart}. While the enemy shows air units a level that
 * plays with skill wants one more armed structure that hits them at each base, and while smog lies on the army's way it wants the structure at
 * which units fit the module that sees in smog. While its army is blind in the smog on its way and the unit that sees in smog costs
 * condensate, income from condensate follows the first producer and comes before the second base.
 */
public final class BuildPart implements ComputerPart {
    private static final int FRONT_REACH = 240;
    private static final int BACK_REACH = 200;
    private static final int TOWER_REACH = 380;

    private static final int FIRST_PRODUCER_WORKERS = 7;
    private static final int NEXT_PRODUCER_WORKERS = 9;
    private static final int EARLY_BASE_WORKERS = 10;
    private static final int BASE_SOLDIERS = 4;
    private static final int BASE_LIMIT = 3;
    private static final int FIRST_BASE_TICK = 2400;
    /**
     * The unspent alloy from which a base is due before the workers fill the fields.
     */
    private static final int BASE_ALLOY = 500;
    private static final int LATE_BASE_TICK = 14400;

    private static final int INCOME_REACH = 680;
    private static final int FIRST_CAPTURE_REACH = 1300;
    private static final int NEXT_CAPTURE_REACH = 2400;
    private static final int NEXT_CAPTURE_TICK = 6000;
    private static final int NEXT_CAPTURE_STRENGTH = 600;
    private static final int ENEMY_REACH = 640;

    private static final int FIRST_SMOG_INCOMES = 3;
    private static final int SOLDIERS_PER_SMOG_INCOME = 10;
    private static final int SMOG_INCOMES_PER_BASE = 3;
    private static final int SMOG_INCOME_PAUSE = 600;
    private static final int PILED_ALLOY = 1000;

    private static final int RESEARCHER_STRENGTH = 450;
    private static final int SPARE_ALLOY = 300;
    private static final int PRODUCERS_PER_BASE = 3;
    private static final int PRODUCER_LIMIT = 8;
    /**
     * The number of producers of army units of a level that uses no ability.
     */
    private static final int PLAIN_PRODUCER_LIMIT = 2;
    private static final int BASIC_PRODUCER_WEIGHT = 2;

    private static final int EASY_TOWER_TICK = 3600;
    private static final int TOWER_TICK = 4800;
    private static final int TOWERS_PER_BASE = 2;
    /**
     * The distance in front of the rally place within which smog makes the player want a smog cleaner there, in world units.
     */
    private static final int CLEANER_REACH = 320;
    /**
     * The number of ticks a field stays refused after a town hall ordered there was not placed.
     */
    private static final int REFUSE_TIME = 3600;

    private final @NotNull SiteOrders orders;
    private final @NotNull FieldCensus census;
    private final @NotNull MutablePoint site;

    private int hallField;
    private int smogIncomeTick;

    /**
     * Creates a {@link BuildPart} instance.
     *
     * @param orders the orders of the player's structures
     * @param census the census of the fields
     */
    public BuildPart(@NotNull SiteOrders orders, @NotNull FieldCensus census) {
        this.orders = orders;
        this.census = census;
        this.site   = new MutablePoint();

        this.hallField      = -1;
        this.smogIncomeTick = 0;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Pursues the first wish that is due; a wish the player cannot pay yet keeps the parts that run later from spending its cost.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        this.watchHall(world);

        if (this.orders.isPaused(world) || world.draw(world.getLevel().getHesitation())) {
            return;
        }

        if (world.getBases().isEmpty()) {
            this.wantBase(world, true);

            return;
        }

        Blueprint tier = this.findTier(world);

        if (tier != null && tier.getCondensate() > world.getCondensate()) {
            world.reserve(0, Math.max(0, world.getCondensate()));
        }

        if (world.getKit().isBanding()) {
            if (!world.getArmy().isOverrun() && !this.wantIncome(world)) {
                this.wantBase(world, false);
            }

            return;
        }

        if (world.getArmy().isOverrun()) {
            if (!this.wantFirstProducers(world) && !this.wantTower(world)) {
                this.wantProducer(world);
            }

            return;
        }

        if (this.isSeerCondensateDue(world) && this.wantIncome(world)) {
            return;
        }

        if (world.getKit().isHallBuilding() && world.getBases().size() == 1 && this.wantBase(world, false)) {
            return;
        }

        if (this.wantFirstProducers(world) || this.wantIncome(world) || this.wantBase(world, false) || this.wantTier(world, tier) ||
            this.wantStation(world) || this.wantProducer(world) || this.wantTower(world) || this.wantSalvageDepot(world)) {
            return;
        }

        this.wantCleaner(world);
    }


    /**
     * Mixes the state the part keeps between decisions into the hash.
     * <p>
     * Mixes the field of the town hall a worker heads for, the tick of the next search for a smog income site and the refused fields.
     *
     * @param hash the hash being computed
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash) {
        hash.mix(this.hallField).mix(this.smogIncomeTick);

        this.census.contributeStateHash(hash);
    }

    /**
     * Writes the state the part keeps between decisions.
     * <p>
     * Writes the field of the town hall a worker heads for, the tick of the next search for a smog income site and the refused fields.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInt(this.hallField);
        writer.writeInt(this.smogIncomeTick);

        this.census.writeSnapshot(writer);
    }

    /**
     * Reads the state the part keeps between decisions back.
     * <p>
     * Reads the field of the town hall a worker heads for, the tick of the next search for a smog income site and the refused fields.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.hallField      = reader.readInt();
        this.smogIncomeTick = reader.readInt();

        this.census.readSnapshot(reader);
    }


    private void watchHall(@NotNull ComputerWorld world) {
        Blueprint blueprint = world.getKit().findBlueprint(world.getKit().getTownHall());

        if (this.hallField < 0 || blueprint == null || world.countPlanned(blueprint) > world.getOwned(blueprint.getStructure())) {
            return;
        }

        ResourceField field = this.census.getField(this.hallField);
        boolean placed = false;

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit structure = world.getStructures().get(index);

            placed |= structure.findType() == blueprint.getStructure() &&
                      IntegerMathUtils.isWithinDistance(structure.getPositionX(), structure.getPositionY(), field.getX(), field.getY(),
                                                        FieldCensus.HOLD_REACH);
        }

        if (!placed) {
            this.census.refuse(this.hallField, world.getTick() + REFUSE_TIME);
        }

        this.hallField = -1;
    }

    private @Nullable Blueprint findBasicProducer(@NotNull ComputerWorld world) {
        UnitType basic = world.getKit().getBasicArmyType();
        UnitType source = basic != null ? world.getCatalog().findSource(basic) : null;

        return source != null ? world.getKit().findBlueprint(world.getCatalog().getMainType(source)) : null;
    }

    private boolean pursueFront(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, int anchorX, int anchorY, int reach) {
        return this.orders.pursue(world, blueprint, anchorX, anchorY, this.orders.getFrontX(world, anchorX, anchorY, reach),
                                  this.orders.getFrontY(world, anchorX, anchorY, reach));
    }

    private boolean wantFirstProducers(@NotNull ComputerWorld world) {
        Blueprint blueprint = this.findBasicProducer(world);

        if (blueprint == null) {
            return false;
        }

        int count = world.countPlanned(blueprint);
        int workers = world.getWorkers().size();

        if (count == 0 ? workers < FIRST_PRODUCER_WORKERS : count >= world.getOpening().getProducers() || workers < NEXT_PRODUCER_WORKERS) {
            return false;
        }

        return this.pursueFront(world, blueprint, world.getHomeX(), world.getHomeY(), FRONT_REACH);
    }

    /**
     * Checks whether the army is blind in the smog on its way ({@link ArmyPart#isBlindInSmog}) and the unit that finds units in smog costs
     * condensate.
     */
    private boolean isSeerCondensateDue(@NotNull ComputerWorld world) {
        UnitType seer = world.getKit().getSeer();

        return seer != null && world.getCatalog().getCondensateCost(seer) > 0 && ArmyPart.isBlindInSmog(world);
    }

    private boolean wantIncome(@NotNull ComputerWorld world) {
        Blueprint basic = this.findBasicProducer(world);
        int producers = this.isSeerCondensateDue(world) ? 1 : world.getOpening().getProducers();

        if (!world.getLevel().isSkilled() || basic == null || world.getCompleted(basic.getStructure()) == 0 ||
            !world.getKit().isBanding() && world.countPlanned(basic) < producers) {
            return false;
        }

        return this.wantSiteIncome(world) || this.wantCaptureIncome(world) || this.wantSmogIncome(world);
    }

    /**
     * Wants a structure that earns condensate from the smog under it, near a base, one at a time: {@value #FIRST_SMOG_INCOMES} at first and
     * one more for each {@value #SOLDIERS_PER_SMOG_INCOME} army units, or all of them while the player has {@value #PILED_ALLOY} alloy, at
     * most {@value #SMOG_INCOMES_PER_BASE} for each base. The rules refuse a site out of smog or too near another one, so the nearest site
     * the planner finds is one in smog. After a search without site the part looks again {@value #SMOG_INCOME_PAUSE} ticks later.
     */
    private boolean wantSmogIncome(@NotNull ComputerWorld world) {
        Blueprint blueprint = world.getKit().getSmogIncome();

        if (blueprint == null) {
            return false;
        }

        int count = world.countPlanned(blueprint);
        int army = world.getSoldiers().size() / SOLDIERS_PER_SMOG_INCOME;
        int limit = world.getBases().size() * SMOG_INCOMES_PER_BASE;
        int wanted = world.getAlloy() >= PILED_ALLOY ? limit : Math.min(limit, FIRST_SMOG_INCOMES + army);

        if (count >= wanted || count > world.getCompleted(blueprint.getStructure()) || world.getTick() < this.smogIncomeTick) {
            return false;
        }

        this.smogIncomeTick = world.getTick() + SMOG_INCOME_PAUSE;

        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);

            if (base.isComplete() && this.orders.pursue(world, blueprint, base.getPositionX(), base.getPositionY(),
                                                        base.getPositionX(), base.getPositionY())) {
                if (this.orders.isPaused(world)) {
                    world.getTally().count(ComputerDeed.EXTRACTOR);
                }

                this.smogIncomeTick = 0;

                return true;
            }
        }

        return false;
    }

    private boolean wantSiteIncome(@NotNull ComputerWorld world) {
        Blueprint blueprint = world.getKit().getSiteIncome();
        DeviceSystem devices = world.getGame().getSystem(DeviceSystem.KEY);
        List<Unit> sites = world.getMap().getSiteDevices();

        if (blueprint == null || world.countPlanned(blueprint) > world.getOwned(blueprint.getStructure())) {
            return false;
        }

        for (int index = 0; index < sites.size(); index++) {
            Unit device = sites.get(index);

            if (!device.isInGame() || devices.findHolder(device) != null || !this.isAtBase(world, device, INCOME_REACH)) {
                continue;
            }

            Unit builder = this.orders.findReadyBuilder(world, blueprint, device.getPositionX(), device.getPositionY());

            if (builder == null) {
                return false;
            }

            if (!world.canAfford(blueprint.getAlloy(), blueprint.getCondensate())) {
                world.reserve(blueprint.getAlloy(), blueprint.getCondensate());

                return true;
            }

            if (this.orders.getPlanner().isAllowed(world, blueprint, builder, device.getPositionX(), device.getPositionY()) &&
                this.orders.place(world, blueprint, builder, device.getPositionX(), device.getPositionY())) {
                world.getTally().count(ComputerDeed.EXTRACTOR);

                return true;
            }
        }

        return false;
    }

    private boolean wantCaptureIncome(@NotNull ComputerWorld world) {
        Blueprint blueprint = world.getKit().getCaptureIncome();

        if (blueprint == null) {
            return false;
        }

        int count = world.countPlanned(blueprint);
        boolean next = count == 1 && world.getTick() >= NEXT_CAPTURE_TICK && world.getArmy().getStrength() >= NEXT_CAPTURE_STRENGTH;
        Unit device = count == 0 || next ? this.findCapture(world, count == 0 ? FIRST_CAPTURE_REACH : NEXT_CAPTURE_REACH) : null;
        Unit builder = device != null ? this.orders.findReadyBuilder(world, blueprint, world.getHomeX(), world.getHomeY()) : null;

        if (device == null || builder == null) {
            return false;
        }

        if (!world.canAfford(blueprint.getAlloy(), blueprint.getCondensate())) {
            world.reserve(blueprint.getAlloy(), blueprint.getCondensate());

            return true;
        }

        if (this.orders.getPlanner().findCaptureSite(world, blueprint, builder, device, this.site) &&
            this.orders.place(world, blueprint, builder, this.site.getX(), this.site.getY())) {
            world.getTally().count(ComputerDeed.TAP);

            return true;
        }

        return false;
    }

    /**
     * Finds the nearest device to capture that, as far as the player sees, no structure holds.
     */
    private @Nullable Unit findCapture(@NotNull ComputerWorld world, int reach) {
        DeviceSystem devices = world.getGame().getSystem(DeviceSystem.KEY);
        VisibilitySystem visibility = world.getGame().getSystem(VisibilitySystem.KEY);
        List<Unit> captures = world.getMap().getCaptureDevices();
        Unit nearest = null;
        long nearestDistance = (long) reach * reach;

        for (int index = 0; index < captures.size(); index++) {
            Unit device = captures.get(index);
            long distance = IntegerMathUtils.getSquaredDistance(device.getPositionX(), device.getPositionY(), world.getHomeX(), world.getHomeY());
            boolean seen = visibility.isVisible(world.getPlayer(), device.getPositionX(), device.getPositionY());

            if (device.isInGame() && distance < nearestDistance && !(seen && devices.findHolder(device) != null) &&
                !this.isEnemyNear(world, device.getPositionX(), device.getPositionY())) {
                nearest         = device;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    private boolean isAtBase(@NotNull ComputerWorld world, @NotNull Unit unit, int reach) {
        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);

            if (IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), base.getPositionX(), base.getPositionY(), reach)) {
                return true;
            }
        }

        return false;
    }

    private boolean isEnemyNear(@NotNull ComputerWorld world, int x, int y) {
        return world.getMemory().findNearestStructure(x, y, 0, 0, 0, this.site) &&
               IntegerMathUtils.isWithinDistance(this.site.getX(), this.site.getY(), x, y, ENEMY_REACH);
    }

    /**
     * Finds the next structure of a higher tier the player wants: the cheapest producer of army units, or researcher once it has an army,
     * that it has none of and could order but for resources.
     */
    private @Nullable Blueprint findTier(@NotNull ComputerWorld world) {
        FactionKit kit = world.getKit();
        Blueprint basic = this.findBasicProducer(world);
        Blueprint cheapest = null;

        if (!world.getLevel().isSkilled() || basic == null || world.getCompleted(basic.getStructure()) == 0 || kit.isBanding()) {
            return null;
        }

        for (int index = 0; index < kit.getBlueprints().size(); index++) {
            Blueprint blueprint = kit.getBlueprints().get(index);
            UnitType structure = blueprint.getStructure();
            boolean producer = world.getKit().isArmyProducer(structure);

            if (blueprint == basic || structure == kit.getTownHall() || world.countPlanned(blueprint) > 0 ||
                !producer && (!kit.getResearchers().contains(structure) || world.getArmy().getStrength() < RESEARCHER_STRENGTH)) {
                continue;
            }

            Unit builder = this.findSource(world, blueprint);

            if (builder == null || !world.isOpen(blueprint, builder)) {
                continue;
            }

            if (cheapest == null || blueprint.getAlloy() + blueprint.getCondensate() < cheapest.getAlloy() + cheapest.getCondensate()) {
                cheapest = blueprint;
            }
        }

        return cheapest;
    }

    /**
     * Finds a complete unit of the type that builds a blueprint, whether or not it is free for an order.
     */
    private @Nullable Unit findSource(@NotNull ComputerWorld world, @NotNull Blueprint blueprint) {
        List<Unit> candidates = blueprint.isVehicle() ? world.getStructures() : world.getWorkers();

        for (int index = 0; index < candidates.size(); index++) {
            if (candidates.get(index).findType() == blueprint.getSource() && candidates.get(index).isComplete()) {
                return candidates.get(index);
            }
        }

        return null;
    }

    private boolean wantTier(@NotNull ComputerWorld world, @Nullable Blueprint cheapest) {
        if (cheapest == null || cheapest.getCondensate() > world.getCondensate()) {
            return false;
        }

        int reach = world.getKit().isArmyProducer(cheapest.getStructure()) ? FRONT_REACH : -BACK_REACH;

        return this.pursueFront(world, cheapest, world.getHomeX(), world.getHomeY(), reach);
    }

    private boolean wantBase(@NotNull ComputerWorld world, boolean first) {
        Blueprint blueprint = world.getKit().findBlueprint(world.getKit().getTownHall());

        if (blueprint == null || world.countPlanned(blueprint) > world.getBases().size() || !first && !this.isBaseDue(world)) {
            return false;
        }

        int field = this.census.findFreeField(world);
        Unit builder = field >= 0
                       ? this.orders.findReadyBuilder(world, blueprint, this.census.getField(field).getX(), this.census.getField(field).getY())
                       : null;

        if (builder == null) {
            return false;
        }

        if (!world.canAfford(blueprint.getAlloy(), blueprint.getCondensate())) {
            world.reserve(blueprint.getAlloy(), blueprint.getCondensate());

            return true;
        }

        if (this.orders.getPlanner().findHallSite(world, blueprint, builder, this.census.getField(field), this.site) &&
            this.orders.place(world, blueprint, builder, this.site.getX(), this.site.getY())) {
            if (!first) {
                world.getTally().count(ComputerDeed.EXPANSION);
            }

            this.hallField = blueprint.isVehicle() ? -1 : field;

            return true;
        }

        return false;
    }

    private boolean isBaseDue(@NotNull ComputerWorld world) {
        Blueprint basic = this.findBasicProducer(world);
        int workers = world.getWorkers().size();
        int tick = world.getTick();
        int working = this.census.getWorkingCount() + world.getOwned(world.getKit().getTownHall()) - world.getCompleted(world.getKit().getTownHall());

        if (!world.getLevel().isExpanding() && tick < LATE_BASE_TICK || world.getArmy().isOverrun() || working >= BASE_LIMIT ||
            tick < FIRST_BASE_TICK || basic == null) {
            return false;
        }

        if ((world.getKit().isHallBuilding() ? world.countPlanned(basic) : world.getCompleted(basic.getStructure())) == 0) {
            return false;
        }

        if ((world.getOpening().isExpandingEarly() || world.getKit().isHallBuilding()) && world.getBases().size() == 1) {
            return workers >= EARLY_BASE_WORKERS;
        }

        boolean crowded = workers >= this.measureWorkerRoom(world) - 1 || world.getAlloy() >= BASE_ALLOY;

        return crowded && world.getSoldiers().size() >= BASE_SOLDIERS * working;
    }

    /**
     * Returns the number of workers the player can have at its fields: the capacity of the fields it works, and no more than the bands of
     * its town halls hold for a faction whose town halls keep the workers in bands.
     */
    private int measureWorkerRoom(@NotNull ComputerWorld world) {
        int room = 0;

        if (!world.getKit().isBanding()) {
            return this.census.getCapacity();
        }

        for (int index = 0; index < world.getBases().size(); index++) {
            UnitType type = world.getBases().get(index).findType();

            room += type != null ? world.getCatalog().getBandSize(type) : 0;
        }

        return Math.min(room, this.census.getCapacity());
    }

    private boolean wantProducer(@NotNull ComputerWorld world) {
        ProductionSystem production = world.getGame().getSystem(ProductionSystem.KEY);
        FactionKit kit = world.getKit();
        Blueprint basic = this.findBasicProducer(world);
        Blueprint wanted = null;
        int wantedScore = 0;
        int producers = 0;

        if (world.getAlloy() < SPARE_ALLOY) {
            return false;
        }

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit structure = world.getStructures().get(index);
            UnitType type = structure.findType();

            if (type == null || !world.getKit().isArmyProducer(world.getCatalog().getMainType(type))) {
                continue;
            }

            if (structure.isComplete() && type == world.getCatalog().getMainType(type) && production.getQueueLength(structure) == 0) {
                return false;
            }

            producers++;
        }

        int limit = world.getLevel().isSkilled() ? PRODUCER_LIMIT : PLAIN_PRODUCER_LIMIT;

        if (producers >= Math.min(limit, world.getBases().size() * PRODUCERS_PER_BASE + 1)) {
            return false;
        }

        for (int index = 0; index < kit.getBlueprints().size(); index++) {
            Blueprint blueprint = kit.getBlueprints().get(index);
            int count = world.countPlanned(blueprint);
            int score = (blueprint == basic ? BASIC_PRODUCER_WEIGHT : 1) * PRODUCER_LIMIT * PRODUCER_LIMIT / (count + 1);

            if (world.getKit().isArmyProducer(blueprint.getStructure()) && (blueprint == basic || count > 0 && world.getLevel().isSkilled()) &&
                score > wantedScore) {
                wanted      = blueprint;
                wantedScore = score;
            }
        }

        if (wanted == null) {
            return false;
        }

        Unit anchor = world.getBases().get(producers % world.getBases().size());

        return this.pursueFront(world, wanted, anchor.getPositionX(), anchor.getPositionY(), FRONT_REACH);
    }

    /**
     * Wants the structure that counts the alloy of wrecks for more, once the player has fought at its bases and so has wrecks to take.
     */
    private boolean wantSalvageDepot(@NotNull ComputerWorld world) {
        Blueprint blueprint = world.getKit().getSalvageDepot();

        if (blueprint == null || !world.getLevel().isSkilled() || world.getArmy().getRaidCount() == 0 || world.countPlanned(blueprint) > 0) {
            return false;
        }

        return this.orders.pursue(world, blueprint, world.getHomeX(), world.getHomeY(), world.getHomeX(), world.getHomeY());
    }

    /**
     * Wants the structure at which units swap their modules while the unit that lets the army see in smog is a module and smog lies on the
     * army's way, so that units can fit it.
     */
    private boolean wantStation(@NotNull ComputerWorld world) {
        Blueprint blueprint = world.getKit().getStation();
        UnitType seer = world.getKit().getSeer();

        if (blueprint == null || seer == null || !world.getLevel().isSkilled() || !world.getCatalog().isModule(seer) ||
            world.countPlanned(blueprint) > 0 || !ArmyPart.isSmogOnWay(world)) {
            return false;
        }

        return this.orders.pursue(world, blueprint, world.getHomeX(), world.getHomeY(), world.getHomeX(), world.getHomeY());
    }

    private boolean wantTower(@NotNull ComputerWorld world) {
        FactionKit kit = world.getKit();
        Blueprint blueprint = kit.getTower();
        Blueprint capture = kit.getCaptureIncome();
        int bases = world.getBases().size();

        if (blueprint == null) {
            return false;
        }

        int count = world.countPlanned(blueprint);
        int wanted = world.getArmy().getRaidCount() + (world.getTick() >= TOWER_TICK ? 1 : 0);
        Unit anchor = world.getBases().get(count % bases);

        if (!world.getLevel().isSkilled()) {
            wanted = world.getTick() >= EASY_TOWER_TICK ? TOWERS_PER_BASE : 0;
        } else if (capture != null && world.getCompleted(capture.getStructure()) > 0) {
            wanted++;

            if (count == 0) {
                anchor = this.findStructure(world, capture.getStructure(), anchor);
            }
        }

        if (world.getLevel().isSkilled() && world.getMemory().getAirStrength() > 0 && world.getCatalog().hitsAir(blueprint.getStructure())) {
            wanted += bases;
        }

        if (count >= Math.min(wanted, bases * TOWERS_PER_BASE)) {
            return false;
        }

        return this.pursueFront(world, blueprint, anchor.getPositionX(), anchor.getPositionY(), world.getBases().contains(anchor) ? TOWER_REACH : 0);
    }

    private @NotNull Unit findStructure(@NotNull ComputerWorld world, @NotNull UnitType structure, @NotNull Unit fallback) {
        for (int index = 0; index < world.getStructures().size(); index++) {
            if (world.getStructures().get(index).findType() == structure) {
                return world.getStructures().get(index);
            }
        }

        return fallback;
    }

    private boolean wantCleaner(@NotNull ComputerWorld world) {
        Blueprint blueprint = world.getKit().getCleaner();
        SmogSystem smog = world.getGame().getSystem(SmogSystem.KEY);
        ArmyStatus army = world.getArmy();
        int planned = blueprint != null ? world.countPlanned(blueprint) : 0;

        if (blueprint == null || !world.getLevel().isSkilled() || planned > world.getOwned(blueprint.getStructure()) ||
            planned >= world.getBases().size()) {
            return false;
        }

        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);
            int x = base.getPositionX();
            int y = base.getPositionY();

            if (smog.isSmog(x, y) && !this.hasStructureNear(world, blueprint, x, y)) {
                return this.orders.pursue(world, blueprint, x, y, x, y);
            }
        }

        int rallyX = army.getRallyX();
        int rallyY = army.getRallyY();
        int frontX = this.orders.getFrontX(world, rallyX, rallyY, CLEANER_REACH);
        int frontY = this.orders.getFrontY(world, rallyX, rallyY, CLEANER_REACH);

        if ((smog.isSmog(rallyX, rallyY) || smog.isSmog(frontX, frontY)) && !this.hasStructureNear(world, blueprint, rallyX, rallyY)) {
            return this.orders.pursue(world, blueprint, rallyX, rallyY, frontX, frontY);
        }

        return false;
    }

    /**
     * Checks whether a structure of a blueprint stands within {@value #CLEANER_REACH} world units of a place.
     */
    private boolean hasStructureNear(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, int x, int y) {
        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit structure = world.getStructures().get(index);
            UnitType type = structure.findType();

            if (type != null && world.getCatalog().getMainType(type) == blueprint.getStructure() &&
                IntegerMathUtils.isWithinDistance(structure.getPositionX(), structure.getPositionY(), x, y, CLEANER_REACH)) {
                return true;
            }
        }

        return false;
    }
}
