package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.type.MovementLayer;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.DirectionResolution;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementFlag;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayer;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.movement.TrafficSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * The situations of the scenario task that measure the paths of the units: 12 Seren mechs across a base of buildings through a gap of three
 * cells ({@code path-mechs}), 24 Seren units of four types across the map ({@code path-mixed}), 8 and 16 Tenders that gather at one Husk
 * ({@code path-mining-8}, {@code path-mining-16}), 12 Swifts that stop at one point ({@code path-air}), two groups of mechs that walk
 * around a wall, part of which is destroyed on their way ({@code path-replan}), and the Faber building vehicles that deploy from 8 headings
 * and pack up again ({@code deploy-facing}).
 * <p>
 * The ground situations report for the watched units:
 * <ul>
 *     <li>the ticks until the last unit ended its order and how many units ended within two boxes of their place;</li>
 *     <li>the stretches of {@value #STUCK_TICKS} ticks or more in which a unit that heads for its destination
 *     ({@link MovementFlag#ACCELERATING}) did not come {@value #PROGRESS} world units nearer to it;</li>
 *     <li>the length of the way the units walked against the straight line from where they started to where they ended;</li>
 *     <li>the wall contacts: the ticks a unit that heads for its destination touches a structure or ground its layer does not pass with its
 *     collision box.</li>
 * </ul>
 */
final class PathScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("path-mechs", "path-mixed", "path-mining-8", "path-mining-16", "path-air",
                                                                "path-replan", "deploy-facing");

    private static final int STUCK_TICKS = 40;
    private static final int PROGRESS = 8;
    private static final int TOUCH = 1;
    private static final int PERCENT = 100;
    private static final int HALF = 2;
    private static final int PLACE_SIZES = 2;

    private static final int CELL = 32;
    private static final int SETTLE_TICKS = 5;

    private static final int MECH_COUNT = 12;
    private static final int MECH_ROW = 4;
    private static final int MECH_STEP = 96;
    private static final int MECH_START_X = 880;
    private static final int MECH_START_Y = 832;
    private static final int MECH_TARGET_X = 1984;
    private static final int MECH_TARGET_Y = 928;
    private static final int MECH_TICKS = 3000;
    private static final int WALL_COLUMN = 44;
    private static final int GAP_FIRST_ROW = 35;
    private static final int GAP_LAST_ROW = 37;
    private static final int WALL_FIRST_ROW = 1;
    private static final int WALL_LAST_ROW = 89;
    private static final int WALL_END_ROW = 94;
    private static final int WALL_PERIOD = 4;

    private static final int @NotNull [] INNER_X = {1632, 1712, 1840};
    private static final int @NotNull [] INNER_Y = {1152, 784, 1232};
    private static final @NotNull List<@NotNull String> INNER_TYPES = List.of("foundry", "garrison", "arsenal");

    private static final int MIXED_TICKS = 6000;
    private static final int MIXED_ROW = 6;
    private static final int MIXED_STEP = 72;
    private static final int MIXED_OFFSET = 360;

    private static final int @NotNull [] @NotNull [] MIXED_LAKES = {{864, 1056, 1279, 1151}, {1056, 864, 1151, 1279}, {1760, 1760, 2015, 2015}};

    private static final int MINING_TICKS = 2400;
    private static final int MINING_STEP = 30;
    private static final int MINING_ROW = 4;
    private static final int MINING_X = 380;
    private static final int MINING_Y = 560;
    private static final int MINING_RANGE = 2000;

    private static final int AIR_COUNT = 12;
    private static final int AIR_ORDER_GAP = 10;
    private static final int AIR_SECOND_X = 2100;
    private static final int AIR_START_X = 900;
    private static final int AIR_START_Y = 900;
    private static final int AIR_TARGET = 1500;
    private static final int AIR_TICKS = 1200;
    private static final int AIR_SETTLE = 200;

    private static final int REPLAN_FIRST_ROW = 6;
    private static final int REPLAN_LAST_ROW = 90;
    private static final int REPLAN_ROW = 3;
    private static final int REPLAN_NORTH_Y = 960;
    private static final int REPLAN_SOUTH_Y = 2112;
    private static final int REPLAN_OPENING = 192;
    private static final int REPLAN_TICK = 150;
    private static final int REPLAN_TICKS = 4000;

    private static final @NotNull List<@NotNull String> DEPLOY_TYPES = List.of("crawler", "caravan", "yard", "tap", "smelter", "workshop", "picket",
                                                                               "gantry");

    private static final int DEPLOY_HEADINGS = 8;
    private static final int DEPLOY_X = 1344;
    private static final int DEPLOY_Y = 2496;
    private static final int DEPLOY_STAND_OFF = 112;
    private static final int DEPLOY_TICKS = 600;
    private static final int NOT_YET = -1;

    /**
     * Watches a list of units tick by tick: when each ended its order, the place it was given, its stuck stretches, the way it walked and its
     * wall contacts.
     */
    private static final class Watch {
        private final @NotNull ScenarioField field;
        private final @NotNull List<@NotNull Unit> units;
        private final @Nullable OrderType order;
        private final @NotNull UnitList found;

        private final int @NotNull [] startX;
        private final int @NotNull [] startY;
        private final int @NotNull [] lastX;
        private final int @NotNull [] lastY;
        private final int @NotNull [] placeX;
        private final int @NotNull [] placeY;
        private final int @NotNull [] destinationX;
        private final int @NotNull [] destinationY;
        private final int @NotNull [] nearest;
        private final int @NotNull [] waitTicks;
        private final int @NotNull [] doneTicks;
        private final double @NotNull [] walked;

        private int tick;
        private int longest;
        private int stuckStretches;
        private int wallContacts;

        /**
         * Creates a {@link Watch} instance that starts at the units' positions.
         *
         * @param field the field of the game
         * @param units the watched units
         * @param order the order whose end is noted, or {@code null} for none
         */
        Watch(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> units, @Nullable OrderType order) {
            int count = units.size();

            this.field = field;
            this.units = units;
            this.order = order;
            this.found = new UnitList(field.getGame().getPool(Unit.KIND).getCapacity() + 1);

            this.startX       = new int[count];
            this.startY       = new int[count];
            this.lastX        = new int[count];
            this.lastY        = new int[count];
            this.placeX       = new int[count];
            this.placeY       = new int[count];
            this.destinationX = new int[count];
            this.destinationY = new int[count];
            this.nearest      = new int[count];
            this.waitTicks    = new int[count];
            this.doneTicks    = new int[count];
            this.walked       = new double[count];

            this.tick           = 0;
            this.longest        = 0;
            this.stuckStretches = 0;
            this.wallContacts   = 0;

            for (int index = 0; index < count; index++) {
                this.startX[index]    = units.get(index).getPositionX();
                this.startY[index]    = units.get(index).getPositionY();
                this.lastX[index]     = this.startX[index];
                this.lastY[index]     = this.startY[index];
                this.doneTicks[index] = -1;
            }
        }

        /**
         * Returns the x coordinate of the last place a unit had on its order.
         *
         * @param index the index of the unit among the watched units
         * @return the x coordinate
         */
        int getPlaceX(int index) {
            return this.placeX[index];
        }

        /**
         * Returns the y coordinate of the last place a unit had on its order.
         *
         * @param index the index of the unit among the watched units
         * @return the y coordinate
         */
        int getPlaceY(int index) {
            return this.placeY[index];
        }

        /**
         * @return the number of units that ended their order
         */
        int getDoneCount() {
            int count = 0;

            for (int done : this.doneTicks) {
                count += done >= 0 ? 1 : 0;
            }

            return count;
        }

        /**
         * @return the last tick a unit ended its order at, {@code -1} if none did
         */
        int getLastDoneTick() {
            int last = -1;

            for (int done : this.doneTicks) {
                last = Math.max(last, done);
            }

            return last;
        }

        /**
         * @return the mean tick the units that ended their order ended it at, {@code -1} if none did
         */
        int getMeanDoneTick() {
            long sum = 0;
            int count = 0;

            for (int done : this.doneTicks) {
                if (done >= 0) {
                    sum += done;
                    count++;
                }
            }

            return count > 0 ? (int) (sum / count) : -1;
        }

        /**
         * @return the stretches of {@value #STUCK_TICKS} ticks or more without progress
         */
        int getStuckStretches() {
            return this.stuckStretches;
        }

        /**
         * @return the most ticks in a row one unit that heads for its destination did not come nearer to it
         */
        int getLongest() {
            return this.longest;
        }

        /**
         * @return the ticks units touched a wall while they headed for their destinations
         */
        int getWallContacts() {
            return this.wallContacts;
        }

        /**
         * @return the way the units walked in percent of the straight lines from where they started to where they are
         */
        int getWalkedPercent() {
            double walkedSum = 0;
            double straightSum = 0;

            for (int index = 0; index < this.units.size(); index++) {
                long distanceX = this.lastX[index] - this.startX[index];
                long distanceY = this.lastY[index] - this.startY[index];

                walkedSum += this.walked[index];
                straightSum += Math.sqrt((double) (distanceX * distanceX + distanceY * distanceY));
            }

            return straightSum > 0 ? (int) Math.round(walkedSum * PERCENT / straightSum) : 0;
        }


        /**
         * Notes the positions of the units after a tick.
         */
        void observe() {
            MovementSystem movement = this.field.getGame().getSystem(MovementSystem.KEY);
            OrderSystem orders = this.field.getGame().getSystem(OrderSystem.KEY);
            MotionState motion = movement.requireMotionState();

            this.tick++;

            for (int index = 0; index < this.units.size(); index++) {
                Unit unit = this.units.get(index);

                if (!unit.isInGame()) {
                    continue;
                }

                int x = motion.getMovementDestinationX(unit);
                int y = motion.getMovementDestinationY(unit);
                int distance = Math.max(Math.abs(x - unit.getPositionX()), Math.abs(y - unit.getPositionY()));
                boolean heading = !movement.isAtDestination(unit) && motion.getMovementFlags(unit).contains(MovementFlag.ACCELERATING);
                long stepX = unit.getPositionX() - this.lastX[index];
                long stepY = unit.getPositionY() - this.lastY[index];

                this.walked[index] += Math.sqrt((double) (stepX * stepX + stepY * stepY));

                if (this.order != null && this.doneTicks[index] < 0) {
                    if (orders.findOrderType(unit) == this.order) {
                        this.placeX[index] = orders.getOrderTargetX(unit);
                        this.placeY[index] = orders.getOrderTargetY(unit);
                    } else {
                        this.doneTicks[index] = this.tick;
                    }
                }

                if (x != this.destinationX[index] || y != this.destinationY[index] || distance <= this.nearest[index] - PROGRESS) {
                    this.destinationX[index] = x;
                    this.destinationY[index] = y;
                    this.nearest[index]      = distance;
                    this.waitTicks[index]    = 0;
                } else if (heading) {
                    this.waitTicks[index]++;

                    if (this.waitTicks[index] == STUCK_TICKS) {
                        this.stuckStretches++;
                    }
                } else {
                    this.waitTicks[index] = 0;
                }

                if (heading && this.isTouchingWall(unit)) {
                    this.wallContacts++;
                }

                this.longest      = Math.max(this.longest, this.waitTicks[index]);
                this.lastX[index] = unit.getPositionX();
                this.lastY[index] = unit.getPositionY();
            }
        }

        /**
         * Checks whether the collision box of a unit, grown by {@value #TOUCH} world unit, meets a structure or ground its layer does not pass.
         */
        private boolean isTouchingWall(@NotNull Unit unit) {
            UnitBounds bounds = this.field.getGame().getUnitBounds();
            TrafficSystem traffic = this.field.getGame().getSystem(TrafficSystem.KEY);
            int left = bounds.getLeft(unit) - TOUCH;
            int top = bounds.getTop(unit) - TOUCH;
            int right = bounds.getRight(unit) + TOUCH;
            int bottom = bounds.getBottom(unit) + TOUCH;

            this.field.getGame().getSystem(SpatialIndex.KEY).findInRectangle(left, top, right, bottom,
                                                                             other -> other != unit && other.isInGame() && traffic.isStructure(other),
                                                                             this.found);

            if (!this.found.isEmpty()) {
                return true;
            }

            GameTerrain terrain = this.field.getGame().getTerrain();
            TerrainLayer passability = terrain.findPassability(terrain.getMovementLayers().get(0));
            GridTopology grid = terrain.getWalkGrid();

            if (passability == null || left < 0 || top < 0 || right >= grid.getWorldWidth() || bottom >= grid.getWorldHeight()) {
                return passability != null;
            }

            for (int row = top / grid.getCellHeight(); row <= bottom / grid.getCellHeight(); row++) {
                for (int column = left / grid.getCellWidth(); column <= right / grid.getCellWidth(); column++) {
                    if (!passability.isSet(column, row)) {
                        return true;
                    }
                }
            }

            return false;
        }
    }

    /**
     * One Faber building vehicle of the deploy situation: put down on the free site nearest to a point, at the position it deploys from, with
     * a start heading, and what it did after its deploy order.
     */
    private static final class DeployRun {
        private final @NotNull String type;
        private final @NotNull Unit unit;
        private final @NotNull UnitType packedType;

        private final int startX;
        private final int startY;

        private int orderTick;
        private int setUpTick;
        private int setUpHeading;
        private int shift;
        private int deployedTick;
        private int packTick;
        private int packedTick;
        private int packedHeading;

        /**
         * Creates a {@link DeployRun} instance and puts its vehicle down.
         *
         * @param field  the field of the game
         * @param type   the name of the structure the vehicle deploys into
         * @param column the number of the start heading, in eighths of a turn from up
         * @param x      the x coordinate of the wanted site
         * @param y      the y coordinate of the wanted site
         */
        DeployRun(@NotNull ScenarioField field, @NotNull String type, int column, int x, int y) {
            MovementSystem movement = field.getGame().getSystem(MovementSystem.KEY);
            DeploySites sites = field.getGame().getSystem(DeploySites.KEY);
            DirectionResolution directions = movement.requireMotionState().getDirectionResolution();
            MutablePoint site = new MutablePoint();
            MutablePoint position = new MutablePoint();

            this.type       = type;
            this.unit       = field.spawn(field.getFaber(), type + "-packed", x, y);
            this.packedType = Objects.requireNonNull(this.unit.findType());

            if (sites.findFreeSite(this.unit, this.packedType, x, y, site).isAllowed()) {
                sites.findUnitPosition(field.getType(type), site.getX(), site.getY(), position);
                movement.place(this.unit, position.getX(), position.getY());
            }

            movement.setHeading(this.unit, directions.get(directions.getStepCount() * column / DEPLOY_HEADINGS));

            this.startX = this.unit.getPositionX();
            this.startY = this.unit.getPositionY();

            this.orderTick     = NOT_YET;
            this.setUpTick     = NOT_YET;
            this.setUpHeading  = NOT_YET;
            this.shift         = 0;
            this.deployedTick  = NOT_YET;
            this.packTick      = NOT_YET;
            this.packedTick    = NOT_YET;
            this.packedHeading = NOT_YET;
        }

        /**
         * @return the ticks between the deploy order and the start of the set-up, {@value PathScenarios#NOT_YET} if the set-up did not start
         */
        private int getTurnTicks() {
            return this.setUpTick == NOT_YET ? NOT_YET : this.setUpTick - this.orderTick - 1;
        }

        /**
         * @return the ticks of the set-up, {@value PathScenarios#NOT_YET} if it did not end
         */
        private int getSetUpTicks() {
            return this.deployedTick == NOT_YET ? NOT_YET : this.deployedTick - this.setUpTick;
        }

        /**
         * Notes the start and the end of the set-up and of the pack-up, and orders the deployed vehicle to pack up.
         */
        private void observe(@NotNull ScenarioField field) {
            boolean transforming = field.getGame().getSystem(TransformationSystem.KEY).isTransforming(this.unit);
            MotionState motion = field.getGame().getSystem(MovementSystem.KEY).requireMotionState();
            int tick = field.getTick();

            if (this.setUpTick == NOT_YET && transforming) {
                this.setUpTick    = tick;
                this.setUpHeading = motion.getHeading(this.unit).getStep();
                this.shift        = Math.max(Math.abs(this.unit.getPositionX() - this.startX), Math.abs(this.unit.getPositionY() - this.startY));
            } else if (this.setUpTick != NOT_YET && this.deployedTick == NOT_YET && !transforming) {
                this.deployedTick = tick;
                this.packTick     = tick;
                field.order(this.unit, field.getOrder("pack"), OrderTarget.NONE);
            } else if (this.packTick != NOT_YET && this.packedTick == NOT_YET && tick > this.packTick && !transforming &&
                       this.unit.findType() == this.packedType) {
                this.packedTick    = tick;
                this.packedHeading = motion.getHeading(this.unit).getStep();
            }
        }
    }

    private final @NotNull SmogfrontContent content;

    /**
     * Creates a {@link PathScenarios} instance.
     *
     * @param content the game's content
     */
    PathScenarios(@NotNull SmogfrontContent content) {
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
            case "path-mechs" -> this.runMechs(field, lines);
            case "path-mixed" -> this.runMixed(field, lines);
            case "path-mining-8" -> this.runMining(field, lines, 8);
            case "path-mining-16" -> this.runMining(field, lines, 16);
            case "path-air" -> this.runAir(field, lines);
            case "path-replan" -> this.runReplan(field, lines);
            case "deploy-facing" -> this.runDeployFacing(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Builds a base: a wall of Habitats one cell apart over the height of the map with one gap of three cells off the straight line, and a
     * Foundry, a Garrison and an Arsenal behind it; sends 6 Bulwarks and 6 Zeniths from the west of the wall to a point east of the base.
     */
    private void runMechs(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        for (int row = WALL_FIRST_ROW; row <= WALL_LAST_ROW; row += WALL_PERIOD) {
            int center = row < GAP_FIRST_ROW ? row : row + GAP_LAST_ROW - GAP_FIRST_ROW;

            field.spawn(field.getSeren(), "habitat", WALL_COLUMN * CELL + CELL / HALF, center * CELL + CELL / HALF);
        }

        field.spawn(field.getSeren(), "habitat", WALL_COLUMN * CELL + CELL / HALF, WALL_END_ROW * CELL + CELL / HALF);

        for (int index = 0; index < INNER_TYPES.size(); index++) {
            field.spawn(field.getSeren(), INNER_TYPES.get(index), INNER_X[index], INNER_Y[index]);
        }

        List<Unit> mechs = new ArrayList<>();

        for (int index = 0; index < MECH_COUNT; index++) {
            String type = index % HALF == 0 ? "bulwark" : "zenith";

            mechs.add(field.spawn(field.getSeren(), type, MECH_START_X + index % MECH_ROW * MECH_STEP, MECH_START_Y + index / MECH_ROW * MECH_STEP));
        }

        lines.add("blocked walk cells in the field " + this.countBlocked(field, MECH_START_X - CELL * 4, MECH_START_Y - CELL * 8,
                                                                         MECH_TARGET_X + CELL * 4, MECH_TARGET_Y + CELL * 16));
        this.runGroup(field, lines, "12 mechs (6 bulwarks, 6 zeniths) through a base and a gap of 3 cells", mechs, MECH_TARGET_X, MECH_TARGET_Y,
                      MECH_TICKS);
    }

    /**
     * Blocks the ground of a cross and a square on the way and sends 10 Wardens, 4 Proctors, 6 Bulwarks and 4 Zeniths from beside the Seren
     * Dome to a point short of the Faber start.
     */
    private void runMixed(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Unit dome = field.findUnits(field.getSeren(), "dome").get(0);
        Unit crawler = field.findUnits(field.getFaber(), "crawler").get(0);
        long wayX = crawler.getPositionX() - dome.getPositionX();
        long wayY = crawler.getPositionY() - dome.getPositionY();
        long length = Math.max(1, (long) Math.sqrt((double) (wayX * wayX + wayY * wayY)));
        int startX = (int) (dome.getPositionX() + wayX * MIXED_OFFSET / length);
        int startY = (int) (dome.getPositionY() + wayY * MIXED_OFFSET / length);
        int targetX = (int) (crawler.getPositionX() - wayX * MIXED_OFFSET * HALF / length);
        int targetY = (int) (crawler.getPositionY() - wayY * MIXED_OFFSET * HALF / length);
        List<String> types = new ArrayList<>();

        for (int index = 0; index < 10; index++) {
            types.add("warden");
        }

        for (int index = 0; index < 4; index++) {
            types.add("proctor");
            types.add("zenith");
        }

        for (int index = 0; index < 6; index++) {
            types.add("bulwark");
        }

        for (int[] lake : MIXED_LAKES) {
            field.block(lake[0], lake[1], lake[2], lake[3]);
        }

        List<Unit> units = new ArrayList<>();
        int columns = MIXED_ROW;

        for (int index = 0; index < types.size(); index++) {
            int x = startX + (index % columns - columns / HALF) * MIXED_STEP;
            int y = startY + (index / columns - 2) * MIXED_STEP;

            units.add(field.spawn(field.getSeren(), types.get(index), x, y));
        }

        this.runGroup(field, lines, "24 units (10 wardens, 4 proctors, 6 bulwarks, 4 zeniths) from " + startX + "," + startY + " to " +
                                    targetX + "," + targetY, units, targetX, targetY, MIXED_TICKS);
    }

    /**
     * Lets a number of Tenders gather at the Husk nearest to the Dome for two minutes and reports the alloy, the stuck stretches and the wall
     * contacts.
     */
    private void runMining(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, int count) {
        StandardOrders orders = this.content.getOrders();
        EconomySystem economy = field.getGame().getSystem(EconomySystem.KEY);
        HarvestSystem harvest = field.getGame().getSystem(HarvestSystem.KEY);
        Unit dome = field.findUnits(field.getSeren(), "dome").get(0);
        Unit husk = harvest.findResourceContainer(this.content.getAlloy(), dome.getPositionX(), dome.getPositionY(), MINING_RANGE, UnitFilter.ANY);

        if (husk == null) {
            lines.add("no husk near the dome");

            return;
        }

        for (Unit tender : field.findUnits(field.getSeren(), "tender")) {
            field.getGame().getUnitLifecycle().remove(tender, RemovalCause.DEATH);
        }

        List<Unit> tenders = field.spawnBlock(field.getSeren(), "tender", count, MINING_ROW, MINING_X, MINING_Y, MINING_STEP);

        field.run(1);
        field.orderAll(tenders, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(husk));

        int startAlloy = economy.getAmount(field.getSeren(), this.content.getAlloy());
        Watch watch = new Watch(field, tenders, null);

        for (int tick = 0; tick < MINING_TICKS; tick++) {
            field.run(1);
            watch.observe();
        }

        lines.add(count + " tenders at one husk for 2 minutes: alloy " + (economy.getAmount(field.getSeren(), this.content.getAlloy()) - startAlloy) +
                  ", stuck stretches " + watch.getStuckStretches() + ", longest without progress " + watch.getLongest() +
                  " ticks, wall contacts " + watch.getWallContacts() + ", idle at the end " +
                  field.countOrder(tenders, orders.getType(StandardOrder.IDLE)));
    }

    /**
     * Puts 12 Swifts down on one point, as from a rally point, and sends them one after the other to another point, then sends them together
     * to a third point; reports the overlapping pairs on the way and at rest and the smallest distance between two of them at rest.
     */
    private void runAir(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        List<Unit> swifts = new ArrayList<>();

        for (int index = 0; index < AIR_COUNT; index++) {
            swifts.add(field.spawn(field.getSeren(), "swift", AIR_START_X + index % HALF, AIR_START_Y + index / HALF % HALF));
        }

        field.run(1);

        for (int index = 0; index < AIR_COUNT; index++) {
            field.order(swifts.get(index), orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(AIR_TARGET, AIR_TARGET));
            field.run(AIR_ORDER_GAP);
        }

        lines.add(AIR_COUNT + " swifts one after the other to one point: " + this.watchAir(field, swifts, AIR_TARGET, AIR_TARGET));
        field.orderAll(swifts, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(AIR_SECOND_X, AIR_TARGET));
        lines.add(AIR_COUNT + " swifts together to another point: " + this.watchAir(field, swifts, AIR_SECOND_X, AIR_TARGET));
    }

    /**
     * Builds a wall of Habitats one cell apart over the height of the map, open only near the top and the bottom edge, and sends 3 Bulwarks and
     * 3 Zeniths across it in the north and as many in the south; destroys the Habitats on the north group's straight line after
     * {@value #REPLAN_TICK} ticks and reports both groups with the rows at which their units crossed the wall.
     */
    private void runReplan(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        List<Unit> opened = new ArrayList<>();

        for (int row = REPLAN_FIRST_ROW; row <= REPLAN_LAST_ROW; row += WALL_PERIOD) {
            int y = row * CELL + CELL / HALF;
            Unit habitat = field.spawn(field.getSeren(), "habitat", WALL_COLUMN * CELL + CELL / HALF, y);

            if (Math.abs(y - REPLAN_NORTH_Y) <= REPLAN_OPENING) {
                opened.add(habitat);
            }
        }

        List<Unit> north = this.spawnMechs(field, REPLAN_NORTH_Y);
        List<Unit> south = this.spawnMechs(field, REPLAN_SOUTH_Y);
        List<Unit> all = new ArrayList<>(north);

        all.addAll(south);
        field.run(SETTLE_TICKS);
        field.orderAll(north, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(MECH_TARGET_X, REPLAN_NORTH_Y));
        field.orderAll(south, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(MECH_TARGET_X, REPLAN_SOUTH_Y));

        Watch northWatch = new Watch(field, north, orders.getType(StandardOrder.MOVE));
        Watch southWatch = new Watch(field, south, orders.getType(StandardOrder.MOVE));
        int wallX = WALL_COLUMN * CELL + CELL / HALF;
        int[] crossings = new int[all.size()];
        int doneTick = -1;

        Arrays.fill(crossings, -1);

        for (int tick = 1; tick <= REPLAN_TICKS; tick++) {
            if (tick == REPLAN_TICK) {
                for (Unit habitat : opened) {
                    field.getGame().getUnitLifecycle().remove(habitat, RemovalCause.DEATH);
                }
            }

            field.run(1);
            northWatch.observe();
            southWatch.observe();

            for (int index = 0; index < all.size(); index++) {
                Unit unit = all.get(index);

                if (crossings[index] < 0 && unit.isInGame() && unit.getPositionX() >= wallX) {
                    crossings[index] = unit.getPositionY() / CELL;
                }
            }

            if (field.countOrder(all, orders.getType(StandardOrder.MOVE)) == 0) {
                doneTick = tick;

                break;
            }
        }

        lines.add("both groups done after " + doneTick + " ticks; " + opened.size() + " habitats destroyed in tick " + REPLAN_TICK);
        lines.add("north, wall opened on the way: " + this.describe(north, northWatch) + ", crossed the wall at rows " +
                  Arrays.toString(Arrays.copyOfRange(crossings, 0, north.size())));
        lines.add("south, wall kept: " + this.describe(south, southWatch) + ", crossed the wall at rows " +
                  Arrays.toString(Arrays.copyOfRange(crossings, north.size(), all.size())));
    }

    /**
     * Puts every Faber building vehicle down 8 times, one after the other, each with another of 8 headings an eighth of a turn apart, on the
     * free site nearest to one point (a Tap next to one Stack of the map), orders it to deploy and, once deployed, to pack up. Reports per
     * vehicle type the ticks of the turn before the set-up, the headings at the start of the set-up, the ticks of the set-up, the largest shift
     * of a vehicle between its order and the start of its set-up, and the headings after the pack-up.
     */
    private void runDeployFacing(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        DirectionResolution directions = field.getGame().getSystem(MovementSystem.KEY).requireMotionState().getDirectionResolution();
        Unit stack = this.findStack(field);
        List<DeployRun> runs = new ArrayList<>();

        lines.add("heading steps " + directions.getStepCount() + ", structure heading " + ModeUtils.getStructureHeading(directions).getStep() +
                  ", start headings " + this.listStartHeadings(directions));

        for (String type : DEPLOY_TYPES) {
            boolean tap = type.equals("tap");
            int x = tap ? stack.getPositionX() + DEPLOY_STAND_OFF : DEPLOY_X;
            int y = tap ? stack.getPositionY() : DEPLOY_Y;

            for (int column = 0; column < DEPLOY_HEADINGS; column++) {
                DeployRun run = new DeployRun(field, type, column, x, y);

                this.runDeploy(field, run);
                field.getGame().getUnitLifecycle().remove(run.unit, RemovalCause.REMOVED);
                runs.add(run);
            }
        }

        for (String type : DEPLOY_TYPES) {
            List<DeployRun> ofType = runs.stream().filter(run -> run.type.equals(type)).toList();

            lines.add(type + ": turn ticks " + ofType.stream().map(DeployRun::getTurnTicks).toList() + ", heading at set-up " +
                      ofType.stream().map(run -> run.setUpHeading).toList() + ", set-up ticks " +
                      ofType.stream().map(DeployRun::getSetUpTicks).toList() + ", largest shift " +
                      ofType.stream().mapToInt(run -> run.shift).max().orElse(0) + ", heading after pack-up " +
                      ofType.stream().map(run -> run.packedHeading).toList() + ", packed " +
                      ofType.stream().filter(run -> run.packedTick != NOT_YET).count() + "/" + ofType.size());
        }
    }

    /**
     * Orders the vehicle of a deploy run to deploy and, once deployed, to pack up, and runs the game until it packed up or
     * {@value #DEPLOY_TICKS} ticks passed.
     */
    private void runDeploy(@NotNull ScenarioField field, @NotNull DeployRun run) {
        field.run(1);

        run.orderTick = field.getTick();
        field.order(run.unit, field.getOrder("deploy"), OrderTarget.NONE);

        for (int tick = 1; tick <= DEPLOY_TICKS && run.packedTick == NOT_YET; tick++) {
            field.run(1);
            run.observe(field);
        }
    }

    /**
     * Finds a Stack of the map.
     *
     * @throws IllegalStateException if the map has none
     */
    private @NotNull Unit findStack(@NotNull ScenarioField field) {
        UnitType stackType = field.getType("stack");
        EntityPool<Unit> pool = field.getGame().getPool(Unit.KIND);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.isInWorld() && unit.findType() == stackType) {
                return unit;
            }
        }

        throw Exceptions.newIllegalStateException("The map has no Stack.");
    }

    /**
     * Lists the 8 start headings of the deploy situation.
     */
    private @NotNull String listStartHeadings(@NotNull DirectionResolution directions) {
        int[] headings = new int[DEPLOY_HEADINGS];

        for (int column = 0; column < DEPLOY_HEADINGS; column++) {
            headings[column] = directions.getStepCount() * column / DEPLOY_HEADINGS;
        }

        return Arrays.toString(headings);
    }

    /**
     * Spawns 3 Bulwarks and 3 Zeniths in two rows west of the wall, centered on a row of the map.
     */
    private @NotNull List<@NotNull Unit> spawnMechs(@NotNull ScenarioField field, int centerY) {
        List<Unit> mechs = new ArrayList<>();

        for (int index = 0; index < REPLAN_ROW * HALF; index++) {
            String type = index % HALF == 0 ? "bulwark" : "zenith";
            int y = centerY + (index / REPLAN_ROW * HALF - 1) * MECH_STEP / HALF;

            mechs.add(field.spawn(field.getSeren(), type, MECH_START_X + index % REPLAN_ROW * MECH_STEP, y));
        }

        return mechs;
    }

    /**
     * Describes how a watched group walked.
     */
    private @NotNull String describe(@NotNull List<@NotNull Unit> units, @NotNull Watch watch) {
        return "orders done after mean " + watch.getMeanDoneTick() + " ticks, last " + watch.getLastDoneTick() + ", still on the move " +
               (units.size() - watch.getDoneCount()) + ", walked " + watch.getWalkedPercent() + "% of the straight line, stuck stretches " +
               watch.getStuckStretches() + ", wall contacts " + watch.getWallContacts();
    }

    /**
     * Runs the game until a group of air units stood still for a while after their orders ended and describes their spacing.
     */
    private @NotNull String watchAir(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> swifts, int targetX, int targetY) {
        StandardOrders orders = this.content.getOrders();
        int mostOnWay = 0;
        int stopTick = -1;
        int lastMove = 0;
        int[] lastX = new int[swifts.size()];
        int[] lastY = new int[swifts.size()];

        for (int tick = 1; tick <= AIR_TICKS; tick++) {
            field.run(1);

            boolean moved = false;
            boolean arrived = field.countOrder(swifts, orders.getType(StandardOrder.MOVE)) == 0;

            for (int index = 0; index < swifts.size(); index++) {
                Unit swift = swifts.get(index);

                moved        = moved || swift.getPositionX() != lastX[index] || swift.getPositionY() != lastY[index];
                lastX[index] = swift.getPositionX();
                lastY[index] = swift.getPositionY();
            }

            if (moved) {
                lastMove = tick;
            }

            if (!arrived) {
                mostOnWay = Math.max(mostOnWay, field.countOverlaps(swifts, 0));
            } else if (stopTick < 0) {
                stopTick = tick;
            }

            if (stopTick >= 0 && tick - stopTick >= AIR_SETTLE && tick - lastMove > AIR_SETTLE) {
                break;
            }
        }

        return "orders done after " + stopTick + " ticks, last move at " + lastMove + ", most overlapping pairs on the way " + mostOnWay +
               ", overlapping pairs at rest " + field.countOverlaps(swifts, 0) + ", smallest distance at rest " +
               this.findSmallestDistance(swifts) + ", farthest from the point " + field.findLargestDistance(swifts, targetX, targetY);
    }

    /**
     * Gives a group a move order to a point, runs it until every unit ended its order or the limit, and reports.
     */
    private void runGroup(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, @NotNull String title,
                          @NotNull List<@NotNull Unit> units, int targetX, int targetY, int limit) {
        StandardOrders orders = this.content.getOrders();
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);

        field.run(SETTLE_TICKS);
        field.orderAll(units, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(targetX, targetY));

        Watch watch = new Watch(field, units, orders.getType(StandardOrder.MOVE));
        int doneTick = -1;

        for (int tick = 1; tick <= limit; tick++) {
            field.run(1);
            watch.observe();

            if (field.countOrder(units, orders.getType(StandardOrder.MOVE)) == 0) {
                doneTick = tick;

                break;
            }
        }

        UnitBounds bounds = field.getGame().getUnitBounds();
        int arrived = 0;

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            int size = Math.max(bounds.getWidth(unit), bounds.getHeight(unit));

            if (unit.isInGame() && Math.max(Math.abs(unit.getPositionX() - watch.getPlaceX(index)),
                                            Math.abs(unit.getPositionY() - watch.getPlaceY(index))) <= PLACE_SIZES * size) {
                arrived++;
            }
        }

        lines.add(title + ": orders done after " + doneTick + " ticks (mean " + watch.getMeanDoneTick() + "), at their place " + arrived + "/" +
                  units.size() + ", still on the move " + (units.size() - watch.getDoneCount()) + ", stuck stretches " + watch.getStuckStretches() +
                  ", longest without progress " + watch.getLongest() + " ticks, walked " + watch.getWalkedPercent() +
                  "% of the straight line, wall contacts " + watch.getWallContacts() + ", overlapping pairs at the end " +
                  field.countOverlaps(units, 0) + ", orders " + orderSystem.findOrderType(units.get(0)).getId().getName());
    }

    private int countBlocked(@NotNull ScenarioField field, int left, int top, int right, int bottom) {
        GameTerrain terrain = field.getGame().getTerrain();
        MovementLayer ground = terrain.getMovementLayers().get(0);
        TerrainLayer passability = terrain.findPassability(ground);
        int count = 0;

        if (passability == null) {
            return -1;
        }

        for (int row = Math.max(0, top / CELL); row <= bottom / CELL; row++) {
            for (int column = Math.max(0, left / CELL); column <= right / CELL; column++) {
                if (!passability.isSet(column, row)) {
                    count++;
                }
            }
        }

        return count;
    }

    private int findSmallestDistance(@NotNull List<@NotNull Unit> units) {
        long smallest = Long.MAX_VALUE;

        for (int first = 0; first < units.size(); first++) {
            for (int second = first + 1; second < units.size(); second++) {
                long distanceX = units.get(first).getPositionX() - units.get(second).getPositionX();
                long distanceY = units.get(first).getPositionY() - units.get(second).getPositionY();

                smallest = Math.min(smallest, distanceX * distanceX + distanceY * distanceY);
            }
        }

        return (int) Math.sqrt((double) smallest);
    }
}
