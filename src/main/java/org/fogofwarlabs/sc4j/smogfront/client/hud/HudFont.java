package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.text.TextStyle;
import org.jetbrains.annotations.NotNull;

/**
 * Shows a font at the interface scale of the game's HUD, which changes with the window: measures and draws each text in the font's style
 * with the current scale applied, so that a part that holds the font from its construction follows the scale. A bitmap font with detail
 * faces draws a scaled text from the detail face of the drawn size.
 */
public final class HudFont implements Font {
    private final @NotNull Font font;

    private float scale;
    private @NotNull TextStyle defaultStyle;

    /**
     * Creates a {@link HudFont} instance at the scale {@code 1}.
     *
     * @param font the font
     */
    public HudFont(@NotNull Font font) {
        this.font = font;

        this.scale        = 1;
        this.defaultStyle = font.getDefaultStyle();
    }

    /**
     * @return the scale
     */
    public float getScale() {
        return this.scale;
    }

    /**
     * Sets the scale of the texts.
     *
     * @param scale the scale, above {@code 0}
     */
    public void setScale(float scale) {
        TextStyle style = this.font.getDefaultStyle();

        this.scale        = scale;
        this.defaultStyle = new TextStyle.Builder(style).setScale(style.getScale() * scale).build();
    }

    /**
     * @return the distance between the tops of two lines: the font's line height times the scale, rounded
     */
    @Override
    public int getLineHeight() {
        return Math.round(this.font.getLineHeight() * this.scale);
    }

    /**
     * @return the style of the forms without one: the font's default style with the scale
     */
    @Override
    public @NotNull TextStyle getDefaultStyle() {
        return this.defaultStyle;
    }

    /**
     * Measures how far the pen moves over a line in a style.
     * <p>
     * The scale of the style is taken as already scaled.
     *
     * @param text  the line, without line breaks
     * @param style the style: its colour codes do not advance, its kerning and scale apply
     * @return the advance of the line in canvas units
     */
    @Override
    public float measure(@NotNull CharSequence text, @NotNull TextStyle style) {
        return this.font.measure(text, style);
    }

    /**
     * Draws a line in a style. The pen starts at {@code x} and moves by each advance times the style's scale, in canvas units.
     * <p>
     * The scale of the style is taken as already scaled.
     *
     * @param canvas the canvas that draws, between its {@link Canvas#begin} and {@link Canvas#end}
     * @param text   the line, without line breaks
     * @param x      the left edge of the pen in canvas units
     * @param y      the line top in canvas units
     * @param color  the packed {@code 0xRRGGBBAA} colour the line starts in
     * @param style  the style of the line
     * @return the pen position after the line
     */
    @Override
    public float draw(@NotNull Canvas canvas, @NotNull CharSequence text, float x, float y, int color, @NotNull TextStyle style) {
        return this.font.draw(canvas, text, x, y, color, style);
    }
}
