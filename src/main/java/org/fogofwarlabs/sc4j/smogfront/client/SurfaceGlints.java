package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.Texture;
import org.fogofwarlabs.sc4j.engine.client.render.TextureSampling;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.client.world.layer.VisibleCellRange;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.resource.RawFile;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceProvider;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.graphics.Picture;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayerKey;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Draws the surface effect of a ground type over its cells: soft streaks of light that drift and fade and bubbles that swell and burst, each
 * kept so far inside the cells of the type ({@link #findClearance}) that it never reaches another ground.
 * <p>
 * Their places are chosen once on a grid over the map and moved by a fixed hash of the grid point, so that a map always shows the same.
 * Each runs its own cycle on the game's time ({@link #update}), which stands while the game or a replay is paused: a streak fades in and out
 * over its cycle while it drifts across its place, a bubble shows for {@value #BUBBLE_MILLISECONDS} milliseconds of its cycle. The pictures
 * are uploaded at the first draw; the streaks are drawn with one texture, then the bubbles with another.
 */
public final class SurfaceGlints implements WorldLayer, AutoCloseable {
    /**
     * The name of the object of a tileset's JSON that declares the effect: the tile code of its ground in {@value #CODE_FIELD} and the picture
     * keys of a streak of light and a bubble in {@value #STREAK_FIELD} and {@value #BUBBLE_FIELD}.
     */
    public static final @NotNull String SURFACE_FIELD = "surface";

    private static final @NotNull String CODE_FIELD = "code";
    private static final @NotNull String STREAK_FIELD = "streak";
    private static final @NotNull String BUBBLE_FIELD = "bubble";

    private static final float GLINT_SPACING = 3;
    private static final float GLINT_SHARE = 0.75f;
    private static final float GLINT_CLEARANCE = 1.4f;
    private static final float GLINT_SHORTEST = 1.3f;
    private static final float GLINT_LENGTH_SPREAD = 0.7f;
    private static final float GLINT_ASPECT = 3;
    private static final float GLINT_DRIFT = 0.7f;
    private static final float DRIFT_ANGLE = 0.6f;
    private static final float DRIFT_ANGLE_SPREAD = 0.9f;
    private static final int GLINT_SHORTEST_PERIOD = 9000;
    private static final int GLINT_PERIOD_SPREAD = 7000;
    private static final float GLINT_ALPHA = 0.3f;

    private static final float BUBBLE_SPACING = 4;
    private static final float BUBBLE_SHARE = 1;
    private static final float BUBBLE_CLEARANCE = 0.8f;
    private static final float BUBBLE_SMALLEST = 0.35f;
    private static final float BUBBLE_SIZE_SPREAD = 0.2f;
    private static final float BUBBLE_FIRST_SCALE = 0.45f;
    private static final float BUBBLE_GROWTH = 0.65f;
    private static final int BUBBLE_SHORTEST_PERIOD = 5000;
    private static final int BUBBLE_PERIOD_SPREAD = 7000;
    private static final int BUBBLE_MILLISECONDS = 1400;
    private static final float BUBBLE_ALPHA = 0.55f;

    private static final float PLACE_JITTER = 0.8f;
    private static final int PLACE_VALUES = 2;
    private static final float HALF = 0.5f;
    private static final int TINT = 0xFFFFFF00;
    private static final float ALPHA_MAXIMUM = 255;

    private static final int GLINT_SALT = 1;
    private static final int BUBBLE_SALT = 2;
    private static final int DRAWS_PER_SALT = 8;
    private static final int JITTER_X_DRAW = 0;
    private static final int JITTER_Y_DRAW = 1;
    private static final int KEEP_DRAW = 2;
    private static final int ANGLE_DRAW = 3;
    private static final int SIZE_DRAW = 4;
    private static final int PERIOD_DRAW = 5;
    private static final int OFFSET_DRAW = 6;

    private static final int HASH_COLUMN_FACTOR = 0x8DA6B343;
    private static final int HASH_ROW_FACTOR = 0xD8163841;
    private static final int HASH_SALT_FACTOR = 0xCB1AB31F;
    private static final int HASH_MIXER = 0x5BD1E995;
    private static final int HASH_FIRST_SHIFT = 13;
    private static final int HASH_SECOND_SHIFT = 15;
    private static final int UNIT_SHIFT = 8;
    private static final float UNIT_RANGE = 1 << 24;

    /**
     * Reads the surface effect of a tileset, whose JSON the resources hold as a raw file under the tileset's name.
     *
     * @param canvas    the canvas the glints are drawn on
     * @param view      the game view
     * @param resources the resources with the tileset's JSON and the pictures
     * @param tileset   the name of the tileset
     * @return the created {@link SurfaceGlints} instance, or {@code null} if the tileset declares no effect
     * @throws IOException if the JSON or a picture cannot be read or the code is not one character
     */
    public static @Nullable SurfaceGlints read(@NotNull Canvas canvas, @NotNull GameView view,
                                               @NotNull ResourceProvider resources, @NotNull String tileset) throws IOException {
        ResourceKey key = ResourceKey.of(tileset);

        if (!resources.contains(ResourceTypes.FILE, key)) {
            return null;
        }

        RawFile file = resources.load(ResourceTypes.FILE, key);
        JsonObjectReader surface = JsonObjectReader.parse(file.getContentBuffer(), file.getLocation()).findObject(SURFACE_FIELD);

        if (surface == null) {
            return null;
        }

        String code = surface.getText(CODE_FIELD);
        Picture streak = resources.load(ResourceTypes.PICTURE, ResourceKey.of(surface.getText(STREAK_FIELD)));
        Picture bubble = resources.load(ResourceTypes.PICTURE, ResourceKey.of(surface.getText(BUBBLE_FIELD)));

        if (code.length() != 1) {
            throw Exceptions.newIOException("{0}: the code {1} is not one character.", surface.getLocation(CODE_FIELD), code);
        }

        return new SurfaceGlints(canvas, view, code.charAt(0), streak, bubble);
    }

    /**
     * Gives a fixed fraction from {@code 0} to below {@code 1} for two numbers of a place, the kind of the place and a draw of it.
     */
    private static float hash(int column, int row, int salt, int draw) {
        int mixed = column * HASH_COLUMN_FACTOR ^ row * HASH_ROW_FACTOR ^ (salt * DRAWS_PER_SALT + draw) * HASH_SALT_FACTOR;

        mixed ^= mixed >>> HASH_FIRST_SHIFT;
        mixed *= HASH_MIXER;
        mixed ^= mixed >>> HASH_SECOND_SHIFT;

        return (mixed >>> UNIT_SHIFT) / UNIT_RANGE;
    }

    /**
     * Uploads a picture as a texture with linear sampling.
     */
    private static @NotNull Texture upload(@NotNull Canvas canvas, @NotNull Picture picture) {
        int[] colors = new int[picture.getWidth() * picture.getHeight()];

        picture.getColor().copyValues(0, 0, picture.getWidth(), picture.getHeight(), colors, 0);

        return canvas.uploadTexture(picture.getWidth(), picture.getHeight(), colors, TextureSampling.LINEAR);
    }

    /**
     * Checks whether a cell has the tile code; past an edge of the map a cell has the code of the nearest cell.
     */
    private static boolean hasCode(@NotNull GameTerrain terrain, char code, int column, int row) {
        GridTopology grid = terrain.getTileGrid();
        int shownColumn = Math.clamp(column, 0, grid.getColumnCount() - 1);
        int shownRow = Math.clamp(row, 0, grid.getRowCount() - 1);

        return terrain.get(TerrainLayerKey.TILE, shownColumn, shownRow) == code;
    }

    /**
     * Returns how far a point lies inside the cells of a tile code: the distance to the nearest cell of another code, up to a reach.
     *
     * @param terrain the terrain of the map
     * @param code    the tile code
     * @param x       the x coordinate of the point in cells
     * @param y       the y coordinate of the point in cells
     * @param reach   the largest distance looked for, in cells
     * @return the distance in cells, {@code 0} if the point's cell has another code, the reach if no cell of another code lies within it
     */
    private static float findClearance(@NotNull GameTerrain terrain, char code, float x, float y, float reach) {
        int column = (int) Math.floor(x);
        int row = (int) Math.floor(y);

        if (!hasCode(terrain, code, column, row)) {
            return 0;
        }

        int span = (int) Math.ceil(reach);
        float nearest = reach;

        for (int otherRow = row - span; otherRow <= row + span; otherRow++) {
            for (int otherColumn = column - span; otherColumn <= column + span; otherColumn++) {
                if (hasCode(terrain, code, otherColumn, otherRow)) {
                    continue;
                }

                float distanceX = Math.max(Math.max(otherColumn - x, x - otherColumn - 1), 0);
                float distanceY = Math.max(Math.max(otherRow - y, y - otherRow - 1), 0);

                nearest = Math.min(nearest, (float) Math.hypot(distanceX, distanceY));
            }
        }

        return nearest;
    }

    /**
     * Chooses places on a grid over the map: one candidate a grid point, moved by its hash, kept when its hash falls within the share and the
     * cells of the tile code reach the clearance around it.
     *
     * @param terrain   the terrain of the map
     * @param code      the tile code of the cells with the effect
     * @param places    the chosen places as world x and y pairs, filled from the start
     * @param columns   the number of grid columns
     * @param rows      the number of grid rows
     * @param spacing   the cells between grid points
     * @param clearance the least distance of a place to a cell of another code, in cells
     * @param salt      the kind of place, for the hash
     * @param share     the share of the candidates kept
     * @return the number of chosen places
     */
    private static int choosePlaces(@NotNull GameTerrain terrain, char code, float @NotNull [] places,
                                    int columns, int rows, float spacing,
                                    float clearance, int salt, float share) {
        GridTopology grid = terrain.getTileGrid();
        int count = 0;

        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                float x = (column + HALF + (hash(column, row, salt, JITTER_X_DRAW) - HALF) * PLACE_JITTER) * spacing * grid.getCellWidth();
                float y = (row + HALF + (hash(column, row, salt, JITTER_Y_DRAW) - HALF) * PLACE_JITTER) * spacing * grid.getCellHeight();

                if (hash(column, row, salt, KEEP_DRAW) >= share ||
                    findClearance(terrain, code, x / grid.getCellWidth(), y / grid.getCellHeight(), clearance) < clearance) {
                    continue;
                }

                places[count * PLACE_VALUES]     = x;
                places[count * PLACE_VALUES + 1] = y;
                count++;
            }
        }

        return count;
    }


    private final @NotNull Canvas canvas;
    private final @NotNull GameView view;
    private final @NotNull GridTopology grid;
    private final @NotNull VisibleCellRange cells;

    private final @NotNull Picture glintPicture;
    private final @NotNull Picture bubblePicture;
    private @Nullable Texture glintTexture;
    private @Nullable Texture bubbleTexture;

    private final int glintCount;
    private final float @NotNull [] glintX;
    private final float @NotNull [] glintY;
    private final float @NotNull [] glintLengths;
    private final float @NotNull [] glintDriftX;
    private final float @NotNull [] glintDriftY;
    private final int @NotNull [] glintPeriods;
    private final int @NotNull [] glintOffsets;

    private final int bubbleCount;
    private final float @NotNull [] bubbleX;
    private final float @NotNull [] bubbleY;
    private final float @NotNull [] bubbleSizes;
    private final int @NotNull [] bubblePeriods;
    private final int @NotNull [] bubbleOffsets;

    private int gameTime;
    private long sinceTick;
    private long time;

    /**
     * Creates a {@link SurfaceGlints} instance and chooses the places of the streaks and the bubbles on the cells of a tile code; it uploads
     * nothing until it draws.
     *
     * @param canvas        the canvas the glints are drawn on
     * @param view          the game view
     * @param code          the tile code of the cells with the effect
     * @param glintPicture  the picture of a streak of light, its length along its width
     * @param bubblePicture the picture of a bubble
     */
    private SurfaceGlints(@NotNull Canvas canvas, @NotNull GameView view, char code, @NotNull Picture glintPicture, @NotNull Picture bubblePicture) {
        GameTerrain terrain = view.getTerrain();
        GridTopology grid = terrain.getTileGrid();
        int glintColumns = (int) Math.ceil(grid.getColumnCount() / GLINT_SPACING);
        int glintRows = (int) Math.ceil(grid.getRowCount() / GLINT_SPACING);
        int bubbleColumns = (int) Math.ceil(grid.getColumnCount() / BUBBLE_SPACING);
        int bubbleRows = (int) Math.ceil(grid.getRowCount() / BUBBLE_SPACING);

        float[] glintPlaces = new float[glintColumns * glintRows * PLACE_VALUES];
        float[] bubblePlaces = new float[bubbleColumns * bubbleRows * PLACE_VALUES];
        int glints = choosePlaces(terrain, code, glintPlaces, glintColumns, glintRows, GLINT_SPACING, GLINT_CLEARANCE, GLINT_SALT, GLINT_SHARE);
        int bubbles = choosePlaces(terrain, code, bubblePlaces, bubbleColumns, bubbleRows, BUBBLE_SPACING,
                                   BUBBLE_CLEARANCE, BUBBLE_SALT, BUBBLE_SHARE);

        this.canvas = canvas;
        this.view   = view;
        this.grid   = grid;
        this.cells  = new VisibleCellRange();

        this.glintPicture  = glintPicture;
        this.bubblePicture = bubblePicture;
        this.glintTexture  = null;
        this.bubbleTexture = null;

        this.glintCount   = glints;
        this.glintX       = new float[glints];
        this.glintY       = new float[glints];
        this.glintLengths = new float[glints];
        this.glintDriftX  = new float[glints];
        this.glintDriftY  = new float[glints];
        this.glintPeriods = new int[glints];
        this.glintOffsets = new int[glints];

        this.bubbleCount   = bubbles;
        this.bubbleX       = new float[bubbles];
        this.bubbleY       = new float[bubbles];
        this.bubbleSizes   = new float[bubbles];
        this.bubblePeriods = new int[bubbles];
        this.bubbleOffsets = new int[bubbles];

        this.gameTime  = 0;
        this.sinceTick = 0;
        this.time      = 0;

        this.describeGlints(glintPlaces);
        this.describeBubbles(bubblePlaces);
    }


    /**
     * Gives each streak its place, length, drift and cycle.
     */
    private void describeGlints(float @NotNull [] places) {
        for (int glint = 0; glint < this.glintCount; glint++) {
            double angle = DRIFT_ANGLE + (hash(glint, 0, GLINT_SALT, ANGLE_DRAW) - HALF) * DRIFT_ANGLE_SPREAD;

            this.glintX[glint]       = places[glint * PLACE_VALUES];
            this.glintY[glint]       = places[glint * PLACE_VALUES + 1];
            this.glintLengths[glint] = GLINT_SHORTEST + hash(glint, 0, GLINT_SALT, SIZE_DRAW) * GLINT_LENGTH_SPREAD;
            this.glintDriftX[glint]  = (float) Math.cos(angle) * GLINT_DRIFT * this.grid.getCellWidth();
            this.glintDriftY[glint]  = (float) Math.sin(angle) * GLINT_DRIFT * this.grid.getCellHeight();
            this.glintPeriods[glint] = GLINT_SHORTEST_PERIOD + (int) (hash(glint, 0, GLINT_SALT, PERIOD_DRAW) * GLINT_PERIOD_SPREAD);
            this.glintOffsets[glint] = (int) (hash(glint, 0, GLINT_SALT, OFFSET_DRAW) * this.glintPeriods[glint]);
        }
    }

    /**
     * Gives each bubble its place, size and cycle.
     */
    private void describeBubbles(float @NotNull [] places) {
        for (int bubble = 0; bubble < this.bubbleCount; bubble++) {
            this.bubbleX[bubble]       = places[bubble * PLACE_VALUES];
            this.bubbleY[bubble]       = places[bubble * PLACE_VALUES + 1];
            this.bubbleSizes[bubble]   = BUBBLE_SMALLEST + hash(bubble, 0, BUBBLE_SALT, SIZE_DRAW) * BUBBLE_SIZE_SPREAD;
            this.bubblePeriods[bubble] = BUBBLE_SHORTEST_PERIOD + (int) (hash(bubble, 0, BUBBLE_SALT, PERIOD_DRAW) * BUBBLE_PERIOD_SPREAD);
            this.bubbleOffsets[bubble] = (int) (hash(bubble, 0, BUBBLE_SALT, OFFSET_DRAW) * this.bubblePeriods[bubble]);
        }
    }

    /**
     * Updates the layer's timed visuals before the frame draws.
     * <p>
     * Sets the cycles of the streaks and the bubbles to the game's time, moved on between two ticks by the time of the frames up to the length
     * of a tick, so that they stand while the game time stands.
     *
     * @param time the time of the frame, filled again for the next frame
     */
    @Override
    public void update(@NotNull FrameTime time) {
        int shownTime = this.view.getGameTime();

        if (shownTime != this.gameTime) {
            this.gameTime  = shownTime;
            this.sinceTick = 0;
        } else {
            this.sinceTick = Math.min(this.sinceTick + Math.max(time.getMillis(), 0), SmogfrontRules.TICK_MILLISECONDS);
        }

        this.time = (long) shownTime * SmogfrontRules.TICK_MILLISECONDS + this.sinceTick;
    }

    /**
     * Draws the layer for a frame: the streaks and the bubbles whose places lie within the cells the viewport may show, one cell of margin
     * around them.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        if (this.glintCount == 0 && this.bubbleCount == 0) {
            return;
        }

        Texture glint = this.glintTexture;
        Texture bubble = this.bubbleTexture;

        if (glint == null || bubble == null) {
            glint  = upload(this.canvas, this.glintPicture);
            bubble = upload(this.canvas, this.bubblePicture);

            this.glintTexture  = glint;
            this.bubbleTexture = bubble;
        }

        int cellWidth = this.grid.getCellWidth();
        int cellHeight = this.grid.getCellHeight();

        this.cells.update(viewport, this.grid);

        float left = (this.cells.getFirstColumn() - 1) * cellWidth;
        float top = (this.cells.getFirstRow() - 1) * cellHeight;
        float right = (this.cells.getLastColumn() + 2) * cellWidth;
        float bottom = (this.cells.getLastRow() + 2) * cellHeight;
        float scale = viewport.worldToScreenX(cellWidth, 0) - viewport.worldToScreenX(0, 0);

        for (int index = 0; index < this.glintCount; index++) {
            float x = this.glintX[index];
            float y = this.glintY[index];

            if (x < left || x > right || y < top || y > bottom) {
                continue;
            }

            float cycle = (float) ((this.time + this.glintOffsets[index]) % this.glintPeriods[index]) / this.glintPeriods[index];
            float fade = (float) Math.sin(Math.PI * cycle);

            float shownX = x + this.glintDriftX[index] * (cycle - HALF);
            float shownY = y + this.glintDriftY[index] * (cycle - HALF);
            float width = this.glintLengths[index] * scale;
            float height = width / GLINT_ASPECT;
            float screenX = viewport.worldToScreenX(shownX, shownY);
            float screenY = viewport.worldToScreenY(shownX, shownY);
            int alpha = Math.round(fade * fade * GLINT_ALPHA * ALPHA_MAXIMUM);

            this.canvas.drawTexture(glint, screenX - width * HALF, screenY - height * HALF, width, height, TINT | alpha);
        }

        for (int index = 0; index < this.bubbleCount; index++) {
            float x = this.bubbleX[index];
            float y = this.bubbleY[index];
            long shown = (this.time + this.bubbleOffsets[index]) % this.bubblePeriods[index];

            if (shown >= BUBBLE_MILLISECONDS || x < left || x > right || y < top || y > bottom) {
                continue;
            }

            float life = (float) shown / BUBBLE_MILLISECONDS;
            float size = this.bubbleSizes[index] * (BUBBLE_FIRST_SCALE + BUBBLE_GROWTH * life) * scale;
            int alpha = Math.round((1 - life) * BUBBLE_ALPHA * ALPHA_MAXIMUM);

            this.canvas.drawTexture(bubble, viewport.worldToScreenX(x, y) - size * HALF, viewport.worldToScreenY(x, y) - size * HALF, size, size,
                                    TINT | alpha);
        }
    }


    /**
     * Disposes resources: releases the uploaded pictures.
     */
    @Override
    public void close() {
        Texture glint = this.glintTexture;
        Texture bubble = this.bubbleTexture;

        this.glintTexture  = null;
        this.bubbleTexture = null;

        if (glint != null) {
            glint.close();
        }

        if (bubble != null) {
            bubble.close();
        }
    }
}
