package org.fogofwarlabs.sc4j.smogfront.editor.ui;

import org.fogofwarlabs.sc4j.engine.client.input.KeyModifier;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Holds the parts every widget of the editor shares: the skin it draws with and a tooltip.
 */
public abstract class EditorWidget extends Widget implements TooltipSource {
    private final @NotNull EditorSkin skin;
    private @Nullable String tooltip;

    /**
     * Creates an {@link EditorWidget} instance without a tooltip.
     *
     * @param skin the skin
     */
    protected EditorWidget(@NotNull EditorSkin skin) {
        this.skin    = skin;
        this.tooltip = null;
    }


    /**
     * @return the skin
     */
    public final @NotNull EditorSkin getSkin() {
        return this.skin;
    }

    /**
     * Sets the tooltip of the whole widget.
     *
     * @param tooltip the tooltip, or {@code null} for none
     */
    public final void setTooltip(@Nullable String tooltip) {
        this.tooltip = tooltip;
    }

    /**
     * @return {@code true} if the shift key is held in the widget's layer, {@code false} otherwise
     */
    protected final boolean isShiftDown() {
        return this.findLayer() != null && KeyModifier.SHIFT.isIn(this.findLayer().getModifiers());
    }

    /**
     * @return {@code true} if the control key is held in the widget's layer, {@code false} otherwise
     */
    protected final boolean isControlDown() {
        return this.findLayer() != null && KeyModifier.CONTROL.isIn(this.findLayer().getModifiers());
    }


    /**
     * Finds the tooltip at a point of the widget: the tooltip of the whole widget.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return the tooltip, or {@code null} for none
     */
    @Override
    public @Nullable String findTooltip(float x, float y) {
        return this.tooltip;
    }
}
