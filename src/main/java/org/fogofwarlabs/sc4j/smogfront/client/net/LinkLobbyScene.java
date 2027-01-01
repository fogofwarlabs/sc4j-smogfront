package org.fogofwarlabs.sc4j.smogfront.client.net;

import org.fogofwarlabs.sc4j.beaconlink.api.LinkParticipant;
import org.fogofwarlabs.sc4j.beaconlink.api.LinkPlayer;
import org.fogofwarlabs.sc4j.beaconlink.api.community.*;
import org.fogofwarlabs.sc4j.beaconlink.chat.ChannelChat;
import org.fogofwarlabs.sc4j.beaconlink.chat.ChatEntry;
import org.fogofwarlabs.sc4j.beaconlink.chat.ChatEntryKind;
import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.client.ui.*;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSessionFactory;
import org.fogofwarlabs.sc4j.net.discovery.FoundRoom;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuForm;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuPage;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceThemeUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PagePanel;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.fogofwarlabs.sc4j.smogfront.net.SmogfrontRoomRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Shows the lobby of Beacon.Link: at the left the rooms ({@link LinkRoomSource}) over the chosen one, in the middle the chat of a channel with
 * the choice of the channel, and at the right the players of the channel or the friends, with buttons that whisper to the chosen player, make it
 * a friend and block it.
 * <p>
 * The chat ({@link ChannelChat}) opens once a peer registered the session; its typed line also takes the chat's slash commands. Whispering puts
 * the start of a whisper into the typed line. The rooms of blocked players are not listed, and a check box hides the rooms this machine cannot
 * join.
 */
public final class LinkLobbyScene extends RoomListScene<LinkParticipant> {
    private static final @NotNull String NAME = "link-lobby";
    private static final @NotNull String CHANNEL = "Smogfront";

    private static final int CHAT_WIDTH = 340;
    private static final int PLAYERS_WIDTH = 216;
    private static final int ROOMS_WIDTH = MenuPage.INNER_WIDTH - CHAT_WIDTH - PLAYERS_WIDTH - 2 * MenuPage.GAP;
    private static final int DETAILS_HEIGHT = 202;
    private static final int ROOMS_HEIGHT = MenuPage.INNER_HEIGHT - DETAILS_HEIGHT - MenuPage.GAP;
    private static final int CHAT_LEFT = MenuPage.LEFT + ROOMS_WIDTH + MenuPage.GAP;
    private static final int PLAYERS_LEFT = CHAT_LEFT + CHAT_WIDTH + MenuPage.GAP;

    private static final int CHECK_WIDTH = 176;
    private static final int CHANNEL_WIDTH = 190;
    private static final int SEND_WIDTH = 84;
    private static final int FIELD_GAP = 8;
    private static final int LIST_ROW_HEIGHT = 28;
    private static final int BUTTON_COUNT = 3;
    private static final int STRIP_TOP = MenuPage.TOP + (PagePanel.STRIP_HEIGHT - MenuForm.ROW_HEIGHT) / 2;
    private static final int INNER_TOP = MenuPage.TOP + PagePanel.STRIP_HEIGHT + MenuPage.PADDING;
    private static final int INNER_BOTTOM = MenuPage.TOP + MenuPage.INNER_HEIGHT - MenuPage.PADDING;

    private static final long QUIET_TIME = 3000;

    private static final int WHISPER_COLOR = 0xC8A8E8FF;
    private static final float @NotNull [] PLAYER_COLUMNS = {1f};

    private static <W extends Widget> @NotNull W require(@Nullable W widget) {
        return Objects.requireNonNull(widget, "The lobby has no widgets.");
    }


    private final @NotNull ChatRecord record;

    private @Nullable LinkRoomSource link;
    private @Nullable ChannelChat chat;
    private long quietEnd;

    private boolean openOnly;
    private boolean friendsShown;

    private @NotNull List<@NotNull LinkPlayer> players;
    private @Nullable LinkPlayer chosenPlayer;

    private @Nullable CheckBox openBox;
    private @Nullable ComboBox channelBox;
    private @Nullable TextInput chatInput;
    private @Nullable Button sendButton;
    private @Nullable Button playersButton;
    private @Nullable Button friendsButton;
    private @Nullable TableBox playerTable;
    private @Nullable Label playerStatus;
    private @Nullable Button whisperButton;
    private @Nullable Button friendButton;
    private @Nullable Button blockButton;

    /**
     * Creates a {@link LinkLobbyScene} instance that is not open.
     *
     * @param shared  the shared services of the game's scenes
     * @param title   the scene a game returns to
     * @param back    the scene Back returns to
     * @param factory the factory of the rooms this machine hosts and joins
     */
    public LinkLobbyScene(@NotNull SmogfrontClient shared, @NotNull ClientScene title, @NotNull ClientScene back,
                          @NotNull RoomSessionFactory factory) {
        super(shared, NAME, title, back, factory);

        this.record = new ChatRecord();

        this.link     = null;
        this.chat     = null;
        this.quietEnd = 0;

        this.openOnly     = false;
        this.friendsShown = false;

        this.players      = List.of();
        this.chosenPlayer = null;

        this.openBox       = null;
        this.channelBox    = null;
        this.chatInput     = null;
        this.sendButton    = null;
        this.playersButton = null;
        this.friendsButton = null;
        this.playerTable   = null;
        this.playerStatus  = null;
        this.whisperButton = null;
        this.friendButton  = null;
        this.blockButton   = null;
    }


    /**
     * Creates the source of the rooms, which starts to search. Called when the scene opens and after a failed attempt to host or join.
     * <p>
     * Closes the chat of the source before.
     *
     * @param factory the factory of the rooms this machine hosts and joins
     * @param rules   the rules of a hosted room
     * @return the created source
     */
    @Override
    protected @NotNull RoomSource<LinkParticipant> createSource(@NotNull RoomSessionFactory factory, @NotNull SmogfrontRoomRules rules) {
        LinkRoomSource created = new LinkRoomSource(this.getShared().getClient().getRun(), factory, rules, this.getShared().getTexts());

        this.closeChat();

        this.link = created;

        return created;
    }

    /**
     * Returns the rooms to list of those the source found.
     * <p>
     * Leaves out the rooms of blocked players and, while the check box hides them, the rooms this machine cannot join.
     *
     * @param found the found rooms
     * @return the rooms to list
     */
    @Override
    protected @NotNull List<@NotNull FoundRoom<LinkParticipant>> selectRooms(@NotNull List<@NotNull FoundRoom<LinkParticipant>> found) {
        ChannelChat current = this.chat;
        List<FoundRoom<LinkParticipant>> selected = new ArrayList<>(current != null ? current.listUnblockedRooms(found) : found);

        if (this.openOnly) {
            selected.removeIf(room -> !room.isJoinable());
        }

        return selected;
    }

    /**
     * Adds the panels of the page, with {@link #addRooms} and {@link #addDetails} among them.
     * <p>
     * Adds the panels of the rooms, of the chosen one, of the chat and of the players.
     *
     * @param page the page
     */
    @Override
    protected void fillPage(@NotNull MenuPage page) {
        GameTexts texts = this.getShared().getTexts();

        this.addRooms(page, MenuPage.LEFT, MenuPage.TOP, ROOMS_WIDTH, ROOMS_HEIGHT);
        this.addDetails(page, MenuPage.LEFT, MenuPage.TOP + ROOMS_HEIGHT + MenuPage.GAP, ROOMS_WIDTH, DETAILS_HEIGHT);

        this.openBox = page.add(new CheckBox(texts.get(GameText.MULTIPLAYER_OPEN_ONLY), false),
                                MenuPage.LEFT + ROOMS_WIDTH - CHECK_WIDTH - MenuPage.PADDING, STRIP_TOP, CHECK_WIDTH, MenuForm.ROW_HEIGHT);

        this.openBox.setChecked(this.openOnly);

        this.addChat(page, texts);
        this.addPlayers(page, texts);
    }

    private void addChat(@NotNull MenuPage page, @NotNull GameTexts texts) {
        int left = CHAT_LEFT + MenuPage.PADDING;
        int width = CHAT_WIDTH - 2 * MenuPage.PADDING;
        int inputTop = INNER_BOTTOM - MenuForm.ROW_HEIGHT;

        page.addPanel(texts.get(GameText.ROOM_CHAT), CHAT_LEFT, MenuPage.TOP, CHAT_WIDTH, MenuPage.INNER_HEIGHT);
        page.add(this.record.createBox(), left, INNER_TOP, width, inputTop - FIELD_GAP - INNER_TOP);

        this.channelBox = page.add(new ComboBox(), left + width - CHANNEL_WIDTH, STRIP_TOP, CHANNEL_WIDTH, MenuForm.ROW_HEIGHT);
        this.chatInput  = page.add(new TextInput(ChatChannel.MAXIMUM_TEXT_LENGTH), left, inputTop, width - SEND_WIDTH - FIELD_GAP,
                                   MenuForm.ROW_HEIGHT);
        this.sendButton = this.addSmall(page, texts.get(GameText.ROOM_SEND), left + width - SEND_WIDTH, inputTop, SEND_WIDTH);

        this.sendButton.setDefault(true);
    }

    private void addPlayers(@NotNull MenuPage page, @NotNull GameTexts texts) {
        int left = PLAYERS_LEFT + MenuPage.PADDING;
        int width = PLAYERS_WIDTH - 2 * MenuPage.PADDING;
        int half = (width - FIELD_GAP) / 2;
        int step = MenuForm.ROW_HEIGHT + FIELD_GAP;
        int buttonsTop = INNER_BOTTOM - BUTTON_COUNT * step + FIELD_GAP;
        int statusTop = buttonsTop - step;
        int listTop = MenuPage.TOP + MenuPage.PADDING + step;

        page.addPanel("", PLAYERS_LEFT, MenuPage.TOP, PLAYERS_WIDTH, MenuPage.INNER_HEIGHT);

        this.playersButton = this.addSmall(page, texts.get(GameText.LOBBY_PLAYERS), left, MenuPage.TOP + MenuPage.PADDING, half);
        this.friendsButton = this.addSmall(page, texts.get(GameText.LOBBY_FRIENDS), left + half + FIELD_GAP, MenuPage.TOP + MenuPage.PADDING, half);

        this.playerTable  = page.add(new TableBox(page.getScale().round(LIST_ROW_HEIGHT), PLAYER_COLUMNS, List.of(), true), left, listTop, width,
                                     statusTop - FIELD_GAP - listTop);
        this.playerStatus = page.add(new Label(""), left, statusTop, width, MenuForm.ROW_HEIGHT);

        this.whisperButton = this.addSmall(page, texts.get(GameText.LOBBY_WHISPER), left, buttonsTop, width);
        this.friendButton  = this.addSmall(page, texts.get(GameText.LOBBY_ADD_FRIEND), left, buttonsTop + step, width);
        this.blockButton   = this.addSmall(page, texts.get(GameText.LOBBY_BLOCK), left, buttonsTop + 2 * step, width);
    }

    private @NotNull Button addSmall(@NotNull MenuPage page, @NotNull String text, int left, int top, int width) {
        Button button = page.add(new Button(text), left, top, width, MenuForm.ROW_HEIGHT);

        button.setStyleKey(InterfaceThemeUtils.SMALL);
        button.setTextAlignment(TextAlignment.CENTER);

        return button;
    }

    /**
     * Binds the widgets of the panels the scene added itself.
     * <p>
     * Binds the widgets of the chat and of the players.
     *
     * @param controller the controller of the layer
     */
    @Override
    protected void bind(@NotNull LayerController controller) {
        controller.bind(require(this.openBox)).onChanged(box -> this.openOnly = box.isChecked());
        controller.bind(require(this.channelBox)).onChanged(box -> this.changeChannel(box.getSelection()));
        controller.bind(require(this.sendButton)).onActivated(button -> this.send());
        controller.bind(require(this.playersButton)).onActivated(button -> this.showPlayers(false));
        controller.bind(require(this.friendsButton)).onActivated(button -> this.showPlayers(true));
        controller.bind(require(this.whisperButton)).onActivated(button -> this.whisper());
        controller.bind(require(this.friendButton)).onActivated(button -> this.changeFriend());
        controller.bind(require(this.blockButton)).onActivated(button -> this.changeBlock());

        this.updateChat();
    }

    /**
     * Updates the scene at the supplied time.
     * <p>
     * Updates the rooms, opens the chat once a peer registered the session, and shows its channels and its players when they changed.
     *
     * @param time the client time in milliseconds
     */
    @Override
    public void update(long time) {
        super.update(time);

        LinkRoomSource current = this.link;
        CommunitySession community = current == null ? null : current.findCommunity();

        if (this.chat == null && community != null) {
            ChannelChat created = new ChannelChat(community, this.getShared().getClient().getRun().getContext().getLocale(), CHANNEL);

            this.quietEnd = this.record.isEmpty() ? time : time + QUIET_TIME;

            created.addLog(this::addEntry, false);
            created.open();
            created.showAvailable();

            this.chat = created;
        }

        if (this.playerTable != null) {
            this.updateChat();
        }
    }

    /**
     * Adds an entry of the chat to the record; the notices about who is there are left out while the lobby comes back to the chat.
     */
    private void addEntry(@NotNull ChatEntry entry) {
        if (entry.getKind() == ChatEntryKind.INFO && this.getShared().getClient().getTime() < this.quietEnd) {
            return;
        }

        int color = switch (entry.getKind()) {
            case SAY -> entry.isBacklog() ? PaletteUtils.TEXT_SECONDARY : PaletteUtils.TEXT;
            case EMOTE -> PaletteUtils.TEXT_SECONDARY;
            case WHISPER -> WHISPER_COLOR;
            case INFO -> PaletteUtils.AMBER;
            case ERROR -> PaletteUtils.DANGER;
        };

        this.record.add(entry.getPrefix() + entry.getText(), color);
    }

    /**
     * Shows the channels, the players or the friends, and what the buttons do to the chosen player.
     */
    private void updateChat() {
        ChannelChat current = this.chat;
        boolean open = current != null;
        ComboBox channels = require(this.channelBox);

        if (current != null) {
            Locale locale = this.getShared().getClient().getRun().getContext().getLocale();
            ChatChannel channel = current.findChannel();
            List<String> names = new ArrayList<>();

            if (!locale.equals(current.getLocale())) {
                current.setLocale(locale);
            }

            for (ChannelSummary summary : current.listChannels()) {
                names.add(summary.getName());
            }

            if (!names.equals(channels.getEntries())) {
                channels.setEntries(names);
            }

            int selection = channel == null ? ComboBox.NO_SELECTION : names.indexOf(channel.getName());

            if (channels.getSelection() != selection) {
                channels.setSelection(selection);
            }
        }

        channels.setEnabled(open);
        require(this.chatInput).setEnabled(open);
        require(this.sendButton).setEnabled(open);
        require(this.playersButton).setSelected(!this.friendsShown);
        require(this.friendsButton).setSelected(this.friendsShown);

        this.updatePlayers(current);
        this.updateButtons(current);
    }

    /**
     * Shows the members of the channel or the friends if they changed; the player whose row is selected is the chosen one, and stays it while
     * listed.
     */
    private void updatePlayers(@Nullable ChannelChat current) {
        TableBox table = require(this.playerTable);
        int selected = table.getSelection();
        LinkPlayer player = selected >= 0 && selected < this.players.size() ? this.players.get(selected) : null;
        List<LinkPlayer> listed = new ArrayList<>();
        List<TableRow> rows = new ArrayList<>();

        if (current != null && this.friendsShown) {
            for (LinkPlayer friend : current.getFriends()) {
                PlayerPresence presence = current.findPresence(friend);

                listed.add(friend);
                rows.add(new TableRow(List.of(current.getTaggedName(friend)), presence != null ? PaletteUtils.GOOD : PaletteUtils.TEXT_MUTED,
                                      presence != null ? presence.getLatencyEstimate().getLatencyClass() : null));
            }
        } else if (current != null) {
            for (PlayerPresence member : current.getMembers()) {
                boolean self = current.isSelf(member);

                listed.add(member.getPlayer());
                rows.add(new TableRow(List.of(member.getTaggedName()), this.findColor(current, member),
                                      self ? null : member.getLatencyEstimate().getLatencyClass()));
            }
        }

        this.players = listed;

        int selection = player == null ? TableBox.NO_SELECTION : listed.indexOf(player);

        this.chosenPlayer = selection >= 0 ? player : null;

        if (!rows.equals(table.getRows()) || selected != selection) {
            table.setRows(rows);
            table.setSelection(selection);
        }
    }

    private int findColor(@NotNull ChannelChat current, @NotNull PlayerPresence member) {
        if (current.isSelf(member)) {
            return PaletteUtils.AMBER_BRIGHT;
        }

        if (current.isBlocked(member.getPlayer())) {
            return PaletteUtils.DANGER;
        }

        if (current.isFriend(member)) {
            return PaletteUtils.GOOD;
        }

        return member.getStatus() == PlayerStatus.AWAY || !member.canPlayTogether() ? PaletteUtils.TEXT_SECONDARY : PaletteUtils.TEXT;
    }

    private void updateButtons(@Nullable ChannelChat current) {
        GameTexts texts = this.getShared().getTexts();
        LinkPlayer player = this.chosenPlayer;
        PlayerPresence presence = current == null || player == null ? null : current.findPresence(player);
        boolean other = current != null && player != null && (presence == null || !current.isSelf(presence));
        boolean friend = other && current.getFriends().contains(player);
        boolean blocked = other && current.isBlocked(player);
        Label line = require(this.playerStatus);
        Button friendChange = require(this.friendButton);
        Button blockChange = require(this.blockButton);

        line.setText(current == null || player == null ? "" : current.getStatusText(presence));

        friendChange.setText(texts.get(friend ? GameText.LOBBY_REMOVE_FRIEND : GameText.LOBBY_ADD_FRIEND));
        blockChange.setText(texts.get(blocked ? GameText.LOBBY_UNBLOCK : GameText.LOBBY_BLOCK));

        require(this.whisperButton).setEnabled(other && presence != null);
        friendChange.setEnabled(other);
        blockChange.setEnabled(other);
    }

    private void showPlayers(boolean friends) {
        this.friendsShown = friends;

        require(this.playerTable).setSelection(TableBox.NO_SELECTION);
    }

    private void changeChannel(int selection) {
        ChannelChat current = this.chat;

        if (current != null && selection != ComboBox.NO_SELECTION) {
            current.join(require(this.channelBox).getEntries().get(selection));
        }
    }

    private void send() {
        ChannelChat current = this.chat;
        TextInput input = require(this.chatInput);

        if (current != null) {
            current.submit(input.getText());
        }

        input.setText("");
        this.requireLayer().setFocused(input);
    }

    /**
     * Puts the start of a whisper to the chosen player into the typed line.
     */
    private void whisper() {
        ChannelChat current = this.chat;
        LinkPlayer player = this.chosenPlayer;
        TextInput input = require(this.chatInput);

        if (current != null && player != null) {
            input.setText(current.createWhisperStart(player));
            this.requireLayer().setFocused(input);
        }
    }

    private void changeFriend() {
        ChannelChat current = this.chat;
        LinkPlayer player = this.chosenPlayer;

        if (current == null || player == null) {
            return;
        }

        if (current.getFriends().contains(player)) {
            current.removeFriend(player);
        } else {
            current.addFriend(current.getTaggedName(player));
        }
    }

    private void changeBlock() {
        ChannelChat current = this.chat;
        LinkPlayer player = this.chosenPlayer;

        if (current == null || player == null) {
            return;
        }

        if (current.isBlocked(player)) {
            current.unblock(player);
        } else {
            current.block(player);
        }
    }

    private void closeChat() {
        ChannelChat current = this.chat;

        this.chat         = null;
        this.chosenPlayer = null;

        if (current != null) {
            current.close();
        }
    }


    /**
     * Closes the scene and releases what it holds. A switcher closes a scene it opened when the scene is left or the switcher closes, and the
     * retained scene only when the switcher closes, also if it never opened it. It closes no other scene it never opened.
     * <p>
     * Closes the chat, drops the layer of the menu and closes the source of the rooms.
     */
    @Override
    public void close() {
        this.closeChat();

        super.close();

        this.link = null;

        this.openBox       = null;
        this.channelBox    = null;
        this.chatInput     = null;
        this.sendButton    = null;
        this.playersButton = null;
        this.friendsButton = null;
        this.playerTable   = null;
        this.playerStatus  = null;
        this.whisperButton = null;
        this.friendButton  = null;
        this.blockButton   = null;
    }
}
