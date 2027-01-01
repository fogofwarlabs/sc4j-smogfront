package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.CapacityKind;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontRules;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps the supply of a computer player ahead of its need: orders a supply structure at the first base, or at another base when the first
 * has no site left, when the supply in use comes within the level's margin of the supply the player has and has ordered. Every level keeps
 * the supply of its largest army unit free. The margin grows with the bases, the producers and a supply structure made as a vehicle once
 * the player has a complete army producer, and is the level's margin alone before.
 */
public final class SupplyPart implements ComputerPart {
    /**
     * The supply a level with a margin keeps free for each complete producer of army units.
     */
    private static final int PRODUCER_MARGIN = 2;
    /**
     * The supply a level with a margin keeps free beyond it when its supply structure is made as a vehicle, which waits for its turn at the
     * town hall and drives to its site.
     */
    private static final int VEHICLE_MARGIN = 4;

    private final @NotNull SiteOrders orders;

    /**
     * Creates a {@link SupplyPart} instance.
     *
     * @param orders the orders of the player's structures
     */
    public SupplyPart(@NotNull SiteOrders orders) {
        this.orders = orders;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Orders a supply structure, or saves its cost, when the supply runs short.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        FactionKit kit = world.getKit();
        UnitType provider = kit.getSupplyProvider();
        Blueprint blueprint = provider != null ? kit.findBlueprint(provider) : null;
        Blueprint hall = kit.findBlueprint(kit.getTownHall());
        CapacityKind supply = world.getContent().getSupply();
        int provided = world.getSupplyProvided();

        if (blueprint == null || this.orders.isPaused(world) || world.getBases().isEmpty() || provided >= SmogfrontRules.SUPPLY_LIMIT) {
            return;
        }

        int pending = (world.countPlanned(blueprint) - this.countProviding(world, blueprint.getStructure())) *
                      world.getCatalog().getTable().get(UnitProperties.CAPACITY_PROVIDED, blueprint.getStructure(), supply);
        int producers = this.countProducers(world);
        int margin = world.getLevel().getSupplyMargin();

        if (hall != null) {
            pending += (world.getOwned(hall.getStructure()) - this.countProviding(world, hall.getStructure()) - this.countStranded(world, hall)) *
                       world.getCatalog().getTable().get(UnitProperties.CAPACITY_PROVIDED, hall.getStructure(), supply);
        }

        if (margin > 0 && producers > 0) {
            margin += world.getBases().size() + producers * PRODUCER_MARGIN;
            margin += blueprint.isVehicle() ? VEHICLE_MARGIN : 0;
        }

        if (world.getSupplyUsed() + Math.max(margin, this.measureLargestUnit(world)) <= provided + pending) {
            return;
        }

        if (this.orders.pursue(world, blueprint, world.getHomeX(), world.getHomeY(), world.getHomeX(), world.getHomeY())) {
            return;
        }

        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);

            if (this.orders.pursue(world, blueprint, base.getPositionX(), base.getPositionY(), base.getPositionX(), base.getPositionY())) {
                return;
            }
        }
    }


    /**
     * Counts the units of a structure's family that give their supply: the complete units whose own type provides supply, such as a
     * finished building or a vehicle that gives its supply packed.
     */
    private int countProviding(@NotNull ComputerWorld world, @NotNull UnitType structure) {
        UnitCatalog catalog = world.getCatalog();
        CapacityKind supply = world.getContent().getSupply();
        int count = 0;

        for (int index = 0; index < world.getUnits().size(); index++) {
            Unit unit = world.getUnits().get(index);
            UnitType type = unit.findType();

            if (type != null && unit.isComplete() && catalog.getMainType(type) == structure &&
                catalog.getTable().get(UnitProperties.CAPACITY_PROVIDED, type, supply) > 0) {
                count++;
            }
        }

        return count;
    }

    /**
     * Counts the vehicles of a structure that stand idle: they have no site to go to, so the supply of their structure is not on its way.
     */
    private int countStranded(@NotNull ComputerWorld world, @NotNull Blueprint blueprint) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);
        OrderType idle = world.getContent().getOrders().getType(StandardOrder.IDLE);
        int count = 0;

        for (int index = 0; blueprint.isVehicle() && index < world.getVehicles().size(); index++) {
            Unit vehicle = world.getVehicles().get(index);

            if (vehicle.findType() == blueprint.getOrdered() && orders.findOrderType(vehicle) == idle && !transformations.isTransforming(vehicle)) {
                count++;
            }
        }

        return count;
    }

    private int countProducers(@NotNull ComputerWorld world) {
        int count = 0;

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit structure = world.getStructures().get(index);
            UnitType type = structure.findType();

            count += type != null && structure.isComplete() && world.getKit().isArmyProducer(type) ? 1 : 0;
        }

        return count;
    }

    /**
     * Returns the supply the largest army unit of the faction takes, which the player needs free at least to train on.
     */
    private int measureLargestUnit(@NotNull ComputerWorld world) {
        UnitCatalog catalog = world.getCatalog();
        CapacityKind supply = world.getContent().getSupply();
        int largest = 0;

        for (int index = 0; index < catalog.getTypes().size(); index++) {
            UnitType type = catalog.getTypes().get(index);

            if (world.getKit().getRole(type) != null) {
                largest = Math.max(largest, catalog.getTable().get(UnitProperties.CAPACITY_USED, type, supply));
            }
        }

        return largest;
    }
}
