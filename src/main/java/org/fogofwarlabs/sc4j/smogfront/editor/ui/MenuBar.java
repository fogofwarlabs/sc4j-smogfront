package org.fogofwarlabs.sc4j.smogfront.editor.ui;

import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayerStack;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Shows the menus of a window as titles in a bar. A click on a title opens its menu under it ({@link PopupMenu}); while a menu is open, the
 * pointer on another title opens that menu instead, and a click on the open title closes it. The entries of a menu are asked for each time
 * it opens, so they show the current state.
 */
public final class MenuBar extends EditorWidget {
    private static final class Menu {
        private final @NotNull String title;
        private final @NotNull Supplier<@NotNull List<@NotNull MenuItem>> items;

        private float left;
        private float width;

        private Menu(@NotNull String title, @NotNull Supplier<@NotNull List<@NotNull MenuItem>> items) {
            this.title = title;
            this.items = items;

            this.left  = 0;
            this.width = 0;
        }
    }


    private final @NotNull UiLayerStack stack;
    private final @NotNull List<@NotNull Menu> menus;

    private int open;
    private int closedByPress;
    private @Nullable PopupMenu popup;

    /**
     * Creates an empty {@link MenuBar} instance.
     *
     * @param skin  the skin
     * @param stack the layer stack the menus show on
     */
    public MenuBar(@NotNull EditorSkin skin, @NotNull UiLayerStack stack) {
        super(skin);

        this.stack = stack;
        this.menus = new ArrayList<>();

        this.open          = -1;
        this.closedByPress = -1;
        this.popup         = null;
    }


    /**
     * @return {@code true} if the widget takes presses, {@code false} otherwise
     */
    @Override
    public boolean isPressable() {
        return true;
    }


    /**
     * Adds a menu at the end of the bar.
     *
     * @param title the title
     * @param items gives the entries each time the menu opens
     */
    public void addMenu(@NotNull String title, @NotNull Supplier<@NotNull List<@NotNull MenuItem>> items) {
        this.menus.add(new Menu(title, items));
        this.placeTitles();
    }

    /**
     * Closes the open menu, if any.
     */
    public void closeMenu() {
        PopupMenu current = this.popup;

        if (current != null) {
            current.close();
        }
    }

    /**
     * Called after the bounds changed: lays out the titles.
     */
    @Override
    protected void onBoundsChanged() {
        this.placeTitles();
    }

    private void placeTitles() {
        EditorSkin skin = this.getSkin();
        float left = skin.getGap();

        for (Menu menu : this.menus) {
            menu.left  = left;
            menu.width = Math.round(skin.measure(menu.title) + 2 * skin.getPadding() + skin.getGap());
            left += menu.width;
        }
    }

    /**
     * Called when a left press goes to the widget: opens the menu of the title under the pointer.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if the press itself activates the widget (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onPressed(float x, float y) {
        int index = this.findMenu(x);

        if (index >= 0 && index != this.closedByPress) {
            this.openMenu(index);
        }

        this.closedByPress = -1;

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

    private int findMenu(float x) {
        for (int index = 0; index < this.menus.size(); index++) {
            Menu menu = this.menus.get(index);

            if (x >= menu.left && x < menu.left + menu.width) {
                return index;
            }
        }

        return -1;
    }

    private void openMenu(int index) {
        UiLayer layer = this.findLayer();

        if (layer == null) {
            return;
        }

        Menu menu = this.menus.get(index);
        EditorSkin skin = this.getSkin();
        float x = layer.getX() + this.getLeft() + menu.left;
        float y = layer.getY() + this.getTop() + this.getHeight();
        PopupMenu shown = PopupMenu.show(skin, this.stack, menu.items.get(), x, y, layer.getSurfaceWidth(), layer.getSurfaceHeight(), () -> {
            if (this.open == index) {
                this.open  = -1;
                this.popup = null;
            }
        });

        this.open  = index;
        this.popup = shown;

        shown.setOutsideHandler(event -> this.handleOutside(event, index));
    }

    private boolean handleOutside(@NotNull InputEvent event, int openIndex) {
        UiLayer layer = this.findLayer();

        if (layer == null) {
            return false;
        }

        float x = event.getX() - layer.getX() - this.getLeft();
        float y = event.getY() - layer.getY() - this.getTop();
        int index = y >= 0 && y < this.getHeight() ? this.findMenu(x) : -1;

        if (event.getType() == InputEvent.Type.BUTTON_PRESSED) {
            this.closedByPress = index == openIndex ? index : -1;

            if (index >= 0 && index != openIndex) {
                this.openMenu(index);
            }

            return index >= 0;
        }

        if (event.getType() == InputEvent.Type.POINTER_MOVED && index >= 0 && index != openIndex) {
            this.closeMenu();
            this.openMenu(index);

            return true;
        }

        return false;
    }

    /**
     * Draws the widget itself, without its children: the fill of the bar, a line under it, and the titles, the open one on a lighter fill.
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

        canvas.fillRectangle(x, y, this.getWidth(), height, EditorSkin.BAR);
        skin.drawLineAcross(canvas, x, y + height - skin.getLine(), this.getWidth());

        for (int index = 0; index < this.menus.size(); index++) {
            Menu menu = this.menus.get(index);

            if (index == this.open) {
                canvas.fillRectangle(x + menu.left, y, menu.width, height - skin.getLine(), EditorSkin.PRESSED);
            }

            skin.drawCenteredText(canvas, menu.title, x + menu.left, y, menu.width, height, EditorSkin.TEXT);
        }
    }
}
