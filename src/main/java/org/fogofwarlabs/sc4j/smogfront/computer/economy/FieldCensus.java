package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevel;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.MapKnowledge;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.ResourceField;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Counts, for each field of the map, the resource containers that are left, the workers of a computer player that work there, and whether
 * the player holds the field with a complete town hall. The parts that keep the economy share one census, which the economy part takes at
 * each decision.
 */
public final class FieldCensus {
    /**
     * The largest distance between a town hall and the middle of a field it holds, in world units.
     */
    public static final int HOLD_REACH = 520;
    /**
     * The distance from the middle of a field within which a remembered enemy structure keeps the player from taking the field, in world units.
     */
    private static final int ENEMY_REACH = 640;
    private static final int TENTH = 10;

    private final @NotNull List<@NotNull ResourceField> fields;

    private final int @NotNull [] containers;
    private final int @NotNull [] workers;
    private final boolean @NotNull [] held;
    private final int @NotNull [] refusedUntil;

    private final @NotNull MutablePoint place;

    private int capacity;

    /**
     * Creates a {@link FieldCensus} instance of the fields of a map.
     *
     * @param map what the player knows of the map
     */
    public FieldCensus(@NotNull MapKnowledge map) {
        this.fields = map.getFields();

        this.containers   = new int[this.fields.size()];
        this.workers      = new int[this.fields.size()];
        this.held         = new boolean[this.fields.size()];
        this.refusedUntil = new int[this.fields.size()];

        this.place = new MutablePoint();

        this.capacity = 0;
    }

    /**
     * @return the number of fields
     */
    public int getFieldCount() {
        return this.fields.size();
    }

    /**
     * @param index the index of the field
     * @return the field
     */
    public @NotNull ResourceField getField(int index) {
        return this.fields.get(index);
    }

    /**
     * @param index the index of the field
     * @return the number of containers the field has left; for a field the player holds, those that still hold resources
     */
    public int getContainers(int index) {
        return this.containers[index];
    }

    /**
     * @param index the index of the field
     * @return the number of workers of the player that work at the field
     */
    public int getWorkers(int index) {
        return this.workers[index];
    }

    /**
     * @param index the index of the field
     * @return {@code true} if a complete town hall of the player stands at the field, {@code false} otherwise
     */
    public boolean isHeld(int index) {
        return this.held[index];
    }

    /**
     * @return the number of fields the player holds that have containers left
     */
    public int getWorkingCount() {
        int count = 0;

        for (int index = 0; index < this.fields.size(); index++) {
            count += this.held[index] && this.containers[index] > 0 ? 1 : 0;
        }

        return count;
    }

    /**
     * @return the number of workers the fields the player holds take at the player's level
     */
    public int getCapacity() {
        return this.capacity;
    }

    /**
     * Returns the number of workers a field takes at a level.
     *
     * @param index the index of the field
     * @param level the level of the player
     * @return the number of workers
     */
    public int getCapacity(int index, @NotNull ComputerLevel level) {
        return (this.containers[index] * level.getWorkersPerHusk() + TENTH - 1) / TENTH;
    }


    /**
     * Finds the field nearest to a position.
     *
     * @param x     the x coordinate of the position
     * @param y     the y coordinate of the position
     * @param reach the largest distance of the middle of the field from the position, in world units
     * @return the index of the field, or {@code -1} if none lies in reach
     */
    public int findField(int x, int y, int reach) {
        int nearest = -1;
        long nearestDistance = (long) reach * reach;

        for (int index = 0; index < this.fields.size(); index++) {
            ResourceField field = this.fields.get(index);
            long distance = IntegerMathUtils.getSquaredDistance(field.getX(), field.getY(), x, y);

            if (distance <= nearestDistance) {
                nearest         = index;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    /**
     * Finds a container of a field that still holds resources.
     *
     * @param world  the world of the player
     * @param index  the index of the field
     * @param offset the number of containers to pass over first, which spreads workers over the containers
     * @return the container, or {@code null} if the field has none left
     */
    public @Nullable Unit findContainer(@NotNull ComputerWorld world, int index, int offset) {
        ResourceField field = this.fields.get(index);
        HarvestSystem harvest = world.getGame().getSystem(HarvestSystem.KEY);

        for (int step = 0; step < field.getContainerCount(); step++) {
            Unit unit = world.getPool().resolveEncoded(field.getContainer((step + Math.max(0, offset)) % field.getContainerCount()));

            if (unit != null && harvest.getResourceAmount(unit) > 0) {
                return unit;
            }
        }

        return null;
    }

    /**
     * Finds the field nearest to the player's home that has containers left, that no town hall of the player holds or heads for, that lies
     * no nearer to the enemy's start location than to the player's home, at which no other player starts, at which the player remembers no
     * enemy structure and which is not refused.
     *
     * @param world the world of the player
     * @return the index of the field, or {@code -1} if there is none
     */
    public int findFreeField(@NotNull ComputerWorld world) {
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);
        int nearest = -1;
        long nearestDistance = Long.MAX_VALUE;

        for (int index = 0; index < this.fields.size(); index++) {
            ResourceField field = this.fields.get(index);
            long distance = IntegerMathUtils.getSquaredDistance(field.getX(), field.getY(), world.getHomeX(), world.getHomeY());
            boolean foreign = field.getStartSlot() != ResourceField.NO_SLOT && world.isForeignStart(field.getStartSlot());
            long enemyDistance = IntegerMathUtils.getSquaredDistance(field.getX(), field.getY(), world.getEnemyX(), world.getEnemyY());

            if (foreign || this.containers[index] == 0 || this.refusedUntil[index] > world.getTick() || distance >= nearestDistance ||
                enemyDistance < distance || world.getMemory().findNearestStructure(field.getX(), field.getY(), 0, 0, 0, this.place) &&
                                            IntegerMathUtils.isWithinDistance(this.place.getX(), this.place.getY(), field.getX(), field.getY(), ENEMY_REACH)) {
                continue;
            }

            boolean taken = false;

            for (int base = 0; base < world.getBases().size(); base++) {
                Unit hall = world.getBases().get(base);

                taken |= IntegerMathUtils.isWithinDistance(hall.getPositionX(), hall.getPositionY(), field.getX(), field.getY(), HOLD_REACH);
            }

            for (int vehicle = 0; vehicle < world.getVehicles().size(); vehicle++) {
                Unit hall = world.getVehicles().get(vehicle);

                taken |= orders.findOrderType(hall) == world.getContent().getDeployAtOrder() &&
                         IntegerMathUtils.isWithinDistance(orders.getOrderTargetX(hall), orders.getOrderTargetY(hall),
                                                           field.getX(), field.getY(), HOLD_REACH);
            }

            if (!taken) {
                nearest         = index;
                nearestDistance = distance;
            }
        }

        return nearest;
    }


    /**
     * Keeps a field out of the free fields for a time, after a town hall ordered there was not placed.
     *
     * @param index the index of the field
     * @param until the tick from which the field is free again
     */
    public void refuse(int index, int until) {
        this.refusedUntil[index] = until;
    }

    /**
     * Takes the census for a decision.
     *
     * @param world the world of the player
     */
    public void update(@NotNull ComputerWorld world) {
        HarvestSystem harvest = world.getGame().getSystem(HarvestSystem.KEY);

        this.capacity = 0;

        for (int index = 0; index < this.fields.size(); index++) {
            ResourceField field = this.fields.get(index);

            this.containers[index] = 0;
            this.workers[index]    = 0;
            this.held[index]       = false;

            for (int depot = 0; depot < world.getDepots().size(); depot++) {
                Unit unit = world.getDepots().get(depot);

                if (IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), field.getX(), field.getY(), HOLD_REACH)) {
                    this.held[index] = true;
                }
            }

            for (int container = 0; container < field.getContainerCount(); container++) {
                Unit unit = world.getPool().resolveEncoded(field.getContainer(container));

                if (unit != null && (!this.held[index] || harvest.getResourceAmount(unit) > 0)) {
                    this.containers[index]++;
                }
            }

            if (this.held[index]) {
                this.capacity += this.getCapacity(index, world.getLevel());
            }
        }

        for (int index = 0; index < world.getWorkers().size(); index++) {
            Unit worker = world.getWorkers().get(index);
            Unit target = harvest.findGatherTarget(worker);
            int field = target != null ? this.findField(target.getPositionX(), target.getPositionY(), HOLD_REACH)
                                       : this.findField(worker.getPositionX(), worker.getPositionY(), HOLD_REACH);

            if (field >= 0) {
                this.workers[field]++;
            }
        }
    }


    /**
     * Mixes the ticks until which fields are refused into the hash.
     *
     * @param hash the hash being computed
     */
    public void contributeStateHash(@NotNull StateHash hash) {
        for (int index = 0; index < this.refusedUntil.length; index++) {
            hash.mix(this.refusedUntil[index]);
        }
    }

    /**
     * Writes the ticks until which fields are refused.
     *
     * @param writer the writer of the snapshot
     */
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        for (int index = 0; index < this.refusedUntil.length; index++) {
            writer.writeInt(this.refusedUntil[index]);
        }
    }

    /**
     * Reads the ticks until which fields are refused back.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early
     */
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        for (int index = 0; index < this.refusedUntil.length; index++) {
            this.refusedUntil[index] = reader.readInt();
        }
    }
}
