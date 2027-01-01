package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.CellFieldTexture;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FogLayer;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Draws the viewed player's fog of war as one soft texture over the map ({@link CellFieldTexture}): black over each cell the player never
 * explored, a translucent shade over each explored cell out of sight and nothing over a cell in sight, smoothed over the cell borders. A cell
 * whose sight changes fades to its new shade over {@value #FADE_MILLISECONDS} milliseconds; the first look, a change of the viewed player
 * and a jump of the game time show the fog at once. Without a viewed player the layer draws nothing.
 * <p>
 * The layer is drawn over the units, the effects and the smog, so that all of them darken toward the edge of the sight as the ground does.
 * What passes the edge fades by the same shades ({@link #findClearness}).
 */
public final class FogOfWarLayer implements WorldLayer, AutoCloseable {
    /**
     * The number of texels of the fog along a cell.
     */
    public static final int TEXELS_PER_CELL = 4;
    /**
     * The time a cell takes to fade from clear to black, in milliseconds.
     */
    public static final long FADE_MILLISECONDS = 700;

    private static final int SMOOTHING_PASSES = 2;
    private static final float HALF = 0.5f;

    private final @NotNull GameView view;
    private final @NotNull GridTopology grid;

    private final @NotNull CellFieldTexture fog;

    private @Nullable Player sampledPlayer;
    private int sampledTime;
    private boolean sampled;

    /**
     * Creates a {@link FogOfWarLayer} instance.
     *
     * @param canvas the canvas the layer draws on
     * @param view   the read-only view of the game
     */
    public FogOfWarLayer(@NotNull Canvas canvas, @NotNull GameView view) {
        GridTopology tiles = view.getTerrain().getTileGrid();
        CellFieldTexture field = new CellFieldTexture(canvas, tiles.getColumnCount(), tiles.getRowCount(), TEXELS_PER_CELL,
                                                      FogLayer.createPainter(FogLayer.DEFAULT_FOG_COLOR, FogLayer.DEFAULT_UNEXPLORED_COLOR));

        field.setSmoothingPasses(SMOOTHING_PASSES);
        field.setFadeMillis(FADE_MILLISECONDS);

        this.view = view;
        this.grid = tiles;

        this.fog = field;

        this.sampledPlayer = null;
        this.sampledTime   = 0;
        this.sampled       = false;
    }

    /**
     * Updates the layer's timed visuals before the frame draws: takes the sight of the cells when the game time or the viewed player changed,
     * and moves the shades of the cells toward it.
     *
     * @param time the time of the frame, filled again for the next frame
     */
    @Override
    public void update(@NotNull FrameTime time) {
        this.sampled = this.sampled && !time.hasJumped();

        this.sample();
        this.fog.update(time.getMillis());
    }

    /**
     * Draws the layer for a frame: the fog over the whole map.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        if (this.view.findViewedPlayer() == null) {
            return;
        }

        this.sample();

        int mapWidth = this.grid.getWorldWidth();
        int mapHeight = this.grid.getWorldHeight();
        float left = viewport.worldToScreenX(0, 0);
        float top = viewport.worldToScreenY(0, 0);

        this.fog.draw(left, top, viewport.worldToScreenX(mapWidth, mapHeight) - left, viewport.worldToScreenY(mapWidth, mapHeight) - top);
    }

    /**
     * Finds how clear the fog is at a world point, between the centers of the cells: {@code 1} in sight, less across the edge of the sight and
     * {@code 0} over the ground out of sight. Without a viewed player every point is clear.
     *
     * @param x the world x
     * @param y the world y
     * @return the clearness, {@code 0} to {@code 1}
     */
    public float findClearness(float x, float y) {
        if (this.view.findViewedPlayer() == null) {
            return 1;
        }

        this.sample();

        float column = Math.clamp(x / this.grid.getCellWidth() - HALF, 0, this.grid.getColumnCount() - 1);
        float row = Math.clamp(y / this.grid.getCellHeight() - HALF, 0, this.grid.getRowCount() - 1);

        int left = (int) column;
        int top = (int) row;
        int right = Math.min(left + 1, this.grid.getColumnCount() - 1);
        int bottom = Math.min(top + 1, this.grid.getRowCount() - 1);

        float upper = this.fog.getValue(left, top) * (1 - column + left) + this.fog.getValue(right, top) * (column - left);
        float lower = this.fog.getValue(left, bottom) * (1 - column + left) + this.fog.getValue(right, bottom) * (column - left);
        float shade = upper * (1 - row + top) + lower * (row - top);

        return Math.clamp(1 - shade / FogLayer.EXPLORED_VALUE, 0, 1);
    }

    /**
     * Takes the shade of every cell from the viewed player's sight if the game time or the viewed player changed since the last sample: at once
     * for the first sample and a new player, as the target of a fade otherwise.
     */
    private void sample() {
        Player player = this.view.findViewedPlayer();
        int time = this.view.getGameTime();

        if (player == null || this.sampled && player == this.sampledPlayer && time == this.sampledTime) {
            return;
        }

        FogLayer.writeSight(this.view, player, this.fog, this.sampled && player == this.sampledPlayer);

        this.sampledPlayer = player;
        this.sampledTime   = time;
        this.sampled       = true;
    }


    /**
     * Disposes resources: releases the texture of the fog.
     */
    @Override
    public void close() {
        this.fog.close();
    }
}
