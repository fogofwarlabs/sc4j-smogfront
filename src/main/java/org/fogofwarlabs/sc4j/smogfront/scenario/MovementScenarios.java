package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementFlag;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * The situations of the scenario task that show how ground units find their way past buildings, Husks and standing units: 12 Wardens through
 * a row of buildings with gaps between them ({@code base-pass}), 12 Wardens to a point beside a building ({@code beside-building}), 8 Tenders
 * that gather at a Husk field while 12 Wardens cross it ({@code husk-field}), a Tender past a set up Zenith and two idle Wardens
 * ({@code zenith-pass}) and Tenders that take every free place of the unit pool ({@code full-pool}).
 * <p>
 * Every situation but the last reports the longest time a unit made no progress: the most ticks in a row a unit that heads for its destination
 * ({@link MovementFlag#ACCELERATING}) did not come {@value #PROGRESS} world units nearer to it than it ever was since it got that destination.
 */
final class MovementScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("base-pass", "beside-building", "husk-field", "zenith-pass", "full-pool");

    private static final int GROUP_SIZE = 12;
    private static final int GROUP_ROW = 4;
    private static final int GROUP_STEP = 40;

    private static final int START_TICKS = 5;
    private static final int REST_TICKS = 40;
    private static final int MOVE_TICKS = 1500;

    private static final int NEAR = 160;
    private static final int PROGRESS = 8;
    private static final int HALF = 2;

    private static final int PASS_START_X = 1000;
    private static final int PASS_START_Y = 1140;
    private static final int PASS_TARGET_X = 1800;
    private static final int PASS_TARGET_Y = 1200;
    private static final int PASS_WALL_X = 1400;
    private static final int PASS_WALL_Y = 900;
    private static final int PASS_WALL_STEP = 128;
    private static final int PASS_WALL_SIZE = 5;

    private static final int BESIDE_X = 1400;
    private static final int BESIDE_Y = 1150;
    private static final int BESIDE_START_X = 900;
    private static final int BESIDE_GAP = 24;

    private static final int FIELD_WORKERS = 8;
    private static final int FIELD_WORKER_X = 560;
    private static final int FIELD_WORKER_Y = 560;
    private static final int FIELD_WORKER_STEP = 30;
    private static final int FIELD_RANGE = 2000;
    private static final int FIELD_ARMY_TICK = 300;
    private static final int FIELD_ARMY_X = 760;
    private static final int FIELD_ARMY_Y = 240;
    private static final int FIELD_TARGET_X = 240;
    private static final int FIELD_TARGET_Y = 760;
    private static final int FIELD_TICKS = 2400;

    private static final int ZENITH_X = 1400;
    private static final int ZENITH_Y = 1150;
    private static final int ZENITH_GUARD = 80;
    private static final int ZENITH_START_X = 1100;
    private static final int ZENITH_TARGET_X = 1700;

    private static final int FULL_X = 900;
    private static final int FULL_Y = 1000;
    private static final int FULL_ROW = 40;
    private static final int FULL_STEP = 30;
    private static final int FULL_TICKS = 20;

    /**
     * Watches a list of units tick by tick: the ticks in a row no unit moved, and the most ticks in a row one unit that heads for its
     * destination did not come {@value #PROGRESS} world units nearer to it than it ever was since it got that destination.
     */
    private static final class ProgressWatch {
        private final @NotNull ScenarioField field;
        private final @NotNull List<@NotNull Unit> units;

        private final int @NotNull [] lastX;
        private final int @NotNull [] lastY;
        private final int @NotNull [] destinationX;
        private final int @NotNull [] destinationY;
        private final int @NotNull [] nearest;
        private final int @NotNull [] waitTicks;

        private int longest;
        private int groupStill;

        /**
         * Creates a {@link ProgressWatch} instance that starts at the units' current positions.
         *
         * @param field the field of the game
         * @param units the watched units
         */
        ProgressWatch(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> units) {
            this.field = field;
            this.units = units;

            this.lastX        = new int[units.size()];
            this.lastY        = new int[units.size()];
            this.destinationX = new int[units.size()];
            this.destinationY = new int[units.size()];
            this.nearest      = new int[units.size()];
            this.waitTicks    = new int[units.size()];

            this.longest    = 0;
            this.groupStill = 0;

            for (int index = 0; index < units.size(); index++) {
                this.lastX[index] = units.get(index).getPositionX();
                this.lastY[index] = units.get(index).getPositionY();
            }
        }

        /**
         * @return the ticks in a row no unit moved
         */
        int getStillTicks() {
            return this.groupStill;
        }

        /**
         * @return the most ticks in a row one unit that heads for its destination did not come nearer to it
         */
        int getLongest() {
            return this.longest;
        }


        /**
         * Runs the game until no unit moved for {@value #REST_TICKS} ticks in a row.
         *
         * @param limit the most ticks to run
         * @return the ticks until the units came to rest, {@code -1} if they did not within the limit
         */
        int runUntilRest(int limit) {
            for (int tick = 1; tick <= limit; tick++) {
                this.field.run(1);
                this.observe();

                if (this.groupStill >= REST_TICKS) {
                    return tick - REST_TICKS;
                }
            }

            return -1;
        }

        /**
         * Notes the positions of the units after a tick.
         */
        void observe() {
            MovementSystem movement = this.field.getGame().getSystem(MovementSystem.KEY);
            MotionState motion = movement.requireMotionState();
            boolean moved = false;

            for (int index = 0; index < this.units.size(); index++) {
                Unit unit = this.units.get(index);
                int x = motion.getMovementDestinationX(unit);
                int y = motion.getMovementDestinationY(unit);
                int distance = Math.max(Math.abs(x - unit.getPositionX()), Math.abs(y - unit.getPositionY()));

                moved = moved || unit.getPositionX() != this.lastX[index] || unit.getPositionY() != this.lastY[index];

                if (x != this.destinationX[index] || y != this.destinationY[index] || distance <= this.nearest[index] - PROGRESS) {
                    this.destinationX[index] = x;
                    this.destinationY[index] = y;
                    this.nearest[index]      = distance;
                    this.waitTicks[index]    = 0;
                } else if (unit.isInGame() && !movement.isAtDestination(unit) &&
                           motion.getMovementFlags(unit).contains(MovementFlag.ACCELERATING)) {
                    this.waitTicks[index]++;
                } else {
                    this.waitTicks[index] = 0;
                }

                this.longest      = Math.max(this.longest, this.waitTicks[index]);
                this.lastX[index] = unit.getPositionX();
                this.lastY[index] = unit.getPositionY();
            }

            this.groupStill = moved ? 0 : this.groupStill + 1;
        }
    }


    private final @NotNull SmogfrontContent content;

    /**
     * Creates a {@link MovementScenarios} instance.
     *
     * @param content the game's content
     */
    MovementScenarios(@NotNull SmogfrontContent content) {
        this.content = content;
    }


    /**
     * Runs a situation in a game of its own.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param field the field of the game
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        switch (name) {
            case "base-pass" -> this.runBasePass(field, lines);
            case "beside-building" -> this.runBesideBuilding(field, lines);
            case "husk-field" -> this.runHuskField(field, lines);
            case "zenith-pass" -> this.runZenithPass(field, lines);
            case "full-pool" -> this.runFullPool(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Sends 12 Wardens through a row of five Habitats with gaps between them and reports when they came to rest, how many arrived, the
     * longest time one made no progress and how many pairs overlap.
     */
    private void runBasePass(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        UnitBounds bounds = field.getGame().getUnitBounds();

        List<Unit> buildings = new ArrayList<>();

        for (int index = 0; index < PASS_WALL_SIZE; index++) {
            buildings.add(field.spawn(field.getSeren(), "habitat", PASS_WALL_X, PASS_WALL_Y + index * PASS_WALL_STEP));
        }

        List<Unit> wardens = field.spawnBlock(field.getSeren(), "warden", GROUP_SIZE, GROUP_ROW, PASS_START_X, PASS_START_Y, GROUP_STEP);

        field.run(START_TICKS);
        field.orderAll(wardens, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(PASS_TARGET_X, PASS_TARGET_Y));

        ProgressWatch watch = new ProgressWatch(field, wardens);
        int restTick = watch.runUntilRest(MOVE_TICKS);
        int gap = bounds.getGap(buildings.get(0), buildings.get(1));

        lines.add(GROUP_SIZE + " wardens through a row of " + PASS_WALL_SIZE + " habitats with gaps of " + gap + ": at rest after " + restTick +
                  " ticks, near the point " + field.countNear(wardens, PASS_TARGET_X, PASS_TARGET_Y, NEAR) + "/" + GROUP_SIZE +
                  ", longest without progress " + watch.getLongest() + " ticks, overlapping pairs " + field.countOverlaps(wardens, 0));
    }

    /**
     * Sends 12 Wardens to a point just beside a Habitat and reports when they came to rest, the width and height of the block they stand in,
     * the farthest one from the point, the longest time one made no progress and how many pairs overlap.
     */
    private void runBesideBuilding(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        UnitBounds bounds = field.getGame().getUnitBounds();

        Unit habitat = field.spawn(field.getSeren(), "habitat", BESIDE_X, BESIDE_Y);
        List<Unit> wardens = field.spawnBlock(field.getSeren(), "warden", GROUP_SIZE, GROUP_ROW, BESIDE_START_X, BESIDE_Y, GROUP_STEP);
        int targetX = bounds.getLeft(habitat) - BESIDE_GAP;

        field.run(START_TICKS);
        field.orderAll(wardens, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(targetX, BESIDE_Y));

        ProgressWatch watch = new ProgressWatch(field, wardens);
        int restTick = watch.runUntilRest(MOVE_TICKS);

        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int bottom = Integer.MIN_VALUE;

        for (Unit warden : wardens) {
            left   = Math.min(left, bounds.getLeft(warden));
            top    = Math.min(top, bounds.getTop(warden));
            right  = Math.max(right, bounds.getRight(warden));
            bottom = Math.max(bottom, bounds.getBottom(warden));
        }

        lines.add(GROUP_SIZE + " wardens to a point " + BESIDE_GAP + " west of a habitat: at rest after " + restTick + " ticks, block " +
                  (right - left + 1) + " wide and " + (bottom - top + 1) + " high, farthest " +
                  field.findLargestDistance(wardens, targetX, BESIDE_Y) + ", longest without progress " + watch.getLongest() +
                  " ticks, overlapping pairs " + field.countOverlaps(wardens, 0) + ", overlapping the habitat " +
                  field.countOverlapping(wardens, habitat));
    }

    /**
     * Lets 8 Tenders gather at the Husk nearest to the Dome and sends 12 Wardens across the Husk field after 300 ticks, and reports the alloy
     * gathered in 2 minutes, when the Wardens came to rest and how many arrived, and the longest time a Tender and a Warden made no progress.
     */
    private void runHuskField(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        EconomySystem economy = field.getGame().getSystem(EconomySystem.KEY);
        HarvestSystem harvest = field.getGame().getSystem(HarvestSystem.KEY);

        Unit dome = field.findUnits(field.getSeren(), "dome").get(0);
        Unit husk = harvest.findResourceContainer(this.content.getAlloy(), dome.getPositionX(), dome.getPositionY(), FIELD_RANGE, UnitFilter.ANY);

        if (husk == null) {
            lines.add("no husk near the dome");

            return;
        }

        List<Unit> tenders = field.spawnBlock(field.getSeren(), "tender", FIELD_WORKERS, FIELD_WORKERS / HALF, FIELD_WORKER_X, FIELD_WORKER_Y,
                                              FIELD_WORKER_STEP);
        List<Unit> wardens = field.spawnBlock(field.getSeren(), "warden", GROUP_SIZE, GROUP_ROW, FIELD_ARMY_X, FIELD_ARMY_Y, GROUP_STEP);

        field.run(1);
        field.orderAll(tenders, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(husk));

        int startAlloy = economy.getAmount(field.getSeren(), this.content.getAlloy());

        ProgressWatch workerWatch = new ProgressWatch(field, tenders);
        ProgressWatch armyWatch = new ProgressWatch(field, wardens);
        int restTick = -1;

        for (int tick = 1; tick <= FIELD_TICKS; tick++) {
            if (tick == FIELD_ARMY_TICK) {
                field.orderAll(wardens, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(FIELD_TARGET_X, FIELD_TARGET_Y));
            }

            field.run(1);
            workerWatch.observe();
            armyWatch.observe();

            if (tick > FIELD_ARMY_TICK && restTick < 0 && armyWatch.getStillTicks() >= REST_TICKS) {
                restTick = tick - FIELD_ARMY_TICK - REST_TICKS;
            }
        }

        lines.add(FIELD_WORKERS + " tenders at the husk at " + husk.getPositionX() + "," + husk.getPositionY() + ", " + GROUP_SIZE +
                  " wardens across the field: alloy in 2 minutes " + (economy.getAmount(field.getSeren(), this.content.getAlloy()) - startAlloy) +
                  ", wardens at rest after " + restTick + " ticks, near the point " + field.countNear(wardens, FIELD_TARGET_X, FIELD_TARGET_Y, NEAR) +
                  "/" + GROUP_SIZE + ", longest without progress: tender " + workerWatch.getLongest() + " ticks, warden " +
                  armyWatch.getLongest() + " ticks");
    }

    /**
     * Sends a Tender past a set up Zenith with an idle Warden on either side of it and reports when it came to rest, how far from its point,
     * the longest time it made no progress and the ticks it overlapped one of the standing units.
     */
    private void runZenithPass(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        List<Unit> standing = List.of(field.spawn(field.getSeren(), "zenith-set", ZENITH_X, ZENITH_Y),
                                      field.spawn(field.getSeren(), "warden", ZENITH_X, ZENITH_Y - ZENITH_GUARD),
                                      field.spawn(field.getSeren(), "warden", ZENITH_X, ZENITH_Y + ZENITH_GUARD));
        Unit tender = field.spawn(field.getSeren(), "tender", ZENITH_START_X, ZENITH_Y);

        field.run(START_TICKS);
        field.order(tender, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(ZENITH_TARGET_X, ZENITH_Y));

        ProgressWatch watch = new ProgressWatch(field, List.of(tender));
        int overlapTicks = 0;
        int restTick = -1;

        for (int tick = 1; tick <= MOVE_TICKS && restTick < 0; tick++) {
            field.run(1);
            watch.observe();

            for (Unit unit : standing) {
                overlapTicks += field.countOverlaps(List.of(tender, unit), 0);
            }

            if (watch.getStillTicks() >= REST_TICKS) {
                restTick = tick - REST_TICKS;
            }
        }

        lines.add("a tender past a set up zenith with an idle warden on either side: at rest after " + restTick + " ticks, ends " +
                  field.getDistance(tender, ZENITH_TARGET_X, ZENITH_Y) + " from its point, longest without progress " +
                  watch.getLongest() + " ticks, ticks overlapping a standing unit " + overlapTicks + ", " + field.describe(tender));
    }

    /**
     * Fills the unit pool with Tenders, sends them one step on and reports how many units the pool holds after {@value #FULL_TICKS} ticks and how
     * many Tenders moved.
     */
    private void runFullPool(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        EntityPool<Unit> pool = field.getGame().getPool(Unit.KIND);
        int count = pool.getCapacity() - pool.getAllocatedCount();
        List<Unit> tenders = field.spawnBlock(field.getSeren(), "tender", count, FULL_ROW, FULL_X, FULL_Y, FULL_STEP);
        int moved = 0;

        for (Unit tender : tenders) {
            field.order(tender, this.content.getOrders().getType(StandardOrder.MOVE),
                        OrderTarget.ofPoint(tender.getPositionX(), tender.getPositionY() + FULL_STEP));
        }

        field.run(FULL_TICKS);

        for (int index = 0; index < count; index++) {
            if (tenders.get(index).getPositionY() != FULL_Y + index / FULL_ROW * FULL_STEP) {
                moved++;
            }
        }

        lines.add(count + " tenders fill the unit pool: units after " + FULL_TICKS + " ticks " + pool.getAllocatedCount() + "/" +
                  pool.getCapacity() + ", tenders that moved " + moved);
    }
}
