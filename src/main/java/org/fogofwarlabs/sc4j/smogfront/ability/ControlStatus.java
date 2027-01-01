package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.content.type.StatusType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.status.StatusBehavior;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.jetbrains.annotations.NotNull;

/**
 * Lets a player control a unit of another player for a time ({@link SmogfrontStatuses#CONTROL}): the unit loses its orders and belongs to the
 * player ({@link #control}), and in the last tick of the status it goes back to the owner it had before the first control, again without
 * orders.
 */
public final class ControlStatus implements StatusBehavior {
    /**
     * Gives a unit to another player for a time. A unit that is controlled already keeps the longer time and the owner it goes back to; a unit
     * without owner stays as it is.
     *
     * @param game  the game
     * @param unit  the unit
     * @param owner the player that controls it
     * @param ticks the time
     */
    public static void control(@NotNull Game game, @NotNull Unit unit, @NotNull Player owner, int ticks) {
        StatusSystem statuses = game.getSystem(StatusSystem.KEY);
        Player previous = unit.findOwner();

        if (previous == null) {
            return;
        }

        boolean controlled = statuses.isActive(unit, SmogfrontStatuses.CONTROL);
        int returning = controlled ? statuses.getStrength(unit, SmogfrontStatuses.CONTROL) : previous.getIndex();

        statuses.apply(unit, SmogfrontStatuses.CONTROL, returning, ticks, owner);
        transfer(game, unit, owner);
    }

    private static void transfer(@NotNull Game game, @NotNull Unit unit, @NotNull Player owner) {
        game.getSystem(OrderSystem.KEY).removeOrders(unit);
        game.getSystem(MovementSystem.KEY).stop(unit);
        game.getUnitLifecycle().transfer(unit, owner);
    }


    /**
     * Creates a {@link ControlStatus} instance.
     */
    public ControlStatus() {
    }

    /**
     * Runs a status of a unit for one tick.
     * <p>
     * Gives the unit back in the last tick of the status.
     *
     * @param game   the game
     * @param unit   the unit that holds the status
     * @param status the status kind
     */
    @Override
    public void update(@NotNull Game game, @NotNull Unit unit, @NotNull StatusType status) {
        StatusSystem statuses = game.getSystem(StatusSystem.KEY);

        if (statuses.getRemainingTime(unit, status) == 1) {
            transfer(game, unit, game.getPlayer(statuses.getStrength(unit, status)));
        }
    }
}
