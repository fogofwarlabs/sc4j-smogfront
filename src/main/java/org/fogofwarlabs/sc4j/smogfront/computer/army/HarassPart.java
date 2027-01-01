package org.fogofwarlabs.sc4j.smogfront.computer.army;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.ResourceField;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;

/**
 * Raids for a computer player whose level harasses. A squad of the faction's raider unit type runs to the field at the enemy's start
 * location and fights the workers there; a faction without raider sends its basic army unit type against a remembered enemy structure away
 * from the enemy's start location. A squad sets out only while the army attacks and is worth {@value #SURPLUS_PERCENT} percent of the enemy
 * army the player remembers. The squad leaves when the enemy it sees is stronger, and the units join the army again.
 */
public final class HarassPart implements ComputerPart {
    private static final int IDLE = 0;
    private static final int RAIDING = 1;
    private static final int LEAVING = 2;

    private static final int SQUAD_SIZE = 4;
    /**
     * The number of army units the player has at least before it sends a squad.
     */
    private static final int ARMY_SIZE = 8;

    private static final int FIRST_RAID_TICK = 3600;
    private static final int RAID_PAUSE = 1800;
    private static final int RAID_TIME = 2400;

    private static final int FIGHT_REACH = 300;
    private static final int DANGER_REACH = 420;
    private static final int HOME_REACH = 320;
    /**
     * The distance from the enemy's start location beyond which an enemy structure is an outpost, in world units.
     */
    private static final int OUTPOST_REACH = 800;
    private static final int HEADING_SLACK = 120;

    /**
     * The share of its own strength the enemy a squad sees may have before the squad leaves, in percent.
     */
    private static final int DANGER_PERCENT = 130;
    private static final int SURPLUS_PERCENT = 150;
    private static final int PERCENT = 100;

    private final @NotNull MutablePoint place;

    private int phase;
    private int phaseTick;
    private int targetX;
    private int targetY;

    /**
     * Creates a {@link HarassPart} instance without raid.
     */
    public HarassPart() {
        this.place = new MutablePoint();

        this.phase     = IDLE;
        this.phaseTick = FIRST_RAID_TICK - RAID_PAUSE;
        this.targetX   = 0;
        this.targetY   = 0;
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Starts a raid when one is due and leads the squad that is out.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        if (!world.getLevel().isHarassing()) {
            return;
        }

        if (this.phase == IDLE) {
            if (world.getTick() - this.phaseTick >= RAID_PAUSE && !world.getArmy().isThreatened() && this.isAhead(world)) {
                this.start(world);
            }

            return;
        }

        StandardOrders orders = world.getContent().getOrders();
        ArmyStatus army = world.getArmy();
        long sumX = 0;
        long sumY = 0;
        int count = 0;
        int strength = 0;

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();

            if (type != null && world.getMarks().get(unit) == UnitMarks.RAIDER) {
                sumX += unit.getPositionX();
                sumY += unit.getPositionY();
                strength += world.getCatalog().getValue(type) * world.getHitPointPercent(unit) / PERCENT;

                count++;
            }
        }

        if (count == 0) {
            this.setPhase(world, IDLE);

            return;
        }

        int centerX = (int) (sumX / count);
        int centerY = (int) (sumY / count);
        boolean danger = world.getMemory().sumVisibleStrength(centerX, centerY, DANGER_REACH) * PERCENT > strength * DANGER_PERCENT;

        if (this.phase == RAIDING && (danger || world.getTick() - this.phaseTick > RAID_TIME)) {
            this.setPhase(world, LEAVING);
        }

        boolean home = IntegerMathUtils.isWithinDistance(centerX, centerY, army.getRallyX(), army.getRallyY(), HOME_REACH);
        boolean near = IntegerMathUtils.isWithinDistance(centerX, centerY, this.targetX, this.targetY, FIGHT_REACH);

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);

            if (world.getMarks().get(unit) != UnitMarks.RAIDER) {
                continue;
            }

            if (this.phase == LEAVING && home) {
                world.getMarks().set(unit, UnitMarks.NONE);
            } else if (this.phase == LEAVING) {
                this.send(world, unit, orders.getType(StandardOrder.MOVE), army.getRallyX(), army.getRallyY());
            } else {
                this.send(world, unit, orders.getType(near ? StandardOrder.ATTACK_MOVE : StandardOrder.MOVE), this.targetX, this.targetY);
            }
        }

        if (this.phase == LEAVING && home) {
            this.setPhase(world, IDLE);
        }
    }

    private void send(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType order, int x, int y) {
        if (!world.isHeading(unit, order, x, y, HEADING_SLACK) &&
            !IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), x, y, HEADING_SLACK)) {
            world.order(unit, order, x, y);
        }
    }

    private void setPhase(@NotNull ComputerWorld world, int phase) {
        this.phase     = phase;
        this.phaseTick = world.getTick();
    }

    private void start(@NotNull ComputerWorld world) {
        FactionKit kit = world.getKit();
        UnitType raider = kit.getRaiderType();
        UnitType type = raider != null ? raider : kit.getBasicArmyType();
        ResourceField field = world.getMap().findNearestField(world.getEnemyX(), world.getEnemyY());

        if (type == null || world.getSoldiers().size() < ARMY_SIZE) {
            return;
        }

        if (world.getMemory().findNearestStructure(world.getHomeX(), world.getHomeY(), OUTPOST_REACH,
                                                   world.getEnemyX(), world.getEnemyY(), this.place)) {
            this.targetX = this.place.getX();
            this.targetY = this.place.getY();
        } else if (raider != null && field != null) {
            this.targetX = field.getX();
            this.targetY = field.getY();
        } else {
            return;
        }

        int free = 0;

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);

            free += unit.findType() == type && world.getMarks().get(unit) == UnitMarks.NONE ? 1 : 0;
        }

        if (free < SQUAD_SIZE) {
            return;
        }

        free = SQUAD_SIZE;

        for (int index = 0; index < world.getSoldiers().size() && free > 0; index++) {
            Unit unit = world.getSoldiers().get(index);

            if (unit.findType() == type && world.getMarks().get(unit) == UnitMarks.NONE) {
                world.getMarks().set(unit, UnitMarks.RAIDER);

                free--;
            }
        }

        world.getTally().count(ComputerDeed.HARASS);

        this.setPhase(world, RAIDING);
    }

    /**
     * Checks whether the army attacks and is worth at least {@value #SURPLUS_PERCENT} percent of the enemy army the player remembers, so that
     * the enemy army is held at the front and the army can spare a squad.
     */
    private boolean isAhead(@NotNull ComputerWorld world) {
        ArmyStatus army = world.getArmy();
        int enemy = world.getMemory().getArmyStrength();

        return army.getStance() == ArmyStatus.ATTACK && army.getStrength() * PERCENT >= enemy * SURPLUS_PERCENT;
    }

    /**
     * Mixes the state the part keeps between decisions into the hash.
     * <p>
     * Mixes the phase of the raid, the tick of the phase and the target.
     *
     * @param hash the hash being computed
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash) {
        hash.mix(this.phase).mix(this.phaseTick).mix(this.targetX).mix(this.targetY);
    }

    /**
     * Writes the state the part keeps between decisions.
     * <p>
     * Writes the phase of the raid, the tick of the phase and the target.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInt(this.phase);
        writer.writeInt(this.phaseTick);
        writer.writeInt(this.targetX);
        writer.writeInt(this.targetY);
    }

    /**
     * Reads the state the part keeps between decisions back.
     * <p>
     * Reads the phase of the raid, the tick of the phase and the target.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.phase     = reader.readInt();
        this.phaseTick = reader.readInt();
        this.targetX   = reader.readInt();
        this.targetY   = reader.readInt();
    }
}
