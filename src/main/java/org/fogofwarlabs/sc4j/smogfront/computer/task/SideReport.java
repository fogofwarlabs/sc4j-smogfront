package org.fogofwarlabs.sc4j.smogfront.computer.task;

import org.fogofwarlabs.sc4j.engine.computer.ComputerPlayerSystem;
import org.fogofwarlabs.sc4j.engine.computer.StandardComputerPlayerSystem;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.Opening;
import org.fogofwarlabs.sc4j.smogfront.computer.SmogfrontComputerController;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Observes one side of a simulated game for the report of the simulate task: its workers and the value of its army at the minute marks, the
 * longest time its computer player gave no command while it had workers, a structure that takes resources and alloy, the units that had a
 * place to go to and moved less than {@value #STUCK_SLACK} world units in {@value #STUCK_TIME} ticks, the mobile units that cannot reach
 * the middle of the map, the highest smog density within {@value #START_AREA} world units of its start location at the minute marks, and
 * the number of mobile units it had of each type and of tier 3.
 */
public final class SideReport {
    /**
     * The minutes of game time at which the workers and the army are counted.
     */
    private static final int @NotNull [] MARK_MINUTES = {3, 6, 9};
    private static final int TICKS_PER_MINUTE = 1200;

    /**
     * The alloy from which a player has something to spend.
     */
    private static final int SPENDABLE_ALLOY = 100;

    /**
     * The number of ticks a unit with a place to go to stands before it counts as stuck.
     */
    private static final int STUCK_TIME = 900;
    /**
     * The distance from its target beyond which a standing unit counts as stuck, in world units.
     */
    private static final int STUCK_REACH = 240;
    /**
     * The distance a unit with a place to go to covers at least in that time not to count as stuck, in world units.
     */
    private static final int STUCK_SLACK = 32;

    /**
     * The distance from the start location within which the smog density is measured, in world units: the main base and its husks.
     */
    private static final int START_AREA = 384;
    private static final int HALF = 2;

    private final @NotNull Player player;
    private final @NotNull UnitCatalog catalog;

    private final @Nullable SmogfrontComputerController controller;

    private final int @NotNull [] workers;
    private final int @NotNull [] armyValues;
    private final int @NotNull [] unreachable;
    private final int @NotNull [] startSmog;

    private final long @NotNull [] places;
    private final int @NotNull [] placeTicks;
    private final boolean @NotNull [] reported;
    private final int @NotNull [] countedGenerations;

    private final int @NotNull [] unitCounts;

    private int longestGap;
    private int idleSince;
    private int stuckCount;

    /**
     * Creates a {@link SideReport} instance of a player of a game.
     *
     * @param game    the game
     * @param catalog the catalog of the game's unit types
     * @param player  the player
     */
    public SideReport(@NotNull Game game, @NotNull UnitCatalog catalog, @NotNull Player player) {
        int size = game.getPool(Unit.KIND).getCapacity() + 1;

        this.player  = player;
        this.catalog = catalog;

        this.controller = game.getSystem(ComputerPlayerSystem.KEY) instanceof StandardComputerPlayerSystem system &&
                          system.findController(player) instanceof SmogfrontComputerController found ? found : null;

        this.workers     = new int[MARK_MINUTES.length];
        this.armyValues  = new int[MARK_MINUTES.length];
        this.unreachable = new int[MARK_MINUTES.length];
        this.startSmog   = new int[MARK_MINUTES.length];

        this.places             = new long[size];
        this.placeTicks         = new int[size];
        this.reported           = new boolean[size];
        this.countedGenerations = new int[size];

        this.unitCounts = new int[catalog.getTypes().size()];

        this.longestGap = 0;
        this.idleSince  = 0;
        this.stuckCount = 0;
    }


    /**
     * Observes the side after a tick.
     *
     * @param game    the game
     * @param content the content of the mod
     */
    public void observe(@NotNull Game game, @NotNull SmogfrontContent content) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        OrderSystem orders = game.getSystem(OrderSystem.KEY);
        PathfindingSystem paths = game.getSystem(PathfindingSystem.KEY);
        GridTopology grid = game.getTerrain().getTileGrid();

        int tick = game.getTick();
        int mark = this.findMark(tick);
        int workerCount = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();

            if (unit.findOwner() != this.player || type == null || !unit.isComplete() || !this.catalog.isMobile(type)) {
                continue;
            }

            boolean worker = this.catalog.isWorker(type);
            int generation = pool.getGeneration(unit.getIndex()) + 1;

            workerCount += worker ? 1 : 0;

            if (this.countedGenerations[unit.getIndex()] != generation) {
                this.countedGenerations[unit.getIndex()] = generation;

                this.unitCounts[this.catalog.indexOf(this.catalog.getMainType(type))]++;
            }

            this.observeStanding(unit, orders, tick);

            if (mark >= 0) {
                this.workers[mark] += worker ? 1 : 0;
                this.armyValues[mark] += !worker && this.catalog.isFighter(type) ? this.catalog.getValue(type) : 0;
                this.unreachable[mark] += paths.isReachable(unit, grid.getWorldWidth() / HALF, grid.getWorldHeight() / HALF) ? 0 : 1;
            }
        }

        if (mark >= 0) {
            this.startSmog[mark] = this.measureStartSmog(game, grid);
        }

        if (this.controller != null) {
            boolean able = workerCount > 0 && !this.controller.getWorld().getDepots().isEmpty() &&
                           game.getSystem(EconomySystem.KEY).getAmount(this.player, content.getAlloy()) >= SPENDABLE_ALLOY;

            this.idleSince  = able ? Math.max(this.idleSince, this.controller.getWorld().getTally().getLastCommandTick()) : tick;
            this.longestGap = Math.max(this.longestGap, tick - this.idleSince);
        }
    }

    /**
     * Finds the highest smog density on the cells within {@value #START_AREA} world units of the start location of the player's slot, or
     * {@code -1} without one.
     */
    private int measureStartSmog(@NotNull Game game, @NotNull GridTopology grid) {
        PlayerSlot slot = game.findSlot(this.player);
        MapModel map = game.findMap();
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        int highest = -1;

        for (StartLocation location : map != null && slot != null ? map.getStartLocations() : List.<StartLocation>of()) {
            if (location.getSlotIndex() != slot.getSlotIndex()) {
                continue;
            }

            for (int row = 0; row < grid.getRowCount(); row++) {
                for (int column = 0; column < grid.getColumnCount(); column++) {
                    if (IntegerMathUtils.isWithinDistance(grid.getCenterX(column, row), grid.getCenterY(column, row), location.getX(),
                                                          location.getY(), START_AREA)) {
                        highest = Math.max(highest, smog.getDensity(column, row));
                    }
                }
            }
        }

        return highest;
    }

    private int findMark(int tick) {
        for (int index = 0; index < MARK_MINUTES.length; index++) {
            if (tick == MARK_MINUTES[index] * TICKS_PER_MINUTE) {
                return index;
            }
        }

        return -1;
    }

    private void observeStanding(@NotNull Unit unit, @NotNull OrderSystem orders, int tick) {
        int index = unit.getIndex();
        long place = (long) unit.getPositionX() << Integer.SIZE | unit.getPositionY();
        boolean going = orders.findOrderTargetUnit(unit) == null && orders.findOrderType(unit) != null &&
                        (orders.getOrderTargetX(unit) != 0 || orders.getOrderTargetY(unit) != 0) &&
                        !IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), orders.getOrderTargetX(unit),
                                                           orders.getOrderTargetY(unit), STUCK_REACH);

        if (!going || !IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(), (int) (this.places[index] >>> Integer.SIZE),
                                                         (int) this.places[index], STUCK_SLACK)) {
            this.places[index]     = place;
            this.placeTicks[index] = tick;
            this.reported[index]   = false;
        } else if (tick - this.placeTicks[index] >= STUCK_TIME && !this.reported[index]) {
            this.reported[index] = true;

            this.stuckCount++;
        }
    }

    /**
     * Describes the side in one line of the task's report.
     *
     * @param game the game
     * @return the description
     */
    public @NotNull String describe(@NotNull Game game) {
        PlayerSlot slot = game.findSlot(this.player);
        StringBuilder text = new StringBuilder();

        text.append("slot=").append(slot != null ? slot.getSlotIndex() : -1);
        text.append(" team=").append(slot != null ? slot.getTeam() : -1);
        text.append(" faction=").append(slot != null && slot.findFaction() != null ? slot.findFaction().getId().getName() : "none");
        text.append(" level=").append(this.controller != null ? this.controller.getLevel().getName() : "idle");
        text.append(" opening=").append(this.controller != null ? Opening.OPENINGS.indexOf(this.controller.getWorld().getOpening()) : -1);
        text.append(" outcome=").append(game.getOutcome().getOutcome(this.player));
        text.append(" workers=").append(this.join(this.workers));
        text.append(" army=").append(this.join(this.armyValues));
        text.append(" unreachable=").append(this.join(this.unreachable));
        text.append(" startSmog=").append(this.join(this.startSmog));
        text.append(" gap=").append(this.longestGap);
        text.append(" stuck=").append(this.stuckCount);

        for (ComputerDeed deed : ComputerDeed.values()) {
            text.append(' ').append(deed.name().toLowerCase(Locale.ROOT)).append('=');
            text.append(this.controller != null ? this.controller.getWorld().getTally().getCount(deed) : 0);
        }

        text.append(" tier3=").append(this.countTierThree());
        text.append(" units=");

        for (int index = 0; index < this.unitCounts.length; index++) {
            if (this.unitCounts[index] > 0) {
                text.append(this.catalog.getTypes().get(index).getId().getName()).append(':').append(this.unitCounts[index]).append(',');
            }
        }

        return text.toString();
    }

    /**
     * Counts the units of tier 3 the player had: air units and units with abilities.
     */
    private int countTierThree() {
        int count = 0;

        for (int index = 0; index < this.unitCounts.length; index++) {
            UnitType type = this.catalog.getTypes().get(index);

            if (this.catalog.isAirborne(type) || this.catalog.isCaster(type)) {
                count += this.unitCounts[index];
            }
        }

        return count;
    }

    private @NotNull String join(int @NotNull [] values) {
        StringBuilder text = new StringBuilder();

        for (int index = 0; index < values.length; index++) {
            text.append(index > 0 ? "/" : "").append(values[index]);
        }

        return text.toString();
    }
}
