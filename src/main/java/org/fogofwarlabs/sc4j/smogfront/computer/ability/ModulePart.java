package org.fogofwarlabs.sc4j.smogfront.computer.ability;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.production.Transformation;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.computer.army.ArmyPart;
import org.fogofwarlabs.sc4j.smogfront.computer.army.ArmyStatus;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.mode.ModuleSwaps;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * Fits the army units of a computer player with other modules by what the army meets. The part reads what a module is from the unit type it
 * makes of a unit ({@link #countWanted}). A unit gets its module at a station: at once when it stands at one, else it drives to the nearest
 * one while the army gathers at home or a station is near, and keeps a mark until it has its module. At most {@value #FITTER_LIMIT} units
 * are on their way or fitting at a time.
 */
public final class ModulePart implements ComputerPart {
    private static final int SOLDIERS_PER_MENDER = 8;
    private static final int MENDER_LIMIT = 2;

    private static final int SOLDIERS_PER_SPOTTER = 12;
    private static final int SPOTTER_LIMIT = 2;
    /**
     * The number of army units from which the army wants a spotter while it stands, gathers or attacks in smog.
     */
    private static final int SPOTTER_ARMY = 6;
    /**
     * The number of ticks after a fight in smog during which the army wants modules that see farther.
     */
    private static final int SMOG_MEMORY = 3600;

    private static final int FITTER_LIMIT = 2;
    private static final int SPARE_ALLOY = 100;

    /**
     * The share of the army units that take a module that fights armored units while the player remembers a fortified enemy structure, in
     * percent.
     */
    private static final int FORTIFIED_SHARE = 30;
    private static final int AIR_SHARE = 50;
    private static final int PERCENT = 100;

    /**
     * The distance from a station within which a unit asks for its module, in world units.
     */
    private static final int STATION_REACH = 150;
    /**
     * The distance from a station within which a unit drives to it while the army is out, in world units.
     */
    private static final int STATION_TRIP = 640;

    /**
     * Returns how many units of a module the army wants, as the unit type of the module tells what it is for: an unarmed type that repairs
     * mends the army, one for each {@value #SOLDIERS_PER_MENDER} army units; an unarmed type that sees farther spots for the army for
     * {@value #SMOG_MEMORY} ticks after it fought in smog, while the enemy hides in the smog on its way ({@link ArmyPart#isHiddenInSmog}), and
     * while an army of {@value #SPOTTER_ARMY} units or more stands, gathers or attacks in smog; an armed type with a shorter range fights
     * armored units, in the share of armored units in the enemy army the player remembers, and at least {@value #FORTIFIED_SHARE} percent while
     * it remembers a fortified enemy structure; an armed type that hits air units where the trained type does not fights them, in the share of
     * air units in the enemy army the player remembers, at most {@value #AIR_SHARE} percent. The type a unit is trained as is wanted without a
     * number.
     *
     * @param world  the world of the player
     * @param module the unit type of the module
     * @return the number of units
     */
    public static int countWanted(@NotNull ComputerWorld world, @NotNull UnitType module) {
        UnitCatalog catalog = world.getCatalog();
        UnitType main = catalog.getMainType(module);
        int soldiers = world.getSoldiers().size();
        int smogFight = world.getArmy().getSmogFightTick();

        if (catalog.findSource(module) != null) {
            return Integer.MAX_VALUE;
        }

        if (catalog.isArmed(module) && catalog.hitsAir(module) && !catalog.hitsAir(main)) {
            int air = world.getMemory().getAirStrength() * PERCENT / Math.max(1, world.getMemory().getArmyStrength());

            return world.getOwned(main) * Math.min(AIR_SHARE, air) / PERCENT;
        }

        if (catalog.isArmed(module)) {
            int share = Math.max(world.getMemory().getArmoredShare(), world.getMemory().getFortifiedCount() > 0 ? FORTIFIED_SHARE : 0);

            return catalog.getRange(module) < catalog.getRange(main) ? world.getOwned(main) * share / PERCENT : 0;
        }

        if (catalog.isRepairer(module)) {
            return Math.min(MENDER_LIMIT, soldiers / SOLDIERS_PER_MENDER);
        }

        boolean smogFought = smogFight >= 0 && world.getTick() - smogFight <= SMOG_MEMORY;

        if (catalog.getSight(module) <= catalog.getSight(main) ||
            !smogFought && !ArmyPart.isHiddenInSmog(world) && (soldiers < SPOTTER_ARMY || !isArmyNearSmog(world))) {
            return 0;
        }

        return Math.min(SPOTTER_LIMIT, 1 + soldiers / SOLDIERS_PER_SPOTTER);
    }

    /**
     * Checks whether the army of a player stands, gathers or attacks in smog: its middle, its rally place, while it attacks its target, or
     * the way from its rally place to the enemy.
     */
    private static boolean isArmyNearSmog(@NotNull ComputerWorld world) {
        SmogSystem smog = world.getGame().getSystem(SmogSystem.KEY);
        ArmyStatus army = world.getArmy();

        return (army.getCount() > 0 && smog.isSmog(army.getCenterX(), army.getCenterY())) || smog.isSmog(army.getRallyX(), army.getRallyY()) ||
               army.getStance() == ArmyStatus.ATTACK && smog.isSmog(army.getTargetX(), army.getTargetY()) || ArmyPart.isSmogOnWay(world);
    }


    private int @NotNull [] counts;

    /**
     * Creates a {@link ModulePart} instance.
     */
    public ModulePart() {
        this.counts = new int[0];
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Leads the units on their way to a station on, and sends one more unit when the army lacks a module.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);
        boolean home = world.getArmy().getStance() == ArmyStatus.GATHER && !world.getArmy().isThreatened();

        if (!world.getLevel().isSkilled()) {
            return;
        }

        int fitters = 0;

        this.count(world);

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);

            if (world.getMarks().get(unit) != UnitMarks.FITTER) {
                continue;
            }

            Transformation wanted = !transformations.isTransforming(unit) ? this.findWanted(world, unit) : null;

            if (transformations.isTransforming(unit)) {
                fitters++;
            } else if (wanted == null || !this.fit(world, unit, wanted, home)) {
                world.getMarks().set(unit, UnitMarks.NONE);
            } else {
                this.recount(world, unit, wanted);

                fitters++;
            }
        }

        if (fitters >= FITTER_LIMIT || world.getAlloy() < SPARE_ALLOY) {
            return;
        }

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            boolean free = world.getMarks().get(unit) == UnitMarks.NONE && !transformations.isTransforming(unit);
            Transformation wanted = free ? this.findWanted(world, unit) : null;

            if (wanted != null && this.fit(world, unit, wanted, home)) {
                world.getMarks().set(unit, UnitMarks.FITTER);
                this.recount(world, unit, wanted);

                return;
            }
        }
    }

    /**
     * Counts the army units of each unit type, a unit that swaps its module as the unit type it swaps to.
     */
    private void count(@NotNull ComputerWorld world) {
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);

        if (this.counts.length != world.getCatalog().getTypes().size()) {
            this.counts = new int[world.getCatalog().getTypes().size()];
        }

        Arrays.fill(this.counts, 0);

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            Transformation running = transformations.findRunningTransformation(unit);
            UnitType type = running != null ? running.getTarget() : unit.findType();

            if (type != null) {
                this.counts[world.getCatalog().indexOf(type)]++;
            }
        }
    }

    /**
     * Counts a unit that was told to fit a module in this decision as the unit type of the module.
     */
    private void recount(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull Transformation wanted) {
        UnitType type = unit.findType();

        if (type != null) {
            this.counts[world.getCatalog().indexOf(type)]--;
            this.counts[world.getCatalog().indexOf(wanted.getTarget())]++;
        }
    }

    /**
     * Finds the transformation into the module the army lacks most among those a unit can fit; none for a unit whose own module the army still
     * wants, so that a module is swapped back only once the army wants none of it.
     */
    private @Nullable Transformation findWanted(@NotNull ComputerWorld world, @NotNull Unit unit) {
        UnitCatalog catalog = world.getCatalog();
        UnitType type = unit.findType();

        if (type == null || catalog.findSource(type) == null && ModulePart.countWanted(world, type) > 0) {
            return null;
        }

        List<Transformation> listed = catalog.getTable().get(UnitProperties.TRANSFORMATIONS, type);

        for (int index = 0; index < listed.size(); index++) {
            UnitType module = listed.get(index).getTarget();

            if (catalog.isMobile(module) && catalog.isModule(module) &&
                this.counts[catalog.indexOf(module)] < ModulePart.countWanted(world, module)) {
                return listed.get(index);
            }
        }

        return null;
    }

    /**
     * Tells a unit to fit a module at the station it stands at, or sends it to the nearest station while the army is at home or the station
     * is near.
     *
     * @return {@code true} if the unit fits the module or is on its way, {@code false} otherwise
     */
    private boolean fit(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull Transformation wanted, boolean home) {
        OrderType order = ModeUtils.findOrder(world.getGame(), wanted);

        if (order != null && ModeUtils.checkOrder(world.getGame(), unit, order).isAllowed()) {
            if (!world.order(unit, order, unit.getPositionX(), unit.getPositionY())) {
                return false;
            }

            world.getTally().count(ComputerDeed.MODULE);

            return true;
        }

        ModuleSwaps swaps = world.getGame().getSystem(ModuleSwaps.KEY);
        boolean away = swaps.isResearched(unit, wanted.getTarget()) && swaps.findStation(unit, wanted.getTarget()) == null;
        Unit station = away ? this.findStation(world, unit, wanted.getTarget()) : null;

        if (station == null || IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(),
                                                                 station.getPositionX(), station.getPositionY(), STATION_REACH)) {
            return false;
        }

        if (!home && !IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(),
                                                        station.getPositionX(), station.getPositionY(), STATION_TRIP)) {
            return false;
        }

        OrderType move = world.getContent().getOrders().getType(StandardOrder.MOVE);

        return world.isHeading(unit, move, station.getPositionX(), station.getPositionY(), STATION_REACH) ||
               world.order(unit, move, station.getPositionX(), station.getPositionY());
    }

    /**
     * Finds the station nearest to a unit: a complete structure or another army unit at which units swap to a unit type.
     */
    private @Nullable Unit findStation(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull UnitType target) {
        Unit nearest = this.findStation(world, world.getStructures(), unit, target, null);

        return this.findStation(world, world.getSoldiers(), unit, target, nearest);
    }

    private @Nullable Unit findStation(@NotNull ComputerWorld world, @NotNull List<@NotNull Unit> candidates,
                                       @NotNull Unit unit, @NotNull UnitType target, @Nullable Unit found) {
        Unit nearest = found;
        long nearestDistance = found != null
                               ? IntegerMathUtils.getSquaredDistance(found.getPositionX(), found.getPositionY(),
                                                                     unit.getPositionX(), unit.getPositionY())
                               : Long.MAX_VALUE;

        for (int index = 0; index < candidates.size(); index++) {
            Unit candidate = candidates.get(index);
            UnitType type = candidate.findType();
            long distance = IntegerMathUtils.getSquaredDistance(candidate.getPositionX(), candidate.getPositionY(),
                                                                unit.getPositionX(), unit.getPositionY());

            if (type != null && candidate != unit && candidate.isComplete() && ModuleSwaps.isStationFor(world.getGame(), type, target) &&
                distance < nearestDistance) {
                nearest         = candidate;
                nearestDistance = distance;
            }
        }

        return nearest;
    }
}
