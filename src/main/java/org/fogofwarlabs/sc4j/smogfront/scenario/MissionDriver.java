package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.action.PlayerActions;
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
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.simulation.TickInputs;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.MinuteEnergySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.SmogfrontComputerController;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Plays the person of a mission of the campaign.
 * <p>
 * In a mission with a base the game's own computer player decides for the person ({@link #forBase}). In a mission with a Stack it does so until
 * there are enough fighters ({@link #forStack}), while the Proctor stays behind the Dome: then the fighters go to the Stack and stay there until
 * few are left, the Proctor follows them where it is safe and stops the Stack, and the Garrisons train guards who stay at home. In a mission with
 * a column ({@link #forColumn}) the fighters lead it from place to place, a Scrubber deploys at each marked edge until the smog is off it, and at
 * the last place a worker builds.
 */
final class MissionDriver implements TickInputs {
    private static final int CELL = 32;
    private static final int ORDER_INTERVAL = 30;
    private static final int REACH_DISTANCE = 3 * CELL;
    private static final int EDGE_DISTANCE = 2 * CELL;
    private static final int FOLLOWER_DISTANCE = 4 * CELL;
    private static final int THREAT_DISTANCE = 11 * CELL;
    private static final int WAIT_DISTANCE = 6 * CELL;
    private static final int LEAD_FIGHTERS = 5;
    private static final int STOP_ENERGY = 75;

    /**
     * One place on the road of a column: a location, the variable of the smog bank behind it, and the step the mission has to reach before the
     * column goes on.
     */
    static final class Stop {
        private final @NotNull String location;
        private final @Nullable String bank;
        private final int step;

        /**
         * Creates a {@link Stop} instance.
         *
         * @param location the name of the location
         * @param bank     the variable that leaves {@code 0} once the smog bank behind the location is awake, or {@code null} for no bank
         * @param step     the number of the step of the mission from which the column goes on
         */
        Stop(@NotNull String location, @Nullable String bank, int step) {
            this.location = location;
            this.bank     = bank;
            this.step     = step;
        }
    }

    /**
     * Creates a {@link MissionDriver} instance for a mission with a base.
     *
     * @param content the game's content
     * @return the created {@link MissionDriver} instance
     */
    static @NotNull MissionDriver forBase(@NotNull SmogfrontContent content) {
        return new MissionDriver(content, List.of(), null, null, 0);
    }

    /**
     * Creates a {@link MissionDriver} instance for a mission with a base and a Stack that has to be stopped.
     *
     * @param content  the game's content
     * @param place    the name of the location around the Stack
     * @param fighters the number of fighters that march to it
     * @return the created {@link MissionDriver} instance
     */
    static @NotNull MissionDriver forStack(@NotNull SmogfrontContent content, @NotNull String place, int fighters) {
        return new MissionDriver(content, List.of(), null, place, fighters);
    }

    /**
     * Creates a {@link MissionDriver} instance for a mission with a column.
     *
     * @param content  the game's content
     * @param stops    the places of the road in order
     * @param building the name of the building a worker places at the middle of the location of its name, at the last place
     * @return the created {@link MissionDriver} instance
     */
    static @NotNull MissionDriver forColumn(@NotNull SmogfrontContent content, @NotNull List<@NotNull Stop> stops, @NotNull String building) {
        return new MissionDriver(content, stops, building, null, 0);
    }

    /**
     * Counts the fighters among units that stand in a region.
     */
    private static int countFighters(@NotNull List<@NotNull Unit> units, @NotNull RectangleRegion place) {
        int count = 0;

        for (Unit unit : units) {
            count += isFighter(unit) && place.contains(unit.getPositionX(), unit.getPositionY()) ? 1 : 0;
        }

        return count;
    }

    private static boolean isType(@NotNull Unit unit, @NotNull String name) {
        return unit.findType().getId().getName().equals(name);
    }

    private static boolean isFighter(@NotNull Unit unit) {
        return List.of("warden", "bulwark", "bulwark-braced", "zenith", "zenith-set").contains(unit.findType().getId().getName());
    }

    private static int getDistance(@NotNull Unit unit, int x, int y) {
        return Math.max(Math.abs(unit.getPositionX() - x), Math.abs(unit.getPositionY() - y));
    }

    private static @NotNull RectangleRegion getLocation(@NotNull Game game, @NotNull String name) {
        RectangleRegion location = game.getMap().get(StandardMapData.KEY).findLocation(name);

        if (location == null) {
            throw Exceptions.newIllegalStateException("The map has no location {0}.", name);
        }

        return location;
    }

    private final @NotNull SmogfrontContent content;
    private final @NotNull IssueOrderCommandType command;
    private final @NotNull MutableOrderTarget target;

    private final @NotNull List<@NotNull Stop> stops;
    private final @Nullable String building;
    private final @Nullable String stackPlace;
    private final int marchFighters;

    private @Nullable SmogfrontComputerController computer;
    private @NotNull List<@NotNull Unit> marchers;
    private int stop;

    private MissionDriver(@NotNull SmogfrontContent content, @NotNull List<@NotNull Stop> stops, @Nullable String building,
                          @Nullable String stackPlace, int marchFighters) {
        this.content = content;
        this.command = content.getCommands().getOrderCommand();
        this.target  = new MutableOrderTarget();

        this.stops         = List.copyOf(stops);
        this.building      = building;
        this.stackPlace    = stackPlace;
        this.marchFighters = marchFighters;

        this.computer = null;
        this.marchers = List.of();
        this.stop     = 0;
    }


    /**
     * Hands over the commands of a tick.
     *
     * @param game the game in its state before the tick's commands
     * @param tick the tick
     * @param sink the sink of the commands, which executes them
     */
    @Override
    public void submitInputs(@NotNull Game game, int tick, @NotNull CommandSink sink) {
        Player person = CustomMapUtils.findPlayer(game, SmogfrontGames.PERSON_SLOT);

        if (person == null || game.getOutcome().getOutcome(person) != PlayerOutcome.PLAYING) {
            return;
        }

        if (this.stops.isEmpty()) {
            SmogfrontComputerController playing = this.computer;

            if (playing == null) {
                playing       = new SmogfrontComputerController(this.content, game, person);
                this.computer = playing;
            }

            if (this.marchers.isEmpty()) {
                playing.update(game);
            } else if (tick % ORDER_INTERVAL == 0 && this.stackPlace != null) {
                this.leadToStack(game, sink, person, getLocation(game, this.stackPlace));
            }

            if (this.stackPlace != null && this.marchers.isEmpty()) {
                if (tick % ORDER_INTERVAL == 0) {
                    this.keepProctorHome(game, sink, person);
                }

                List<Unit> fighters = SquadDriver.findUnits(game, person).stream().filter(MissionDriver::isFighter).toList();

                this.marchers = fighters.size() >= this.marchFighters ? fighters : List.of();
            }
        } else if (tick % ORDER_INTERVAL == 0) {
            this.leadColumn(game, sink, person);
        }
    }

    /**
     * Sends the Proctor back behind the Dome when the computer player has led it away.
     */
    private void keepProctorHome(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player person) {
        List<Unit> units = SquadDriver.findUnits(game, person);

        for (Unit unit : units) {
            for (Unit home : units) {
                if (isType(unit, "proctor") && isType(home, "dome") &&
                    getDistance(unit, home.getPositionX(), home.getPositionY()) > 2 * FOLLOWER_DISTANCE) {
                    this.submit(game, sink, person, unit, "move", home.getPositionX() - FOLLOWER_DISTANCE, home.getPositionY());
                }
            }
        }
    }

    private void leadToStack(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player person, @NotNull RectangleRegion place) {
        List<Unit> units = SquadDriver.findUnits(game, person);
        List<Unit> fighters = units.stream().filter(this.marchers::contains).toList();

        if (fighters.size() < LEAD_FIGHTERS) {
            this.marchers = List.of();

            return;
        }

        Unit threat = this.findThreat(game, person, fighters, THREAT_DISTANCE);
        Unit stack = null;
        Unit home = null;
        boolean safe = countFighters(units, place) >= LEAD_FIGHTERS && threat == null;
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            stack = unit.isInGame() && isType(unit, "stack") && place.contains(unit.getPositionX(), unit.getPositionY()) ? unit : stack;
            home  = unit.isInGame() && isType(unit, "dome") && unit.findOwner() == person && home == null ? unit : home;
        }

        for (Unit unit : units) {
            int distance = getDistance(unit, place.getCenterX(), place.getCenterY());

            if (isType(unit, "garrison") && game.getSystem(ProductionSystem.KEY).getQueueLength(unit) == 0) {
                game.getPlayerActions().train(game.getPlayerActions().getRequest(person), unit, this.getUnitType("warden"));
            } else if (isType(unit, "garrison-locked")) {
                this.target.setNone();

                sink.submit(person, this.command, this.command.create(game, unit, this.getOrder("unlock"), this.target, false));
            } else if (fighters.contains(unit) && (threat != null || distance > 2 * REACH_DISTANCE)) {
                this.submit(game, sink, person, unit, "attack-move", threat != null ? threat.getPositionX() : place.getCenterX(),
                            threat != null ? threat.getPositionY() : place.getCenterY());
            } else if (isType(unit, "proctor") && home != null && this.findThreat(game, person, List.of(unit), THREAT_DISTANCE) != null) {
                this.submit(game, sink, person, unit, "move", home.getPositionX() - FOLLOWER_DISTANCE, home.getPositionY());
            } else if (isType(unit, "proctor") && safe && distance > 2 * FOLLOWER_DISTANCE) {
                this.submit(game, sink, person, unit, "move", place.getCenterX(), place.getCenterY());
            } else if (isType(unit, "proctor") && safe && stack != null &&
                       MinuteEnergySystem.getPoints(game.getSystem(EnergySystem.KEY), unit) >= STOP_ENERGY) {
                this.target.setUnit(stack);

                sink.submit(person, this.command, this.command.create(game, unit, this.getOrder("remote-stop"), this.target, false));
            }
        }
    }

    private void leadColumn(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player person) {
        List<Unit> units = SquadDriver.findUnits(game, person);
        List<Unit> fighters = units.stream().filter(MissionDriver::isFighter).toList();
        Stop next = this.stops.get(this.stop);
        RectangleRegion place = getLocation(game, next.location);
        boolean asleep = next.bank != null && EscortDriver.get(game, next.bank, person) == 0;
        Unit threat = this.findThreat(game, person, fighters, asleep ? WAIT_DISTANCE : THREAT_DISTANCE);
        int arrived = 0;
        boolean scrubbing = false;

        for (Unit unit : units) {
            boolean near = getDistance(unit, place.getCenterX(), place.getCenterY()) <= REACH_DISTANCE + CELL;

            if (isFighter(unit)) {
                arrived += near ? 1 : 0;
            } else if (isType(unit, "scrubber") || isType(unit, "scrubber-deployed")) {
                scrubbing = true;
            }
        }

        boolean gathered = arrived * 2 > fighters.size();
        boolean ready = (!asleep || !scrubbing) && EscortDriver.get(game, "step", person) >= next.step;

        if (gathered && threat == null && ready && this.stop < this.stops.size() - 1) {
            this.stop++;

            return;
        }

        for (Unit unit : units) {
            this.leadUnit(game, sink, person, unit, place, threat, asleep && gathered);
        }
    }

    private void leadUnit(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player person, @NotNull Unit unit, @NotNull RectangleRegion place,
                          @Nullable Unit threat, boolean scrub) {
        int distance = getDistance(unit, place.getCenterX(), place.getCenterY());

        if (isFighter(unit)) {
            int x = threat != null ? threat.getPositionX() : place.getCenterX();
            int y = threat != null ? threat.getPositionY() : place.getCenterY();

            if (threat != null || distance > REACH_DISTANCE) {
                this.submit(game, sink, person, unit, "attack-move", x, y);
            }
        } else if (isType(unit, "scrubber-deployed") && !scrub) {
            this.target.setNone();

            sink.submit(person, this.command, this.command.create(game, unit, this.getOrder("pack"), this.target, false));
        } else if (isType(unit, "scrubber") && scrub && distance <= EDGE_DISTANCE) {
            this.target.setNone();

            sink.submit(person, this.command, this.command.create(game, unit, this.getOrder("deploy"), this.target, false));
        } else if (isType(unit, "scrubber") && (scrub || threat == null && distance > FOLLOWER_DISTANCE)) {
            this.submit(game, sink, person, unit, "move", place.getCenterX(), place.getCenterY());
        } else if (isType(unit, "tender") && threat == null) {
            this.leadWorker(game, sink, person, unit, place, distance);
        }
    }

    private void leadWorker(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player person, @NotNull Unit worker,
                            @NotNull RectangleRegion place, int distance) {
        String wanted = this.building;

        if (this.stop == this.stops.size() - 1 && wanted != null && distance <= 2 * FOLLOWER_DISTANCE) {
            RectangleRegion site = getLocation(game, wanted);

            if (game.getSystem(OrderSystem.KEY).findOrderType(worker) == this.content.getOrders().getType(StandardOrder.IDLE)) {
                PlayerActions actions = game.getPlayerActions();

                actions.build(actions.getRequest(person), worker, this.getUnitType(wanted), site.getCenterX(), site.getCenterY());
            }
        } else if (distance > FOLLOWER_DISTANCE) {
            this.submit(game, sink, person, worker, "move", place.getCenterX(), place.getCenterY());
        }
    }

    private @Nullable Unit findThreat(@NotNull Game game, @NotNull Player person, @NotNull List<@NotNull Unit> fighters, int reach) {
        Unit nearest = null;
        int distance = reach;

        if (fighters.isEmpty()) {
            return null;
        }

        Unit first = fighters.getFirst();

        for (Player player : game.getPlayers()) {
            if (player == person || !game.getRelations().isEnemy(person, player)) {
                continue;
            }

            for (Unit unit : SquadDriver.findUnits(game, player)) {
                int away = getDistance(unit, first.getPositionX(), first.getPositionY());

                if (away < distance && game.getSystem(VisibilitySystem.KEY).isUnitVisible(person, unit)) {
                    distance = away;
                    nearest  = unit;
                }
            }
        }

        return nearest;
    }

    private void submit(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player person, @NotNull Unit unit, @NotNull String order,
                        int x, int y) {
        this.target.setPoint(x, y);

        sink.submit(person, this.command, this.command.create(game, unit, this.getOrder(order), this.target, false));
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
