package org.fogofwarlabs.sc4j.smogfront.trigger.action;

import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerRelations;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.engine.trigger.RunningTrigger;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerAction;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.jetbrains.annotations.NotNull;

/**
 * Shares the vision of the player whose triggers run with every player of a group or ends that ({@link PlayerRelations#setSharedVision}). What
 * the players of the group share with the player stays as it is.
 */
public final class ShareVisionAction implements TriggerAction {
    private final @NotNull PlayerSelector player;
    private final boolean shared;

    /**
     * Creates a {@link ShareVisionAction} instance.
     *
     * @param player the players who see what the player whose triggers run sees
     * @param shared {@code true} to share the vision, {@code false} to end that
     */
    public ShareVisionAction(@NotNull PlayerSelector player, boolean shared) {
        this.player = player;
        this.shared = shared;
    }

    /**
     * @return the players who see what the player whose triggers run sees
     */
    public @NotNull PlayerSelector getPlayer() {
        return this.player;
    }

    /**
     * @return {@code true} if the action shares the vision, {@code false} if it ends that
     */
    public boolean isShared() {
        return this.shared;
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
        Player current = context.findCurrentPlayer();

        for (int index = 0; index < game.getPlayerCount(); index++) {
            Player player = game.getPlayer(index);

            if (current != null && player != current && this.player.selects(context, player)) {
                game.getRelations().setSharedVision(current, player, this.shared);
            }
        }

        return true;
    }
}
