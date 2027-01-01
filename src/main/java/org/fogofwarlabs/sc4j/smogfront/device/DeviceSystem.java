package org.fogofwarlabs.sc4j.smogfront.device;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.value.CollisionShape;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityRefColumn;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitRemovedEvent;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitSpawnedEvent;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitTypeChangedEvent;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontPlacementRules;
import org.fogofwarlabs.sc4j.smogfront.work.WorkPlaces;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps the devices of the map and the units that hold them. A device is a unit of the map, such as a vent or a stack; a unit of a player
 * holds it by standing on it ({@link DeviceProperties#SITE}) or by capturing it from beside it ({@link DeviceProperties#CAPTURE}), and one
 * device has one holder at most.
 * <ul>
 *     <li>A building that stands on a device takes the free device under its center when it is placed and holds it until it is removed.</li>
 *     <li>A unit that captures takes the nearest free device within its reach when it becomes the capturing unit type, which the
 *     placement rules allow only there ({@link SmogfrontPlacementRules}), and holds it until it becomes another unit type or is removed.</li>
 *     <li>A complete holder that does not transform earns its owner the income of its type ({@link DeviceProperties#INCOME}) once per
 *     second while its device is not stopped.</li>
 *     <li>A device that can be stopped ({@link DeviceProperties#STOPPED}) becomes its stopped unit type when a worker has worked at it for the
 *     shutdown time of the worker's type ({@link #work}); a worker does not shut down a device an enemy captured, and the work of a worker
 *     that leaves the shutdown order is lost. A stopped device becomes its running unit type
 *     ({@link DeviceProperties#RUNNING}) again once a holder with a restart time has held it for that time.</li>
 *     <li>An ability may stop a device at once and keep it from starting again for a time ({@link #stopFor}), and may let a unit hold a free
 *     device for a time wherever the unit goes ({@link #seize}).</li>
 * </ul>
 * The system keeps its state in columns of the unit pool: the holder of each device, the device of each holder, the time a worker has worked,
 * the time until a stopped device starts again and the time since a holder's last income.
 * <p>
 * Determinism contract: the phase visits the units in pool order; the system draws no random value and allocates nothing after it is
 * attached, except the refusal of a device tag when it is first named.
 */
public final class DeviceSystem implements GameSystem, TickPhase {
    /**
     * The key of the device system of a game.
     */
    public static final @NotNull SystemKey<DeviceSystem> KEY = SystemKey.of("smogfront.devices", DeviceSystem.class);

    /**
     * The start of the name of the refusal of a unit that needs a free device of a unit tag; the name of the tag follows.
     */
    public static final @NotNull String NEEDS_PREFIX = "smogfront:needs-";
    /**
     * The refusal of a worker that is to shut down a device an enemy captured.
     */
    public static final @NotNull ActionVerdict HELD_BY_ENEMY = ActionVerdict.ofSiteRefusal("smogfront:held-by-enemy");

    /**
     * The largest distance in world units between the edges of a worker and a device at which the worker works at the device.
     */
    public static final int WORK_REACH = WorkPlaces.REACH;

    private static final @NotNull ColumnKey<EntityRefColumn<Unit>> HOLDER = EntityRefColumn.key("smogfront.device.holder", Unit.KIND,
                                                                                                ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<EntityRefColumn<Unit>> DEVICE = EntityRefColumn.key("smogfront.device.device", Unit.KIND,
                                                                                                ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> WORK_TIME = ColumnKey.ofInt("smogfront.device.work-time", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> RESTART_TIME = ColumnKey.ofInt("smogfront.device.restart-time", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> INCOME_TIME = ColumnKey.ofInt("smogfront.device.income-time", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> BLOCK_TIME = ColumnKey.ofInt("smogfront.device.block-time", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> SEIZE_TIME = ColumnKey.ofInt("smogfront.device.seize-time", 0, ColumnReset.ON_ALLOCATE);

    private static final int HALF = 2;

    private static final @NotNull Map<@NotNull String, @NotNull ActionVerdict> NEEDS_REFUSALS = new ConcurrentHashMap<>();

    /**
     * Returns the refusal of a unit that needs a free device of a unit tag: one verdict per tag name, named {@link #NEEDS_PREFIX} and the name
     * of the tag.
     *
     * @param tag the unit tag of the devices
     * @return the refusal
     */
    public static @NotNull ActionVerdict getNeedsRefusal(@NotNull UnitTag tag) {
        return NEEDS_REFUSALS.computeIfAbsent(tag.getId().getName(), name -> ActionVerdict.ofSiteRefusal(NEEDS_PREFIX + name));
    }

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The device system is not attached.");
        }

        return value;
    }


    private final int incomeInterval;
    private final @NotNull OrderType shutdownOrder;

    private final @NotNull UnitList scratchUnits;
    private final @NotNull UnitFilter siteFilter;
    private final @NotNull UnitFilter captureFilter;

    private @Nullable Game game;

    private @Nullable TypeTable<UnitType> unitTable;
    private @Nullable List<@NotNull ResourceKind> resourceKinds;

    private @Nullable EntityRefColumn<Unit> holders;
    private @Nullable EntityRefColumn<Unit> devices;
    private @Nullable IntColumn workTimes;
    private @Nullable IntColumn restartTimes;
    private @Nullable IntColumn incomeTimes;
    private @Nullable IntColumn blockTimes;
    private @Nullable IntColumn seizeTimes;

    private @Nullable UnitTag searchedTag;
    private @Nullable Unit searchingUnit;
    private int searchLeft;
    private int searchTop;
    private int searchRight;
    private int searchBottom;
    private @Nullable Unit foundDevice;
    private long foundDistance;

    /**
     * Creates a {@link DeviceSystem} instance. It keeps nothing until it is attached.
     *
     * @param incomeInterval the ticks of one second, the time between two incomes of a holder
     * @param shutdownOrder  the order type of a worker that shuts a device down
     * @throws IllegalArgumentException if the interval is not positive
     */
    public DeviceSystem(int incomeInterval, @NotNull OrderType shutdownOrder) {
        if (incomeInterval <= 0) {
            throw Exceptions.newIllegalArgumentException("The income interval {0} is not positive.", incomeInterval);
        }

        this.incomeInterval = incomeInterval;
        this.shutdownOrder  = shutdownOrder;

        this.scratchUnits  = new UnitList(1);
        this.siteFilter    = this::recordSite;
        this.captureFilter = this::recordCaptured;

        this.game = null;

        this.unitTable     = null;
        this.resourceKinds = null;

        this.holders      = null;
        this.devices      = null;
        this.workTimes    = null;
        this.restartTimes = null;
        this.incomeTimes  = null;
        this.blockTimes   = null;
        this.seizeTimes   = null;

        this.searchedTag   = null;
        this.searchingUnit = null;
        this.searchLeft    = 0;
        this.searchTop     = 0;
        this.searchRight   = 0;
        this.searchBottom  = 0;
        this.foundDevice   = null;
        this.foundDistance = 0;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the holder of each device, the device of each holder, the work time of each worker, the restart time of each device, the
     * income time of each holder, the time a stopped device may not start again and the time a seizing unit still holds its device.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, HOLDER);
        registrar.addColumn(Unit.KIND, DEVICE);
        registrar.addColumn(Unit.KIND, WORK_TIME);
        registrar.addColumn(Unit.KIND, RESTART_TIME);
        registrar.addColumn(Unit.KIND, INCOME_TIME);
        registrar.addColumn(Unit.KIND, BLOCK_TIME);
        registrar.addColumn(Unit.KIND, SEIZE_TIME);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Reads its columns and listens to the spawned units, the changed unit types and the removed units.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        this.game = game;

        this.unitTable     = game.getContent().getTable(UnitType.KIND);
        this.resourceKinds = game.getContent().getDefinition().getTypes(ResourceKind.KIND).getTypes();

        this.holders      = pool.getColumn(HOLDER);
        this.devices      = pool.getColumn(DEVICE);
        this.workTimes    = pool.getColumn(WORK_TIME);
        this.restartTimes = pool.getColumn(RESTART_TIME);
        this.incomeTimes  = pool.getColumn(INCOME_TIME);
        this.blockTimes   = pool.getColumn(BLOCK_TIME);
        this.seizeTimes   = pool.getColumn(SEIZE_TIME);

        game.getEvents().addListener(UnitSpawnedEvent.TYPE, this::onUnitSpawned);
        game.getEvents().addListener(UnitTypeChangedEvent.TYPE, this::onUnitTypeChanged);
        game.getEvents().addListener(UnitRemovedEvent.TYPE, this::onUnitRemoved);
    }


    /**
     * @return the order type of a worker that shuts a device down
     */
    public @NotNull OrderType getShutdownOrder() {
        return this.shutdownOrder;
    }

    /**
     * Finds the unit that holds a device.
     *
     * @param device the device
     * @return the holder, or {@code null} for a free device and for a unit that is no device
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findHolder(@NotNull Unit device) {
        return requireAttached(this.holders).get(device.getIndex());
    }

    /**
     * Finds the device a unit holds.
     *
     * @param holder the unit
     * @return the device, or {@code null} for a unit that holds none
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findDevice(@NotNull Unit holder) {
        return requireAttached(this.devices).get(holder.getIndex());
    }

    /**
     * Checks whether a complete building stands on a device.
     *
     * @param device the device
     * @return {@code true} if the holder of the device is complete and stands on it, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isCapped(@NotNull Unit device) {
        Unit holder = this.findHolder(device);
        UnitType holderType = holder != null ? holder.findType() : null;

        return holder != null && holderType != null && holder.isComplete() &&
               requireAttached(this.unitTable).get(DeviceProperties.SITE, holderType) != null;
    }

    /**
     * Checks whether a complete building that stands on a device ({@link #isCapped}) keeps it from making smog ({@link DeviceProperties#SEALS}).
     *
     * @param device the device
     * @return {@code true} if a complete building stands on the device and its type seals the device, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isSealed(@NotNull Unit device) {
        Unit holder = this.findHolder(device);
        UnitType holderType = holder != null ? holder.findType() : null;

        return holderType != null && this.isCapped(device) && requireAttached(this.unitTable).get(DeviceProperties.SEALS, holderType);
    }

    /**
     * Checks whether a unit is a stopped device.
     *
     * @param device the unit
     * @return {@code true} if the type of the unit names the unit type it becomes when it is started again, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isStopped(@NotNull Unit device) {
        UnitType type = device.findType();

        return type != null && requireAttached(this.unitTable).get(DeviceProperties.RUNNING, type) != null;
    }

    /**
     * Checks whether a unit is a running device that can be stopped.
     *
     * @param device the unit
     * @return {@code true} if the type of the unit names the unit type it becomes when it is stopped, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean canStop(@NotNull Unit device) {
        UnitType type = device.findType();

        return type != null && requireAttached(this.unitTable).get(DeviceProperties.STOPPED, type) != null;
    }

    /**
     * Returns the time until a stopped device starts again.
     *
     * @param device the device
     * @return the ticks until the device starts again, {@code 0} for a device that no holder starts
     * @throws IllegalStateException if the system is not attached
     */
    public int getRestartTime(@NotNull Unit device) {
        return requireAttached(this.restartTimes).get(device.getIndex());
    }

    /**
     * Returns what a holder earns its owner per second in its current state.
     *
     * @param holder the unit
     * @param kind   the resource kind
     * @return the amount per second, {@code 0} for a unit that earns nothing of the kind
     * @throws IllegalStateException if the system is not attached
     */
    public int getIncome(@NotNull Unit holder, @NotNull ResourceKind kind) {
        UnitType type = holder.findType();
        Unit device = this.findDevice(holder);

        if (type == null || device == null || !this.isEarning(holder, device)) {
            return 0;
        }

        return requireAttached(this.unitTable).get(DeviceProperties.INCOME, type, kind);
    }

    /**
     * Finds the free device a building of a type would stand on at a site.
     *
     * @param type the building type
     * @param x    the x coordinate of the site's center
     * @param y    the y coordinate of the site's center
     * @return the free device of the type's site tag at the site's center, or {@code null} if there is none or the type stands on the ground
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findSite(@NotNull UnitType type, int x, int y) {
        UnitTag tag = requireAttached(this.unitTable).get(DeviceProperties.SITE, type);

        return tag != null ? this.findFreeDevice(tag, null, x, y, x, y, this.siteFilter) : null;
    }

    /**
     * Finds the free device a unit would capture if it became a unit type at a position: the nearest device of the type's capture tag within
     * the type's reach of the collision box of the type around the position, the device of the lower pool index among equally near ones.
     *
     * @param unit the unit, whose own device counts as free
     * @param type the capturing unit type
     * @param x    the x coordinate of the position
     * @param y    the y coordinate of the position
     * @return the device, or {@code null} if there is none or the type captures nothing
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findCaptured(@NotNull Unit unit, @NotNull UnitType type, int x, int y) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitTag tag = table.get(DeviceProperties.CAPTURE, type);

        if (tag == null) {
            return null;
        }

        CollisionShape shape = table.get(UnitProperties.COLLISION, type);
        int reach = table.get(DeviceProperties.CAPTURE_REACH, type);

        return this.findFreeDevice(tag, unit, x - shape.getLeft() - reach, y - shape.getUp() - reach,
                                   x + shape.getRight() + reach, y + shape.getDown() + reach, this.captureFilter);
    }

    /**
     * Checks whether a worker may shut a device down. The refusal is {@link ActionVerdict#UNSUPPORTED} if the type of the worker shuts nothing
     * down, {@link ActionVerdict#INVALID_TARGET} if the unit is no device that can be stopped, and {@link #HELD_BY_ENEMY} while an enemy of the
     * worker's owner captured the device.
     *
     * @param worker the worker
     * @param device the device
     * @return {@link ActionVerdict#ALLOWED} if the worker may shut the device down, else why not
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull ActionVerdict checkShutdown(@NotNull Unit worker, @NotNull Unit device) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitType workerType = worker.findType();
        UnitType deviceType = device.findType();

        if (workerType == null || table.get(DeviceProperties.SHUTDOWN_TIME, workerType) <= 0) {
            return ActionVerdict.UNSUPPORTED;
        }

        if (deviceType == null || table.get(DeviceProperties.STOPPED, deviceType) == null) {
            return ActionVerdict.INVALID_TARGET;
        }

        Unit holder = this.findHolder(device);
        UnitType holderType = holder != null ? holder.findType() : null;
        Player owner = worker.findOwner();
        Player holderOwner = holder != null ? holder.findOwner() : null;

        if (holderType != null && owner != null && holderOwner != null && table.get(DeviceProperties.CAPTURE, holderType) != null &&
            requireAttached(this.game).getRelations().isEnemy(owner, holderOwner)) {
            return HELD_BY_ENEMY;
        }

        return ActionVerdict.ALLOWED;
    }

    /**
     * Checks whether a worker stands within the work reach of a device ({@link #WORK_REACH}).
     *
     * @param worker the worker
     * @param device the device
     * @return {@code true} if the gap between the bounds of the two is at most the work reach, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isInReach(@NotNull Unit worker, @NotNull Unit device) {
        UnitBounds bounds = requireAttached(this.game).getUnitBounds();

        return bounds.isPlaced(worker) && bounds.isPlaced(device) && bounds.getGap(worker, device) <= WORK_REACH;
    }

    /**
     * Returns the time a worker has worked at a device.
     *
     * @param worker the worker
     * @return the ticks the worker has worked since it started, {@code 0} for a unit that does not work at a device
     * @throws IllegalStateException if the system is not attached
     */
    public int getWorkTime(@NotNull Unit worker) {
        return requireAttached(this.workTimes).get(worker.getIndex());
    }

    /**
     * Returns the time a unit of a type works at a device to shut it down.
     *
     * @param type the unit type
     * @return the ticks, {@code 0} for a unit type that shuts nothing down
     * @throws IllegalStateException if the system is not attached
     */
    public int getShutdownTime(@NotNull UnitType type) {
        return requireAttached(this.unitTable).get(DeviceProperties.SHUTDOWN_TIME, type);
    }

    /**
     * Lets a worker work at a device for one tick; once it has worked for the shutdown time of its type, the device becomes its stopped unit
     * type and the work time of the worker is cleared. A worker that may not shut the device down ({@link #checkShutdown}) does not work.
     *
     * @param worker the worker
     * @param device the device
     * @return {@code true} if the device was shut down, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean work(@NotNull Unit worker, @NotNull Unit device) {
        UnitType workerType = worker.findType();
        UnitType deviceType = device.findType();

        if (workerType == null || deviceType == null || !this.checkShutdown(worker, device).isAllowed()) {
            return false;
        }

        TypeTable<UnitType> table = requireAttached(this.unitTable);
        IntColumn times = requireAttached(this.workTimes);
        int time = times.get(worker.getIndex()) + 1;

        if (time < table.get(DeviceProperties.SHUTDOWN_TIME, workerType)) {
            times.set(worker.getIndex(), time);

            return false;
        }

        times.set(worker.getIndex(), 0);
        requireAttached(this.restartTimes).set(device.getIndex(), 0);
        requireAttached(this.game).getUnitLifecycle().setType(device, table.get(DeviceProperties.STOPPED, deviceType));

        return true;
    }

    /**
     * Stops a running device at once and keeps it from starting again for a time; a stopped device keeps the longer of its time and the
     * new one. A device that is held keeps its holder.
     *
     * @param device the device
     * @param ticks  the time the device may not start again
     * @return {@code true} if the device was stopped or its time was set, {@code false} for a unit that is no device that can be stopped
     * @throws IllegalStateException if the system is not attached
     */
    public boolean stopFor(@NotNull Unit device, int ticks) {
        UnitType type = device.findType();
        IntColumn blocks = requireAttached(this.blockTimes);

        if (type == null || !this.canStop(device) && !this.isStopped(device)) {
            return false;
        }

        if (this.canStop(device)) {
            requireAttached(this.restartTimes).set(device.getIndex(), 0);
            requireAttached(this.game).getUnitLifecycle().setType(device, requireAttached(this.unitTable).get(DeviceProperties.STOPPED, type));
        }

        blocks.set(device.getIndex(), Math.max(blocks.get(device.getIndex()), ticks));

        return true;
    }

    /**
     * Returns the time a stopped device may not start again ({@link #stopFor}).
     *
     * @param device the device
     * @return the ticks, {@code 0} for a device that may start
     * @throws IllegalStateException if the system is not attached
     */
    public int getBlockTime(@NotNull Unit device) {
        return requireAttached(this.blockTimes).get(device.getIndex());
    }

    /**
     * Lets a unit hold a free device for a time wherever it goes: a stopped device that may start ({@link #getBlockTime}) runs again at once,
     * and the unit earns its owner the income of its type while it holds the device ({@link DeviceProperties#INCOME}). The unit lets the
     * device go when the time is over.
     *
     * @param holder the unit, which holds no device
     * @param device the device, which no unit holds
     * @param ticks  the time
     * @return {@code true} if the unit holds the device, {@code false} if either is taken or the unit is no device
     * @throws IllegalStateException if the system is not attached
     */
    public boolean seize(@NotNull Unit holder, @NotNull Unit device, int ticks) {
        UnitType type = device.findType();

        if (type == null || this.findHolder(device) != null || this.findDevice(holder) != null || !this.canStop(device) && !this.isStopped(device)) {
            return false;
        }

        this.hold(holder, device);
        requireAttached(this.seizeTimes).set(holder.getIndex(), ticks);

        UnitType running = requireAttached(this.unitTable).get(DeviceProperties.RUNNING, type);

        if (running != null && this.getBlockTime(device) <= 0) {
            requireAttached(this.restartTimes).set(device.getIndex(), 0);
            requireAttached(this.game).getUnitLifecycle().setType(device, running);
        }

        return true;
    }

    /**
     * Returns the time a seizing unit still holds its device ({@link #seize}).
     *
     * @param holder the unit
     * @return the ticks, {@code 0} for a unit that seized no device
     * @throws IllegalStateException if the system is not attached
     */
    public int getSeizeTime(@NotNull Unit holder) {
        return requireAttached(this.seizeTimes).get(holder.getIndex());
    }

    /**
     * Clears the time a worker has worked at a device.
     *
     * @param worker the worker
     * @throws IllegalStateException if the system is not attached
     */
    public void clearWork(@NotNull Unit worker) {
        requireAttached(this.workTimes).set(worker.getIndex(), 0);
    }


    /**
     * Gives a spawned building whose type stands on a device the free device under its center, and a spawned unit of a capturing unit type the
     * nearest free device within its reach.
     */
    private void onUnitSpawned(@NotNull UnitSpawnedEvent event) {
        Unit unit = event.getUnit();
        UnitType type = unit.findType();
        Unit device = type != null ? this.findSite(type, unit.getPositionX(), unit.getPositionY()) : null;

        if (device != null) {
            this.hold(unit, device);
        } else if (type != null) {
            this.capture(unit, type);
        }
    }

    /**
     * Lets a unit that became a capturing unit type take the nearest free device within its reach, where a stopped device then starts again
     * after the restart time of the unit type, and lets a unit that left a capturing unit type let its device go.
     */
    private void onUnitTypeChanged(@NotNull UnitTypeChangedEvent event) {
        Unit unit = event.getUnit();
        UnitType previousType = event.findPreviousType();
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitType type = unit.findType();
        boolean captures = type != null && table.get(DeviceProperties.CAPTURE, type) != null;
        boolean captured = previousType != null && table.get(DeviceProperties.CAPTURE, previousType) != null;

        if (captures && this.findDevice(unit) == null) {
            this.capture(unit, type);
        } else if (captured && !captures) {
            this.release(unit);
        }
    }

    /**
     * Lets a unit of a type take the nearest free device within the reach of the type; a stopped device then starts again after the restart
     * time of the type. A type that captures nothing takes none.
     */
    private void capture(@NotNull Unit unit, @NotNull UnitType type) {
        Unit device = this.findCaptured(unit, type, unit.getPositionX(), unit.getPositionY());

        if (device == null) {
            return;
        }

        this.hold(unit, device);

        if (this.isStopped(device)) {
            requireAttached(this.restartTimes).set(device.getIndex(), requireAttached(this.unitTable).get(DeviceProperties.RESTART_TIME, type));
        }
    }

    /**
     * Lets a removed holder let its device go.
     */
    private void onUnitRemoved(@NotNull UnitRemovedEvent event) {
        this.release(event.getUnit());
        this.clearWork(event.getUnit());
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Gives each holder its income, counts down the restart of each stopped device a holder starts again and clears the work of each worker
     * that left the shutdown order. Counts down the time a stopped device may not start again, and the time of each seizing
     * unit, which lets its device go at the end.
     *
     * @param game the game
     */
    @Override
    public void run(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        EntityRefColumn<Unit> held = requireAttached(this.devices);
        IntColumn works = requireAttached(this.workTimes);
        OrderSystem orders = game.getSystem(OrderSystem.KEY);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();
            Unit device = held.get(unit.getIndex());

            if (type != null && device != null) {
                this.runHolder(game, unit, type, device);
            }

            if (works.get(unit.getIndex()) > 0 && orders.findOrderType(unit) != this.shutdownOrder) {
                works.set(unit.getIndex(), 0);
            }

            this.countTimes(unit);
        }
    }

    /**
     * Counts the block time of a device and the seize time of a holder down by one tick; a holder whose seize time ends lets its device go.
     */
    private void countTimes(@NotNull Unit unit) {
        IntColumn blocks = requireAttached(this.blockTimes);
        IntColumn seizes = requireAttached(this.seizeTimes);
        int index = unit.getIndex();

        if (blocks.get(index) > 0) {
            blocks.set(index, blocks.get(index) - 1);
        }

        if (seizes.get(index) > 0) {
            seizes.set(index, seizes.get(index) - 1);

            if (seizes.get(index) == 0) {
                this.release(unit);
            }
        }
    }

    /**
     * Runs one holder for a tick: a holder of a stopped device counts down the restart of the device and starts it at its end, every other
     * holder that earns counts up to its next income.
     */
    private void runHolder(@NotNull Game attachedGame, @NotNull Unit holder, @NotNull UnitType type, @NotNull Unit device) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        IntColumn incomes = requireAttached(this.incomeTimes);
        UnitType deviceType = device.findType();
        UnitType running = deviceType != null ? table.get(DeviceProperties.RUNNING, deviceType) : null;

        if (!holder.isComplete() || attachedGame.getSystem(TransformationSystem.KEY).isTransforming(holder)) {
            return;
        }

        if (running != null) {
            int restart = table.get(DeviceProperties.RESTART_TIME, type);

            incomes.set(holder.getIndex(), 0);

            if (restart > 0 && this.getBlockTime(device) <= 0) {
                this.countRestart(attachedGame, device, running, restart);
            }

            return;
        }

        int time = incomes.get(holder.getIndex()) + 1;

        if (time < this.incomeInterval) {
            incomes.set(holder.getIndex(), time);

            return;
        }

        incomes.set(holder.getIndex(), 0);
        this.earn(attachedGame, holder, type);
    }

    /**
     * Counts the restart of a stopped device down by one tick, from the restart time if no restart runs, and starts the device at its end.
     */
    private void countRestart(@NotNull Game attachedGame, @NotNull Unit device, @NotNull UnitType running, int restart) {
        IntColumn times = requireAttached(this.restartTimes);
        int remaining = times.get(device.getIndex());

        if (remaining <= 0) {
            remaining = restart;
        }

        remaining--;
        times.set(device.getIndex(), remaining);

        if (remaining <= 0) {
            attachedGame.getUnitLifecycle().setType(device, running);
        }
    }

    /**
     * Gives the owner of a holder the income of the holder's type.
     */
    private void earn(@NotNull Game attachedGame, @NotNull Unit holder, @NotNull UnitType type) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        List<ResourceKind> kinds = requireAttached(this.resourceKinds);
        EconomySystem economy = attachedGame.getSystem(EconomySystem.KEY);
        Player owner = holder.findOwner();

        for (int index = 0; owner != null && index < kinds.size(); index++) {
            ResourceKind kind = kinds.get(index);
            int amount = table.get(DeviceProperties.INCOME, type, kind);

            if (amount > 0) {
                economy.setAmount(owner, kind, economy.getAmount(owner, kind) + amount);
            }
        }
    }

    /**
     * Checks whether a holder earns: it is complete, does not transform and its device is not stopped.
     */
    private boolean isEarning(@NotNull Unit holder, @NotNull Unit device) {
        return holder.isComplete() && !this.isStopped(device) &&
               !requireAttached(this.game).getSystem(TransformationSystem.KEY).isTransforming(holder);
    }

    private void hold(@NotNull Unit holder, @NotNull Unit device) {
        requireAttached(this.holders).set(device.getIndex(), holder);
        requireAttached(this.devices).set(holder.getIndex(), device);
        requireAttached(this.incomeTimes).set(holder.getIndex(), 0);
    }

    /**
     * Lets the device of a holder go: the device is free and no restart of it runs.
     */
    private void release(@NotNull Unit holder) {
        Unit device = this.findDevice(holder);

        if (device == null) {
            return;
        }

        requireAttached(this.holders).set(device.getIndex(), null);
        requireAttached(this.restartTimes).set(device.getIndex(), 0);
        requireAttached(this.devices).set(holder.getIndex(), null);
        requireAttached(this.incomeTimes).set(holder.getIndex(), 0);
        requireAttached(this.seizeTimes).set(holder.getIndex(), 0);
    }

    /**
     * Finds a free device of a tag among the units on a rectangle with a filter that records the device it chooses.
     */
    private @Nullable Unit findFreeDevice(@NotNull UnitTag tag, @Nullable Unit searching, int left, int top, int right, int bottom,
                                          @NotNull UnitFilter filter) {
        this.searchedTag   = tag;
        this.searchingUnit = searching;
        this.searchLeft    = left;
        this.searchTop     = top;
        this.searchRight   = right;
        this.searchBottom  = bottom;
        this.foundDevice   = null;
        this.foundDistance = Long.MAX_VALUE;

        try {
            requireAttached(this.game).getSystem(SpatialIndex.KEY).findInRectangle(left, top, right, bottom, filter, this.scratchUnits);

            return this.foundDevice;
        } finally {
            this.searchedTag   = null;
            this.searchingUnit = null;
            this.foundDevice   = null;
        }
    }

    /**
     * Checks whether a unit is a device of the searched tag that no unit other than the searching unit holds.
     */
    private boolean isFreeDevice(@NotNull Unit unit) {
        UnitType type = unit.findType();
        UnitTag tag = this.searchedTag;
        Unit holder = this.findHolder(unit);

        return type != null && tag != null && (holder == null || holder == this.searchingUnit) &&
               requireAttached(this.unitTable).has(UnitProperties.TAGS, type, tag);
    }

    /**
     * Records a free device whose position is the left top corner of the searched rectangle; accepts no unit, so that the search collects
     * nothing.
     */
    private boolean recordSite(@NotNull Unit unit) {
        if (this.foundDevice == null && unit.getPositionX() == this.searchLeft && unit.getPositionY() == this.searchTop &&
            this.isFreeDevice(unit)) {
            this.foundDevice = unit;
        }

        return false;
    }

    /**
     * Records the free device whose bounds touch the searched rectangle and whose position is nearest to the center of the rectangle, the
     * device of the lower pool index among equally near ones; accepts no unit, so that the search collects nothing.
     */
    private boolean recordCaptured(@NotNull Unit unit) {
        UnitBounds bounds = requireAttached(this.game).getUnitBounds();

        if (!this.isFreeDevice(unit) || bounds.getLeft(unit) > this.searchRight || bounds.getRight(unit) < this.searchLeft ||
            bounds.getTop(unit) > this.searchBottom || bounds.getBottom(unit) < this.searchTop) {
            return false;
        }

        long horizontal = unit.getPositionX() - (this.searchLeft + this.searchRight) / HALF;
        long vertical = unit.getPositionY() - (this.searchTop + this.searchBottom) / HALF;
        long distance = horizontal * horizontal + vertical * vertical;
        Unit found = this.foundDevice;

        if (found == null || distance < this.foundDistance || distance == this.foundDistance && unit.getIndex() < found.getIndex()) {
            this.foundDevice   = unit;
            this.foundDistance = distance;
        }

        return false;
    }
}
