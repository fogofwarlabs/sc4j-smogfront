package org.fogofwarlabs.sc4j.smogfront.trigger.action;

import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.engine.trigger.RunningTrigger;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerAction;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.fogofwarlabs.sc4j.smogfront.trigger.GroundMark;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentation;
import org.jetbrains.annotations.NotNull;

/**
 * Marks the ground of a location for every player of a group for a time ({@link TriggerPresentation#markGround}). The mark stays where the
 * location is when the action runs. A mark of the kind {@link GroundMark#HELD} shows in the colour of the player whose triggers run.
 */
public final class MarkGroundAction implements TriggerAction {
    private final @NotNull PlayerSelector player;
    private final @NotNull RectangleRegion region;
    private final @NotNull GroundMark mark;
    private final int duration;

    /**
     * Creates a {@link MarkGroundAction} instance.
     *
     * @param player   the players who see the mark
     * @param region   the location
     * @param mark     the mark
     * @param duration the time the mark shows, in ticks
     */
    public MarkGroundAction(@NotNull PlayerSelector player, @NotNull RectangleRegion region, @NotNull GroundMark mark, int duration) {
        this.player   = player;
        this.region   = region;
        this.mark     = mark;
        this.duration = duration;
    }

    /**
     * @return the players who see the mark
     */
    public @NotNull PlayerSelector getPlayer() {
        return this.player;
    }

    /**
     * @return the location
     */
    public @NotNull RectangleRegion getRegion() {
        return this.region;
    }

    /**
     * @return the mark
     */
    public @NotNull GroundMark getMark() {
        return this.mark;
    }

    /**
     * @return the time the mark shows, in ticks
     */
    public int getDuration() {
        return this.duration;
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
        TriggerPresentation presentation = game.getSystem(TriggerPresentation.KEY);
        WorldRegion current = context.resolveRegion(this.region);
        int width = this.region.getRight() - this.region.getLeft();
        int height = this.region.getBottom() - this.region.getTop();

        if (this.player == PlayerSelector.ALL) {
            presentation.markGround(null, this.mark, context.findCurrentPlayer(),
                                    current.getCenterX(), current.getCenterY(), width, height, this.duration);

            return true;
        }

        for (int index = 0; index < game.getPlayerCount(); index++) {
            Player player = game.getPlayer(index);

            if (this.player.selects(context, player)) {
                presentation.markGround(player, this.mark, context.findCurrentPlayer(),
                                        current.getCenterX(), current.getCenterY(), width, height, this.duration);
            }
        }

        return true;
    }
}
