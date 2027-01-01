package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.command.CommandSink;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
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
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerVariableUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Plays barons of the custom map Stack Barons with orders, as people would give them. A careful baron sends its Runts to Stacks nobody
 * guards and keeps its heavier units together near home, where they take and defend the Stacks they can win; it buys better pumps, raids the leader
 * with a large army and banks what its army does not need. A careless one leaves its Gleaner where it buys Runts, sends every unit
 * to the middle and never banks. Both look only at what a person sees.
 */
final class BaronDriver implements TickInputs {
    private static final int MARKET_INTERVAL = 40;
    private static final int ARMY_INTERVAL = 40;

    private static final int STACK_COUNT = 9;
    private static final int MIDDLE = 9;
    private static final int FIRST_SIDE_STACK = 5;
    private static final int SIDE_COUNT = 4;

    private static final int RUNT_COUNT = 2;

    private static final int SMALL_ARMY = 6;
    private static final int FULL_ARMY = 8;
    private static final int LARGE_ARMY = 9;
    private static final int RAID_ARMY = 8;
    private static final int HOLD_BELOW = 4;
    private static final int MARCH_FROM = 6;
    private static final int ARMY_LIMIT = 24;
    private static final int ARMY_PER_PUMP = 2;
    private static final int RAM_SHARE = 3;
    private static final int HAULER_SHARE = 2;

    private static final int RUNT_PRICE = 40;
    private static final int JACK_PRICE = 80;
    private static final int RICH_CASH = 300;
    private static final int BANK_ONLY_FROM = 1000;
    private static final int PUMP_LEVELS = 2;

    private static final int RIVAL_REACH = 288;
    private static final int NEAR_STACK_BONUS = 1024;
    private static final double SAFE_SHARE = 1.3;

    private static final int RUNT_STRENGTH = 40;
    private static final int JACK_STRENGTH = 80;
    private static final int HAULER_STRENGTH = 150;
    private static final int RAM_STRENGTH = 220;

    /**
     * The units of a baron that get orders together.
     */
    private enum Group {
        GLEANER("gleaner"),
        RUNTS("runt"),
        HEAVY("jack", "hauler", "ram");

        private final @NotNull List<@NotNull String> types;

        Group(@NotNull String @NotNull ... types) {
            this.types = List.of(types);
        }

        private boolean includes(@NotNull Unit unit) {
            return this.types.contains(unit.findType().getId().getName());
        }
    }

    /**
     * One played baron: its slot and how it plays.
     */
    static final class Baron {
        private final int slotIndex;
        private final boolean careful;

        private boolean marching;

        /**
         * Creates a {@link Baron} instance.
         *
         * @param slotIndex the slot of the baron
         * @param careful   {@code true} for a careful baron, {@code false} for a careless one
         */
        Baron(int slotIndex, boolean careful) {
            this.slotIndex = slotIndex;
            this.careful   = careful;

            this.marching = false;
        }

        /**
         * @return the slot of the baron
         */
        int getSlotIndex() {
            return this.slotIndex;
        }

        /**
         * @return {@code true} if the baron is careful, {@code false} otherwise
         */
        boolean isCareful() {
            return this.careful;
        }
    }

    /**
     * Returns the value a variable of the map has for a player.
     *
     * @param game   the game
     * @param player the player
     * @param name   the name of the variable
     * @return the value, {@code 0} if the map has no such variable
     */
    static int get(@NotNull Game game, @NotNull Player player, @NotNull String name) {
        CustomMapData data = CustomMapUtils.findData(game);
        TriggerVariable variable = data != null ? data.findVariable(name) : null;

        return variable != null ? TriggerVariableUtils.get(game, variable, player) : 0;
    }

    private static @NotNull RectangleRegion getLocation(@NotNull Game game, @NotNull String name) {
        RectangleRegion region = game.getMap().get(StandardMapData.KEY).findLocation(name);

        if (region == null) {
            throw Exceptions.newIllegalStateException("The map has no location {0}.", name);
        }

        return region;
    }

    private static @NotNull OrderType findOrder(@NotNull Game game, @NotNull String name) {
        for (OrderType order : game.getContent().getDefinition().getTypes(OrderType.KIND).getTypes()) {
            if (order.getId().getName().equals(name)) {
                return order;
            }
        }

        throw Exceptions.newIllegalStateException("The content has no order {0}.", name);
    }

    private static int count(@NotNull Game game, @NotNull Player player, @NotNull Group group) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        int count = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            count += unit.findOwner() == player && unit.isInGame() && group.includes(unit) ? 1 : 0;
        }

        return count;
    }

    /**
     * Tells whether a Stack is the one at the home of a baron or one of the two its neighbours reach as fast as it does.
     */
    private static boolean isNear(int slotIndex, int stack) {
        return stack == slotIndex + 1 || stack == FIRST_SIDE_STACK + slotIndex ||
               stack == FIRST_SIDE_STACK + (slotIndex + SIDE_COUNT - 1) % SIDE_COUNT;
    }

    private static boolean isFighter(@NotNull Unit unit) {
        return unit.isInGame() && (Group.RUNTS.includes(unit) || Group.HEAVY.includes(unit));
    }

    private static int getStrength(@NotNull Unit unit) {
        return switch (unit.findType().getId().getName()) {
            case "runt" -> RUNT_STRENGTH;
            case "jack" -> JACK_STRENGTH;
            case "hauler" -> HAULER_STRENGTH;
            default -> RAM_STRENGTH;
        };
    }


    private final @NotNull List<@NotNull Baron> barons;
    private final @NotNull IssueOrderCommandType command;
    private final @NotNull MutableOrderTarget target;

    /**
     * Creates a {@link BaronDriver} instance.
     *
     * @param content the game's content
     * @param barons  the barons it plays
     */
    BaronDriver(@NotNull SmogfrontContent content, @NotNull List<@NotNull Baron> barons) {
        this.barons  = List.copyOf(barons);
        this.command = content.getCommands().getOrderCommand();
        this.target  = new MutableOrderTarget();
    }


    /**
     * Hands over the commands of a tick: the orders of every baron that gives some.
     *
     * @param game the game in its state before the tick's commands
     * @param tick the tick
     * @param sink the sink of the commands, which executes them
     */
    @Override
    public void submitInputs(@NotNull Game game, int tick, @NotNull CommandSink sink) {
        for (Baron baron : this.barons) {
            Player player = CustomMapUtils.findPlayer(game, baron.slotIndex);

            if (player == null || game.getOutcome().getOutcome(player) != PlayerOutcome.PLAYING) {
                continue;
            }

            if (tick % MARKET_INTERVAL == baron.slotIndex) {
                this.order(game, sink, player, "pad-" + this.choosePad(game, player, baron) + "-" + baron.slotIndex, "move", Group.GLEANER);
            }

            if (tick % ARMY_INTERVAL == baron.slotIndex + ARMY_INTERVAL / 2) {
                this.order(game, sink, player, "ring-" + this.chooseStack(game, player, baron, Group.RUNTS), "attack-move", Group.RUNTS);
                this.order(game, sink, player, "ring-" + this.chooseStack(game, player, baron, Group.HEAVY), "attack-move", Group.HEAVY);
            }
        }
    }

    private @NotNull String choosePad(@NotNull Game game, @NotNull Player player, @NotNull Baron baron) {
        int army = get(game, player, "army");
        int cash = get(game, player, "cash");
        int pumps = get(game, player, "pumps");

        if (!baron.careful) {
            return "runt";
        }

        if (cash >= RUNT_PRICE && count(game, player, Group.RUNTS) < RUNT_COUNT && get(game, player, "banked") < BANK_ONLY_FROM) {
            return "runt";
        }

        if (army < SMALL_ARMY) {
            return cash < JACK_PRICE ? "runt" : "jack";
        }

        if (pumps < PUMP_LEVELS && army >= SMALL_ARMY + pumps * ARMY_PER_PUMP && get(game, player, "banked") < BANK_ONLY_FROM) {
            return "pumps";
        }

        if ((army < (pumps < PUMP_LEVELS ? FULL_ARMY : LARGE_ARMY) || cash >= RICH_CASH) && army < ARMY_LIMIT &&
            get(game, player, "banked") < BANK_ONLY_FROM) {
            return get(game, player, "ram-open") != 0 && army % RAM_SHARE == 0 ? "ram" : army % HAULER_SHARE == 0 ? "hauler" : "jack";
        }

        return "bank";
    }

    /**
     * Chooses the Stack a group goes to: the nearest of those it can win. An own Stack counts only while rivals stand at it, and a Stack is one
     * the group can win if the rivals around it are clearly weaker. The Runts go to any Stack, the heavier units stay near home until the army is
     * large. The Stack at home is the choice of a small army and the last resort. A careless baron always goes to the middle.
     */
    private int chooseStack(@NotNull Game game, @NotNull Player player, @NotNull Baron baron, @NotNull Group group) {
        int home = baron.slotIndex + 1;
        int army = get(game, player, "army");

        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);

        long strength = 0;
        long sumX = 0;
        long sumY = 0;
        int count = 0;

        int best = home;
        long bestCost = Long.MAX_VALUE;

        if (!baron.careful) {
            return MIDDLE;
        }

        baron.marching = baron.marching ? army >= HOLD_BELOW : army >= MARCH_FROM;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findOwner() == player && group.includes(unit)) {
                strength += getStrength(unit);
                sumX += unit.getPositionX();
                sumY += unit.getPositionY();
                count++;
            }
        }

        if (!baron.marching && group == Group.HEAVY || count == 0) {
            return home;
        }

        for (int stack = 1; stack <= STACK_COUNT; stack++) {
            RectangleRegion ring = getLocation(game, "ring-" + stack);
            long rivals = 0;

            for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
                if (unit.findOwner() != player && isFighter(unit) && visibility.isUnitVisible(player, unit) &&
                    Math.hypot(unit.getPositionX() - ring.getCenterX(), unit.getPositionY() - ring.getCenterY()) < RIVAL_REACH) {
                    rivals += getStrength(unit);
                }
            }

            if (rivals * SAFE_SHARE > strength || get(game, player, "own-" + stack) != 0 && rivals == 0) {
                continue;
            }

            long cost = (long) Math.hypot(sumX / count - ring.getCenterX(), sumY / count - ring.getCenterY());

            if (isNear(baron.slotIndex, stack)) {
                cost -= NEAR_STACK_BONUS;
            } else if (group == Group.HEAVY && army < (get(game, player, "led-" + stack) != 0 ? RAID_ARMY : LARGE_ARMY)) {
                continue;
            }

            if (cost < bestCost) {
                bestCost = cost;
                best     = stack;
            }
        }

        return best;
    }

    /**
     * Orders the units of a group of a player to the centre of a location.
     */
    private void order(@NotNull Game game, @NotNull CommandSink sink, @NotNull Player player, @NotNull String location, @NotNull String order,
                       @NotNull Group group) {
        RectangleRegion region = getLocation(game, location);
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        this.target.setPoint(region.getCenterX(), region.getCenterY());

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findOwner() == player && unit.isInGame() && group.includes(unit)) {
                sink.submit(player, this.command, this.command.create(game, unit, findOrder(game, order), this.target, false));
            }
        }
    }
}
