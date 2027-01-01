package org.fogofwarlabs.sc4j.smogfront.trigger.condition;

import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.*;
import org.jetbrains.annotations.NotNull;

/**
 * Tests whether the player whose triggers run has the highest or the lowest value of a variable among a group of players: no other player of
 * the group has a higher or a lower one. Players with equal values share the place.
 */
public final class VariableRankCondition implements TriggerCondition {
    private final @NotNull TriggerVariable variable;
    private final @NotNull PlayerSelector player;
    private final boolean most;

    /**
     * Creates a {@link VariableRankCondition} instance.
     *
     * @param variable the variable, one held for each player
     * @param player   the players the player whose triggers run is ranked among
     * @param most     {@code true} to test for the highest value, {@code false} for the lowest
     */
    public VariableRankCondition(@NotNull TriggerVariable variable, @NotNull PlayerSelector player, boolean most) {
        this.variable = variable;
        this.player   = player;
        this.most     = most;
    }

    /**
     * @return the variable
     */
    public @NotNull TriggerVariable getVariable() {
        return this.variable;
    }

    /**
     * @return the players the player whose triggers run is ranked among
     */
    public @NotNull PlayerSelector getPlayer() {
        return this.player;
    }

    /**
     * @return {@code true} if the condition tests for the highest value, {@code false} for the lowest
     */
    public boolean isMost() {
        return this.most;
    }


    /**
     * Tests the condition for the player whose triggers run.
     *
     * @param context the context of the evaluation
     * @return {@code true} if the player has the highest or the lowest value as asked, {@code false} otherwise
     */
    @Override
    public boolean test(@NotNull TriggerContext context) {
        Player current = context.findCurrentPlayer();

        if (current == null) {
            return false;
        }

        Game game = context.getGame();
        TriggerVariables variables = game.getSystem(TriggerVariables.KEY);
        int own = variables.get(current, this.variable);

        for (int index = 0; index < game.getPlayerCount(); index++) {
            Player player = game.getPlayer(index);

            if (player == current || !this.player.selects(context, player)) {
                continue;
            }

            int value = variables.get(player, this.variable);

            if (this.most ? value > own : value < own) {
                return false;
            }
        }

        return true;
    }
}
