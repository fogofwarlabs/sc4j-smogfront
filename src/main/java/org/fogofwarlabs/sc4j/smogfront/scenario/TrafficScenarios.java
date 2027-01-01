package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The situations of the scenario task that show how moving units deal with standing units and buildings and what a worker does after it
 * built: a Warden that walks through a row of idle own Wardens ({@code row-idle}), of own Wardens that hold their position
 * ({@code row-hold}) and of unarmed enemy Jacks ({@code row-enemy}); a Warden and a packed Crawler sent to a point behind a building
 * ({@code building-pass}); and a Tender that builds two buildings, the second queued behind the first, and then gathers, queued behind
 * both ({@code build-queue}).
 */
final class TrafficScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("row-idle", "row-hold", "row-enemy", "building-pass", "build-queue");

    private static final int ROW_Y = 1150;
    private static final int ROW_START_X = 1000;
    private static final int ROW_FIRST_X = 1150;
    private static final int ROW_STEP = 100;
    private static final int ROW_COUNT = 4;
    private static final int ROW_TARGET_X = 1650;
    private static final int ROW_TICKS = 900;

    private static final int PASS_TICKS = 1500;
    private static final int REST_TICKS = 40;
    private static final int HUSK_RANGE = 3000;

    private final @NotNull SmogfrontContent content;

    /**
     * Creates a {@link TrafficScenarios} instance.
     *
     * @param content the game's content
     */
    TrafficScenarios(@NotNull SmogfrontContent content) {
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
            case "row-idle" -> this.runRow(field, lines, "warden", false, false);
            case "row-hold" -> this.runRow(field, lines, "warden", true, false);
            case "row-enemy" -> this.runRow(field, lines, "jack-sensor", false, true);
            case "building-pass" -> this.runBuildingPass(field, lines);
            case "build-queue" -> this.runBuildQueue(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Sends a Warden along a row of four standing units on its straight line, idle or holding their position, own or of the enemy, and
     * reports when it arrived, the ticks its box overlapped a standing unit, the ticks a standing unit was moved while it stood and how far
     * each standing unit moved in all.
     */
    private void runRow(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines, @NotNull String rowType, boolean holding, boolean enemy) {
        StandardOrders orders = this.content.getOrders();
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);
        Player rowOwner = enemy ? field.getFaber() : field.getSeren();
        List<Unit> row = field.spawnBlock(rowOwner, rowType, ROW_COUNT, ROW_COUNT, ROW_FIRST_X, ROW_Y, ROW_STEP);
        Unit mover = field.spawn(field.getSeren(), "warden", ROW_START_X, ROW_Y);

        field.run(5);

        ActionVerdict hold = holding ? field.order(row.get(0), orders.getType(StandardOrder.HOLD_POSITION), OrderTarget.NONE) : ActionVerdict.ALLOWED;

        if (holding) {
            field.orderAll(row.subList(1, row.size()), orders.getType(StandardOrder.HOLD_POSITION), OrderTarget.NONE);
        }

        field.run(5);

        int[] startX = new int[row.size()];
        int[] startY = new int[row.size()];

        for (int index = 0; index < row.size(); index++) {
            startX[index] = row.get(index).getPositionX();
            startY[index] = row.get(index).getPositionY();
        }

        field.order(mover, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(ROW_TARGET_X, ROW_Y));

        int arrivedTick = -1;
        int overlapTicks = 0;
        int shovedTicks = 0;
        int ownMoveTicks = 0;

        for (int tick = 1; tick <= ROW_TICKS; tick++) {
            OrderType[] before = new OrderType[row.size()];
            int[] beforeX = new int[row.size()];
            int[] beforeY = new int[row.size()];

            for (int index = 0; index < row.size(); index++) {
                before[index]  = orderSystem.findOrderType(row.get(index));
                beforeX[index] = row.get(index).getPositionX();
                beforeY[index] = row.get(index).getPositionY();
            }

            field.run(1);

            for (int index = 0; index < row.size(); index++) {
                Unit unit = row.get(index);
                boolean moved = unit.getPositionX() != beforeX[index] || unit.getPositionY() != beforeY[index];
                boolean standing = this.isStandingOrder(field, unit, before[index]) &&
                                   this.isStandingOrder(field, unit, orderSystem.findOrderType(unit));

                if (moved && standing) {
                    shovedTicks++;
                } else if (moved) {
                    ownMoveTicks++;
                }
            }

            if (field.countOverlapping(row, mover) > 0) {
                overlapTicks++;
            }

            boolean near = field.getDistance(mover, ROW_TARGET_X, ROW_Y) <= ROW_STEP / 2;

            if (arrivedTick < 0 && near && orderSystem.findOrderType(mover) != orders.getType(StandardOrder.MOVE)) {
                arrivedTick = tick;
            }
        }

        StringBuilder moves = new StringBuilder();

        for (int index = 0; index < row.size(); index++) {
            Unit unit = row.get(index);

            moves.append(' ').append(Math.round(Math.hypot(unit.getPositionX() - startX[index], unit.getPositionY() - startY[index])));
        }

        lines.add("a warden through a row of " + ROW_COUNT + " " + (enemy ? "enemy " : "own ") + rowType + "s " +
                  (holding ? "holding (order " + hold + ")" : "idle") + ": arrived in tick " + arrivedTick + ", ticks overlapping a standing unit " +
                  overlapTicks + ", ticks a standing unit was moved " + shovedTicks + ", ticks of own moves " + ownMoveTicks +
                  ", distance each moved" + moves + ", " + field.describe(mover));
    }

    /**
     * Checks whether an order lets a unit stand: the idle order of its type or the hold order.
     */
    private boolean isStandingOrder(@NotNull ScenarioField field, @NotNull Unit unit, @Nullable OrderType order) {
        UnitType type = unit.findType();

        return order != null && type != null &&
               (order == this.content.getOrders().getType(StandardOrder.HOLD_POSITION) ||
                order == field.getGame().getContent().getTable(UnitType.KIND).get(UnitProperties.IDLE_ORDER, type));
    }

    /**
     * Sends a Warden and a packed Crawler each to a point behind a building that stands on its straight line, and reports when each came to
     * rest, the nearest gap between its box and the building, the ticks its box touched the building and how far from its point it ended.
     */
    private void runBuildingPass(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        UnitBounds bounds = field.getGame().getUnitBounds();
        Unit habitat = field.spawn(field.getSeren(), "habitat", 1300, 1100);
        Unit foundry = field.spawn(field.getSeren(), "foundry", 1300, 1700);
        Unit warden = field.spawn(field.getSeren(), "warden", 1100, 1100);
        Unit crawler = field.spawn(field.getFaber(), "crawler-packed", 1000, 1700);
        List<Unit> movers = List.of(warden, crawler);
        List<Unit> buildings = List.of(habitat, foundry);
        int[] targetX = {1500, 1650};
        int[] targetY = {1100, 1700};

        field.run(5);
        field.order(warden, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(targetX[0], targetY[0]));
        field.order(crawler, orders.getType(StandardOrder.MOVE), OrderTarget.ofPoint(targetX[1], targetY[1]));

        int[] nearest = {Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] touching = new int[movers.size()];
        int[] restTick = new int[movers.size()];
        int[] still = new int[movers.size()];
        int[] lastX = new int[movers.size()];
        int[] lastY = new int[movers.size()];

        for (int tick = 1; tick <= PASS_TICKS; tick++) {
            field.run(1);

            for (int index = 0; index < movers.size(); index++) {
                Unit mover = movers.get(index);
                int gap = bounds.getGap(mover, buildings.get(index));
                boolean moved = mover.getPositionX() != lastX[index] || mover.getPositionY() != lastY[index];

                nearest[index] = Math.min(nearest[index], gap);
                touching[index] += gap == 0 ? 1 : 0;
                still[index]   = moved ? 0 : still[index] + 1;
                lastX[index]   = mover.getPositionX();
                lastY[index]   = mover.getPositionY();

                if (restTick[index] == 0 && still[index] >= REST_TICKS) {
                    restTick[index] = tick - REST_TICKS;
                }
            }
        }

        for (int index = 0; index < movers.size(); index++) {
            Unit mover = movers.get(index);

            lines.add(field.describe(mover) + " to a point behind a " + field.describe(buildings.get(index)) + ": at rest in tick " +
                      restTick[index] + ", nearest gap to the building " + nearest[index] + ", ticks touching it " + touching[index] + ", ends " +
                      field.getDistance(mover, targetX[index], targetY[index]) + " from its point");
        }
    }

    /**
     * Orders an idle Tender to build a Habitat and, queued behind it, a second one and the gather order on the Husk nearest to it, and reports
     * which were built and what the Tender does afterwards.
     */
    private void runBuildQueue(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        OrderSystem orderSystem = field.getGame().getSystem(OrderSystem.KEY);
        UnitType habitat = field.getType("habitat");
        Unit worker = field.spawn(field.getSeren(), "tender", 1000, 1150);

        field.setAlloy(field.getSeren(), 1000);
        field.run(5);

        ActionVerdict first = field.build(worker, "habitat", 1150, 1150);
        ActionVerdict second = field.order(worker, orders.getType(StandardOrder.BUILD), OrderTarget.of(1300, 1150, null, habitat), true);
        Unit husk = field.getGame().getSystem(HarvestSystem.KEY).findResourceContainer(this.content.getAlloy(), 1000, 1150, HUSK_RANGE,
                                                                                       UnitFilter.ANY);
        ActionVerdict gather = husk != null ? field.order(worker, orders.getType(StandardOrder.GATHER), OrderTarget.ofUnit(husk), true)
                                            : ActionVerdict.UNSUPPORTED;

        lines.add("first habitat at 1150,1150: " + first + ", second at 1300,1150 queued: " + second + ", gather queued: " + gather +
                  ", alloy 1000 -> " + field.getAlloy(field.getSeren()));

        List<Unit> built = new ArrayList<>();
        int ticks = 0;

        while (ticks < 3000 && (built.size() < 2 || !built.get(built.size() - 1).isComplete())) {
            field.run(1);
            ticks++;
            built = field.findUnits(field.getSeren(), "habitat");
        }

        field.run(REST_TICKS);

        StringBuilder habitats = new StringBuilder();

        for (Unit unit : built) {
            habitats.append(' ').append(unit.getPositionX()).append(',').append(unit.getPositionY()).append(" complete ").append(unit.isComplete());
        }

        OrderType order = orderSystem.findOrderType(worker);

        lines.add("habitats" + habitats + " after " + ticks + " ticks; the tender's order is " + (order != null ? order.getId().getName() : "none") +
                  ", " + field.describe(worker) + ", alloy " + field.getAlloy(field.getSeren()));
    }
}
