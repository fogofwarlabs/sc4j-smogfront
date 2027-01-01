package org.fogofwarlabs.sc4j.smogfront.device;

import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.smogfront.work.ApproachState;
import org.fogofwarlabs.sc4j.smogfront.work.WorkPlaces;
import org.jetbrains.annotations.NotNull;

/**
 * Walks a worker to a device and lets it work there until the device is shut down: the behavior of the shutdown order
 * ({@link DeviceSystem#getShutdownOrder()}), whose target is the device.
 * <p>
 * The worker walks to its place at the side of the device it comes from ({@link WorkPlaces}) and loses the time it has worked while it
 * walks; at its place it works ({@link DeviceSystem#work}). The order ends when the device is shut down, when the worker may not shut it
 * down ({@link DeviceSystem#checkShutdown}) or when there is no way to the device.
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class ShutdownBehavior implements OrderBehavior<OrderContext> {
    /**
     * Creates a {@link ShutdownBehavior} instance.
     */
    public ShutdownBehavior() {
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Clears the time the worker has worked and forgets the worker's place.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();

        game.getSystem(DeviceSystem.KEY).clearWork(unit);
        game.getSystem(WorkPlaces.KEY).reset(unit);
    }

    /**
     * Runs the order of one unit for one tick.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        Game game = context.getGame();
        DeviceSystem devices = game.getSystem(DeviceSystem.KEY);
        Unit device = context.getOrders().findOrderTargetUnit(unit);

        if (device == null || !devices.checkShutdown(unit, device).isAllowed()) {
            this.end(context, devices, unit);

            return;
        }

        ApproachState state = game.getSystem(WorkPlaces.KEY).walk(unit, device);

        if (state == ApproachState.WALKING) {
            devices.clearWork(unit);
        } else if (state == ApproachState.NO_WAY || devices.work(unit, device)) {
            this.end(context, devices, unit);
        }
    }

    private void end(@NotNull OrderContext context, @NotNull DeviceSystem devices, @NotNull Unit unit) {
        devices.clearWork(unit);
        context.getOrders().finishOrder(unit);
    }
}
