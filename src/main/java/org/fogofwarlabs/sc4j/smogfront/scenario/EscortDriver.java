package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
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
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.MinuteEnergySystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerVariableUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Leads the escorts of the custom map The Long Seal with the orders people would give them. A careful leader keeps his fighters around the core,
 * sends them at the enemies he sees near it and at the barricade, deploys a Scrubber at the edge of every smog bank on the way and chooses the
 * road at a fork. An unprepared one does the same without a Scrubber, a careless one only sends everybody after the core from time to time, and
 * an idle one gives no order at all.
 */
final class EscortDriver implements TickInputs {
    /**
     * The smog banks of the map, by the names their variables and locations carry.
     */
    static final @NotNull List<@NotNull String> BANKS = List.of("weir", "yard", "sump", "mire", "row", "kiln", "cut", "glass");

    private static final int CELL = 32;
    private static final int ASLEEP = 1;
    private static final int FORK_COUNT = 2;

    private static final int REPAIR_ENERGY = 50;
    private static final int REPAIR_HEALTH = 90;

    private static final int ORDER_INTERVAL = 16;
    private static final int CARELESS_INTERVAL = 160;
    private static final int SLOT_TICKS = 3;

    private static final int BANK_DISTANCE = 20 * CELL;
    private static final int THREAT_DISTANCE = 12 * CELL;
    private static final int REACH_DISTANCE = 4 * CELL;
    private static final int GUARD_DISTANCE = 2 * CELL;
    private static final int EDGE_DISTANCE = 2 * CELL;

    private static final int @NotNull [] @NotNull [] GUARD_OFFSETS = {{2, 0}, {-2, 1}, {1, 3}, {1, -3}, {4, 2},
                                                                      {4, -2}, {-3, -2}, {3, 0}, {-1, -4}, {-1, 4}};

    /**
     * How a leader leads.
     */
    enum Conduct {
        /**
         * Guards the core, fights what comes near it and deploys a Scrubber at the edge of every smog bank.
         */
        CAREFUL,
        /**
         * Like a careful leader, but without ever deploying a Scrubber.
         */
        UNPREPARED,
        /**
         * Sends everybody after the core from time to time.
         */
        CARELESS,
        /**
         * Gives no order.
         */
        IDLE
    }

    /**
     * One person who leads an escort: the slot, how the person leads and which road is taken at a fork.
     */
    static final class Leader {
        private final int slotIndex;
        private final @NotNull Conduct conduct;
        private final boolean shortRoad;

        /**
         * Creates a {@link Leader} instance.
         *
         * @param slotIndex the slot of the person
         * @param conduct   how the person leads
         * @param shortRoad {@code true} to take the short road through the smog at a fork, {@code false} for the long open one
         */
        Leader(int slotIndex, @NotNull Conduct conduct, boolean shortRoad) {
            this.slotIndex = slotIndex;
            this.conduct   = conduct;
            this.shortRoad = shortRoad;
        }

        /**
         * @return the slot of the person
         */
        int getSlotIndex() {
            return this.slotIndex;
        }

        /**
         * @return how the person leads
         */
        @NotNull Conduct getConduct() {
            return this.conduct;
        }
    }

    /**
     * Reads a variable of the map.
     *
     * @param game   the game
     * @param name   the name of the variable
     * @param player the player whose value is read
     * @return the value, or {@code -1} if the map has no such variable
     */
    static int get(@NotNull Game game, @NotNull String name, @NotNull Player player) {
        CustomMapData data = CustomMapUtils.findData(game);
        TriggerVariable variable = data != null ? data.findVariable(name) : null;

        return variable != null ? TriggerVariableUtils.get(game, variable, player) : -1;
    }

    private static int getDistance(@NotNull Unit unit, int x, int y) {
        return Math.max(Math.abs(unit.getPositionX() - x), Math.abs(unit.getPositionY() - y));
    }

    private final @NotNull SmogfrontContent content;
    private final @NotNull List<@NotNull Leader> leaders;
    private final int shift;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull MutableOrderTarget target;

    private final @NotNull OrderType move;
    private final @NotNull OrderType attackMove;
    private final @NotNull OrderType deploy;
    private final @NotNull OrderType pack;
    private final @NotNull OrderType repair;

    private final @NotNull UnitType core;
    private final @NotNull UnitType scrubber;
    private final @NotNull UnitType workingScrubber;
    private final @NotNull UnitType proctor;

    /**
     * Creates an {@link EscortDriver} instance.
     *
     * @param content the game's content
     * @param leaders the leaders
     * @param seed    the seed of the game, which decides the places the fighters take around the core
     */
    EscortDriver(@NotNull SmogfrontContent content, @NotNull List<@NotNull Leader> leaders, long seed) {
        this.content = content;
        this.leaders = List.copyOf(leaders);
        this.shift   = Math.floorMod(seed, GUARD_OFFSETS.length);

        this.command = content.getCommands().getOrderCommand();
        this.target  = new MutableOrderTarget();

        this.move       = this.getOrder("move");
        this.attackMove = this.getOrder("attack-move");
        this.deploy     = this.getOrder("deploy");
        this.pack       = this.getOrder("pack");
        this.repair     = this.getOrder("emergency-repair");

        this.core            = this.getUnitType("crawler-packed");
        this.scrubber        = this.getUnitType("scrubber");
        this.workingScrubber = this.getUnitType("scrubber-deployed");
        this.proctor         = this.getUnitType("proctor");
    }


    /**
     * Hands over the commands of a tick. Every leader gives orders in ticks of his own.
     *
     * @param game the game in its state before the tick's commands
     * @param tick the tick
     * @param sink the sink of the commands, which executes them
     */
    @Override
    public void submitInputs(@NotNull Game game, int tick, @NotNull CommandSink sink) {
        Unit core = this.findCore(game);

        for (Leader leader : this.leaders) {
            Player player = CustomMapUtils.findPlayer(game, leader.slotIndex);
            int interval = leader.conduct == Conduct.CARELESS ? CARELESS_INTERVAL : ORDER_INTERVAL;

            if (player == null || core == null || leader.conduct == Conduct.IDLE || tick % interval != leader.slotIndex * SLOT_TICKS ||
                game.getOutcome().getOutcome(player) != PlayerOutcome.PLAYING) {
                continue;
            }

            List<Unit> units = this.findUnits(game, player);

            if (this.chooseRoad(game, sink, leader, player, units)) {
                units.removeFirst();
            }

            if (leader.conduct != Conduct.CARELESS) {
                this.lead(game, sink, leader, player, units, core);
            } else {
                for (Unit unit : units) {
                    this.submit(game, sink, player, unit, this.attackMove, core.getPositionX(), core.getPositionY());
                }
            }
        }
    }

    /**
     * Finds the core of the convoy.
     *
     * @param game the game
     * @return the core, or {@code null} when it is lost
     */
    @Nullable Unit findCore(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.isInGame() && unit.findType() == this.core) {
                return unit;
            }
        }

        return null;
    }

    /**
     * Finds the units of a person, fighters first.
     *
     * @param game   the game
     * @param player the player of the person
     * @return the units
     */
    @NotNull List<@NotNull Unit> findUnits(@NotNull Game game, @NotNull Player player) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        List<Unit> units = new ArrayList<>();
        List<Unit> helpers = new ArrayList<>();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findOwner() == player && unit.isInGame()) {
                (this.isFighter(unit) ? units : helpers).add(unit);
            }
        }

        units.addAll(helpers);

        return units;
    }

    private void lead(@NotNull Game game, @NotNull CommandSink sink, @NotNull Leader leader, @NotNull Player player,
                      @NotNull List<@NotNull Unit> units, @NotNull Unit core) {
        RectangleRegion edge = leader.conduct == Conduct.CAREFUL ? this.findEdge(game, player, core) : null;
        Unit threat = this.findThreat(game, player, core);
        RectangleRegion barricade = get(game, "cut", player) == 1 ? this.getLocation(game, "barricade") : null;
        int place = leader.slotIndex + this.shift;

        for (Unit unit : units) {
            if (unit.findType() == this.scrubber || unit.findType() == this.workingScrubber) {
                this.leadScrubber(game, sink, player, unit, core, edge);
            } else if (unit.findType() == this.proctor) {
                if (get(game, "health", player) < REPAIR_HEALTH &&
                    MinuteEnergySystem.getPoints(game.getSystem(EnergySystem.KEY), unit) >= REPAIR_ENERGY) {
                    this.target.setUnit(core);

                    sink.submit(player, this.command, this.command.create(game, unit, this.repair, this.target, false));
                } else {
                    this.submit(game, sink, player, unit, this.move, core.getPositionX(), core.getPositionY());
                }
            } else if (threat != null) {
                if (getDistance(unit, threat.getPositionX(), threat.getPositionY()) > REACH_DISTANCE) {
                    this.submit(game, sink, player, unit, this.attackMove, threat.getPositionX(), threat.getPositionY());
                }
            } else if (barricade != null) {
                this.submit(game, sink, player, unit, this.attackMove, barricade.getCenterX(), barricade.getCenterY());
            } else {
                int[] offset = GUARD_OFFSETS[place++ % GUARD_OFFSETS.length];
                int x = core.getPositionX() + offset[0] * CELL;
                int y = core.getPositionY() + offset[1] * CELL;

                if (getDistance(unit, x, y) > GUARD_DISTANCE) {
                    this.submit(game, sink, player, unit, this.attackMove, x, y);
                }
            }
        }
    }

    private void leadScrubber(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player player,
                              @NotNull Unit unit, @NotNull Unit core, @Nullable RectangleRegion edge) {
        boolean working = unit.findType() == this.workingScrubber;
        boolean onEdge = edge != null && getDistance(unit, edge.getCenterX(), edge.getCenterY()) <= EDGE_DISTANCE;

        if (working != onEdge) {
            this.target.setNone();

            sink.submit(player, this.command, this.command.create(game, unit, working ? this.pack : this.deploy, this.target, false));
        } else if (!working && edge != null) {
            this.submit(game, sink, player, unit, this.move, edge.getCenterX(), edge.getCenterY());
        } else if (!working) {
            this.submit(game, sink, player, unit, this.move, core.getPositionX(), core.getPositionY());
        }
    }

    /**
     * Sends the first unit to the sign of a road while the core waits at a fork.
     */
    private boolean chooseRoad(@NotNull Game game, @NotNull CommandSink sink, @NotNull Leader leader, @NotNull Player player,
                               @NotNull List<@NotNull Unit> units) {
        int fork = get(game, "fork", player);

        if (fork < 1 || fork > FORK_COUNT || units.isEmpty()) {
            return false;
        }

        RectangleRegion sign = this.getLocation(game, "sign-" + fork + (leader.shortRoad ? "-1" : "-2"));

        this.submit(game, sink, player, units.getFirst(), this.move, sign.getCenterX(), sign.getCenterY());

        return true;
    }

    /**
     * Finds the edge of the nearest smog bank whose ambush still sleeps.
     */
    private @Nullable RectangleRegion findEdge(@NotNull Game game, @NotNull Player player, @NotNull Unit core) {
        RectangleRegion nearest = null;
        int distance = BANK_DISTANCE;

        for (String bank : BANKS) {
            RectangleRegion edge = this.getLocation(game, "edge-" + bank);

            if (get(game, "bank-" + bank, player) == ASLEEP && getDistance(core, edge.getCenterX(), edge.getCenterY()) < distance) {
                distance = getDistance(core, edge.getCenterX(), edge.getCenterY());
                nearest  = edge;
            }
        }

        return nearest;
    }

    /**
     * Finds the enemy the person sees nearest to the core.
     */
    private @Nullable Unit findThreat(@NotNull Game game, @NotNull Player player, @NotNull Unit core) {
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        Unit nearest = null;
        int distance = THREAT_DISTANCE;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.isInGame() && unit.findOwner() != null && game.getRelations().isEnemy(player, unit.findOwner()) &&
                visibility.isUnitVisible(player, unit) &&
                getDistance(unit, core.getPositionX(), core.getPositionY()) < distance) {
                distance = getDistance(unit, core.getPositionX(), core.getPositionY());
                nearest  = unit;
            }
        }

        return nearest;
    }

    private boolean isFighter(@NotNull Unit unit) {
        return unit.findType() != this.scrubber && unit.findType() != this.workingScrubber && unit.findType() != this.proctor;
    }

    private void submit(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player player, @NotNull Unit unit,
                        @NotNull OrderType order, int x, int y) {
        this.target.setPoint(x, y);

        sink.submit(player, this.command, this.command.create(game, unit, order, this.target, false));
    }

    private @NotNull RectangleRegion getLocation(@NotNull Game game, @NotNull String name) {
        RectangleRegion location = game.getMap().get(StandardMapData.KEY).findLocation(name);

        if (location == null) {
            throw Exceptions.newIllegalStateException("The map has no location {0}.", name);
        }

        return location;
    }

    private @NotNull OrderType getOrder(@NotNull String name) {
        for (OrderType order : this.content.getOrderTypes()) {
            if (order.getId().getName().equals(name)) {
                return order;
            }
        }

        throw Exceptions.newIllegalStateException("The content has no order {0}.", name);
    }

    private @NotNull UnitType getUnitType(@NotNull String name) {
        for (UnitType type : this.content.getUnitTypes()) {
            if (type.getId().getName().equals(name)) {
                return type;
            }
        }

        throw Exceptions.newIllegalStateException("The content has no unit {0}.", name);
    }
}
