package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.QueueEntry;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.ResourceField;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Keeps the workers of a computer player: trains them at the town halls up to the number the held fields take, and the number a field takes
 * for each town hall on its way, sends new and idle workers to a field with room, and moves workers from a crowded field to one with room.
 */
public final class EconomyPart implements ComputerPart {
    /**
     * The number of workers kept beyond those the fields take, for building.
     */
    private static final int BUILDER_RESERVE = 2;
    /**
     * The largest number of workers moved between fields at one decision.
     */
    private static final int MOVE_LIMIT = 2;
    /**
     * The number of workers a town hall that makes the structures of its faction has in its queue at most.
     */
    private static final int HALL_WORKERS = 2;

    private final @NotNull FieldCensus census;

    /**
     * Creates an {@link EconomyPart} instance.
     *
     * @param census the census of the fields, which this part takes
     */
    public EconomyPart(@NotNull FieldCensus census) {
        this.census = census;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Takes the census of the fields, trains workers, sets the rally targets of the town halls and puts idle and surplus workers to work.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        this.census.update(world);

        this.trainWorkers(world);
        this.employWorkers(world);
        this.moveWorkers(world);
    }


    private void trainWorkers(@NotNull ComputerWorld world) {
        ProductionSystem production = world.getGame().getSystem(ProductionSystem.KEY);
        UnitType worker = world.getKit().getWorker();
        Blueprint hall = world.getKit().findBlueprint(world.getKit().getTownHall());
        int coming = hall != null ? Math.max(0, world.countPlanned(hall) - world.getCompleted(hall.getStructure())) : 0;
        int fieldCapacity = this.census.getCapacity() / Math.max(1, this.census.getWorkingCount());
        int wanted = Math.min(world.getLevel().getWorkerLimit(), this.census.getCapacity() + coming * fieldCapacity + BUILDER_RESERVE);
        int count = world.getOwned(worker);

        for (int index = 0; index < world.getDepots().size(); index++) {
            Unit depot = world.getDepots().get(index);

            for (QueueEntry entry : production.getQueueEntries(depot)) {
                count += entry.getType() == worker ? 1 : 0;
            }
        }

        if (world.getSupplyUsed() >= world.getSupplyProvided()) {
            this.clearWorkers(world);

            return;
        }

        for (int index = 0; index < world.getDepots().size() && count < wanted; index++) {
            Unit depot = world.getDepots().get(index);
            int field = this.census.findField(depot.getPositionX(), depot.getPositionY(), FieldCensus.HOLD_REACH);
            Unit container = field >= 0 ? this.census.findContainer(world, field, depot.getIndex()) : null;

            if (container != null && world.getMarks().get(depot) != UnitMarks.RALLIED && world.rally(depot, container)) {
                world.getMarks().set(depot, UnitMarks.RALLIED);
            }

            if (this.isTraining(world, depot) || !world.canAfford(world.getCatalog().getAlloyCost(worker), 0) ||
                world.draw(world.getLevel().getHesitation())) {
                continue;
            }

            if (world.train(depot, worker)) {
                count++;
            }
        }
    }

    /**
     * Takes the worker out of the queue of each town hall that has something else waiting behind it, while the player has no supply left
     * for the worker: the structure that gives supply may be what waits.
     */
    private void clearWorkers(@NotNull ComputerWorld world) {
        ProductionSystem production = world.getGame().getSystem(ProductionSystem.KEY);

        for (int index = 0; index < world.getDepots().size(); index++) {
            List<QueueEntry> entries = production.getQueueEntries(world.getDepots().get(index));

            if (entries.size() > 1 && entries.getFirst().getType() == world.getKit().getWorker()) {
                world.cancel(entries.getFirst());
            }
        }
    }

    /**
     * Checks whether a town hall takes no further worker: its queue is full, or it has a worker in its queue, or for a faction whose town
     * hall makes the structures {@value #HALL_WORKERS} workers. A town hall that also makes structures so takes turns between its workers and
     * a structure.
     */
    private boolean isTraining(@NotNull ComputerWorld world, @NotNull Unit depot) {
        ProductionSystem production = world.getGame().getSystem(ProductionSystem.KEY);
        List<QueueEntry> entries = production.getQueueEntries(depot);
        int workers = 0;

        for (QueueEntry entry : entries) {
            workers += entry.getType() == world.getKit().getWorker() ? 1 : 0;
        }

        return entries.size() >= production.getQueueCapacity(depot) || workers >= (world.getKit().isHallBuilding() ? HALL_WORKERS : 1);
    }

    private void employWorkers(@NotNull ComputerWorld world) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        OrderType idle = world.getContent().getOrders().getType(StandardOrder.IDLE);

        for (int index = 0; index < world.getWorkers().size(); index++) {
            Unit worker = world.getWorkers().get(index);
            OrderType order = orders.findOrderType(worker);

            if (order != null && order != idle || world.getMarks().get(worker) != UnitMarks.NONE) {
                continue;
            }

            int field = this.findRoom(world, worker.getPositionX(), worker.getPositionY());
            Unit container = field >= 0 ? this.census.findContainer(world, field, worker.getIndex()) : null;

            if (container != null) {
                world.orderUnit(worker, world.getContent().getOrders().getType(StandardOrder.GATHER), container);
            }
        }
    }

    private void moveWorkers(@NotNull ComputerWorld world) {
        HarvestSystem harvest = world.getGame().getSystem(HarvestSystem.KEY);
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        OrderType gather = world.getContent().getOrders().getType(StandardOrder.GATHER);
        int moved = 0;

        for (int index = 0; index < world.getWorkers().size() && moved < MOVE_LIMIT; index++) {
            Unit worker = world.getWorkers().get(index);
            Unit target = harvest.findGatherTarget(worker);

            if (target == null || orders.findOrderType(worker) != gather || harvest.getCarriedAmount(worker) > 0 ||
                world.getMarks().get(worker) != UnitMarks.NONE) {
                continue;
            }

            int field = this.census.findField(target.getPositionX(), target.getPositionY(), FieldCensus.HOLD_REACH);

            if (field < 0 || this.census.getWorkers(field) <= this.census.getCapacity(field, world.getLevel()) + 1 && this.census.isHeld(field)) {
                continue;
            }

            int room = this.findRoom(world, worker.getPositionX(), worker.getPositionY());
            Unit container = room >= 0 && room != field ? this.census.findContainer(world, room, worker.getIndex()) : null;

            if (container != null && this.census.getWorkers(room) < this.census.getCapacity(room, world.getLevel()) &&
                world.orderUnit(worker, gather, container)) {
                moved++;
            }
        }
    }

    /**
     * Finds the held field with the most room for workers, the nearer one of two with the same room.
     */
    private int findRoom(@NotNull ComputerWorld world, int x, int y) {
        int best = -1;
        int bestRoom = Integer.MIN_VALUE;
        long bestDistance = Long.MAX_VALUE;

        for (int index = 0; index < this.census.getFieldCount(); index++) {
            ResourceField field = this.census.getField(index);
            int room = this.census.getCapacity(index, world.getLevel()) - this.census.getWorkers(index);
            long distance = IntegerMathUtils.getSquaredDistance(field.getX(), field.getY(), x, y);

            if (!this.census.isHeld(index) || this.census.getContainers(index) == 0) {
                continue;
            }

            if (room > bestRoom || room == bestRoom && distance < bestDistance) {
                best         = index;
                bestRoom     = room;
                bestDistance = distance;
            }
        }

        return best;
    }
}
