package org.fogofwarlabs.sc4j.smogfront.computer.ability;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.computer.army.ArmyStatus;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.StanceKind;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Switches the army units of a computer player into the mode in which they stand, and back ({@link StanceKind}). A unit that braces does so
 * when an enemy army unit is in contact and leaves when none is near. A siege unit sets up when an enemy unit is in its range and packs up
 * when none is. A smog cleaner deploys in smog by the army while the army attacks, fought in smog a moment ago or sees an enemy, and packs
 * when the army has moved on. Every standing unit leaves its mode when the army retreats.
 */
public final class StancePart implements ComputerPart {
    /**
     * The distance beyond its weapon range at which a bracing unit braces, in world units.
     */
    private static final int BRACE_SLACK = 40;
    /**
     * The distance beyond its weapon range at which a braced unit leaves, in world units.
     */
    private static final int BRACE_LEAVE = 150;

    /**
     * The distance inside its weapon range at which a siege unit sets up, in world units.
     */
    private static final int SIEGE_INSET = 48;
    /**
     * The distance beyond its weapon range at which a set siege unit packs up, in world units.
     */
    private static final int SIEGE_LEAVE = 96;

    /**
     * The distance from the middle of the army within which a smog cleaner deploys, in world units.
     */
    private static final int CLEANER_REACH = 280;
    /**
     * The distance from the middle of the army beyond which a deployed smog cleaner packs, in world units.
     */
    private static final int CLEANER_LEAVE = 560;
    /**
     * The number of ticks after a fight in smog during which a smog cleaner deploys in smog by the army.
     */
    private static final int SMOG_FIGHT_TIME = 600;

    private static final int FIGHT_REACH = 520;

    /**
     * Creates a {@link StancePart} instance.
     */
    public StancePart() {
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Gives each army unit that should change its mode the order of the switch.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        UnitCatalog catalog = world.getCatalog();
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);

        if (!world.getLevel().isSkilled()) {
            return;
        }

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();
            StanceKind kind = type != null ? catalog.findStanceKind(type) : null;

            if (type == null || kind == null || transformations.isTransforming(unit)) {
                continue;
            }

            OrderType stand = catalog.findStandOrder(type);
            OrderType leave = catalog.findLeaveOrder(type);

            if (stand != null && this.shouldStand(world, unit, type, kind) && ModeUtils.checkOrder(world.getGame(), unit, stand).isAllowed() &&
                world.orderPlain(unit, stand)) {
                world.getTally().count(kind == StanceKind.BRACE
                                       ? ComputerDeed.BRACE
                                       : kind == StanceKind.SIEGE ? ComputerDeed.SETUP : ComputerDeed.SCRUB);
            } else if (leave != null && this.shouldLeave(world, unit, type, kind) && ModeUtils.checkOrder(world.getGame(), unit, leave).isAllowed()) {
                world.orderPlain(unit, leave);
            }
        }
    }

    private long getEnemyDistance(@NotNull ComputerWorld world, @NotNull Unit unit, boolean armed) {
        Unit enemy = world.getMemory().findNearestVisible(unit.getPositionX(), unit.getPositionY(), armed);

        return enemy != null ? IntegerMathUtils.getDistance(enemy.getPositionX(), enemy.getPositionY(), unit.getPositionX(), unit.getPositionY())
                             : Long.MAX_VALUE;
    }

    private boolean shouldStand(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull UnitType type, @NotNull StanceKind kind) {
        ArmyStatus army = world.getArmy();
        int range = world.getCatalog().getFamilyRange(type);

        if (army.getStance() == ArmyStatus.RETREAT || world.getMarks().get(unit) != UnitMarks.NONE) {
            return false;
        }

        if (kind == StanceKind.BRACE) {
            return this.getEnemyDistance(world, unit, true) <= range + BRACE_SLACK;
        }

        if (kind == StanceKind.SIEGE) {
            return this.getEnemyDistance(world, unit, false) <= range - SIEGE_INSET;
        }

        int smogFight = army.getSmogFightTick();
        boolean fighting = army.getStance() == ArmyStatus.ATTACK || smogFight >= 0 && world.getTick() - smogFight <= SMOG_FIGHT_TIME ||
                           world.getMemory().sumVisibleStrength(unit.getPositionX(), unit.getPositionY(), FIGHT_REACH) > 0;

        return world.getGame().getSystem(SmogSystem.KEY).isSmog(unit.getPositionX(), unit.getPositionY()) &&
               IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), army.getCenterX(), army.getCenterY(), CLEANER_REACH) &&
               fighting;
    }

    private boolean shouldLeave(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull UnitType type, @NotNull StanceKind kind) {
        ArmyStatus army = world.getArmy();
        int range = world.getCatalog().getFamilyRange(type);

        if (army.getStance() == ArmyStatus.RETREAT) {
            return true;
        }

        if (kind == StanceKind.BRACE) {
            return this.getEnemyDistance(world, unit, true) > range + BRACE_LEAVE;
        }

        if (kind == StanceKind.SIEGE) {
            return this.getEnemyDistance(world, unit, false) > range + SIEGE_LEAVE;
        }

        return !IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), army.getCenterX(), army.getCenterY(), CLEANER_LEAVE);
    }
}
