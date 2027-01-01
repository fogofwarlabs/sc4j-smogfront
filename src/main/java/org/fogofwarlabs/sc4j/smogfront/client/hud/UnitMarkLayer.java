package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.command.Selection;
import org.fogofwarlabs.sc4j.engine.client.hud.HudStyles;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.client.view.CombatView;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitFacets;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.StatusBar;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldStyles;
import org.fogofwarlabs.sc4j.engine.client.world.pick.SelectionDrag;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.caligo.CloudSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Draws the marks of the units of a game over the world: the selection marks, the hit point bars and the box of a selection drag.
 * <p>
 * The mark of a selected unit follows the shape of its body ({@link #drawMark}). A unit that is no structure has a ring on the ground at its
 * feet, as wide as its bounds; a unit with a ring radius ({@link SmogfrontUnitProperties#RING}), such as a round building, has a ring of that
 * radius about its place; any other structure has the outline of its bounds. A ring is a circle lying on the ground as the sprites show the
 * ground ({@link #RING_FLATNESS}); {@link #drawRings} draws the rings under the unit sprites. A mark has the theme's selection colour for a
 * unit of the viewed player, {@link #NEUTRAL_COLOR} for a unit of a neutral player and {@link #FOREIGN_COLOR} for any other.
 * <p>
 * A hit point bar stands under each selected unit and under each unit the viewed player sees with less than its full hit points; a unit
 * without hit points has none. A selected unit with energy ({@link EnergySystem}) has its energy bar under it, and a cloud of the viewed
 * player ({@link CloudSystem}) the bar of the time it has left. Marks and bars keep their thickness at every zoom. The layer itself
 * ({@link #draw}) draws the outlines of the structures, the bars and the drag box, for a place over the fog of war.
 */
public final class UnitMarkLayer implements WorldLayer {
    /**
     * The colour of the mark of a unit of a neutral player.
     */
    public static final int NEUTRAL_COLOR = 0xF0D040FF;
    /**
     * The colour of the mark of a unit of another player.
     */
    public static final int FOREIGN_COLOR = 0xFF4040FF;
    /**
     * The colour of an energy bar.
     */
    public static final int ENERGY_COLOR = 0x6AA8E8FF;
    /**
     * The colour of the bar of the time a cloud has left.
     */
    public static final int TIME_COLOR = 0xC8B48CFF;

    private static final float MARK_THICKNESS = 1.5f;
    private static final float DRAG_THICKNESS = 1;

    private static final int RING_SEGMENTS = 32;
    private static final float RING_MARGIN = 2;
    /**
     * The height of a ring on the screen as a share of its width: the sine of {@code 55} degrees, the angle the view looks down on the ground
     * at.
     */
    private static final float RING_FLATNESS = 0.82f;
    private static final float RING_RISE = 0.8f;

    private static final float BAR_HEIGHT = 4;
    private static final float BAR_GAP = 5;
    private static final float MINIMUM_BAR_WIDTH = 18;
    private static final float CLOUD_BAR_WIDTH = 28;
    private static final float BAR_SPACING = 1;
    private static final float HALF = 2;

    private static final float @NotNull [] RING_X = new float[RING_SEGMENTS + 1];
    private static final float @NotNull [] RING_Y = new float[RING_SEGMENTS + 1];

    static {
        for (int segment = 0; segment <= RING_SEGMENTS; segment++) {
            double angle = 2 * Math.PI * segment / RING_SEGMENTS;

            RING_X[segment] = (float) Math.cos(angle);
            RING_Y[segment] = (float) Math.sin(angle);
        }
    }

    /**
     * Draws a flat ellipse on the ground.
     *
     * @param canvas    the canvas
     * @param centerX   the horizontal centre on the screen
     * @param centerY   the vertical centre on the screen
     * @param radiusX   the horizontal radius
     * @param radiusY   the vertical radius
     * @param thickness the thickness of the line
     * @param color     the packed colour
     */
    public static void drawEllipse(@NotNull Canvas canvas, float centerX, float centerY, float radiusX, float radiusY, float thickness, int color) {
        for (int segment = 0; segment < RING_SEGMENTS; segment++) {
            canvas.drawLine(centerX + RING_X[segment] * radiusX, centerY + RING_Y[segment] * radiusY,
                            centerX + RING_X[segment + 1] * radiusX, centerY + RING_Y[segment + 1] * radiusY, thickness, color);
        }
    }

    /**
     * Checks whether the mark of a unit is the outline of its bounds: a structure without a ring radius
     * ({@link SmogfrontUnitProperties#RING}).
     *
     * @param unitTypes the unit types of the game
     * @param unit      the unit
     * @return {@code true} if the mark is the outline of the bounds, {@code false} if it is a ring
     */
    public static boolean hasOutline(@NotNull TypeTable<UnitType> unitTypes, @NotNull UnitView unit) {
        UnitType type = unit.findType();

        return type != null && unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE) && unitTypes.get(SmogfrontUnitProperties.RING, type) <= 0;
    }

    /**
     * Draws the mark of a unit, grown by a margin: a ring of the unit's ring radius ({@link SmogfrontUnitProperties#RING}) about its place, the
     * outline of the bounds of a structure without one ({@link #hasOutline}), or a ring on the ground at the feet of any other unit as wide
     * as its bounds.
     *
     * @param canvas    the canvas
     * @param viewport  the frame's viewport
     * @param unitTypes the unit types of the game
     * @param unit      the unit
     * @param growth    the margin the mark grows by beyond the bounds, in world units
     * @param thickness the thickness of the line
     * @param color     the packed colour
     */
    public static void drawMark(@NotNull Canvas canvas, @NotNull ViewTransform viewport, @NotNull TypeTable<UnitType> unitTypes,
                                @NotNull UnitView unit, float growth, float thickness, int color) {
        float zoom = viewport.getZoom();
        UnitType type = unit.findType();
        int ring = type != null ? unitTypes.get(SmogfrontUnitProperties.RING, type) : 0;

        if (ring > 0) {
            float centerX = viewport.worldToScreenX(unit.getX(), unit.getY());
            float centerY = viewport.worldToScreenY(unit.getX(), unit.getY());
            float radiusX = (ring + RING_MARGIN + growth) * zoom;

            drawEllipse(canvas, centerX, centerY, radiusX, radiusX * RING_FLATNESS, thickness, color);

            return;
        }

        float left = viewport.worldToScreenX(unit.getLeft(), unit.getBottom() + 1);
        float right = viewport.worldToScreenX(unit.getRight() + 1, unit.getBottom() + 1);
        float bottom = viewport.worldToScreenY(unit.getLeft(), unit.getBottom() + 1);

        if (hasOutline(unitTypes, unit)) {
            float top = viewport.worldToScreenY(unit.getLeft(), unit.getTop());
            float margin = growth * zoom;

            canvas.drawRectangle(left - margin, top - margin, right - left + 2 * margin, bottom - top + 2 * margin, thickness, color);

            return;
        }

        float radiusX = (right - left) / HALF + (RING_MARGIN + growth) * zoom;
        float radiusY = radiusX * RING_FLATNESS;

        drawEllipse(canvas, (left + right) / HALF, bottom - radiusY * RING_RISE, radiusX, radiusY, thickness, color);
    }


    private final @NotNull Canvas canvas;
    private final @NotNull GameView view;
    private final @NotNull Selection selection;
    private final @NotNull SelectionDrag drag;

    private final @NotNull TypeTable<UnitType> unitTypes;
    private final @Nullable EnergySystem energy;
    private final @Nullable CloudSystem clouds;

    private @NotNull StatusBar statusBar;
    private int selectionColor;

    /**
     * Creates a {@link UnitMarkLayer} instance with the engine's default colours.
     *
     * @param canvas    the canvas the layer draws on
     * @param view      the read-only view of the game
     * @param selection the selection
     * @param drag      the selection drag
     * @param unitTypes the unit types of the game, which tell the marks of the units
     * @param energy    the energy of the units, or {@code null} for a game without energy
     * @param clouds    the clouds abilities put down, or {@code null} for a game without clouds
     */
    public UnitMarkLayer(@NotNull Canvas canvas, @NotNull GameView view, @NotNull Selection selection, @NotNull SelectionDrag drag,
                         @NotNull TypeTable<UnitType> unitTypes, @Nullable EnergySystem energy, @Nullable CloudSystem clouds) {
        this.canvas    = canvas;
        this.view      = view;
        this.selection = selection;
        this.drag      = drag;

        this.unitTypes = unitTypes;
        this.energy    = energy;
        this.clouds    = clouds;

        this.statusBar      = StatusBar.DEFAULT;
        this.selectionColor = Theme.EMPTY.getColor(WorldStyles.SELECTION_COLOR);
    }

    /**
     * Sets the theme the layer takes its colours from: the selection colour and the status bar.
     *
     * @param theme the theme
     */
    @Override
    public void setTheme(@NotNull Theme theme) {
        this.statusBar      = theme.get(HudStyles.STATUS_BAR);
        this.selectionColor = theme.getColor(WorldStyles.SELECTION_COLOR);
    }

    private int findMarkColor(@NotNull UnitView unit) {
        Player owner = unit.findOwner();

        if (owner == null || owner == this.view.findViewedPlayer()) {
            return this.selectionColor;
        }

        return this.view.getPlayerView(owner).getControllerKind() == ControllerKind.NEUTRAL ? NEUTRAL_COLOR : FOREIGN_COLOR;
    }


    /**
     * Draws the rings of the selected units, those of every unit whose mark is no outline ({@link #hasOutline}), for a place under the unit
     * sprites.
     *
     * @param viewport the frame's viewport
     */
    public void drawRings(@NotNull ViewTransform viewport) {
        List<Unit> units = this.selection.getUnits();

        for (int index = 0; index < units.size(); index++) {
            UnitView unit = this.view.getUnitView(units.get(index));

            if (unit.isPlaced() && !hasOutline(this.unitTypes, unit)) {
                drawMark(this.canvas, viewport, this.unitTypes, unit, 0, MARK_THICKNESS, this.findMarkColor(unit));
            }
        }
    }

    /**
     * Draws the layer for a frame: the outlines of the selected structures without a ring, the hit point and energy bars of the selected
     * units, the hit point bars of the damaged units the viewed player sees, the time bars of the viewed player's clouds and the box of a
     * selection drag.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        Player player = this.view.findViewedPlayer();
        List<Unit> selected = this.selection.getUnits();
        List<Unit> units = this.view.getUnits();

        for (int index = 0; index < selected.size(); index++) {
            UnitView unit = this.view.getUnitView(selected.get(index));

            if (!unit.isPlaced()) {
                continue;
            }

            if (hasOutline(this.unitTypes, unit)) {
                drawMark(this.canvas, viewport, this.unitTypes, unit, 0, MARK_THICKNESS, this.findMarkColor(unit));
            }

            this.drawBar(viewport, unit, true);
        }

        for (int index = 0; index < units.size(); index++) {
            Unit shown = units.get(index);
            UnitView unit = this.view.getUnitView(shown);

            if (unit.isPlaced() && !this.selection.contains(shown) && (player == null || this.view.isUnitVisible(player, shown))) {
                this.drawBar(viewport, unit, false);
            }

            if (this.clouds != null && player != null && unit.findOwner() == player && this.clouds.isCloud(shown)) {
                this.drawCloudBar(viewport, unit, this.clouds.getRemainingTime(shown), this.clouds.getDuration(shown));
            }
        }

        if (this.drag.isDragging()) {
            float left = this.drag.getLeft();
            float top = this.drag.getTop();

            this.canvas.drawRectangle(left, top, this.drag.getRight() - left, this.drag.getBottom() - top, DRAG_THICKNESS, this.selectionColor);
        }
    }

    /**
     * Draws the hit point bar under a unit with hit points: always for a selected unit, else only for a unit with less than its full hit
     * points. A selected unit with energy has its energy bar under the hit point bar.
     */
    private void drawBar(@NotNull ViewTransform viewport, @NotNull UnitView unit, boolean selected) {
        CombatView combat = unit.find(UnitFacets.COMBAT);

        if (combat == null || combat.getMaximumHitPoints() <= 0 || !selected && combat.getHitPoints() >= combat.getMaximumHitPoints()) {
            return;
        }

        float left = viewport.worldToScreenX(unit.getLeft(), unit.getBottom() + 1);
        float right = viewport.worldToScreenX(unit.getRight() + 1, unit.getBottom() + 1);
        float top = viewport.worldToScreenY(unit.getLeft(), unit.getBottom() + 1) + BAR_GAP;
        float width = Math.max(right - left, MINIMUM_BAR_WIDTH);
        float x = (left + right - width) / HALF;

        if (x + width < 0 || top + BAR_HEIGHT < 0 || x > viewport.getWidth() || top > viewport.getHeight()) {
            return;
        }

        this.statusBar.draw(this.canvas, x, top, width, BAR_HEIGHT, combat.getHitPoints(), combat.getMaximumHitPoints(),
                            this.statusBar.findHitPointColor(combat.getHitPoints(), combat.getMaximumHitPoints()), this.statusBar.getEmptyColor());

        if (selected && this.energy != null && this.energy.getMaximumEnergy(unit.getUnit()) > 0) {
            this.statusBar.draw(this.canvas, x, top + BAR_HEIGHT + BAR_SPACING, width, BAR_HEIGHT, this.energy.getEnergy(unit.getUnit()),
                                this.energy.getMaximumEnergy(unit.getUnit()), ENERGY_COLOR, this.statusBar.getEmptyColor());
        }
    }

    /**
     * Draws the bar of the time a cloud has left, centred on the cloud.
     */
    private void drawCloudBar(@NotNull ViewTransform viewport, @NotNull UnitView cloud, int remaining, int duration) {
        float centerX = viewport.worldToScreenX(cloud.getX(), cloud.getY());
        float centerY = viewport.worldToScreenY(cloud.getX(), cloud.getY());
        float x = centerX - CLOUD_BAR_WIDTH / HALF;

        if (duration <= 0 || x + CLOUD_BAR_WIDTH < 0 || centerY + BAR_HEIGHT < 0 || x > viewport.getWidth() || centerY > viewport.getHeight()) {
            return;
        }

        this.statusBar.draw(this.canvas, x, centerY, CLOUD_BAR_WIDTH, BAR_HEIGHT, remaining, duration, TIME_COLOR, this.statusBar.getEmptyColor());
    }
}
