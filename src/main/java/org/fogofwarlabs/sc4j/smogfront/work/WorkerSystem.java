package org.fogofwarlabs.sc4j.smogfront.work;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.BooleanColumn;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityRefColumn;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.smogfront.content.WorkProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Keeps the workers of a game at work without an order for each step:
 * <ul>
 *     <li>at the start of the game every idle worker gathers from the resource container nearest to its drop-off;</li>
 *     <li>a worker that stands by the building it builds is not pushed by other units;</li>
 *     <li>a worker that finishes a building stands by it, idle, unless it has further orders queued, which it carries out in turn;</li>
 *     <li>a worker that gathered before it repaired goes back to its resource container when its repair order is over, or to the nearest
 *     other one if that one is empty or gone;</li>
 *     <li>a worker that starts to gather takes a container near the ordered one that fewer workers gather from, if there is one
 *     ({@link #findLessUsed}), so that the workers spread over the containers near their drop-off.</li>
 * </ul>
 * A wreck ({@link WreckSystem}) is a resource container that only the workers of some types gather from ({@link WorkProperties#SALVAGES}),
 * and only when they are told to: no worker starts on a wreck by itself or spreads to one. A worker that was told to gather from a wreck
 * salvages: it goes on with the nearest wreck within {@value #SALVAGE_RANGE} world units of the last one ({@link #findNextWreck}) and
 * then gathers from the container nearest to its drop-off ({@link #findNearContainer}). The alloy of a wreck counts more at a drop-off
 * whose type says so ({@link WorkProperties#WRECK_BONUS}, {@link #deliver}).
 * <p>
 * The system keeps the resource container of each worker, whether the worker repairs after it gathered, whether it salvages, where its
 * last wreck lay and whether what it carries comes from a wreck in columns of the unit pool.
 * <p>
 * Determinism contract: the system draws no random value, visits units in pool order and allocates nothing after it is attached.
 */
public final class WorkerSystem implements GameSystem, TickPhase {
    /**
     * The key of the worker system of a game.
     */
    public static final @NotNull SystemKey<WorkerSystem> KEY = SystemKey.of("smogfront.workers", WorkerSystem.class);

    /**
     * The last tick of the start of the game, in which idle workers start to gather by themselves.
     */
    public static final int START_TICKS = 1;
    /**
     * The largest distance in world units between the middles of two resource containers that workers spread over.
     */
    public static final int SPREAD_DISTANCE = 288;
    /**
     * The largest distance in world units between the middles of two wrecks that a worker salvages one after the other.
     */
    public static final int SALVAGE_RANGE = 320;

    private static final @NotNull ColumnKey<EntityRefColumn<Unit>> CONTAINER = EntityRefColumn.key("smogfront.work.container", Unit.KIND,
                                                                                                   ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<BooleanColumn> REPAIRING = ColumnKey.ofBoolean("smogfront.work.repairing", false,
                                                                                           ColumnReset.ON_ALLOCATE);

    private static final @NotNull ColumnKey<BooleanColumn> SALVAGING = ColumnKey.ofBoolean("smogfront.work.salvaging", false,
                                                                                           ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> WRECK_X = ColumnKey.ofInt("smogfront.work.wreck-x", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> WRECK_Y = ColumnKey.ofInt("smogfront.work.wreck-y", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<BooleanColumn> WRECK_LOAD = ColumnKey.ofBoolean("smogfront.work.wreck-load", false,
                                                                                            ColumnReset.ON_ALLOCATE);

    private static final int PERCENT = 100;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The worker system is not attached.");
        }

        return value;
    }


    private final @NotNull OrderType gatherOrder;
    private final @NotNull OrderType returnOrder;
    private final @NotNull OrderType buildOrder;
    private final @NotNull OrderType repairOrder;
    private final int searchRange;

    private final @NotNull UnitFilter wreckFilter;
    private final @NotNull UnitFilter fieldFilter;

    private final @NotNull MutableOrderTarget scratchTarget;

    private @Nullable Game game;

    private @Nullable TypeTable<UnitType> unitTable;

    private @Nullable EntityRefColumn<Unit> containers;
    private @Nullable BooleanColumn repairing;

    private @Nullable BooleanColumn salvaging;
    private @Nullable IntColumn wreckX;
    private @Nullable IntColumn wreckY;
    private @Nullable BooleanColumn wreckLoads;

    private int @NotNull [] counts;

    /**
     * Creates a {@link WorkerSystem} instance.
     *
     * @param gatherOrder the order of a worker that gathers
     * @param returnOrder the order of a worker that carries resources to a drop-off
     * @param buildOrder  the order of a worker that builds
     * @param repairOrder the order of a worker that repairs
     * @param searchRange the largest distance in world units at which a worker without resource container finds one
     */
    public WorkerSystem(@NotNull OrderType gatherOrder, @NotNull OrderType returnOrder, @NotNull OrderType buildOrder,
                        @NotNull OrderType repairOrder, int searchRange) {
        this.gatherOrder = gatherOrder;
        this.returnOrder = returnOrder;
        this.buildOrder  = buildOrder;
        this.repairOrder = repairOrder;
        this.searchRange = searchRange;

        this.wreckFilter = this::isWreck;
        this.fieldFilter = unit -> !this.isWreck(unit);

        this.scratchTarget = new MutableOrderTarget();

        this.game = null;

        this.unitTable = null;

        this.containers = null;
        this.repairing  = null;

        this.salvaging  = null;
        this.wreckX     = null;
        this.wreckY     = null;
        this.wreckLoads = null;

        this.counts = new int[0];
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the resource container of each worker, whether it repairs after it gathered, whether it salvages, where its last wreck lay
     * and whether what it carries comes from a wreck.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, CONTAINER);
        registrar.addColumn(Unit.KIND, REPAIRING);

        registrar.addColumn(Unit.KIND, SALVAGING);
        registrar.addColumn(Unit.KIND, WRECK_X);
        registrar.addColumn(Unit.KIND, WRECK_Y);
        registrar.addColumn(Unit.KIND, WRECK_LOAD);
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

        this.containers = pool.getColumn(CONTAINER);
        this.repairing  = pool.getColumn(REPAIRING);

        this.salvaging  = pool.getColumn(SALVAGING);
        this.wreckX     = pool.getColumn(WRECK_X);
        this.wreckY     = pool.getColumn(WRECK_Y);
        this.wreckLoads = pool.getColumn(WRECK_LOAD);

        this.counts = new int[pool.getCapacity() + 1];
    }


    /**
     * Finds the resource container a worker goes back to after it repaired.
     *
     * @param worker the worker
     * @return the container it gathered from last, or {@code null} if it gathered from none since its last other order or the container is gone
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findContainer(@NotNull Unit worker) {
        return requireAttached(this.containers).get(worker.getIndex());
    }

    /**
     * Finds the resource container nearest to a point that is a wreck or is none, as asked.
     *
     * @param x      the x coordinate of the point
     * @param y      the y coordinate of the point
     * @param range  the largest distance in world units between the point and the middle of the container
     * @param wrecks whether a wreck is searched, {@code false} for a container that is no wreck
     * @return the nearest such container that holds resources, the first in pool order among equally near ones, or {@code null} for none
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findContainer(int x, int y, int range, boolean wrecks) {
        HarvestSystem harvest = requireAttached(this.game).getSystem(HarvestSystem.KEY);

        return harvest.findResourceContainer(null, x, y, range, wrecks ? this.wreckFilter : this.fieldFilter);
    }

    /**
     * Finds the resource container a worker takes in place of an ordered one: the container of the same resource kind, within
     * {@value #SPREAD_DISTANCE} world units of the ordered one, that the fewest other workers gather from. The ordered container is kept
     * unless another one has fewer workers; of the others with equally few, the one nearest to the ordered one is taken. An ordered wreck is
     * kept, and no wreck is taken in place of another container.
     *
     * @param worker    the worker
     * @param container the ordered container
     * @return the container to gather from
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull Unit findLessUsed(@NotNull Unit worker, @NotNull Unit container) {
        Game attachedGame = requireAttached(this.game);
        HarvestSystem harvest = attachedGame.getSystem(HarvestSystem.KEY);
        OrderSystem orders = attachedGame.getSystem(OrderSystem.KEY);
        WreckSystem wrecks = attachedGame.getSystem(WreckSystem.KEY);
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);

        Unit best = container;
        long bestDistance = 0;

        if (wrecks.isWreck(container)) {
            return container;
        }

        Arrays.fill(this.counts, 0);

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            OrderType order = other != worker && other.isInGame() ? orders.findOrderType(other) : null;
            Unit target = order != null && (order == this.gatherOrder || order == this.returnOrder) ? harvest.findGatherTarget(other) : null;

            if (target != null) {
                this.counts[target.getIndex()]++;
            }
        }

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            if (other == container || !other.isInGame() || harvest.getResourceAmount(other) <= 0 ||
                harvest.findResourceKind(other) != harvest.findResourceKind(container) || wrecks.isWreck(other)) {
                continue;
            }

            long distanceX = other.getPositionX() - container.getPositionX();
            long distanceY = other.getPositionY() - container.getPositionY();
            long distance = distanceX * distanceX + distanceY * distanceY;

            if (distance > (long) SPREAD_DISTANCE * SPREAD_DISTANCE) {
                continue;
            }

            int count = this.counts[other.getIndex()];
            int bestCount = this.counts[best.getIndex()];

            if (count < bestCount || best != container && count == bestCount && distance < bestDistance) {
                best         = other;
                bestDistance = distance;
            }
        }

        return best;
    }

    /**
     * Finds the resource container a worker gathers from by itself: the container that is no wreck nearest to the worker's drop-off, or to
     * the worker if it has none, within the search range.
     *
     * @param worker the worker
     * @return the container, or {@code null} for none
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findNearContainer(@NotNull Unit worker) {
        Unit dropOff = requireAttached(this.game).getSystem(HarvestSystem.KEY).findDropOff(worker);
        Unit near = dropOff != null ? dropOff : worker;

        return this.findContainer(near.getPositionX(), near.getPositionY(), this.searchRange, false);
    }

    /**
     * Checks whether a worker gathers from wrecks.
     *
     * @param worker the worker
     * @return {@code true} if the type of the worker salvages, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean canSalvage(@NotNull Unit worker) {
        UnitType type = worker.findType();

        return type != null && requireAttached(this.unitTable).get(WorkProperties.SALVAGES, type);
    }

    /**
     * Checks whether a worker salvages: it was told to gather from a wreck and goes on with the wrecks near it.
     *
     * @param worker the worker
     * @return {@code true} if the worker salvages, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isSalvaging(@NotNull Unit worker) {
        return requireAttached(this.salvaging).get(worker.getIndex());
    }

    /**
     * Notes the wreck a worker gathers from: the worker salvages, and its next wreck is searched around this one.
     *
     * @param worker the worker
     * @param wreck  the wreck
     * @throws IllegalStateException if the system is not attached
     */
    public void startSalvage(@NotNull Unit worker, @NotNull Unit wreck) {
        int index = worker.getIndex();

        requireAttached(this.salvaging).set(index, true);
        requireAttached(this.wreckX).set(index, wreck.getPositionX());
        requireAttached(this.wreckY).set(index, wreck.getPositionY());
    }

    /**
     * Ends the salvaging of a worker.
     *
     * @param worker the worker
     * @throws IllegalStateException if the system is not attached
     */
    public void endSalvage(@NotNull Unit worker) {
        requireAttached(this.salvaging).set(worker.getIndex(), false);
    }

    /**
     * Finds the wreck a salvaging worker goes on with: the wreck nearest to its last one within {@value #SALVAGE_RANGE} world units.
     *
     * @param worker the worker
     * @return the wreck, or {@code null} if there is none
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findNextWreck(@NotNull Unit worker) {
        int index = worker.getIndex();

        return this.findContainer(requireAttached(this.wreckX).get(index), requireAttached(this.wreckY).get(index), SALVAGE_RANGE, true);
    }

    /**
     * Notes whether what a worker carries comes from a wreck.
     *
     * @param worker the worker
     * @param wreck  whether the worker took its load from a wreck
     * @throws IllegalStateException if the system is not attached
     */
    public void setWreckLoad(@NotNull Unit worker, boolean wreck) {
        requireAttached(this.wreckLoads).set(worker.getIndex(), wreck);
    }

    /**
     * Checks whether a unit takes what a worker carries: a complete unit of the worker's owner whose type is a drop-off.
     *
     * @param worker  the worker
     * @param dropOff the unit
     * @return {@code true} if the worker delivers at the unit, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isDropOff(@NotNull Unit worker, @NotNull Unit dropOff) {
        UnitType type = dropOff.findType();

        return type != null && dropOff.isInGame() && dropOff.isComplete() && dropOff.findOwner() == worker.findOwner() &&
               requireAttached(this.unitTable).has(UnitProperties.TAGS, type, UnitTag.RESOURCE_DEPOT);
    }

    /**
     * Delivers what a worker carries to its owner at a drop-off ({@link HarvestSystem#deliver}). What comes from a wreck counts by the wreck bonus
     * of the type of the drop-off ({@link WorkProperties#WRECK_BONUS}): the owner gets the part over the carried amount on top, rounded down.
     *
     * @param worker  the worker
     * @param dropOff the drop-off
     * @return the amount the owner got, {@code 0} if the worker carried nothing
     * @throws IllegalStateException if the system is not attached
     */
    public int deliver(@NotNull Unit worker, @NotNull Unit dropOff) {
        Game attachedGame = requireAttached(this.game);
        HarvestSystem harvest = attachedGame.getSystem(HarvestSystem.KEY);
        BooleanColumn loads = requireAttached(this.wreckLoads);

        ResourceKind kind = harvest.findCarriedKind(worker);
        UnitType type = dropOff.findType();
        Player owner = worker.findOwner();
        boolean wreck = loads.get(worker.getIndex());

        int delivered = harvest.deliver(worker, dropOff);
        int bonus = type != null ? requireAttached(this.unitTable).get(WorkProperties.WRECK_BONUS, type) : 0;

        loads.set(worker.getIndex(), false);

        if (!wreck || bonus <= PERCENT || kind == null || owner == null || delivered <= 0) {
            return delivered;
        }

        EconomySystem economy = attachedGame.getSystem(EconomySystem.KEY);
        int extra = delivered * (bonus - PERCENT) / PERCENT;

        economy.setAmount(owner, kind, economy.getAmount(owner, kind) + extra);

        return delivered + extra;
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Notes the resource container of every worker that gathers, keeps a worker that stands by the building it builds from being pushed,
     * sends every worker that gathered before the repair order that is over back to gather and, at the start of the game, every idle worker
     * to the nearest resource container that is no wreck.
     *
     * @param game the game
     */
    @Override
    public void run(@NotNull Game game) {
        HarvestSystem harvest = game.getSystem(HarvestSystem.KEY);
        OrderSystem orders = game.getSystem(OrderSystem.KEY);
        ConstructionSystem construction = game.getSystem(ConstructionSystem.KEY);
        MovementSystem movement = game.getSystem(MovementSystem.KEY);

        TypeTable<UnitType> table = requireAttached(this.unitTable);
        EntityRefColumn<Unit> remembered = requireAttached(this.containers);
        BooleanColumn repairers = requireAttached(this.repairing);

        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        boolean start = game.getTick() <= START_TICKS;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();

            if (type == null || !unit.isInGame() || !unit.isComplete() || !table.has(UnitProperties.TAGS, type, UnitTag.WORKER)) {
                continue;
            }

            OrderType order = orders.findOrderType(unit);
            int index = unit.getIndex();

            if (order == this.gatherOrder || order == this.returnOrder) {
                Unit container = harvest.findGatherTarget(unit);

                if (container != null) {
                    remembered.set(index, container);
                }

                repairers.set(index, false);
            } else if (order == this.buildOrder) {
                repairers.set(index, false);
                remembered.set(index, null);

                if (construction.findConstructedBuilding(unit) != null) {
                    movement.setImmovable(unit, true);
                }
            } else if (order == this.repairOrder) {
                repairers.set(index, remembered.get(index) != null);
            } else if (order != table.get(UnitProperties.IDLE_ORDER, type) || !unit.isInWorld()) {
                repairers.set(index, false);
                remembered.set(index, null);
            } else if (repairers.get(index) || start) {
                repairers.set(index, false);
                this.sendToGather(harvest, orders, unit, remembered.get(index));
                remembered.set(index, null);
            } else {
                remembered.set(index, null);
            }
        }
    }

    /**
     * Gives a worker the gather order on a resource container: the given one if it still holds resources, else the one the worker gathers
     * from by itself ({@link #findNearContainer}). A worker without such a container keeps its order.
     */
    private void sendToGather(@NotNull HarvestSystem harvest, @NotNull OrderSystem orders, @NotNull Unit worker, @Nullable Unit container) {
        Unit found = container != null && harvest.getResourceAmount(container) > 0 ? container : null;

        if (found == null) {
            found = this.findNearContainer(worker);
        }

        if (found != null) {
            orders.assignOrder(worker, this.gatherOrder, this.scratchTarget.setUnit(found));
        }
    }

    private boolean isWreck(@NotNull Unit unit) {
        return requireAttached(this.game).getSystem(WreckSystem.KEY).isWreck(unit);
    }
}
