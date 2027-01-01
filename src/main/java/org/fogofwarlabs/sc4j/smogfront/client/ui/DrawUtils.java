package org.fogofwarlabs.sc4j.smogfront.client.ui;

import org.fogofwarlabs.sc4j.engine.client.render.BlendFactor;
import org.fogofwarlabs.sc4j.engine.client.render.BlendMode;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.jetbrains.annotations.NotNull;

/**
 * Draws the soft shapes and the texts of the interface: glows, streaks, shades and texts with a shadow, the glows added onto what lies below
 * where the canvas can add.
 */
public final class DrawUtils {
    /**
     * The mode that adds a drawing onto what lies below, weighted by its alpha.
     */
    public static final @NotNull BlendMode ADDITIVE = BlendMode.of(BlendFactor.SOURCE_ALPHA, BlendFactor.ONE);

    private static final int SHADOW_COLOR = 0x000000FF;
    private static final int ROW_COLOR = 0x2A231C90;
    private static final float SHADOW_ALPHA = 0.7f;
    private static final float ROW_BAR_WIDTH = 3;
    private static final float ROW_CHOSEN_ALPHA = 0.22f;
    private static final float HALF = 0.5f;

    /**
     * Draws the plate of a row of a list to choose from: amber with a bar at its left edge if it is chosen, else lit by its highlight.
     *
     * @param canvas the canvas
     * @param x      the left edge
     * @param y      the top edge
     * @param width  the width
     * @param height the height
     * @param scale  the interface scale
     * @param chosen {@code true} if the row is chosen, {@code false} otherwise
     * @param fade   the strength of the highlight, from {@code 0} to {@code 1}
     */
    public static void drawListRow(@NotNull Canvas canvas, float x, float y, float width, float height, float scale, boolean chosen, float fade) {
        canvas.fillRectangle(x, y, width, height, ROW_COLOR);

        if (chosen) {
            canvas.fillRectangle(x, y, width, height, PaletteUtils.withAlpha(PaletteUtils.AMBER, ROW_CHOSEN_ALPHA));
            canvas.fillRectangle(x, y, ROW_BAR_WIDTH * scale, height, PaletteUtils.AMBER);
        } else if (fade > 0) {
            canvas.fillRectangle(x, y, width, height, PaletteUtils.fade(PaletteUtils.FIELD_HOVER, fade));
        }
    }

    /**
     * Draws a round glow added onto what lies below.
     *
     * @param canvas   the canvas
     * @param textures the interface textures
     * @param centerX  the horizontal centre
     * @param centerY  the vertical centre
     * @param radiusX  the horizontal radius
     * @param radiusY  the vertical radius
     * @param color    the packed colour of the glow; its alpha is the strength
     */
    public static void drawGlow(@NotNull Canvas canvas, @NotNull InterfaceTextures textures, float centerX, float centerY, float radiusX,
                                float radiusY, int color) {
        boolean added = beginAdding(canvas);

        canvas.drawTexture(textures.getGlow(), centerX - radiusX, centerY - radiusY, 2 * radiusX, 2 * radiusY,
                           added ? color : PaletteUtils.fade(color, HALF));
        endAdding(canvas, added);
    }

    /**
     * Draws a horizontal streak, opaque in the middle and clear at both ends, added onto what lies below.
     *
     * @param canvas   the canvas
     * @param textures the interface textures
     * @param x        the left edge
     * @param y        the top edge
     * @param width    the width
     * @param height   the height
     * @param color    the packed colour of the streak; its alpha is the strength
     */
    public static void drawStreak(@NotNull Canvas canvas, @NotNull InterfaceTextures textures, float x, float y, float width, float height,
                                  int color) {
        boolean added = beginAdding(canvas);

        canvas.drawTexture(textures.getStreak(), x, y, width, height, color);
        endAdding(canvas, added);
    }

    /**
     * Draws a shade that grows from clear at its top to its colour at its bottom.
     *
     * @param canvas   the canvas
     * @param textures the interface textures
     * @param x        the left edge
     * @param y        the top edge
     * @param width    the width
     * @param height   the height
     * @param color    the packed colour at the bottom
     */
    public static void drawShadeDown(@NotNull Canvas canvas, @NotNull InterfaceTextures textures, float x, float y, float width, float height,
                                     int color) {
        canvas.drawTexture(textures.getRamp(), x, y, width, height, color);
    }

    /**
     * Draws a shade that grows from clear at its bottom to its colour at its top.
     *
     * @param canvas   the canvas
     * @param textures the interface textures
     * @param x        the left edge
     * @param y        the top edge
     * @param width    the width
     * @param height   the height
     * @param color    the packed colour at the top
     */
    public static void drawShadeUp(@NotNull Canvas canvas, @NotNull InterfaceTextures textures, float x, float y, float width, float height,
                                   int color) {
        canvas.drawTexture(textures.getRamp(), x, y, width, height, 0, 1, 1, 0, color);
    }

    /**
     * Draws a text with a soft shadow below it to the right.
     *
     * @param canvas the canvas
     * @param font   the font
     * @param text   the text
     * @param x      the left edge
     * @param y      the top edge
     * @param offset the offset of the shadow
     * @param color  the packed text colour
     * @return the pen position after the text
     */
    public static float drawShadowed(@NotNull Canvas canvas, @NotNull Font font, @NotNull CharSequence text, float x, float y, float offset,
                                     int color) {
        drawShadow(canvas, font, text, x, y, offset, color);

        return font.draw(canvas, text, x, y, color);
    }

    /**
     * Draws the soft shadow of a text below it to the right, without the text.
     *
     * @param canvas the canvas
     * @param font   the font
     * @param text   the text
     * @param x      the left edge of the text
     * @param y      the top edge of the text
     * @param offset the offset of the shadow
     * @param color  the packed text colour, whose alpha weakens the shadow
     */
    public static void drawShadow(@NotNull Canvas canvas, @NotNull Font font, @NotNull CharSequence text, float x, float y, float offset,
                                  int color) {
        font.draw(canvas, text, x + offset, y + offset, PaletteUtils.withAlpha(SHADOW_COLOR, SHADOW_ALPHA * PaletteUtils.getAlpha(color)));
    }

    /**
     * Draws a text centred on a point, with a soft shadow.
     *
     * @param canvas  the canvas
     * @param font    the font
     * @param text    the text
     * @param centerX the horizontal centre
     * @param top     the top edge
     * @param offset  the offset of the shadow
     * @param color   the packed text colour
     */
    public static void drawCentered(@NotNull Canvas canvas, @NotNull Font font, @NotNull CharSequence text, float centerX, float top, float offset,
                                    int color) {
        drawShadowed(canvas, font, text, centerX - font.measure(text) * HALF, top, offset, color);
    }

    /**
     * Draws a text ending at a point, with a soft shadow.
     *
     * @param canvas the canvas
     * @param font   the font
     * @param text   the text
     * @param right  the right edge
     * @param top    the top edge
     * @param offset the offset of the shadow
     * @param color  the packed text colour
     */
    public static void drawRight(@NotNull Canvas canvas, @NotNull Font font, @NotNull CharSequence text, float right, float top, float offset,
                                 int color) {
        drawShadowed(canvas, font, text, right - font.measure(text), top, offset, color);
    }

    /**
     * Makes the following drawing add onto what lies below, where the canvas can.
     *
     * @param canvas the canvas
     * @return {@code true} if the canvas adds, {@code false} otherwise
     */
    public static boolean beginAdding(@NotNull Canvas canvas) {
        try {
            canvas.setBlendMode(ADDITIVE);

            return true;
        } catch (UnsupportedOperationException exception) {
            return false;
        }
    }

    /**
     * Makes the following drawing draw over what lies below again after {@link #beginAdding}.
     *
     * @param canvas the canvas
     * @param added  what {@link #beginAdding} returned
     */
    public static void endAdding(@NotNull Canvas canvas, boolean added) {
        if (added) {
            canvas.setBlendMode(BlendMode.ALPHA_COVERAGE);
        }
    }

    private DrawUtils() {
    }
}
