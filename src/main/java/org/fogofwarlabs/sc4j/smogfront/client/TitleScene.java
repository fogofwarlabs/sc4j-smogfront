package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Button;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.ButtonStyle;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.StyleKey;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.mod.ModRun;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSessionFactory;
import org.fogofwarlabs.sc4j.net.NetworkClock;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignLibrary;
import org.fogofwarlabs.sc4j.smogfront.client.campaign.CampaignScene;
import org.fogofwarlabs.sc4j.smogfront.client.campaign.MissionLauncher;
import org.fogofwarlabs.sc4j.smogfront.client.menu.*;
import org.fogofwarlabs.sc4j.smogfront.client.net.NetworkScene;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceThemeUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.editor.EditorScene;
import org.fogofwarlabs.sc4j.smogfront.editor.EditorText;
import org.fogofwarlabs.sc4j.smogfront.editor.EditorTexts;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.net.SmogfrontRoomRules;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows the title over the living backdrop: the logo at the left, under it the ways to play as large lines of text, and at the bottom a band
 * with the other entries. The ways to play are Campaign, which opens the missions ({@link CampaignScene}) and shows only if the campaign of the
 * run has missions, Skirmish, which opens the game setup ({@link SetupScene}), Multiplayer, which asks for the network ({@link NetworkScene}),
 * and Custom Games, which opens the custom maps ({@link CustomGamesScene}). The band has Replays, which opens the saved replays
 * ({@link ReplaysScene}), Map Editor, which opens the map editor ({@link EditorScene}), Options, which opens the options ({@link OptionsPopupUtils}),
 * Credits, which opens the credits ({@link CreditsScene}), and at its right Quit, which ends the run. When the menu opens, the ways to play
 * slide in from the left one after another.
 * <p>
 * The title is the client's retained scene: it stays open while another scene shows and closes with the client, and the shared services of the
 * game's scenes close with it. It keeps one game setup, so the choices of the last game show again, and one map editor, so the edited map shows
 * again.
 */
public final class TitleScene extends MenuScene {
    private static final @NotNull String NAME = "title";

    private static final int LOGO_WIDTH = 440;
    private static final int LOGO_TOP = 34;
    private static final int COLUMN_LEFT = 72;
    private static final float COLUMN_LEFT_SHARE = 0.055f;
    private static final int ENTRY_GAP = 22;
    private static final int ENTRY_WIDTH = 440;
    private static final int ENTRY_HEIGHT = 48;

    private static final int BAND_HEIGHT = 56;
    private static final int LINK_PADDING = 44;

    private static final float BAND_ALPHA = 0.78f;
    private static final float SHADE_WIDTH_SHARE = 0.66f;
    private static final float SHADE_ALPHA = 0.7f;
    private static final float LOGO_GLOW_ALPHA = 0.22f;
    private static final float LOGO_GLOW_PULSE = 0.0009f;
    private static final float LOGO_FADE_TIME = 700;
    private static final float ENTRY_DELAY = 70;
    private static final float ENTRY_TIME = 320;
    private static final float ENTRY_SLIDE = 60;
    private static final float STREAK_CENTER = 0.5f;
    private static final float HALF = 0.5f;

    /**
     * Creates the first scene of the game's client: opens the shared services of the game's scenes and starts with the title, kept open as the
     * client's retained scene.
     *
     * @param client    the client
     * @param content   the game's content
     * @param maps      the game's maps
     * @param campaigns the game's campaign files
     * @return the first scene
     * @throws ModException if the run has no games or the shared services cannot be opened
     */
    public static @NotNull ClientScene createFirstScene(@NotNull SceneClient client, @NotNull SmogfrontContent content,
                                                        @NotNull SmogfrontMaps maps, @NotNull CampaignLibrary campaigns) throws ModException {
        ModRun run = client.getRun();
        RoomSessionFactory rooms = new RoomSessionFactory(client.getWork(), NetworkClock.SYSTEM, run.getIdentity(), run.requireGames(),
                                                          SmogfrontRoomRules.createNetworkSettings(), run.getReplays().findWritingFormat());
        SmogfrontClient shared;

        try {
            shared = SmogfrontClient.open(client, content, maps, campaigns);
        } catch (IOException | IllegalArgumentException exception) {
            throw ModException.create(exception, "The Smogfront client cannot be opened: {0}", exception.getMessage());
        }

        TitleScene title = new TitleScene(shared, rooms);

        client.getScenes().setRetainedScene(title);

        return title;
    }


    private final @NotNull MissionLauncher launcher;
    private final @NotNull SetupScene setup;
    private final @NotNull EditorScene editor;
    private final @NotNull RoomSessionFactory rooms;

    private final @NotNull List<@NotNull Button> entries;
    private final @NotNull List<@NotNull Button> links;

    private TitleScene(@NotNull SmogfrontClient shared, @NotNull RoomSessionFactory rooms) {
        super(shared);

        this.launcher = new MissionLauncher(shared, this);
        this.setup    = new SetupScene(shared, this);
        this.editor   = new EditorScene(shared, this);
        this.rooms    = rooms;

        this.entries = new ArrayList<>();
        this.links   = new ArrayList<>();
    }

    /**
     * Returns how much the backdrop behind the menu is darkened.
     *
     * @return {@code 0}: the title shows the backdrop whole
     */
    @Override
    protected float getShade() {
        return 0;
    }


    /**
     * Creates the layer of the menu with its widgets and their handlers at the scale of the menu ({@link #getScale}, {@link #getTheme}); called
     * each time the scene opens and when the scale or the language changes. The menu keeps what the person chose outside the layer, so that a
     * new layer shows it.
     * <p>
     * The menu has the entries Campaign, the default, if the campaign of the run has missions, Skirmish, else the default, Multiplayer and Custom
     * Games, and the links Replays, Map Editor, Options, Credits and Quit, the cancel button.
     *
     * @return the layer
     */
    @Override
    protected @NotNull UiLayer createLayer() {
        SmogfrontClient shared = this.getShared();
        GameTexts texts = shared.getTexts();
        EditorTexts editorTexts = EditorTexts.of(shared.getClient().getRun().getContext().getLocale());
        UiLayer menu = new UiLayer(NAME, this.getTheme(), false);

        this.entries.clear();
        this.links.clear();

        if (!shared.getCampaign().getCampaign().getMissions().isEmpty()) {
            this.addEntry(menu, texts.get(GameText.TITLE_CAMPAIGN), () -> this.show(this.launcher.createMissionList()));
        }

        this.addEntry(menu, texts.get(GameText.TITLE_SKIRMISH), () -> this.show(this.setup));
        this.addEntry(menu, texts.get(GameText.TITLE_MULTIPLAYER), () -> this.show(new NetworkScene(shared, this, this.rooms)));
        this.addEntry(menu, texts.get(GameText.TITLE_CUSTOM_GAMES), () -> this.show(new CustomGamesScene(shared, this)));

        this.addLink(menu, texts.get(GameText.TITLE_REPLAYS), () -> this.show(new ReplaysScene(shared, this)));
        this.addLink(menu, editorTexts.get(EditorText.TITLE_ENTRY), () -> this.show(this.editor));
        this.addLink(menu, texts.get(GameText.TITLE_OPTIONS), () -> OptionsPopupUtils.open(shared));
        this.addLink(menu, texts.get(GameText.TITLE_CREDITS), () -> this.show(new CreditsScene(shared, this)));
        this.addLink(menu, texts.get(GameText.TITLE_QUIT), () -> shared.getClient().requestQuit());

        this.entries.getFirst().setDefault(true);
        this.links.getLast().setCancel(true);

        return menu;
    }

    private void show(@NotNull ClientScene scene) {
        this.getShared().getClient().getScenes().replace(scene);
    }

    private void addEntry(@NotNull UiLayer menu, @NotNull String text, @NotNull Runnable action) {
        this.entries.add(this.addButton(menu, text, InterfaceThemeUtils.ENTRY, action));
    }

    private void addLink(@NotNull UiLayer menu, @NotNull String text, @NotNull Runnable action) {
        this.links.add(this.addButton(menu, text, InterfaceThemeUtils.LINK, action));
    }

    private @NotNull Button addButton(@NotNull UiLayer menu, @NotNull String text, @NotNull StyleKey<ButtonStyle> style, @NotNull Runnable action) {
        Button button = new Button(text);

        button.setStyleKey(style);
        menu.add(button);
        menu.getController().bind(button).onActivated(pressed -> action.run());

        return button;
    }

    /**
     * Places the layer of the menu on the surface before it is drawn.
     * <p>
     * The layer covers the surface. The entries stand under the logo at the left, each sliding in a little after the one above it; the links
     * stand in the band at the bottom, the last one at its right.
     *
     * @param surface the surface
     * @param menu    the layer of the menu
     * @throws IOException if the logo cannot be read
     */
    @Override
    protected void placeLayer(@NotNull Canvas surface, @NotNull UiLayer menu) throws IOException {
        InterfaceScale scale = this.getScale();
        Font font = this.getTheme().get(InterfaceThemeUtils.NAME_FONT);
        float left = this.findColumnLeft(surface);
        float entryTop = scale.of(LOGO_TOP + ENTRY_GAP) + this.getShared().getMenuSkin().getLogoHeight(scale.of(LOGO_WIDTH));
        float bandTop = surface.getHeight() - scale.of(BAND_HEIGHT);
        float linkLeft = left - scale.of(LINK_PADDING) * HALF;

        menu.setBounds(0, 0, surface.getWidth(), surface.getHeight());

        for (int index = 0; index < this.entries.size(); index++) {
            float eased = ease(this.getOpenTime() - index * ENTRY_DELAY, ENTRY_TIME);

            this.entries.get(index).setBounds(left - scale.of(ENTRY_SLIDE) * (1 - eased), entryTop + index * scale.of(ENTRY_HEIGHT),
                                              scale.of(ENTRY_WIDTH), scale.of(ENTRY_HEIGHT));
        }

        for (Button link : this.links) {
            float width = font.measure(link.getText()) + scale.of(LINK_PADDING);
            boolean last = link == this.links.getLast();

            link.setBounds(last ? surface.getWidth() - left - width + scale.of(LINK_PADDING) * HALF : linkLeft, bandTop, width,
                           scale.of(BAND_HEIGHT));

            linkLeft += width;
        }
    }

    private float findColumnLeft(@NotNull Canvas surface) {
        return Math.max(surface.getWidth() * COLUMN_LEFT_SHARE, this.getScale().of(COLUMN_LEFT));
    }

    /**
     * Draws what shows between the background and the placed layer of the menu.
     * <p>
     * Draws a soft shade at the left of the surface, the band of the links, a faint glow that breathes behind the logo, and the logo, which fades
     * in when the menu opens.
     *
     * @param surface the surface
     * @param menu    the placed layer of the menu
     * @throws IOException if the logo cannot be read
     */
    @Override
    protected void drawUnder(@NotNull Canvas surface, @NotNull UiLayer menu) throws IOException {
        MenuSkin skin = this.getShared().getMenuSkin();
        InterfaceScale scale = this.getScale();
        float logoWidth = scale.of(LOGO_WIDTH);
        float logoHeight = skin.getLogoHeight(logoWidth);
        float logoLeft = this.findColumnLeft(surface);
        float logoTop = scale.of(LOGO_TOP);
        float bandTop = surface.getHeight() - scale.of(BAND_HEIGHT);
        float pulse = HALF + HALF * (float) Math.sin(skin.getTime() * LOGO_GLOW_PULSE);
        float shown = ease(this.getOpenTime(), LOGO_FADE_TIME);

        surface.drawTexture(skin.getTextures().getStreak(), 0, 0, surface.getWidth() * SHADE_WIDTH_SHARE, surface.getHeight(), STREAK_CENTER, 0, 1, 1,
                            PaletteUtils.withAlpha(PaletteUtils.INK, SHADE_ALPHA));
        surface.fillRectangle(0, bandTop, surface.getWidth(), scale.of(BAND_HEIGHT), PaletteUtils.withAlpha(PaletteUtils.INK, BAND_ALPHA));
        surface.fillRectangle(0, bandTop, surface.getWidth(), Math.max(1, scale.round(1)), PaletteUtils.EDGE);
        skin.drawGlow(surface, logoLeft + logoWidth * HALF, logoTop + logoHeight * HALF, logoWidth * HALF * (1 + HALF * pulse), logoHeight * HALF,
                      PaletteUtils.withAlpha(PaletteUtils.AMBER, LOGO_GLOW_ALPHA * shown * (HALF + HALF * pulse)));
        skin.drawLogo(surface, logoLeft, logoTop, logoWidth, PaletteUtils.withAlpha(PictureRenderer.OPAQUE_WHITE, shown));
    }

    /**
     * Closes the scene and releases what it holds. A switcher closes a scene it opened when the scene is left or the switcher closes, and the
     * retained scene only when the switcher closes, also if it never opened it. It closes no other scene it never opened.
     * <p>
     * Drops the layer of the menu and closes the shared services of the game's scenes.
     */
    @Override
    public void close() {
        super.close();

        this.getShared().close();
    }
}
