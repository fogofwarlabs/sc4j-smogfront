package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Tells how much of each unit shows as it comes into the viewed player's sight and leaves it, also into and out of the smog: the share rises
 * over {@value #FADE_IN_MILLISECONDS} milliseconds while the player sees the unit and falls over {@value #FADE_OUT_MILLISECONDS} milliseconds
 * while the player does not.
 * <p>
 * A unit takes its share at once when it enters the map, for a new viewed player and after a jump of the game time. Without a viewed player
 * every unit shows in full.
 */
final class UnitFades {
    /**
     * The time a unit takes to show in full once the viewed player sees it, in milliseconds.
     */
    static final long FADE_IN_MILLISECONDS = 300;
    /**
     * The time a unit takes to go once the viewed player does not see it, in milliseconds.
     */
    static final long FADE_OUT_MILLISECONDS = 500;

    private final @NotNull GameView view;
    private final @NotNull EntityPool<Unit> pool;

    private final float @NotNull [] shares;
    private final int @NotNull [] generations;
    private final int @NotNull [] updates;

    private @Nullable Player player;
    private int update;

    /**
     * Creates a {@link UnitFades} instance.
     *
     * @param view the read-only view of the game
     * @param game the game, which gives the pool of the units
     */
    UnitFades(@NotNull GameView view, @NotNull Game game) {
        EntityPool<Unit> units = game.getPool(Unit.KIND);
        int capacity = units.getCapacity() + 1;

        this.view = view;
        this.pool = units;

        this.shares      = new float[capacity];
        this.generations = new int[capacity];
        this.updates     = new int[capacity];

        this.player = null;
        this.update = 1;
    }


    /**
     * Moves the share of every unit on the map toward what the viewed player sees.
     *
     * @param time the time of the frame
     */
    void update(@NotNull FrameTime time) {
        Player viewed = this.view.findViewedPlayer();

        this.update += time.hasJumped() || viewed != this.player ? 2 : 1;
        this.player = viewed;

        this.updateUnits(this.view.getUnits(), time.getMillis());
        this.updateUnits(this.view.getDyingUnits(), time.getMillis());
    }

    /**
     * Gets how much of a unit shows.
     *
     * @param unit the unit
     * @return the share, {@code 0} for a unit that does not show to {@code 1}
     */
    float getShare(@NotNull Unit unit) {
        int index = unit.getIndex();

        if (this.updates[index] == this.update && this.generations[index] == this.pool.getGeneration(index)) {
            return this.shares[index];
        }

        return this.isSeen(unit) ? 1 : 0;
    }

    private void updateUnits(@NotNull List<@NotNull Unit> units, long milliseconds) {
        for (int position = 0; position < units.size(); position++) {
            Unit unit = units.get(position);
            int index = unit.getIndex();
            int generation = this.pool.getGeneration(index);
            boolean seen = this.isSeen(unit);

            if (!this.view.getUnitView(unit).isPlaced()) {
                continue;
            }

            if (this.updates[index] != this.update - 1 || this.generations[index] != generation) {
                this.shares[index] = seen ? 1 : 0;
            } else if (seen) {
                this.shares[index] = Math.min(1, this.shares[index] + (float) milliseconds / FADE_IN_MILLISECONDS);
            } else {
                this.shares[index] = Math.max(0, this.shares[index] - (float) milliseconds / FADE_OUT_MILLISECONDS);
            }

            this.generations[index] = generation;
            this.updates[index]     = this.update;
        }
    }

    private boolean isSeen(@NotNull Unit unit) {
        Player viewed = this.view.findViewedPlayer();

        return viewed == null || this.view.isUnitVisible(viewed, unit);
    }
}
