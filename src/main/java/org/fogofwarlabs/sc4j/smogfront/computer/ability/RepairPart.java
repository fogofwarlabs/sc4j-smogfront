package org.fogofwarlabs.sc4j.smogfront.computer.ability;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Sends workers of a computer player to repair its damaged structures and to help with the town hall it builds, and gives the army units that
 * repair the damaged units near them. A worker that repairs keeps its mark until its repair order is over; the rules send it back to its resource
 * container then. At most {@value #MENDER_LIMIT} workers repair at a time, and none while the player has less alloy than {@value #SPARE_ALLOY}.
 */
public final class RepairPart implements ComputerPart {
    private static final int MENDER_LIMIT = 2;
    /**
     * The number of workers from which a worker is spared for a repair.
     */
    private static final int WORKER_MINIMUM = 6;
    private static final int SPARE_ALLOY = 60;

    /**
     * The share of its hit points below which a structure is repaired, in percent.
     */
    private static final int DAMAGE_PERCENT = 70;

    /**
     * Creates a {@link RepairPart} instance.
     */
    public RepairPart() {
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Frees the workers whose repair is over and sends a worker to the first damaged structure, or to the town hall under construction,
     * that no worker is on its way to.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        OrderType repair = world.getContent().getRepairOrder();
        int menders = 0;

        for (int index = 0; index < world.getWorkers().size(); index++) {
            Unit worker = world.getWorkers().get(index);

            if (world.getMarks().get(worker) != UnitMarks.MENDER) {
                continue;
            }

            if (orders.findOrderType(worker) == repair) {
                menders++;
            } else {
                world.getMarks().set(worker, UnitMarks.NONE);
            }
        }

        if (world.getLevel().isSkilled()) {
            this.mendArmy(world);
        }

        if (!world.getLevel().isSkilled() || menders >= MENDER_LIMIT || world.getAlloy() < SPARE_ALLOY ||
            world.getWorkers().size() < WORKER_MINIMUM) {
            return;
        }

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit structure = world.getStructures().get(index);
            UnitType type = structure.findType();
            boolean site = type != null && !structure.isComplete() && world.getCatalog().getMainType(type) == world.getKit().getTownHall();

            if (type == null || !site && (!structure.isComplete() || world.getHitPointPercent(structure) >= DAMAGE_PERCENT) ||
                this.isTended(world, structure)) {
                continue;
            }

            Unit worker = this.findWorker(world, structure);

            if (worker != null && world.orderUnit(worker, repair, structure)) {
                world.getMarks().set(worker, UnitMarks.MENDER);
                world.getTally().count(ComputerDeed.REPAIR);

                return;
            }
        }
    }

    /**
     * Gives each army unit that repairs and has nothing to repair the damaged unit nearest to it.
     */
    private void mendArmy(@NotNull ComputerWorld world) {
        RepairSystem repairs = world.getGame().getSystem(RepairSystem.KEY);
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        OrderType repair = world.getContent().getRepairOrder();

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();

            if (type == null || !world.getCatalog().isRepairer(type) || world.getMarks().get(unit) != UnitMarks.NONE ||
                orders.findOrderType(unit) == repair) {
                continue;
            }

            Unit damaged = repairs.findDamaged(unit, unit.getPositionX(), unit.getPositionY());

            if (damaged != null && repairs.checkRepair(unit, damaged).isAllowed()) {
                world.orderUnit(unit, repair, damaged);
            }
        }
    }

    private boolean isTended(@NotNull ComputerWorld world, @NotNull Unit structure) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);

        for (int index = 0; index < world.getWorkers().size(); index++) {
            Unit worker = world.getWorkers().get(index);

            if (world.getMarks().get(worker) == UnitMarks.MENDER && orders.findOrderTargetUnit(worker) == structure) {
                return true;
            }
        }

        return false;
    }

    private @Nullable Unit findWorker(@NotNull ComputerWorld world, @NotNull Unit structure) {
        RepairSystem repairs = world.getGame().getSystem(RepairSystem.KEY);
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        OrderType gather = world.getContent().getOrders().getType(StandardOrder.GATHER);
        Unit nearest = null;
        long nearestDistance = Long.MAX_VALUE;

        for (int index = 0; index < world.getWorkers().size(); index++) {
            Unit worker = world.getWorkers().get(index);
            long distance = IntegerMathUtils.getSquaredDistance(worker.getPositionX(), worker.getPositionY(),
                                                                structure.getPositionX(), structure.getPositionY());

            if (world.getMarks().get(worker) == UnitMarks.NONE && orders.findOrderType(worker) == gather && distance < nearestDistance &&
                repairs.checkRepair(worker, structure).isAllowed()) {
                nearest         = worker;
                nearestDistance = distance;
            }
        }

        return nearest;
    }
}
