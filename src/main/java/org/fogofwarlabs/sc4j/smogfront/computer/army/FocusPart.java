package org.fogofwarlabs.sc4j.smogfront.computer.army;

import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevel;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.EnemyMemory;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Focuses the fire of the army of a computer player that plays with skill. Each mobile armed army unit that sees an enemy unit near its weapon
 * range attacks, of those it can attack, an enemy unit that changes the smog against the player and has at most {@value #SMOG_CHANGER_HIT_POINTS}
 * hit points left, the one with the fewest, and keeps it while it stays near. At a level that focuses its fire ({@link ComputerLevel#isFocusing()})
 * a unit without such a target takes a unit with abilities first, else the armed one with the fewest hit points left, or the unarmed one with the
 * fewest when no armed one is near. The army part leaves a unit with such a target to this part ({@link #isFocused}). No unit gets a target while
 * the army retreats.
 */
public final class FocusPart implements ComputerPart {
    /**
     * The distance beyond its weapon range within which a unit takes a target, in world units.
     */
    private static final int RANGE_SLACK = 64;
    /**
     * The distance beyond its weapon range up to which a unit keeps its target, in world units.
     */
    private static final int LEASH_SLACK = 192;
    /**
     * The most hit points an enemy unit that changes the smog may have left to be taken as a target before the others.
     */
    private static final int SMOG_CHANGER_HIT_POINTS = 300;

    /**
     * Checks whether a unit attacks a target this part gave it that is still near: within its weapon range and {@value #LEASH_SLACK} world units.
     *
     * @param world the world of the player
     * @param unit  the unit
     * @return {@code true} if the unit has an order to attack such a unit, {@code false} otherwise
     */
    public static boolean isFocused(@NotNull ComputerWorld world, @NotNull Unit unit) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        Unit target = orders.findOrderTargetUnit(unit);
        UnitType type = unit.findType();

        if (!world.getLevel().isSkilled() || type == null || target == null || !target.isInGame() ||
            orders.findOrderType(unit) != world.getContent().getOrders().getType(StandardOrder.ATTACK)) {
            return false;
        }

        return IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), target.getPositionX(), target.getPositionY(),
                                                 world.getCatalog().getRange(type) + LEASH_SLACK);
    }

    /**
     * Creates a {@link FocusPart} instance.
     */
    public FocusPart() {
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Gives each army unit that attacks no target of its own near it an order to attack the best target near it.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);
        OrderType attack = world.getContent().getOrders().getType(StandardOrder.ATTACK);

        if (!world.getLevel().isSkilled() || world.getArmy().getStance() == ArmyStatus.RETREAT || world.getMemory().getVisibleCount() == 0) {
            return;
        }

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();

            if (type == null || world.getMarks().get(unit) != UnitMarks.NONE || !world.getCatalog().isArmed(type) ||
                !world.getCatalog().isMobile(type) || transformations.isTransforming(unit) || isFocused(world, unit)) {
                continue;
            }

            Unit target = this.findTarget(world, unit, type);

            if (target != null && orders.findOrderTargetUnit(unit) != target) {
                world.orderUnit(unit, attack, target);
            }
        }
    }

    /**
     * Checks whether an enemy unit type changes the smog against the player: it makes smog while the player's army has a unit that is needed
     * to see in smog ({@link FactionKit#getSeer()}), or it clears smog while the player's faction makes smog itself.
     */
    private boolean isSmogChanger(@NotNull ComputerWorld world, @NotNull UnitType type) {
        UnitCatalog catalog = world.getCatalog();

        if (world.getKit().getSeer() != null && catalog.getTable().get(DeviceProperties.SMOG_RADIUS, type) > 0) {
            return true;
        }

        return world.getKit().getSmogMaker() != null && catalog.getTable().get(DeviceProperties.CLEAR_RADIUS, type) > 0;
    }

    /**
     * Finds the target of a unit: of the enemy units the player sees near the unit's weapon range that the unit can attack, the unit that changes
     * the smog against the player with the fewest hit points; at a level that focuses its fire else a unit with abilities, the armed one with the
     * fewest hit points, or the unarmed one with the fewest.
     */
    private @Nullable Unit findTarget(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull UnitType type) {
        CombatSystem combat = world.getGame().getSystem(CombatSystem.KEY);
        EnemyMemory memory = world.getMemory();
        UnitCatalog catalog = world.getCatalog();
        int reach = catalog.getRange(type) + RANGE_SLACK;
        Unit best = null;
        boolean bestArmed = false;
        int bestHitPoints = Integer.MAX_VALUE;
        Unit smogTarget = null;
        int smogHitPoints = Integer.MAX_VALUE;

        for (int entry = 0; entry < memory.getVisibleCount(); entry++) {
            Unit enemy = memory.getVisibleUnit(entry);
            UnitType enemyType = enemy != null ? enemy.findType() : null;

            if (enemy == null || enemyType == null || !enemy.isInGame() ||
                !IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), enemy.getPositionX(), enemy.getPositionY(), reach) ||
                !combat.canAttack(unit, enemy)) {
                continue;
            }

            int hitPoints = combat.getHitPoints(enemy);

            if (this.isSmogChanger(world, enemyType) && hitPoints <= SMOG_CHANGER_HIT_POINTS && hitPoints < smogHitPoints) {
                smogTarget    = enemy;
                smogHitPoints = hitPoints;
            }

            boolean armed = catalog.isArmed(enemyType) || catalog.isCaster(enemyType);
            int rank = catalog.isCaster(enemyType) ? 0 : hitPoints;

            if (best == null || armed && !bestArmed || armed == bestArmed && rank < bestHitPoints) {
                best          = enemy;
                bestArmed     = armed;
                bestHitPoints = rank;
            }
        }

        if (smogTarget != null) {
            return smogTarget;
        }

        return world.getLevel().isFocusing() ? best : null;
    }
}
