package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.economy.ResourceCost;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.production.Transformation;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.caligo.BandSystem;
import org.fogofwarlabs.sc4j.smogfront.caligo.CaligoProperties;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.ArmyRole;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.EnemyMemory;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the camps of a computer player whose army comes in bands ({@link FactionKit#isBanding()}). A camp trains the members of its band by
 * itself; this part chooses which camps stand and raises them. At each decision it pursues the first of these steps that is due:
 * <ul>
 *     <li>the first army camp once the player has {@value #FIRST_CAMP_WORKERS} workers, the second once it has
 *     {@value #SECOND_CAMP_WORKERS};</li>
 *     <li>the first raise of the town hall, which opens the camps of the next tier and makes room for more workers, once the player earns
 *     condensate; a town hall below the level of another is raised only while the town halls hold fewer workers than the level's
 *     limit;</li>
 *     <li>a camp of a type the player has none of, while it has fewer camp types than {@value #FIRST_TYPES} and one more for each raised
 *     camp;</li>
 *     <li>the raise of the camp with a full band whose band is worth most;</li>
 *     <li>another camp of the type whose band is worth most, once every camp of that type stands at its highest level or, while alloy piles
 *     up, of any type, up to {@value #TYPE_CAMPS} and one for each base for each type.</li>
 * </ul>
 * A further camp waits until the bands of the army camps are {@value #FULL_PERCENT} percent full or alloy piles up, since a camp trains one
 * member at a time and more camps spend more. A camp is built only while the supply of one more member fits under the supply limit beside
 * the places the other bands still fill; a raise needs no free supply. The camp types are tried by a score: cheap ones first, the camp of
 * the members that build smog makers and contact fighters soon after, ones whose members hit air units while the enemy flies, raiders sooner
 * for a level that harasses, and a camp whose members hit only air units only against an enemy that flies. A level that does not mix its
 * army keeps camps of its plain army unit type only.
 */
public final class CampPart implements ComputerPart {
    private static final int FIRST_CAMP_WORKERS = 6;
    private static final int SECOND_CAMP_WORKERS = 9;
    private static final int FIRST_TYPES = 2;
    /**
     * The share of the band places of the army camps that are filled from which a further camp or a raise is due, in percent.
     */
    private static final int FULL_PERCENT = 75;
    /**
     * The number of army camps a level that does not mix its army keeps at most.
     */
    private static final int PLAIN_CAMP_LIMIT = 3;
    private static final int CAMP_LIMIT = 16;
    /**
     * The number of camps of one type, less one for each base, that piled up alloy adds at most.
     */
    private static final int TYPE_CAMPS = 3;
    /**
     * The alloy left after the reservations of a decision from which a further camp is due.
     */
    private static final int SPARE_ALLOY = 300;
    private static final int FRONT_REACH = 160;
    private static final int PERCENT = 100;

    private static final int BASE_SCORE = 100;
    private static final int COST_STEP = 25;
    private static final int SMOG_MAKER_SCORE = 12;
    private static final int TANK_SCORE = 6;
    private static final int RAIDER_SCORE = -10;
    private static final int HARASS_SCORE = 10;
    private static final int AIR_SCORE = 12;
    /**
     * The share of contact fighters or armored units in the enemy army from which contact fighters score more, in percent.
     */
    private static final int CONTACT_SHARE = 35;

    private final @NotNull SiteOrders orders;

    private final @NotNull List<@NotNull Blueprint> camps;
    private final @NotNull List<@NotNull Blueprint> tried;

    private int filledPlaces;
    private int bandPlaces;
    private int raisedCamps;

    /**
     * Creates a {@link CampPart} instance.
     *
     * @param orders the orders of the player's structures
     */
    public CampPart(@NotNull SiteOrders orders) {
        this.orders = orders;

        this.camps = new ArrayList<>();
        this.tried = new ArrayList<>();

        this.filledPlaces = 0;
        this.bandPlaces   = 0;
        this.raisedCamps  = 0;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Pursues the first step that is due; a step the player cannot pay yet keeps the parts that run later from spending its cost.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        if (!world.getKit().isBanding() || world.getBases().isEmpty() || this.orders.isPaused(world) ||
            world.draw(world.getLevel().getHesitation())) {
            return;
        }

        this.readCamps(world);

        int types = this.countTypes(world);
        boolean full = this.filledPlaces * PERCENT >= this.bandPlaces * FULL_PERCENT;

        if (types < FIRST_TYPES && world.getWorkers().size() >= (types == 0 ? FIRST_CAMP_WORKERS : SECOND_CAMP_WORKERS) &&
            this.wantNewType(world)) {
            return;
        }

        boolean rich = world.getAlloy() >= SPARE_ALLOY;

        if (types == 0 || world.getArmy().isOverrun() && rich && this.wantMoreCamps(world, true) || this.wantHallRaise(world, false)) {
            return;
        }

        if ((full || rich) && types < FIRST_TYPES + this.raisedCamps && this.wantNewType(world) || this.wantRaise(world) ||
            this.wantHallRaise(world, true)) {
            return;
        }

        if (full || rich) {
            this.wantMoreCamps(world, rich);
        }
    }


    /**
     * Reads the army camp blueprints of the faction and how full the bands of the player's army camps are.
     */
    private void readCamps(@NotNull ComputerWorld world) {
        FactionKit kit = world.getKit();
        UnitCatalog catalog = world.getCatalog();
        BandSystem bands = world.getGame().getSystem(BandSystem.KEY);

        this.camps.clear();

        this.filledPlaces = 0;
        this.bandPlaces   = 0;
        this.raisedCamps  = 0;

        for (int index = 0; index < kit.getBlueprints().size(); index++) {
            Blueprint blueprint = kit.getBlueprints().get(index);
            UnitType band = catalog.findBand(blueprint.getStructure());

            if (band != null && blueprint.getStructure() != kit.getTownHall() && kit.getRole(band) != null) {
                this.camps.add(blueprint);
            }
        }

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit camp = world.getStructures().get(index);
            UnitType type = camp.findType();

            if (type == null || !camp.isComplete() || !this.isArmyCamp(world, type)) {
                continue;
            }

            this.filledPlaces += Math.min(bands.getBandSize(camp), bands.countMembers(camp) + bands.countQueued(camp));
            this.bandPlaces += bands.getBandSize(camp);
            this.raisedCamps += type != catalog.getMainType(type) ? 1 : 0;
        }

        for (int index = 0; index < world.getBases().size(); index++) {
            UnitType type = world.getBases().get(index).findType();

            this.raisedCamps += type != null && type != catalog.getMainType(type) ? 1 : 0;
        }
    }

    private boolean isArmyCamp(@NotNull ComputerWorld world, @NotNull UnitType type) {
        UnitCatalog catalog = world.getCatalog();
        UnitType band = catalog.findBand(type);

        return band != null && catalog.getMainType(type) != world.getKit().getTownHall() && world.getKit().getRole(band) != null;
    }

    private int countTypes(@NotNull ComputerWorld world) {
        int types = 0;

        for (int index = 0; index < this.camps.size(); index++) {
            types += world.countPlanned(this.camps.get(index)) > 0 ? 1 : 0;
        }

        return types;
    }

    /**
     * Returns the supply that is free under the supply limit for a further camp: the limit less the supply in use, the supply of the
     * places the bands of the player's camps still fill while the player has the condensate for a member, and the supply of the full bands
     * of the camps the player has ordered but not yet placed.
     */
    private int measureRoom(@NotNull ComputerWorld world) {
        BandSystem bands = world.getGame().getSystem(BandSystem.KEY);
        int room = SmogfrontRules.SUPPLY_LIMIT - world.getSupplyUsed();

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit camp = world.getStructures().get(index);
            UnitType band = bands.findBand(camp);

            if (band != null && world.getCondensate() >= world.getCatalog().getCondensateCost(band)) {
                int missing = bands.getBandSize(camp) - bands.countMembers(camp) - bands.countQueued(camp);

                room -= Math.max(0, missing) * this.getMemberSupply(world, band);
            }
        }

        for (int index = 0; index < world.getKit().getBlueprints().size(); index++) {
            Blueprint blueprint = world.getKit().getBlueprints().get(index);
            int pending = world.countPlanned(blueprint) - world.getOwned(blueprint.getStructure());

            room -= Math.max(0, pending) * this.getBandSupply(world, blueprint.getStructure());
        }

        return room;
    }

    /**
     * Returns the supply the full band of a camp type takes.
     */
    private int getBandSupply(@NotNull ComputerWorld world, @NotNull UnitType camp) {
        UnitType band = world.getCatalog().getTable().get(CaligoProperties.BAND, camp);

        return band != null ? world.getCatalog().getBandSize(camp) * this.getMemberSupply(world, band) : 0;
    }

    private int getMemberSupply(@NotNull ComputerWorld world, @NotNull UnitType member) {
        return world.getCatalog().getTable().get(UnitProperties.CAPACITY_USED, member, world.getContent().getSupply());
    }

    /**
     * Pursues a camp of a type the player has none of, the best scored first.
     */
    private boolean wantNewType(@NotNull ComputerWorld world) {
        this.tried.clear();

        for (Blueprint best = this.findBestType(world, true); best != null; best = this.findBestType(world, true)) {
            this.tried.add(best);

            if (this.pursueCamp(world, best)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Pursues another camp of a type the player has, the best scored first: of a type whose camps all stand at their highest level, or, while
     * alloy piles up, of any type up to its limit whose full band the player's condensate pays.
     */
    private boolean wantMoreCamps(@NotNull ComputerWorld world, boolean rich) {
        int count = 0;

        for (int index = 0; index < this.camps.size(); index++) {
            count += world.countPlanned(this.camps.get(index));
        }

        if (count >= (world.getLevel().isMixing() ? CAMP_LIMIT : PLAIN_CAMP_LIMIT)) {
            return false;
        }

        this.tried.clear();

        for (Blueprint best = this.findBestType(world, false); best != null; best = this.findBestType(world, false)) {
            this.tried.add(best);

            boolean spare = rich && world.countPlanned(best) < TYPE_CAMPS + world.getBases().size() && this.isPaidFor(world, best);

            if ((!world.getLevel().isSkilled() || this.isTopLevel(world, best) || spare) && this.pursueCamp(world, best)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether the player has the condensate a full band of a camp costs, so that the camp fills its band.
     */
    private boolean isPaidFor(@NotNull ComputerWorld world, @NotNull Blueprint camp) {
        UnitCatalog catalog = world.getCatalog();
        UnitType band = catalog.findBand(camp.getStructure());
        int size = catalog.getBandSize(camp.getStructure());

        return band == null || world.getCondensate() >= catalog.getCondensateCost(band) * size;
    }

    /**
     * Finds the camp blueprint with the best score that is not tried yet at this decision: one of a type the player has none of, or one of
     * a type it has.
     */
    private @Nullable Blueprint findBestType(@NotNull ComputerWorld world, boolean fresh) {
        Blueprint best = null;
        int bestScore = 0;

        for (int index = 0; index < this.camps.size(); index++) {
            Blueprint blueprint = this.camps.get(index);
            int score = this.score(world, blueprint);

            if (this.tried.contains(blueprint) || (world.countPlanned(blueprint) == 0) != fresh || score <= bestScore) {
                continue;
            }

            best      = blueprint;
            bestScore = score;
        }

        return best;
    }

    /**
     * Scores a camp blueprint by its band: cheap camps and members first, and the bonuses the class description names; {@code 0} for a camp
     * the player does not want.
     */
    private int score(@NotNull ComputerWorld world, @NotNull Blueprint camp) {
        UnitCatalog catalog = world.getCatalog();
        EnemyMemory memory = world.getMemory();
        UnitType band = catalog.findBand(camp.getStructure());
        ArmyRole role = band != null ? world.getKit().getRole(band) : null;
        Blueprint maker = world.getKit().getSmogMaker();

        if (band == null || role == null || !world.getLevel().isMixing() && band != world.getKit().getPlainArmyType() ||
            this.raisedCamps == 0 && catalog.getCondensateCost(band) > 0) {
            return 0;
        }

        boolean flying = memory.getAirStrength() > 0;
        int score = BASE_SCORE - (camp.getAlloy() + camp.getCondensate() + catalog.getValue(band)) / COST_STEP;

        if (role == ArmyRole.ANTI_AIR) {
            return flying ? score + AIR_SCORE : 0;
        }

        if (role == ArmyRole.RAIDER) {
            score += world.getLevel().isHarassing() ? HARASS_SCORE : RAIDER_SCORE;
        }

        if (role == ArmyRole.TANK) {
            boolean contact = world.getLevel().isAdapting() &&
                              Math.max(memory.getContactShare(), memory.getArmoredShare()) >= CONTACT_SHARE;

            score += contact ? TANK_SCORE * 2 : TANK_SCORE;
        }

        if (maker != null && maker.getSource() == band) {
            score += SMOG_MAKER_SCORE;
        }

        if (flying && catalog.hitsAir(band)) {
            score += AIR_SCORE;
        }

        return Math.max(1, score);
    }

    /**
     * Checks whether every camp of a blueprint the player has stands at its highest level.
     */
    private boolean isTopLevel(@NotNull ComputerWorld world, @NotNull Blueprint camp) {
        UnitCatalog catalog = world.getCatalog();

        for (int index = 0; index < world.getStructures().size(); index++) {
            UnitType type = world.getStructures().get(index).findType();

            if (type != null && catalog.getMainType(type) == camp.getStructure() && catalog.findRaiseOrder(type) != null) {
                return false;
            }
        }

        return true;
    }

    private boolean pursueCamp(@NotNull ComputerWorld world, @NotNull Blueprint camp) {
        UnitType band = world.getCatalog().getTable().get(CaligoProperties.BAND, camp.getStructure());

        if (band != null && this.getMemberSupply(world, band) > this.measureRoom(world)) {
            return false;
        }

        int frontX = this.orders.getFrontX(world, world.getHomeX(), world.getHomeY(), FRONT_REACH);
        int frontY = this.orders.getFrontY(world, world.getHomeX(), world.getHomeY(), FRONT_REACH);

        if (!this.orders.pursue(world, camp, world.getHomeX(), world.getHomeY(), frontX, frontY)) {
            return false;
        }

        if (this.orders.isPaused(world)) {
            world.getTally().count(ComputerDeed.CAMP);
        }

        return true;
    }

    /**
     * Raises a town hall: to its second level as soon as the player has an army camp and earns condensate, to its higher levels once
     * the army camps are raised.
     */
    private boolean wantHallRaise(@NotNull ComputerWorld world, boolean later) {
        UnitCatalog catalog = world.getCatalog();
        Blueprint income = world.getKit().getSmogIncome();

        if (!world.getLevel().isSkilled() || income == null || world.getCompleted(income.getStructure()) == 0) {
            return false;
        }

        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);
            UnitType type = base.findType();

            if (type == null || !base.isComplete() || catalog.findRaiseOrder(type) == null) {
                continue;
            }

            boolean first = type == catalog.getMainType(type);

            if (first != later && (first || this.raisedCamps >= FIRST_TYPES) && !this.isSpareRaise(world, type)) {
                return this.raise(world, base);
            }
        }

        return false;
    }

    /**
     * Checks whether the raise of a town hall would only add worker places: another town hall of the player stands at a higher level, so the
     * raise opens no tier, and the bands of the town halls already hold the level's worker limit.
     */
    private boolean isSpareRaise(@NotNull ComputerWorld world, @NotNull UnitType hall) {
        BandSystem bands = world.getGame().getSystem(BandSystem.KEY);
        TypeTable<UnitType> table = world.getCatalog().getTable();
        int level = table.get(CaligoProperties.CAMP_LEVEL, hall);
        boolean higher = false;
        int places = 0;

        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);
            UnitType type = base.findType();

            if (type == null) {
                continue;
            }

            higher |= table.get(CaligoProperties.CAMP_LEVEL, type) > level;
            places += bands.getBandSize(base);
        }

        return higher && places >= world.getLevel().getWorkerLimit();
    }

    /**
     * Raises the complete army camp with a full band whose band is worth most.
     */
    private boolean wantRaise(@NotNull ComputerWorld world) {
        UnitCatalog catalog = world.getCatalog();
        BandSystem bands = world.getGame().getSystem(BandSystem.KEY);
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);
        Unit best = null;
        int bestValue = 0;

        if (!world.getLevel().isSkilled()) {
            return false;
        }

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit camp = world.getStructures().get(index);
            UnitType type = camp.findType();
            UnitType band = type != null ? catalog.findBand(type) : null;

            if (type == null || band == null || !camp.isComplete() || transformations.isTransforming(camp) || !this.isArmyCamp(world, type) ||
                catalog.findRaiseOrder(type) == null || bands.countMembers(camp) + 1 < bands.getBandSize(camp)) {
                continue;
            }

            int value = bands.getBandSize(camp) * catalog.getValue(band);

            if (value > bestValue) {
                best      = camp;
                bestValue = value;
            }
        }

        return best != null && this.raise(world, best);
    }

    /**
     * Raises a camp, or saves the cost of the raise while the player cannot pay it: the whole cost while alloy is short, which ends the
     * decision's steps, else the condensate alone, so that the later steps may still spend alloy.
     */
    private boolean raise(@NotNull ComputerWorld world, @NotNull Unit camp) {
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);
        UnitType type = camp.findType();
        OrderType order = type != null ? world.getCatalog().findRaiseOrder(type) : null;
        Transformation found = type != null && order != null ? ModeUtils.findTransformation(world.getGame(), type, order) : null;

        if (type == null || order == null || found == null || transformations.isTransforming(camp)) {
            return false;
        }

        ResourceCost cost = found.getCost();
        int alloy = cost.getAmount(world.getContent().getAlloy());
        int condensate = cost.getAmount(world.getContent().getCondensate());

        if (!world.canAfford(alloy, 0)) {
            world.reserve(alloy, condensate);

            return true;
        }

        if (!world.canAfford(alloy, condensate)) {
            world.reserve(0, Math.max(0, world.getCondensate()));

            return false;
        }

        if (!ModeUtils.checkOrder(world.getGame(), camp, order).isAllowed() || !world.orderPlain(camp, order)) {
            return false;
        }

        world.reserve(alloy, condensate);
        world.getTally().count(ComputerDeed.RAISE);

        return true;
    }
}
