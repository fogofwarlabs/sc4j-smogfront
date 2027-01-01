package org.fogofwarlabs.sc4j.smogfront.combat;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.combat.StandardCombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.WeaponProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.Stat;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.WeaponType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.combat.WeaponMount;
import org.fogofwarlabs.sc4j.engine.rules.modifier.StatQuery;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The engine default combat system with the targets of Smogfront units.
 * <p>
 * A unit attacks on its own only the units it takes on its own, enemies ({@link #canAcquire}); on an attack order it attacks the target of
 * the order whatever its owner, an own, allied or neutral unit included ({@link #canAttack}). It finds the units it takes on its own by their
 * distance from its position among those its owner sees ({@link #isSeen}), a unit in weapon range that can fire back at it before any other
 * ({@link #findTarget}, {@link #findThreat}).
 * <p>
 * Determinism contract: the system adds no random value and no allocation to the engine default system.
 */
public final class SmogfrontCombatSystem extends StandardCombatSystem {
    /**
     * Returns the combat system of a game of this kind.
     *
     * @param game the game
     * @return the combat system of the game
     * @throws IllegalStateException if the combat system of the game is of another kind
     */
    public static @NotNull SmogfrontCombatSystem of(@NotNull Game game) {
        if (game.getSystem(CombatSystem.KEY) instanceof SmogfrontCombatSystem combat) {
            return combat;
        }

        throw Exceptions.newIllegalStateException("The combat system is no combat system of Smogfront: {0}",
                                                  game.getSystem(CombatSystem.KEY).getClass().getName());
    }

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The combat system is not attached.");
        }

        return value;
    }


    private final @NotNull OrderType attackOrder;

    private final @NotNull UnitFilter targetFilter;
    private final @NotNull UnitFilter threatFilter;

    private @Nullable Game game;
    private @Nullable OrderSystem orders;
    private @Nullable SpatialIndex spatialIndex;
    private @Nullable VisibilitySystem visibility;
    private @Nullable StatQuery<UnitType> unitQuery;

    private @Nullable Unit searchingUnit;

    /**
     * Creates a {@link SmogfrontCombatSystem} instance.
     *
     * @param builder     the settings of the combat
     * @param attackOrder the order whose target a unit attacks whatever its owner
     */
    public SmogfrontCombatSystem(@NotNull StandardCombatSystem.Builder builder, @NotNull OrderType attackOrder) {
        super(builder);

        this.attackOrder = attackOrder;

        this.targetFilter = this::isTargetCandidate;
        this.threatFilter = this::isThreatCandidate;

        this.game         = null;
        this.orders       = null;
        this.spatialIndex = null;
        this.visibility   = null;
        this.unitQuery    = null;

        this.searchingUnit = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        super.attach(game);

        this.game         = game;
        this.orders       = game.getSystem(OrderSystem.KEY);
        this.spatialIndex = game.getSystem(SpatialIndex.KEY);
        this.visibility   = game.getSystem(VisibilitySystem.KEY);
        this.unitQuery    = new StatQuery<>(game);
    }


    /**
     * Checks whether a unit takes a target on its own: the engine default system lets it attack the target, and the target's owner is an enemy
     * of the unit's owner or the content lists the target relations of the weapon the unit would use.
     *
     * @param unit       the attacking unit
     * @param targetUnit the target unit, or {@code null} for none
     * @return {@code true} if the unit takes the target on its own, {@code false} otherwise or without target
     * @throws IllegalStateException if the system is not attached
     */
    public boolean canAcquire(@NotNull Unit unit, @Nullable Unit targetUnit) {
        return targetUnit != null && super.canAttack(unit, targetUnit) && this.isAcquirable(unit, targetUnit);
    }

    /**
     * Checks whether a unit can attack a target at all, for example the target of an attack order a player picked: it has a weapon for the
     * target and the target can be attacked.
     * <p>
     * The target is one the unit takes on its own ({@link #canAcquire}) or the target of its attack order, whatever its owner.
     *
     * @param unit       the attacking unit
     * @param targetUnit the target unit, or {@code null} for none
     * @return {@code true} if the unit can attack the target, {@code false} otherwise or without target
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public boolean canAttack(@NotNull Unit unit, @Nullable Unit targetUnit) {
        if (targetUnit == null || !super.canAttack(unit, targetUnit)) {
            return false;
        }

        OrderSystem unitOrders = requireAttached(this.orders);

        return this.isAcquirable(unit, targetUnit) ||
               unitOrders.findOrderType(unit) == this.attackOrder && unitOrders.findOrderTargetUnit(unit) == targetUnit;
    }

    /**
     * Checks whether the owner of a unit sees a target ({@link VisibilitySystem#isUnitVisible}), which a unit needs to find it on its own.
     *
     * @param unit       the attacking unit
     * @param targetUnit the target unit
     * @return {@code true} if the owner of the unit sees the target, {@code false} otherwise or for a unit without owner
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isSeen(@NotNull Unit unit, @NotNull Unit targetUnit) {
        Player owner = unit.findOwner();

        return owner != null && requireAttached(this.visibility).isUnitVisible(owner, targetUnit);
    }

    /**
     * Checks whether a target can fire back at a unit: it has a weapon mount for the unit.
     *
     * @param unit       the attacking unit
     * @param targetUnit the target unit
     * @return {@code true} if the target has a weapon mount for the unit, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isThreat(@NotNull Unit unit, @NotNull Unit targetUnit) {
        return this.findTargetMount(targetUnit, unit) != null;
    }

    /**
     * Finds the target a unit acquires on its own, for example a guarding unit or a unit that moves attacking.
     * <p>
     * The target is the nearest threat in weapon range ({@link #findThreat}), else the nearest unit the unit takes on its own
     * ({@link #canAcquire}) that its owner sees ({@link #isSeen}) within its target acquisition range after the
     * {@link Stat#TARGET_ACQUISITION_RANGE} modifiers, measured from the position of the unit to the unit bounds of the game's spatial index;
     * equally near units go in spatial index order.
     *
     * @param unit the searching unit
     * @return the target, or {@code null} if the unit acquires none
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public @Nullable Unit findTarget(@NotNull Unit unit) {
        Unit threat = this.findThreat(unit);

        return threat != null ? threat : this.findNearest(unit, this.targetFilter);
    }

    /**
     * Finds the nearest unit a unit takes on its own ({@link #canAcquire}) that its owner sees ({@link #isSeen}), that can fire back at it
     * ({@link #isThreat}) and that is within the range of the weapon the unit would use against it ({@link #isInRange}). A threat that the
     * unit cannot hit from where it stands is left out.
     *
     * @param unit the searching unit
     * @return the threat, or {@code null} if there is none in weapon range
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findThreat(@NotNull Unit unit) {
        return this.findNearest(unit, this.threatFilter);
    }

    /**
     * Fires the mount a unit attacks a target with ({@link #findTargetMount}) at the target ({@link #fireWeapon(Unit, WeaponMount, Unit)}).
     * <p>
     * The relation of the owners is not checked: the caller asks {@link #canAttack} or takes the target from {@link #findTarget}.
     *
     * @param unit       the attacking unit
     * @param targetUnit the target unit
     * @return {@code true} if the weapon fired, {@code false} otherwise, also for a unit without a mount for the target
     * @throws IllegalStateException if the system is not attached
     */
    public boolean fireWeapon(@NotNull Unit unit, @NotNull Unit targetUnit) {
        WeaponMount mount = this.findTargetMount(unit, targetUnit);

        return mount != null && this.fireWeapon(unit, mount, targetUnit);
    }

    /**
     * Finds the nearest unit that passes a filter within the target acquisition range of a unit after the {@link Stat#TARGET_ACQUISITION_RANGE}
     * modifiers.
     */
    private @Nullable Unit findNearest(@NotNull Unit unit, @NotNull UnitFilter filter) {
        Game attachedGame = requireAttached(this.game);
        UnitType type = unit.findType();
        Player owner = unit.findOwner();

        if (type == null || owner == null) {
            return null;
        }

        int range = attachedGame.getContentDefinition().getRules()
                                .apply(Stat.TARGET_ACQUISITION_RANGE, requireAttached(this.unitQuery).set(owner, type, type, unit),
                                       attachedGame.getContent().getTable(UnitType.KIND).get(UnitProperties.TARGET_ACQUISITION_RANGE, type));

        this.searchingUnit = unit;

        try {
            return requireAttached(this.spatialIndex).findNearest(unit.getPositionX(), unit.getPositionY(), range, filter);
        } finally {
            this.searchingUnit = null;
        }
    }

    /**
     * Checks whether the owner of a unit treats the owner of another unit as an enemy; a unit without owner is nobody's enemy.
     */
    private boolean isEnemy(@NotNull Unit unit, @NotNull Unit otherUnit) {
        Player owner = unit.findOwner();
        Player otherOwner = otherUnit.findOwner();

        return owner != null && otherOwner != null && requireAttached(this.game).getRelations().isEnemy(owner, otherOwner);
    }

    /**
     * Checks whether a target the engine default system lets a unit attack is one it takes on its own: an enemy, or any target of a weapon
     * whose relations the content lists.
     */
    private boolean isAcquirable(@NotNull Unit unit, @NotNull Unit targetUnit) {
        if (this.isEnemy(unit, targetUnit)) {
            return true;
        }

        WeaponMount mount = this.findTargetMount(unit, targetUnit);

        if (mount == null) {
            return false;
        }

        TypeTable<WeaponType> weapons = requireAttached(this.game).getContent().getTable(WeaponType.KIND);

        return !weapons.get(WeaponProperties.TARGETS, mount.getWeapon()).getRelations().isEmpty();
    }

    private boolean isTargetCandidate(@NotNull Unit candidate) {
        Unit unit = this.searchingUnit;

        return unit != null && this.canAcquire(unit, candidate) && this.isSeen(unit, candidate);
    }

    private boolean isThreatCandidate(@NotNull Unit candidate) {
        Unit unit = this.searchingUnit;

        return unit != null && this.canAcquire(unit, candidate) && this.isSeen(unit, candidate) && this.isThreat(unit, candidate) &&
               this.isInRange(unit, candidate);
    }
}
