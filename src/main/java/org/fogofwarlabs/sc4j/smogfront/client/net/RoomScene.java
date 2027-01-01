package org.fogofwarlabs.sc4j.smogfront.client.net;

import org.fogofwarlabs.sc4j.base.log.Logger;
import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.*;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.map.MapCatalog;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.net.game.NetworkGame;
import org.fogofwarlabs.sc4j.engine.net.lobby.*;
import org.fogofwarlabs.sc4j.engine.net.room.GameChat;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSession;
import org.fogofwarlabs.sc4j.smogfront.client.GameScene;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.hud.ChatPanel;
import org.fogofwarlabs.sc4j.smogfront.client.menu.*;
import org.fogofwarlabs.sc4j.smogfront.client.run.LoadingScene;
import org.fogofwarlabs.sc4j.smogfront.client.run.NetworkRun;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.*;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevelUtils;
import org.fogofwarlabs.sc4j.smogfront.net.SmogfrontRoomRules;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows a room of a network game as a page, the same way for its host and its guests and on every network: at the left the plan and the details
 * of its map, in the middle a row for each slot the map has on a band in the accent of its faction, over the observers, at the right the chat
 * with a typed line, and in the footer Leave, the state of the room in one line and Ready, or Start at the host.
 * <p>
 * A slot's row shows who holds it (a person by name, Open, Closed or Computer), its faction, its colour, its team and the ready mark of its
 * person. The host chooses the map and what holds a slot no person holds, and the faction, colour and team of a computer player; every
 * member chooses the faction, colour and team of its own slot, among the colours no other slot has, and moves between its slot and the
 * observers. A slot of no team plays for itself; the slots of one team are allies. A guest marks itself ready; the host is ready by itself
 * and starts the game once everybody is ready and at least two slots are played that are not all of one team. Start counts down
 * a few seconds first and turns into Cancel meanwhile; a change of the room stops the count. A change is a request to the host's lobby
 * ({@link GameLobby#request}); the row shows what the room holds once it answered.
 * <p>
 * A computer player's row also shows its level, which the host chooses; the room's options hold the levels ({@link ComputerLevelUtils#OPTION}).
 * <p>
 * The scene carries out the room's network each frame. When the game has started and this machine's game is created, it changes to the
 * loading screen ({@link LoadingScene}) and then to the game ({@link GameScene} over a {@link NetworkRun}), which takes the room over. A
 * room that refused this machine or ended, for example because it is full or its host left, shows a plain message and returns to the room
 * list. Leave closes the room.
 *
 * @param <A> the type of the network's addresses
 */
public final class RoomScene<A> extends PageScene {
    private static final @NotNull Logger LOGGER = Logger.of(RoomScene.class);

    private static final @NotNull String NAME = "room";
    private static final @NotNull String NAME_SEPARATOR = ", ";

    private static final @NotNull List<@NotNull SlotState> HOST_STATES = List.of(SlotState.OPEN, SlotState.CLOSED, SlotState.COMPUTER);
    private static final @NotNull List<@NotNull GameText> HOST_STATE_NAMES = List.of(GameText.SETUP_OPEN, GameText.SETUP_CLOSED,
                                                                                     GameText.SETUP_COMPUTER);

    private static final int MAP_WIDTH = 284;
    private static final int CHAT_WIDTH = 268;
    private static final int SLOTS_LEFT = MenuPage.LEFT + MAP_WIDTH + MenuPage.GAP;
    private static final int SLOTS_WIDTH = MenuPage.INNER_WIDTH - MAP_WIDTH - CHAT_WIDTH - 2 * MenuPage.GAP;
    private static final int CHAT_LEFT = SLOTS_LEFT + SLOTS_WIDTH + MenuPage.GAP;

    private static final int ROWS_LEFT = SLOTS_LEFT + MenuPage.PADDING;
    private static final int ROWS_WIDTH = SLOTS_WIDTH - 2 * MenuPage.PADDING;
    private static final int CAPTION_GAP = 4;
    private static final int CAPTION_TOP = MenuPage.TOP + PagePanel.STRIP_HEIGHT + CAPTION_GAP;
    private static final int ROWS_TOP = CAPTION_TOP + MenuForm.ROW_HEIGHT;
    private static final int INNER_TOP = MenuPage.TOP + PagePanel.STRIP_HEIGHT + MenuPage.PADDING;
    private static final int INNER_BOTTOM = MenuPage.TOP + MenuPage.INNER_HEIGHT - MenuPage.PADDING;

    private static final int NUMBER_WIDTH = 32;
    private static final int CELL_GAP = 6;
    private static final int STATE_WIDTH = 104;
    private static final int LEVEL_WIDTH = 82;
    private static final int OCCUPANT_WIDTH = STATE_WIDTH + CELL_GAP + LEVEL_WIDTH;
    private static final int FACTION_WIDTH = 118;
    private static final int COLOR_WIDTH = 58;
    private static final int TEAM_WIDTH = 84;
    private static final int ROW_HEIGHT = 40;
    private static final int ROW_STEP = 44;
    private static final int FIELD_TOP = (ROW_HEIGHT - MenuForm.ROW_HEIGHT) / 2;
    private static final int SEAT_BUTTON_WIDTH = 120;
    private static final int SEND_WIDTH = 78;
    private static final int FIELD_GAP = 8;
    private static final int NAME_WIDTH = 480;

    private static final long COUNTDOWN_TIME = 3000;
    private static final long NO_COUNTDOWN = -1;
    private static final long SECOND = 1000;

    private static final int OBSERVER_COLOR = 0xC0C0C0FF;

    /**
     * Creates the change of the room that a choice in the row of a slot asks for.
     */
    private interface SlotChange {
        /**
         * Creates the change.
         *
         * @param slot   the slot of the row
         * @param choice the index of the chosen entry
         * @return the created {@link RoomChange} instance
         */
        @NotNull RoomChange create(@NotNull RoomSlot slot, int choice);
    }

    /**
     * Holds the widgets of one slot's row and the colours its colour choice offers.
     */
    private static final class SlotRow {
        private final @NotNull Label occupantLabel;
        private final @NotNull ComboBox occupantBox;
        private final @NotNull ComboBox levelBox;
        private final @NotNull ComboBox factionBox;
        private final @NotNull SwatchBox colorBox;
        private final @NotNull ComboBox teamBox;
        private final @NotNull Heading readyLabel;

        private @NotNull List<@NotNull Integer> colors;

        private SlotRow(@NotNull Label occupantLabel, @NotNull ComboBox occupantBox, @NotNull ComboBox levelBox, @NotNull ComboBox factionBox,
                        @NotNull SwatchBox colorBox, @NotNull ComboBox teamBox, @NotNull Heading readyLabel) {
            this.occupantLabel = occupantLabel;
            this.occupantBox   = occupantBox;
            this.levelBox      = levelBox;
            this.factionBox    = factionBox;
            this.colorBox      = colorBox;
            this.teamBox       = teamBox;
            this.readyLabel    = readyLabel;

            this.colors = List.of();
        }

        private void setVisible(boolean visible) {
            this.occupantLabel.setVisible(visible);
            this.occupantBox.setVisible(visible);
            this.levelBox.setVisible(visible);
            this.factionBox.setVisible(visible);
            this.colorBox.setVisible(visible);
            this.teamBox.setVisible(visible);
            this.readyLabel.setVisible(visible);
        }
    }

    /**
     * Adds the chat lines of the room to the log, each in the colour of its sender's slot.
     */
    private final class ChatListener implements LobbyListener<A> {
        /**
         * Called when this machine received a chat line of the room, its own included.
         *
         * @param line the chat line
         */
        @Override
        public void onChatLine(@NotNull RoomChatLine line) {
            RoomState current = RoomScene.this.room.getLobby().findRoom();
            RoomMember sender = current == null ? null : current.findMember(line.getPeer());
            RoomSlot slot = sender == null ? null : current.findSlot(sender);

            RoomScene.this.record.add(line.getName() + ChatPanel.NAME_SEPARATOR + line.getText(),
                                      slot != null ? SetupScene.getColor(slot.getColorIndex()) : OBSERVER_COLOR);
        }
    }

    private static int findSlotCount(@NotNull MapCatalog catalog) {
        int slotCount = 0;

        for (MapReference reference : catalog.getReferences()) {
            slotCount = Math.max(slotCount, catalog.require(reference).getStartLocations().size());
        }

        return slotCount;
    }

    private static @NotNull RoomChange createStateChange(@NotNull RoomSlot slot, int choice) {
        return RoomChange.slotState(slot, HOST_STATES.get(choice));
    }

    private static @NotNull RoomChange createTeamChange(@NotNull RoomSlot slot, int choice) {
        return RoomChange.team(slot, SmogfrontRoomRules.createTeam(choice));
    }

    private static boolean hasOpenSlot(@NotNull RoomState room) {
        for (RoomSlot slot : room.getSlots()) {
            if (slot.getState() == SlotState.OPEN) {
                return true;
            }
        }

        return false;
    }

    private static boolean isColorTaken(@NotNull RoomState room, @NotNull RoomSlot slot, int color) {
        for (RoomSlot other : room.getSlots()) {
            if (other.getIndex() != slot.getIndex() && other.getState() != SlotState.CLOSED && other.getColorIndex() == color) {
                return true;
            }
        }

        return false;
    }


    private final @NotNull ClientScene title;
    private final @NotNull ClientScene list;

    private final @NotNull String roomName;
    private final @NotNull RoomSession<A> room;
    private final @NotNull ChatListener chatListener;
    private final @NotNull ChatRecord record;

    private final @NotNull List<@NotNull MapReference> maps;
    private final @NotNull List<@NotNull Faction> factions;

    private final @NotNull List<@NotNull SlotRow> rows;

    private @Nullable Heading status;
    private @Nullable MapView mapView;
    private @Nullable Button mapButton;
    private @Nullable Label observersLabel;
    private @Nullable Button seatButton;
    private @Nullable TextInput chatInput;
    private @Nullable Button readyButton;
    private @Nullable Button startButton;

    private @Nullable RoomState shownRoom;
    private boolean refreshing;

    private long countdownStart;

    private boolean ended;
    private boolean handedOver;

    /**
     * Creates a {@link RoomScene} instance that is not open; the scene closes the room unless the game takes it over.
     *
     * @param shared   the shared services of the game's scenes
     * @param title    the scene the room's game returns to
     * @param list     the scene Leave and a lost room return to, the room list
     * @param room     the room, as its host or as a guest that is joining
     * @param roomName the name of the room
     */
    public RoomScene(@NotNull SmogfrontClient shared, @NotNull ClientScene title, @NotNull ClientScene list,
                     @NotNull RoomSession<A> room, @NotNull String roomName) {
        super(shared);

        this.title = title;
        this.list  = list;

        this.roomName     = roomName;
        this.room         = room;
        this.chatListener = new ChatListener();
        this.record       = new ChatRecord();

        this.maps     = shared.getMaps().getReferences();
        this.factions = shared.getGames().getPlayableFactions();

        this.rows = new ArrayList<>();

        this.status         = null;
        this.mapView        = null;
        this.mapButton      = null;
        this.observersLabel = null;
        this.seatButton     = null;
        this.chatInput      = null;
        this.readyButton    = null;
        this.startButton    = null;

        this.shownRoom  = null;
        this.refreshing = false;

        this.countdownStart = NO_COUNTDOWN;

        this.ended      = false;
        this.handedOver = false;

        room.getLobby().addListener(this.chatListener);
    }


    /**
     * Creates the layer of the menu with its widgets and their handlers at the scale of the menu; called each time the scene opens and when the
     * scale or the language changes.
     * <p>
     * The button that sends the typed line is the default button.
     *
     * @return the layer
     */
    @Override
    protected @NotNull UiLayer createLayer() {
        SmogfrontClient shared = this.getShared();
        GameTexts texts = shared.getTexts();
        MenuPage page = new MenuPage(NAME, this.getTheme(), texts.get(GameText.ROOM_TITLE));
        Heading nameLine = page.add(new Heading(this.roomName, Heading.Level.CAPTION), CHAT_LEFT + CHAT_WIDTH - NAME_WIDTH, 0, NAME_WIDTH,
                                    MenuPage.HEADER_HEIGHT);
        int mapInner = MAP_WIDTH - 2 * MenuPage.PADDING;
        int chatInner = CHAT_WIDTH - 2 * MenuPage.PADDING;
        int inputTop = INNER_BOTTOM - MenuForm.ROW_HEIGHT;

        page.addPanel(texts.get(GameText.SETUP_MAP), MenuPage.LEFT, MenuPage.TOP, MAP_WIDTH, MenuPage.INNER_HEIGHT);

        MapView view = page.add(new MapView(shared), MenuPage.LEFT + MenuPage.PADDING, INNER_TOP, mapInner, mapInner + MapView.TEXT_HEIGHT);
        Button change = this.addSmall(page, texts.get(GameText.ROOM_CHANGE_MAP), MenuPage.LEFT + MenuPage.PADDING, inputTop, mapInner);

        page.addPanel(texts.get(GameText.ROOM_PLAYERS), SLOTS_LEFT, MenuPage.TOP, SLOTS_WIDTH, MenuPage.INNER_HEIGHT);

        this.addRows(page, texts);

        Label observers = page.add(new Label(""), ROWS_LEFT, inputTop, ROWS_WIDTH - SEAT_BUTTON_WIDTH - FIELD_GAP, MenuForm.ROW_HEIGHT);
        Button seat = this.addSmall(page, texts.get(GameText.ROOM_OBSERVE), ROWS_LEFT + ROWS_WIDTH - SEAT_BUTTON_WIDTH, inputTop, SEAT_BUTTON_WIDTH);

        page.addPanel(texts.get(GameText.ROOM_CHAT), CHAT_LEFT, MenuPage.TOP, CHAT_WIDTH, MenuPage.INNER_HEIGHT);
        page.add(this.record.createBox(), CHAT_LEFT + MenuPage.PADDING, INNER_TOP, chatInner, inputTop - FIELD_GAP - INNER_TOP);

        TextInput input = page.add(new TextInput(GameChat.MAXIMUM_TEXT_LENGTH), CHAT_LEFT + MenuPage.PADDING, inputTop,
                                   chatInner - SEND_WIDTH - FIELD_GAP, MenuForm.ROW_HEIGHT);
        Button send = this.addSmall(page, texts.get(GameText.ROOM_SEND), CHAT_LEFT + CHAT_WIDTH - MenuPage.PADDING - SEND_WIDTH, inputTop,
                                    SEND_WIDTH);
        Button leave = page.addBack(texts.get(GameText.MENU_LEAVE));
        Button start = page.addAction(texts.get(GameText.SETUP_START));
        Button ready = page.addTwin(start, texts.get(GameText.ROOM_READY));
        Heading statusLine = page.addFooterLine(new Heading(texts.get(GameText.ROOM_JOINING), Heading.Level.CAPTION));
        UiLayer menu = page.build();

        nameLine.setTextAlignment(TextAlignment.RIGHT);
        leave.setCancel(false);
        send.setDefault(true);
        change.setVisible(false);
        ready.setVisible(false);
        start.setVisible(false);
        seat.setEnabled(false);

        this.status         = statusLine;
        this.mapView        = view;
        this.mapButton      = change;
        this.observersLabel = observers;
        this.seatButton     = seat;
        this.chatInput      = input;
        this.readyButton    = ready;
        this.startButton    = start;

        this.shownRoom = null;

        this.bind(menu.getController(), change, seat, send, ready, start, leave);

        return menu;
    }

    /**
     * Adds the captions and the rows of the slots over their bands.
     */
    private void addRows(@NotNull MenuPage page, @NotNull GameTexts texts) {
        int slotCount = findSlotCount(this.getShared().getMaps().getCatalog());
        int occupantLeft = ROWS_LEFT + NUMBER_WIDTH;
        int levelLeft = occupantLeft + STATE_WIDTH + CELL_GAP;
        int factionLeft = occupantLeft + OCCUPANT_WIDTH + CELL_GAP;
        int colorLeft = factionLeft + FACTION_WIDTH + CELL_GAP;
        int teamLeft = colorLeft + COLOR_WIDTH + CELL_GAP;
        int readyLeft = teamLeft + TEAM_WIDTH + CELL_GAP;
        int readyWidth = ROWS_LEFT + ROWS_WIDTH - readyLeft - 2 * CELL_GAP;
        List<String> factionNames = new ArrayList<>(this.factions.size());

        for (Faction faction : this.factions) {
            factionNames.add(texts.getName(faction));
        }

        page.add(new Heading(texts.get(GameText.SETUP_PLAYER), Heading.Level.CAPTION), occupantLeft, CAPTION_TOP, OCCUPANT_WIDTH,
                 MenuForm.ROW_HEIGHT);
        page.add(new Heading(texts.get(GameText.SETUP_FACTION), Heading.Level.CAPTION), factionLeft, CAPTION_TOP, FACTION_WIDTH, MenuForm.ROW_HEIGHT);
        page.add(new Heading(texts.get(GameText.SETUP_COLOR), Heading.Level.CAPTION), colorLeft, CAPTION_TOP, COLOR_WIDTH, MenuForm.ROW_HEIGHT);
        page.add(new Heading(texts.get(GameText.SETUP_TEAM), Heading.Level.CAPTION), teamLeft, CAPTION_TOP, TEAM_WIDTH, MenuForm.ROW_HEIGHT);
        page.addPainted(this::paintRows, ROWS_LEFT, ROWS_TOP, ROWS_WIDTH, slotCount * ROW_STEP);

        this.rows.clear();

        for (int index = 0; index < slotCount; index++) {
            int top = ROWS_TOP + index * ROW_STEP + FIELD_TOP;
            SlotRow row = new SlotRow(page.add(new Label(""), occupantLeft, top, OCCUPANT_WIDTH, MenuForm.ROW_HEIGHT),
                                      page.add(new ComboBox(), occupantLeft, top, STATE_WIDTH, MenuForm.ROW_HEIGHT),
                                      page.add(new ComboBox(), levelLeft, top, LEVEL_WIDTH, MenuForm.ROW_HEIGHT),
                                      page.add(new ComboBox(), factionLeft, top, FACTION_WIDTH, MenuForm.ROW_HEIGHT),
                                      page.add(new SwatchBox(), colorLeft, top, COLOR_WIDTH, MenuForm.ROW_HEIGHT),
                                      page.add(new ComboBox(), teamLeft, top, TEAM_WIDTH, MenuForm.ROW_HEIGHT),
                                      page.add(new Heading("", Heading.Level.CAPTION), readyLeft, top, readyWidth, MenuForm.ROW_HEIGHT));

            row.occupantBox.setEntries(texts.getAll(HOST_STATE_NAMES));
            row.levelBox.setEntries(texts.getAll(SetupScene.LEVEL_NAMES));
            row.factionBox.setEntries(factionNames);
            row.teamBox.setEntries(texts.getAll(SetupScene.TEAM_NAMES));
            row.readyLabel.setTextAlignment(TextAlignment.RIGHT);
            row.readyLabel.setColor(PaletteUtils.GOOD);
            row.setVisible(false);

            this.rows.add(row);
        }
    }

    private @NotNull Button addSmall(@NotNull MenuPage page, @NotNull String text, int left, int top, int width) {
        Button button = page.add(new Button(text), left, top, width, MenuForm.ROW_HEIGHT);

        button.setStyleKey(InterfaceThemeUtils.SMALL);
        button.setTextAlignment(TextAlignment.CENTER);

        return button;
    }

    private void bind(@NotNull LayerController controller, @NotNull Button change, @NotNull Button seat, @NotNull Button send,
                      @NotNull Button ready, @NotNull Button start, @NotNull Button leave) {
        controller.bind(change).onActivated(button -> this.chooseMap());
        controller.bind(seat).onActivated(button -> this.changeSeat());
        controller.bind(send).onActivated(button -> this.sendChat());
        controller.bind(ready).onActivated(button -> this.changeReady());
        controller.bind(start).onActivated(button -> this.start());
        controller.bind(leave).onActivated(button -> this.leave());

        for (int index = 0; index < this.rows.size(); index++) {
            SlotRow row = this.rows.get(index);
            int slotIndex = index;

            controller.bind(row.occupantBox).onChanged(box -> this.changeSlot(slotIndex, box, RoomScene::createStateChange));
            controller.bind(row.levelBox).onChanged(box -> this.changeSlot(slotIndex, box, this::createLevelChange));
            controller.bind(row.factionBox).onChanged(box -> this.changeSlot(slotIndex, box, this::createFactionChange));
            controller.bind(row.colorBox).onChanged(box -> this.changeSlot(slotIndex, box,
                                                                           (slot, choice) -> RoomChange.color(slot, row.colors.get(choice))));
            controller.bind(row.teamBox).onChanged(box -> this.changeSlot(slotIndex, box, RoomScene::createTeamChange));
        }
    }

    /**
     * Asks the host's lobby for a change; the rows show what the room holds again at the next update.
     */
    private void request(@NotNull RoomChange change) {
        try {
            this.room.getLobby().request(change);
        } catch (IOException | IllegalStateException exception) {
            LOGGER.warning("ROOM CHANGE NOT SENT: {0}", exception.getMessage());
        }

        this.shownRoom = null;
    }

    private void changeSlot(int slotIndex, @NotNull ComboBox box, @NotNull SlotChange change) {
        RoomState state = this.room.getLobby().findRoom();
        RoomSlot slot = state == null ? null : state.findSlot(slotIndex);

        if (slot != null && !this.refreshing && box.getSelection() != ComboBox.NO_SELECTION) {
            this.request(change.create(slot, box.getSelection()));
        }
    }

    private @NotNull RoomChange createFactionChange(@NotNull RoomSlot slot, int choice) {
        return RoomChange.faction(slot, this.factions.get(choice));
    }

    /**
     * Makes the change of the room's options that sets the level of a computer player's slot and keeps the levels of the other slots.
     */
    private @NotNull RoomChange createLevelChange(@NotNull RoomSlot slot, int choice) {
        RoomState state = this.room.getLobby().findRoom();
        int levels = state == null ? ComputerLevelUtils.DEFAULT : state.getOptions().get(ComputerLevelUtils.OPTION);

        return RoomChange.option(ComputerLevelUtils.OPTION, ComputerLevelUtils.setLevel(levels, slot.getIndex(), SetupScene.LEVELS.get(choice)));
    }

    /**
     * Asks the host for another map of the room.
     */
    private void chooseMap() {
        RoomState state = this.room.getLobby().findRoom();
        int chosen = MapBrowser.NO_MAP;

        for (int index = 0; index < this.maps.size() && state != null; index++) {
            if (this.maps.get(index).isSameMap(state.getMap())) {
                chosen = index;
            }
        }

        MapPicker.open(this.getShared(), chosen, this::changeMap);
    }

    /**
     * Changes the map of the room at its host: closes the slots no person can take on the new map ({@link CustomMapUtils#isSeatable}), changes
     * the map, and opens the slots a person can take on the new map and could not on the old one. A slot a person holds that no person can take
     * on the new map refuses the change.
     */
    private void changeMap(@NotNull MapReference map) {
        RoomState state = this.room.getLobby().findRoom();
        MapCatalog catalog = this.getShared().getMaps().getCatalog();

        if (state == null || this.ended || map.isSameMap(state.getMap())) {
            return;
        }

        MapModel before = catalog.require(state.getMap());
        MapModel after = catalog.require(map);

        for (RoomSlot slot : state.getSlots()) {
            if (!CustomMapUtils.isSeatable(after, slot.getIndex()) && slot.getState() == SlotState.HUMAN) {
                MessagePopupUtils.show(this.getShared(), this.getShared().getTexts().get(GameText.ROOM_MAP_REFUSED), null);

                this.shownRoom = null;

                return;
            }
        }

        for (RoomSlot slot : state.getSlots()) {
            if (!CustomMapUtils.isSeatable(after, slot.getIndex()) && slot.getState() != SlotState.CLOSED) {
                this.request(RoomChange.slotState(slot, SlotState.CLOSED));
            }
        }

        this.request(RoomChange.map(map));

        for (RoomSlot slot : state.getSlots()) {
            if (CustomMapUtils.isSeatable(after, slot.getIndex()) && !CustomMapUtils.isSeatable(before, slot.getIndex())) {
                this.request(RoomChange.slotState(slot, SlotState.OPEN));
            }
        }
    }

    /**
     * Moves this member: an observer takes the first open slot, a member in a slot joins the observers.
     */
    private void changeSeat() {
        GameLobby<?> lobby = this.room.getLobby();
        RoomState state = lobby.findRoom();
        RoomMember local = lobby.findLocalMember();

        if (state == null || local == null) {
            return;
        }

        if (!state.isObserver(local)) {
            this.request(RoomChange.observe());

            return;
        }

        for (RoomSlot slot : state.getSlots()) {
            if (slot.getState() == SlotState.OPEN) {
                this.request(RoomChange.takeSlot(slot));

                return;
            }
        }
    }

    private void changeReady() {
        RoomMember local = this.room.getLobby().findLocalMember();

        if (local != null) {
            this.request(RoomChange.ready(!local.isReady()));
        }
    }

    private void sendChat() {
        TextInput input = this.chatInput;
        String text = input == null ? "" : input.getText().strip();

        if (input == null || text.isEmpty()) {
            return;
        }

        try {
            this.room.getLobby().sendChat(text);
        } catch (IOException | IllegalStateException exception) {
            LOGGER.warning("CHAT LINE NOT SENT: {0}", exception.getMessage());
        }

        input.setText("");
    }

    /**
     * Starts the count before the game starts, or stops a running count.
     */
    private void start() {
        if (this.countdownStart != NO_COUNTDOWN) {
            this.countdownStart = NO_COUNTDOWN;
        } else if (this.room.isReadyToStart()) {
            this.countdownStart = this.getShared().getClient().getTime();
        }
    }

    /**
     * Starts the game once the count ran out, or stops the count when the room is not ready to start.
     */
    private void runCountdown(long time) {
        if (this.countdownStart == NO_COUNTDOWN) {
            return;
        }

        if (!this.room.isReadyToStart()) {
            this.countdownStart = NO_COUNTDOWN;

            return;
        }

        if (time - this.countdownStart < COUNTDOWN_TIME) {
            return;
        }

        this.countdownStart = NO_COUNTDOWN;

        try {
            this.room.start(time);
        } catch (IOException | IllegalStateException exception) {
            LOGGER.warning("GAME NOT STARTED: {0}", exception.getMessage());
            MessagePopupUtils.show(this.getShared(), this.getShared().getTexts().get(GameText.ROOM_NOT_STARTED), null);
        }
    }

    private void leave() {
        this.getShared().getClient().getScenes().replace(this.list);
    }


    /**
     * Updates the scene at the supplied time.
     * <p>
     * Runs the music and carries out the room's network. A room that refused this machine or ended shows why and returns to the room list.
     * Otherwise the host marks itself ready, the rows show the room if it changed, and a started game whose game this machine created takes the
     * room over.
     *
     * @param time the client time in milliseconds
     */
    @Override
    public void update(long time) {
        super.update(time);

        GameLobby<?> lobby = this.room.getLobby();
        NetworkGame<?> game = this.room.getNetworkGame();

        if (this.ended || this.handedOver) {
            return;
        }

        try {
            this.room.poll();
        } catch (IOException | UncheckedIOException exception) {
            LOGGER.warning("ROOM FAILED: {0}", exception.getMessage());

            this.end(this.getShared().getTexts().get(GameText.ROOM_CONNECTION_LOST));

            return;
        }

        LobbyState state = lobby.getLobbyState();

        if (state == LobbyState.REFUSED || state == LobbyState.CLOSED) {
            this.end(RoomTextUtils.describe(this.getShared().getTexts(), lobby.findFailure()));

            return;
        }

        RoomState current = lobby.findRoom();
        RoomMember local = lobby.findLocalMember();

        if (current == null || local == null) {
            return;
        }

        if (lobby.isHost() && !local.isReady() && state == LobbyState.OPEN) {
            this.request(RoomChange.ready(true));
        }

        if (!current.equals(this.shownRoom)) {
            if (this.shownRoom != null) {
                this.countdownStart = NO_COUNTDOWN;
            }

            this.show(lobby, current, local);
        }

        this.runCountdown(time);
        this.showState(lobby, current, state, time);

        if (game.isStarted() && game.findGame() != null) {
            this.handOver(current);
        }
    }

    /**
     * Changes to the loading screen of the started game, which changes to the game; the game takes the room over.
     */
    private void handOver(@NotNull RoomState current) {
        SmogfrontClient shared = this.getShared();
        MapModel model = shared.getMaps().getCatalog().require(current.getMap());
        GameScene next = new GameScene(shared, this.title, new NetworkRun(shared, this.room));
        List<LoadingScene.Entrant> entrants = new ArrayList<>();

        for (RoomSlot slot : current.getSlots()) {
            if (slot.isPlayed()) {
                String name = this.describeOccupant(current, slot);

                entrants.add(new LoadingScene.Entrant(name, slot.findFaction(), SetupScene.getColor(slot.getColorIndex())));
            }
        }

        LinkRoomSource.showInGame(this.room);

        this.handedOver = true;

        shared.getClient().getScenes().replace(new LoadingScene(shared, next, model, entrants, this.findStartColors(current, model), this.room));
    }

    /**
     * Lists the colour of the slot at each start location of a map in the map's order, {@code 0} for a slot nobody plays.
     */
    private @NotNull List<@NotNull Integer> findStartColors(@NotNull RoomState current, @NotNull MapModel model) {
        List<Integer> colors = new ArrayList<>();

        for (StartLocation location : model.getStartLocations()) {
            RoomSlot slot = current.findSlot(location.getSlotIndex());

            colors.add(slot != null && slot.isPlayed() ? SetupScene.getColor(slot.getColorIndex()) : 0);
        }

        return colors;
    }

    private @NotNull List<@NotNull String> findStartLabels(@NotNull MapModel model) {
        List<String> labels = new ArrayList<>();

        for (StartLocation location : model.getStartLocations()) {
            labels.add(Integer.toString(location.getSlotIndex() + 1));
        }

        return labels;
    }

    private @NotNull String describeOccupant(@NotNull RoomState current, @NotNull RoomSlot slot) {
        RoomMember member = slot.findMember() == null ? null : current.findMember(slot.findMember());
        GameTexts texts = this.getShared().getTexts();

        return switch (slot.getState()) {
            case HUMAN -> member != null ? member.getName() : "";
            case COMPUTER -> texts.get(GameText.SETUP_COMPUTER);
            case CLOSED -> texts.get(GameText.SETUP_CLOSED);
            case OPEN -> texts.get(GameText.SETUP_OPEN);
        };
    }

    /**
     * Shows why the room ended for this machine, then returns to the room list.
     */
    private void end(@NotNull String message) {
        this.ended = true;

        MessagePopupUtils.show(this.getShared(), message, this::leave);
    }

    /**
     * Shows the line of the room's state, the count before the start, and enables the host's Start button, which cancels a running count.
     */
    private void showState(@NotNull GameLobby<?> lobby, @NotNull RoomState current, @NotNull LobbyState state, long time) {
        Heading line = this.status;
        Button start = this.startButton;
        GameTexts texts = this.getShared().getTexts();
        List<String> waiting = new ArrayList<>();
        int played = 0;
        String text = texts.get(GameText.ROOM_EVERYBODY_READY);

        if (line == null || start == null) {
            return;
        }

        for (RoomMember member : current.getMembers()) {
            if (!member.isReady()) {
                waiting.add(member.getName());
            }
        }

        for (RoomSlot slot : current.getSlots()) {
            if (slot.isPlayed()) {
                played++;
            }
        }

        if (state == LobbyState.STARTED) {
            text = texts.get(GameText.ROOM_STARTING);
        } else if (this.countdownStart != NO_COUNTDOWN) {
            text = texts.format(GameText.ROOM_STARTING_IN, (COUNTDOWN_TIME - (time - this.countdownStart) + SECOND - 1) / SECOND);
        } else if (!waiting.isEmpty()) {
            text = texts.format(GameText.ROOM_WAITING_FOR, String.join(NAME_SEPARATOR, waiting));
        } else if (played < SmogfrontRoomRules.MINIMUM_PLAYERS) {
            text = texts.get(GameText.ROOM_WAITING_FOR_PLAYERS);
        } else if (!SmogfrontRoomRules.hasSides(current)) {
            text = texts.get(GameText.ROOM_ONE_TEAM);
        }

        if (!text.equals(line.getText())) {
            line.setText(text);
        }

        start.setEnabled(lobby.isHost() && state == LobbyState.OPEN && this.room.isReadyToStart());
        start.setText(texts.get(this.countdownStart != NO_COUNTDOWN ? GameText.CREATE_ROOM_CANCEL : GameText.SETUP_START));
        line.setColor(this.countdownStart != NO_COUNTDOWN || state == LobbyState.STARTED ? PaletteUtils.AMBER : PaletteUtils.TEXT_SECONDARY);
    }

    /**
     * Shows a room in the widgets: the map and its plan, the rows of the slots the map has, the observers and the buttons of this member.
     */
    private void show(@NotNull GameLobby<?> lobby, @NotNull RoomState current, @NotNull RoomMember local) {
        MapModel model = this.getShared().getMaps().getCatalog().find(current.getMap());
        MapView view = this.mapView;
        Button change = this.mapButton;
        Label observers = this.observersLabel;
        Button seat = this.seatButton;
        Button ready = this.readyButton;
        Button start = this.startButton;
        boolean host = lobby.isHost();
        boolean observing = current.isObserver(local);
        List<String> observerNames = new ArrayList<>();

        if (view == null || change == null || observers == null || seat == null || ready == null || start == null) {
            return;
        }

        this.refreshing = true;
        this.shownRoom  = current;

        view.setMap(model);
        change.setVisible(host);

        if (model != null) {
            view.setStarts(this.findStartColors(current, model), this.findStartLabels(model));
        }

        for (int index = 0; index < this.rows.size(); index++) {
            RoomSlot slot = current.findSlot(index);
            SlotRow row = this.rows.get(index);

            if (slot == null || model == null || model.findStartLocation(index) == null) {
                row.setVisible(false);
            } else {
                this.showSlot(row, current, slot, local, host);
            }
        }

        for (RoomMember member : current.getObservers()) {
            observerNames.add(member.getName());
        }

        GameTexts texts = this.getShared().getTexts();
        String observerList = observerNames.isEmpty() ? texts.get(GameText.ROOM_NO_OBSERVERS) : String.join(NAME_SEPARATOR, observerNames);

        observers.setText(texts.format(GameText.ROOM_OBSERVERS, observerList));

        seat.setText(texts.get(observing ? GameText.ROOM_PLAY : GameText.ROOM_OBSERVE));
        seat.setEnabled(observing ? hasOpenSlot(current) : RoomChange.observe().isAllowed(current, local));

        ready.setVisible(!host);
        ready.setText(texts.get(local.isReady() ? GameText.ROOM_NOT_READY : GameText.ROOM_READY));
        start.setVisible(host);

        this.refreshing = false;
    }

    /**
     * Shows a slot in its row: who holds it, as a choice for the host unless a person holds it, the level of a computer player, and the
     * faction, the colour, the team and the ready mark of a played slot. The faction, the colour and the team can be changed by the person of
     * the slot and, for a computer player, by the host, who also changes its level.
     */
    private void showSlot(@NotNull SlotRow row, @NotNull RoomState current, @NotNull RoomSlot slot, @NotNull RoomMember local, boolean host) {
        RoomMember member = slot.findMember() == null ? null : current.findMember(slot.findMember());
        boolean person = slot.getState() == SlotState.HUMAN;
        boolean own = person && member != null && member.getPeer().getNumber() == local.getPeer().getNumber();
        boolean changeable = own || host && slot.getState() == SlotState.COMPUTER;
        List<Integer> colors = new ArrayList<>();
        List<Integer> swatches = new ArrayList<>();
        List<String> colorNames = new ArrayList<>();

        for (int color = 0; color < GameText.COLOR_NAMES.size(); color++) {
            if (color == slot.getColorIndex() || !isColorTaken(current, slot, color)) {
                colors.add(color);
                swatches.add(SetupScene.getColor(color));
                colorNames.add(this.getShared().getTexts().get(GameText.COLOR_NAMES.get(color)));
            }
        }

        row.colors = colors;

        row.occupantBox.setVisible(host && !person);
        row.occupantBox.setSelection(HOST_STATES.indexOf(slot.getState()));
        row.occupantLabel.setVisible(!host || person);
        row.occupantLabel.setText(this.describeOccupant(current, slot));

        row.levelBox.setVisible(slot.getState() == SlotState.COMPUTER);
        row.levelBox.setEnabled(host);
        row.levelBox.setSelection(SetupScene.LEVELS.indexOf(ComputerLevelUtils.getLevel(current.getOptions(), slot.getIndex())));

        row.factionBox.setVisible(slot.isPlayed());
        row.factionBox.setEnabled(changeable);
        row.factionBox.setSelection(Math.max(this.factions.indexOf(slot.findFaction()), 0));

        if (!colorNames.equals(row.colorBox.getEntries())) {
            row.colorBox.setColors(colorNames, swatches);
        }

        row.colorBox.setVisible(slot.isPlayed());
        row.colorBox.setEnabled(changeable);
        row.colorBox.setSelection(colors.indexOf(slot.getColorIndex()));

        row.teamBox.setVisible(slot.isPlayed());
        row.teamBox.setEnabled(changeable);
        row.teamBox.setSelection(SmogfrontRoomRules.getTeamChoice(slot));

        row.readyLabel.setVisible(person);
        row.readyLabel.setText(member != null && member.isReady() ? this.getShared().getTexts().get(GameText.ROOM_READY_MARK) : "");
    }

    /**
     * Draws the band of each slot the map has.
     */
    private void paintRows(@NotNull Canvas canvas, float x, float y, float width, float height) {
        MenuSkin skin = this.getShared().getMenuSkin();
        InterfaceScale scale = this.getScale();
        RoomState current = this.shownRoom;
        MapModel model = current == null ? null : this.getShared().getMaps().getCatalog().find(current.getMap());

        for (int index = 0; index < this.rows.size() && model != null; index++) {
            RoomSlot slot = current.findSlot(index);

            if (slot != null && model.findStartLocation(index) != null) {
                skin.drawSide(canvas, scale, x, y + scale.of(index * ROW_STEP), width, scale.of(ROW_HEIGHT), index + 1,
                              slot.isPlayed() ? skin.getAccent(slot.findFaction()) : PaletteUtils.EDGE,
                              slot.isPlayed() ? SetupScene.getColor(slot.getColorIndex()) : 0);
            }
        }
    }


    /**
     * Closes the scene and releases what it holds. A switcher closes a scene it opened when the scene is left or the switcher closes, and the
     * retained scene only when the switcher closes, also if it never opened it. It closes no other scene it never opened.
     * <p>
     * Drops the layer of the menu and closes the room, unless the game took it over.
     */
    @Override
    public void close() {
        super.close();

        this.status         = null;
        this.mapView        = null;
        this.mapButton      = null;
        this.observersLabel = null;
        this.seatButton     = null;
        this.chatInput      = null;
        this.readyButton    = null;
        this.startButton    = null;

        this.room.getLobby().removeListener(this.chatListener);

        if (!this.handedOver) {
            this.room.close();
        }
    }
}
