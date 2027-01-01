package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.client.display.DetailSet;
import org.fogofwarlabs.sc4j.engine.client.render.*;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidencyPool;
import org.fogofwarlabs.sc4j.engine.client.text.BitmapFont;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.text.TextColorHook;
import org.fogofwarlabs.sc4j.engine.client.ui.*;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.ButtonStyle;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceProvider;
import org.fogofwarlabs.sc4j.engine.resource.graphics.Picture;
import org.fogofwarlabs.sc4j.smogfront.client.GroundColors;
import org.fogofwarlabs.sc4j.smogfront.client.ui.*;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Holds the look of the game's menus, one set of parts every menu and popup draws with:
 * <ul>
 *     <li>the theme of each layout scale ({@link #getTheme(InterfaceScale)}): the body, heading and display fonts at the scale, the palette
 *     ({@link PaletteUtils}), the panel frame ({@code ui/panel}), the wide buttons ({@code ui/button-<state>}), tabs, small buttons, fields,
 *     drop-down boxes, check boxes and sliders;</li>
 *     <li>the living backdrop ({@link MenuBackdrop}), the soft textures ({@link InterfaceTextures}) and the fades of the highlights
 *     ({@link HoverFades}), which run on the time the menus set each update;</li>
 *     <li>the pictures of the screens, the logo, the emblems ({@code emblems/<faction>}) and portraits ({@code ui/portrait-<faction>}) of the
 *     factions, and the accent colour of each faction.</li>
 * </ul>
 */
public final class MenuSkin implements AutoCloseable {
    /**
     * The logo of the game.
     */
    public static final @NotNull ResourceKey LOGO = ResourceKey.of("screens/logo");

    /**
     * The colour a modal menu dims what lies under it with, packed {@code 0xRRGGBBAA}.
     */
    public static final int MODAL_BACKDROP_COLOR = 0x0A0806B8;

    private static final @NotNull ResourceKey HEADING_FONT = ResourceKey.of("heading");
    private static final @NotNull ResourceKey DISPLAY_FONT = ResourceKey.of("display");

    private static final @NotNull ResourceKey PANEL = ResourceKey.of("ui/panel");
    private static final @NotNull ResourceKey NORMAL_BUTTON = ResourceKey.of("ui/button-normal");
    private static final @NotNull ResourceKey HOVERED_BUTTON = ResourceKey.of("ui/button-hover");
    private static final @NotNull ResourceKey PRESSED_BUTTON = ResourceKey.of("ui/button-pressed");
    private static final @NotNull ResourceKey DISABLED_BUTTON = ResourceKey.of("ui/button-disabled");

    private static final @NotNull String EMBLEM_FOLDER = "emblems/";
    private static final @NotNull String PORTRAIT_FOLDER = "ui/portrait-";

    private static final @NotNull String SEREN = "seren";
    private static final @NotNull String FABER = "faber";
    private static final @NotNull String CALIGO = "caligo";

    private static final float FIELD_PADDING = 8;
    private static final float ROW_HEIGHT = 26;
    private static final float ICON_INSET = 3;

    private static final int FIELD_LIGHT = 0xFFFFFF10;
    private static final int SELECTION_FILL = 0x6A4418B0;
    private static final int TAB_FILL = 0x00000040;
    private static final int TAB_HOVER_FILL = 0x2A231C80;
    private static final int TAB_SELECTED_FILL = 0x2A231CC8;
    private static final int SMALL_FILL = 0x2A231CF0;
    private static final int SMALL_HOVER_FILL = 0x3A3026F0;
    private static final int SMALL_PRESSED_FILL = 0x15120FF0;
    private static final int SMALL_DISABLED_FILL = 0x1E1B18C0;
    private static final int CLEAR = 0;

    private static final float BAND_ALPHA = 0.8f;
    private static final float BAND_ACCENT_WIDTH = 3;
    private static final float CARD_SHADE_SHARE = 0.65f;
    private static final float CARD_SHADE_ALPHA = 0.92f;
    private static final float CARD_ACCENT_WIDTH = 4;
    private static final float CARD_INSET = 14;
    private static final float CARD_SHADOW = 1;
    private static final float CARD_GLOW_ALPHA = 0.18f;

    private static final float SIDE_NUMBER_WIDTH = 32;
    private static final float SIDE_STRIPE_WIDTH = 3;

    private static final float ENTRY_SHARE = 0.74f;
    private static final float NAME_SHARE = 0.78f;

    private static final @NotNull String UNKNOWN = "?";
    private static final float HALF = 0.5f;

    /**
     * Creates a {@link MenuSkin} instance: reads the fonts and pictures and makes the textures.
     *
     * @param client  the client
     * @param content the game's content with its pack
     * @param font    the font of the game's texts
     * @param pool    the pool the textures of the pictures are kept in
     * @return the created {@link MenuSkin} instance, closed by the caller
     * @throws IOException if a font or a menu picture cannot be read
     */
    public static @NotNull MenuSkin open(@NotNull SceneClient client, @NotNull SmogfrontContent content, @NotNull Font font,
                                         @NotNull ResidencyPool pool) throws IOException {
        Canvas canvas = client.getCanvas();
        GraphicsDevice device = client.getGraphicsDevice();
        PictureRenderer pictures = new PictureRenderer(canvas, content.getPack(), pool, TextureSampling.LINEAR);
        BitmapFont heading = null;
        BitmapFont display = null;
        InterfaceTextures textures = null;

        try {
            heading  = BitmapFont.load(device, content.getPack(), HEADING_FONT, TextColorHook.NONE);
            display  = BitmapFont.load(device, content.getPack(), DISPLAY_FONT, TextColorHook.NONE);
            textures = InterfaceTextures.create(canvas);

            return new MenuSkin(content.getPack(), pictures, textures, font, heading, display);
        } catch (IOException | RuntimeException exception) {
            closeOpened(pictures, heading, display, textures);

            throw exception;
        }
    }

    /**
     * Closes what {@link #open} opened, in reverse order.
     */
    private static void closeOpened(@NotNull PictureRenderer pictures,
                                    @Nullable BitmapFont heading, @Nullable BitmapFont display, @Nullable InterfaceTextures textures) {
        IgnoreException.execute(
                () -> {
                    if (textures != null) {
                        textures.close();
                    }
                },
                () -> {
                    if (display != null) {
                        display.close();
                    }
                },
                () -> {
                    if (heading != null) {
                        heading.close();
                    }
                },
                pictures::close
        );
    }


    private final @NotNull ResourceProvider resources;
    private final @NotNull PictureRenderer pictures;
    private final @NotNull InterfaceTextures textures;
    private final @NotNull HoverFades fades;

    private final @NotNull Font font;
    private final @NotNull BitmapFont heading;
    private final @NotNull BitmapFont display;

    private final @NotNull DetailSet<Picture> panel;
    private final @NotNull MenuBackdrop backdrop;
    private final @NotNull ButtonSkin buttonSkin;
    private final @NotNull ComboBoxSkin comboBoxSkin;
    private final @NotNull CheckBoxSkin checkBoxSkin;
    private final @NotNull ScrollBarSkin scrollBarSkin;
    private final @NotNull SliderSkin sliderSkin;

    private final @NotNull Map<@NotNull InterfaceScale, @NotNull Theme> themes;
    private final @NotNull Map<@NotNull String, @Nullable GroundColors> groundColors;
    private final @NotNull Map<@NotNull MapModel, @NotNull MapPreview> previews;

    private MenuSkin(@NotNull ResourceProvider resources, @NotNull PictureRenderer pictures, @NotNull InterfaceTextures textures,
                     @NotNull Font font, @NotNull BitmapFont heading, @NotNull BitmapFont display) throws IOException {
        this.resources = resources;
        this.pictures  = pictures;
        this.textures  = textures;
        this.fades     = new HoverFades();

        this.font    = font;
        this.heading = heading;
        this.display = display;

        this.panel         = pictures.getDetails(PANEL);
        this.backdrop      = new MenuBackdrop(pictures, textures);
        this.buttonSkin    = new ButtonSkin(pictures, textures, this.fades, pictures.getDetails(NORMAL_BUTTON), pictures.getDetails(HOVERED_BUTTON),
                                            pictures.getDetails(PRESSED_BUTTON), pictures.getDetails(DISABLED_BUTTON));
        this.comboBoxSkin  = new ComboBoxSkin(textures, this.fades);
        this.checkBoxSkin  = new CheckBoxSkin(textures, this.fades);
        this.scrollBarSkin = new ScrollBarSkin(this.fades);
        this.sliderSkin    = new SliderSkin(textures, this.fades);

        this.themes       = new HashMap<>();
        this.groundColors = new HashMap<>();
        this.previews     = new IdentityHashMap<>();
    }

    /**
     * Returns the theme of the menus at the scale {@code 1}, for menus laid out at the menus' own sizes.
     *
     * @return the theme
     */
    public @NotNull Theme getTheme() {
        return this.getTheme(InterfaceScale.ONE);
    }

    /**
     * Returns the theme of the menus at a scale, building it at the first call.
     *
     * @param scale the scale
     * @return the theme
     */
    public @NotNull Theme getTheme(@NotNull InterfaceScale scale) {
        return this.themes.computeIfAbsent(scale, this::createTheme);
    }

    private @NotNull Theme createTheme(@NotNull InterfaceScale scale) {
        float value = scale.getValue();
        float thickness = Math.max(1, Math.round(value));

        return new Theme.Builder()
                .set(Widget.FONT, new ScaledFont(this.font, value))
                .set(InterfaceThemeUtils.HEADING_FONT, new ScaledFont(this.heading, value))
                .set(InterfaceThemeUtils.DISPLAY_FONT, new ScaledFont(this.display, value))
                .set(InterfaceThemeUtils.ENTRY_FONT, new ScaledFont(this.display, value * ENTRY_SHARE))
                .set(InterfaceThemeUtils.NAME_FONT, new ScaledFont(this.heading, value * NAME_SHARE))
                .set(InterfaceThemeUtils.SCALE, value)
                .set(Widget.TEXT_COLOR, PaletteUtils.TEXT)
                .set(Widget.HIGHLIGHT_TEXT_COLOR, PaletteUtils.AMBER_BRIGHT)
                .set(Widget.DISABLED_TEXT_COLOR, PaletteUtils.TEXT_MUTED)
                .set(Widget.FILL_COLOR, PaletteUtils.FIELD)
                .set(Widget.PRESSED_FILL_COLOR, PaletteUtils.INK)
                .set(Widget.FRAME_COLOR, PaletteUtils.EDGE)
                .set(Widget.FOCUS_COLOR, PaletteUtils.AMBER)
                .set(Widget.SELECTION_COLOR, PaletteUtils.AMBER_DARK)
                .set(Widget.FRAME_THICKNESS, thickness)
                .set(Widget.FIELD_PADDING, scale.of(FIELD_PADDING))
                .set(Widget.ROW_HEIGHT, (float) scale.round(ROW_HEIGHT))
                .set(Widget.FIELD, this.createFlat(PaletteUtils.FIELD, PaletteUtils.EDGE, FIELD_LIGHT, FlatBox.Accent.NONE, thickness))
                .set(Widget.SELECTION, this.createFlat(SELECTION_FILL, CLEAR, CLEAR, FlatBox.Accent.LEFT, thickness))
                .set(Panel.STYLE, new SlicedBox(this.pictures, this.panel, value, PictureRenderer.OPAQUE_WHITE))
                .set(Button.STYLE, this.buttonSkin.createStyle(value))
                .set(InterfaceThemeUtils.TAB, this.createTabStyle(thickness))
                .set(InterfaceThemeUtils.SMALL, this.createSmallStyle(thickness))
                .set(Button.ICON_INSET, ICON_INSET)
                .set(Button.SKIN, this.buttonSkin)
                .set(ComboBox.SKIN, this.comboBoxSkin)
                .set(CheckBox.SKIN, this.checkBoxSkin)
                .set(ScrollBar.SKIN, this.scrollBarSkin)
                .set(Slider.SKIN, this.sliderSkin)
                .set(Slider.THUMB_WIDTH, (float) scale.round(MenuForm.ROW_HEIGHT))
                .set(UiLayer.MODAL_BACKDROP_COLOR, MODAL_BACKDROP_COLOR)
                .build();
    }

    private @NotNull FlatBox createFlat(int fill, int edge, int light, @NotNull FlatBox.Accent accent, float thickness) {
        return new FlatBox(this.textures, fill, edge, light, accent, PaletteUtils.AMBER, thickness);
    }

    private @NotNull ButtonStyle createTabStyle(float thickness) {
        return new ButtonStyle(this.createFlat(TAB_FILL, CLEAR, CLEAR, FlatBox.Accent.NONE, thickness),
                               this.createFlat(TAB_HOVER_FILL, CLEAR, CLEAR, FlatBox.Accent.NONE, thickness),
                               this.createFlat(PaletteUtils.INK, CLEAR, CLEAR, FlatBox.Accent.NONE, thickness),
                               this.createFlat(TAB_FILL, CLEAR, CLEAR, FlatBox.Accent.NONE, thickness),
                               this.createFlat(TAB_SELECTED_FILL, CLEAR, FIELD_LIGHT, FlatBox.Accent.NONE, thickness));
    }

    private @NotNull ButtonStyle createSmallStyle(float thickness) {
        return new ButtonStyle(this.createFlat(SMALL_FILL, PaletteUtils.EDGE, FIELD_LIGHT, FlatBox.Accent.NONE, thickness),
                               this.createFlat(SMALL_HOVER_FILL, PaletteUtils.EDGE_LIGHT, FIELD_LIGHT, FlatBox.Accent.NONE, thickness),
                               this.createFlat(SMALL_PRESSED_FILL, PaletteUtils.AMBER, CLEAR, FlatBox.Accent.NONE, thickness),
                               this.createFlat(SMALL_DISABLED_FILL, PaletteUtils.EDGE, CLEAR, FlatBox.Accent.NONE, thickness),
                               this.createFlat(SMALL_HOVER_FILL, PaletteUtils.AMBER, FIELD_LIGHT, FlatBox.Accent.BOTTOM, thickness));
    }

    /**
     * Returns the body font at a scale.
     *
     * @param scale the scale
     * @return the font
     */
    public @NotNull Font getBodyFont(@NotNull InterfaceScale scale) {
        return this.getTheme(scale).get(Widget.FONT);
    }

    /**
     * Returns the heading font at a scale.
     *
     * @param scale the scale
     * @return the font
     */
    public @NotNull Font getHeadingFont(@NotNull InterfaceScale scale) {
        return this.getTheme(scale).get(InterfaceThemeUtils.HEADING_FONT);
    }

    /**
     * Returns the display font at a scale.
     *
     * @param scale the scale
     * @return the font
     */
    public @NotNull Font getDisplayFont(@NotNull InterfaceScale scale) {
        return this.getTheme(scale).get(InterfaceThemeUtils.DISPLAY_FONT);
    }

    /**
     * @return the soft textures of the interface
     */
    public @NotNull InterfaceTextures getTextures() {
        return this.textures;
    }

    /**
     * Returns the accent colour of a faction.
     *
     * @param faction the faction, or {@code null} for none
     * @return the packed colour: teal for the Seren, orange for the Faber, violet for the Caligo, amber for another or none
     */
    public int getAccent(@Nullable Faction faction) {
        if (faction == null) {
            return PaletteUtils.AMBER;
        }

        return switch (faction.getId().getName()) {
            case SEREN -> PaletteUtils.SEREN;
            case FABER -> PaletteUtils.FABER;
            case CALIGO -> PaletteUtils.CALIGO;
            default -> PaletteUtils.AMBER;
        };
    }

    /**
     * Returns the plan of a map, laid out at the first call and closed with the skin.
     *
     * @param map the map
     * @return the plan
     */
    public @NotNull MapPreview getPreview(@NotNull MapModel map) {
        return this.previews.computeIfAbsent(map, model -> new MapPreview(model, this.findGroundColors(MapDetailsUtils.getTileset(model))));
    }

    /**
     * Finds the colours of the grounds of a tileset for the plans of the maps.
     *
     * @param tileset the name of the tileset
     * @return the colours, or {@code null} if the tileset cannot be read or lacks a ground
     */
    public @Nullable GroundColors findGroundColors(@NotNull String tileset) {
        if (!this.groundColors.containsKey(tileset)) {
            this.groundColors.put(tileset, this.readGroundColors(tileset));
        }

        return this.groundColors.get(tileset);
    }

    private @Nullable GroundColors readGroundColors(@NotNull String tileset) {
        try {
            return GroundColors.read(this.resources, tileset);
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    /**
     * @return the client time the menus last set, in milliseconds
     */
    public long getTime() {
        return this.fades.getTime();
    }

    /**
     * Sets the client time the backdrop and the highlights run on.
     *
     * @param time the client time in milliseconds
     */
    public void setTime(long time) {
        this.fades.setTime(time);
    }


    /**
     * Draws the living backdrop over the whole canvas at the time last set.
     *
     * @param canvas the canvas
     * @param scale  the scale of the menus
     * @param shade  how much the backdrop is darkened, {@code 0} to {@code 1}
     */
    public void drawBackdrop(@NotNull Canvas canvas, @NotNull InterfaceScale scale, float shade) {
        this.backdrop.draw(canvas, this.getTime(), scale.getValue(), shade);
    }

    /**
     * Draws a framed panel.
     *
     * @param canvas the canvas
     * @param scale  the scale of the frame
     * @param x      the left edge
     * @param y      the top edge
     * @param width  the width
     * @param height the height
     */
    public void drawPanel(@NotNull Canvas canvas, @NotNull InterfaceScale scale, float x, float y, float width, float height) {
        SlicedBox.draw(this.pictures, canvas, this.panel, x, y, width, height, scale.getValue(), PictureRenderer.OPAQUE_WHITE);
    }

    /**
     * Draws the band behind a row of a list or a table: a dark fill with an accent bar at its left.
     *
     * @param canvas the canvas
     * @param scale  the scale of the menus
     * @param x      the left edge
     * @param y      the top edge
     * @param width  the width
     * @param height the height
     * @param accent the packed colour of the accent bar
     */
    public void drawRowBand(@NotNull Canvas canvas, @NotNull InterfaceScale scale, float x, float y, float width, float height, int accent) {
        canvas.fillRectangle(x, y, width, height, PaletteUtils.withAlpha(PaletteUtils.BAND, BAND_ALPHA));
        DrawUtils.drawShadeDown(canvas, this.textures, x, y + height * HALF, width, height * HALF, PaletteUtils.withAlpha(PaletteUtils.INK, HALF));
        canvas.fillRectangle(x, y, scale.of(BAND_ACCENT_WIDTH), height, accent);
    }

    /**
     * Draws the band of one side of a game: its number at the left behind the accent of its faction, and at the right the stripe of its colour.
     *
     * @param canvas the canvas
     * @param scale  the scale of the menu
     * @param x      the left edge
     * @param y      the top edge
     * @param width  the width
     * @param height the height
     * @param number the number of the side
     * @param accent the packed colour of the accent
     * @param color  the packed colour of the side, or {@code 0} for a side nobody plays
     */
    public void drawSide(@NotNull Canvas canvas, @NotNull InterfaceScale scale, float x, float y, float width, float height,
                         int number, int accent, int color) {
        Font sideFont = this.getBodyFont(scale);
        float stripe = scale.of(SIDE_STRIPE_WIDTH);

        this.drawRowBand(canvas, scale, x, y, width, height, accent);

        if (color != 0) {
            canvas.fillRectangle(x + width - stripe, y, stripe, height, color);
        }

        DrawUtils.drawCentered(canvas, sideFont, Integer.toString(number), x + scale.of(SIDE_NUMBER_WIDTH) * HALF,
                               y + (height - sideFont.getLineHeight()) * HALF, CARD_SHADOW, color != 0 ? PaletteUtils.TEXT : PaletteUtils.TEXT_MUTED);
    }

    /**
     * Draws the card of a side: the portrait of its faction cut to the card, darkened towards the bottom, with the accent of the faction at
     * the left, the faction's name in the heading font and a caption above it. A side of no known faction shows a question mark.
     *
     * @param canvas  the canvas
     * @param scale   the scale of the menus
     * @param faction the faction, or {@code null} for an unknown one
     * @param x       the left edge
     * @param y       the top edge
     * @param width   the width
     * @param height  the height
     * @param name    the name shown in the heading font
     * @param caption the caption shown above the name
     * @throws IOException if the portrait or the emblem cannot be read
     */
    public void drawCard(@NotNull Canvas canvas, @NotNull InterfaceScale scale, @Nullable Faction faction,
                         float x, float y, float width, float height, @NotNull String name, @NotNull String caption) throws IOException {
        int accent = this.getAccent(faction);
        Font headingFont = this.getHeadingFont(scale);
        Font bodyFont = this.getBodyFont(scale);
        float inset = scale.of(CARD_INSET);
        float shadow = scale.of(CARD_SHADOW);

        canvas.setClip((int) x, (int) y, (int) width, (int) height);

        if (faction != null) {
            this.drawPortrait(canvas, faction, x, y, width, height, PictureRenderer.OPAQUE_WHITE);
        } else {
            Font displayFont = this.getDisplayFont(scale);

            canvas.fillRectangle(x, y, width, height, PaletteUtils.INK);
            this.drawGlow(canvas, x + width * HALF, y + height * HALF, width * HALF, height * HALF, PaletteUtils.withAlpha(accent, CARD_GLOW_ALPHA));
            DrawUtils.drawCentered(canvas, displayFont, UNKNOWN, x + width * HALF, y + (height - displayFont.getLineHeight()) * HALF, shadow,
                                   PaletteUtils.TEXT_SECONDARY);
        }

        DrawUtils.drawShadeDown(canvas, this.textures, x, y + height * (1 - CARD_SHADE_SHARE), width, height * CARD_SHADE_SHARE,
                                PaletteUtils.withAlpha(PaletteUtils.INK, CARD_SHADE_ALPHA));
        canvas.setClip(0, 0, -1, -1);

        canvas.fillRectangle(x, y, scale.of(CARD_ACCENT_WIDTH), height, accent);
        canvas.drawRectangle(x, y, width, height, Math.max(1, Math.round(scale.getValue())), PaletteUtils.EDGE);
        DrawUtils.drawShadowed(canvas, headingFont, name, x + inset, y + height - inset - headingFont.getLineHeight(), shadow, PaletteUtils.TEXT);
        DrawUtils.drawShadowed(canvas, bodyFont, caption, x + inset, y + height - inset - headingFont.getLineHeight() - bodyFont.getLineHeight(),
                               shadow, accent);
    }

    /**
     * Draws a picture into a rectangle with linear sampling, from the detail picture of the drawn size.
     *
     * @param canvas  the canvas
     * @param key     the resource key of the picture
     * @param x       the left edge of the rectangle
     * @param y       the top edge of the rectangle
     * @param width   the width of the rectangle
     * @param height  the height of the rectangle
     * @param scaling how the picture is scaled into the rectangle
     * @param color   the packed colour multiplied with the picture
     * @throws IOException if the picture cannot be read
     */
    public void drawPicture(@NotNull Canvas canvas, @NotNull ResourceKey key, float x, float y, float width, float height,
                            @NotNull PictureScaling scaling, int color) throws IOException {
        DetailSet<Picture> details = this.pictures.getDetails(key);
        Picture picture = details.getResource();
        float scaleX = width / picture.getWidth();
        float scaleY = height / picture.getHeight();
        float scale = scaling == PictureScaling.FIT ? Math.min(scaleX, scaleY) : Math.max(scaleX, scaleY);
        Texture texture = this.pictures.getTexture(details.find(canvas.getPixelScaleX() * scale), PictureRenderer.NO_TEAM_COLOR);

        switch (scaling) {
            case STRETCH -> canvas.drawTexture(texture, x, y, width, height, color);
            case FIT -> {
                float drawnWidth = picture.getWidth() * scale;
                float drawnHeight = picture.getHeight() * scale;

                canvas.drawTexture(texture, x + (width - drawnWidth) * HALF, y + (height - drawnHeight) * HALF, drawnWidth, drawnHeight, color);
            }
            case FILL -> {
                float shownWidth = width / scale / picture.getWidth();
                float shownHeight = height / scale / picture.getHeight();
                float left = (1 - shownWidth) * HALF;
                float top = (1 - shownHeight) * HALF;

                canvas.drawTexture(texture, x, y, width, height, left, top, left + shownWidth, top + shownHeight, color);
            }
        }
    }

    /**
     * Returns the height the logo has at a width.
     *
     * @param width the width of the logo
     * @return the height of the logo at its aspect ratio
     * @throws IOException if the logo cannot be read
     */
    public float getLogoHeight(float width) throws IOException {
        Picture logo = this.pictures.getPicture(LOGO);

        return width * logo.getHeight() / logo.getWidth();
    }

    /**
     * Draws the logo at its aspect ratio.
     *
     * @param canvas the canvas
     * @param left   the left coordinate of the logo
     * @param top    the top coordinate of the logo
     * @param width  the width of the logo
     * @param color  the packed colour multiplied with the logo
     * @throws IOException if the logo cannot be read
     */
    public void drawLogo(@NotNull Canvas canvas, float left, float top, float width, int color) throws IOException {
        this.drawPicture(canvas, LOGO, left, top, width, this.getLogoHeight(width), PictureScaling.FIT, color);
    }

    /**
     * Draws the emblem of a faction in a square.
     *
     * @param canvas  the canvas
     * @param faction the faction
     * @param centerX the horizontal centre of the square
     * @param centerY the vertical centre of the square
     * @param size    the side of the square
     * @param color   the packed colour multiplied with the emblem
     * @throws IOException if the emblem cannot be read
     */
    public void drawEmblem(@NotNull Canvas canvas, @NotNull Faction faction, float centerX, float centerY, float size, int color) throws IOException {
        this.drawPicture(canvas, ResourceKey.of(EMBLEM_FOLDER + faction.getId().getName()), centerX - size * HALF, centerY - size * HALF, size, size,
                         PictureScaling.FIT, color);
    }

    /**
     * Draws the portrait of a faction covering a rectangle, or its emblem on dark ground if the faction has no portrait.
     *
     * @param canvas  the canvas
     * @param faction the faction
     * @param x       the left edge of the rectangle
     * @param y       the top edge of the rectangle
     * @param width   the width of the rectangle
     * @param height  the height of the rectangle
     * @param color   the packed colour multiplied with the portrait
     * @throws IOException if the portrait or the emblem cannot be read
     */
    public void drawPortrait(@NotNull Canvas canvas, @NotNull Faction faction, float x, float y, float width, float height, int color) throws IOException {
        ResourceKey portrait = ResourceKey.of(PORTRAIT_FOLDER + faction.getId().getName());

        if (this.pictures.findPicture(portrait) == null) {
            canvas.fillRectangle(x, y, width, height, PaletteUtils.fade(PaletteUtils.INK, PaletteUtils.getAlpha(color)));
            this.drawEmblem(canvas, faction, x + width * HALF, y + height * HALF, Math.min(width, height) * HALF, color);

            return;
        }

        this.drawPicture(canvas, portrait, x, y, width, height, PictureScaling.FILL, color);
    }

    /**
     * Draws a glow added onto what lies below.
     *
     * @param canvas  the canvas
     * @param centerX the horizontal centre
     * @param centerY the vertical centre
     * @param radiusX the horizontal radius
     * @param radiusY the vertical radius
     * @param color   the packed colour; its alpha is the strength
     */
    public void drawGlow(@NotNull Canvas canvas, float centerX, float centerY, float radiusX, float radiusY, int color) {
        DrawUtils.drawGlow(canvas, this.textures, centerX, centerY, radiusX, radiusY, color);
    }


    /**
     * Disposes resources.
     * <p>
     * Releases the soft textures, the fonts the skin read and the textures of the menu pictures.
     */
    @Override
    public void close() {
        for (MapPreview preview : this.previews.values()) {
            preview.close();
        }

        this.previews.clear();

        closeOpened(this.pictures, this.heading, this.display, this.textures);
    }
}
