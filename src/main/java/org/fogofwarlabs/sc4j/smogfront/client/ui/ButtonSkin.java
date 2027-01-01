package org.fogofwarlabs.sc4j.smogfront.client.ui;

import org.fogofwarlabs.sc4j.engine.client.display.DetailSet;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Button;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.*;
import org.fogofwarlabs.sc4j.engine.resource.graphics.Picture;
import org.jetbrains.annotations.NotNull;

/**
 * Draws the buttons of the menus by their style key:
 * <ul>
 *     <li>{@link Button#STYLE}: a wide plate from the pack's button pictures whose lit edge fades in under the pointer, its text in the
 *     heading font;</li>
 *     <li>{@link InterfaceThemeUtils#TAB}: a tab whose underline lights up when it is chosen, its text in the heading font;</li>
 *     <li>{@link InterfaceThemeUtils#ENTRY}: a large line of text without a plate; under the pointer it moves right behind an amber bar and a
 *     streak of light;</li>
 *     <li>{@link InterfaceThemeUtils#LINK}: a line of text without a plate, underlined under the pointer;</li>
 *     <li>{@link InterfaceThemeUtils#ROW}: the plate of a row of a list, amber when it is chosen, its text in the body font;</li>
 *     <li>{@link InterfaceThemeUtils#SMALL}: a small flat button for a row of a panel, its text in the body font.</li>
 * </ul>
 * A button of another style key draws its box style from the theme. A button with an icon draws the icon instead of its text.
 */
public final class ButtonSkin implements WidgetSkin<Button> {
    private static final float GLOW_ALPHA = 0.35f;
    private static final float GLOW_HEIGHT_SHARE = 0.9f;
    private static final float GLOW_WIDTH_SHARE = 0.85f;
    private static final float PRESSED_DROP = 1;
    private static final float SHADOW_OFFSET = 1;
    private static final float TEXT_INSET = 10;
    private static final float TAB_LINE = 2;
    private static final float TAB_HOVER_ALPHA = 0.5f;
    private static final float ENTRY_BAR = 4;
    private static final float ENTRY_BAR_SHARE = 0.62f;
    private static final float ENTRY_MOVE = 14;
    private static final float ENTRY_LIGHT_ALPHA = 0.3f;
    private static final float LINK_LINE = 2;
    private static final float HALF = 0.5f;

    private final @NotNull PictureRenderer pictures;
    private final @NotNull InterfaceTextures textures;
    private final @NotNull HoverFades fades;

    private final @NotNull DetailSet<Picture> normal;
    private final @NotNull DetailSet<Picture> hovered;
    private final @NotNull DetailSet<Picture> pressed;
    private final @NotNull DetailSet<Picture> disabled;

    /**
     * Creates a {@link ButtonSkin} instance.
     *
     * @param pictures the renderer of the button pictures
     * @param textures the interface textures
     * @param fades    the fades of the highlights
     * @param normal   the plate of a button at rest, with its borders
     * @param hovered  the plate of a button under the pointer
     * @param pressed  the plate of a pressed button
     * @param disabled the plate of a button that cannot be used
     */
    public ButtonSkin(@NotNull PictureRenderer pictures, @NotNull InterfaceTextures textures, @NotNull HoverFades fades,
                      @NotNull DetailSet<Picture> normal, @NotNull DetailSet<Picture> hovered,
                      @NotNull DetailSet<Picture> pressed, @NotNull DetailSet<Picture> disabled) {
        this.pictures = pictures;
        this.textures = textures;
        this.fades    = fades;

        this.normal   = normal;
        this.hovered  = hovered;
        this.pressed  = pressed;
        this.disabled = disabled;
    }


    /**
     * Creates the button style of the plates at a scale, for a theme's {@link Button#STYLE}.
     *
     * @param scale the scale of the borders
     * @return the created {@link ButtonStyle} instance
     */
    public @NotNull ButtonStyle createStyle(float scale) {
        return new ButtonStyle(this.createBox(this.normal, scale), this.createBox(this.hovered, scale), this.createBox(this.pressed, scale),
                               this.createBox(this.disabled, scale));
    }

    /**
     * Creates the box style of a plate at a scale.
     *
     * @param plate the plate
     * @param scale the scale of its borders
     * @return the created {@link BoxStyle} instance
     */
    private @NotNull BoxStyle createBox(@NotNull DetailSet<Picture> plate, float scale) {
        return new SlicedBox(this.pictures, plate, scale, PictureRenderer.OPAQUE_WHITE);
    }


    /**
     * Draws the widget itself, without its children.
     *
     * @param canvas the canvas that draws, between its begin and end
     * @param theme  the theme the widget draws in
     * @param button the widget
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    public void draw(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull Button button, float x, float y) {
        boolean enabled = button.isEnabled() && button.isAvailable();
        boolean down = button.isPressed() || button.isLatched();
        float fade = this.fades.getFade(button, enabled && (button.isHovered() || button.isFocused()));
        float scale = theme.getSize(InterfaceThemeUtils.SCALE);

        if (button.getStyleKey() == Button.STYLE) {
            this.drawPlate(canvas, button, x, y, enabled, down, fade, scale);
            this.drawLabel(canvas, theme, button, theme.get(InterfaceThemeUtils.HEADING_FONT), x, y + (down ? PRESSED_DROP * scale : 0), enabled,
                           down, fade);
        } else if (button.getStyleKey() == InterfaceThemeUtils.TAB) {
            this.drawTab(canvas, theme, button, x, y, enabled, down, fade, scale);
            this.drawLabel(canvas, theme, button, theme.get(InterfaceThemeUtils.HEADING_FONT), x, y, enabled, down || button.isSelected(), fade);
        } else if (button.getStyleKey() == InterfaceThemeUtils.ENTRY) {
            this.drawEntry(canvas, theme, button, x, y, enabled, down, fade, scale);
        } else if (button.getStyleKey() == InterfaceThemeUtils.LINK) {
            this.drawLink(canvas, theme, button, x, y, enabled, down, fade, scale);
        } else if (button.getStyleKey() == InterfaceThemeUtils.ROW) {
            DrawUtils.drawListRow(canvas, x, y, button.getWidth(), button.getHeight(), scale, button.isSelected(), fade);
            this.drawLabel(canvas, theme, button, theme.get(Widget.FONT), x, y, enabled, down || button.isSelected(), fade);
        } else {
            ButtonStyle style = theme.find(button.getStyleKey());

            if (style != null) {
                BoxStyle box = button.isSelected() ? style.getSelected() : style.findStyle(enabled, down, false);

                box.draw(canvas, x, y, button.getWidth(), button.getHeight());

                if (fade > 0 && !down) {
                    canvas.drawRectangle(x, y, button.getWidth(), button.getHeight(), theme.getSize(Widget.FRAME_THICKNESS),
                                         PaletteUtils.fade(PaletteUtils.AMBER, fade));
                }
            }

            this.drawLabel(canvas, theme, button, theme.get(Widget.FONT), x, y, enabled, down || button.isSelected(), fade);
        }
    }

    private void drawPlate(@NotNull Canvas canvas, @NotNull Button button, float x, float y, boolean enabled, boolean down, float fade, float scale) {
        float width = button.getWidth();
        float height = button.getHeight();

        if (!enabled) {
            SlicedBox.draw(this.pictures, canvas, this.disabled, x, y, width, height, scale, PictureRenderer.OPAQUE_WHITE);

            return;
        }

        if (down) {
            SlicedBox.draw(this.pictures, canvas, this.pressed, x, y, width, height, scale, PictureRenderer.OPAQUE_WHITE);

            return;
        }

        SlicedBox.draw(this.pictures, canvas, button.isSelected() ? this.hovered : this.normal, x, y, width, height, scale,
                       PictureRenderer.OPAQUE_WHITE);

        if (fade > 0) {
            SlicedBox.draw(this.pictures, canvas, this.hovered, x, y, width, height, scale,
                           PaletteUtils.withAlpha(PictureRenderer.OPAQUE_WHITE, fade));
            DrawUtils.drawGlow(canvas, this.textures, x + width * HALF, y + height * HALF, width * GLOW_WIDTH_SHARE, height * GLOW_HEIGHT_SHARE,
                               PaletteUtils.withAlpha(PaletteUtils.AMBER, GLOW_ALPHA * fade));
        }
    }

    private void drawTab(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull Button button, float x, float y, boolean enabled, boolean down,
                         float fade, float scale) {
        float width = button.getWidth();
        float height = button.getHeight();
        float line = TAB_LINE * scale;
        ButtonStyle style = theme.find(InterfaceThemeUtils.TAB);

        if (style != null) {
            BoxStyle box = button.isSelected() ? style.getSelected() : style.findStyle(enabled, down, false);

            box.draw(canvas, x, y, width, height);
        }

        if (button.isSelected()) {
            canvas.fillRectangle(x, y + height - line, width, line, PaletteUtils.AMBER);
            DrawUtils.drawGlow(canvas, this.textures, x + width * HALF, y + height, width * HALF, height * HALF,
                               PaletteUtils.withAlpha(PaletteUtils.AMBER, GLOW_ALPHA));
        } else if (fade > 0) {
            canvas.fillRectangle(x, y + height - line, width, line, PaletteUtils.withAlpha(PaletteUtils.AMBER, TAB_HOVER_ALPHA * fade));
        }
    }

    /**
     * Draws an entry of the title screen: its text, moved right by the highlight, behind an amber bar that grows from its middle and over a
     * streak of light that runs out to the right.
     */
    private void drawEntry(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull Button button, float x, float y, boolean enabled, boolean down,
                           float fade, float scale) {
        Font font = theme.get(InterfaceThemeUtils.ENTRY_FONT);
        float height = button.getHeight();
        float barHeight = height * ENTRY_BAR_SHARE * fade;
        float textLeft = x + ENTRY_MOVE * scale * fade;

        if (fade > 0) {
            canvas.drawTexture(this.textures.getStreak(), x, y, button.getWidth(), height, HALF, 0, 1, 1,
                               PaletteUtils.withAlpha(PaletteUtils.AMBER, ENTRY_LIGHT_ALPHA * fade));
            canvas.fillRectangle(x, y + (height - barHeight) * HALF, ENTRY_BAR * scale, barHeight, PaletteUtils.AMBER);
        }

        DrawUtils.drawShadowed(canvas, font, button.getText(), textLeft, y + (height - font.getLineHeight()) * HALF, 2 * SHADOW_OFFSET * scale,
                               this.findTextColor(enabled, down, fade));
    }

    /**
     * Draws a link: its text, underlined by the highlight.
     */
    private void drawLink(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull Button button, float x, float y, boolean enabled, boolean down,
                          float fade, float scale) {
        Font font = theme.get(InterfaceThemeUtils.NAME_FONT);
        float width = button.getWidth();
        float height = button.getHeight();
        float lineWidth = font.measure(button.getText()) * fade;
        int color = enabled && !down ? PaletteUtils.mix(PaletteUtils.TEXT_SECONDARY, PaletteUtils.AMBER_BRIGHT, fade)
                                     : this.findTextColor(enabled, down, fade);

        DrawUtils.drawCentered(canvas, font, button.getText(), x + width * HALF, y + (height - font.getLineHeight()) * HALF, SHADOW_OFFSET * scale,
                               color);
        canvas.fillRectangle(x + (width - lineWidth) * HALF, y + (height + font.getLineHeight()) * HALF, lineWidth, LINK_LINE * scale * fade,
                             PaletteUtils.AMBER);
    }

    private void drawLabel(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull Button button, @NotNull Font font, float x, float y,
                           boolean enabled, boolean lit, float fade) {
        float width = button.getWidth();
        float height = button.getHeight();
        float scale = theme.getSize(InterfaceThemeUtils.SCALE);
        Icon icon = button.findIcon();

        if (icon != null) {
            float inset = theme.getSize(Button.ICON_INSET) * scale;
            int color = enabled ? PictureRenderer.OPAQUE_WHITE : PaletteUtils.TEXT_MUTED;

            icon.draw(canvas, x + inset, y + inset, width - 2 * inset, height - 2 * inset, button.getIconTeamColor(), color);

            return;
        }

        int color = this.findTextColor(enabled, lit, fade);
        float inset = TEXT_INSET * scale;
        String text = button.getText();
        float textWidth = font.measure(text);
        float left = switch (button.getTextAlignment()) {
            case LEFT -> x + inset;
            case CENTER -> x + (width - textWidth) * HALF;
            case RIGHT -> x + width - inset - textWidth;
        };

        canvas.setClip((int) x, (int) y, (int) width, (int) height);
        DrawUtils.drawShadowed(canvas, font, text, left, y + (height - font.getLineHeight()) * HALF, SHADOW_OFFSET * scale, color);
        canvas.setClip(0, 0, -1, -1);
    }

    private int findTextColor(boolean enabled, boolean lit, float fade) {
        if (!enabled) {
            return PaletteUtils.TEXT_MUTED;
        }

        if (lit) {
            return PaletteUtils.AMBER_BRIGHT;
        }

        return PaletteUtils.mix(PaletteUtils.TEXT, PaletteUtils.AMBER_BRIGHT, fade);
    }
}
