package org.fogofwarlabs.sc4j.smogfront.work;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.column.BooleanColumn;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.UnitLifecycleState;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.content.WorkProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Repairs the units of a game. A unit whose type has a repair rate ({@link WorkProperties#REPAIR_RATE}) repairs the complete units of
 * its owner that have hit points, are no people and have lost hit points ({@link #isRepairable}); the order that sends it is the repair
 * order ({@link RepairBehavior}).
 * <p>
 * A repairing unit at full rate gives back, each tick, the share of the full hit points of the repaired unit that one tick of the build
 * time of its type stands for, so that a unit without hit points would be whole after its build time; the rate of the repairing unit
 * scales that share, and several repairing units add up. The whole repair of a unit costs a {@value #COST_DIVISOR}th of the alloy cost of
 * its type, paid one alloy at a time for the hit points that alloy stands for before they are given back; a repairing unit whose owner has
 * no alloy left waits. A unit whose type repairs for free ({@link WorkProperties#REPAIR_FREE}) pays nothing.
 * <p>
 * The same order lets a worker that builds help at a building of its owner that is under construction ({@link #isSite},
 * {@link BuildCrews}).
 * <p>
 * The system keeps the hit points each repairing unit has paid for and whether it repaired in the current tick in columns of the unit
 * pool.
 * <p>
 * Determinism contract: the system draws no random value, visits units in pool order and allocates nothing after it is attached.
 */
public final class RepairSystem implements GameSystem {
    /**
     * The key of the repair system of a game.
     */
    public static final @NotNull SystemKey<RepairSystem> KEY = SystemKey.of("smogfront.repairs", RepairSystem.class);

    /**
     * The part of the alloy cost of a unit type that the repair of all its hit points costs: the cost divided by this.
     */
    public static final int COST_DIVISOR = 4;
    /**
     * The largest distance in world units between the target point of a repair order and the middle of the next unit it repairs.
     */
    public static final int SEARCH_RANGE = 256;

    /**
     * The refusal of a repair of a unit that has all its hit points.
     */
    public static final @NotNull ActionVerdict NOT_DAMAGED = ActionVerdict.ofSiteRefusal("smogfront:not-damaged");

    private static final @NotNull ColumnKey<IntColumn> CREDIT = ColumnKey.ofInt("smogfront.repair.credit", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<BooleanColumn> ACTIVE = ColumnKey.ofBoolean("smogfront.repair.active", false, ColumnReset.ON_ALLOCATE);

    private static final int PERCENT = 100;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The repair system is not attached.");
        }

        return value;
    }


    private final @NotNull OrderType repairOrder;
    private final @NotNull UnitTag infantryTag;
    private final @NotNull ResourceKind alloy;

    private @Nullable Game game;

    private @Nullable TypeTable<UnitType> unitTable;

    private @Nullable IntColumn credits;
    private @Nullable BooleanColumn active;

    /**
     * Creates a {@link RepairSystem} instance.
     *
     * @param repairOrder the order of a unit that repairs
     * @param infantryTag the unit tag of the people, which are not repaired
     * @param alloy       the resource kind a repair costs
     */
    public RepairSystem(@NotNull OrderType repairOrder, @NotNull UnitTag infantryTag, @NotNull ResourceKind alloy) {
        this.repairOrder = repairOrder;
        this.infantryTag = infantryTag;
        this.alloy       = alloy;

        this.game = null;

        this.unitTable = null;

        this.credits = null;
        this.active  = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the hit points each repairing unit has paid for and whether it repaired in the current tick.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, CREDIT);
        registrar.addColumn(Unit.KIND, ACTIVE);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        this.game = game;

        this.unitTable = game.getContent().getTable(UnitType.KIND);

        this.credits = pool.getColumn(CREDIT);
        this.active  = pool.getColumn(ACTIVE);
    }


    /**
     * @return the order of a unit that repairs
     */
    public @NotNull OrderType getRepairOrder() {
        return this.repairOrder;
    }

    /**
     * Returns the speed at which a unit of a type repairs.
     *
     * @param type the unit type
     * @return the speed in percent of the speed at which the repaired unit was built, {@code 0} for a unit type that repairs nothing
     * @throws IllegalStateException if the system is not attached
     */
    public int getRepairRate(@NotNull UnitType type) {
        return requireAttached(this.unitTable).get(WorkProperties.REPAIR_RATE, type);
    }

    /**
     * Returns the alloy the repair of all hit points of a unit of a type costs.
     *
     * @param type the unit type
     * @return the alloy cost of the type divided by {@value #COST_DIVISOR}, rounded down
     * @throws IllegalStateException if the system is not attached
     */
    public int getRepairCost(@NotNull UnitType type) {
        return requireAttached(this.unitTable).get(UnitProperties.COST, type, this.alloy) / COST_DIVISOR;
    }

    /**
     * Checks whether a unit repairs: it is complete and its type has a repair rate.
     *
     * @param unit the unit
     * @return {@code true} if the unit takes the repair order, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean canRepair(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null && unit.isInGame() && unit.isComplete() && this.getRepairRate(type) > 0;
    }

    /**
     * Checks whether a unit of the owner of another unit can be repaired at all: it is another complete unit of that owner on the map
     * whose type has hit points and is no person.
     *
     * @param unit   the repairing unit
     * @param target the unit
     * @return {@code true} if the unit is repaired when it has lost hit points, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isMendable(@NotNull Unit unit, @NotNull Unit target) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitType type = target.findType();

        return type != null && target != unit && target.isInWorld() && target.isComplete() && target.findOwner() != null &&
               target.findOwner() == unit.findOwner() && table.get(UnitProperties.HIT_POINTS, type) > 0 &&
               !table.has(UnitProperties.TAGS, type, this.infantryTag);
    }

    /**
     * Checks whether a unit repairs another unit: the other unit can be repaired ({@link #isMendable}) and has lost hit points.
     *
     * @param unit   the repairing unit
     * @param target the unit
     * @return {@code true} if the unit has hit points to give back to the other unit, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isRepairable(@NotNull Unit unit, @NotNull Unit target) {
        CombatSystem combat = requireAttached(this.game).getSystem(CombatSystem.KEY);

        return this.isMendable(unit, target) && combat.getHitPoints(target) < combat.getMaximumHitPoints(target);
    }

    /**
     * Checks whether a unit helps to build a building: the unit is a worker whose type builds, and the building is a structure of its
     * owner under construction.
     *
     * @param unit   the unit
     * @param target the building
     * @return {@code true} if the unit joins the builders of the building, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isSite(@NotNull Unit unit, @NotNull Unit target) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitType type = unit.findType();
        UnitType targetType = target.findType();

        if (type == null || targetType == null || !target.isInGame() || target.findOwner() == null || target.findOwner() != unit.findOwner() ||
            target.getLifecycleState() != UnitLifecycleState.UNDER_CONSTRUCTION) {
            return false;
        }

        List<UnitType> built = requireAttached(this.game).getContent().getDefinition().getDefinition(type).get(UnitProperties.BUILDS);

        return built != null && !built.isEmpty() && table.has(UnitProperties.TAGS, targetType, UnitTag.STRUCTURE);
    }

    /**
     * Checks whether a unit may take the repair order on another unit. The refusal is {@link ActionVerdict#UNSUPPORTED} if the type of the unit
     * repairs nothing, {@link #NOT_DAMAGED} for a unit that has all its hit points, the missing alloy while the owner has none for a repair
     * that costs, and {@link ActionVerdict#INVALID_TARGET} for any other target.
     *
     * @param unit   the unit
     * @param target the other unit
     * @return {@link ActionVerdict#ALLOWED} if the unit repairs the other unit or helps to build it, else why not
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull ActionVerdict checkRepair(@NotNull Unit unit, @NotNull Unit target) {
        UnitType type = unit.findType();
        UnitType targetType = target.findType();
        Player owner = unit.findOwner();

        if (type == null || owner == null || !this.canRepair(unit)) {
            return ActionVerdict.UNSUPPORTED;
        }

        if (this.isSite(unit, target)) {
            return ActionVerdict.ALLOWED;
        }

        if (targetType == null || !this.isMendable(unit, target)) {
            return ActionVerdict.INVALID_TARGET;
        }

        if (!this.isRepairable(unit, target)) {
            return NOT_DAMAGED;
        }

        if (!requireAttached(this.unitTable).get(WorkProperties.REPAIR_FREE, type) && this.getRepairCost(targetType) > 0 &&
            requireAttached(this.game).getSystem(EconomySystem.KEY).getAmount(owner, this.alloy) <= 0) {
            return ActionVerdict.ofMissingResource(this.alloy);
        }

        return ActionVerdict.ALLOWED;
    }

    /**
     * Checks whether a unit repaired in the current tick.
     *
     * @param unit the unit
     * @return {@code true} if the last {@link #repair} of the unit gave hit points back and no {@link #clearWork} followed, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isRepairing(@NotNull Unit unit) {
        return requireAttached(this.active).get(unit.getIndex());
    }

    /**
     * Lets a unit repair another unit for one tick: pays for the hit points of the tick that are not paid for yet and gives them back. A
     * unit whose owner cannot pay gives nothing back.
     *
     * @param unit   the repairing unit
     * @param target the repaired unit
     * @return {@code true} if this tick gave back the last missing hit points, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean repair(@NotNull Unit unit, @NotNull Unit target) {
        Game attachedGame = requireAttached(this.game);
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        IntColumn paid = requireAttached(this.credits);
        BooleanColumn working = requireAttached(this.active);

        UnitType type = unit.findType();
        UnitType targetType = target.findType();
        Player owner = unit.findOwner();
        int index = unit.getIndex();

        working.set(index, false);

        if (type == null || targetType == null || owner == null || !this.canRepair(unit) || !this.isRepairable(unit, target)) {
            return false;
        }

        CombatSystem combat = attachedGame.getSystem(CombatSystem.KEY);
        EconomySystem economy = attachedGame.getSystem(EconomySystem.KEY);

        int full = combat.getMaximumHitPoints(target);
        int hitPoints = combat.getHitPoints(target);
        int buildTime = Math.max(1, table.get(UnitProperties.BUILD_TIME, targetType));
        int given = (int) Math.min(full - hitPoints, Math.max(1, (long) full * this.getRepairRate(type) / ((long) PERCENT * buildTime)));
        int cost = table.get(WorkProperties.REPAIR_FREE, type) ? 0 : this.getRepairCost(targetType);

        if (cost > 0) {
            int share = (full + cost - 1) / cost;
            int credit = paid.get(index);
            int stock = economy.getAmount(owner, this.alloy);

            while (credit < given && stock > 0) {
                stock--;
                credit += share;
            }

            economy.setAmount(owner, this.alloy, stock);

            if (credit < given) {
                paid.set(index, credit);

                return false;
            }

            paid.set(index, credit - given);
        }

        combat.setHitPoints(target, hitPoints + given);
        working.set(index, true);

        return hitPoints + given >= full;
    }

    /**
     * Clears the work of a repairing unit: it counts as not repairing, and the hit points it has paid for are lost.
     *
     * @param unit the unit
     * @throws IllegalStateException if the system is not attached
     */
    public void clearWork(@NotNull Unit unit) {
        requireAttached(this.credits).set(unit.getIndex(), 0);
        requireAttached(this.active).set(unit.getIndex(), false);
    }

    /**
     * Finds the unit a repairing unit goes on with: the unit it repairs ({@link #isRepairable}) nearest to a point within
     * {@value #SEARCH_RANGE} world units.
     *
     * @param unit the repairing unit
     * @param x    the x coordinate of the point
     * @param y    the y coordinate of the point
     * @return the nearest such unit, the first in pool order among equally near ones, or {@code null} for none
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findDamaged(@NotNull Unit unit, int x, int y) {
        EntityPool<Unit> pool = requireAttached(this.game).getPool(Unit.KIND);
        Unit nearest = null;
        long nearestDistance = (long) SEARCH_RANGE * SEARCH_RANGE;

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            if (other.findOwner() != unit.findOwner() || !this.isRepairable(unit, other)) {
                continue;
            }

            long distanceX = other.getPositionX() - x;
            long distanceY = other.getPositionY() - y;
            long distance = distanceX * distanceX + distanceY * distanceY;

            if (distance < nearestDistance || nearest == null && distance == nearestDistance) {
                nearest         = other;
                nearestDistance = distance;
            }
        }

        return nearest;
    }
}
