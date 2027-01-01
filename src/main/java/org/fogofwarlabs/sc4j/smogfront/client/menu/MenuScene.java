package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.client.cursor.CursorContext;
import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.input.Key;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.mod.ModContext;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Shows one menu of the game over the living backdrop of the menus: the menu's layer, built when the scene opens and again when the surface
 * changes the scale of the menus ({@link InterfaceScale}), at the centre of the surface unless the menu places it elsewhere. The menu comes in
 * from the smog: for {@value #TRANSITION_TIME} milliseconds after it opens, its layer slides up into place while a veil of smog over the whole
 * surface clears.
 * <p>
 * The widgets of the menu play the interface sounds, the music is that of the menus, the pointer is the pointer cursor of the game's skin, and
 * the keys work the menu: Tab and the down key move the focus on, the up key moves it back, Enter runs the focused or the default button and
 * Escape the cancel button.
 */
public abstract class MenuScene implements ClientScene {
    /**
     * The milliseconds a menu takes to come in.
     */
    public static final float TRANSITION_TIME = 260;

    private static final float SLIDE = 24;
    private static final float VEIL_ALPHA = 0.85f;
    private static final float DEFAULT_SHADE = 0.4f;
    private static final float HALF = 0.5f;

    private static final long NOT_OPENED = Long.MIN_VALUE;

    /**
     * Returns the share of a transition that has passed, eased out.
     *
     * @param elapsed  the milliseconds since the transition started
     * @param duration the milliseconds the transition takes
     * @return the eased share, {@code 0} at the start to {@code 1} at the end
     */
    public static float ease(float elapsed, float duration) {
        float share = Math.max(0, Math.min(1, elapsed / duration));
        float rest = 1 - share;

        return 1 - rest * rest * rest;
    }


    private final @NotNull SmogfrontClient shared;
    private final ModContext.@NotNull LocaleListener localeListener;

    private @Nullable UiLayer layer;
    private @NotNull InterfaceScale scale;
    private long openTime;

    /**
     * Creates a {@link MenuScene} instance that is not open.
     *
     * @param shared the shared services of the game's scenes
     */
    protected MenuScene(@NotNull SmogfrontClient shared) {
        this.shared         = shared;
        this.localeListener = locale -> this.rebuild();

        this.layer    = null;
        this.scale    = InterfaceScale.ONE;
        this.openTime = NOT_OPENED;
    }

    /**
     * @return the shared services of the game's scenes
     */
    public final @NotNull SmogfrontClient getShared() {
        return this.shared;
    }

    /**
     * @return the scale the menu is laid out at
     */
    public final @NotNull InterfaceScale getScale() {
        return this.scale;
    }

    /**
     * @return the theme of the menus at the scale the menu is laid out at
     */
    public final @NotNull Theme getTheme() {
        return this.shared.getMenuSkin().getTheme(this.scale);
    }

    /**
     * @return the milliseconds since the menu opened
     */
    public final float getOpenTime() {
        return this.openTime == NOT_OPENED ? 0 : this.shared.getMenuSkin().getTime() - this.openTime;
    }

    /**
     * Returns the layer of the open menu.
     *
     * @return the layer
     * @throws IllegalStateException if the scene is not open
     */
    public final @NotNull UiLayer requireLayer() {
        UiLayer current = this.layer;

        if (current == null) {
            throw Exceptions.newIllegalStateException("The menu is not open.");
        }

        return current;
    }

    /**
     * Returns the logical width the scene needs to show whole.
     * <p>
     * It is the width of the menus' own layout.
     *
     * @return the logical width the scene needs
     */
    @Override
    public int getMinimumWidth() {
        return InterfaceScale.BASE_WIDTH;
    }

    /**
     * Returns the logical height the scene needs to show whole.
     * <p>
     * It is the height of the menus' own layout.
     *
     * @return the logical height the scene needs
     */
    @Override
    public int getMinimumHeight() {
        return InterfaceScale.BASE_HEIGHT;
    }


    /**
     * Creates the layer of the menu with its widgets and their handlers at the scale of the menu; called each time the scene opens and when the
     * scale or the language changes.
     *
     * @return the layer
     * @implSpec Uses {@link #getScale} and {@link #getTheme}, and keeps what the person chose outside the layer, so that a new layer shows it.
     */
    protected abstract @NotNull UiLayer createLayer();

    /**
     * Returns how much the backdrop behind the menu is darkened.
     *
     * @return the shade, {@code 0} (not at all) to {@code 1}
     * @implSpec Returns {@value #DEFAULT_SHADE}.
     */
    protected float getShade() {
        return DEFAULT_SHADE;
    }

    /**
     * Draws what lies behind the menu over the whole surface.
     *
     * @param surface the surface
     * @throws IOException if a resource cannot be read
     * @implSpec Draws the living backdrop of the menus, darkened by {@link #getShade}.
     */
    protected void drawBackground(@NotNull Canvas surface) throws IOException {
        this.shared.getMenuSkin().drawBackdrop(surface, this.scale, this.getShade());
    }

    /**
     * Places the layer of the menu on the surface before it is drawn.
     *
     * @param surface the surface
     * @param menu    the layer of the menu
     * @throws IOException if a resource the placement measures cannot be read
     * @implSpec Places the layer at the centre of the surface.
     */
    protected void placeLayer(@NotNull Canvas surface, @NotNull UiLayer menu) throws IOException {
        menu.setPosition((surface.getWidth() - menu.getWidth()) * HALF, (surface.getHeight() - menu.getHeight()) * HALF);
    }

    /**
     * Draws what shows between the background and the placed layer of the menu.
     *
     * @param surface the surface
     * @param menu    the placed layer of the menu
     * @throws IOException if a resource cannot be read
     * @implSpec Draws nothing.
     */
    protected void drawUnder(@NotNull Canvas surface, @NotNull UiLayer menu) throws IOException {
    }

    /**
     * Draws what shows over the layer of the menu.
     *
     * @param surface the surface
     * @param menu    the placed layer of the menu
     * @throws IOException if a resource cannot be read
     * @implSpec Draws nothing.
     */
    protected void drawOver(@NotNull Canvas surface, @NotNull UiLayer menu) throws IOException {
    }


    /**
     * Opens the scene and loads what it shows. A switcher calls it before the next {@link #update} each time it switches to the scene or covers a
     * scene with it, also when the scene is already open.
     * <p>
     * Takes the scale of the surface, creates the layer of the menu, binds the interface sounds to its widgets, shows the pointer cursor of the
     * game's skin, makes the track of the menus the music and starts the transition. Until the scene closes, the layer is built again when the
     * current locale of the run changes.
     *
     * @param context the client's shared services
     */
    @Override
    public void open(@NotNull SceneClient context) {
        ModContext run = context.getRun().getContext();

        this.scale    = InterfaceScale.of(context.getWidth(), context.getHeight());
        this.openTime = NOT_OPENED;

        run.removeLocaleListener(this.localeListener);
        run.addLocaleListener(this.localeListener);

        this.rebuild();
        this.shared.getSkin().getCursor().show(CursorContext.NORMAL, null);
        this.shared.getMusic().startMenu();
    }

    /**
     * Builds the layer of the menu again and binds the interface sounds to its widgets.
     */
    protected final void rebuild() {
        UiLayer created = this.createLayer();

        this.layer = created;

        this.shared.getSounds().bind(created.getController());
    }

    /**
     * Updates the scene at the supplied time.
     * <p>
     * Sets the time of the backdrop and the highlights, starts the transition at the first update after the scene opened, builds the layer
     * again when the surface changed the scale of the menus, and runs the music.
     *
     * @param time the client time in milliseconds
     */
    @Override
    public void update(long time) {
        SceneClient client = this.shared.getClient();
        InterfaceScale current = InterfaceScale.of(client.getWidth(), client.getHeight());

        this.shared.getMenuSkin().setTime(time);

        if (this.openTime == NOT_OPENED) {
            this.openTime = time;
        }

        if (!current.equals(this.scale) && this.layer != null) {
            this.scale = current;

            this.rebuild();
        }

        this.shared.getMusic().update();
    }

    /**
     * Draws the scene.
     * <p>
     * Draws the background over the whole surface, what the menu draws under its layer, the layer, what the menu draws over it and, while the
     * menu comes in, the veil of smog.
     *
     * @param surface the surface
     * @throws IOException if a resource the scene draws cannot be read
     */
    @Override
    public void draw(@NotNull Canvas surface) throws IOException {
        UiLayer current = this.requireLayer();
        float eased = ease(this.getOpenTime(), TRANSITION_TIME);

        this.drawBackground(surface);
        this.placeLayer(surface, current);
        current.setPosition(current.getX(), current.getY() + this.scale.of(SLIDE) * (1 - eased));
        this.drawUnder(surface, current);
        current.draw(surface);
        this.drawOver(surface, current);

        if (eased < 1) {
            surface.fillRectangle(0, 0, surface.getWidth(), surface.getHeight(),
                                  PaletteUtils.withAlpha(PaletteUtils.SMOG_DARK, VEIL_ALPHA * (1 - eased)));
        }
    }

    /**
     * Handles an input event while the scene is current and no layer over it took the event. A covered scene gets only the events the covering
     * scene hands on.
     * <p>
     * The layer of the menu takes the event first; the down key it does not use moves the focus to the next widget and the up key to the
     * previous one.
     *
     * @param event the event
     * @return {@code true} if the scene used the event, {@code false} otherwise
     */
    @Override
    public boolean handleInput(@NotNull InputEvent event) {
        UiLayer current = this.requireLayer();

        if (current.handleInput(event)) {
            return true;
        }

        if (event.getType() != InputEvent.Type.KEY_PRESSED && event.getType() != InputEvent.Type.KEY_REPEATED) {
            return false;
        }

        if (event.getKey() == Key.DOWN) {
            return current.focusNext();
        }

        if (event.getKey() == Key.UP) {
            return this.focusPrevious(current);
        }

        return false;
    }

    /**
     * Moves the focus of a layer to the widget before the focused one, around the widgets that take the focus.
     */
    private boolean focusPrevious(@NotNull UiLayer menu) {
        int focusable = 0;

        for (Widget widget : menu.getAllWidgets()) {
            if (widget.isFocusable() && widget.isInteractive()) {
                focusable++;
            }
        }

        boolean moved = false;

        for (int step = menu.findFocused() != null ? 1 : 0; step < focusable; step++) {
            moved = menu.focusNext() || moved;
        }

        return moved;
    }


    /**
     * Closes the scene and releases what it holds. A switcher closes a scene it opened when the scene is left or the switcher closes, and the
     * retained scene only when the switcher closes, also if it never opened it. It closes no other scene it never opened.
     * <p>
     * Drops the layer of the menu.
     */
    @Override
    public void close() {
        this.shared.getClient().getRun().getContext().removeLocaleListener(this.localeListener);

        this.layer    = null;
        this.openTime = NOT_OPENED;
    }
}
