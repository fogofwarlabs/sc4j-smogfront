package org.fogofwarlabs.sc4j.smogfront.computer.ability;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Lifts wrecks with the transports of a computer player that lift them, at a level that plays with skill. The part marks such a transport
 * as a carrier, so that the army leaves it at home, and sends it, while it has no lift order, to hand in the wreck it holds or to lift the
 * visible wreck nearest to a base of the player within {@value #WRECK_REACH} world units that no enemy army unit is near and no other
 * transport of the player goes for. The lift order hands the wreck in at a drop-off by the rules of the game.
 */
public final class LiftPart implements ComputerPart {
    /**
     * The distance from a base within which a wreck is lifted, in world units.
     */
    private static final int WRECK_REACH = 1600;
    /**
     * The distance from a wreck within which a visible enemy army unit keeps the transports away, in world units.
     */
    private static final int DANGER_REACH = 480;

    /**
     * Creates a {@link LiftPart} instance.
     */
    public LiftPart() {
    }

    /**
     * Decides and gives the commands of the part's job.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        WreckLiftSystem lifts = world.getGame().getSystem(WreckLiftSystem.KEY);
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        OrderType lift = lifts.getLiftOrder();

        if (!world.getLevel().isSkilled()) {
            return;
        }

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();

            if (type == null || !unit.isComplete() || !lifts.canLift(type)) {
                continue;
            }

            world.getMarks().set(unit, UnitMarks.CARRIER);

            if (orders.findOrderType(unit) == lift) {
                continue;
            }

            if (lifts.findLiftedType(unit) != null) {
                Unit depot = lifts.findDepot(unit);

                if (depot != null) {
                    world.orderUnit(unit, lift, depot);
                }

                continue;
            }

            Unit wreck = this.findWreck(world, lift);

            if (wreck != null && world.orderUnit(unit, lift, wreck)) {
                world.getTally().count(ComputerDeed.LIFT);
            }
        }
    }

    private @Nullable Unit findWreck(@NotNull ComputerWorld world, @NotNull OrderType lift) {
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

            if (distance < nearestDistance && !this.isClaimed(world, lift, unit) &&
                world.getMemory().sumVisibleStrength(unit.getPositionX(), unit.getPositionY(), DANGER_REACH) == 0) {
                nearest         = unit;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    private boolean isClaimed(@NotNull ComputerWorld world, @NotNull OrderType lift, @NotNull Unit wreck) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);

            if (orders.findOrderType(unit) == lift && orders.findOrderTargetUnit(unit) == wreck) {
                return true;
            }
        }

        return false;
    }

    private long measureBaseDistance(@NotNull ComputerWorld world, @NotNull Unit unit) {
        long nearest = Long.MAX_VALUE;

        for (int index = 0; index < world.getBases().size(); index++) {
            Unit base = world.getBases().get(index);

            nearest = Math.min(nearest, IntegerMathUtils.getSquaredDistance(base.getPositionX(), base.getPositionY(),
                                                                            unit.getPositionX(), unit.getPositionY()));
        }

        return nearest;
    }
}
