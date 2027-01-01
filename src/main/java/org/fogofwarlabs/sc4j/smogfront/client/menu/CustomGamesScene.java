package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.LayerController;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.GameSetup;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.smogfront.client.GameScene;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.TitleScene;
import org.fogofwarlabs.sc4j.smogfront.client.run.LoadingScene;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.*;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapForce;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapPlayer;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows the setup of a game of a custom map with one person: the custom maps, the plan and the details of the chosen one, its description and
 * its sides, which the map fixes: the person takes the first slot of the map for a person, the map's triggers play every other slot.
 * <p>
 * Start begins the game through the loading screen ({@link LoadingScene}); Back returns to the title.
 */
public final class CustomGamesScene extends MapPageScene {
    private static final @NotNull String NAME = "custom-games";

    private static final int DESCRIPTION_HEIGHT = 156;
    private static final int SIDES_TOP = MenuPage.TOP + DESCRIPTION_HEIGHT + MenuPage.GAP;
    private static final int INNER_LEFT = SIDE_LEFT + MenuPage.PADDING;
    private static final int INNER_WIDTH = SIDE_WIDTH - 2 * MenuPage.PADDING;

    private static final int ROW_HEIGHT = 34;
    private static final int ROW_STEP = 37;
    private static final int NUMBER_WIDTH = 32;
    private static final int CELL_PADDING = 10;
    private static final int FACTION_WIDTH = 130;
    private static final int FORCE_WIDTH = 150;
    private static final int MAXIMUM_ROWS = 8;

    private static final float HALF = 0.5f;

    private final @NotNull TitleScene title;

    private @Nullable TextBlock description;

    /**
     * Creates a {@link CustomGamesScene} instance that is not open, with the first custom map chosen.
     *
     * @param shared the shared services of the game's scenes
     * @param title  the title, which Back returns to and a game returns to when it is left
     */
    public CustomGamesScene(@NotNull SmogfrontClient shared, @NotNull TitleScene title) {
        super(shared, NAME, GameText.CUSTOM_TITLE, shared.getMaps().getReferences(true), 0);

        this.title = title;

        this.description = null;
    }


    /**
     * Adds what the setup shows beside the maps, between {@link #SIDE_LEFT} and the right edge of the content.
     * <p>
     * Adds the description of the map and the space of its sides.
     *
     * @param page the page
     */
    @Override
    protected void fillPage(@NotNull MenuPage page) {
        GameTexts texts = this.getShared().getTexts();
        int sidesHeight = MenuPage.TOP + MenuPage.INNER_HEIGHT - SIDES_TOP;
        int stripped = PagePanel.STRIP_HEIGHT + MenuPage.PADDING;

        page.addPanel(texts.get(GameText.MAP_DESCRIPTION), SIDE_LEFT, MenuPage.TOP, SIDE_WIDTH, DESCRIPTION_HEIGHT);
        page.addPanel(texts.get(GameText.SETUP_SIDES), SIDE_LEFT, SIDES_TOP, SIDE_WIDTH, sidesHeight);

        this.description = page.add(new TextBlock(""), INNER_LEFT, MenuPage.TOP + stripped, INNER_WIDTH, DESCRIPTION_HEIGHT - stripped);

        page.addPainted(this::paintSides, INNER_LEFT, SIDES_TOP + stripped, INNER_WIDTH, sidesHeight - stripped);
    }

    /**
     * Binds the widgets the setup added.
     * <p>
     * Binds nothing: the sides are the map's own.
     *
     * @param controller the controller of the layer
     */
    @Override
    protected void bind(@NotNull LayerController controller) {
    }

    /**
     * Shows the setup of the chosen map in the widgets.
     * <p>
     * Shows the description of the chosen map and marks its starts on the plan; Start is enabled while there is a map.
     */
    @Override
    protected void showSetup() {
        GameTexts texts = this.getShared().getTexts();
        MapModel chosen = this.findMap();
        CustomMapData data = chosen != null ? CustomMapUtils.findData(chosen) : null;
        TextBlock block = this.description;

        this.setReady(data != null);

        if (block == null) {
            return;
        }

        if (chosen == null || data == null) {
            block.setText(texts.get(GameText.CUSTOM_NO_MAPS));

            return;
        }

        MapText text = data.getInfo().getDescription();
        List<PlayerSlot> slots = CustomMapUtils.createSlots(data, ControllerKind.HUMAN, this.findPersonFaction());
        List<String> labels = new ArrayList<>();

        for (StartLocation location : chosen.getStartLocations()) {
            String label = "";

            for (int index = 0; index < slots.size(); index++) {
                if (slots.get(index).getSlotIndex() == location.getSlotIndex()) {
                    label = Integer.toString(index + 1);
                }
            }

            labels.add(label);
        }

        block.setText(text != null ? text.get(texts.getLanguage().getTag()) : "");
        this.showStarts(CustomGameUtils.findStartColors(chosen, slots), labels);
    }

    /**
     * Starts the game of the setup.
     * <p>
     * Starts the game of the chosen map through the loading screen.
     */
    @Override
    protected void start() {
        SmogfrontClient shared = this.getShared();
        MapReference reference = this.findReference();
        MapModel chosen = this.findMap();
        CustomMapData data = chosen != null ? CustomMapUtils.findData(chosen) : null;

        if (reference == null || chosen == null || data == null) {
            return;
        }

        long seed = shared.getClient().getTime();
        List<PlayerSlot> slots = CustomMapUtils.createSlots(data, ControllerKind.HUMAN, this.findPersonFaction());
        GameSetup setup = shared.getGames().createRoomSetup(reference, slots, seed);
        GameScene game = new GameScene(shared, this.title, setup);

        shared.getClient().getScenes().replace(CustomGameUtils.createLoadingScene(shared, game, chosen, data, slots));
    }

    /**
     * Leaves the setup.
     * <p>
     * Returns to the title.
     */
    @Override
    protected void leave() {
        this.getShared().getClient().getScenes().replace(this.title);
    }

    private @NotNull Faction findPersonFaction() {
        List<Faction> playable = this.getShared().getGames().getPlayableFactions();
        int chosen = this.getShared().getOptions().getGameOptions().get(SmogfrontOptions.SKIRMISH_FACTION);

        return playable.get(Math.clamp(chosen, 0, playable.size() - 1));
    }

    /**
     * Draws a band for each side of the game with its number, name, faction and force.
     */
    private void paintSides(@NotNull Canvas canvas, float x, float y, float width, float height) {
        MenuSkin skin = this.getShared().getMenuSkin();
        InterfaceScale scale = this.getScale();
        GameTexts texts = this.getShared().getTexts();
        Font font = skin.getBodyFont(scale);
        String language = texts.getLanguage().getTag();
        MapModel chosen = this.findMap();
        CustomMapData data = chosen != null ? CustomMapUtils.findData(chosen) : null;

        if (data == null) {
            return;
        }

        List<PlayerSlot> slots = CustomMapUtils.createSlots(data, ControllerKind.HUMAN, this.findPersonFaction());
        int count = Math.min(slots.size(), MAXIMUM_ROWS);

        for (int index = 0; index < count; index++) {
            PlayerSlot slot = slots.get(index);
            MapPlayer mapPlayer = data.findPlayer(slot.getSlotIndex());
            MapForce force = mapPlayer != null ? mapPlayer.getForce() : null;
            Faction faction = slot.findFaction();
            boolean person = slot.getControllerKind() == ControllerKind.HUMAN;
            String sideName = person ? texts.get(GameText.SEAT_YOU) : CustomGameUtils.describeSide(this.getShared(), data, slot);
            float bandTop = y + scale.of(index * ROW_STEP);
            float textTop = bandTop + (scale.of(ROW_HEIGHT) - font.getLineHeight()) * HALF;
            float forceLeft = x + width - scale.of(FORCE_WIDTH);

            skin.drawSide(canvas, scale, x, bandTop, width, scale.of(ROW_HEIGHT), index + 1, skin.getAccent(faction),
                          SetupScene.getColor(slot.getColorIndex()));
            DrawUtils.drawShadowed(canvas, font, sideName, x + scale.of(NUMBER_WIDTH + CELL_PADDING), textTop, 1,
                                   person ? PaletteUtils.AMBER_BRIGHT : PaletteUtils.TEXT);
            DrawUtils.drawShadowed(canvas, font, faction != null ? texts.getName(faction) : "", forceLeft - scale.of(FACTION_WIDTH), textTop, 1,
                                   PaletteUtils.TEXT_SECONDARY);
            DrawUtils.drawShadowed(canvas, font, force != null ? force.getName().get(language) : "", forceLeft, textTop, 1,
                                   PaletteUtils.TEXT_SECONDARY);
        }
    }


    /**
     * Closes the scene and releases what it holds. A switcher closes a scene it opened when the scene is left or the switcher closes, and the
     * retained scene only when the switcher closes, also if it never opened it. It closes no other scene it never opened.
     * <p>
     * Drops the layer of the menu and its widgets.
     */
    @Override
    public void close() {
        super.close();

        this.description = null;
    }
}
