package org.fogofwarlabs.sc4j.smogfront.client.ui;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.text.TextStyle;
import org.jetbrains.annotations.NotNull;

/**
 * Shows a font at a scale: measures and draws each text in the font's style with the scale applied, and reports the scaled line height. A
 * bitmap font with detail faces draws a scaled text from the detail face of the drawn size.
 */
public final class ScaledFont implements Font {
    private final @NotNull Font font;
    private final float scale;

    private final @NotNull TextStyle defaultStyle;

    /**
     * Creates a {@link ScaledFont} instance.
     *
     * @param font  the font
     * @param scale the scale, above {@code 0}
     */
    public ScaledFont(@NotNull Font font, float scale) {
        this.font  = font;
        this.scale = scale;

        this.defaultStyle = this.scale(font.getDefaultStyle());
    }

    /**
     * @return the scaled font
     */
    public @NotNull Font getFont() {
        return this.font;
    }

    /**
     * @return the scale
     */
    public float getScale() {
        return this.scale;
    }

    /**
     * Returns the distance between the tops of two lines in font units (times the style's scale on the canvas).
     * <p>
     * It is the line height of the scaled font times the scale, rounded.
     *
     * @return the distance
     */
    @Override
    public int getLineHeight() {
        return Math.round(this.font.getLineHeight() * this.scale);
    }

    /**
     * Returns the style of the forms without one: the font's own colour codes and kerning at one canvas unit per font unit.
     * <p>
     * The style is the default style of the scaled font with the scale applied.
     *
     * @return the style
     */
    @Override
    public @NotNull TextStyle getDefaultStyle() {
        return this.defaultStyle;
    }


    /**
     * Measures how far the pen moves over a line in a style.
     * <p>
     * The style is used as it is: its scale already holds the scale of the font.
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
     * The style is used as it is: its scale already holds the scale of the font.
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

    /**
     * Returns a style of the font scaled by this font's scale.
     *
     * @param style the style
     * @return the scaled style
     */
    public @NotNull TextStyle scale(@NotNull TextStyle style) {
        return new TextStyle.Builder(style).setScale(style.getScale() * this.scale).build();
    }
}
