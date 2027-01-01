package org.fogofwarlabs.sc4j.smogfront.work;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitLifecycle;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.smogfront.content.WorkProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Leaves the wrecks of the destroyed units of a game. A unit type names the unit type of its wreck ({@link WorkProperties#WRECK}) and the
 * share of its alloy cost the wreck holds ({@link WorkProperties#WRECK_SHARE}).
 * <p>
 * In its tick phase the system puts a wreck where a dying unit of such a type lies, in the tick the dying of the unit ends: a unit of the
 * first neutral player, or of the owner of the dying unit in a game without one, with the heading of the dying unit, that holds the share
 * as alloy ({@link HarvestSystem#setResources}). The harvest system removes a wreck that is gathered empty. A wreck under a structure is
 * removed; the system looks for one every {@value #COVER_CHECK_TICKS} ticks.
 * <p>
 * A wreck rusts away {@value #RUST_TICKS} ticks after it was left: the system removes it then. The ticks in which a worker gathers from
 * it or carries its alloy to a drop-off do not count.
 * <p>
 * The system keeps the alloy each wreck held when it was left, the ticks it has lain and the unit type that left it in columns of the unit
 * pool.
 * <p>
 * Determinism contract: the system draws no random value, visits units in pool order and allocates nothing after it is attached.
 */
public final class WreckSystem implements GameSystem, TickPhase {
    /**
     * The key of the wreck system of a game.
     */
    public static final @NotNull SystemKey<WreckSystem> KEY = SystemKey.of("smogfront.wrecks", WreckSystem.class);

    /**
     * The ticks between two looks for a structure over a wreck.
     */
    public static final int COVER_CHECK_TICKS = 20;
    /**
     * The ticks a wreck lies before it rusts away, without the ticks in which it is salvaged.
     */
    public static final int RUST_TICKS = 2400;

    private static final @NotNull ColumnKey<IntColumn> FULL_AMOUNT = ColumnKey.ofInt("smogfront.wreck.full-amount", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> AGE = ColumnKey.ofInt("smogfront.wreck.age", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> SOURCE = ColumnKey.ofInt("smogfront.wreck.source", TypeRegistry.NO_INDEX,
                                                                                ColumnReset.ON_ALLOCATE);

    private static final int PERCENT = 100;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The wreck system is not attached.");
        }

        return value;
    }


    private final @NotNull UnitTag wreckTag;
    private final @NotNull ResourceKind alloy;
    private final @NotNull OrderType gatherOrder;
    private final @NotNull OrderType returnOrder;

    private final @NotNull UnitList scratchUnits;
    private final @NotNull UnitFilter coverFilter;

    private @Nullable TypeTable<UnitType> unitTable;
    private @Nullable TypeRegistry<UnitType> unitTypes;
    private @Nullable Player neutral;

    private @Nullable IntColumn fullAmounts;
    private @Nullable IntColumn ages;
    private @Nullable IntColumn sources;

    private boolean @NotNull [] salvaged;
    private boolean covered;

    /**
     * Creates a {@link WreckSystem} instance.
     *
     * @param wreckTag    the unit tag of the wrecks
     * @param alloy       the resource kind the wrecks hold
     * @param gatherOrder the order of a worker that gathers
     * @param returnOrder the order of a worker that carries resources to a drop-off
     */
    public WreckSystem(@NotNull UnitTag wreckTag, @NotNull ResourceKind alloy, @NotNull OrderType gatherOrder, @NotNull OrderType returnOrder) {
        this.wreckTag    = wreckTag;
        this.alloy       = alloy;
        this.gatherOrder = gatherOrder;
        this.returnOrder = returnOrder;

        this.scratchUnits = new UnitList(1);
        this.coverFilter  = this::recordCover;

        this.unitTable = null;
        this.unitTypes = null;
        this.neutral   = null;

        this.fullAmounts = null;
        this.ages        = null;
        this.sources     = null;

        this.salvaged = new boolean[0];
        this.covered  = false;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the alloy each wreck held when it was left, the ticks it has lain and the unit type that left it.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, FULL_AMOUNT);
        registrar.addColumn(Unit.KIND, AGE);
        registrar.addColumn(Unit.KIND, SOURCE);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Finds the first neutral player of the game.
     *
     * @param game the game
     * @throws IllegalArgumentException if a unit type that leaves a wreck has no dying time
     */
    @Override
    public void attach(@NotNull Game game) {
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        TypeRegistry<UnitType> types = game.getContentDefinition().getTypes(UnitType.KIND);

        for (int index = 0; index < types.getCount(); index++) {
            UnitType type = types.get(index);

            if (table.get(WorkProperties.WRECK, type) != null && table.get(UnitProperties.DYING_TIME, type) <= 0) {
                throw Exceptions.newIllegalArgumentException("The unit type {0} leaves a wreck and has no dying time.", type);
            }
        }

        this.unitTable = table;
        this.unitTypes = types;
        this.neutral   = null;

        this.fullAmounts = game.getPool(Unit.KIND).getColumn(FULL_AMOUNT);
        this.ages        = game.getPool(Unit.KIND).getColumn(AGE);
        this.sources     = game.getPool(Unit.KIND).getColumn(SOURCE);

        this.salvaged = new boolean[game.getPool(Unit.KIND).getCapacity() + 1];

        for (Player player : game.getPlayers()) {
            PlayerSlot slot = game.findSlot(player);

            if (slot != null && slot.getControllerKind() == ControllerKind.NEUTRAL && this.neutral == null) {
                this.neutral = player;
            }
        }
    }


    /**
     * Checks whether a unit is a wreck.
     *
     * @param unit the unit
     * @return {@code true} if the type of the unit has the tag of the wrecks, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isWreck(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null && this.isWreck(type);
    }

    /**
     * Checks whether a unit type is that of a wreck.
     *
     * @param type the unit type
     * @return {@code true} if the type has the tag of the wrecks, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isWreck(@NotNull UnitType type) {
        return requireAttached(this.unitTable).has(UnitProperties.TAGS, type, this.wreckTag);
    }

    /**
     * Returns the alloy a wreck held when it was left.
     *
     * @param wreck the wreck
     * @return the alloy, {@code 0} for a unit that is no wreck of the system
     * @throws IllegalStateException if the system is not attached
     */
    public int getFullAmount(@NotNull Unit wreck) {
        return requireAttached(this.fullAmounts).get(wreck.getIndex());
    }

    /**
     * Finds the unit type a wreck was left by.
     *
     * @param wreck the wreck
     * @return the unit type of the destroyed unit, or {@code null} for a unit that is no wreck of the system
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable UnitType findSourceType(@NotNull Unit wreck) {
        return requireAttached(this.unitTypes).resolve(requireAttached(this.sources).get(wreck.getIndex()));
    }

    /**
     * Returns the time until a wreck rusts away.
     *
     * @param wreck the wreck
     * @return the ticks the wreck still lies while nobody salvages it, {@value #RUST_TICKS} for a unit that is no wreck
     * @throws IllegalStateException if the system is not attached
     */
    public int getRemainingTime(@NotNull Unit wreck) {
        return RUST_TICKS - requireAttached(this.ages).get(wreck.getIndex());
    }

    /**
     * Returns the alloy the wreck of a unit of a type holds.
     *
     * @param type the unit type
     * @return the share of the alloy cost of the type its wreck holds, {@code 0} for a unit type that leaves no wreck
     * @throws IllegalStateException if the system is not attached
     */
    public int getWreckAmount(@NotNull UnitType type) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);

        if (table.get(WorkProperties.WRECK, type) == null) {
            return 0;
        }

        return table.get(UnitProperties.COST, type, this.alloy) * table.get(WorkProperties.WRECK_SHARE, type) / PERCENT;
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Leaves the wreck of every dying unit whose dying ends in this tick, ages every wreck that nobody salvages and removes the wrecks that
     * rusted away or that a structure stands over.
     *
     * @param game the game
     */
    @Override
    public void run(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        IntColumn wreckAges = requireAttached(this.ages);
        int gameTime = game.getClock().getGameTime();
        int tick = game.getTick();

        Unit dying = pool.findFirstRetired();

        while (dying != null) {
            Unit next = pool.findNextRetired(dying);

            if (dying.getReleaseTime() != UnitLifecycle.NO_RELEASE_TIME && dying.getReleaseTime() <= gameTime) {
                this.leaveWreck(game, dying);
            }

            dying = next;
        }

        this.noteSalvaged(game);

        Unit unit = pool.findFirstUsed();

        while (unit != null) {
            Unit next = pool.findNextUsed(unit);

            if (unit.isInGame() && this.isWreck(unit)) {
                int age = this.salvaged[unit.getIndex()] ? wreckAges.get(unit.getIndex()) : wreckAges.get(unit.getIndex()) + 1;

                wreckAges.set(unit.getIndex(), age);

                if (age >= RUST_TICKS || (tick + unit.getIndex()) % COVER_CHECK_TICKS == 0 && this.isCovered(game, unit)) {
                    game.getUnitLifecycle().remove(unit, RemovalCause.REMOVED);
                }
            }

            unit = next;
        }
    }

    /**
     * Notes the wrecks a worker salvages in this tick: those a worker with the gather or the return order gathers from.
     */
    private void noteSalvaged(@NotNull Game attachedGame) {
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);
        OrderSystem orders = attachedGame.getSystem(OrderSystem.KEY);
        HarvestSystem harvest = attachedGame.getSystem(HarvestSystem.KEY);

        Arrays.fill(this.salvaged, false);

        for (Unit worker = pool.findFirstUsed(); worker != null; worker = pool.findNextUsed(worker)) {
            OrderType order = worker.isInGame() ? orders.findOrderType(worker) : null;
            Unit target = order == this.gatherOrder || order == this.returnOrder ? harvest.findGatherTarget(worker) : null;

            if (target != null) {
                this.salvaged[target.getIndex()] = true;
            }
        }
    }

    /**
     * Puts the wreck of a dying unit where the unit lies, if its type leaves one that holds alloy.
     */
    private void leaveWreck(@NotNull Game attachedGame, @NotNull Unit dying) {
        UnitType type = dying.findType();
        UnitType wreckType = type != null ? requireAttached(this.unitTable).get(WorkProperties.WRECK, type) : null;
        int amount = type != null ? this.getWreckAmount(type) : 0;
        Player owner = this.neutral != null ? this.neutral : dying.findOwner();

        if (wreckType == null || amount <= 0 || owner == null) {
            return;
        }

        UnitLifecycle lifecycle = attachedGame.getUnitLifecycle();
        Unit wreck = lifecycle.spawn(owner, wreckType, dying.getPositionX(), dying.getPositionY());

        if (wreck == null) {
            return;
        }

        MotionState motion = attachedGame.getSystem(MovementSystem.KEY).requireMotionState();

        motion.setHeading(wreck, motion.getHeading(dying));
        lifecycle.complete(wreck);

        attachedGame.getSystem(HarvestSystem.KEY).setResources(wreck, this.alloy, amount);
        requireAttached(this.fullAmounts).set(wreck.getIndex(), amount);
        requireAttached(this.sources).set(wreck.getIndex(), requireAttached(this.unitTypes).requireIndex(type));
    }

    /**
     * Checks whether a structure stands over the position of a wreck.
     */
    private boolean isCovered(@NotNull Game attachedGame, @NotNull Unit wreck) {
        int x = wreck.getPositionX();
        int y = wreck.getPositionY();

        this.covered = false;
        attachedGame.getSystem(SpatialIndex.KEY).findInRectangle(x, y, x, y, this.coverFilter, this.scratchUnits);

        return this.covered;
    }

    /**
     * Records a structure with hit points found over the checked wreck; accepts no unit, so that the search collects nothing.
     */
    private boolean recordCover(@NotNull Unit unit) {
        UnitType type = unit.findType();
        TypeTable<UnitType> table = requireAttached(this.unitTable);

        if (type != null && unit.isInGame() && table.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE) &&
            table.get(UnitProperties.HIT_POINTS, type) > 0) {
            this.covered = true;
        }

        return false;
    }
}
