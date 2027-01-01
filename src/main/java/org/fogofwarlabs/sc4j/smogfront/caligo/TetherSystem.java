package org.fogofwarlabs.sc4j.smogfront.caligo;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentDefinition;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.WeaponType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.lifecycle.DamageCredit;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.rules.combat.WeaponMount;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontStatuses;
import org.fogofwarlabs.sc4j.smogfront.combat.ShotRecords;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Slows the units that tethering weapons hit. A unit whose first weapon has a tether slow ({@link CaligoProperties#TETHER_SLOW}) slows the
 * unit it fires at by that share for the tether time of the weapon ({@link CaligoProperties#TETHER_TIME}, {@link SmogfrontStatuses#SLOW}) and
 * deals it the tether damage of the weapon on top of the hit ({@link CaligoProperties#TETHER_DAMAGE}), unless the target has a unit tag the
 * weapon spares ({@link CaligoProperties#TETHER_IMMUNE}). The damage is dealt when the shot is fired.
 * <p>
 * A shot is known by the cooldown of the first mount, which starts again when the mount fires; the cooldown of each unit at the end of the
 * last tick is kept in a column of the unit pool.
 * <p>
 * Determinism contract: the phase visits the units in pool order; the system draws no random value and allocates nothing after it is
 * attached.
 */
public final class TetherSystem implements GameSystem, TickPhase {
    /**
     * The key of the tethers of a game.
     */
    public static final @NotNull SystemKey<TetherSystem> KEY = SystemKey.of("smogfront.tethers", TetherSystem.class);

    private static final @NotNull ColumnKey<IntColumn> COOLDOWN = ColumnKey.ofInt("smogfront.tether.cooldown", 0, ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The tethers are not attached.");
        }

        return value;
    }


    private final @NotNull DamageCredit credit;

    private @Nullable ContentDefinition definition;
    private @Nullable TypeTable<UnitType> unitTable;
    private @Nullable TypeTable<WeaponType> weaponTable;

    private @Nullable IntColumn cooldowns;

    /**
     * Creates a {@link TetherSystem} instance. It keeps no state until it is attached.
     */
    public TetherSystem() {
        this.credit = new DamageCredit();

        this.definition  = null;
        this.unitTable   = null;
        this.weaponTable = null;

        this.cooldowns = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the cooldown of the first mount of each unit at the end of the last tick.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, COOLDOWN);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.definition  = game.getContent().getDefinition();
        this.unitTable   = game.getContent().getTable(UnitType.KIND);
        this.weaponTable = game.getContent().getTable(WeaponType.KIND);

        this.cooldowns = game.getPool(Unit.KIND).getColumn(COOLDOWN);
    }


    /**
     * Checks whether the hits of a weapon slow a unit: the weapon has a tether slow and the unit has a type without a tag the weapon spares.
     *
     * @param weapon the weapon
     * @param target the unit hit
     * @return {@code true} if a hit of the weapon slows the unit, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isTethered(@NotNull WeaponType weapon, @NotNull Unit target) {
        UnitType type = target.findType();
        List<UnitTag> spared = requireAttached(this.definition).getDefinition(weapon).get(CaligoProperties.TETHER_IMMUNE);

        if (type == null || requireAttached(this.weaponTable).get(CaligoProperties.TETHER_SLOW, weapon) <= 0) {
            return false;
        }

        for (UnitTag tag : spared != null ? spared : List.<UnitTag>of()) {
            if (requireAttached(this.unitTable).has(UnitProperties.TAGS, type, tag)) {
                return false;
            }
        }

        return true;
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Slows and hurts the target of every unit whose first mount fired in this tick with a weapon that tethers it, and keeps the cooldown of
     * every unit with a tethering weapon for the next tick.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        IntColumn column = requireAttached(this.cooldowns);
        TypeTable<WeaponType> weapons = requireAttached(this.weaponTable);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            WeaponMount mount = unit.isInGame() && !combat.getMounts(unit).isEmpty() ? combat.getMounts(unit).getFirst() : null;

            if (mount == null || weapons.get(CaligoProperties.TETHER_SLOW, mount.getWeapon()) <= 0) {
                continue;
            }

            WeaponType weapon = mount.getWeapon();
            int cooldown = combat.getRemainingCooldown(unit, mount);
            Unit target = cooldown > column.get(unit.getIndex()) ? this.findShotTarget(game, combat, unit) : null;

            column.set(unit.getIndex(), cooldown);

            if (target != null && this.isTethered(weapon, target)) {
                int damage = weapons.get(CaligoProperties.TETHER_DAMAGE, weapon);

                game.getSystem(StatusSystem.KEY).apply(target, SmogfrontStatuses.SLOW, weapons.get(CaligoProperties.TETHER_SLOW, weapon),
                                                       weapons.get(CaligoProperties.TETHER_TIME, weapon), unit.findOwner());

                if (damage > 0) {
                    this.credit.set(unit, unit.findOwner(), weapon);
                    combat.dealDamage(target, damage * FixedPointUtils.ONE, this.credit);
                }
            }
        }
    }

    /**
     * Finds the unit a unit fired at in this tick: its order target or the target it acquires on its own, whichever names it as the attacker
     * of this tick.
     */
    private @Nullable Unit findShotTarget(@NotNull Game game, @NotNull CombatSystem combat, @NotNull Unit unit) {
        ShotRecords shots = game.getSystem(ShotRecords.KEY);
        Unit ordered = game.getSystem(OrderSystem.KEY).findOrderTargetUnit(unit);

        if (ordered != null && shots.findAttacker(ordered, 0) == unit) {
            return ordered;
        }

        Unit acquired = combat.findTarget(unit);

        return acquired != null && shots.findAttacker(acquired, 0) == unit ? acquired : null;
    }
}
