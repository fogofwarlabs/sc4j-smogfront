package org.fogofwarlabs.sc4j.smogfront.combat;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.combat.WeaponFiredEvent;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityRefColumn;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Records the shots of a game ({@link WeaponFiredEvent}): for every unit that fires, the number of shots of its running engagement and the
 * tick until which the engagement lasts, and for every unit fired at, the unit that fired at it last and the tick of that shot.
 * <p>
 * An engagement lasts from a shot until {@value #AIM_HOLD_TICKS} ticks after the weapon is ready again; a shot within that time counts on,
 * a later shot starts a new engagement.
 * <p>
 * The records are kept in columns of the unit pool, part of the pool's hash and snapshot.
 * <p>
 * Determinism contract: the system draws no random value and allocates nothing after it is attached.
 */
public final class ShotRecords implements GameSystem {
    /**
     * The key of the shot records of a game.
     */
    public static final @NotNull SystemKey<ShotRecords> KEY = SystemKey.of("smogfront.shot-records", ShotRecords.class);

    /**
     * The ticks a unit keeps aiming after its weapon is ready again and it fired no further shot.
     */
    public static final int AIM_HOLD_TICKS = 12;

    private static final int NEVER = -1000000;

    private static final @NotNull ColumnKey<EntityRefColumn<Unit>> ATTACKER = EntityRefColumn.key("smogfront.combat.attacker", Unit.KIND,
                                                                                                  ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> ATTACKED_TICK = ColumnKey.ofInt("smogfront.combat.attacked-tick", NEVER,
                                                                                       ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> SHOT_COUNT = ColumnKey.ofInt("smogfront.combat.shot-count", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> ENGAGED_UNTIL = ColumnKey.ofInt("smogfront.combat.engaged-until", NEVER,
                                                                                       ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The shot records are not attached.");
        }

        return value;
    }


    private @Nullable Game game;

    private @Nullable EntityRefColumn<Unit> attackers;
    private @Nullable IntColumn attackedTicks;
    private @Nullable IntColumn shotCounts;
    private @Nullable IntColumn engagedUntil;

    /**
     * Creates a {@link ShotRecords} instance.
     */
    public ShotRecords() {
        this.game = null;

        this.attackers     = null;
        this.attackedTicks = null;
        this.shotCounts    = null;
        this.engagedUntil  = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the records of the shots.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, ATTACKER);
        registrar.addColumn(Unit.KIND, ATTACKED_TICK);
        registrar.addColumn(Unit.KIND, SHOT_COUNT);
        registrar.addColumn(Unit.KIND, ENGAGED_UNTIL);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Listens to {@link WeaponFiredEvent}.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        this.game = game;

        this.attackers     = pool.getColumn(ATTACKER);
        this.attackedTicks = pool.getColumn(ATTACKED_TICK);
        this.shotCounts    = pool.getColumn(SHOT_COUNT);
        this.engagedUntil  = pool.getColumn(ENGAGED_UNTIL);

        game.getEvents().addListener(WeaponFiredEvent.TYPE, this::onWeaponFired);
    }


    /**
     * Finds the unit that fired at a unit last, if that shot is not older than a number of ticks and the attacker is still on the map.
     *
     * @param unit   the unit fired at
     * @param within the most ticks since the shot
     * @return the attacker, or {@code null} if no such shot was fired at the unit
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findAttacker(@NotNull Unit unit, int within) {
        int index = unit.getIndex();

        if (requireAttached(this.game).getTick() - requireAttached(this.attackedTicks).get(index) > within) {
            return null;
        }

        Unit attacker = requireAttached(this.attackers).get(index);

        return attacker != null && attacker.isInWorld() ? attacker : null;
    }

    /**
     * Finds the unit that fired at a unit last, as {@link #findAttacker} does, if its owner is an enemy of the unit's owner.
     *
     * @param unit   the unit fired at
     * @param within the most ticks since the shot
     * @return the attacker, or {@code null} if no enemy fired such a shot at the unit
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findEnemyAttacker(@NotNull Unit unit, int within) {
        Unit attacker = this.findAttacker(unit, within);
        Player owner = unit.findOwner();
        Player attackerOwner = attacker != null ? attacker.findOwner() : null;

        return owner != null && attackerOwner != null && requireAttached(this.game).getRelations().isEnemy(owner, attackerOwner) ? attacker : null;
    }

    /**
     * Forgets the unit that fired at a unit last.
     *
     * @param unit the unit fired at
     * @throws IllegalStateException if the system is not attached
     */
    public void forgetAttacker(@NotNull Unit unit) {
        requireAttached(this.attackers).set(unit.getIndex(), null);
        requireAttached(this.attackedTicks).set(unit.getIndex(), NEVER);
    }

    /**
     * Checks whether the engagement of a unit lasts: it fired a shot and the time of the engagement is not over.
     *
     * @param unit the unit
     * @return {@code true} if the engagement lasts, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isEngaged(@NotNull Unit unit) {
        return requireAttached(this.game).getTick() <= requireAttached(this.engagedUntil).get(unit.getIndex());
    }

    /**
     * Returns the number of shots a unit fired in its last engagement.
     *
     * @param unit the unit
     * @return the number of shots, {@code 0} for a unit that never fired
     * @throws IllegalStateException if the system is not attached
     */
    public int getShotCount(@NotNull Unit unit) {
        return requireAttached(this.shotCounts).get(unit.getIndex());
    }

    /**
     * Counts a shot for the engagement of the unit that fired and names the unit as the last attacker of the target.
     */
    private void onWeaponFired(@NotNull WeaponFiredEvent event) {
        Game attachedGame = requireAttached(this.game);
        IntColumn counts = requireAttached(this.shotCounts);
        IntColumn until = requireAttached(this.engagedUntil);
        Unit unit = event.getAttackerUnit();
        Unit targetUnit = event.getTargetUnit();
        int tick = attachedGame.getTick();
        int index = unit.getIndex();
        int cooldown = attachedGame.getSystem(CombatSystem.KEY).getRemainingCooldown(unit, event.getMount());

        counts.set(index, tick <= until.get(index) ? counts.get(index) + 1 : 1);
        until.set(index, tick + Math.max(0, cooldown) + AIM_HOLD_TICKS);

        requireAttached(this.attackers).set(targetUnit.getIndex(), unit);
        requireAttached(this.attackedTicks).set(targetUnit.getIndex(), tick);
    }
}
