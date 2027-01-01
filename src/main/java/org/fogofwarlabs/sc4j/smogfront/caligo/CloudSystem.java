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
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.lifecycle.DamageCredit;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontStatuses;
import org.fogofwarlabs.sc4j.smogfront.air.AirProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the clouds that abilities put down ({@link CloudEffect}). A cloud is a complete unit of its owner that stays for the duration of the
 * ability and is then taken out of the game as a death, so that its death effect shows. While it stays, the type of the cloud decides what
 * it does:
 * <ul>
 *     <li>it makes smog like any unit with a smog radius;</li>
 *     <li>once a second it takes its gas damage ({@link CaligoProperties#GAS_DAMAGE}) from every enemy ground unit within its gas radius
 *     ({@link CaligoProperties#GAS_RADIUS}) that is no structure, and slows it by its gas slow ({@link CaligoProperties#GAS_SLOW}) for a
 *     little more than a second;</li>
 *     <li>it puts its puff down ({@link CaligoProperties#PUFF}) when it is put down and then every puff interval
 *     ({@link CaligoProperties#PUFF_INTERVAL}): a unit of the puff type that dies at once, so that its death effect shows.</li>
 * </ul>
 * The tick a cloud ends at, its whole duration and the tick of its next puff are columns of the unit pool.
 * <p>
 * Determinism contract: the phase visits the clouds in pool order and the units around a cloud in spatial index order; the system draws no
 * random value and allocates nothing after it is attached.
 */
public final class CloudSystem implements GameSystem, TickPhase {
    /**
     * The key of the clouds of a game.
     */
    public static final @NotNull SystemKey<CloudSystem> KEY = SystemKey.of("smogfront.clouds", CloudSystem.class);

    private static final int NO_TICK = -1;
    private static final int GAS_INTERVAL = 20;
    private static final int GAS_SLOW_TIME = 30;
    private static final int SEARCH_CAPACITY = 64;

    private static final @NotNull ColumnKey<IntColumn> END = ColumnKey.ofInt("smogfront.cloud.end", NO_TICK, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> DURATION = ColumnKey.ofInt("smogfront.cloud.duration", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> NEXT_PUFF = ColumnKey.ofInt("smogfront.cloud.next-puff", NO_TICK, ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The clouds are not attached.");
        }

        return value;
    }


    private final @NotNull UnitList scratchUnits;
    private final @NotNull UnitFilter gasFilter;
    private final @NotNull DamageCredit credit;

    private @Nullable Player gasOwner;

    private @Nullable Game game;

    private @Nullable ContentDefinition definition;
    private @Nullable TypeTable<UnitType> unitTable;

    private @Nullable IntColumn ends;
    private @Nullable IntColumn durations;
    private @Nullable IntColumn nextPuffs;

    /**
     * Creates a {@link CloudSystem} instance. It keeps no state until it is attached.
     */
    public CloudSystem() {
        this.scratchUnits = new UnitList(SEARCH_CAPACITY);
        this.gasFilter    = this::isGassed;
        this.credit       = new DamageCredit();

        this.gasOwner = null;

        this.game = null;

        this.definition = null;
        this.unitTable  = null;

        this.ends      = null;
        this.durations = null;
        this.nextPuffs = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the tick each cloud ends at, its duration and the tick of its next puff.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, END);
        registrar.addColumn(Unit.KIND, DURATION);
        registrar.addColumn(Unit.KIND, NEXT_PUFF);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.game = game;

        this.definition = game.getContent().getDefinition();
        this.unitTable  = game.getContent().getTable(UnitType.KIND);

        this.ends      = game.getPool(Unit.KIND).getColumn(END);
        this.durations = game.getPool(Unit.KIND).getColumn(DURATION);
        this.nextPuffs = game.getPool(Unit.KIND).getColumn(NEXT_PUFF);
    }


    /**
     * Puts a cloud down for a player: a complete unit of the cloud type at the point that stays for the duration, and its first puff.
     *
     * @param owner    the owner of the cloud
     * @param type     the cloud type
     * @param x        the x coordinate of the point
     * @param y        the y coordinate of the point
     * @param duration the ticks the cloud stays
     * @return the cloud, or {@code null} if the unit pool is full
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit putDown(@NotNull Player owner, @NotNull UnitType type, int x, int y, int duration) {
        Game attachedGame = requireAttached(this.game);
        Unit cloud = attachedGame.getUnitLifecycle().spawn(owner, type, x, y);

        if (cloud == null) {
            return null;
        }

        attachedGame.getUnitLifecycle().complete(cloud);
        requireAttached(this.ends).set(cloud.getIndex(), attachedGame.getTick() + Math.max(1, duration));
        requireAttached(this.durations).set(cloud.getIndex(), Math.max(1, duration));
        this.puff(cloud, attachedGame.getTick());

        return cloud;
    }

    /**
     * Checks whether a unit is a cloud this system keeps.
     *
     * @param unit the unit
     * @return {@code true} if the unit is a cloud, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isCloud(@NotNull Unit unit) {
        return requireAttached(this.ends).get(unit.getIndex()) != NO_TICK;
    }

    /**
     * Returns the ticks a cloud stays from the current tick on.
     *
     * @param cloud the cloud
     * @return the ticks, or {@code 0} if the unit is no cloud
     * @throws IllegalStateException if the system is not attached
     */
    public int getRemainingTime(@NotNull Unit cloud) {
        int end = requireAttached(this.ends).get(cloud.getIndex());

        return end != NO_TICK ? Math.max(0, end - requireAttached(this.game).getTick()) : 0;
    }

    /**
     * Returns the ticks a cloud stays in all.
     *
     * @param cloud the cloud
     * @return the ticks, or {@code 0} if the unit is no cloud
     * @throws IllegalStateException if the system is not attached
     */
    public int getDuration(@NotNull Unit cloud) {
        return this.isCloud(cloud) ? requireAttached(this.durations).get(cloud.getIndex()) : 0;
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Ends the clouds whose time is over, lets the gas of the others hurt the units around them once a second and puts their puffs down.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        IntColumn endColumn = requireAttached(this.ends);
        int tick = game.getTick();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            int end = endColumn.get(unit.getIndex());

            if (end == NO_TICK || !unit.isInGame()) {
                continue;
            }

            if (tick >= end) {
                endColumn.set(unit.getIndex(), NO_TICK);
                game.getUnitLifecycle().remove(unit, RemovalCause.DEATH);

                continue;
            }

            if ((end - tick) % GAS_INTERVAL == 0) {
                this.gas(game, unit);
            }

            if (requireAttached(this.nextPuffs).get(unit.getIndex()) == tick) {
                this.puff(unit, tick);
            }
        }
    }

    /**
     * Hurts and slows the enemy ground units within the gas radius of a cloud.
     */
    private void gas(@NotNull Game game, @NotNull Unit cloud) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitType type = cloud.findType();
        Player owner = cloud.findOwner();

        if (type == null || owner == null) {
            return;
        }

        int damage = table.get(CaligoProperties.GAS_DAMAGE, type);
        int slow = table.get(CaligoProperties.GAS_SLOW, type);
        int radius = table.get(CaligoProperties.GAS_RADIUS, type);
        int x = cloud.getPositionX();
        int y = cloud.getPositionY();

        if (radius <= 0 || (damage <= 0 && slow <= 0)) {
            return;
        }

        this.scratchUnits.clear();
        this.gasOwner = owner;
        game.getSystem(SpatialIndex.KEY).findInRectangle(x - radius, y - radius, x + radius, y + radius, this.gasFilter, this.scratchUnits);
        this.gasOwner = null;
        this.credit.set(cloud, owner, null);

        for (int position = 0; position < this.scratchUnits.size(); position++) {
            Unit unit = this.scratchUnits.get(position);
            long horizontal = (long) unit.getPositionX() - x;
            long vertical = (long) unit.getPositionY() - y;

            if (horizontal * horizontal + vertical * vertical > (long) radius * radius || !unit.isInGame()) {
                continue;
            }

            if (slow > 0) {
                game.getSystem(StatusSystem.KEY).apply(unit, SmogfrontStatuses.SLOW, slow, GAS_SLOW_TIME, owner);
            }

            if (damage > 0) {
                game.getSystem(CombatSystem.KEY).dealDamage(unit, damage * FixedPointUtils.ONE, this.credit);
            }
        }

        this.scratchUnits.clear();
    }

    /**
     * Checks whether the gas of a cloud of the player whose gas is searched takes effect on a unit: a complete ground unit of an enemy that
     * is no structure and has hit points.
     */
    private boolean isGassed(@NotNull Unit unit) {
        Game attachedGame = requireAttached(this.game);
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        Player owner = this.gasOwner;
        UnitType type = unit.findType();
        Player unitOwner = unit.findOwner();

        return owner != null && type != null && unitOwner != null && unit.isInGame() && unit.isComplete() &&
               attachedGame.getRelations().isEnemy(owner, unitOwner) &&
               !table.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE) && !AirProperties.isAirborne(table, type) &&
               attachedGame.getSystem(CombatSystem.KEY).getHitPoints(unit) > 0;
    }

    /**
     * Puts the puff of a cloud down, a unit that dies at once, and keeps the tick of the next puff.
     */
    private void puff(@NotNull Unit cloud, int tick) {
        Game attachedGame = requireAttached(this.game);
        UnitType type = cloud.findType();
        Player owner = cloud.findOwner();
        UnitType puffType = type != null ? requireAttached(this.definition).getDefinition(type).get(CaligoProperties.PUFF) : null;

        if (type == null || owner == null || puffType == null) {
            return;
        }

        int interval = requireAttached(this.unitTable).get(CaligoProperties.PUFF_INTERVAL, type);
        Unit puff = attachedGame.getUnitLifecycle().spawn(owner, puffType, cloud.getPositionX(), cloud.getPositionY());

        if (puff != null) {
            attachedGame.getUnitLifecycle().complete(puff);
            attachedGame.getUnitLifecycle().remove(puff, RemovalCause.DEATH);
        }

        requireAttached(this.nextPuffs).set(cloud.getIndex(), interval > 0 ? tick + interval : NO_TICK);
    }
}
