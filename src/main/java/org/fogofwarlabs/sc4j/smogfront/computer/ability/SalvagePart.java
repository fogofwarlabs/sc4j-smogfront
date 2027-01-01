package org.fogofwarlabs.sc4j.smogfront.computer.ability;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.work.WorkerSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Sends workers of a computer player that gather from wrecks to the wrecks it sees near its bases, once no enemy army unit is near them. A
 * worker that salvages goes on with the wrecks near it and back to its resource container by the rules of the game.
 */
public final class SalvagePart implements ComputerPart {
    /**
     * The distance from a town hall within which a wreck is salvaged, in world units.
     */
    private static final int WRECK_REACH = 900;
    /**
     * The distance from a wreck within which a visible enemy army unit keeps the workers away, in world units.
     */
    private static final int DANGER_REACH = 420;

    private static final int SALVAGER_LIMIT = 3;
    /**
     * The number of workers from which a worker is spared for a wreck.
     */
    private static final int WORKER_MINIMUM = 6;

    /**
     * The time between two workers sent to wrecks, in ticks.
     */
    private static final int SEND_PAUSE = 200;

    private int nextTick;

    /**
     * Creates a {@link SalvagePart} instance.
     */
    public SalvagePart() {
        this.nextTick = 0;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Sends one worker that gathers from resource containers to the nearest wreck that is worth the way.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        WorkerSystem workers = world.getGame().getSystem(WorkerSystem.KEY);
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        HarvestSystem harvest = world.getGame().getSystem(HarvestSystem.KEY);
        OrderType gather = world.getContent().getOrders().getType(StandardOrder.GATHER);

        if (!world.getLevel().isSkilled() || world.getArmy().isThreatened() || world.getWorkers().size() < WORKER_MINIMUM ||
            world.getTick() < this.nextTick) {
            return;
        }

        Unit free = null;
        int salvagers = 0;

        for (int index = 0; index < world.getWorkers().size(); index++) {
            Unit worker = world.getWorkers().get(index);

            if (!workers.canSalvage(worker)) {
                return;
            }

            if (workers.isSalvaging(worker) || world.getMarks().get(worker) == UnitMarks.SALVAGER) {
                salvagers++;

                world.getMarks().set(worker, workers.isSalvaging(worker) ? UnitMarks.SALVAGER : UnitMarks.NONE);
            } else if (free == null && world.getMarks().get(worker) == UnitMarks.NONE && orders.findOrderType(worker) == gather &&
                       harvest.getCarriedAmount(worker) == 0) {
                free = worker;
            }
        }

        Unit wreck = free != null && salvagers < SALVAGER_LIMIT ? this.findWreck(world) : null;

        if (free != null && wreck != null && world.orderUnit(free, gather, wreck)) {
            world.getMarks().set(free, UnitMarks.SALVAGER);

            this.nextTick = world.getTick() + SEND_PAUSE;

            world.getTally().count(ComputerDeed.SALVAGE);
        }
    }

    private @Nullable Unit findWreck(@NotNull ComputerWorld world) {
        WreckSystem wrecks = world.getGame().getSystem(WreckSystem.KEY);
        HarvestSystem harvest = world.getGame().getSystem(HarvestSystem.KEY);
        VisibilitySystem visibility = world.getGame().getSystem(VisibilitySystem.KEY);
        EntityPool<Unit> pool = world.getPool();
        Unit nearest = null;
        long nearestDistance = (long) WRECK_REACH * WRECK_REACH;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (!unit.isInGame() || !wrecks.isWreck(unit) || harvest.getResourceAmount(unit) <= 0 ||
                !visibility.isVisible(world.getPlayer(), unit.getPositionX(), unit.getPositionY())) {
                continue;
            }

            long distance = this.measureBaseDistance(world, unit);

            if (distance < nearestDistance && world.getMemory().sumVisibleStrength(unit.getPositionX(), unit.getPositionY(), DANGER_REACH) == 0) {
                nearest         = unit;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    private long measureBaseDistance(@NotNull ComputerWorld world, @NotNull Unit unit) {
        long nearest = Long.MAX_VALUE;

        for (int index = 0; index < world.getDepots().size(); index++) {
            Unit depot = world.getDepots().get(index);

            nearest = Math.min(nearest, IntegerMathUtils.getSquaredDistance(depot.getPositionX(), depot.getPositionY(),
                                                                            unit.getPositionX(), unit.getPositionY()));
        }

        return nearest;
    }

    /**
     * Mixes the state the part keeps between decisions into the hash.
     * <p>
     * Mixes the tick from which the next worker is sent.
     *
     * @param hash the hash being computed
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash) {
        hash.mix(this.nextTick);
    }

    /**
     * Writes the state the part keeps between decisions.
     * <p>
     * Writes the tick from which the next worker is sent.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInt(this.nextTick);
    }

    /**
     * Reads the state the part keeps between decisions back.
     * <p>
     * Reads the tick from which the next worker is sent.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.nextTick = reader.readInt();
    }
}
