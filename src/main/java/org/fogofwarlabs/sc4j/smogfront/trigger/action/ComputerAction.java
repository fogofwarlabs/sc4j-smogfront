package org.fogofwarlabs.sc4j.smogfront.trigger.action;

import org.fogofwarlabs.sc4j.engine.computer.ComputerController;
import org.fogofwarlabs.sc4j.engine.computer.ComputerPlayerSystem;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.engine.trigger.RunningTrigger;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerAction;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.fogofwarlabs.sc4j.smogfront.trigger.MapComputerController;
import org.jetbrains.annotations.NotNull;

/**
 * Turns the game's own computer player on or off for every computer player of a group of a custom map ({@link MapComputerController}).
 */
public final class ComputerAction implements TriggerAction {
    private final @NotNull PlayerSelector player;
    private final boolean on;

    /**
     * Creates a {@link ComputerAction} instance.
     *
     * @param player the players whose computer player changes
     * @param on     whether the game's own computer player decides for them
     */
    public ComputerAction(@NotNull PlayerSelector player, boolean on) {
        this.player = player;
        this.on     = on;
    }

    /**
     * @return the players whose computer player changes
     */
    public @NotNull PlayerSelector getPlayer() {
        return this.player;
    }

    /**
     * @return {@code true} if the action turns the computer player on, {@code false} if it turns it off
     */
    public boolean isOn() {
        return this.on;
    }


    /**
     * Runs the action for the player whose triggers run.
     *
     * @param context the context of the evaluation
     * @param trigger the running trigger
     * @return {@code true}: the action finishes at once
     */
    @Override
    public boolean execute(@NotNull TriggerContext context, @NotNull RunningTrigger trigger) {
        Game game = context.getGame();
        ComputerPlayerSystem computers = game.getSystem(ComputerPlayerSystem.KEY);

        for (int index = 0; index < game.getPlayerCount(); index++) {
            Player player = game.getPlayer(index);
            ComputerController controller = this.player.selects(context, player) ? computers.findController(player) : null;

            if (controller instanceof MapComputerController mapController) {
                mapController.setOn(this.on);
            }
        }

        return true;
    }
}
