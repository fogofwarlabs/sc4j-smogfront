package org.fogofwarlabs.sc4j.smogfront.editor.ui;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Shows the chosen one of a list of options in a field with a small arrow; a click opens the options as a menu under the field, and choosing
 * one reports its index. The field works in an {@link EditorLayer} with a menu stack.
 */
public final class ChoiceField extends EditorWidget {
    private static final float ARROW_WIDTH = 16;
    private static final float HALF = 0.5f;

    private final @NotNull IntConsumer chosen;

    private @NotNull List<@NotNull String> options;
    private int selection;
    private @NotNull String placeholder;

    /**
     * Creates a {@link ChoiceField} instance.
     *
     * @param skin      the skin
     * @param options   the texts of the options
     * @param selection the index of the chosen option, or {@code -1} for none
     * @param chosen    takes the index of the option the person chooses
     */
    public ChoiceField(@NotNull EditorSkin skin, @NotNull List<@NotNull String> options, int selection, @NotNull IntConsumer chosen) {
        super(skin);

        this.chosen = chosen;

        this.options     = List.copyOf(options);
        this.selection   = selection;
        this.placeholder = "";
    }


    /**
     * Sets the text the field shows while no option is chosen, such as for the values of several items that differ.
     *
     * @param placeholder the text
     */
    public void setPlaceholder(@NotNull String placeholder) {
        this.placeholder = placeholder;
    }

    /**
     * @return the index of the chosen option, or {@code -1} for none
     */
    public int getSelection() {
        return this.selection;
    }

    /**
     * Sets the options and the chosen one without reporting it.
     *
     * @param options   the texts of the options
     * @param selection the index of the chosen option, or {@code -1} for none
     */
    public void setOptions(@NotNull List<@NotNull String> options, int selection) {
        this.options   = List.copyOf(options);
        this.selection = selection;
    }

    /**
     * @return {@code true} if the widget takes presses, {@code false} otherwise
     */
    @Override
    public boolean isPressable() {
        return true;
    }


    /**
     * Called when a left press goes to the widget: opens the options as a menu under the field.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if the press itself activates the widget (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onPressed(float x, float y) {
        UiLayer layer = this.findLayer();

        if (!(layer instanceof EditorLayer editorLayer) || this.options.isEmpty()) {
            return false;
        }

        List<MenuItem> items = new ArrayList<>();

        for (int index = 0; index < this.options.size(); index++) {
            int chosenIndex = index;

            items.add(MenuItem.ofSwitch(this.options.get(index), () -> chosenIndex == this.selection, () -> {
                this.selection = chosenIndex;
                this.chosen.accept(chosenIndex);
            }));
        }

        PopupMenu menu = editorLayer.showMenu(items, layer.getX() + this.getLeft(), layer.getY() + this.getTop() + this.getHeight());

        if (menu != null && menu.getWidth() < this.getWidth()) {
            menu.setBounds(menu.getX(), menu.getY(), this.getWidth(), menu.getHeight());
        }

        return false;
    }

    /**
     * Called when the press of the widget is released, on the widget or elsewhere. The widget no longer holds the press ({@link #isPressed}).
     *
     * @param x      the x relative to the widget
     * @param y      the y relative to the widget
     * @param inside {@code true} if the release lies on the widget (a press there would go to it), {@code false} if it lies elsewhere
     * @return {@code true} if a release on the widget activates it (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onReleased(float x, float y, boolean inside) {
        return false;
    }

    /**
     * Draws the widget itself, without its children.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        EditorSkin skin = this.getSkin();
        float width = this.getWidth();
        float height = this.getHeight();
        float arrow = skin.of(ARROW_WIDTH);
        boolean enabled = this.isEnabled();
        boolean chosenOption = this.selection >= 0 && this.selection < this.options.size();
        String text = chosenOption ? this.options.get(this.selection) : this.placeholder;
        int color = !enabled || !chosenOption ? EditorSkin.TEXT_MUTED : EditorSkin.TEXT;

        skin.drawBox(canvas, x, y, width, height, this.isHovered() && enabled ? EditorSkin.HOVER : EditorSkin.FIELD, EditorSkin.LINE);
        skin.drawText(canvas, text, x + skin.getPadding(), y, width - skin.getPadding() - arrow, height, color);
        skin.drawDownArrow(canvas, x + width - arrow * HALF, y + height * HALF, enabled ? EditorSkin.TEXT_SECONDARY : EditorSkin.TEXT_MUTED);
    }
}
