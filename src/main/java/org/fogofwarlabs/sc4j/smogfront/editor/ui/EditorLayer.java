package org.fogofwarlabs.sc4j.smogfront.editor.ui;

import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.input.PointerButton;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayerStack;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Holds a widget tree of the editor in the editor's look: the workspace, a dialog or a window. When the pointer rests on a widget that gives a
 * tooltip ({@link TooltipSource}) for {@value #TOOLTIP_DELAY} milliseconds, the layer shows the tooltip under the pointer over all its widgets.
 * A right press on a widget that gives a context menu ({@link ContextMenuSource}), or on one inside it, opens that menu on the layer's menu
 * stack ({@link #setMenuStack}).
 */
public class EditorLayer extends UiLayer {
    /**
     * The milliseconds the pointer rests on a widget before its tooltip shows.
     */
    public static final long TOOLTIP_DELAY = 450;

    private static final float POINTER_GAP = 18;

    private final @NotNull EditorSkin skin;

    private @Nullable UiLayerStack menuStack;

    private float pointerX;
    private float pointerY;

    private long restStart;
    private @Nullable Widget restWidget;

    /**
     * Creates an empty {@link EditorLayer} instance.
     *
     * @param name  the name of the layer, for diagnostics
     * @param skin  the skin
     * @param modal {@code true} if the layer takes all input while on a stack
     */
    public EditorLayer(@NotNull String name, @NotNull EditorSkin skin, boolean modal) {
        super(name, skin.getTheme(), modal);

        this.skin = skin;

        this.menuStack = null;

        this.pointerX = 0;
        this.pointerY = 0;

        this.restStart  = 0;
        this.restWidget = null;
    }


    /**
     * @return the skin
     */
    public final @NotNull EditorSkin getSkin() {
        return this.skin;
    }

    /**
     * Sets the layer stack the layer's menus show on.
     *
     * @param stack the stack, normally the client's layer stack
     */
    public final void setMenuStack(@Nullable UiLayerStack stack) {
        this.menuStack = stack;
    }


    /**
     * Handles an input event whose pointer position is relative to the layer's surface, as the engine layer does. The layer also keeps the pointer
     * position for the tooltip and opens the context menu of the widget under a right press.
     *
     * @param event the event
     * @return {@code true} if the layer used the event, {@code false} otherwise
     */
    @Override
    public boolean handleInput(@NotNull InputEvent event) {
        if (event.hasPosition()) {
            this.pointerX = event.getX() - this.getX();
            this.pointerY = event.getY() - this.getY();
        }

        if (event.getType() == InputEvent.Type.BUTTON_PRESSED || event.getType() == InputEvent.Type.WHEEL_SCROLLED) {
            this.restStart = Long.MAX_VALUE;
        }

        if (event.getType() == InputEvent.Type.BUTTON_PRESSED && event.findButton() == PointerButton.RIGHT && this.openContextMenu(event)) {
            return true;
        }

        return super.handleInput(event);
    }

    /**
     * Opens the context menu of the widget under a right press, if it gives one.
     */
    private boolean openContextMenu(@NotNull InputEvent event) {
        float x = event.getX() - this.getX();
        float y = event.getY() - this.getY();
        Widget widget = this.findWidgetAt(x, y);

        for (Widget current = widget; current != null && current != this; current = current.findParent()) {
            if (current instanceof ContextMenuSource source) {
                List<MenuItem> items = source.findContextMenu(x - current.getLeft(), y - current.getTop());

                if (items == null || items.isEmpty()) {
                    return false;
                }

                this.showMenu(items, event.getX(), event.getY());

                return true;
            }
        }

        return false;
    }

    /**
     * Shows a menu at a point of the surface on the stack this layer shows on, or on the stack of the layer's owner when the layer is the root
     * of a scene ({@link #setMenuStack}).
     *
     * @param items the entries
     * @param x     the left edge on the surface
     * @param y     the top edge on the surface
     * @return the shown menu, or {@code null} if the layer has no stack for menus
     */
    public final @Nullable PopupMenu showMenu(@NotNull List<@NotNull MenuItem> items, float x, float y) {
        UiLayerStack stack = this.menuStack;

        if (stack == null) {
            return null;
        }

        return PopupMenu.show(this.skin, stack, items, x, y, this.getSurfaceWidth(), this.getSurfaceHeight());
    }

    /**
     * Draws the layer's widgets in drawing order at the layer's position, then the parts shown over all widgets, in the layer's theme, and, when the
     * pointer has rested on a widget long enough, its tooltip.
     *
     * @param canvas the canvas that draws, between its {@link Canvas#begin} and {@link Canvas#end}
     */
    @Override
    public void draw(@NotNull Canvas canvas) {
        super.draw(canvas);

        Widget hovered = this.findHovered();
        long now = System.currentTimeMillis();

        if (hovered != this.restWidget) {
            this.restWidget = hovered;
            this.restStart  = now;

            return;
        }

        if (!(hovered instanceof TooltipSource source) || this.hasPressedWidget() || now - this.restStart < TOOLTIP_DELAY) {
            return;
        }

        String tooltip = source.findTooltip(this.pointerX - hovered.getLeft(), this.pointerY - hovered.getTop());

        if (tooltip != null && !tooltip.isEmpty()) {
            this.drawTooltip(canvas, tooltip);
        }
    }

    private void drawTooltip(@NotNull Canvas canvas, @NotNull String tooltip) {
        EditorSkin current = this.skin;
        float padding = current.getPadding();
        float width = current.measure(tooltip) + 2 * padding;
        float height = current.getRowHeight();
        float left = Math.min(this.getX() + this.pointerX, this.getSurfaceWidth() - width - 1);
        float top = this.getY() + this.pointerY + current.of(POINTER_GAP);

        if (top + height > this.getSurfaceHeight()) {
            top = this.getY() + this.pointerY - height - current.getGap();
        }

        current.drawBox(canvas, Math.round(left), Math.round(top), width, height, EditorSkin.TOOLTIP, EditorSkin.TEXT_MUTED);
        current.drawText(canvas, tooltip, Math.round(left) + padding, Math.round(top), width, height, EditorSkin.TEXT);
    }
}
