package org.fogofwarlabs.sc4j.smogfront.editor.ui;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Shows a row of icon buttons with tooltips, in groups split by thin lines: commands that run on a click, and switches or tools that show
 * whether they are on in the accent colour. A button whose command cannot run shows dimmed and does nothing.
 */
public final class ToolBar extends EditorWidget {
    private static final @NotNull BooleanSupplier NEVER = () -> false;
    private static final @NotNull BooleanSupplier ALWAYS = () -> true;

    private static final float SEPARATOR_WIDTH = 9;
    private static final float SEPARATOR_INSET = 4;
    private static final float BUTTON_GAP = 2;
    private static final float HALF = 0.5f;

    private static final class Item {
        private final @Nullable Supplier<@NotNull String> icon;
        private final @NotNull String tooltip;
        private final @NotNull Runnable action;
        private final @NotNull BooleanSupplier active;
        private final @NotNull BooleanSupplier enabled;
        private final @Nullable Supplier<@NotNull List<@NotNull MenuItem>> menu;

        private float left;

        private Item(@Nullable Supplier<@NotNull String> icon, @NotNull String tooltip, @NotNull Runnable action, @NotNull BooleanSupplier active,
                     @NotNull BooleanSupplier enabled, @Nullable Supplier<@NotNull List<@NotNull MenuItem>> menu) {
            this.icon    = icon;
            this.tooltip = tooltip;
            this.action  = action;
            this.active  = active;
            this.enabled = enabled;
            this.menu    = menu;

            this.left = 0;
        }


        private boolean isSeparator() {
            return this.icon == null;
        }
    }


    private final @NotNull List<@NotNull Item> items;

    private int hovered;
    private int pressed;

    /**
     * Creates an empty {@link ToolBar} instance.
     *
     * @param skin the skin
     */
    public ToolBar(@NotNull EditorSkin skin) {
        super(skin);

        this.items = new ArrayList<>();

        this.hovered = -1;
        this.pressed = -1;
    }


    /**
     * @return {@code true} if the widget takes presses, {@code false} otherwise
     */
    @Override
    public boolean isPressable() {
        return true;
    }


    /**
     * Adds a command button.
     *
     * @param icon    the name of the icon
     * @param tooltip the tooltip
     * @param action  the command
     * @param enabled whether the command can run
     */
    public void addButton(@NotNull String icon, @NotNull String tooltip, @NotNull Runnable action, @NotNull BooleanSupplier enabled) {
        this.items.add(new Item(() -> icon, tooltip, action, NEVER, enabled, null));
        this.placeItems();
    }

    /**
     * Adds a button that shows whether it is on: a tool or a switch.
     *
     * @param icon    the name of the icon
     * @param tooltip the tooltip
     * @param action  the command
     * @param active  whether the button shows as on
     */
    public void addToggle(@NotNull String icon, @NotNull String tooltip, @NotNull Runnable action, @NotNull BooleanSupplier active) {
        this.items.add(new Item(() -> icon, tooltip, action, active, ALWAYS, null));
        this.placeItems();
    }

    /**
     * Adds a button that opens a menu under it, such as the choices of a setting; its icon can follow the chosen one. The menu works in an
     * {@link EditorLayer} with a menu stack.
     *
     * @param icon    gives the name of the icon at each drawing
     * @param tooltip the tooltip
     * @param menu    gives the entries of the menu when it opens
     * @param active  tells whether the button shows as switched on
     */
    public void addMenu(@NotNull Supplier<@NotNull String> icon, @NotNull String tooltip, @NotNull Supplier<@NotNull List<@NotNull MenuItem>> menu,
                        @NotNull BooleanSupplier active) {
        this.items.add(new Item(icon, tooltip, () -> {
        }, active, ALWAYS, menu));
        this.placeItems();
    }

    /**
     * Adds a line between two groups of buttons.
     */
    public void addSeparator() {
        this.items.add(new Item(null, "", () -> {
        }, NEVER, NEVER, null));
        this.placeItems();
    }

    /**
     * Called after the bounds changed: lays out the buttons.
     */
    @Override
    protected void onBoundsChanged() {
        this.placeItems();
    }

    private void placeItems() {
        EditorSkin skin = this.getSkin();
        float left = skin.getPadding();

        for (Item item : this.items) {
            item.left = left;
            left += item.isSeparator() ? skin.of(SEPARATOR_WIDTH) : skin.getToolButtonSize() + skin.of(BUTTON_GAP);
        }
    }

    private int findItem(float x, float y) {
        EditorSkin skin = this.getSkin();
        float size = skin.getToolButtonSize();
        float top = (this.getHeight() - size) * HALF;

        if (y < top || y >= top + size) {
            return -1;
        }

        for (int index = 0; index < this.items.size(); index++) {
            Item item = this.items.get(index);

            if (!item.isSeparator() && x >= item.left && x < item.left + size) {
                return index;
            }
        }

        return -1;
    }

    /**
     * Finds the tooltip at a point: the tooltip of the whole widget.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return the tooltip, or {@code null} for none
     */
    @Override
    public @Nullable String findTooltip(float x, float y) {
        int index = this.findItem(x, y);

        return index >= 0 ? this.items.get(index).tooltip : null;
    }

    /**
     * Called when the pointer moves over the widget while it is hovered and holds no press.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     */
    @Override
    protected void onPointerMoved(float x, float y) {
        this.hovered = this.findItem(x, y);
    }

    /**
     * Called when a left press goes to the widget.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if the press itself activates the widget (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onPressed(float x, float y) {
        int index = this.findItem(x, y);

        this.pressed = index >= 0 && this.items.get(index).enabled.getAsBoolean() ? index : -1;

        return false;
    }

    /**
     * Called when the press of the widget is released, on the widget or elsewhere: a release on the pressed button runs its command or opens its
     * menu.
     *
     * @param x      the x relative to the widget
     * @param y      the y relative to the widget
     * @param inside {@code true} if the release lies on the widget (a press there would go to it), {@code false} if it lies elsewhere
     * @return {@code true} if a release on the widget activates it (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onReleased(float x, float y, boolean inside) {
        int index = this.pressed;

        this.pressed = -1;

        if (index >= 0 && index == this.findItem(x, y) && this.items.get(index).enabled.getAsBoolean()) {
            Item item = this.items.get(index);
            Supplier<List<MenuItem>> menu = item.menu;

            if (menu != null && this.findLayer() instanceof EditorLayer layer) {
                layer.showMenu(menu.get(), layer.getX() + this.getLeft() + item.left,
                               layer.getY() + this.getTop() + (this.getHeight() + this.getSkin().getToolButtonSize()) * HALF);
            } else {
                item.action.run();
            }
        }

        return false;
    }

    /**
     * Called when the layer drops the press of the widget without a release: the pressed button lets go.
     */
    @Override
    protected void onPressCancelled() {
        this.pressed = -1;
    }

    /**
     * Draws the widget itself, without its children: the fill of the bar, a line under it, the separators and the buttons, a hovered
     * button on a lighter fill and an active one framed in the accent colour.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        EditorSkin skin = this.getSkin();
        float height = this.getHeight();
        float size = skin.getToolButtonSize();
        float iconSize = skin.getIconSize();
        float top = Math.round(y + (height - size) * HALF);
        boolean hovering = this.isHovered();

        canvas.fillRectangle(x, y, this.getWidth(), height, EditorSkin.BAR);
        skin.drawLineAcross(canvas, x, y + height - skin.getLine(), this.getWidth());

        for (int index = 0; index < this.items.size(); index++) {
            Item item = this.items.get(index);
            float left = x + item.left;
            Supplier<String> iconSource = item.icon;

            if (iconSource == null) {
                skin.drawLineDown(canvas, Math.round(left + skin.of(SEPARATOR_WIDTH) * HALF), top + skin.of(SEPARATOR_INSET),
                                  size - skin.of(2 * SEPARATOR_INSET));

                continue;
            }

            boolean enabled = item.enabled.getAsBoolean();
            boolean active = item.active.getAsBoolean();

            if (index == this.pressed) {
                canvas.fillRectangle(left, top, size, size, EditorSkin.PRESSED);
            } else if (active) {
                canvas.fillRectangle(left, top, size, size, EditorSkin.ACCENT_FILL);
            } else if (hovering && index == this.hovered && enabled) {
                canvas.fillRectangle(left, top, size, size, EditorSkin.HOVER);
            }

            if (active) {
                skin.drawFrame(canvas, left, top, size, size, skin.getLine(), EditorSkin.ACCENT);
            }

            int color = !enabled ? EditorSkin.TEXT_MUTED : active ? EditorSkin.ACCENT : EditorSkin.TEXT;

            skin.drawIcon(canvas, iconSource.get(), left + (size - iconSize) * HALF, top + (size - iconSize) * HALF, iconSize, color);
        }
    }
}
