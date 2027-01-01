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
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Plays the person of a mission: every unit attack-moves to one location of the map after another, to the next one as soon as a unit reached it,
 * and keeps the last one.
 */
final class SquadDriver implements TickInputs {
    private static final @NotNull String ORDER = "attack-move";

    private static final int ORDER_INTERVAL = 60;

    /**
     * Finds the units of a player.
     *
     * @param game   the game
     * @param player the player
     * @return the units
     */
    static @NotNull List<@NotNull Unit> findUnits(@NotNull Game game, @NotNull Player player) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        List<Unit> units = new ArrayList<>();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.findOwner() == player && unit.isInGame()) {
                units.add(unit);
            }
        }

        return units;
    }

    private static @NotNull OrderType findOrder(@NotNull SmogfrontContent content) {
        for (OrderType order : content.getOrderTypes()) {
            if (order.getId().getName().equals(ORDER)) {
                return order;
            }
        }

        throw Exceptions.newIllegalStateException("The content has no order {0}.", ORDER);
    }


    private final @NotNull IssueOrderCommandType command;
    private final @NotNull OrderType order;
    private final @NotNull MutableOrderTarget target;

    private final @NotNull List<@NotNull String> locations;
    private int reached;

    /**
     * Creates a {@link SquadDriver} instance.
     *
     * @param content   the game's content
     * @param locations the names of the locations in order, empty for a person who gives no orders
     */
    SquadDriver(@NotNull SmogfrontContent content, @NotNull List<@NotNull String> locations) {
        this.command = content.getCommands().getOrderCommand();
        this.order   = findOrder(content);
        this.target  = new MutableOrderTarget();

        this.locations = List.copyOf(locations);
        this.reached   = 0;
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

        if (this.locations.isEmpty() || person == null || tick % ORDER_INTERVAL != 0 ||
            game.getOutcome().getOutcome(person) != PlayerOutcome.PLAYING) {
            return;
        }

        RectangleRegion goal = this.getGoal(game);
        List<Unit> units = findUnits(game, person);

        for (Unit unit : units) {
            if (goal.contains(unit.getPositionX(), unit.getPositionY()) && this.reached < this.locations.size() - 1) {
                this.reached++;

                goal = this.getGoal(game);

                break;
            }
        }

        this.target.setPoint(goal.getCenterX(), goal.getCenterY());

        for (Unit unit : units) {
            sink.submit(person, this.command, this.command.create(game, unit, this.order, this.target, false));
        }
    }

    private @NotNull RectangleRegion getGoal(@NotNull Game game) {
        String name = this.locations.get(this.reached);
        RectangleRegion goal = game.getMap().get(StandardMapData.KEY).findLocation(name);

        if (goal == null) {
            throw Exceptions.newIllegalStateException("The map has no location {0}.", name);
        }

        return goal;
    }
}
