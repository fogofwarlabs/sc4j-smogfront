package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.client.render.residency.Residency;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidencyPolicies;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidencyPool;
import org.fogofwarlabs.sc4j.engine.client.text.BitmapFont;
import org.fogofwarlabs.sc4j.engine.client.text.TextColorHook;
import org.fogofwarlabs.sc4j.engine.game.GameDefinition;
import org.fogofwarlabs.sc4j.engine.mod.ModContext;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.smogfront.campaign.Campaign;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignLibrary;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignPlay;
import org.fogofwarlabs.sc4j.smogfront.campaign.FileCampaignProgressStore;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuSkin;
import org.fogofwarlabs.sc4j.smogfront.client.menu.SmogfrontOptions;
import org.fogofwarlabs.sc4j.smogfront.client.sound.SmogfrontMusic;
import org.fogofwarlabs.sc4j.smogfront.client.sound.SmogfrontSounds;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Holds what the game's client scenes share: the client, the content, the maps, the games, the campaign, the sprites of the visuals, the font and the
 * skin of the HUD, and the look of the menus, the sounds, the music, the options and the texts.
 */
public final class SmogfrontClient implements AutoCloseable {
    private static final @NotNull ResourceKey FONT = ResourceKey.of("body");
    private static final @NotNull String PICTURE_POOL = "smogfront pictures";
    private static final @NotNull String CAMPAIGN_FOLDER = "campaign";

    /**
     * Opens the shared services of the game's scenes.
     *
     * @param client    the client
     * @param content   the game's content
     * @param maps      the game's maps
     * @param campaigns the game's campaign files, of which the launch options of the run name one
     * @return the created {@link SmogfrontClient} instance, closed by the caller
     * @throws IOException if the campaign file, the font, a sprite sheet, a picture of the skin or of the menus or a sound cannot be read
     */
    public static @NotNull SmogfrontClient open(@NotNull SceneClient client, @NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps,
                                                @NotNull CampaignLibrary campaigns) throws IOException {
        GameDefinition definition = client.getRun().getGameDefinition();
        SmogfrontGames games = new SmogfrontGames(definition, content, maps);
        Campaign campaign = campaigns.load(client.getLaunchRequest().getOptions().get(SmogfrontOptions.LAUNCH_CAMPAIGN));
        Residency residency = new Residency(client.getUploads());
        ResidencyPool pictures = residency.createPool(PICTURE_POOL, ResidencyPolicies.residentAtOpen());
        GameSprites sprites = null;
        BitmapFont font = null;
        SmogfrontSkin skin = null;
        MenuSkin menuSkin = null;

        try {
            sprites  = GameSprites.open(client.getGraphicsDevice(), residency, content.getPack(), definition.getContentDefinition());
            font     = BitmapFont.load(client.getGraphicsDevice(), content.getPack(), FONT, TextColorHook.NONE);
            menuSkin = MenuSkin.open(client, content, font, pictures);
            skin     = SmogfrontSkin.open(client, content, menuSkin, pictures);

            return new SmogfrontClient(client, content, maps, games, campaign, sprites, residency, font, skin, menuSkin,
                                       SmogfrontSounds.open(client, content));
        } catch (IOException | RuntimeException exception) {
            closeOpened(skin, menuSkin, font, sprites, residency);

            throw exception;
        }
    }

    /**
     * Closes what {@link #open} opened before it failed, in reverse order.
     */
    private static void closeOpened(@Nullable SmogfrontSkin skin, @Nullable MenuSkin menuSkin, @Nullable BitmapFont font,
                                    @Nullable GameSprites sprites, @NotNull Residency residency) {
        IgnoreException.execute(
                () -> {
                    if (skin != null) {
                        skin.close();
                    }
                },
                () -> {
                    if (menuSkin != null) {
                        menuSkin.close();
                    }
                },
                () -> {
                    if (font != null) {
                        font.close();
                    }
                },
                () -> {
                    if (sprites != null) {
                        sprites.close();
                    }
                },
                residency::close
        );
    }


    private final @NotNull SceneClient client;

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;
    private final @NotNull SmogfrontGames games;
    private final @NotNull CampaignPlay campaign;

    private final @NotNull GameSprites sprites;
    private final @NotNull Residency residency;
    private final @NotNull BitmapFont font;
    private final @NotNull SmogfrontSkin skin;

    private final @NotNull MenuSkin menuSkin;
    private final @NotNull SmogfrontSounds sounds;
    private final @NotNull SmogfrontMusic music;
    private final @NotNull SmogfrontOptions options;
    private final @NotNull GameTexts texts;

    private SmogfrontClient(@NotNull SceneClient client,
                            @NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps, @NotNull SmogfrontGames games, @NotNull Campaign campaign,
                            @NotNull GameSprites sprites, @NotNull Residency residency, @NotNull BitmapFont font, @NotNull SmogfrontSkin skin,
                            @NotNull MenuSkin menuSkin, @NotNull SmogfrontSounds sounds) {
        ModContext context = client.getRun().getContext();
        SmogfrontOptions options = new SmogfrontOptions(client.getRun(), client.getLaunchRequest().getOptions().get(SmogfrontOptions.LAUNCH_NAME));

        context.setLocale(options.getLanguage().getLocale());

        this.client = client;

        this.content  = content;
        this.maps     = maps;
        this.games    = games;
        this.campaign = new CampaignPlay(campaign, new FileCampaignProgressStore(context.getFiles().getFolder(CAMPAIGN_FOLDER)));

        this.sprites   = sprites;
        this.residency = residency;
        this.font      = font;
        this.skin      = skin;

        this.menuSkin = menuSkin;
        this.sounds   = sounds;
        this.music    = new SmogfrontMusic(client, content.getPack());
        this.options  = options;
        this.texts    = new GameTexts(content, context);
    }

    /**
     * @return the client the scenes run on
     */
    public @NotNull SceneClient getClient() {
        return this.client;
    }

    /**
     * @return the game's content
     */
    public @NotNull SmogfrontContent getContent() {
        return this.content;
    }

    /**
     * @return the game's maps
     */
    public @NotNull SmogfrontMaps getMaps() {
        return this.maps;
    }

    /**
     * @return the setups and games of the run's game definition
     */
    public @NotNull SmogfrontGames getGames() {
        return this.games;
    }

    /**
     * @return the campaign as the person at this machine plays it, without missions if the campaign file of the run has none
     */
    public @NotNull CampaignPlay getCampaign() {
        return this.campaign;
    }

    /**
     * @return the sprites of the visual types of the game's content and the block sheets of the pack, possibly still uploading
     */
    public @NotNull GameSprites getSprites() {
        return this.sprites;
    }

    /**
     * @return the residency of the textures of the game, whose pools the scenes share or add to
     */
    public @NotNull Residency getResidency() {
        return this.residency;
    }

    /**
     * @return the font of the game's texts
     */
    public @NotNull BitmapFont getFont() {
        return this.font;
    }

    /**
     * @return the skin of the HUD: the HUD themes and the cursors
     */
    public @NotNull SmogfrontSkin getSkin() {
        return this.skin;
    }

    /**
     * @return the look of the menus: their theme, the screen pictures, the logo and the emblems
     */
    public @NotNull MenuSkin getMenuSkin() {
        return this.menuSkin;
    }

    /**
     * @return the sounds of the game
     */
    public @NotNull SmogfrontSounds getSounds() {
        return this.sounds;
    }

    /**
     * @return the music of the game
     */
    public @NotNull SmogfrontMusic getMusic() {
        return this.music;
    }

    /**
     * @return the options the options screen changes
     */
    public @NotNull SmogfrontOptions getOptions() {
        return this.options;
    }

    /**
     * @return the texts of the game's screens in the current language of the run
     */
    public @NotNull GameTexts getTexts() {
        return this.texts;
    }


    /**
     * Disposes resources: closes the music and the sounds and releases the pictures of the skin and of the menus, the font texture and the
     * textures of the sprites.
     */
    @Override
    public void close() {
        IgnoreException.execute(
                this.music::close,
                this.sounds::close,
                this.skin::close,
                this.menuSkin::close,
                this.font::close,
                this.sprites::close,
                this.residency::close
        );
    }
}
