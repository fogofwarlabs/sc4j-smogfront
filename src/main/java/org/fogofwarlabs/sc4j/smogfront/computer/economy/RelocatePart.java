package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.ResearchSystem;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Moves the structures of a computer player whose faction packs them into vehicles. A vehicle that stands idle, because its site was taken
 * or its structure was packed, gets a new site: a town hall at the nearest free field, a capturing structure at a free device, any other
 * structure, and a town hall without a free field, behind the first base; a vehicle without a way or a site deploys where it stands. A vehicle that
 * stands on its way to its site gets another one. A town hall whose field is empty is packed when a free field is left and no enemy is at
 * the bases.
 */
public final class RelocatePart implements ComputerPart {
    private static final int BACK_REACH = 200;
    private static final int DEVICE_REACH = 2400;
    /**
     * The time a vehicle on its way to a site stands before it gets another site, in ticks.
     */
    private static final int STAND_TIME = 360;
    /**
     * The distance a vehicle on its way covers at least in that time, in world units.
     */
    private static final int STAND_SLACK = 24;
    /**
     * The time between two town halls packed, in ticks.
     */
    private static final int PACK_PAUSE = 3600;

    private static final int NO_VEHICLE = -1;

    private final @NotNull SiteOrders orders;
    private final @NotNull FieldCensus census;
    private final @NotNull MutablePoint site;

    private int watchedIndex;
    private int watchedX;
    private int watchedY;
    private int watchedTick;
    private int nextPackTick;

    /**
     * Creates a {@link RelocatePart} instance.
     *
     * @param orders the orders of the player's structures
     * @param census the census of the fields
     */
    public RelocatePart(@NotNull SiteOrders orders, @NotNull FieldCensus census) {
        this.orders = orders;
        this.census = census;
        this.site   = new MutablePoint();

        this.watchedIndex = NO_VEHICLE;
        this.watchedX     = 0;
        this.watchedY     = 0;
        this.watchedTick  = 0;
        this.nextPackTick = 0;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Sends each idle vehicle to a site, gives a vehicle that stands on its way another site, and packs a town hall whose field is empty.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);
        OrderType idle = world.getContent().getOrders().getType(StandardOrder.IDLE);

        for (int index = 0; index < world.getVehicles().size(); index++) {
            Unit vehicle = world.getVehicles().get(index);
            UnitType type = vehicle.findType();
            OrderType order = orders.findOrderType(vehicle);
            Blueprint blueprint = type != null ? world.getKit().findBlueprint(world.getCatalog().getMainType(type)) : null;

            if (blueprint == null || blueprint.getOrdered() != type || transformations.isTransforming(vehicle)) {
                continue;
            }

            boolean lost = world.getGame().getSystem(DeploySites.KEY).getRefusal(vehicle) == DeploySites.NO_WAY;

            if (order == world.getContent().getDeployAtOrder()) {
                this.watch(world, blueprint, vehicle, index);

                continue;
            }

            if (order != null && order != idle) {
                continue;
            }

            if (lost && this.deployInPlace(world, vehicle, type)) {
                continue;
            }

            boolean found = lost ? this.findNearSite(world, blueprint, vehicle) : this.findSite(world, blueprint, vehicle);

            if (!found || !world.order(vehicle, world.getContent().getDeployAtOrder(), this.site.getX(), this.site.getY())) {
                this.deployInPlace(world, vehicle, type);
            }
        }

        if (this.watchedIndex >= world.getVehicles().size()) {
            this.watchedIndex = NO_VEHICLE;
        }

        if (world.getLevel().isSkilled() && !world.getArmy().isThreatened() && world.getTick() >= this.nextPackTick) {
            this.packEmptyBase(world);
        }
    }


    /**
     * Mixes the state the part keeps between decisions into the hash.
     * <p>
     * Mixes the vehicle the part watches, the place it stood at, the tick of that and the tick from which a town hall is packed.
     *
     * @param hash the hash being computed
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash) {
        hash.mix(this.watchedIndex).mix(this.watchedX).mix(this.watchedY).mix(this.watchedTick).mix(this.nextPackTick);
    }

    /**
     * Writes the state the part keeps between decisions.
     * <p>
     * Writes the vehicle the part watches, the place it stood at, the tick of that and the tick from which a town hall is packed.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInt(this.watchedIndex);
        writer.writeInt(this.watchedX);
        writer.writeInt(this.watchedY);
        writer.writeInt(this.watchedTick);
        writer.writeInt(this.nextPackTick);
    }

    /**
     * Reads the state the part keeps between decisions back.
     * <p>
     * Reads the vehicle the part watches, the place it stood at, the tick of that and the tick from which a town hall is packed.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.watchedIndex = reader.readInt();
        this.watchedX     = reader.readInt();
        this.watchedY     = reader.readInt();
        this.watchedTick  = reader.readInt();
        this.nextPackTick = reader.readInt();
    }


    /**
     * Watches one vehicle on its way at a time, the vehicles in turn: a vehicle that has not moved for {@value #STAND_TIME} ticks gets the
     * site of {@link #findNearSite}. A town hall that does not get out of its base so stays there as a second place to make structures at.
     */
    private void watch(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit vehicle, int index) {
        int x = vehicle.getPositionX();
        int y = vehicle.getPositionY();

        if (this.watchedIndex == NO_VEHICLE || index != this.watchedIndex && world.getTick() - this.watchedTick >= 2 * STAND_TIME) {
            this.watchedIndex = index;
            this.watchedX     = x;
            this.watchedY     = y;
            this.watchedTick  = world.getTick();

            return;
        }

        if (index != this.watchedIndex || world.getTick() - this.watchedTick < STAND_TIME) {
            return;
        }

        boolean standing = IntegerMathUtils.isWithinDistance(x, y, this.watchedX, this.watchedY, STAND_SLACK);

        this.watchedIndex = NO_VEHICLE;

        if (standing && this.findNearSite(world, blueprint, vehicle)) {
            world.order(vehicle, world.getContent().getDeployAtOrder(), this.site.getX(), this.site.getY());
        }
    }

    /**
     * Deploys a vehicle where it stands, for a vehicle that finds no way or no site to go to.
     */
    private boolean deployInPlace(@NotNull ComputerWorld world, @NotNull Unit vehicle, @NotNull UnitType type) {
        OrderType deploy = world.getCatalog().findDeployOrder(type);

        return deploy != null && world.orderPlain(vehicle, deploy);
    }

    /**
     * Finds the site for a vehicle that does not get to the site it was sent to: the site nearest to the place it stands at that the rules
     * take, or for a capturing structure the site a new search finds.
     */
    private boolean findNearSite(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit vehicle) {
        if (blueprint == world.getKit().getCaptureIncome()) {
            return this.findSite(world, blueprint, vehicle);
        }

        return this.orders.getPlanner().findStandSite(world, blueprint, vehicle, vehicle.getPositionX(), vehicle.getPositionY(), this.site);
    }

    private boolean findSite(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit vehicle) {
        FactionKit kit = world.getKit();
        SitePlanner planner = this.orders.getPlanner();

        if (blueprint.getStructure() == kit.getTownHall()) {
            int field = this.census.findFreeField(world);

            if (field >= 0 && planner.findHallSite(world, blueprint, vehicle, this.census.getField(field), this.site)) {
                return true;
            }
        } else if (blueprint == kit.getCaptureIncome()) {
            Unit device = this.findDevice(world);

            return device != null && planner.findCaptureSite(world, blueprint, vehicle, device, this.site);
        }

        return planner.findSite(world, blueprint, vehicle, world.getHomeX(), world.getHomeY(),
                                this.orders.getFrontX(world, world.getHomeX(), world.getHomeY(), -BACK_REACH),
                                this.orders.getFrontY(world, world.getHomeX(), world.getHomeY(), -BACK_REACH), kit.getLaneWidth(), this.site);
    }

    private @Nullable Unit findDevice(@NotNull ComputerWorld world) {
        DeviceSystem devices = world.getGame().getSystem(DeviceSystem.KEY);
        VisibilitySystem visibility = world.getGame().getSystem(VisibilitySystem.KEY);
        List<Unit> captures = world.getMap().getCaptureDevices();
        Unit nearest = null;
        long nearestDistance = (long) DEVICE_REACH * DEVICE_REACH;

        for (int index = 0; index < captures.size(); index++) {
            Unit device = captures.get(index);
            long distance = IntegerMathUtils.getSquaredDistance(device.getPositionX(), device.getPositionY(), world.getHomeX(), world.getHomeY());
            boolean seen = visibility.isVisible(world.getPlayer(), device.getPositionX(), device.getPositionY());

            if (device.isInGame() && distance < nearestDistance && !(seen && devices.findHolder(device) != null)) {
                nearest         = device;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    private void packEmptyBase(@NotNull ComputerWorld world) {
        ProductionSystem production = world.getGame().getSystem(ProductionSystem.KEY);
        ResearchSystem research = world.getGame().getSystem(ResearchSystem.KEY);
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);
        UnitType hall = world.getKit().getTownHall();

        if (this.census.findFreeField(world) < 0 || world.getOwned(hall) != world.getCompleted(hall)) {
            return;
        }

        for (int index = 0; index < world.getDepots().size(); index++) {
            if (transformations.isTransforming(world.getDepots().get(index))) {
                return;
            }
        }

        for (int index = 0; index < world.getDepots().size(); index++) {
            Unit depot = world.getDepots().get(index);
            UnitType type = depot.findType();
            OrderType pack = type != null ? world.getCatalog().findPackOrder(type) : null;
            int field = this.census.findField(depot.getPositionX(), depot.getPositionY(), FieldCensus.HOLD_REACH);

            if (pack == null || field < 0 || this.census.getContainers(field) > 0 || production.getQueueLength(depot) > 0 ||
                research.isResearching(depot) || !ModeUtils.checkOrder(world.getGame(), depot, pack).isAllowed()) {
                continue;
            }

            if (world.orderPlain(depot, pack)) {
                this.nextPackTick = world.getTick() + PACK_PAUSE;

                world.getTally().count(ComputerDeed.RELOCATION);

                return;
            }
        }
    }
}
