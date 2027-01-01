package org.fogofwarlabs.sc4j.smogfront.computer.ability;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Sends a worker of a computer player to shut down a device near its bases, for a faction whose workers can. One worker goes at a time, to
 * the nearest device at which the player sees no enemy army unit, and returns to work afterwards. A device the player sees is chosen if the
 * rules let the worker shut it down; a device the player never saw is taken to run as at the start of the game.
 */
public final class DevicePart implements ComputerPart {
    /**
     * The distance from a base within which a device is shut down, in world units.
     */
    private static final int DEVICE_REACH = 1000;
    private static final int DANGER_REACH = 420;

    /**
     * The tick from which devices are shut down.
     */
    private static final int FIRST_TICK = 2400;

    /**
     * Creates a {@link DevicePart} instance.
     */
    public DevicePart() {
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Releases the worker whose shutdown ended and sends a worker to the next device.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        OrderType shutdown = world.getContent().getShutdownOrder();

        if (!world.getLevel().isSkilled() || world.getTick() < FIRST_TICK ||
            world.getCatalog().getTable().get(DeviceProperties.SHUTDOWN_TIME, world.getKit().getWorker()) <= 0) {
            return;
        }

        Unit free = null;

        for (int index = 0; index < world.getWorkers().size(); index++) {
            Unit worker = world.getWorkers().get(index);

            if (world.getMarks().get(worker) == UnitMarks.STOPPER) {
                if (orders.findOrderType(worker) == shutdown) {
                    return;
                }

                world.getMarks().set(worker, UnitMarks.NONE);
            } else if (free == null && world.getMarks().get(worker) == UnitMarks.NONE && !world.isBuilding(worker)) {
                free = worker;
            }
        }

        Unit device = free != null && !world.getArmy().isThreatened() ? this.findDevice(world, free) : null;

        if (device != null && world.orderUnit(free, shutdown, device)) {
            world.getMarks().set(free, UnitMarks.STOPPER);
            world.getTally().count(ComputerDeed.SHUTDOWN);
        }
    }

    private @Nullable Unit findDevice(@NotNull ComputerWorld world, @NotNull Unit worker) {
        DeviceSystem devices = world.getGame().getSystem(DeviceSystem.KEY);
        VisibilitySystem visibility = world.getGame().getSystem(VisibilitySystem.KEY);
        List<Unit> captures = world.getMap().getCaptureDevices();
        Unit nearest = null;
        long nearestDistance = (long) DEVICE_REACH * DEVICE_REACH;

        for (int index = 0; index < captures.size(); index++) {
            Unit device = captures.get(index);
            long distance = IntegerMathUtils.getSquaredDistance(device.getPositionX(), device.getPositionY(), world.getHomeX(), world.getHomeY());

            boolean visible = visibility.isVisible(world.getPlayer(), device.getPositionX(), device.getPositionY());
            boolean explored = visibility.isExplored(world.getPlayer(), device.getPositionX(), device.getPositionY());

            if (!device.isInGame() || distance >= nearestDistance ||
                world.getMemory().sumVisibleStrength(device.getPositionX(), device.getPositionY(), DANGER_REACH) > 0) {
                continue;
            }

            if (visible ? devices.checkShutdown(worker, device).isAllowed() : !explored) {
                nearest         = device;
                nearestDistance = distance;
            }
        }

        return nearest;
    }
}
