package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.client.camera.Camera;
import org.fogofwarlabs.sc4j.engine.client.command.EditableSelection;
import org.fogofwarlabs.sc4j.engine.client.hud.HudIcons;
import org.fogofwarlabs.sc4j.engine.client.hud.HudStyles;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Button;
import org.fogofwarlabs.sc4j.engine.client.ui.Tooltip;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Icon;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.DrawUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceThemeUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows the number of idle workers of the viewed player on a button of the game's HUD: the picture of the worker's type with the number at
 * its bottom right in the heading font at the interface scale of the theme ({@link InterfaceScale}). The button shows only while a worker
 * idles.
 * <p>
 * A worker idles while it is complete and has no order or the idle order of its type ({@link UnitProperties#IDLE_ORDER}). A press on the
 * button, like the key of the game's shell, selects the next idle worker alone and centres the camera on it ({@link #selectNext}): the
 * worker after the one selected last, in the order of the game's units.
 */
public final class IdleWorkerButton extends Widget {
    private static final float COUNT_INSET = 5;
    private static final float SHADOW_OFFSET = 1;

    private final @NotNull GameView view;
    private final @NotNull EditableSelection selection;
    private final @NotNull Camera camera;

    private final @NotNull TypeTable<UnitType> unitTypes;
    private final @NotNull GameTexts texts;

    private final @NotNull Tooltip tooltip;
    private final @NotNull StringBuilder text;

    private final @NotNull List<@NotNull Unit> idle;
    private @Nullable Unit last;

    /**
     * Creates an {@link IdleWorkerButton} instance that counts no worker until its first {@link #update}.
     *
     * @param view      the read-only view of the game
     * @param selection the selection a press changes
     * @param camera    the camera a press centres
     * @param unitTypes the unit types of the game, which tell the workers and their idle orders
     * @param texts     the game's texts
     * @param font      the font of the tooltip, at the HUD's interface scale
     */
    public IdleWorkerButton(@NotNull GameView view, @NotNull EditableSelection selection, @NotNull Camera camera,
                            @NotNull TypeTable<UnitType> unitTypes, @NotNull GameTexts texts, @NotNull Font font) {
        this.view      = view;
        this.selection = selection;
        this.camera    = camera;

        this.unitTypes = unitTypes;
        this.texts     = texts;

        this.tooltip = new Tooltip(font);
        this.text    = new StringBuilder();

        this.idle = new ArrayList<>();
        this.last = null;
    }

    /**
     * @return the number of idle workers of the viewed player at the last {@link #update}
     */
    public int getCount() {
        return this.idle.size();
    }

    /**
     * Returns whether the widget itself is visible, regardless of its parents.
     *
     * @return {@code true} if a worker of the viewed player idles, {@code false} otherwise
     */
    @Override
    public boolean isVisible() {
        return !this.idle.isEmpty();
    }

    /**
     * Returns whether the widget takes presses of every pointer button on it; such presses do not reach what lies under its layer. The default
     * is {@code false}.
     *
     * @return {@code true} always: the button takes every press on it
     */
    @Override
    public boolean isSolid() {
        return true;
    }

    /**
     * @return {@code true} always: the button takes presses
     */
    @Override
    public boolean isPressable() {
        return true;
    }


    /**
     * Finds the idle workers of the viewed player again, in the order of the game's units.
     */
    public void update() {
        Player player = this.view.findViewedPlayer();
        List<Unit> units = this.view.getUnits();

        this.idle.clear();

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);
            UnitType type = unitView.findType();
            OrderType order = unitView.findOrderType();

            if (player != null && type != null && unitView.findOwner() == player && unit.isComplete() && unitView.isPlaced() &&
                this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.WORKER) &&
                (order == null || order == this.unitTypes.get(UnitProperties.IDLE_ORDER, type))) {
                this.idle.add(unit);
            }
        }
    }

    /**
     * Selects the next idle worker alone and centres the camera on it: the worker after the one this method selected last, or the first.
     *
     * @return {@code true} if a worker idles, {@code false} otherwise
     */
    public boolean selectNext() {
        this.update();

        if (this.idle.isEmpty()) {
            return false;
        }

        Unit next = this.idle.get((this.idle.indexOf(this.last) + 1) % this.idle.size());
        UnitView unitView = this.view.getUnitView(next);

        this.last = next;
        this.selection.select(next);
        this.camera.centerOn(unitView.getX(), unitView.getY());

        return true;
    }

    /**
     * Called when a left press goes to the widget.
     * <p>
     * Selects the next idle worker ({@link #selectNext}).
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if a worker idles (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onPressed(float x, float y) {
        return this.selectNext();
    }

    /**
     * Draws the widget itself, without its children: the theme's command button box, the picture of the type of the first idle worker and
     * the number of idle workers.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        UnitView first = this.view.getUnitView(this.idle.getFirst());
        UnitType type = first.findType();
        Player owner = first.findOwner();
        Icon icon = type != null ? theme.get(HudStyles.ICONS).find(HudIcons.UNIT, type) : null;
        float inset = theme.getSize(Button.ICON_INSET);

        theme.get(HudStyles.BUTTON).findStyle(true, this.isPressed(), this.isHovered()).draw(canvas, x, y, this.getWidth(), this.getHeight());

        if (icon != null) {
            icon.draw(canvas, x + inset, y + inset, this.getWidth() - 2 * inset, this.getHeight() - 2 * inset,
                      owner != null ? this.view.getPlayerView(owner).getColor() : 0, PictureRenderer.OPAQUE_WHITE);
        }

        this.text.setLength(0);
        this.text.append(this.idle.size());

        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(InterfaceThemeUtils.HEADING_FONT);
        float countInset = scale.of(COUNT_INSET);

        DrawUtils.drawRight(canvas, font, this.text, x + this.getWidth() - countInset, y + this.getHeight() - countInset - font.getLineHeight(),
                            scale.of(SHADOW_OFFSET), PaletteUtils.TEXT);
    }

    /**
     * Draws the part of the widget shown over all widgets of its layer; called after every widget is drawn: the tooltip over the hovered
     * button.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawOverlay(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        if (!this.isHovered() || this.idle.isEmpty()) {
            return;
        }

        this.tooltip.clear();
        this.tooltip.addLine(this.texts.get(GameText.IDLE_WORKERS), theme.getColor(HudStyles.TEXT_COLOR));
        this.tooltip.draw(canvas, theme, x, y, y + this.getHeight());
    }
}
