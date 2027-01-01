package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.render.Texture;
import org.fogofwarlabs.sc4j.engine.client.render.TextureSampling;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.content.type.MovementLayer;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.PreplacedUnit;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainGrid;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayer;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayerKey;
import org.fogofwarlabs.sc4j.smogfront.client.GroundColors;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceTextures;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Draws a plan of a map from its terrain, painted once into a texture: each tile in the colour of its ground (the average colour of the
 * ground's tile in the map's tileset, or a colour by whether the tile takes buildings, carries units or blocks them), lighter on higher
 * ground and edged where the ground steps up or down. Over the plan stand the stacks and vents that make smog as soft red glows, the
 * resources as small dots and the start locations as numbered marks, in the colour of the side that starts there when one is given.
 */
public final class MapPreview implements AutoCloseable {
    private static final int BUILDABLE_COLOR = 0xFF74685A;
    private static final int PASSABLE_COLOR = 0xFF544C42;
    private static final int BLOCKED_COLOR = 0xFF24211E;
    private static final int ALLOY_COLOR = 0xE8C07AFF;
    private static final int CONDENSATE_COLOR = 0x6FD6C8FF;
    private static final int SMOG_COLOR = 0xFF4A28FF;
    private static final int MARK_COLOR = 0xF0C050FF;
    private static final int MARK_EDGE = 0x0E0C0AFF;

    private static final @NotNull String STACK = "stack";
    private static final @NotNull String VENT = "vent";
    private static final @NotNull String CONDENSATE = "condensate";

    private static final int CHANNEL_MASK = 0xFF;
    private static final int OPAQUE = 0xFF000000;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final float ELEVATION_LIGHT = 0.12f;
    private static final float BLOCKED_DARK = 0.45f;
    private static final float EDGE_LIGHT = 1.35f;
    private static final float EDGE_DARK = 0.55f;
    private static final float FRAME_WIDTH = 1;

    private static final float RESOURCE_SHARE = 0.018f;
    private static final float RESOURCE_MINIMUM = 2;
    private static final float MARK_MINIMUM = 6;
    private static final float MARK_SHARE = 0.055f;
    private static final float SMOG_SHARE = 0.07f;
    private static final float SMOG_ALPHA = 0.55f;
    private static final float HALF = 0.5f;
    private static final int POINT_FIELDS = 3;
    private static final int START_FIELDS = 2;

    private static int scaleColor(int color, float factor) {
        int red = Math.min(CHANNEL_MASK, Math.round((color >>> RED_SHIFT & CHANNEL_MASK) * factor));
        int green = Math.min(CHANNEL_MASK, Math.round((color >>> GREEN_SHIFT & CHANNEL_MASK) * factor));
        int blue = Math.min(CHANNEL_MASK, Math.round((color & CHANNEL_MASK) * factor));

        return OPAQUE | red << RED_SHIFT | green << GREEN_SHIFT | blue;
    }

    private static int findPlainColor(@NotNull TerrainGrid terrain, int column, int row) {
        if (terrain.isBuildable(column, row)) {
            return BUILDABLE_COLOR;
        }

        return isPassable(terrain, column, row) ? PASSABLE_COLOR : BLOCKED_COLOR;
    }

    private static boolean isPassable(@NotNull TerrainGrid terrain, int column, int row) {
        GridTopology tiles = terrain.getTileGrid();
        GridTopology walk = terrain.getWalkGrid();
        int centerX = tiles.getCenterX(column, row);
        int centerY = tiles.getCenterY(column, row);

        return terrain.isPassable(MovementLayer.GROUND, walk.findColumn(centerX, centerY), walk.findRow(centerX, centerY));
    }


    private final int columnCount;
    private final int rowCount;
    private final int worldWidth;
    private final int worldHeight;

    private final int @NotNull [] colors;
    private final float @NotNull [] resources;
    private final float @NotNull [] smog;
    private final float @NotNull [] starts;

    private @Nullable Texture texture;

    /**
     * Creates a {@link MapPreview} instance of a map; the texture is uploaded at the first drawing.
     *
     * @param map          the map
     * @param groundColors the colours of the grounds of the map's tileset, or {@code null} to colour the tiles by what they carry
     */
    public MapPreview(@NotNull MapModel map, @Nullable GroundColors groundColors) {
        TerrainGrid terrain = map.getTerrain();
        GridTopology tiles = terrain.getTileGrid();

        this.columnCount = tiles.getColumnCount();
        this.rowCount    = tiles.getRowCount();
        this.worldWidth  = tiles.getWorldWidth();
        this.worldHeight = tiles.getWorldHeight();

        this.colors    = this.paint(terrain, groundColors);
        this.resources = this.findResources(map);
        this.smog      = this.findSmog(map);
        this.starts    = this.findStarts(map);

        this.texture = null;
    }

    private int @NotNull [] paint(@NotNull TerrainGrid terrain, @Nullable GroundColors groundColors) {
        int[] painted = new int[this.columnCount * this.rowCount];
        TerrainLayer grounds = terrain.findLayer(TerrainLayerKey.TILE);

        for (int row = 0; row < this.rowCount; row++) {
            for (int column = 0; column < this.columnCount; column++) {
                int color;

                if (groundColors != null && grounds != null) {
                    color = groundColors.getColor(grounds.get(column, row));
                } else {
                    color = findPlainColor(terrain, column, row);
                }

                int elevation = terrain.getElevation(column, row);
                float light = 1 + elevation * ELEVATION_LIGHT;

                if (groundColors != null && !isPassable(terrain, column, row)) {
                    light *= BLOCKED_DARK;
                }

                if (row > 0 && terrain.getElevation(column, row - 1) < elevation) {
                    light *= EDGE_LIGHT;
                } else if (row > 0 && terrain.getElevation(column, row - 1) > elevation) {
                    light *= EDGE_DARK;
                }

                painted[row * this.columnCount + column] = scaleColor(color, light);
            }
        }

        return painted;
    }

    private float @NotNull [] findResources(@NotNull MapModel map) {
        int count = 0;

        for (PreplacedUnit unit : map.getPreplacedUnits()) {
            if (unit.findResourceKind() != null) {
                count++;
            }
        }

        float[] points = new float[count * POINT_FIELDS];
        int index = 0;

        for (PreplacedUnit unit : map.getPreplacedUnits()) {
            ResourceKind kind = unit.findResourceKind();

            if (kind != null) {
                points[index++] = unit.getX();
                points[index++] = unit.getY();
                points[index++] = kind.getId().getName().equals(CONDENSATE) ? 1 : 0;
            }
        }

        return points;
    }

    private float @NotNull [] findSmog(@NotNull MapModel map) {
        int count = 0;

        for (PreplacedUnit unit : map.getPreplacedUnits()) {
            String type = unit.getType().getId().getName();

            if (type.equals(STACK) || type.equals(VENT)) {
                count++;
            }
        }

        float[] points = new float[count * POINT_FIELDS];
        int index = 0;

        for (PreplacedUnit unit : map.getPreplacedUnits()) {
            String type = unit.getType().getId().getName();

            if (type.equals(STACK) || type.equals(VENT)) {
                points[index++] = unit.getX();
                points[index++] = unit.getY();
                points[index++] = type.equals(STACK) ? 1 : HALF;
            }
        }

        return points;
    }

    private float @NotNull [] findStarts(@NotNull MapModel map) {
        float[] points = new float[map.getStartLocations().size() * START_FIELDS];
        int index = 0;

        for (StartLocation location : map.getStartLocations()) {
            points[index++] = location.getX();
            points[index++] = location.getY();
        }

        return points;
    }

    /**
     * @return the number of start locations of the map
     */
    public int getStartCount() {
        return this.starts.length / START_FIELDS;
    }


    /**
     * Draws the plan in a square with a frame; a map that is not square keeps its aspect ratio at the centre of the square.
     * <p>
     * A start location of the colour {@code 0} shows as one nobody holds. An empty list of colours marks every start in the accent, an empty list of
     * labels labels none.
     *
     * @param canvas      the canvas
     * @param textures    the interface textures
     * @param left        the left coordinate of the square
     * @param top         the top coordinate of the square
     * @param size        the side of the square
     * @param startColors the packed {@code 0xRRGGBBAA} colour of the side at each start location in the map's order
     * @param labels      the label of each start location in the map's order, such as its number
     * @param font        the font of the labels
     */
    public void draw(@NotNull Canvas canvas, @NotNull InterfaceTextures textures, float left, float top, float size,
                     @NotNull List<@NotNull Integer> startColors, @NotNull List<@NotNull String> labels, @NotNull Font font) {
        Texture plan = this.texture;

        if (plan == null) {
            plan = canvas.uploadTexture(this.columnCount, this.rowCount, this.colors, TextureSampling.LINEAR);

            this.texture = plan;
        }

        float scale = size / Math.max(this.worldWidth, this.worldHeight);
        float planWidth = this.worldWidth * scale;
        float planHeight = this.worldHeight * scale;
        float planLeft = left + (size - planWidth) * HALF;
        float planTop = top + (size - planHeight) * HALF;

        canvas.drawTexture(plan, planLeft, planTop, planWidth, planHeight, PictureRenderer.OPAQUE_WHITE);

        for (int index = 0; index < this.smog.length; index += POINT_FIELDS) {
            float radius = size * SMOG_SHARE * this.smog[index + 2];

            canvas.drawTexture(textures.getGlow(), planLeft + this.smog[index] * scale - radius, planTop + this.smog[index + 1] * scale - radius,
                               2 * radius, 2 * radius, PaletteUtils.withAlpha(SMOG_COLOR, SMOG_ALPHA));
        }

        for (int index = 0; index < this.resources.length; index += POINT_FIELDS) {
            float side = Math.max(RESOURCE_MINIMUM, size * RESOURCE_SHARE);

            canvas.fillRectangle(planLeft + this.resources[index] * scale - side * HALF, planTop + this.resources[index + 1] * scale - side * HALF,
                                 side, side, this.resources[index + 2] > 0 ? CONDENSATE_COLOR : ALLOY_COLOR);
        }

        for (int index = 0; index < this.getStartCount(); index++) {
            int offset = index * START_FIELDS;
            float side = Math.max(MARK_MINIMUM, size * MARK_SHARE);
            float x = planLeft + this.starts[offset] * scale;
            float y = planTop + this.starts[offset + 1] * scale;
            int color = index < startColors.size() ? startColors.get(index) : MARK_COLOR;

            if ((color & CHANNEL_MASK) == 0) {
                color = PaletteUtils.TEXT_MUTED;
            }

            canvas.fillRectangle(x - side * HALF - FRAME_WIDTH, y - side * HALF - FRAME_WIDTH, side + 2 * FRAME_WIDTH, side + 2 * FRAME_WIDTH,
                                 MARK_EDGE);
            canvas.fillRectangle(x - side * HALF, y - side * HALF, side, side, color);

            if (index < labels.size()) {
                String label = labels.get(index);

                font.draw(canvas, label, x - font.measure(label) * HALF + FRAME_WIDTH, y + side * HALF + FRAME_WIDTH, MARK_EDGE);
                font.draw(canvas, label, x - font.measure(label) * HALF, y + side * HALF, PaletteUtils.TEXT);
            }
        }

        canvas.drawRectangle(planLeft, planTop, planWidth, planHeight, FRAME_WIDTH, PaletteUtils.EDGE_LIGHT);
    }


    /**
     * Disposes resources.
     * <p>
     * Releases the texture of the plan.
     */
    @Override
    public void close() {
        Texture plan = this.texture;

        if (plan != null) {
            plan.close();
        }

        this.texture = null;
    }
}
