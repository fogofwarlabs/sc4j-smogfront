package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.value.CollisionShape;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.fogofwarlabs.sc4j.engine.production.PlacementRules;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.QueueEntry;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.ResourceField;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Finds sites for the structures of a computer player. A site is taken only if the rules of the game take the structure there, as the player
 * sees the place. Beyond that the planner keeps a base open: it leaves a margin around every structure and planned site, so that units pass
 * between them, keeps the ways between the town halls and their resource containers free, and keeps the town hall sites of the fields and
 * the sites of the income devices free. Structures that stand side by side in a block never close ground in between, where a unit that
 * leaves one of them would be caught.
 */
public final class SitePlanner {
    /**
     * The number of cells around the anchor in which a site is searched.
     */
    private static final int SEARCH_CELLS = 24;
    /**
     * The number of cells around a field or a device in which a site is searched.
     */
    private static final int NEAR_CELLS = 9;

    /**
     * The largest distance between a town hall and a resource container whose way is kept free, in world units.
     */
    private static final int LANE_REACH = 560;
    /**
     * The distance between two points of a way that are tested, in world units.
     */
    private static final int LANE_STEP = 24;
    /**
     * The distance from a way within which no structure stands, in world units.
     */
    private static final int LANE_MARGIN = 44;

    /**
     * The margin around the resource containers a town hall keeps, in world units.
     */
    private static final int HALL_MARGIN = 64;
    /**
     * The distance behind the middle of a town hall, as seen from its field, from which the ground counts as the field's, in world units.
     */
    private static final int FIELD_FRONT = 24;
    /**
     * The distance from a town hall up to which the ground on the side of its field counts as the field's, in world units.
     */
    private static final int SHADOW_REACH = 720;

    /**
     * The length of the road that stays free from a town hall toward the enemy, in world units.
     */
    private static final int ROAD_REACH = 900;
    /**
     * The room beside the largest unit on a road, in world units.
     */
    private static final int ROAD_SLACK = 12;

    /**
     * The largest width and height of a block of structures that stand side by side without a lane between them, in world units.
     */
    private static final int BLOCK_SIZE = 300;
    private static final int NO_BLOCK = -1;

    /**
     * The side of the cells in which the planner looks for ground a block closes in, in world units.
     */
    private static final int ENCLOSURE_CELL = 16;
    /**
     * The largest number of cells along a side of the area in which the planner looks for ground a block closes in.
     */
    private static final int ENCLOSURE_LIMIT = BLOCK_SIZE / ENCLOSURE_CELL + 4;

    private static final byte CLOSED = 0;
    private static final byte FREE = 1;
    private static final byte REACHED = 2;

    private static final int SIDE_COUNT = 4;
    private static final int @NotNull [] SIDE_ROWS = {-1, 0, 1, 0};
    private static final int @NotNull [] SIDE_COLUMNS = {0, 1, 0, -1};

    private static final int OBSTACLE_LIMIT = 512;
    private static final int SHADOW_LIMIT = 64;
    private static final int LANE_POINT_LIMIT = 2048;

    private static final int HALF = 2;

    private final int @NotNull [] lefts;
    private final int @NotNull [] tops;
    private final int @NotNull [] rights;
    private final int @NotNull [] bottoms;

    private final int @NotNull [] blocks;
    private final int @NotNull [] blockLefts;
    private final int @NotNull [] blockTops;
    private final int @NotNull [] blockRights;
    private final int @NotNull [] blockBottoms;

    private final int @NotNull [] laneXs;
    private final int @NotNull [] laneYs;
    private final int @NotNull [] laneMargins;

    private final int @NotNull [] shadowXs;
    private final int @NotNull [] shadowYs;
    private final int @NotNull [] shadowAxisXs;
    private final int @NotNull [] shadowAxisYs;
    private final long @NotNull [] shadowFronts;

    private final byte @NotNull [] enclosure;
    private final int @NotNull [] enclosureStack;
    private final int @NotNull [] nearObstacles;

    private int obstacleCount;
    private int lanePointCount;
    private int shadowCount;

    /**
     * Creates a {@link SitePlanner} instance.
     */
    public SitePlanner() {
        this.lefts   = new int[OBSTACLE_LIMIT];
        this.tops    = new int[OBSTACLE_LIMIT];
        this.rights  = new int[OBSTACLE_LIMIT];
        this.bottoms = new int[OBSTACLE_LIMIT];

        this.blocks       = new int[OBSTACLE_LIMIT];
        this.blockLefts   = new int[OBSTACLE_LIMIT];
        this.blockTops    = new int[OBSTACLE_LIMIT];
        this.blockRights  = new int[OBSTACLE_LIMIT];
        this.blockBottoms = new int[OBSTACLE_LIMIT];

        this.laneXs      = new int[LANE_POINT_LIMIT];
        this.laneYs      = new int[LANE_POINT_LIMIT];
        this.laneMargins = new int[LANE_POINT_LIMIT];

        this.shadowXs     = new int[SHADOW_LIMIT];
        this.shadowYs     = new int[SHADOW_LIMIT];
        this.shadowAxisXs = new int[SHADOW_LIMIT];
        this.shadowAxisYs = new int[SHADOW_LIMIT];
        this.shadowFronts = new long[SHADOW_LIMIT];

        this.enclosure      = new byte[ENCLOSURE_LIMIT * ENCLOSURE_LIMIT];
        this.enclosureStack = new int[ENCLOSURE_LIMIT * ENCLOSURE_LIMIT];
        this.nearObstacles  = new int[OBSTACLE_LIMIT];

        this.obstacleCount  = 0;
        this.lanePointCount = 0;
        this.shadowCount    = 0;
    }

    /**
     * Checks whether the rules of the game take the structure of a blueprint on a site, as the player sees the place.
     *
     * @param world     the world of the player
     * @param blueprint the blueprint
     * @param builder   the worker or the producer that would get the order
     * @param x         the x coordinate of the middle of the site
     * @param y         the y coordinate of the middle of the site
     * @return {@code true} if the site takes the structure, {@code false} otherwise
     */
    public boolean isAllowed(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit builder, int x, int y) {
        UnitType type = builder.findType();

        if (blueprint.isVehicle()) {
            return world.getGame().getSystem(DeploySites.KEY).checkSite(builder, blueprint.getOrdered(), x, y).isAllowed() &&
                   (type == null || !world.getCatalog().isMobile(type) ||
                    world.getGame().getSystem(PathfindingSystem.KEY).isReachable(builder, x, y));
        }

        PlacementRules rules = world.getGame().getSystem(ConstructionSystem.KEY).getPlacementRules();

        return rules.checkSite(builder, blueprint.getOrdered(), x, y, world.getPlayer()).isAllowed() &&
               world.getGame().getSystem(PathfindingSystem.KEY).isReachable(builder, x, y);
    }

    /**
     * Finds the open site nearest to a focus among the sites around an anchor.
     *
     * @param world     the world of the player
     * @param blueprint the blueprint
     * @param builder   the worker or the producer that would get the order
     * @param anchorX   the x coordinate of the anchor, such as a town hall
     * @param anchorY   the y coordinate of the anchor
     * @param focusX    the x coordinate of the focus
     * @param focusY    the y coordinate of the focus
     * @param margin    the margin the site keeps to every structure and planned site, in world units
     * @param site      receives the middle of the found site
     * @return {@code true} if a site was found and written, {@code false} otherwise
     */
    public boolean findSite(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit builder, int anchorX, int anchorY,
                            int focusX, int focusY, int margin, @NotNull MutablePoint site) {
        this.collect(world, true);

        return this.search(world, blueprint, builder, anchorX, anchorY, focusX, focusY, SEARCH_CELLS, margin, true, site);
    }

    /**
     * Finds the site nearest to a place that the rules take, without the margins and free ways of {@link #findSite}: the site of a structure
     * whose vehicle does not get away from where it stands.
     *
     * @param world     the world of the player
     * @param blueprint the blueprint
     * @param builder   the worker or the vehicle that would get the order
     * @param x         the x coordinate of the place
     * @param y         the y coordinate of the place
     * @param site      receives the middle of the found site
     * @return {@code true} if a site was found and written, {@code false} otherwise
     */
    public boolean findStandSite(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit builder, int x, int y,
                                 @NotNull MutablePoint site) {
        this.collect(world, false);

        return this.search(world, blueprint, builder, x, y, x, y, NEAR_CELLS, 0, false, site);
    }

    /**
     * Finds the site of a town hall at a field: the open site nearest to the middle of the field's resource containers that keeps a margin to
     * each of them.
     *
     * @param world     the world of the player
     * @param blueprint the blueprint of the town hall
     * @param builder   the worker or the producer that would get the order
     * @param field     the field
     * @param site      receives the middle of the found site
     * @return {@code true} if a site was found and written, {@code false} otherwise
     */
    public boolean findHallSite(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit builder, @NotNull ResourceField field,
                                @NotNull MutablePoint site) {
        this.collect(world, false);

        if (field.isHallSiteKnown()) {
            site.set(field.getHallX(), field.getHallY());

            return this.isOpen(field.getHallX(), field.getHallY(), blueprint, 0, false) &&
                   this.isAllowed(world, blueprint, builder, field.getHallX(), field.getHallY());
        }

        return this.search(world, blueprint, builder, field.getX(), field.getY(), field.getX(), field.getY(), NEAR_CELLS, HALL_MARGIN, false, site);
    }

    /**
     * Finds the site of a structure that captures a device: the open site around the device that the rules take and that lies nearest to the
     * player's home.
     *
     * @param world     the world of the player
     * @param blueprint the blueprint of the capturing structure
     * @param builder   the worker or the producer that would get the order
     * @param device    the device
     * @param site      receives the middle of the found site
     * @return {@code true} if a site was found and written, {@code false} otherwise
     */
    public boolean findCaptureSite(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit builder, @NotNull Unit device,
                                   @NotNull MutablePoint site) {
        this.collect(world, false);

        return this.search(world, blueprint, builder, device.getPositionX(), device.getPositionY(),
                           world.getHomeX(), world.getHomeY(), NEAR_CELLS, 0, false, site);
    }


    private boolean search(@NotNull ComputerWorld world, @NotNull Blueprint blueprint, @NotNull Unit builder, int anchorX, int anchorY,
                           int focusX, int focusY, int cells, int margin, boolean lanes, @NotNull MutablePoint site) {
        int cellWidth = world.getCatalog().getCellWidth();
        int cellHeight = world.getCatalog().getCellHeight();
        int column = (anchorX - blueprint.getWidth() / HALF) / cellWidth;
        int row = (anchorY - blueprint.getHeight() / HALF) / cellHeight;
        long best = Long.MAX_VALUE;

        for (int rowOffset = -cells; rowOffset <= cells; rowOffset++) {
            for (int columnOffset = -cells; columnOffset <= cells; columnOffset++) {
                int x = (column + columnOffset) * cellWidth + blueprint.getWidth() / HALF;
                int y = (row + rowOffset) * cellHeight + blueprint.getHeight() / HALF;
                long distance = IntegerMathUtils.getSquaredDistance(x, y, focusX, focusY);

                if (distance < best && this.isOpen(x, y, blueprint, margin, lanes) && this.isAllowed(world, blueprint, builder, x, y)) {
                    best = distance;

                    site.set(x, y);
                }
            }
        }

        return best != Long.MAX_VALUE;
    }

    private boolean isOpen(int x, int y, @NotNull Blueprint blueprint, int margin, boolean lanes) {
        int left = x - blueprint.getWidth() / HALF;
        int top = y - blueprint.getHeight() / HALF;
        int right = left + blueprint.getWidth();
        int bottom = top + blueprint.getHeight();
        int blockLeft = left;
        int blockTop = top;
        int blockRight = right;
        int blockBottom = bottom;
        boolean joining = false;

        for (int index = 0; index < this.obstacleCount; index++) {
            if (left - margin >= this.rights[index] || right + margin <= this.lefts[index] ||
                top - margin >= this.bottoms[index] || bottom + margin <= this.tops[index]) {
                continue;
            }

            int block = this.blocks[index];

            if (block == NO_BLOCK ||
                left < this.rights[index] && right > this.lefts[index] && top < this.bottoms[index] && bottom > this.tops[index]) {
                return false;
            }

            blockLeft   = Math.min(blockLeft, this.blockLefts[block]);
            blockTop    = Math.min(blockTop, this.blockTops[block]);
            blockRight  = Math.max(blockRight, this.blockRights[block]);
            blockBottom = Math.max(blockBottom, this.blockBottoms[block]);
            joining     = true;
        }

        if (blockRight - blockLeft > BLOCK_SIZE || blockBottom - blockTop > BLOCK_SIZE) {
            return false;
        }

        if (joining && this.isEnclosing(left, top, right, bottom, blockLeft, blockTop, blockRight, blockBottom)) {
            return false;
        }

        for (int index = 0; lanes && index < this.lanePointCount; index++) {
            int room = this.laneMargins[index];

            if (this.laneXs[index] > left - room && this.laneXs[index] < right + room &&
                this.laneYs[index] > top - room && this.laneYs[index] < bottom + room) {
                return false;
            }
        }

        for (int index = 0; lanes && index < this.shadowCount; index++) {
            long along = (long) (x - this.shadowXs[index]) * this.shadowAxisXs[index] + (long) (y - this.shadowYs[index]) * this.shadowAxisYs[index];

            if (along >= this.shadowFronts[index] &&
                IntegerMathUtils.isWithinDistance(x, y, this.shadowXs[index], this.shadowYs[index], SHADOW_REACH)) {
                return false;
            }
        }

        return true;
    }

    private void collect(@NotNull ComputerWorld world, boolean reserving) {
        UnitCatalog catalog = world.getCatalog();
        Game game = world.getGame();
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        EntityPool<Unit> pool = world.getPool();

        this.obstacleCount  = 0;
        this.lanePointCount = 0;
        this.shadowCount    = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();

            if (type == null || !unit.isInGame() || !catalog.isStructure(type) ||
                unit.findOwner() != world.getPlayer() && !visibility.isExplored(world.getPlayer(), unit.getPositionX(), unit.getPositionY())) {
                continue;
            }

            CollisionShape shape = catalog.getTable().get(UnitProperties.COLLISION, type);

            this.addObstacle(unit.getPositionX() - shape.getLeft(), unit.getPositionY() - shape.getUp(),
                             unit.getPositionX() + shape.getRight(), unit.getPositionY() + shape.getDown(),
                             unit.findOwner() == world.getPlayer() && catalog.getMainType(type) != world.getKit().getTownHall());
        }

        this.collectPlans(world);
        this.joinBlocks(world.getKit().getLaneWidth());
        this.collectContainers(world);

        if (reserving) {
            this.collectReserves(world);
            this.collectLanes(world);
        }
    }

    /**
     * Notes the resource containers of the map as obstacles, each at the place the map gives it, while the player does not see that it is
     * gone.
     */
    private void collectContainers(@NotNull ComputerWorld world) {
        VisibilitySystem visibility = world.getGame().getSystem(VisibilitySystem.KEY);
        List<ResourceField> fields = world.getMap().getFields();
        int reach = world.getCatalog().getCellWidth() + world.getCatalog().getCellWidth() / HALF;

        for (int index = 0; index < fields.size(); index++) {
            ResourceField field = fields.get(index);

            for (int container = 0; container < field.getContainerCount(); container++) {
                int x = field.getContainerX(container);
                int y = field.getContainerY(container);

                if (world.getPool().resolveEncoded(field.getContainer(container)) != null || !visibility.isVisible(world.getPlayer(), x, y)) {
                    this.addObstacle(x - reach, y - reach, x + reach, y + reach, false);
                }
            }
        }
    }

    private void collectPlans(@NotNull ComputerWorld world) {
        Game game = world.getGame();
        OrderSystem orders = game.getSystem(OrderSystem.KEY);
        ProductionSystem production = game.getSystem(ProductionSystem.KEY);

        for (int index = 0; index < world.getWorkers().size(); index++) {
            Unit worker = world.getWorkers().get(index);
            UnitType planned = world.findPlannedType(worker);

            if (planned != null) {
                this.addPlan(world, planned, orders.getOrderTargetX(worker), orders.getOrderTargetY(worker));
            }
        }

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit soldier = world.getSoldiers().get(index);
            UnitType planned = world.getMarks().get(soldier) == UnitMarks.BUILDER ? world.findPlannedType(soldier) : null;

            if (planned != null) {
                this.addPlan(world, planned, orders.getOrderTargetX(soldier), orders.getOrderTargetY(soldier));
            }
        }

        for (int index = 0; index < world.getVehicles().size(); index++) {
            Unit vehicle = world.getVehicles().get(index);
            UnitType type = vehicle.findType();

            if (type != null && orders.findOrderType(vehicle) == world.getContent().getDeployAtOrder()) {
                this.addPlan(world, world.getCatalog().getMainType(type), orders.getOrderTargetX(vehicle), orders.getOrderTargetY(vehicle));
            }
        }

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit producer = world.getStructures().get(index);

            for (QueueEntry entry : production.getQueueEntries(producer)) {
                OrderTarget target = entry.getTarget();

                if (target.hasPoint()) {
                    this.addPlan(world, world.getCatalog().getMainType(entry.getType()), target.getX(), target.getY());
                }
            }
        }
    }

    private void addPlan(@NotNull ComputerWorld world, @NotNull UnitType structure, int x, int y) {
        Blueprint blueprint = world.getKit().findBlueprint(structure);

        if (blueprint != null) {
            this.addObstacle(x - blueprint.getWidth() / HALF, y - blueprint.getHeight() / HALF,
                             x + blueprint.getWidth() / HALF, y + blueprint.getHeight() / HALF, structure != world.getKit().getTownHall());
        }
    }

    private void collectReserves(@NotNull ComputerWorld world) {
        Blueprint hall = world.getKit().findBlueprint(world.getKit().getTownHall());
        List<ResourceField> fields = world.getMap().getFields();
        List<Unit> devices = world.getMap().getSiteDevices();

        for (int index = 0; hall != null && index < fields.size(); index++) {
            ResourceField field = fields.get(index);

            if (field.isHallSiteKnown()) {
                this.addObstacle(field.getHallX() - hall.getWidth() / HALF, field.getHallY() - hall.getHeight() / HALF,
                                 field.getHallX() + hall.getWidth() / HALF, field.getHallY() + hall.getHeight() / HALF, false);
            }
        }

        for (int index = 0; index < devices.size(); index++) {
            Unit device = devices.get(index);
            int reach = world.getCatalog().getCellWidth();

            this.addObstacle(device.getPositionX() - reach, device.getPositionY() - reach,
                             device.getPositionX() + reach, device.getPositionY() + reach, false);
        }
    }

    /**
     * Notes the ways that stay free: around each town hall and from it toward the enemy a road for the largest unit of the faction, and the
     * ways of the workers between the town hall and the resource containers of its field.
     */
    private void collectLanes(@NotNull ComputerWorld world) {
        List<ResourceField> fields = world.getMap().getFields();
        int road = world.getKit().getHallLaneWidth();
        int ring = road - world.getKit().getLaneWidth();

        for (int base = 0; base < world.getBases().size(); base++) {
            Unit hall = world.getBases().get(base);
            UnitType type = hall.findType();
            int length = Math.max(1, IntegerMathUtils.getDistance(hall.getPositionX(), hall.getPositionY(), world.getEnemyX(), world.getEnemyY()));
            int reach = Math.min(length, ROAD_REACH);

            if (type == null || !world.getCatalog().isStructure(type)) {
                continue;
            }

            CollisionShape shape = world.getCatalog().getTable().get(UnitProperties.COLLISION, type);

            this.addObstacle(hall.getPositionX() - shape.getLeft() - ring, hall.getPositionY() - shape.getUp() - ring,
                             hall.getPositionX() + shape.getRight() + ring, hall.getPositionY() + shape.getDown() + ring, false);
            this.addLane(hall.getPositionX(), hall.getPositionY(),
                         hall.getPositionX() + (world.getEnemyX() - hall.getPositionX()) * reach / length,
                         hall.getPositionY() + (world.getEnemyY() - hall.getPositionY()) * reach / length, road / HALF + ROAD_SLACK);

            for (int index = 0; index < fields.size(); index++) {
                ResourceField field = fields.get(index);

                if (!IntegerMathUtils.isWithinDistance(field.getX(), field.getY(), hall.getPositionX(), hall.getPositionY(), LANE_REACH)) {
                    continue;
                }

                for (int container = 0; container < field.getContainerCount(); container++) {
                    Unit unit = world.getPool().resolveEncoded(field.getContainer(container));

                    if (unit != null) {
                        this.addLane(hall.getPositionX(), hall.getPositionY(), unit.getPositionX(), unit.getPositionY(), LANE_MARGIN);
                    }
                }

                this.addShadow(hall.getPositionX(), hall.getPositionY(), field);
            }
        }
    }

    /**
     * Notes the ground of a field as seen from a town hall: the half of the ground around the town hall on the side of the field, where a
     * structure would stand between the resource containers or behind them and a unit that leaves the town hall for it would drive into
     * the workers.
     */
    private void addShadow(int hallX, int hallY, @NotNull ResourceField field) {
        long length = IntegerMathUtils.getDistance(hallX, hallY, field.getX(), field.getY());

        if (length == 0 || this.shadowCount == SHADOW_LIMIT) {
            return;
        }

        this.shadowXs[this.shadowCount]     = hallX;
        this.shadowYs[this.shadowCount]     = hallY;
        this.shadowAxisXs[this.shadowCount] = field.getX() - hallX;
        this.shadowAxisYs[this.shadowCount] = field.getY() - hallY;
        this.shadowFronts[this.shadowCount] = -FIELD_FRONT * length;

        this.shadowCount++;
    }

    private void addLane(int fromX, int fromY, int toX, int toY, int margin) {
        int steps = Math.max(1, IntegerMathUtils.getDistance(fromX, fromY, toX, toY) / LANE_STEP);

        for (int step = 0; step <= steps && this.lanePointCount < LANE_POINT_LIMIT; step++) {
            this.laneXs[this.lanePointCount]      = fromX + (toX - fromX) * step / steps;
            this.laneYs[this.lanePointCount]      = fromY + (toY - fromY) * step / steps;
            this.laneMargins[this.lanePointCount] = margin;

            this.lanePointCount++;
        }
    }

    /**
     * Checks whether a site closes ground in: lays cells of {@value #ENCLOSURE_CELL} world units over an area and one cell around it, closes
     * the cells whose middle lies in the site or in an obstacle, and spreads from the open cells at the edge through open cells that share a
     * side. The site closes ground in when an open cell is left that the spread does not reach.
     */
    private boolean isEnclosing(int left, int top, int right, int bottom, int areaLeft, int areaTop, int areaRight, int areaBottom) {
        int originX = areaLeft - ENCLOSURE_CELL;
        int originY = areaTop - ENCLOSURE_CELL;
        int columns = Math.min((areaRight - areaLeft + ENCLOSURE_CELL - 1) / ENCLOSURE_CELL + 2, ENCLOSURE_LIMIT);
        int rows = Math.min((areaBottom - areaTop + ENCLOSURE_CELL - 1) / ENCLOSURE_CELL + 2, ENCLOSURE_LIMIT);
        int endX = originX + columns * ENCLOSURE_CELL;
        int endY = originY + rows * ENCLOSURE_CELL;
        int nearCount = 0;
        int stackSize = 0;
        int open = 0;
        int reached = 0;

        for (int index = 0; index < this.obstacleCount; index++) {
            if (this.lefts[index] < endX && this.rights[index] > originX && this.tops[index] < endY && this.bottoms[index] > originY) {
                this.nearObstacles[nearCount++] = index;
            }
        }

        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                int x = originX + column * ENCLOSURE_CELL + ENCLOSURE_CELL / HALF;
                int y = originY + row * ENCLOSURE_CELL + ENCLOSURE_CELL / HALF;
                boolean closed = x > left && x < right && y > top && y < bottom;

                for (int near = 0; near < nearCount && !closed; near++) {
                    int index = this.nearObstacles[near];

                    closed = x > this.lefts[index] && x < this.rights[index] && y > this.tops[index] && y < this.bottoms[index];
                }

                int cell = row * columns + column;

                this.enclosure[cell] = closed ? CLOSED : FREE;

                if (closed) {
                    continue;
                }

                open++;

                if (row == 0 || column == 0 || row == rows - 1 || column == columns - 1) {
                    this.enclosure[cell]             = REACHED;
                    this.enclosureStack[stackSize++] = cell;

                    reached++;
                }
            }
        }

        while (stackSize > 0) {
            int cell = this.enclosureStack[--stackSize];
            int row = cell / columns;
            int column = cell % columns;

            for (int side = 0; side < SIDE_COUNT; side++) {
                int nextRow = row + SIDE_ROWS[side];
                int nextColumn = column + SIDE_COLUMNS[side];
                int next = nextRow * columns + nextColumn;

                if (nextRow < 0 || nextColumn < 0 || nextRow >= rows || nextColumn >= columns || this.enclosure[next] != FREE) {
                    continue;
                }

                this.enclosure[next]             = REACHED;
                this.enclosureStack[stackSize++] = next;

                reached++;
            }
        }

        return reached < open;
    }

    /**
     * Notes an obstacle. A structure or plan of the player that may stand side by side with others starts as a block of its own.
     */
    private void addObstacle(int left, int top, int right, int bottom, boolean joining) {
        if (this.obstacleCount == OBSTACLE_LIMIT) {
            return;
        }

        this.lefts[this.obstacleCount]        = left;
        this.tops[this.obstacleCount]         = top;
        this.rights[this.obstacleCount]       = right;
        this.bottoms[this.obstacleCount]      = bottom;
        this.blocks[this.obstacleCount]       = joining ? this.obstacleCount : NO_BLOCK;
        this.blockLefts[this.obstacleCount]   = left;
        this.blockTops[this.obstacleCount]    = top;
        this.blockRights[this.obstacleCount]  = right;
        this.blockBottoms[this.obstacleCount] = bottom;

        this.obstacleCount++;
    }

    /**
     * Joins the structures and plans of the player that stand nearer to each other than a lane into blocks: each of them gets the first
     * obstacle of its block, and that obstacle the bounds of the block.
     */
    private void joinBlocks(int lane) {
        boolean changed = true;

        while (changed) {
            changed = false;

            for (int first = 0; first < this.obstacleCount; first++) {
                for (int second = first + 1; second < this.obstacleCount && this.blocks[first] != NO_BLOCK; second++) {
                    if (this.blocks[second] == NO_BLOCK || this.blocks[second] == this.blocks[first] ||
                        this.lefts[first] - lane >= this.rights[second] || this.rights[first] + lane <= this.lefts[second] ||
                        this.tops[first] - lane >= this.bottoms[second] || this.bottoms[first] + lane <= this.tops[second]) {
                        continue;
                    }

                    int block = Math.min(this.blocks[first], this.blocks[second]);

                    this.blocks[first]  = block;
                    this.blocks[second] = block;

                    changed = true;
                }
            }
        }

        for (int index = 0; index < this.obstacleCount; index++) {
            int block = this.blocks[index];

            if (block == NO_BLOCK || block == index) {
                continue;
            }

            this.blockLefts[block]   = Math.min(this.blockLefts[block], this.lefts[index]);
            this.blockTops[block]    = Math.min(this.blockTops[block], this.tops[index]);
            this.blockRights[block]  = Math.max(this.blockRights[block], this.rights[index]);
            this.blockBottoms[block] = Math.max(this.blockBottoms[block], this.bottoms[index]);
        }
    }
}
