package org.fogofwarlabs.sc4j.smogfront.computer.army;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.*;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.EnemyMemory;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.ResourceField;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontRules;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.List;

/**
 * Leads the army of a computer player: the army units without a job of their own. The army gathers at a rally place in front of the base nearest to
 * the enemy and meets a threat at the bases from there. It attacks when its supply is full, or when its strength reaches the level's share of the
 * strength of one enemy, which the player estimates from what it remembers shared among the enemies left, goes for the nearest remembered enemy
 * structure, then the enemy's start location, then the fields of the map, and retreats to the rally place when the enemy it sees in a fight is too
 * strong for the units committed to it, unless the player cannot replace its army, or it loses strength in smog to an enemy it does not see; while
 * only the units near its middle are too weak, it gathers on its middle first. An attack that has lost most of its strength and sees no enemy ends,
 * and the army gathers again. An army that sees little in smog waits for the unit that lets it see there ({@link FactionKit#getSeer()}) when smog
 * lies on its way; a level that plays with skill waits at the edge of the smog and does not attack even with full supply. A blind army does not
 * follow a threat into smog away from its bases.
 * <p>
 * In a team game a gathering army that no threat at its own bases holds and no due attack sends goes to the structures of an ally that enemy army
 * units attack, when they are within {@value #HELP_REACH} world units of its middle; and an attack goes for the remembered enemy structure nearest
 * to the army of an ally out in the field, so that allies fight on one front.
 */
public final class ArmyPart implements ComputerPart {
    private static final int RALLY_REACH = 340;
    private static final int GATHER_REACH = 260;
    private static final int ARRIVAL_REACH = 200;
    /**
     * The distance from its target within which the army has arrived, in world units.
     */
    private static final int TARGET_REACH = 300;
    private static final int STRAGGLER_REACH = 760;
    private static final int HEADING_SLACK = 140;

    private static final int FIGHT_REACH = 560;
    /**
     * The distance from the middle of the army within which its units count as committed to a fight it judges.
     */
    private static final int COMMITTED_REACH = 1120;
    private static final int TOWER_REACH = 420;
    private static final int BASE_GUARD_REACH = 480;

    private static final int HOLD_REACH = 480;
    /**
     * The distance from the middle of the army within which the unit that finds units in smog counts as part of it, in world units.
     */
    private static final int SEER_REACH = 480;
    /**
     * The number of parts the way from the rally place to the enemy is cut into to look for smog on it.
     */
    private static final int WAY_STEPS = 8;
    private static final int SMOG_MEMORY = 3600;
    /**
     * The strength an army in smog loses to an enemy it does not see from which it retreats.
     */
    private static final int AMBUSH_LOSS = 100;

    /**
     * The number of ticks an army that retreated waits before it attacks again.
     */
    private static final int REGROUP_TIME = 600;
    /**
     * The number of ticks after which a retreat ends wherever the army stands.
     */
    private static final int RETREAT_TIME = 900;
    /**
     * The number of ticks after which an army that meets no enemy takes the next target.
     */
    private static final int TARGET_TIME = 1500;

    /**
     * The number of ticks from the start of the game with the smaller growth of the assumed enemy army.
     */
    private static final int EARLY_TIME = 3600;
    /**
     * The enemy army value per minute of game time a player assumes for the enemy units it has not seen, in the early time of a game.
     */
    private static final int EARLY_STRENGTH_PER_MINUTE = 150;
    private static final int LATE_STRENGTH_PER_MINUTE = 280;
    /**
     * The largest enemy army value a player assumes for the enemy units it has not seen.
     */
    private static final int EXPECTED_LIMIT = 4000;
    /**
     * The share of the enemy strength the player only assumes that the army asks less of itself for each minute it has waited, in percent.
     * The assumed strength loses all its weight so, and the army attacks in the end; the strength the player remembers keeps its weight.
     */
    private static final int PATIENCE_PERCENT = 8;

    /**
     * The free supply below which the army attacks whatever the estimate.
     */
    private static final int FULL_SUPPLY_MARGIN = 10;
    /**
     * The share of the army strength a threat at the bases has at least to call an attacking army home, in percent.
     */
    private static final int HOME_PERCENT = 40;
    /**
     * The share of its strength when it set out below which an attacking army that sees no enemy goes back to gather, in percent.
     */
    private static final int SPENT_PERCENT = 40;

    /**
     * The distance from the middle of the army within which it helps an ally whose structures enemy army units attack, in world units.
     */
    private static final int HELP_REACH = 2400;
    /**
     * The number of ticks without help after which a new help counts as a further one.
     */
    private static final int HELP_QUIET = 600;
    /**
     * The distance from every structure of the allies beyond which an army unit of an ally is out in the field, in world units.
     */
    private static final int FIELD_REACH = 1600;
    /**
     * The number of army units of the allies out in the field that make a front the army joins.
     */
    private static final int FRONT_COUNT = 4;

    /**
     * The number of cells along each side of the grid the army searches.
     */
    private static final int SEARCH_CELLS = 6;
    private static final int HALF = 2;

    private static final int NEVER = -1;
    private static final int PERCENT = 100;
    private static final int TICKS_PER_MINUTE = 1200;

    /**
     * Checks whether smog lies on the way from the rally place of a player's army to the enemy's start location.
     *
     * @param world the world of the player
     * @return {@code true} if a point of the way lies in smog, {@code false} otherwise
     */
    public static boolean isSmogOnWay(@NotNull ComputerWorld world) {
        SmogSystem smog = world.getGame().getSystem(SmogSystem.KEY);
        ArmyStatus army = world.getArmy();

        for (int step = 1; step < WAY_STEPS; step++) {
            int x = army.getRallyX() + (world.getEnemyX() - army.getRallyX()) * step / WAY_STEPS;
            int y = army.getRallyY() + (world.getEnemyY() - army.getRallyY()) * step / WAY_STEPS;

            if (smog.isSmog(x, y)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether the army lacks the unit that lets it find units in smog ({@link FactionKit#getSeer()}), free and within
     * {@value #SEER_REACH} world units of its middle, while the enemy hides in the smog on its way ({@link #isHiddenInSmog}).
     *
     * @param world the world of the player
     * @return {@code true} if the army is blind in the smog ahead, {@code false} otherwise
     */
    public static boolean isBlindInSmog(@NotNull ComputerWorld world) {
        UnitType seer = world.getKit().getSeer();
        ArmyStatus army = world.getArmy();

        for (int index = 0; index < world.getSoldiers().size() && seer != null; index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();
            boolean seeing = type == seer || type != null && world.getCatalog().getMainType(type) == seer;

            if (seeing && world.getMarks().get(unit) == UnitMarks.NONE &&
                IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), army.getCenterX(), army.getCenterY(), SEER_REACH)) {
                return false;
            }
        }

        return ArmyPart.isHiddenInSmog(world);
    }

    /**
     * Checks whether the enemy fights from the smog on the army's way, for a faction with a unit that finds units in smog
     * ({@link FactionKit#getSeer()}): smog lies on the way from the rally place to the enemy's start location, and the army lost strength in
     * smog to an enemy it did not see within the last {@value #SMOG_MEMORY} ticks or the enemy's start location lies in smog.
     *
     * @param world the world of the player
     * @return {@code true} if the enemy hides in the smog ahead, {@code false} otherwise
     */
    public static boolean isHiddenInSmog(@NotNull ComputerWorld world) {
        int ambush = world.getArmy().getAmbushTick();

        if (world.getKit().getSeer() == null) {
            return false;
        }

        boolean concealed = ambush >= 0 && world.getTick() - ambush <= SMOG_MEMORY ||
                            world.getGame().getSystem(SmogSystem.KEY).isSmog(world.getEnemyX(), world.getEnemyY());

        return concealed && ArmyPart.isSmogOnWay(world);
    }


    private final @NotNull MutablePoint place;

    private int searchIndex;
    private int targetTick;
    private int attackStrength;
    private int unseenLoss;
    private int helpTick;

    /**
     * Creates an {@link ArmyPart} instance.
     */
    public ArmyPart() {
        this.place = new MutablePoint();

        this.searchIndex    = 0;
        this.targetTick     = 0;
        this.attackStrength = 0;
        this.unseenLoss     = 0;
        this.helpTick       = NEVER;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Measures the army, notes a fight in smog, chooses its stance and target and gives each of its units the order of the stance. An army
     * of a faction with a smog cleaner that loses strength in smog to an enemy it does not see retreats.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();
        int before = army.getStrength();

        this.setRally(world);

        if (world.getLevel().isSkilled() && ArmyPart.isBlindInSmog(world)) {
            this.holdAtSmogEdge(world);
        }

        this.measure(world);

        boolean inSmog = army.getCount() > 0 && world.getGame().getSystem(SmogSystem.KEY).isSmog(army.getCenterX(), army.getCenterY());
        boolean seeing = world.getMemory().sumVisibleStrength(army.getCenterX(), army.getCenterY(), FIGHT_REACH) > 0;
        boolean blind = inSmog && !seeing && world.getKit().getSeer() != null;

        this.unseenLoss = blind ? this.unseenLoss + Math.max(0, before - army.getStrength()) : 0;

        if (inSmog && (seeing || this.unseenLoss >= AMBUSH_LOSS)) {
            army.noteSmogFight(world.getTick());
        }

        if (this.unseenLoss >= AMBUSH_LOSS) {
            army.noteAmbush(world.getTick());
        }

        if (this.unseenLoss >= AMBUSH_LOSS && army.getStance() == ArmyStatus.ATTACK) {
            this.unseenLoss = 0;

            army.setStance(ArmyStatus.RETREAT, world.getTick());
            world.getTally().count(ComputerDeed.RETREAT);
        }

        if (army.getCount() == 0) {
            army.setStance(ArmyStatus.GATHER, army.getStanceTick());

            return;
        }

        if (army.getStance() == ArmyStatus.ATTACK) {
            this.attack(world);
        } else if (army.getStance() == ArmyStatus.RETREAT) {
            this.retreat(world);
        } else {
            this.gather(world);
        }
    }

    private void setRally(@NotNull ComputerWorld world) {
        int x = world.getHomeX();
        int y = world.getHomeY();
        long nearest = Long.MAX_VALUE;

        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);
            long distance = IntegerMathUtils.getSquaredDistance(base.getPositionX(), base.getPositionY(), world.getEnemyX(), world.getEnemyY());

            if (distance < nearest) {
                nearest = distance;
                x       = base.getPositionX();
                y       = base.getPositionY();
            }
        }

        int length = Math.max(1, IntegerMathUtils.getDistance(x, y, world.getEnemyX(), world.getEnemyY()));

        world.getArmy().setRally(x + (world.getEnemyX() - x) * RALLY_REACH / length, y + (world.getEnemyY() - y) * RALLY_REACH / length);
    }

    /**
     * Measures the army: its strength, and as its place the place of the unit nearest to the middle of all its units.
     */
    private void measure(@NotNull ComputerWorld world) {
        List<Unit> soldiers = world.getSoldiers();
        long sumX = 0;
        long sumY = 0;
        int count = 0;
        int strength = 0;

        for (int index = 0; index < soldiers.size(); index++) {
            Unit unit = soldiers.get(index);
            UnitType type = unit.findType();

            if (type == null || world.getMarks().get(unit) != UnitMarks.NONE) {
                continue;
            }

            sumX += unit.getPositionX();
            sumY += unit.getPositionY();
            strength += world.getCatalog().getValue(type) * world.getHitPointPercent(unit) / PERCENT;

            count++;
        }

        if (count == 0) {
            world.getArmy().setBody(world.getArmy().getRallyX(), world.getArmy().getRallyY(), 0, 0);

            return;
        }

        int middleX = (int) (sumX / count);
        int middleY = (int) (sumY / count);
        int centerX = middleX;
        int centerY = middleY;
        long nearest = Long.MAX_VALUE;

        for (int index = 0; index < soldiers.size(); index++) {
            Unit unit = soldiers.get(index);
            long distance = IntegerMathUtils.getSquaredDistance(unit.getPositionX(), unit.getPositionY(), middleX, middleY);

            if (distance < nearest && world.getMarks().get(unit) == UnitMarks.NONE) {
                nearest = distance;
                centerX = unit.getPositionX();
                centerY = unit.getPositionY();
            }
        }

        world.getArmy().setBody(centerX, centerY, strength, count);
    }

    /**
     * Holds the army at the rally place, meets a threat at the bases, helps an ally near enough whose structures enemy army units attack and
     * starts an attack when one is due. A threat smaller than {@value #HOME_PERCENT} percent of the army keeps no army from an attack that
     * is due.
     */
    private void gather(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();
        boolean due = this.isAttackDue(world);

        if (army.isThreatened() && !this.isConcealedThreat(world) &&
            (!due || army.getThreatStrength() * PERCENT >= army.getStrength() * HOME_PERCENT)) {
            this.command(world, army.getThreatX(), army.getThreatY(), true, false);

            return;
        }

        if (!due && army.isAllyThreatened() &&
            IntegerMathUtils.isWithinDistance(army.getCenterX(), army.getCenterY(), army.getAllyThreatX(), army.getAllyThreatY(), HELP_REACH)) {
            if (this.helpTick == NEVER || world.getTick() - this.helpTick > HELP_QUIET) {
                world.getTally().count(ComputerDeed.HELP);
            }

            this.helpTick = world.getTick();

            this.command(world, army.getAllyThreatX(), army.getAllyThreatY(), true, false);

            return;
        }

        if (due) {
            this.attackStrength = army.getStrength();

            this.chooseTarget(world);

            army.setStance(ArmyStatus.ATTACK, world.getTick());
            world.getTally().count(ComputerDeed.ATTACK);

            return;
        }

        this.command(world, army.getRallyX(), army.getRallyY(), true, false);
    }

    private boolean isAttackDue(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();
        EnemyMemory memory = world.getMemory();
        ComputerLevel level = world.getLevel();
        int tick = world.getTick();

        if (this.isSpent(world)) {
            return true;
        }

        if (tick < level.getFirstAttackTick() || tick - army.getStanceTick() < REGROUP_TIME && army.getStanceTick() > 0) {
            return false;
        }

        boolean blind = ArmyPart.isBlindInSmog(world);

        if (blind && level.isSkilled()) {
            return false;
        }

        if (world.getSupplyUsed() >= SmogfrontRules.SUPPLY_LIMIT - FULL_SUPPLY_MARGIN) {
            return true;
        }

        if (blind) {
            return false;
        }

        int waited = Math.max(0, tick - Math.max(army.getStanceTick(), level.getFirstAttackTick())) / TICKS_PER_MINUTE;
        int patience = level.getAttackPercent() - waited * PATIENCE_PERCENT;
        int seen = memory.getArmyStrength() / Math.max(1, world.getEnemyCount());
        int unseen = Math.min(EXPECTED_LIMIT, this.expectStrength(tick)) * Math.max(0, patience) / PERCENT;

        if (memory.findNearestStructure(army.getCenterX(), army.getCenterY(), 0, 0, 0, this.place)) {
            seen += memory.sumTowerStrength(this.place.getX(), this.place.getY(), TOWER_REACH);
        }

        seen = seen * level.getAttackPercent() / PERCENT;

        return army.getStrength() >= Math.max(world.getOpening().getAttackStrength(), Math.max(seen, unseen));
    }

    /**
     * Checks whether the threat lies in smog farther than {@value #BASE_GUARD_REACH} world units from every base while the army is blind
     * there, so that the army does not follow it into the smog.
     */
    private boolean isConcealedThreat(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();

        if (!world.getGame().getSystem(SmogSystem.KEY).isSmog(army.getThreatX(), army.getThreatY()) || !ArmyPart.isBlindInSmog(world)) {
            return false;
        }

        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);

            if (IntegerMathUtils.isWithinDistance(base.getPositionX(), base.getPositionY(), army.getThreatX(), army.getThreatY(),
                                                  BASE_GUARD_REACH)) {
                return false;
            }
        }

        return true;
    }

    /**
     * Moves the rally place toward the enemy up to the last point of the way before the smog, at most {@value #HOLD_REACH} world units, so
     * that the army waits at the edge of the smog for the unit that lets it see in it.
     */
    private void holdAtSmogEdge(@NotNull ComputerWorld world) {
        SmogSystem smog = world.getGame().getSystem(SmogSystem.KEY);
        ArmyStatus army = world.getArmy();
        int rallyX = army.getRallyX();
        int rallyY = army.getRallyY();
        int edgeX = rallyX;
        int edgeY = rallyY;

        for (int step = 1; step < WAY_STEPS; step++) {
            int x = rallyX + (world.getEnemyX() - rallyX) * step / WAY_STEPS;
            int y = rallyY + (world.getEnemyY() - rallyY) * step / WAY_STEPS;

            if (smog.isSmog(x, y) || !IntegerMathUtils.isWithinDistance(x, y, rallyX, rallyY, HOLD_REACH)) {
                break;
            }

            edgeX = x;
            edgeY = y;
        }

        army.setRally(edgeX, edgeY);
    }

    /**
     * Checks whether the player can add nothing to its army any more: it has no complete producer of army units, or no worker gathers and it
     * lacks the alloy of its cheapest army unit.
     */
    private boolean isSpent(@NotNull ComputerWorld world) {
        HarvestSystem harvest = world.getGame().getSystem(HarvestSystem.KEY);
        UnitType basic = world.getKit().getBasicArmyType();
        boolean producing = false;
        boolean gathering = false;

        for (int index = 0; index < world.getStructures().size() && !producing; index++) {
            Unit structure = world.getStructures().get(index);
            UnitType type = structure.findType();

            producing = type != null && structure.isComplete() && world.getKit().isArmyProducer(type);
        }

        for (int index = 0; index < world.getWorkers().size() && !gathering; index++) {
            gathering = harvest.findGatherTarget(world.getWorkers().get(index)) != null;
        }

        return !producing || !gathering && (basic == null || world.getAlloy() < world.getCatalog().getAlloyCost(basic));
    }

    /**
     * Returns the army strength a player has at a tick when it plays a plain game, which the part takes for the part of the enemy's army
     * it has not seen.
     */
    private int expectStrength(int tick) {
        int early = Math.min(tick, EARLY_TIME) * EARLY_STRENGTH_PER_MINUTE / TICKS_PER_MINUTE;
        int late = Math.max(0, tick - EARLY_TIME) * LATE_STRENGTH_PER_MINUTE / TICKS_PER_MINUTE;

        return early + late;
    }

    /**
     * Chooses the target of the army: the remembered enemy structure nearest to the army of an ally out in the field, else the remembered
     * enemy structure nearest to the army, else the enemy's start location while the player has not seen it, else the next place of the
     * search that the player does not see.
     */
    private void chooseTarget(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();
        VisibilitySystem visibility = world.getGame().getSystem(VisibilitySystem.KEY);
        int count = this.countSearchPlaces(world);

        this.targetTick = world.getTick();

        if (this.findAllyFront(world, this.place) &&
            world.getMemory().findNearestStructure(this.place.getX(), this.place.getY(), 0, 0, 0, this.place)) {
            army.setTarget(this.place.getX(), this.place.getY());
            world.getTally().count(ComputerDeed.JOIN);

            return;
        }

        if (world.getMemory().findNearestStructure(army.getCenterX(), army.getCenterY(), 0, 0, 0, this.place)) {
            army.setTarget(this.place.getX(), this.place.getY());

            return;
        }

        if (!visibility.isExplored(world.getPlayer(), world.getEnemyX(), world.getEnemyY())) {
            army.setTarget(world.getEnemyX(), world.getEnemyY());

            return;
        }

        for (int step = 0; step < count; step++) {
            this.findSearchPlace(world, this.searchIndex % count, this.place);

            this.searchIndex = (this.searchIndex + 1) % count;

            if (!visibility.isVisible(world.getPlayer(), this.place.getX(), this.place.getY())) {
                break;
            }
        }

        army.setTarget(this.place.getX(), this.place.getY());
    }

    /**
     * Finds the middle of the army units of the allies that stand farther than {@value #FIELD_REACH} world units from every structure of the
     * allies, when there are at least {@value #FRONT_COUNT} of them.
     *
     * @param world the world of the part's player
     * @param front receives the middle of those units
     * @return {@code true} if such a front was found and written, {@code false} otherwise
     */
    private boolean findAllyFront(@NotNull ComputerWorld world, @NotNull MutablePoint front) {
        List<Unit> soldiers = world.getAllySoldiers();
        List<Unit> structures = world.getAllyStructures();
        long sumX = 0;
        long sumY = 0;
        int count = 0;

        for (int index = 0; index < soldiers.size(); index++) {
            Unit soldier = soldiers.get(index);
            boolean home = false;

            for (int other = 0; other < structures.size() && !home; other++) {
                Unit structure = structures.get(other);

                home = IntegerMathUtils.isWithinDistance(soldier.getPositionX(), soldier.getPositionY(),
                                                         structure.getPositionX(), structure.getPositionY(), FIELD_REACH);
            }

            if (!home) {
                sumX += soldier.getPositionX();
                sumY += soldier.getPositionY();

                count++;
            }
        }

        if (count < FRONT_COUNT) {
            return false;
        }

        front.set((int) (sumX / count), (int) (sumY / count));

        return true;
    }

    /**
     * Counts the places the army searches for the rest of the enemy: the fields and the capturable devices of the map, then the cells of a
     * grid over the map.
     */
    private int countSearchPlaces(@NotNull ComputerWorld world) {
        return world.getMap().getFields().size() + world.getMap().getCaptureDevices().size() + SEARCH_CELLS * SEARCH_CELLS;
    }

    private void findSearchPlace(@NotNull ComputerWorld world, int index, @NotNull MutablePoint found) {
        List<ResourceField> fields = world.getMap().getFields();
        List<Unit> devices = world.getMap().getCaptureDevices();
        GridTopology grid = world.getGame().getTerrain().getTileGrid();

        if (index < fields.size()) {
            found.set(fields.get(index).getX(), fields.get(index).getY());
        } else if (index < fields.size() + devices.size()) {
            found.set(devices.get(index - fields.size()).getPositionX(), devices.get(index - fields.size()).getPositionY());
        } else {
            int cell = index - fields.size() - devices.size();

            found.set(grid.getWorldWidth() * (cell % SEARCH_CELLS * HALF + 1) / (SEARCH_CELLS * HALF),
                      grid.getWorldHeight() * (cell / SEARCH_CELLS * HALF + 1) / (SEARCH_CELLS * HALF));
        }
    }

    private void attack(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();
        EnemyMemory memory = world.getMemory();
        int enemy = memory.sumVisibleStrength(army.getCenterX(), army.getCenterY(), FIGHT_REACH);
        int own = this.sumStrength(world, army.getCenterX(), army.getCenterY(), FIGHT_REACH);
        int committed = this.sumStrength(world, army.getCenterX(), army.getCenterY(), COMMITTED_REACH);

        if (enemy > 0 && committed * PERCENT < enemy * world.getLevel().getRetreatPercent() && !this.isSpent(world)) {
            army.setStance(ArmyStatus.RETREAT, world.getTick());
            world.getTally().count(ComputerDeed.RETREAT);

            this.retreat(world);

            return;
        }

        if (enemy > 0 && own * PERCENT < enemy * world.getLevel().getRetreatPercent()) {
            this.command(world, army.getCenterX(), army.getCenterY(), true, false);

            return;
        }

        if (world.getLevel().isSkilled() && army.getThreatStrength() * PERCENT >= army.getStrength() * HOME_PERCENT) {
            army.setStance(ArmyStatus.GATHER, Math.max(1, world.getTick() - REGROUP_TIME));

            this.gather(world);

            return;
        }

        if (enemy == 0 && army.getStrength() * PERCENT < this.attackStrength * SPENT_PERCENT) {
            army.setStance(ArmyStatus.GATHER, world.getTick());

            this.gather(world);

            return;
        }

        boolean arrived = IntegerMathUtils.isWithinDistance(army.getCenterX(), army.getCenterY(), army.getTargetX(), army.getTargetY(),
                                                            TARGET_REACH);

        if ((arrived || enemy == 0 && world.getTick() - this.targetTick > TARGET_TIME) && !this.isTargetStanding(world)) {
            this.chooseTarget(world);
        } else if (memory.findNearestStructure(army.getCenterX(), army.getCenterY(), 0, 0, 0, this.place) &&
                   IntegerMathUtils.getSquaredDistance(this.place.getX(), this.place.getY(), army.getCenterX(), army.getCenterY()) <
                   IntegerMathUtils.getSquaredDistance(army.getTargetX(), army.getTargetY(), army.getCenterX(), army.getCenterY())) {
            army.setTarget(this.place.getX(), this.place.getY());
        }

        this.command(world, army.getTargetX(), army.getTargetY(), true, true);
    }

    /**
     * Checks whether the player remembers an enemy structure at the target of the army.
     */
    private boolean isTargetStanding(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();

        return world.getMemory().findNearestStructure(army.getTargetX(), army.getTargetY(), 0, 0, 0, this.place) &&
               IntegerMathUtils.isWithinDistance(this.place.getX(), this.place.getY(), army.getTargetX(), army.getTargetY(), TARGET_REACH);
    }

    private void retreat(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();

        if (world.getTick() - army.getStanceTick() > RETREAT_TIME ||
            IntegerMathUtils.isWithinDistance(army.getCenterX(), army.getCenterY(), army.getRallyX(), army.getRallyY(), GATHER_REACH)) {
            army.setStance(ArmyStatus.GATHER, world.getTick());

            return;
        }

        this.command(world, army.getRallyX(), army.getRallyY(), false, false);
    }

    private int sumStrength(@NotNull ComputerWorld world, int x, int y, int radius) {
        int strength = 0;

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();

            if (type != null && world.getMarks().get(unit) == UnitMarks.NONE &&
                IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), x, y, radius)) {
                strength += world.getCatalog().getValue(type) * world.getHitPointPercent(unit) / PERCENT;
            }
        }

        return strength;
    }

    /**
     * Sends the army to a place. A unit that stands in a mode in which it cannot move, that is on its way there already, or that fights a
     * target of the focus part while the army fights, gets no order. An unarmed unit goes with the middle of the army instead of ahead of it,
     * and a straggler of an advancing army joins its middle first.
     */
    private void command(@NotNull ComputerWorld world, int x, int y, boolean fighting, boolean advancing) {
        ArmyStatus army = world.getArmy();
        StandardOrders orders = world.getContent().getOrders();
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();

            if (type == null || world.getMarks().get(unit) != UnitMarks.NONE || !world.getCatalog().isMobile(type) ||
                transformations.isTransforming(unit) || fighting && FocusPart.isFocused(world, unit)) {
                continue;
            }

            boolean armed = world.getCatalog().isArmed(type);
            boolean straggler = advancing && !IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(),
                                                                                army.getCenterX(), army.getCenterY(), STRAGGLER_REACH);
            boolean following = advancing && (!armed || straggler);
            int goalX = following ? army.getCenterX() : x;
            int goalY = following ? army.getCenterY() : y;
            OrderType order = fighting && armed && !straggler ? orders.getType(StandardOrder.ATTACK_MOVE) : orders.getType(StandardOrder.MOVE);

            if (IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), goalX, goalY, following ? GATHER_REACH : ARRIVAL_REACH) ||
                world.isHeading(unit, order, goalX, goalY, HEADING_SLACK)) {
                continue;
            }

            world.order(unit, order, goalX, goalY);
        }
    }

    /**
     * Mixes the state the part keeps between decisions into the hash.
     * <p>
     * Mixes the index of the next place the army searches, the tick at which it took its target, its strength when it set out and the
     * strength it lost in smog to an enemy it did not see, and the tick at which it last went to help an ally.
     *
     * @param hash the hash being computed
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash) {
        hash.mix(this.searchIndex).mix(this.targetTick).mix(this.attackStrength).mix(this.unseenLoss).mix(this.helpTick);
    }

    /**
     * Writes the state the part keeps between decisions.
     * <p>
     * Writes the index of the next place the army searches, the tick at which it took its target, its strength when it set out and the
     * strength it lost in smog to an enemy it did not see, and the tick at which it last went to help an ally.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInt(this.searchIndex);
        writer.writeInt(this.targetTick);
        writer.writeInt(this.attackStrength);
        writer.writeInt(this.unseenLoss);
        writer.writeInt(this.helpTick);
    }

    /**
     * Reads the state the part keeps between decisions back.
     * <p>
     * Reads the index of the next place the army searches, the tick at which it took its target, its strength when it set out and the
     * strength it lost in smog to an enemy it did not see, and the tick at which it last went to help an ally.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.searchIndex    = reader.readInt();
        this.targetTick     = reader.readInt();
        this.attackStrength = reader.readInt();
        this.unseenLoss     = reader.readInt();
        this.helpTick       = reader.readInt();
    }
}
