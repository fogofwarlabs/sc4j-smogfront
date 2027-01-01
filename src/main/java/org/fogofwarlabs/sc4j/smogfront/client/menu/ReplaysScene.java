package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.base.log.Logger;
import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.*;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.file.GameFileEntry;
import org.fogofwarlabs.sc4j.engine.file.GameFileLibrary;
import org.fogofwarlabs.sc4j.engine.file.GameFileSummary;
import org.fogofwarlabs.sc4j.engine.game.GameTimeUtils;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.game.TickRate;
import org.fogofwarlabs.sc4j.engine.map.MapCatalog;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.smogfront.client.GameScene;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.run.LoadingScene;
import org.fogofwarlabs.sc4j.smogfront.client.run.ReplayRun;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.DrawUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PagePanel;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shows the saved replays as a page, the newest first. At the left stands the list: for each replay the date it was recorded, its map and its
 * length. In the middle stands the map of the chosen replay with the starts in the colours of its sides ({@link MapView}), at the right a row for
 * each side with its player and its faction. The footer has Back, the cancel button, the number of the replays, Delete and Play, the default.
 * <p>
 * Play changes through the loading screen ({@link LoadingScene}) to the game scene, which plays the chosen replay ({@link ReplayRun}) and
 * returns to the title. Delete asks once and then removes the file of the chosen replay. The list is read from the replay folder each time
 * the scene opens ({@link GameFileLibrary}).
 */
public final class ReplaysScene extends PageScene {
    private static final @NotNull Logger LOGGER = Logger.of(ReplaysScene.class);

    private static final @NotNull String NAME = "replays";

    private static final @NotNull List<@NotNull GameText> COLUMNS = List.of(GameText.REPLAYS_DATE, GameText.REPLAYS_MAP, GameText.REPLAYS_LENGTH);
    private static final float @NotNull [] COLUMN_SHARES = {0.42f, 0.38f, 0.2f};

    private static final @NotNull DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

    private static final int VIEW_WIDTH = 284;
    private static final int SIDES_WIDTH = 300;
    private static final int LIST_WIDTH = MenuPage.INNER_WIDTH - VIEW_WIDTH - SIDES_WIDTH - 2 * MenuPage.GAP;
    private static final int VIEW_LEFT = MenuPage.LEFT + LIST_WIDTH + MenuPage.GAP;
    private static final int SIDES_LEFT = VIEW_LEFT + VIEW_WIDTH + MenuPage.GAP;
    private static final int INNER_TOP = MenuPage.TOP + PagePanel.STRIP_HEIGHT + MenuPage.PADDING;
    private static final int PANEL_HEIGHT = MenuPage.INNER_HEIGHT - PagePanel.STRIP_HEIGHT - 2 * MenuPage.PADDING;

    private static final int TABLE_ROW = 30;
    private static final int SIDE_ROW = 34;
    private static final int SIDE_STEP = 37;
    private static final int NUMBER_WIDTH = 42;
    private static final int TEXT_INSET = 12;

    private static final float HALF = 0.5f;

    private final @NotNull ClientScene title;
    private final @NotNull GameFileLibrary library;

    private @NotNull List<@NotNull GameFileEntry> entries;
    private boolean readFailed;

    private @Nullable Label status;
    private @Nullable TableBox table;
    private @Nullable Button playButton;
    private @Nullable Button deleteButton;

    private @Nullable MapView view;
    private @Nullable GameFileEntry shownEntry;

    /**
     * Creates a {@link ReplaysScene} instance that is not open.
     *
     * @param shared the shared services of the game's scenes
     * @param title  the scene Back returns to and a played replay returns to
     */
    public ReplaysScene(@NotNull SmogfrontClient shared, @NotNull ClientScene title) {
        super(shared);

        this.title   = title;
        this.library = shared.getClient().getRun().getReplays();

        this.entries    = List.of();
        this.readFailed = false;

        this.status       = null;
        this.table        = null;
        this.playButton   = null;
        this.deleteButton = null;

        this.view       = null;
        this.shownEntry = null;
    }


    /**
     * Creates the layer of the menu with its widgets and their handlers at the scale of the menu; called each time the scene opens and when the
     * scale or the language changes.
     *
     * @return the layer
     */
    @Override
    protected @NotNull UiLayer createLayer() {
        SmogfrontClient shared = this.getShared();
        GameTexts texts = shared.getTexts();
        MenuPage page = new MenuPage(NAME, this.getTheme(), texts.get(GameText.REPLAYS_TITLE));
        int viewInner = VIEW_WIDTH - 2 * MenuPage.PADDING;

        page.addPanel(texts.get(GameText.REPLAYS_LIST), MenuPage.LEFT, MenuPage.TOP, LIST_WIDTH, MenuPage.INNER_HEIGHT);
        page.addPanel(texts.get(GameText.SETUP_MAP), VIEW_LEFT, MenuPage.TOP, VIEW_WIDTH, MenuPage.INNER_HEIGHT);
        page.addPanel(texts.get(GameText.SETUP_SIDES), SIDES_LEFT, MenuPage.TOP, SIDES_WIDTH, MenuPage.INNER_HEIGHT);

        this.table = page.add(new TableBox(this.getScale().round(TABLE_ROW), COLUMN_SHARES, texts.getAll(COLUMNS), false),
                              MenuPage.LEFT + MenuPage.PADDING, INNER_TOP, LIST_WIDTH - 2 * MenuPage.PADDING, PANEL_HEIGHT);
        this.view  = page.add(new MapView(shared), VIEW_LEFT + MenuPage.PADDING, INNER_TOP, viewInner, viewInner + MapView.TEXT_HEIGHT);

        page.addPainted(this::paintSides, SIDES_LEFT + MenuPage.PADDING, INNER_TOP, SIDES_WIDTH - 2 * MenuPage.PADDING, PANEL_HEIGHT);

        Button back = page.addBack(texts.get(GameText.REPLAYS_BACK));
        Button play = page.addAction(texts.get(GameText.REPLAYS_PLAY));
        Button delete = page.addAction(texts.get(GameText.REPLAYS_DELETE));

        this.status = page.addFooterLine(new Label(""));

        UiLayer menu = page.build();
        LayerController controller = menu.getController();

        play.setDefault(true);

        this.playButton   = play;
        this.deleteButton = delete;

        controller.bind(play).onActivated(button -> this.play());
        controller.bind(delete).onActivated(button -> this.askToDelete());
        controller.bind(back).onActivated(button -> shared.getClient().getScenes().replace(this.title));

        this.shownEntry = null;

        this.read();

        return menu;
    }

    /**
     * Reads the replays of the replay folder and shows them, with the first one chosen.
     */
    private void read() {
        TableBox shown = this.table;
        Label line = this.status;
        List<TableRow> rows = new ArrayList<>();

        try {
            this.entries    = this.library.list();
            this.readFailed = false;
        } catch (IOException exception) {
            LOGGER.warning("REPLAYS NOT READ: {0}", exception.getMessage());

            this.entries    = List.of();
            this.readFailed = true;
        }

        if (shown == null || line == null) {
            return;
        }

        for (GameFileEntry entry : this.entries) {
            rows.add(new TableRow(this.describe(entry), PaletteUtils.TEXT, null));
        }

        int count = rows.size();
        int selection = shown.getSelection();

        shown.setRows(rows);
        shown.setSelection(count == 0 ? TableBox.NO_SELECTION : Math.clamp(selection, 0, count - 1));

        GameTexts texts = this.getShared().getTexts();

        if (this.readFailed) {
            line.setText(texts.get(GameText.REPLAYS_NOT_READ));
        } else if (count == 0) {
            line.setText(texts.get(GameText.REPLAYS_NONE));
        } else {
            line.setText(count == 1 ? texts.get(GameText.REPLAYS_ONE) : texts.format(GameText.REPLAYS_COUNT, count));
        }
    }

    /**
     * Describes a replay as the cells of its row: the date, the map and the length.
     */
    private @NotNull List<@NotNull String> describe(@NotNull GameFileEntry entry) {
        GameFileSummary summary = entry.getSummary();
        String recorded = DATE_FORMAT.format(entry.getRecordingTime().atZone(ZoneId.systemDefault()));

        return List.of(recorded, this.getShared().getTexts().getMapName(summary.getMapName()), this.describeLength(summary));
    }

    private @NotNull String describeLength(@NotNull GameFileSummary summary) {
        return GameTimeUtils.format(summary.getTick(), TickRate.ofMillis(SmogfrontRules.TICK_MILLISECONDS));
    }

    /**
     * Lists the sides of a replay as the loading screen and the details show them: each playing slot's player, faction and colour.
     */
    private @NotNull List<LoadingScene.@NotNull Entrant> findEntrants(@NotNull GameFileSummary summary) {
        List<LoadingScene.Entrant> entrants = new ArrayList<>();

        for (PlayerSlot slot : GameFileSummary.findPlayingSlots(summary.getPlayers())) {
            String name = summary.findMemberName(slot.getSlotIndex());

            entrants.add(new LoadingScene.Entrant(name != null ? name : this.getShared().getTexts().get(GameText.SEAT_COMPUTER), slot.findFaction(),
                                                  SetupScene.getColor(slot.getColorIndex())));
        }

        return entrants;
    }

    /**
     * Finds the map of a replay among the maps of the game by its name, or by the name of its reference.
     */
    private @Nullable MapModel findMap(@NotNull GameFileSummary summary) {
        MapCatalog catalog = this.getShared().getMaps().getCatalog();

        for (MapReference reference : catalog.getReferences()) {
            MapModel model = catalog.require(reference);

            if (model.getName().equals(summary.getMapName()) || reference.getName().equals(summary.getMapName())) {
                return model;
            }
        }

        return null;
    }

    /**
     * Lists the colour of the side at each start location of a map in the map's order, {@code 0} for a start no side of the replay holds.
     */
    private @NotNull List<@NotNull Integer> findStartColors(@NotNull GameFileSummary summary, @NotNull MapModel model) {
        List<Integer> colors = new ArrayList<>();
        List<PlayerSlot> playing = GameFileSummary.findPlayingSlots(summary.getPlayers());

        for (StartLocation location : model.getStartLocations()) {
            int color = 0;

            for (PlayerSlot slot : playing) {
                if (slot.getSlotIndex() == location.getSlotIndex()) {
                    color = SetupScene.getColor(slot.getColorIndex());
                }
            }

            colors.add(color);
        }

        return colors;
    }

    private @Nullable GameFileEntry findChosen() {
        TableBox shown = this.table;
        int selection = shown == null ? TableBox.NO_SELECTION : shown.getSelection();

        return selection >= 0 && selection < this.entries.size() ? this.entries.get(selection) : null;
    }

    private void play() {
        SmogfrontClient shared = this.getShared();
        GameFileEntry chosen = this.findChosen();

        if (chosen == null) {
            return;
        }

        GameScene game = new GameScene(shared, this.title, new ReplayRun(shared, chosen));
        GameFileSummary summary = chosen.getSummary();
        MapModel model = this.findMap(summary);

        if (model == null) {
            shared.getClient().getScenes().replace(game);

            return;
        }

        List<Integer> startColors = this.findStartColors(summary, model);

        shared.getClient().getScenes().replace(new LoadingScene(shared, game, model, this.findEntrants(summary), startColors, null));
    }

    private void askToDelete() {
        GameFileEntry chosen = this.findChosen();

        if (chosen != null) {
            GameTexts texts = this.getShared().getTexts();

            MessagePopupUtils.ask(this.getShared(), texts.get(GameText.REPLAYS_DELETE_QUESTION), texts.get(GameText.REPLAYS_DELETE),
                                  texts.get(GameText.REPLAYS_KEEP), () -> this.delete(chosen));
        }
    }

    private void delete(@NotNull GameFileEntry entry) {
        try {
            entry.getFile().delete();
        } catch (IOException exception) {
            LOGGER.warning("REPLAY NOT DELETED: {0}", exception.getMessage());
            MessagePopupUtils.show(this.getShared(), this.getShared().getTexts().get(GameText.REPLAYS_NOT_DELETED), null);
        }

        this.read();
    }

    /**
     * Updates the scene at the supplied time.
     * <p>
     * Runs the music, shows the map of the chosen replay, and enables Play and Delete while one is chosen.
     *
     * @param time the client time in milliseconds
     */
    @Override
    public void update(long time) {
        super.update(time);

        Button play = this.playButton;
        Button delete = this.deleteButton;
        GameFileEntry chosen = this.findChosen();

        if (play != null && delete != null) {
            play.setEnabled(chosen != null);
            delete.setEnabled(chosen != null);
        }

        if (chosen != this.shownEntry) {
            this.showMap(chosen);
        }
    }

    private void showMap(@Nullable GameFileEntry chosen) {
        MapView shown = this.view;
        MapModel model = chosen == null ? null : this.findMap(chosen.getSummary());

        this.shownEntry = chosen;

        if (shown == null) {
            return;
        }

        shown.setMap(model);

        if (model != null) {
            shown.setStarts(this.findStartColors(chosen.getSummary(), model), List.of());
        }
    }

    /**
     * Draws the band of each side of the chosen replay with its player and its faction.
     */
    private void paintSides(@NotNull Canvas canvas, float x, float y, float width, float height) {
        MenuSkin skin = this.getShared().getMenuSkin();
        InterfaceScale scale = this.getScale();
        GameTexts texts = this.getShared().getTexts();
        Font font = skin.getBodyFont(scale);
        GameFileEntry chosen = this.findChosen();
        List<LoadingScene.Entrant> entrants = chosen == null ? List.of() : this.findEntrants(chosen.getSummary());
        float row = scale.of(SIDE_ROW);

        for (int index = 0; index < entrants.size(); index++) {
            LoadingScene.Entrant entrant = entrants.get(index);
            Faction faction = entrant.getFaction();
            float rowTop = y + index * scale.of(SIDE_STEP);
            float textTop = rowTop + (row - font.getLineHeight()) * HALF;

            skin.drawSide(canvas, scale, x, rowTop, width, row, index + 1, skin.getAccent(faction), entrant.getColor());
            DrawUtils.drawShadowed(canvas, font, entrant.getName(), x + scale.of(NUMBER_WIDTH), textTop, 1, PaletteUtils.TEXT);
            DrawUtils.drawRight(canvas, font, faction != null ? texts.getName(faction) : "", x + width - scale.of(TEXT_INSET), textTop, 1,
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

        this.view       = null;
        this.shownEntry = null;

        this.status       = null;
        this.table        = null;
        this.playButton   = null;
        this.deleteButton = null;
    }
}
