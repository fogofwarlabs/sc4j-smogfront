package org.fogofwarlabs.sc4j.smogfront.editor.ui;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureScaling;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.TextInput;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.StyleKey;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuSkin;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Holds the look of the editor's workspace at one interface scale: the colours of a flat, dark work surface with one accent, the sizes of its
 * rows, bars and icons, the body font of the game, and the drawing of texts, icons and frames that every editor widget shares.
 * <p>
 * Icons are the pictures {@code ui/editor/<name>} of the pack, drawn white and tinted; an icon the pack lacks is drawn as a framed letter. The
 * skin also gives the {@link Theme} of the editor's layers, so that engine widgets such as {@link TextInput} draw in the same look.
 */
public final class EditorSkin {
    /**
     * The style key of the skin in the theme of the editor's layers.
     */
    public static final @NotNull StyleKey<EditorSkin> SKIN = StyleKey.of("editor-skin", null);

    /**
     * The colour around the map.
     */
    public static final int WORKSPACE = 0x0C0B0AFF;
    /**
     * The colour of the panels.
     */
    public static final int PANEL = 0x1A1816FF;
    /**
     * The colour of the bars and the headers of the docks.
     */
    public static final int BAR = 0x221F1BFF;
    /**
     * The colour of the fields.
     */
    public static final int FIELD = 0x121110FF;
    /**
     * The colour of the thin lines between parts.
     */
    public static final int LINE = 0x37322BFF;
    /**
     * The colour under the pointer.
     */
    public static final int HOVER = 0x2D2924FF;
    /**
     * The colour of a pressed control.
     */
    public static final int PRESSED = 0x3A342CFF;
    /**
     * The colour of the texts.
     */
    public static final int TEXT = 0xE2DACBFF;
    /**
     * The colour of the secondary texts: captions and values that are not chosen.
     */
    public static final int TEXT_SECONDARY = 0xA2978AFF;
    /**
     * The colour of the disabled texts.
     */
    public static final int TEXT_MUTED = 0x655E54FF;
    /**
     * The accent colour of what is active or chosen.
     */
    public static final int ACCENT = PaletteUtils.AMBER;
    /**
     * The fill of a chosen row or tile.
     */
    public static final int ACCENT_FILL = 0xE8A04038;
    /**
     * The colour of problems.
     */
    public static final int DANGER = PaletteUtils.DANGER;
    /**
     * The colour of passed checks.
     */
    public static final int GOOD = PaletteUtils.GOOD;
    /**
     * The colour of the tooltips.
     */
    public static final int TOOLTIP = 0x3B362FFF;
    /**
     * The colour of a dark veil behind a dialog.
     */
    public static final int BACKDROP = 0x00000070;

    private static final @NotNull String ICON_FOLDER = "ui/editor/";
    private static final @NotNull String ELLIPSIS = "...";

    private static final float ROW_HEIGHT = 22;
    private static final float MENU_BAR_HEIGHT = 24;
    private static final float TOOL_BAR_HEIGHT = 34;
    private static final float TOOL_BUTTON_SIZE = 28;
    private static final float ICON_SIZE = 20;
    private static final float STATUS_BAR_HEIGHT = 22;
    private static final float HEADER_HEIGHT = 24;
    private static final float PADDING = 6;
    private static final float GAP = 4;
    private static final float SPLITTER = 5;
    private static final float SCROLL_BAR = 6;
    private static final float TILE = 64;
    private static final float LINE_THICKNESS = 1;
    private static final float ROW_TEXT_SPACE = 2;
    private static final float BAR_TEXT_SPACE = 4;
    private static final float ARROW_SIZE = 4;
    private static final float MISSING_ICON_INSET = 0.15f;
    private static final float CHECK_INSET = 0.25f;
    private static final float HALF = 0.5f;

    private static float snap(float value, float pixelScale) {
        return Math.round(value * pixelScale) / pixelScale;
    }


    private final @NotNull MenuSkin menu;
    private final @NotNull InterfaceScale scale;
    private final @NotNull Font font;
    private final @NotNull Theme theme;

    private final @NotNull Set<@NotNull String> missingIcons;

    /**
     * Creates an {@link EditorSkin} instance at an interface scale.
     *
     * @param shared the shared services of the game's scenes
     * @param scale  the interface scale
     */
    public EditorSkin(@NotNull SmogfrontClient shared, @NotNull InterfaceScale scale) {
        this.menu  = shared.getMenuSkin();
        this.scale = scale;
        this.font  = this.menu.getBodyFont(scale);
        this.theme = new Theme.Builder()
                .set(SKIN, this)
                .set(Widget.FONT, this.font)
                .set(Widget.TEXT_COLOR, TEXT)
                .set(Widget.DISABLED_TEXT_COLOR, TEXT_MUTED)
                .set(Widget.HIGHLIGHT_TEXT_COLOR, TEXT)
                .set(Widget.BACKGROUND_COLOR, PANEL)
                .set(Widget.FILL_COLOR, FIELD)
                .set(Widget.PRESSED_FILL_COLOR, PRESSED)
                .set(Widget.FRAME_COLOR, LINE)
                .set(Widget.FOCUS_COLOR, ACCENT)
                .set(Widget.SELECTION_COLOR, ACCENT_FILL)
                .set(Widget.FRAME_THICKNESS, this.getLine())
                .set(TextInput.TEXT_INSET, scale.of(PADDING))
                .build();

        this.missingIcons = new HashSet<>();
    }


    /**
     * @return the interface scale
     */
    public @NotNull InterfaceScale getScale() {
        return this.scale;
    }

    /**
     * @return the theme of the editor's layers, holding this skin
     */
    public @NotNull Theme getTheme() {
        return this.theme;
    }

    /**
     * @return the font of every text of the workspace
     */
    public @NotNull Font getFont() {
        return this.font;
    }

    /**
     * @return the height of a row of a list or a property
     */
    public float getRowHeight() {
        return Math.max(this.of(ROW_HEIGHT), this.font.getLineHeight() + this.of(ROW_TEXT_SPACE));
    }

    /**
     * @return the height of the menu bar
     */
    public float getMenuBarHeight() {
        return Math.max(this.of(MENU_BAR_HEIGHT), this.font.getLineHeight() + this.of(BAR_TEXT_SPACE));
    }

    /**
     * @return the height of the tool bar
     */
    public float getToolBarHeight() {
        return this.of(TOOL_BAR_HEIGHT);
    }

    /**
     * @return the size of a tool bar button
     */
    public float getToolButtonSize() {
        return this.of(TOOL_BUTTON_SIZE);
    }

    /**
     * @return the size of an icon
     */
    public float getIconSize() {
        return this.of(ICON_SIZE);
    }

    /**
     * @return the height of the status bar
     */
    public float getStatusBarHeight() {
        return Math.max(this.of(STATUS_BAR_HEIGHT), this.font.getLineHeight() + this.of(ROW_TEXT_SPACE));
    }

    /**
     * @return the height of the header of a dock or a dialog
     */
    public float getHeaderHeight() {
        return Math.max(this.of(HEADER_HEIGHT), this.font.getLineHeight() + this.of(BAR_TEXT_SPACE));
    }

    /**
     * @return the space between the edge of a panel and its content
     */
    public float getPadding() {
        return this.of(PADDING);
    }

    /**
     * @return the space between two controls
     */
    public float getGap() {
        return this.of(GAP);
    }

    /**
     * @return the width of the grip between a dock and the map
     */
    public float getSplitter() {
        return this.of(SPLITTER);
    }

    /**
     * @return the width of a scroll bar
     */
    public float getScrollBar() {
        return this.of(SCROLL_BAR);
    }

    /**
     * @return the base size of a picture tile
     */
    public float getTile() {
        return this.of(TILE);
    }

    /**
     * @return the thickness of a line
     */
    public float getLine() {
        return Math.max(1, this.scale.round(LINE_THICKNESS));
    }


    /**
     * Scales a size given at the interface scale 1.
     *
     * @param size the size at the scale 1
     * @return the size at the skin's scale, rounded to whole pixels
     */
    public float of(float size) {
        return this.scale.round(size);
    }

    /**
     * Measures a text in the skin's font.
     *
     * @param text the text
     * @return the width
     */
    public float measure(@NotNull String text) {
        return this.font.measure(text);
    }

    /**
     * Cuts a text to a width, ending a cut text with three dots.
     *
     * @param text  the text
     * @param width the width
     * @return the text, whole or cut
     */
    public @NotNull String fit(@NotNull String text, float width) {
        if (this.font.measure(text) <= width) {
            return text;
        }

        int end = text.length();

        while (end > 0 && this.font.measure(text.substring(0, end) + ELLIPSIS) > width) {
            end--;
        }

        return end > 0 ? text.substring(0, end) + ELLIPSIS : "";
    }

    /**
     * Draws a text, cut to a width, centred on a row.
     *
     * @param canvas the canvas
     * @param text   the text
     * @param x      the left edge of the text
     * @param y      the top edge of the row
     * @param width  the width the text may take
     * @param height the height of the row
     * @param color  the colour
     */
    public void drawText(@NotNull Canvas canvas, @NotNull String text, float x, float y, float width, float height, int color) {
        String shown = this.fit(text, width);

        if (!shown.isEmpty()) {
            this.font.draw(canvas, shown, Math.round(x), Math.round(y + (height - this.font.getLineHeight()) * HALF), color);
        }
    }

    /**
     * Draws a text, cut to a width, centred across and down in a rectangle.
     *
     * @param canvas the canvas
     * @param text   the text
     * @param x      the left edge of the rectangle
     * @param y      the top edge of the rectangle
     * @param width  the width of the rectangle
     * @param height the height of the rectangle
     * @param color  the colour
     */
    public void drawCenteredText(@NotNull Canvas canvas, @NotNull String text, float x, float y, float width, float height, int color) {
        String shown = this.fit(text, width);

        this.drawText(canvas, shown, x + (width - this.font.measure(shown)) * HALF, y, width, height, color);
    }

    /**
     * Draws a text, cut to a width, ending at the right edge of a rectangle.
     *
     * @param canvas the canvas
     * @param text   the text
     * @param x      the left edge of the rectangle
     * @param y      the top edge of the rectangle
     * @param width  the width of the rectangle
     * @param height the height of the rectangle
     * @param color  the colour
     */
    public void drawRightText(@NotNull Canvas canvas, @NotNull String text, float x, float y, float width, float height, int color) {
        String shown = this.fit(text, width);

        this.drawText(canvas, shown, x + width - this.font.measure(shown), y, width, height, color);
    }

    /**
     * Draws an icon of the pack, tinted; an icon the pack lacks shows as a framed first letter of its name.
     *
     * @param canvas the canvas
     * @param name   the name of the icon, such as {@code select}
     * @param x      the left edge
     * @param y      the top edge
     * @param size   the size of the square the icon fills
     * @param color  the tint
     */
    public void drawIcon(@NotNull Canvas canvas, @NotNull String name, float x, float y, float size, int color) {
        float left = Math.round(x);
        float top = Math.round(y);

        if (!this.missingIcons.contains(name)) {
            try {
                this.menu.drawPicture(canvas, ResourceKey.of(ICON_FOLDER + name), left, top, size, size, PictureScaling.FIT, color);

                return;
            } catch (IOException | RuntimeException exception) {
                this.missingIcons.add(name);
            }
        }

        float inset = Math.round(size * MISSING_ICON_INSET);

        this.drawFrame(canvas, left + inset, top + inset, size - 2 * inset, size - 2 * inset, this.getLine(), color);
        this.drawCenteredText(canvas, name.substring(0, 1).toUpperCase(Locale.ROOT), left, top, size, size, color);
    }

    /**
     * Draws a picture of the pack fitted into a rectangle.
     *
     * @param canvas the canvas
     * @param key    the key of the picture
     * @param x      the left edge
     * @param y      the top edge
     * @param width  the width
     * @param height the height
     * @param color  the tint
     * @return {@code true} if the picture was drawn, {@code false} if it cannot be read
     */
    public boolean drawPicture(@NotNull Canvas canvas, @NotNull ResourceKey key, float x, float y, float width, float height, int color) {
        try {
            this.menu.drawPicture(canvas, key, x, y, width, height, PictureScaling.FIT, color);

            return true;
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    /**
     * Fills a rectangle and draws a thin frame around it.
     *
     * @param canvas the canvas
     * @param x      the left edge
     * @param y      the top edge
     * @param width  the width
     * @param height the height
     * @param fill   the fill colour
     * @param frame  the frame colour
     */
    public void drawBox(@NotNull Canvas canvas, float x, float y, float width, float height, int fill, int frame) {
        canvas.fillRectangle(x, y, width, height, fill);
        this.drawFrame(canvas, x, y, width, height, this.getLine(), frame);
    }

    /**
     * Draws a frame with its edges on whole framebuffer pixels and each side at least one framebuffer pixel thick, so that each side of a thin
     * frame shows also where the drawing is scaled down.
     *
     * @param canvas    the canvas
     * @param x         the left edge
     * @param y         the top edge
     * @param width     the width
     * @param height    the height
     * @param thickness the thickness of the sides
     * @param color     the colour
     */
    public void drawFrame(@NotNull Canvas canvas, float x, float y, float width, float height, float thickness, int color) {
        float pixelX = canvas.getPixelScaleX();
        float pixelY = canvas.getPixelScaleY();
        float left = snap(x, pixelX);
        float top = snap(y, pixelY);
        float right = Math.max(snap(x + width, pixelX), left + 1 / pixelX);
        float bottom = Math.max(snap(y + height, pixelY), top + 1 / pixelY);
        float sideX = Math.max(1, Math.round(thickness * pixelX)) / pixelX;
        float sideY = Math.max(1, Math.round(thickness * pixelY)) / pixelY;

        canvas.fillRectangle(left, top, right - left, sideY, color);
        canvas.fillRectangle(left, bottom - sideY, right - left, sideY, color);
        canvas.fillRectangle(left, top, sideX, bottom - top, color);
        canvas.fillRectangle(right - sideX, top, sideX, bottom - top, color);
    }

    /**
     * Draws a line across at a height.
     *
     * @param canvas the canvas
     * @param x      the left edge
     * @param y      the height
     * @param width  the length
     */
    public void drawLineAcross(@NotNull Canvas canvas, float x, float y, float width) {
        float pixel = canvas.getPixelScaleY();

        canvas.fillRectangle(x, snap(y, pixel), width, Math.max(1, Math.round(this.getLine() * pixel)) / pixel, LINE);
    }

    /**
     * Draws a line down at a left edge.
     *
     * @param canvas the canvas
     * @param x      the left edge
     * @param y      the top
     * @param height the length
     */
    public void drawLineDown(@NotNull Canvas canvas, float x, float y, float height) {
        float pixel = canvas.getPixelScaleX();

        canvas.fillRectangle(snap(x, pixel), y, Math.max(1, Math.round(this.getLine() * pixel)) / pixel, height, LINE);
    }

    /**
     * Draws a check mark box.
     *
     * @param canvas  the canvas
     * @param x       the left edge
     * @param y       the top edge
     * @param size    the size of the box
     * @param checked whether the box shows the mark
     * @param enabled whether the box can be changed
     */
    public void drawCheck(@NotNull Canvas canvas, float x, float y, float size, boolean checked, boolean enabled) {
        float left = Math.round(x);
        float top = Math.round(y);

        this.drawBox(canvas, left, top, size, size, FIELD, enabled ? TEXT_SECONDARY : TEXT_MUTED);

        if (checked) {
            float inset = Math.max(2, Math.round(size * CHECK_INSET));

            canvas.fillRectangle(left + inset, top + inset, size - 2 * inset, size - 2 * inset, enabled ? ACCENT : TEXT_MUTED);
        }
    }

    /**
     * Draws a small arrow that points down, as the marker of a choice.
     *
     * @param canvas the canvas
     * @param x      the centre across
     * @param y      the centre down
     * @param color  the colour
     */
    public void drawDownArrow(@NotNull Canvas canvas, float x, float y, int color) {
        float size = this.of(ARROW_SIZE);

        for (int step = 0; step < size; step++) {
            canvas.fillRectangle(Math.round(x - size + step), Math.round(y - size * HALF + step), (size - step) * 2, 1, color);
        }
    }
}
