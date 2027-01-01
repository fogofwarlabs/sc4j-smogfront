package org.fogofwarlabs.sc4j.smogfront.computer.army;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.*;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.ResourceField;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Scouts for a computer player. The first scout is a fast army unit or, without one, a worker that walks to the enemy's start location and
 * comes back to work. A level that adapts scouts on: its scout also looks at the fields around the enemy, nearest first, and after a pause
 * a fast army unit goes again; a worker never goes again.
 */
public final class ScoutPart implements ComputerPart {
    private static final int ARRIVAL_REACH = 220;
    private static final int HEADING_SLACK = 120;

    /**
     * The number of ticks between the end of a scouting trip and the next, at a level that adapts.
     */
    private static final int SCOUT_PAUSE = 2700;
    private static final int NEVER = Integer.MAX_VALUE;

    /**
     * The number of fields a scout of a level that adapts looks at.
     */
    private static final int FIELD_LEGS = 3;

    private int nextScoutTick;
    private int leg;
    private boolean scouting;

    private int legX;
    private int legY;

    /**
     * Creates a {@link ScoutPart} instance that sends its first scout at the tick of the player's level.
     *
     * @param level the level of the player
     */
    public ScoutPart(@NotNull ComputerLevel level) {
        this.nextScoutTick = level.isSkilled() ? level.getScoutTick() : NEVER;
        this.leg           = 0;
        this.scouting      = false;

        this.legX = 0;
        this.legY = 0;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Sends a scout when one is due and leads the scout that is out from leg to leg.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        Unit scout = this.findScout(world);

        if (scout == null) {
            if (this.scouting) {
                this.finish(world);
            }

            if (world.getTick() >= this.nextScoutTick) {
                this.send(world);
            }

            return;
        }

        int legs = world.getLevel().isAdapting() ? 1 + FIELD_LEGS : 1;
        boolean found = this.findLeg(world, this.leg);
        VisibilitySystem visibility = world.getGame().getSystem(VisibilitySystem.KEY);

        while (found && this.leg < legs && this.isSeen(world, visibility, scout)) {
            this.leg++;

            found = this.findLeg(world, this.leg);
        }

        if (!found || this.leg >= legs) {
            world.order(scout, world.getContent().getOrders().getType(StandardOrder.MOVE), world.getArmy().getRallyX(), world.getArmy().getRallyY());
            world.getMarks().set(scout, UnitMarks.NONE);

            this.finish(world);

            return;
        }

        OrderType move = world.getContent().getOrders().getType(StandardOrder.MOVE);

        if (!world.isHeading(scout, move, this.legX, this.legY, HEADING_SLACK)) {
            world.order(scout, move, this.legX, this.legY);
        }
    }

    private boolean isSeen(@NotNull ComputerWorld world, @NotNull VisibilitySystem visibility, @NotNull Unit scout) {
        return visibility.isVisible(world.getPlayer(), this.legX, this.legY) ||
               IntegerMathUtils.isWithinDistance(scout.getPositionX(), scout.getPositionY(), this.legX, this.legY, ARRIVAL_REACH);
    }

    /**
     * Finds the place of a leg: the enemy's start location first, then the fields in the order of their distance from it, the field at the
     * start location itself left out.
     */
    private boolean findLeg(@NotNull ComputerWorld world, int index) {
        List<ResourceField> fields = world.getMap().getFields();
        long passed = -1;

        this.legX = world.getEnemyX();
        this.legY = world.getEnemyY();

        for (int step = 0; step <= index; step++) {
            ResourceField next = null;
            long nextDistance = Long.MAX_VALUE;

            for (int field = 0; field < fields.size(); field++) {
                long distance = IntegerMathUtils.getSquaredDistance(fields.get(field).getX(), fields.get(field).getY(),
                                                                    world.getEnemyX(), world.getEnemyY());

                if (distance > passed && distance < nextDistance) {
                    next         = fields.get(field);
                    nextDistance = distance;
                }
            }

            if (next == null) {
                return step == 0 && index == 0;
            }

            passed = nextDistance;

            if (step > 0) {
                this.legX = next.getX();
                this.legY = next.getY();
            }
        }

        return true;
    }

    private @Nullable Unit findScout(@NotNull ComputerWorld world) {
        for (int index = 0; index < world.getUnits().size(); index++) {
            if (world.getMarks().get(world.getUnits().get(index)) == UnitMarks.SCOUT) {
                return world.getUnits().get(index);
            }
        }

        return null;
    }

    private void send(@NotNull ComputerWorld world) {
        UnitType raider = world.getKit().getRaiderType();
        HarvestSystem harvest = world.getGame().getSystem(HarvestSystem.KEY);
        Unit scout = null;

        for (int index = 0; index < world.getSoldiers().size() && raider != null && scout == null; index++) {
            Unit unit = world.getSoldiers().get(index);

            if (unit.findType() == raider && world.getMarks().get(unit) == UnitMarks.NONE) {
                scout = unit;
            }
        }

        for (int index = 0; index < world.getWorkers().size() && scout == null && world.getTally().getCount(ComputerDeed.SCOUT) == 0; index++) {
            Unit unit = world.getWorkers().get(index);

            if (world.getMarks().get(unit) == UnitMarks.NONE && !world.isBuilding(unit) && harvest.getCarriedAmount(unit) == 0) {
                scout = unit;
            }
        }

        if (scout == null) {
            return;
        }

        world.getMarks().set(scout, UnitMarks.SCOUT);
        world.getTally().count(ComputerDeed.SCOUT);

        this.leg      = 0;
        this.scouting = true;
    }

    private void finish(@NotNull ComputerWorld world) {
        this.scouting      = false;
        this.nextScoutTick = world.getLevel().isAdapting() ? world.getTick() + SCOUT_PAUSE : NEVER;
    }

    /**
     * Mixes the state the part keeps between decisions into the hash.
     * <p>
     * Mixes the tick of the next scout, the leg of the scout that is out and whether one is out.
     *
     * @param hash the hash being computed
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash) {
        hash.mix(this.nextScoutTick).mix(this.leg).mixBoolean(this.scouting);
    }

    /**
     * Writes the state the part keeps between decisions.
     * <p>
     * Writes the tick of the next scout, the leg of the scout that is out and whether one is out.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInt(this.nextScoutTick);
        writer.writeInt(this.leg);
        writer.writeBoolean(this.scouting);
    }

    /**
     * Reads the state the part keeps between decisions back.
     * <p>
     * Reads the tick of the next scout, the leg of the scout that is out and whether one is out.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.nextScoutTick = reader.readInt();
        this.leg           = reader.readInt();
        this.scouting      = reader.readBoolean();
    }
}
