package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.CellFieldTexture;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerRelations;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceProvider;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.graphics.Picture;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogConcealment;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Draws the smog of a game ({@link SmogSystem}) over the units and under the fog of war as a sand and dust haze: one soft texture over the map
 * ({@link CellFieldTexture}) whose cells take the density of the smog, a tan where it is thin and ochre where it is dense, broken at its edge
 * and mottled by a cloud pattern ({@link #DENSITY}) of two sizes that drift against each other. Within half the reach of each visible device
 * that makes smog the haze thickens toward the device. A second pass ({@link #drawDevices}) draws the progress of each visible shutdown and
 * restart as a bar. The same smog tints the minimap ({@link #drawMinimap}).
 * <p>
 * The layer shows the smog as the viewed player knows it: a cell the player sees shows the smog of the game, every other cell the smog the
 * player last saw there, and none before the player first saw it; a seen cell follows the game's density no faster than the smog clears,
 * so spreading and clearing move smoothly. Around each unit of the viewed player and of the players that share their vision with it, the haze
 * thins within {@value #THIN_RANGE} world units, fading back over the last {@value #THIN_EDGE} of them; around such a unit that stands in or
 * flies over smog it also thins by {@value #SIGHT_THINNING} of that over the cells of the same cloud within the range at which the unit finds
 * the units there ({@link SmogSystem#getCloudSight}), fading back over the last {@value #SIGHT_THIN_EDGE} world units. Without a viewed player
 * every cell shows the smog of the game and nothing thins it.
 * <p>
 * The haze is as thick as the faction of the viewed player sees the smog ({@link DeviceProperties#SMOG_HAZE}), and as thick as the default
 * without a viewed player; the lighter the haze, the more a dark ochre rim marks where the smog begins.
 * <p>
 * Every {@value #STEP_MILLISECONDS} milliseconds the layer takes new values, which the haze fades to over at most
 * {@value #FADE_MILLISECONDS} milliseconds, and composes the haze again with the drift of the pattern at that time.
 */
public final class SmogLayer implements WorldLayer, AutoCloseable {
    /**
     * The resource key of the cloud pattern of the haze: a greyscale picture that repeats in both directions.
     */
    public static final @NotNull ResourceKey DENSITY = ResourceKey.of("tiles/smog-density");

    /**
     * The number of texels of the haze along a cell.
     */
    public static final int TEXELS_PER_CELL = 3;
    /**
     * The time between two steps of the haze, in milliseconds.
     */
    public static final long STEP_MILLISECONDS = 50;
    /**
     * The time a cell of the haze takes to fade from clear to full, in milliseconds.
     */
    public static final long FADE_MILLISECONDS = 500;
    /**
     * The range of the thinning of the haze around a unit, in world units: a drawing range of its own, apart from the range at which the smog
     * shows units ({@link SmogConcealment#PROXIMITY_RANGE}).
     */
    public static final int THIN_RANGE = 32;
    /**
     * The distance inside the thinning range over which the thinning around a unit fades out, in world units.
     */
    public static final int THIN_EDGE = 16;
    /**
     * The share of the full thinning the haze takes within the range at which a unit in smog finds the units of its cloud.
     */
    public static final float SIGHT_THINNING = 0.5f;
    /**
     * The distance inside that range over which its thinning fades out, in world units.
     */
    public static final int SIGHT_THIN_EDGE = 32;

    private static final int SMOOTHING_PASSES = 2;
    private static final int MINIMAP_TEXELS_PER_CELL = 1;
    private static final int MINIMAP_SMOOTHING_PASSES = 1;
    private static final float MINIMAP_ALPHA = 0.6f;
    private static final int CLEAR_MINIMAP_COLOR = 0xC8A46A00;
    private static final int MINIMAP_COLOR = 0xC8A46AFF;

    private static final float FIRST_PATTERN_CELLS = 18;
    private static final float SECOND_PATTERN_CELLS = 7;
    private static final float FIRST_WEIGHT = 0.62f;
    private static final float FIRST_DRIFT_X = 0.0021f;
    private static final float FIRST_DRIFT_Y = 0.0008f;
    private static final float SECOND_DRIFT_X = -0.0013f;
    private static final float SECOND_DRIFT_Y = 0.0019f;

    private static final float EDGE_BREAKUP = 0.4f;
    private static final float VISIBLE_VALUE = 0.004f;
    private static final float THIN_ALPHA = 0.42f;
    private static final float DENSE_ALPHA = 0.70f;
    private static final float CORE_ALPHA = 0.14f;
    private static final float CORE_REACH_SHARE = 0.5f;
    private static final float CORE_STEP = 0.1f;
    private static final int SAND_COLOR = 0xD6B47A;
    private static final int OCHRE_COLOR = 0x9A6226;
    private static final float OCHRE_SHARE = 0.85f;
    private static final float RIM_ALPHA = 0.55f;
    private static final float RIM_WIDTH = 0.14f;

    private static final float THIN_DEPTH = 0.55f;
    private static final int IMMEDIATE_TICKS = 40;
    /**
     * The change of a density between two steps past which it is taken as a jump, more than an update of the smog changes it.
     */
    private static final float JUMP = 0.25f;

    private static final float PERCENT = 100;
    private static final float HALF = 0.5f;

    private static final float BAR_WIDTH = 44;
    private static final float BAR_HEIGHT = 5;
    private static final float BAR_BORDER = 1;
    private static final float WORK_BAR_RISE = 30;
    private static final float RESTART_BAR_DROP = 12;
    private static final int BAR_BACKING_COLOR = 0x000000C8;
    private static final int WORK_BAR_COLOR = 0xE8B040FF;
    private static final int RESTART_BAR_COLOR = 0x60C8E8FF;

    private static final int BYTE_MASK = 0xFF;
    private static final int ALPHA_SHIFT = 24;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final float BYTE_RANGE = 255;

    /**
     * Mixes two packed {@code 0xRRGGBB} colours.
     *
     * @param first  the colour at the share {@code 0}
     * @param second the colour at the share {@code 1}
     * @param share  the share of the second colour
     * @return the mixed colour
     */
    private static int mix(int first, int second, float share) {
        int red = Math.round((first >> RED_SHIFT & BYTE_MASK) * (1 - share) + (second >> RED_SHIFT & BYTE_MASK) * share);
        int green = Math.round((first >> GREEN_SHIFT & BYTE_MASK) * (1 - share) + (second >> GREEN_SHIFT & BYTE_MASK) * share);
        int blue = Math.round((first & BYTE_MASK) * (1 - share) + (second & BYTE_MASK) * share);

        return red << RED_SHIFT | green << GREEN_SHIFT | blue;
    }

    /**
     * Samples a greyscale picture between its pixels, repeating it in both directions.
     *
     * @return the value at the point, {@code 0} to {@code 1}
     */
    private static float samplePicture(float @NotNull [] values, int width, int height, float x, float y) {
        int floorX = (int) Math.floor(x);
        int floorY = (int) Math.floor(y);
        float shareX = x - floorX;
        float shareY = y - floorY;
        int left = Math.floorMod(floorX, width);
        int top = Math.floorMod(floorY, height);
        int right = (left + 1) % width;
        int bottom = (top + 1) % height;

        float upper = values[top * width + left] * (1 - shareX) + values[top * width + right] * shareX;
        float lower = values[bottom * width + left] * (1 - shareX) + values[bottom * width + right] * shareX;

        return upper * (1 - shareY) + lower * shareY;
    }

    /**
     * Resamples the cloud pattern to a square table that repeats after a number of haze texels.
     *
     * @return the table, row-major, values {@code 0} to {@code 1}
     */
    private static float @NotNull [] createPatternTable(float @NotNull [] pattern, int width, int height, int period) {
        float[] table = new float[period * period];
        float scaleX = (float) width / period;
        float scaleY = (float) height / period;

        for (int y = 0; y < period; y++) {
            for (int x = 0; x < period; x++) {
                table[y * period + x] = samplePicture(pattern, width, height, x * scaleX, y * scaleY);
            }
        }

        return table;
    }

    /**
     * Samples a pattern table between its entries at a texel moved by a share of a texel, repeating the table in both directions.
     *
     * @return the value at the point, {@code 0} to {@code 1}
     */
    private static float sampleTable(float @NotNull [] table, int period, int x, int y, float shareX, float shareY) {
        int left = Math.floorMod(x, period);
        int top = Math.floorMod(y, period);
        int right = left + 1 == period ? 0 : left + 1;
        int bottom = top + 1 == period ? 0 : top + 1;

        float upper = table[top * period + left] * (1 - shareX) + table[top * period + right] * shareX;
        float lower = table[bottom * period + left] * (1 - shareX) + table[bottom * period + right] * shareX;

        return upper * (1 - shareY) + lower * shareY;
    }


    private final @NotNull Canvas canvas;
    private final @NotNull GameView view;

    private final @NotNull SmogSystem smog;
    private final @NotNull DeviceSystem devices;
    private final @NotNull VisibilitySystem visibility;
    private final @NotNull TypeTable<UnitType> unitTypes;
    private final @NotNull TypeTable<Faction> factions;
    private final @NotNull PlayerRelations relations;
    private final @NotNull GridTopology grid;

    private final int columnCount;
    private final int rowCount;

    private final float @NotNull [] firstPattern;
    private final float @NotNull [] secondPattern;
    private final int firstPeriod;
    private final int secondPeriod;

    private final float @NotNull [] known;
    private final float @NotNull [] thinning;
    private final float @NotNull [] cores;
    private final float @NotNull [] coreTargets;

    private final @NotNull CellFieldTexture haze;
    private final @NotNull CellFieldTexture minimapHaze;

    private long sinceStep;
    private long driftMilliseconds;

    private int firstOffsetX;
    private int firstOffsetY;
    private float firstShareX;
    private float firstShareY;

    private int secondOffsetX;
    private int secondOffsetY;
    private float secondShareX;
    private float secondShareY;

    private @Nullable Player steppedPlayer;
    private int steppedTime;
    private final float @NotNull [] steppedDensities;
    private boolean stepped;

    private float hazeShare;

    /**
     * Creates a {@link SmogLayer} instance.
     *
     * @param canvas the canvas the layer draws on
     * @param view   the read-only view of the game
     * @param game   the game, which gives the smog and the devices
     * @param pack   the game's pack, which holds the cloud pattern
     * @throws IOException if the cloud pattern cannot be read
     */
    public SmogLayer(@NotNull Canvas canvas, @NotNull GameView view, @NotNull Game game, @NotNull ResourceProvider pack) throws IOException {
        Picture pattern = pack.load(ResourceTypes.PICTURE, DENSITY);
        GridTopology tiles = view.getTerrain().getTileGrid();
        int columns = tiles.getColumnCount();
        int rows = tiles.getRowCount();
        float[] values = new float[pattern.getWidth() * pattern.getHeight()];
        float lowest = BYTE_RANGE;
        float highest = 0;

        for (int index = 0; index < values.length; index++) {
            values[index] = pattern.getColor().getValue(index % pattern.getWidth(), index / pattern.getWidth()) & BYTE_MASK;
            lowest        = Math.min(lowest, values[index]);
            highest       = Math.max(highest, values[index]);
        }

        for (int index = 0; index < values.length; index++) {
            values[index] = highest > lowest ? (values[index] - lowest) / (highest - lowest) : HALF;
        }

        int first = Math.round(FIRST_PATTERN_CELLS * TEXELS_PER_CELL);
        int second = Math.round(SECOND_PATTERN_CELLS * TEXELS_PER_CELL);

        this.canvas = canvas;
        this.view   = view;

        this.smog       = game.getSystem(SmogSystem.KEY);
        this.devices    = game.getSystem(DeviceSystem.KEY);
        this.visibility = game.getSystem(VisibilitySystem.KEY);
        this.unitTypes  = game.getContent().getTable(UnitType.KIND);
        this.factions   = game.getContent().getTable(Faction.KIND);
        this.relations  = view.getRelations();
        this.grid       = tiles;

        this.columnCount = columns;
        this.rowCount    = rows;

        this.firstPattern  = createPatternTable(values, pattern.getWidth(), pattern.getHeight(), first);
        this.secondPattern = createPatternTable(values, pattern.getWidth(), pattern.getHeight(), second);
        this.firstPeriod   = first;
        this.secondPeriod  = second;

        this.known       = new float[columns * rows];
        this.thinning    = new float[columns * rows];
        this.cores       = new float[columns * rows];
        this.coreTargets = new float[columns * rows];

        this.haze        = new CellFieldTexture(canvas, columns, rows, TEXELS_PER_CELL, this::paintHaze);
        this.minimapHaze = new CellFieldTexture(canvas, columns, rows, MINIMAP_TEXELS_PER_CELL,
                                                CellFieldTexture.TexelPainter.gradient(CLEAR_MINIMAP_COLOR, MINIMAP_COLOR));

        this.haze.setSmoothingPasses(SMOOTHING_PASSES);
        this.haze.setFadeMillis(FADE_MILLISECONDS);
        this.minimapHaze.setSmoothingPasses(MINIMAP_SMOOTHING_PASSES);

        this.sinceStep         = 0;
        this.driftMilliseconds = 0;

        this.firstOffsetX = 0;
        this.firstOffsetY = 0;
        this.firstShareX  = 0;
        this.firstShareY  = 0;

        this.secondOffsetX = 0;
        this.secondOffsetY = 0;
        this.secondShareX  = 0;
        this.secondShareY  = 0;

        this.steppedPlayer    = null;
        this.steppedTime      = 0;
        this.steppedDensities = new float[this.columnCount * this.rowCount];
        this.stepped          = false;

        this.hazeShare = DeviceProperties.DEFAULT_SMOG_HAZE / PERCENT;
    }


    /**
     * Updates the layer's timed visuals before the frame draws: every {@value #STEP_MILLISECONDS} milliseconds takes the smog the viewed player
     * knows and the thinning around its units, fades the haze toward them and moves the drift of the cloud pattern.
     *
     * @param time the time of the frame, filled again for the next frame
     */
    @Override
    public void update(@NotNull FrameTime time) {
        this.sinceStep += time.getMillis();

        if (this.stepped && this.sinceStep < STEP_MILLISECONDS) {
            return;
        }

        this.step(this.sinceStep);

        this.sinceStep = 0;
    }

    /**
     * Draws the layer for a frame: the haze over the whole map.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        if (!this.stepped) {
            this.step(0);
        }

        int mapWidth = this.grid.getWorldWidth();
        int mapHeight = this.grid.getWorldHeight();
        float left = viewport.worldToScreenX(0, 0);
        float top = viewport.worldToScreenY(0, 0);

        this.haze.draw(left, top, viewport.worldToScreenX(mapWidth, mapHeight) - left, viewport.worldToScreenY(mapWidth, mapHeight) - top);
    }

    /**
     * Draws the known smog over the map area of a minimap as a soft translucent tint.
     *
     * @param left   the left edge of the map area on the canvas
     * @param top    the top edge of the map area
     * @param width  the width of the map area
     * @param height the height of the map area
     */
    public void drawMinimap(float left, float top, float width, float height) {
        if (!this.stepped) {
            this.step(0);
        }

        this.minimapHaze.draw(left, top, width, height);
    }

    /**
     * Draws what the units the viewed player sees show of the devices: the bar of each worker that shuts a device down, and the bar of each
     * stopped device a holder starts again.
     *
     * @param viewport the frame's viewport
     */
    public void drawDevices(@NotNull ViewTransform viewport) {
        Player player = this.view.findViewedPlayer();
        List<Unit> units = this.view.getUnits();

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);
            UnitType type = unitView.findType();

            if (type == null || !unitView.isPlaced() || player != null && !this.view.isUnitVisible(player, unit)) {
                continue;
            }

            int shutdownTime = this.devices.getShutdownTime(type);
            int workTime = this.devices.getWorkTime(unit);

            if (shutdownTime > 0 && workTime > 0) {
                this.drawBar(viewport, unitView.getX(), unitView.getTop() - WORK_BAR_RISE, (float) workTime / shutdownTime, WORK_BAR_COLOR);
            }

            this.drawRestart(viewport, unit, unitView);
        }
    }

    /**
     * Takes the known smog and the thinning, gives the haze and the minimap tint their values, fades the haze by a time and moves the drift by
     * it. The values are set at once for the first step, a new viewed player and a jump of the game time.
     */
    private void step(long milliseconds) {
        Player player = this.view.findViewedPlayer();
        int time = this.view.getGameTime();
        boolean immediate = !this.stepped || player != this.steppedPlayer || time < this.steppedTime ||
                            time - this.steppedTime > IMMEDIATE_TICKS;
        float reach = (float) (time - this.steppedTime) * SmogSystem.CLEAN_STEP / (SmogSystem.UPDATE_INTERVAL * BYTE_RANGE);

        this.updateKnown(player, immediate, reach);
        this.updateThinning(player);
        this.updateCores(player, immediate);

        Faction faction = player != null ? this.view.getPlayerView(player).findFaction() : null;
        int haze = faction != null ? this.factions.get(DeviceProperties.SMOG_HAZE, faction) : DeviceProperties.DEFAULT_SMOG_HAZE;

        this.hazeShare = haze / PERCENT;

        for (int row = 0; row < this.rowCount; row++) {
            for (int column = 0; column < this.columnCount; column++) {
                int cell = row * this.columnCount + column;
                float value = this.known[cell] * (1 - THIN_DEPTH * this.thinning[cell]);

                if (immediate) {
                    this.haze.setValue(column, row, value);
                } else {
                    this.haze.setTarget(column, row, value);
                }

                this.minimapHaze.setValue(column, row, this.known[cell] * MINIMAP_ALPHA);
            }
        }

        this.haze.update(milliseconds);
        this.moveDrift(milliseconds);
        this.haze.invalidate();

        this.steppedPlayer = player;
        this.steppedTime   = time;
        this.stepped       = true;
    }

    /**
     * Moves the known smog of each cell the viewed player sees, of every cell without a viewed player, toward the game's density by at most a
     * reach, or to it at once; at once also clears the cells the player does not see. A cell whose density jumped since the last step, as a
     * trigger sets it, takes it at once.
     */
    private void updateKnown(@Nullable Player player, boolean immediate, float reach) {
        for (int row = 0; row < this.rowCount; row++) {
            for (int column = 0; column < this.columnCount; column++) {
                int cell = row * this.columnCount + column;
                float density = this.smog.getDensity(column, row) / BYTE_RANGE;
                boolean jumped = Math.abs(density - this.steppedDensities[cell]) > JUMP;

                this.steppedDensities[cell] = density;

                if (player != null && !this.view.isVisible(player, this.grid.getCenterX(column, row), this.grid.getCenterY(column, row))) {
                    if (immediate) {
                        this.known[cell] = 0;
                    }

                    continue;
                }

                float current = this.known[cell];

                if (immediate || jumped) {
                    this.known[cell] = density;
                } else {
                    this.known[cell] = current < density ? Math.min(density, current + reach) : Math.max(density, current - reach);
                }
            }
        }
    }

    /**
     * Finds the thinning of every cell: {@code 1} near a unit of the viewed player's side, falling to {@code 0} over the last
     * {@value #THIN_EDGE} world units of the thinning range ({@value #THIN_RANGE}), and at least {@value #SIGHT_THINNING} on the cells of the
     * cloud of such a unit in smog within the range at which it finds the units there, falling to {@code 0} over the last
     * {@value #SIGHT_THIN_EDGE} world units; none without a viewed player.
     */
    private void updateThinning(@Nullable Player player) {
        Arrays.fill(this.thinning, 0);

        if (player == null) {
            return;
        }

        List<Unit> units = this.view.getUnits();
        int inner = THIN_RANGE - THIN_EDGE;
        int outer = THIN_RANGE;

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);
            UnitType type = unitView.findType();
            Player owner = unitView.findOwner();

            if (owner == null || type == null || !unitView.isPlaced() || !this.relations.sharesVision(owner, player)) {
                continue;
            }

            int x = unitView.getX();
            int y = unitView.getY();
            int column = this.grid.findColumn(x, y);
            int row = this.grid.findRow(x, y);
            int cloud = this.smog.findCloud(x, y);
            int sight = cloud != 0 ? this.smog.getCloudSight(type, this.visibility.getSightRange(unit)) : 0;
            int ringCount = this.grid.getRingCount(Math.max(outer, sight) + this.grid.getCellWidth());

            for (int distance = 0; distance <= ringCount; distance++) {
                for (int position = 0; position < this.grid.getRingCellCount(distance); position++) {
                    int ringColumn = this.grid.getRingColumn(column, row, distance, position);
                    int ringRow = this.grid.getRingRow(column, row, distance, position);

                    if (!this.grid.contains(ringColumn, ringRow)) {
                        continue;
                    }

                    int centerX = this.grid.getCenterX(ringColumn, ringRow);
                    int centerY = this.grid.getCenterY(ringColumn, ringRow);
                    float horizontal = centerX - x;
                    float vertical = centerY - y;
                    float gap = (float) Math.sqrt(horizontal * horizontal + vertical * vertical);
                    float share = Math.clamp((outer - gap) / (outer - inner), 0, 1);
                    int cell = ringRow * this.columnCount + ringColumn;

                    if (sight > 0 && this.smog.findCloud(centerX, centerY) == cloud) {
                        share = Math.max(share, SIGHT_THINNING * Math.clamp((sight - gap) / SIGHT_THIN_EDGE, 0, 1));
                    }

                    this.thinning[cell] = Math.max(this.thinning[cell], share);
                }
            }
        }
    }

    /**
     * Moves the thickening of every cell toward its share of the way from half the reach of the nearest visible device that makes smog to the
     * device, by at most {@value #CORE_STEP} per step, or to it at once.
     */
    private void updateCores(@Nullable Player player, boolean immediate) {
        float[] targets = this.coreTargets;
        List<Unit> units = this.view.getUnits();

        Arrays.fill(targets, 0);

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);
            UnitType type = unitView.findType();
            float reach = this.smog.getReach(unit) * CORE_REACH_SHARE;

            if (type == null || reach <= 0 || !unitView.isPlaced() || this.devices.isSealed(unit) ||
                player != null && !this.view.isUnitVisible(player, unit)) {
                continue;
            }

            int x = unitView.getX();
            int y = unitView.getY();
            int column = this.grid.findColumn(x, y);
            int row = this.grid.findRow(x, y);
            int ringCount = this.grid.getRingCount(Math.round(reach) + this.grid.getCellWidth());

            for (int distance = 0; distance <= ringCount; distance++) {
                for (int position = 0; position < this.grid.getRingCellCount(distance); position++) {
                    int ringColumn = this.grid.getRingColumn(column, row, distance, position);
                    int ringRow = this.grid.getRingRow(column, row, distance, position);

                    if (!this.grid.contains(ringColumn, ringRow)) {
                        continue;
                    }

                    float horizontal = this.grid.getCenterX(ringColumn, ringRow) - x;
                    float vertical = this.grid.getCenterY(ringColumn, ringRow) - y;
                    float share = 1 - (float) Math.sqrt(horizontal * horizontal + vertical * vertical) / reach;
                    int cell = ringRow * this.columnCount + ringColumn;

                    targets[cell] = Math.max(targets[cell], share);
                }
            }
        }

        for (int cell = 0; cell < this.cores.length; cell++) {
            float current = this.cores[cell];

            this.cores[cell] = immediate ? targets[cell] : current < targets[cell] ? Math.min(targets[cell], current + CORE_STEP)
                                                                                   : Math.max(targets[cell], current - CORE_STEP);
        }
    }

    /**
     * Moves the drift of both sizes of the cloud pattern by a time and splits each into whole texels and a share of a texel.
     */
    private void moveDrift(long milliseconds) {
        this.driftMilliseconds += milliseconds;

        float firstX = this.driftMilliseconds * FIRST_DRIFT_X;
        float firstY = this.driftMilliseconds * FIRST_DRIFT_Y;
        float secondX = this.driftMilliseconds * SECOND_DRIFT_X;
        float secondY = this.driftMilliseconds * SECOND_DRIFT_Y;

        this.firstOffsetX = (int) Math.floor(firstX);
        this.firstOffsetY = (int) Math.floor(firstY);
        this.firstShareX  = firstX - this.firstOffsetX;
        this.firstShareY  = firstY - this.firstOffsetY;

        this.secondOffsetX = (int) Math.floor(secondX);
        this.secondOffsetY = (int) Math.floor(secondY);
        this.secondShareX  = secondX - this.secondOffsetX;
        this.secondShareY  = secondY - this.secondOffsetY;
    }

    /**
     * Gives the colour of a texel of the haze: its smoothed value cut at the edge by the drifting cloud pattern, more opaque and more ochre
     * where the pattern and the smog are dense and toward a device that makes smog, as thick as the viewed player's faction sees the smog,
     * with a rim where the known smog crosses half density that is the stronger the lighter the haze.
     *
     * @return the colour, packed {@code 0xAARRGGBB} with straight alpha
     */
    private int paintHaze(int texelX, int texelY, float value) {
        if (value <= VISIBLE_VALUE) {
            return SAND_COLOR;
        }

        float first = sampleTable(this.firstPattern, this.firstPeriod, texelX + this.firstOffsetX, texelY + this.firstOffsetY, this.firstShareX,
                                  this.firstShareY);
        float second = sampleTable(this.secondPattern, this.secondPeriod, texelX + this.secondOffsetX, texelY + this.secondOffsetY,
                                   this.secondShareX, this.secondShareY);
        float cloud = first * FIRST_WEIGHT + second * (1 - FIRST_WEIGHT);

        float body = Math.clamp((value - (1 - cloud) * EDGE_BREAKUP) / (1 - EDGE_BREAKUP), 0, 1);
        float core = this.sampleCells(this.cores, texelX, texelY);
        float edge = Math.abs(this.sampleCells(this.known, texelX, texelY) - HALF);
        float rim = RIM_ALPHA * (1 - this.hazeShare) * Math.clamp(1 - edge / RIM_WIDTH, 0, 1);

        float alpha = Math.max(body * (THIN_ALPHA + (DENSE_ALPHA - THIN_ALPHA) * cloud + CORE_ALPHA * core) * this.hazeShare, rim);
        int color = mix(mix(SAND_COLOR, OCHRE_COLOR, Math.min(1, OCHRE_SHARE * cloud * value + core * HALF)), OCHRE_COLOR, rim / RIM_ALPHA);

        return Math.round(alpha * BYTE_RANGE) << ALPHA_SHIFT | color;
    }

    /**
     * Samples values of the cells at a texel of the haze, between the centres of the cells.
     *
     * @return the value at the texel
     */
    private float sampleCells(float @NotNull [] cells, int texelX, int texelY) {
        float x = Math.clamp((texelX + HALF) / TEXELS_PER_CELL - HALF, 0, this.columnCount - 1);
        float y = Math.clamp((texelY + HALF) / TEXELS_PER_CELL - HALF, 0, this.rowCount - 1);
        int left = Math.min((int) x, this.columnCount - 2);
        int top = Math.min((int) y, this.rowCount - 2);
        float shareX = x - left;
        float shareY = y - top;

        float upper = cells[top * this.columnCount + left] * (1 - shareX) + cells[top * this.columnCount + left + 1] * shareX;
        float lower = cells[(top + 1) * this.columnCount + left] * (1 - shareX) + cells[(top + 1) * this.columnCount + left + 1] * shareX;

        return upper * (1 - shareY) + lower * shareY;
    }

    /**
     * Draws the bar of a stopped device a holder starts again: the share of the holder's restart time that has passed.
     */
    private void drawRestart(@NotNull ViewTransform viewport, @NotNull Unit device, @NotNull UnitView deviceView) {
        Unit holder = this.devices.isStopped(device) ? this.devices.findHolder(device) : null;
        UnitType holderType = holder != null ? holder.findType() : null;
        int restartTime = holderType != null ? this.unitTypes.get(DeviceProperties.RESTART_TIME, holderType) : 0;
        int remaining = this.devices.getRestartTime(device);

        if (restartTime > 0 && remaining > 0) {
            this.drawBar(viewport, deviceView.getX(), deviceView.getBottom() + RESTART_BAR_DROP, 1 - (float) remaining / restartTime,
                         RESTART_BAR_COLOR);
        }
    }

    /**
     * Draws a progress bar centred at a world point.
     *
     * @param viewport the frame's viewport
     * @param x        the x coordinate of the bar's centre
     * @param y        the y coordinate of the bar's top
     * @param share    the filled share of the bar, {@code 0} to {@code 1}
     * @param color    the packed colour of the filled part
     */
    private void drawBar(@NotNull ViewTransform viewport, float x, float y, float share, int color) {
        float zoom = viewport.getZoom();
        float width = BAR_WIDTH * zoom;
        float height = BAR_HEIGHT * zoom;
        float left = viewport.worldToScreenX(x, y) - width * HALF;
        float top = viewport.worldToScreenY(x, y);

        this.canvas.fillRectangle(left - BAR_BORDER, top - BAR_BORDER, width + 2 * BAR_BORDER, height + 2 * BAR_BORDER, BAR_BACKING_COLOR);
        this.canvas.fillRectangle(left, top, width * Math.clamp(share, 0, 1), height, color);
    }


    /**
     * Disposes resources: releases the textures of the haze and of the minimap tint.
     */
    @Override
    public void close() {
        this.haze.close();
        this.minimapHaze.close();
    }
}
