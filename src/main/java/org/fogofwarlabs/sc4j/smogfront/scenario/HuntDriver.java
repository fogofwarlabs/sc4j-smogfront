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
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerVariableUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives the people of the custom map Smog Hunt with orders, as people would give them: a careful person knows only what its player sees and
 * the alarms the map gives, a careless one gives no orders.
 * <p>
 * A careful hider sends each Prowler to an open Observatory no seeker was seen at of late, runs to smog away from the seekers it sees, and
 * waits in smog while one is near. A careful seeker shoots at the Prowlers it sees, sends its Wardens to an Observatory with an alarm, else
 * from one open Observatory to the next, and clears smog with its Scrubber beside them.
 */
final class HuntDriver implements TickInputs {
    private static final int CELL = 32;
    private static final int DECISION_INTERVAL = 16;
    private static final int SLOT_TICKS = 2;
    private static final int CREW_SIZE = 3;

    private static final int RELAY_COUNT = 8;
    private static final int BANK_COUNT = 12;
    private static final int SPOT_COUNT = 3;

    private static final int DANGER_RANGE = 9 * CELL;
    private static final int SMOG_DANGER_RANGE = 5 * CELL;
    private static final int GUARDED_RANGE = 10 * CELL;
    private static final int CROWD_COST = 14 * CELL;
    private static final int OPEN_COST = 12 * CELL;
    private static final int CAUGHT_COST = 20 * CELL;
    private static final int ALARM_RANGE = 26 * CELL;
    private static final int ARRIVAL_RANGE = 3 * CELL;

    private static final int MEMORY_TICKS = 160;
    private static final int POST_TICKS = 180;
    private static final int WORK_TICKS = 160;

    /**
     * A place where a crew saw a unit of the other crew.
     */
    private static final class Sighting {
        private final int crew;
        private final int tick;
        private final int x;
        private final int y;

        private Sighting(int crew, int tick, int x, int y) {
            this.crew = crew;
            this.tick = tick;
            this.x    = x;
            this.y    = y;
        }
    }

    /**
     * One driven person: its slot, how it plays and what its Scrubber does.
     */
    static final class Person {
        private final int slotIndex;
        private final boolean careful;

        private int workEnd;

        /**
         * Creates a {@link Person} instance.
         *
         * @param slotIndex the slot of the person
         * @param careful   {@code true} for a careful person, {@code false} for one that gives no orders
         */
        Person(int slotIndex, boolean careful) {
            this.slotIndex = slotIndex;
            this.careful   = careful;

            this.workEnd = 0;
        }

        /**
         * @return the slot of the person
         */
        int getSlotIndex() {
            return this.slotIndex;
        }

        /**
         * @return {@code true} if the person is careful, {@code false} otherwise
         */
        boolean isCareful() {
            return this.careful;
        }
    }

    /**
     * Finds the place a Prowler runs to: in smog if it can be, near to it, and away from the seekers its player sees.
     */
    private static @Nullable RectangleRegion findShelter(@NotNull Game game, @NotNull List<@NotNull Unit> seekers, int x, int y) {
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        RectangleRegion best = null;
        int bestCost = Integer.MAX_VALUE;

        for (int number = 1; number <= BANK_COUNT + RELAY_COUNT; number++) {
            String place = number <= BANK_COUNT ? "bank-" + number : "relay-" + (number - BANK_COUNT);

            for (int spot = 1; spot <= SPOT_COUNT; spot++) {
                RectangleRegion shelter = getLocation(game, place + "-spot-" + spot);
                int shelterX = shelter.getCenterX();
                int shelterY = shelter.getCenterY();
                int distance = getDistance(x, y, shelterX, shelterY);
                int safety = findDistance(seekers, shelterX, shelterY);
                int cost = distance - Math.min(safety, 2 * DANGER_RANGE);

                cost += smog.isSmog(shelterX, shelterY) ? 0 : OPEN_COST;
                cost += safety < distance ? CAUGHT_COST : 0;
                cost += findDistance(seekers, (2 * x + shelterX) / 3, (2 * y + shelterY) / 3) < findDistance(seekers, x, y) ? CAUGHT_COST : 0;

                if (cost < bestCost) {
                    best     = shelter;
                    bestCost = cost;
                }
            }
        }

        return best;
    }

    /**
     * Finds the open Observatory a crew member guards at a tick: every member another one, changing in turn.
     */
    private static int findPost(@NotNull Game game, int tick, int member) {
        List<Integer> open = new ArrayList<>(RELAY_COUNT);

        for (int relay = 1; relay <= RELAY_COUNT; relay++) {
            if (get(game, "relay-" + relay + "-shut", null) == 0) {
                open.add(relay);
            }
        }

        return open.isEmpty() ? 0 : open.get((tick / POST_TICKS + member * open.size() / CREW_SIZE) % open.size());
    }

    /**
     * Finds the nearest Observatory near a Warden whose alarm the map gives.
     */
    private static int findAlarm(@NotNull Game game, @NotNull Unit warden) {
        int best = 0;
        int bestDistance = ALARM_RANGE;

        for (int relay = 1; relay <= RELAY_COUNT; relay++) {
            RectangleRegion place = getLocation(game, "relay-" + relay);
            int distance = getDistance(warden.getPositionX(), warden.getPositionY(), place.getCenterX(), place.getCenterY());

            if (get(game, "relay-" + relay + "-quiet", null) != 0 && get(game, "relay-" + relay + "-shut", null) == 0 && distance < bestDistance) {
                best         = relay;
                bestDistance = distance;
            }
        }

        return best;
    }

    /**
     * Lists the units of a player, or the units of the other crew the player sees, in the order of the game.
     */
    private static @NotNull List<@NotNull Unit> findUnits(@NotNull Game game, @NotNull Player player, boolean own) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        List<Unit> units = new ArrayList<>();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            Player owner = unit.findOwner();

            if (owner == null || !unit.isInGame() || !unit.isComplete() || owner.getIndex() >= 2 * CREW_SIZE) {
                continue;
            }

            if (own ? owner == player : owner.getIndex() / CREW_SIZE != player.getIndex() / CREW_SIZE && visibility.isUnitVisible(player, unit)) {
                units.add(unit);
            }
        }

        return units;
    }

    private static @Nullable Unit findNearest(@NotNull List<@NotNull Unit> units, int x, int y) {
        Unit nearest = null;
        int nearestDistance = Integer.MAX_VALUE;

        for (Unit unit : units) {
            int distance = getDistance(x, y, unit.getPositionX(), unit.getPositionY());

            if (distance < nearestDistance) {
                nearest         = unit;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    private static int findDistance(@NotNull List<@NotNull Unit> units, int x, int y) {
        Unit nearest = findNearest(units, x, y);

        return nearest != null ? getDistance(x, y, nearest.getPositionX(), nearest.getPositionY()) : Integer.MAX_VALUE;
    }

    private static int getDistance(@NotNull Unit unit, @NotNull Unit other) {
        return getDistance(unit.getPositionX(), unit.getPositionY(), other.getPositionX(), other.getPositionY());
    }

    private static int getDistance(int x, int y, int otherX, int otherY) {
        return (int) Math.sqrt((double) (x - otherX) * (x - otherX) + (double) (y - otherY) * (y - otherY));
    }

    private static @NotNull RectangleRegion getLocation(@NotNull Game game, @NotNull String name) {
        RectangleRegion location = game.getMap().get(StandardMapData.KEY).findLocation(name);

        if (location == null) {
            throw Exceptions.newIllegalStateException("The map has no location {0}.", name);
        }

        return location;
    }

    private static int get(@NotNull Game game, @NotNull String name, @Nullable Player player) {
        CustomMapData data = CustomMapUtils.findData(game);
        TriggerVariable variable = data != null ? data.findVariable(name) : null;

        return variable != null ? TriggerVariableUtils.get(game, variable, player) : 0;
    }

    private final @NotNull SmogfrontContent content;
    private final @NotNull List<@NotNull Person> people;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull MutableOrderTarget target;

    private final @NotNull List<@NotNull Sighting> sightings;

    /**
     * Creates a {@link HuntDriver} instance.
     *
     * @param content the game's content
     * @param people  the people
     */
    HuntDriver(@NotNull SmogfrontContent content, @NotNull List<@NotNull Person> people) {
        this.content = content;
        this.people  = List.copyOf(people);

        this.command = content.getCommands().getOrderCommand();
        this.target  = new MutableOrderTarget();

        this.sightings = new ArrayList<>();
    }


    /**
     * Hands over the commands of a tick: the orders of every careful person that decides in this tick.
     *
     * @param game the game in its state before the tick's commands
     * @param tick the tick
     * @param sink the sink of the commands, which executes them
     */
    @Override
    public void submitInputs(@NotNull Game game, int tick, @NotNull CommandSink sink) {
        for (Person person : this.people) {
            Player player = CustomMapUtils.findPlayer(game, person.slotIndex);

            if (player == null || !person.careful || (tick + SLOT_TICKS * person.slotIndex) % DECISION_INTERVAL != 0 ||
                game.getOutcome().getOutcome(player) != PlayerOutcome.PLAYING) {
                continue;
            }

            if (get(game, "hider", player) != 0) {
                this.hide(game, tick, sink, player);
            } else {
                this.hunt(game, tick, sink, person, player);
            }
        }
    }

    private void hide(@NotNull Game game, int tick, @NotNull CommandSink sink, @NotNull Player player) {
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        List<Unit> seekers = findUnits(game, player, false);
        int crew = player.getIndex() / CREW_SIZE;
        int[] crowds = new int[RELAY_COUNT + 1];

        this.sightings.removeIf(sighting -> sighting.tick < tick - MEMORY_TICKS);

        for (Unit seeker : seekers) {
            this.sightings.add(new Sighting(crew, tick, seeker.getPositionX(), seeker.getPositionY()));
        }

        for (Unit prowler : findUnits(game, player, true)) {
            int x = prowler.getPositionX();
            int y = prowler.getPositionY();
            int danger = findDistance(seekers, x, y);

            if (smog.isSmog(x, y) && danger >= SMOG_DANGER_RANGE && danger < DANGER_RANGE) {
                this.submit(game, sink, player, prowler, "move", x, y);

                continue;
            }

            if (danger < DANGER_RANGE) {
                RectangleRegion shelter = findShelter(game, seekers, x, y);

                if (shelter != null) {
                    this.submit(game, sink, player, prowler, "move", shelter.getCenterX(), shelter.getCenterY());
                }

                continue;
            }

            int relay = this.findRelay(game, crew, crowds, x, y);

            if (relay > 0) {
                RectangleRegion place = getLocation(game, "relay-" + relay);

                crowds[relay]++;
                this.submit(game, sink, player, prowler, "move", place.getCenterX(), place.getCenterY());
            }
        }
    }

    /**
     * Finds the open Observatory a Prowler goes to: the nearest one no seeker was seen at of late, with a cost for each other Prowler sent there.
     */
    private int findRelay(@NotNull Game game, int crew, int @NotNull [] crowds, int x, int y) {
        int best = 0;
        int bestCost = Integer.MAX_VALUE;

        for (int relay = 1; relay <= RELAY_COUNT; relay++) {
            RectangleRegion place = getLocation(game, "relay-" + relay);

            if (get(game, "relay-" + relay + "-shut", null) != 0 || this.isGuarded(crew, place.getCenterX(), place.getCenterY())) {
                continue;
            }

            int cost = getDistance(x, y, place.getCenterX(), place.getCenterY()) + crowds[relay] * CROWD_COST;

            if (cost < bestCost) {
                best     = relay;
                bestCost = cost;
            }
        }

        return best;
    }

    /**
     * Checks whether a crew saw a unit of the other crew near a place of late.
     */
    private boolean isGuarded(int crew, int x, int y) {
        for (Sighting sighting : this.sightings) {
            if (sighting.crew == crew && getDistance(x, y, sighting.x, sighting.y) < GUARDED_RANGE) {
                return true;
            }
        }

        return false;
    }

    private void hunt(@NotNull Game game, int tick, @NotNull CommandSink sink, @NotNull Person person, @NotNull Player player) {
        List<Unit> prowlers = findUnits(game, player, false);
        int post = findPost(game, tick, person.slotIndex % CREW_SIZE);

        for (Unit unit : findUnits(game, player, true)) {
            UnitType type = unit.findType();

            if (type == null) {
                continue;
            }

            if (!type.getId().getName().equals("warden")) {
                this.clear(game, tick, sink, person, player, unit, type.getId().getName().equals("scrubber"), post);

                continue;
            }

            Unit prowler = findNearest(prowlers, unit.getPositionX(), unit.getPositionY());

            if (prowler != null && getDistance(unit, prowler) < DANGER_RANGE) {
                this.target.setUnit(prowler);
                this.submit(game, sink, player, unit, "attack");

                continue;
            }

            int alarm = findAlarm(game, unit);

            if (alarm > 0 || post > 0) {
                RectangleRegion place = getLocation(game, "relay-" + (alarm > 0 ? alarm : post));

                if (getDistance(unit.getPositionX(), unit.getPositionY(), place.getCenterX(), place.getCenterY()) > ARRIVAL_RANGE) {
                    this.submit(game, sink, player, unit, "attack-move", place.getCenterX(), place.getCenterY());
                }
            }
        }
    }

    /**
     * Moves a Scrubber to the bank in smog nearest to the post of its person, lets it work there for a while and takes it up again.
     */
    private void clear(@NotNull Game game, int tick, @NotNull CommandSink sink, @NotNull Person person, @NotNull Player player,
                       @NotNull Unit scrubber, boolean packed, int post) {
        if (!packed) {
            if (tick >= person.workEnd) {
                this.target.setNone();
                this.submit(game, sink, player, scrubber, "pack");
            }

            return;
        }

        RectangleRegion place = getLocation(game, "relay-" + Math.max(post, 1));
        RectangleRegion bank = null;
        int bestDistance = Integer.MAX_VALUE;

        for (int number = 1; number <= BANK_COUNT; number++) {
            RectangleRegion candidate = getLocation(game, "bank-" + number);
            int distance = getDistance(candidate.getCenterX(), candidate.getCenterY(), place.getCenterX(), place.getCenterY());

            if (game.getSystem(SmogSystem.KEY).isSmog(candidate.getCenterX(), candidate.getCenterY()) && distance < bestDistance) {
                bank         = candidate;
                bestDistance = distance;
            }
        }

        if (bank == null) {
            return;
        }

        if (getDistance(scrubber.getPositionX(), scrubber.getPositionY(), bank.getCenterX(), bank.getCenterY()) <= ARRIVAL_RANGE) {
            person.workEnd = tick + WORK_TICKS;
            this.target.setNone();
            this.submit(game, sink, player, scrubber, "deploy");
        } else {
            this.submit(game, sink, player, scrubber, "move", bank.getCenterX(), bank.getCenterY());
        }
    }

    private void submit(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player player, @NotNull Unit unit,
                        @NotNull String order, int x, int y) {
        this.target.setPoint(x, y);
        this.submit(game, sink, player, unit, order);
    }

    private void submit(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player player, @NotNull Unit unit, @NotNull String order) {
        for (OrderType type : game.getContent().getDefinition().getTypes(OrderType.KIND).getTypes()) {
            if (type.getId().getName().equals(order)) {
                sink.submit(player, this.command, this.command.create(game, unit, type, this.target, false));

                return;
            }
        }

        throw Exceptions.newIllegalStateException("The content has no order {0}.", order);
    }
}
