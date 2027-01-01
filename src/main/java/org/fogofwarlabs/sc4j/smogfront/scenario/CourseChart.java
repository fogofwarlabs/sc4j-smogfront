package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.MovementLayer;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.value.CollisionShape;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainGrid;
import org.fogofwarlabs.sc4j.engine.trigger.*;
import org.fogofwarlabs.sc4j.engine.trigger.action.RemoveUnitsAction;
import org.fogofwarlabs.sc4j.engine.trigger.condition.UnitCountCondition;
import org.fogofwarlabs.sc4j.smogfront.trigger.condition.SwitchCondition;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/**
 * Notes, tick by tick, where the triggers of a map kill a unit, and finds ways past them. The places are the points of a lattice of
 * {@value #STEP} world units.
 * <p>
 * The chart takes the deadly places from the triggers that kill units ({@link RemoveUnitsAction}): the location of the killed units, while the
 * switches of the trigger's conditions are set and without the locations whose unit count the conditions limit to none. They reach
 * {@value #MARGIN} world units farther than the map says, and so do the boxes of the units that move on their own.
 */
final class CourseChart {
    /**
     * The distance between two places, in world units.
     */
    static final int STEP = 16;
    /**
     * The world units a deadly place is taken larger than it is.
     */
    static final int MARGIN = 8;
    /**
     * The ticks a place is clear before and after the unit is on it.
     */
    static final int MARGIN_TICKS = 5;

    private static final int STRAIGHT_TICKS = 2;
    private static final int DIAGONAL_TICKS = 3;

    private static final int CORNER_COUNT = 4;
    private static final int DIRECTION_COUNT = 9;
    private static final int DIRECTION_COLUMNS = 3;
    private static final int STANDING_DIRECTION = 4;

    private static final int CELL = 32;
    private static final int WINDOW = 12 * CELL / STEP;
    private static final int LONGEST_WAY = 900;
    private static final int UNSEEN = -1;

    /**
     * One deadly place of the map: its location, the switch that turns it on and the locations in it that stay clear.
     */
    private static final class Danger {
        private final @NotNull RectangleRegion region;
        private final @NotNull List<@NotNull TriggerVariable> switches;
        private final @NotNull List<@NotNull RectangleRegion> shelters;

        private Danger(@NotNull RectangleRegion region) {
            this.region   = region;
            this.switches = new ArrayList<>();
            this.shelters = new ArrayList<>();
        }
    }

    /**
     * A way over the course: where the unit is at each tick from the start tick on.
     */
    static final class Way {
        private final int startTick;
        private final int @NotNull [] places;
        private final int columnCount;

        private Way(int startTick, int @NotNull [] places, int columnCount) {
            this.startTick   = startTick;
            this.places      = places;
            this.columnCount = columnCount;
        }

        /**
         * @return the tick the way ends at
         */
        int getEndTick() {
            return this.startTick + this.places.length - 1;
        }

        /**
         * @param tick the tick
         * @return the x position at the tick, that of the end after it
         */
        int getX(int tick) {
            return this.getPlace(tick) % this.columnCount * STEP + STEP / 2;
        }

        /**
         * @param tick the tick
         * @return the y position at the tick, that of the end after it
         */
        int getY(int tick) {
            return this.getPlace(tick) / this.columnCount * STEP + STEP / 2;
        }

        private int getPlace(int tick) {
            return this.places[Math.clamp(tick - this.startTick, 0, this.places.length - 1)];
        }
    }

    private static @NotNull List<@NotNull Danger> findDangers(@NotNull StandardMapData map) {
        List<Danger> dangers = new ArrayList<>();

        for (Trigger trigger : map.getTriggers()) {
            TriggerRecords records = trigger.getRecords();

            for (int index = 0; index < records.getActionCount(); index++) {
                if (records.getAction(index) instanceof RemoveUnitsAction kill && kill.getCause() == RemovalCause.DEATH &&
                    kill.getUnits().findRegion() instanceof RectangleRegion region) {
                    dangers.add(readDanger(records, region));
                }
            }
        }

        return dangers;
    }

    private static @NotNull Danger readDanger(@NotNull TriggerRecords records, @NotNull RectangleRegion region) {
        Danger danger = new Danger(region);

        for (int index = 0; index < records.getConditionCount(); index++) {
            TriggerCondition condition = records.getCondition(index);

            if (condition instanceof SwitchCondition flag && flag.isSet()) {
                danger.switches.add(flag.getVariable());
            } else if (condition instanceof UnitCountCondition count && count.getComparison() == Comparison.AT_MOST && count.getAmount() == 0 &&
                       count.getUnits().findRegion() instanceof RectangleRegion shelter) {
                danger.shelters.add(shelter);
            }
        }

        return danger;
    }


    private final @NotNull UnitType unitType;
    private final int reach;

    private final int columnCount;
    private final int rowCount;
    private final @NotNull BitSet walkable;
    private final @NotNull List<@NotNull Danger> dangers;
    private final @NotNull List<@NotNull BitSet> deadly;

    /**
     * Creates a {@link CourseChart} instance: finds the deadly places of the map and the ground the unit can stand on.
     *
     * @param game     the game at its first tick
     * @param unitType the type of the unit that takes the course
     */
    CourseChart(@NotNull Game game, @NotNull UnitType unitType) {
        TerrainGrid terrain = game.getMap().getTerrain();
        GridTopology tiles = terrain.getTileGrid();
        CollisionShape box = game.getContent().getTable(UnitType.KIND).get(UnitProperties.COLLISION, unitType);

        this.unitType = unitType;
        this.reach    = box.getLeft() + 1;

        this.columnCount = tiles.getColumnCount() * tiles.getCellWidth() / STEP;
        this.rowCount    = tiles.getRowCount() * tiles.getCellHeight() / STEP;
        this.walkable    = new BitSet(this.columnCount * this.rowCount);
        this.dangers     = findDangers(game.getMap().get(StandardMapData.KEY));
        this.deadly      = new ArrayList<>();

        for (int place = 0; place < this.columnCount * this.rowCount; place++) {
            this.walkable.set(place, this.isGround(terrain, this.getX(place), this.getY(place)));
        }

        this.markUnits(game, this.walkable, false);
    }

    /**
     * @return the number of ticks noted
     */
    int getTickCount() {
        return this.deadly.size();
    }


    private int getX(int place) {
        return place % this.columnCount * STEP + STEP / 2;
    }

    private int getY(int place) {
        return place / this.columnCount * STEP + STEP / 2;
    }

    private boolean isGround(@NotNull TerrainGrid terrain, int x, int y) {
        GridTopology walk = terrain.getWalkGrid();

        for (int corner = 0; corner < CORNER_COUNT; corner++) {
            int cornerX = x + (corner % 2 == 0 ? -this.reach : this.reach);
            int cornerY = y + (corner < 2 ? -this.reach : this.reach);

            if (cornerX < 0 || cornerY < 0 || cornerX >= this.columnCount * STEP || cornerY >= this.rowCount * STEP ||
                !terrain.isPassable(MovementLayer.GROUND, walk.findColumn(cornerX, cornerY), walk.findRow(cornerX, cornerY))) {
                return false;
            }
        }

        return true;
    }

    /**
     * Notes the deadly places of the current tick of the game. Called after every tick.
     *
     * @param game the game
     */
    void note(@NotNull Game game) {
        BitSet places = new BitSet(this.columnCount * this.rowCount);
        TriggerRegions regions = ((StandardTriggerSystem) game.getSystem(TriggerSystem.KEY)).getRegions();
        TriggerVariables variables = game.getSystem(TriggerVariables.KEY);

        for (Danger danger : this.dangers) {
            if (danger.switches.stream().allMatch(flag -> variables.get(flag) != 0)) {
                this.markDanger(places, danger, regions);
            }
        }

        this.markUnits(game, places, true);
        this.deadly.add(places);
    }

    private void markDanger(@NotNull BitSet places, @NotNull Danger danger, @NotNull TriggerRegions regions) {
        BitSet clear = new BitSet();

        for (RectangleRegion shelter : danger.shelters) {
            this.markArea(clear, shelter, regions.resolve(shelter), -MARGIN);
        }

        BitSet covered = new BitSet();

        this.markArea(covered, danger.region, regions.resolve(danger.region), MARGIN);
        covered.andNot(clear);
        places.or(covered);
    }

    private void markArea(@NotNull BitSet places, @NotNull RectangleRegion size, @NotNull WorldRegion place, int margin) {
        int halfWidth = (size.getRight() - size.getLeft()) / 2 + margin;
        int halfHeight = (size.getBottom() - size.getTop()) / 2 + margin;

        this.mark(places, place.getCenterX() - halfWidth, place.getCenterY() - halfHeight, place.getCenterX() + halfWidth,
                  place.getCenterY() + halfHeight, true);
    }

    /**
     * Marks the boxes of the units about the course: those that move, or takes those that stand out of the walkable places.
     */
    private void markUnits(@NotNull Game game, @NotNull BitSet places, boolean moving) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();

            if (type == null || type == this.unitType || !unit.isInGame() || (table.get(UnitProperties.MOTION_PROFILE, type) != null) != moving) {
                continue;
            }

            CollisionShape box = table.get(UnitProperties.COLLISION, type);
            int margin = this.reach + (moving ? MARGIN : 0);

            this.mark(places, unit.getPositionX() - box.getLeft() - margin, unit.getPositionY() - box.getUp() - margin,
                      unit.getPositionX() + box.getRight() + margin, unit.getPositionY() + box.getDown() + margin, moving);
        }
    }

    private void mark(@NotNull BitSet places, int left, int top, int right, int bottom, boolean value) {
        for (int row = Math.max(0, top / STEP); row < this.rowCount && row * STEP + STEP / 2 <= bottom; row++) {
            for (int column = Math.max(0, left / STEP); column < this.columnCount && column * STEP + STEP / 2 <= right; column++) {
                if (column * STEP + STEP / 2 >= left && row * STEP + STEP / 2 >= top) {
                    places.set(row * this.columnCount + column, value);
                }
            }
        }
    }

    private boolean isClear(int place, int from, int to) {
        for (int tick = Math.max(0, from - MARGIN_TICKS); tick <= to + MARGIN_TICKS; tick++) {
            if (tick >= this.deadly.size() || this.deadly.get(tick).get(place)) {
                return false;
            }
        }

        return true;
    }

    /**
     * Finds the quickest way from a position into a location that is clear at every tick. The unit drives {@value #STEP} world units in
     * {@value #STRAIGHT_TICKS} ticks, or diagonally in {@value #DIAGONAL_TICKS}, or stands.
     *
     * @param x         the x position the unit starts at
     * @param y         the y position the unit starts at
     * @param startTick the tick it starts at
     * @param goal      the location
     * @return the way, or {@code null} if there is none
     */
    @Nullable Way findWay(int x, int y, int startTick, @NotNull RectangleRegion goal) {
        int left = Math.max(0, Math.min(x, goal.getLeft()) / STEP - WINDOW);
        int top = Math.max(0, Math.min(y, goal.getTop()) / STEP - WINDOW);
        int width = Math.min(this.columnCount, Math.max(x, goal.getRight()) / STEP + WINDOW) - left;
        int height = Math.min(this.rowCount, Math.max(y, goal.getBottom()) / STEP + WINDOW) - top;
        int size = width * height;

        List<int[]> origins = new ArrayList<>();
        int start = Math.clamp((y / STEP - top) * width + x / STEP - left, 0, size - 1);

        for (int time = 0; time <= LONGEST_WAY + DIAGONAL_TICKS; time++) {
            origins.add(null);
        }

        this.reachPlace(origins, 0, start, start, size);

        for (int time = 0; time < LONGEST_WAY; time++) {
            int[] reached = origins.get(time);

            for (int cell = 0; reached != null && cell < size; cell++) {
                if (reached[cell] == UNSEEN) {
                    continue;
                }

                int column = left + cell % width;
                int row = top + cell / width;

                if (goal.contains(column * STEP + STEP / 2, row * STEP + STEP / 2)) {
                    return this.createWay(origins, time, cell, startTick, left, top, width);
                }

                for (int direction = 0; direction < DIRECTION_COUNT; direction++) {
                    int nextColumn = column + direction % DIRECTION_COLUMNS - 1;
                    int nextRow = row + direction / DIRECTION_COLUMNS - 1;
                    int next = nextRow * this.columnCount + nextColumn;
                    int ticks = direction == STANDING_DIRECTION ? 1 : direction % 2 == 0 ? DIAGONAL_TICKS : STRAIGHT_TICKS;
                    int now = startTick + time;

                    if (nextColumn >= left && nextRow >= top && nextColumn < left + width && nextRow < top + height && this.walkable.get(next) &&
                        this.isClear(next, now, now + ticks)) {
                        this.reachPlace(origins, time + ticks, (nextRow - top) * width + nextColumn - left, cell, size);
                    }
                }
            }
        }

        return null;
    }

    private void reachPlace(@NotNull List<int @Nullable []> origins, int time, int cell, int origin, int size) {
        int[] reached = origins.get(time);

        if (reached == null) {
            reached = new int[size];

            Arrays.fill(reached, UNSEEN);
            origins.set(time, reached);
        }

        if (reached[cell] == UNSEEN) {
            reached[cell] = origin;
        }
    }

    private @NotNull Way createWay(@NotNull List<int @Nullable []> origins, int endTime, int endCell, int startTick, int left, int top, int width) {
        int[] places = new int[endTime + 1];
        int time = endTime;
        int cell = endCell;

        while (true) {
            int place = (top + cell / width) * this.columnCount + left + cell % width;

            places[time] = place;

            if (time == 0) {
                return new Way(startTick, places, this.columnCount);
            }

            int[] reached = origins.get(time);

            if (reached == null) {
                throw Exceptions.newIllegalStateException("The way has a gap at {0}.", time);
            }

            int origin = reached[cell];
            int moved = Math.abs(origin % width - cell % width) + Math.abs(origin / width - cell / width);
            int ticks = moved == 0 ? 1 : moved == 1 ? STRAIGHT_TICKS : DIAGONAL_TICKS;

            for (int step = 1; step < ticks; step++) {
                places[time - step] = place;
            }

            time -= ticks;
            cell = origin;
        }
    }
}
