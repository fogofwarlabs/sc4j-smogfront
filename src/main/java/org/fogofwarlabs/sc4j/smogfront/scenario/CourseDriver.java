package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.command.CommandSink;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerOutcome;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.TickInputs;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariable;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerVariableUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives the runners of the custom map Pall Runner with move orders, as people would give them: a careful runner takes from room to room the
 * quickest way a {@link CourseChart} finds clear, a careless one drives straight to the next room whatever happens there.
 */
final class CourseDriver implements TickInputs {
    private static final int LOOK_AHEAD = 4;
    private static final int ORDER_INTERVAL = 2;
    private static final int CARELESS_INTERVAL = 10;
    private static final int RETRY_TICKS = 10;
    private static final int LARGEST_DRIFT = 48;

    /**
     * One driven runner: its slot, when it starts, how it drives and the way it is on.
     */
    static final class Runner {
        private final int slotIndex;
        private final int startTick;
        private final boolean careful;

        private final @NotNull List<@NotNull Integer> arrivals;
        private CourseChart.@Nullable Way way;
        private int wayRoom;
        private int nextSearch;
        private int lostWays;

        /**
         * Creates a {@link Runner} instance.
         *
         * @param slotIndex the slot of the runner
         * @param startTick the tick the runner starts at
         * @param careful   {@code true} for a careful runner, {@code false} for a careless one
         */
        Runner(int slotIndex, int startTick, boolean careful) {
            this.slotIndex = slotIndex;
            this.startTick = startTick;
            this.careful   = careful;

            this.arrivals   = new ArrayList<>();
            this.way        = null;
            this.wayRoom    = 0;
            this.nextSearch = 0;
            this.lostWays   = 0;
        }

        /**
         * @return the slot of the runner
         */
        int getSlotIndex() {
            return this.slotIndex;
        }

        /**
         * @return {@code true} if the runner is careful, {@code false} otherwise
         */
        boolean isCareful() {
            return this.careful;
        }

        /**
         * @return the tick the runner first came to each room after the first
         */
        @NotNull List<@NotNull Integer> getArrivals() {
            return this.arrivals;
        }

        /**
         * @return how often the runner drifted off its way and looked for a new one
         */
        int getLostWays() {
            return this.lostWays;
        }
    }

    private final @Nullable CourseChart chart;
    private final @NotNull List<@NotNull Runner> runners;
    private final @NotNull UnitType unitType;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull MutableOrderTarget target;

    /**
     * Creates a {@link CourseDriver} instance.
     *
     * @param content  the game's content
     * @param unitType the type of the unit the runners drive
     * @param chart    the chart of the course, or {@code null} without a careful runner
     * @param runners  the runners
     */
    CourseDriver(@NotNull SmogfrontContent content, @NotNull UnitType unitType, @Nullable CourseChart chart, @NotNull List<@NotNull Runner> runners) {
        this.chart    = chart;
        this.runners  = List.copyOf(runners);
        this.unitType = unitType;

        this.command = content.getCommands().getOrderCommand();
        this.target  = new MutableOrderTarget();
    }


    /**
     * Hands over the commands of a tick: a move order for every runner that needs one.
     *
     * @param game the game in its state before the tick's commands
     * @param tick the tick
     * @param sink the sink of the commands, which executes them
     */
    @Override
    public void submitInputs(@NotNull Game game, int tick, @NotNull CommandSink sink) {
        for (Runner runner : this.runners) {
            Player player = CustomMapUtils.findPlayer(game, runner.slotIndex);

            if (player == null || tick < runner.startTick || game.getOutcome().getOutcome(player) != PlayerOutcome.PLAYING) {
                continue;
            }

            int room = this.getRoom(game, player);
            Unit unit = this.findUnit(game, player);

            while (runner.arrivals.size() < room - 1) {
                runner.arrivals.add(tick);
            }

            if (unit == null) {
                runner.way = null;
            } else if (runner.careful) {
                this.drive(game, tick, sink, runner, player, unit, room);
            } else if (tick % CARELESS_INTERVAL == 0) {
                RectangleRegion goal = this.getGoal(game, room);

                this.submit(game, sink, player, unit, goal.getCenterX(), goal.getCenterY());
            }
        }
    }

    private void drive(@NotNull Game game, int tick, @NotNull CommandSink sink,
                       @NotNull Runner runner, @NotNull Player player, @NotNull Unit unit, int room) {
        CourseChart.Way way = runner.way;

        if (way != null && runner.wayRoom == room &&
            Math.max(Math.abs(unit.getPositionX() - way.getX(tick)), Math.abs(unit.getPositionY() - way.getY(tick))) > LARGEST_DRIFT) {
            runner.lostWays++;
            way = null;
        }

        if (way != null && runner.wayRoom != room || way != null && tick > way.getEndTick() + RETRY_TICKS) {
            way = null;
        }

        if (way == null && this.chart != null && tick >= runner.nextSearch) {
            way = this.chart.findWay(unit.getPositionX(), unit.getPositionY(), tick, this.getGoal(game, room));

            runner.wayRoom    = room;
            runner.nextSearch = way == null ? tick + RETRY_TICKS : tick;
        }

        runner.way = way;

        if (way != null && tick % ORDER_INTERVAL == 0) {
            this.submit(game, sink, player, unit, way.getX(tick + LOOK_AHEAD), way.getY(tick + LOOK_AHEAD));
        }
    }

    private void submit(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player player, @NotNull Unit unit, int x, int y) {
        this.target.setPoint(x, y);

        sink.submit(player, this.command, this.command.create(game, unit, this.getMove(game), this.target, false));
    }

    private @NotNull OrderType getMove(@NotNull Game game) {
        for (OrderType order : game.getContent().getDefinition().getTypes(OrderType.KIND).getTypes()) {
            if (order.getId().getName().equals("move")) {
                return order;
            }
        }

        throw Exceptions.newIllegalStateException("The content has no move order.");
    }

    private @NotNull RectangleRegion getGoal(@NotNull Game game, int room) {
        String name = room < RunnerScenarios.ROOM_COUNT ? "checkpoint-" + (room + 1) : "goal";
        RectangleRegion goal = game.getMap().get(StandardMapData.KEY).findLocation(name);

        if (goal == null) {
            throw Exceptions.newIllegalStateException("The map has no location {0}.", name);
        }

        return goal;
    }

    private int getRoom(@NotNull Game game, @NotNull Player player) {
        CustomMapData data = CustomMapUtils.findData(game);
        TriggerVariable variable = data != null ? data.findVariable("room") : null;

        return variable != null ? Math.max(1, TriggerVariableUtils.get(game, variable, player)) : 1;
    }

    private @Nullable Unit findUnit(@NotNull Game game, @NotNull Player player) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findOwner() == player && unit.isInGame() && unit.findType() == this.unitType) {
                return unit;
            }
        }

        return null;
    }
}
