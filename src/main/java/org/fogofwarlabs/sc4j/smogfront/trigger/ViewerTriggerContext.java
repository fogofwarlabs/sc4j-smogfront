package org.fogofwarlabs.sc4j.smogfront.trigger;

import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Evaluates a player selector outside the triggers of a game, with the player who looks at the game as the current player: for the parts of the
 * screen that some players see ({@link PlayerSelector}).
 */
public final class ViewerTriggerContext implements TriggerContext {
    private final @NotNull Game game;
    private final @Nullable Player viewer;

    /**
     * Creates a {@link ViewerTriggerContext} instance.
     *
     * @param game   the game
     * @param viewer the player who looks at the game, or {@code null} for nobody
     */
    public ViewerTriggerContext(@NotNull Game game, @Nullable Player viewer) {
        this.game   = game;
        this.viewer = viewer;
    }

    /**
     * @return the game
     */
    @Override
    public @NotNull Game getGame() {
        return this.game;
    }

    /**
     * @return the player who looks at the game, or {@code null} for nobody
     */
    @Override
    public @Nullable Player findCurrentPlayer() {
        return this.viewer;
    }
}
