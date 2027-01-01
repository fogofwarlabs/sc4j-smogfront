package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.app.FrameContext;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.app.scene.ShownSession;
import org.fogofwarlabs.sc4j.engine.client.command.*;
import org.fogofwarlabs.sc4j.engine.client.console.ConsoleCommandRegistry;
import org.fogofwarlabs.sc4j.engine.client.cursor.CursorContext;
import org.fogofwarlabs.sc4j.engine.client.game.GameScreen;
import org.fogofwarlabs.sc4j.engine.client.game.StandardScreenSelection;
import org.fogofwarlabs.sc4j.engine.client.hud.*;
import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.input.Key;
import org.fogofwarlabs.sc4j.engine.client.input.KeyBindingTable;
import org.fogofwarlabs.sc4j.engine.client.input.PointerButton;
import org.fogofwarlabs.sc4j.engine.client.projection.SquareProjection;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.residency.Residency;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidencyPool;
import org.fogofwarlabs.sc4j.engine.client.scene.LoadingService;
import org.fogofwarlabs.sc4j.engine.client.scene.LoadingTask;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.view.ContentNames;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.StandardGameView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.PlacementLayer;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.event.Delivery;
import org.fogofwarlabs.sc4j.engine.event.StandardPresentationEventBus;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.GameSetup;
import org.fogofwarlabs.sc4j.engine.game.PlayerOutcome;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.mod.ModContext;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ProductionWaitStartedEvent;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.session.GameSession;
import org.fogofwarlabs.sc4j.engine.session.SimulationPacer;
import org.fogofwarlabs.sc4j.engine.visibility.SightingMemory;
import org.fogofwarlabs.sc4j.smogfront.cheat.Cheat;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatCommandType;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatSystem;
import org.fogofwarlabs.sc4j.smogfront.client.hud.*;
import org.fogofwarlabs.sc4j.smogfront.client.menu.GameExit;
import org.fogofwarlabs.sc4j.smogfront.client.menu.GameShell;
import org.fogofwarlabs.sc4j.smogfront.client.menu.StandardGameExit;
import org.fogofwarlabs.sc4j.smogfront.client.run.GameRun;
import org.fogofwarlabs.sc4j.smogfront.client.run.LocalRun;
import org.fogofwarlabs.sc4j.smogfront.client.run.RunMessage;
import org.fogofwarlabs.sc4j.smogfront.client.run.Seat;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.content.HudProperties;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.rules.TeamOutcomeUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentedEvent;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Shows the game of a run ({@link GameRun}: a skirmish, the game of a room on a network or the playback of a replay) on the engine game screen: the
 * layers of the game's world ({@link GameLayers}), whose smog also tints the minimap, and the HUD in the skin of the person's faction at the
 * interface scale of the window with the game's cursors ({@link SmogfrontSkin}) and the game's layout ({@link GameHudLayout}): the console
 * ({@link ConsoleFrame}), the resources and the supply ({@link ResourcePlate}), the minimap, the selection panel ({@link UnitPanel}) of a selection
 * that never mixes units and structures ({@link UnitsFirstFilter}), the command card ({@link CommandGrid}) with the buttons of the selection in
 * fixed slots ({@link SlotCardSource}), the production queue, whose slots cancel on a press, the idle worker button ({@link IdleWorkerButton}) and
 * the messages with the typed line ({@link ChatPanel}). The camera starts centred on the start location of the person's slot, without a person on
 * that of the first side, at the zoom of the window's height, and the wheel zooms the world ({@link ViewZoom}). An observer and the viewer of a
 * replay command nothing: the HUD has no command card, and the screen shows the game through the eyes of the player the game's shell chooses
 * ({@link GameView#setViewedPlayer}).
 * <p>
 * A building that waits for its site shows as the ghost of its sprite, which a free device near the pointer pulls onto itself for a building
 * that stands on one ({@link SiteSnap}). A right press on the map runs the {@link SmartAction}. A refused action, a press on a site the
 * waiting building cannot stand on and a producer that starts waiting show the engine's message over the map for
 * {@value #MESSAGE_SHOWN_MILLISECONDS} milliseconds, fading out over {@value #MESSAGE_FADE_MILLISECONDS}.
 * <p>
 * Enter opens the typed line, which then takes the keys: a line that starts with {@code /} runs a command of the game
 * ({@code /help} lists them), any other line goes to everybody in the game as a chat line of the person ({@link GameRun#sendChat}). A chat
 * line shows the name of its sender in the sender's colour. F1 selects the next idle worker.
 * <p>
 * The run runs the ticks of the game until it is decided, and the game is measured in the client's profile ({@link ShownSession}) until
 * the scene closes. A game whose person's side is decided shows the person's outcome in one line over the map. The
 * game's shell ({@link GameShell}) plays its sounds, takes the keys the screen does not use, such as Escape for the pause menu, and changes
 * to the outcome screen of a decided game.
 */
public final class GameScene implements ClientScene {
    /**
     * The time a message shows fully, in milliseconds.
     */
    public static final long MESSAGE_SHOWN_MILLISECONDS = 6000;
    /**
     * The time a message then fades out over, in milliseconds.
     */
    public static final long MESSAGE_FADE_MILLISECONDS = 1000;

    private static final int MESSAGE_LINES = 8;
    private static final int PAGE_LINES = 7;

    private static final @NotNull Key IDLE_WORKER_KEY = Key.F1;

    private static final int OBSERVER_NAME_COLOR = 0xC0C0C0FF;
    private static final int OPAQUE = 0xFF;

    private static final int OUTCOME_COLOR = 0xFFFFFFFF;
    private static final int OUTCOME_BACKING_COLOR = 0x000000C0;
    private static final float OUTCOME_PADDING = 12;
    private static final float HALF = 2;

    /**
     * Shows the message of a refused action on a message display, with the content named as on the command card ({@link RequirementNames}).
     */
    private static final class RefusalMessages implements HudListener {
        private final @NotNull MessageDisplay messages;
        private final @NotNull HudTexts texts;
        private final @NotNull ContentNames names;

        private RefusalMessages(@NotNull MessageDisplay messages, @NotNull HudTexts texts, @NotNull ContentNames names) {
            this.messages = messages;
            this.texts    = texts;
            this.names    = names;
        }

        /**
         * Called when an action the player runs by a button or a hotkey is refused.
         * <p>
         * Shows the refusal as a message line.
         *
         * @param refusal the refused verdict of the game's rules
         * @param message the refusal as a short message line in the HUD's locale, for example {@code Not enough Gold.}
         */
        @Override
        public void onCommandRefused(@NotNull ActionVerdict refusal, @NotNull String message) {
            this.messages.addMessage(this.texts.format(HudText.MESSAGE, this.texts.describe(refusal, this.names)));
        }
    }

    /**
     * Runs the cheats of the typed line for the person: each goes into the game's command stream ({@link CheatCommandType}), unless the game
     * refuses cheats ({@link CheatSystem#isAllowed}).
     */
    private final class PersonCheats implements GameCommands.Cheats {
        /**
         * Runs a cheat for the person.
         *
         * @param cheat  the cheat
         * @param amount the amount of a cheat that gives resources, else {@code 0}
         * @return {@code null} if the cheat ran, or the line that says why the game refuses it
         */
        @Override
        public @Nullable String run(@NotNull Cheat cheat, int amount) {
            GameScreen shown = GameScene.this.screen;
            Game current = GameScene.this.game;
            CheatCommandType command = GameScene.this.shared.getContent().getCheatCommand();

            if (shown == null || current == null || GameScene.this.run.getPerson() == null || !current.getSystem(CheatSystem.KEY).isAllowed()) {
                return GameScene.this.shared.getTexts().get(GameText.CHEAT_REFUSED);
            }

            shown.getIssuer().submit(command, command.create(cheat, amount));

            return null;
        }

        /**
         * Checks whether a cheat that switches something is on for the person.
         *
         * @param cheat the cheat
         * @return {@code true} if the cheat is on, {@code false} otherwise
         */
        @Override
        public boolean isOn(@NotNull Cheat cheat) {
            Game current = GameScene.this.game;
            Player person = GameScene.this.run.getPerson();

            if (current == null || person == null) {
                return false;
            }

            CheatSystem cheats = current.getSystem(CheatSystem.KEY);

            return switch (cheat) {
                case REVEAL -> cheats.isRevealed(person);
                case FAST -> cheats.isFast(person);
                case NO_SUPPLY_LIMIT -> cheats.hasNoSupplyLimit(person);
                case ALLOY, CONDENSATE, WIN, LOSE -> false;
            };
        }
    }

    /**
     * Loads the game behind the loading screen: waits for the uploads of the sprites, whose progress it shows, then opens the game for the next
     * {@link #open}. The failure of a game that cannot be opened is kept for the open, which throws it.
     */
    private final class GameLoading implements LoadingTask {
        private final @NotNull ResidencyPool sprites;

        private boolean uploaded;
        private boolean finished;

        private GameLoading() {
            this.sprites = GameScene.this.shared.getSprites().getPool();

            this.uploaded = false;
            this.finished = false;
        }

        /**
         * @return the text shown on the loading screen
         */
        @Override
        public @NotNull String getTitle() {
            return GameScene.this.shared.getTexts().get(GameText.LOADING_TITLE);
        }

        /**
         * @return {@code true} if the task is complete or cancelled, {@code false} otherwise
         */
        @Override
        public boolean isFinished() {
            return this.finished;
        }


        /**
         * Does up to about {@code budgetNanoseconds} of work on the render thread with the graphics context current.
         * <p>
         * Commits the uploads the budget allows, and opens the game at the advance after the last of them.
         *
         * @param budgetNanoseconds the time budget in nanoseconds
         * @return the progress from {@code 0} to {@code 1}
         */
        @Override
        public float advance(long budgetNanoseconds) {
            if (!this.uploaded) {
                Residency residency = GameScene.this.shared.getResidency();

                residency.getUploads().commitOnRenderThread(budgetNanoseconds);
                residency.beginFrame();

                this.uploaded = this.sprites.getPendingCount() == 0;

                return this.sprites.getProgress();
            }

            try {
                GameScene.this.load();
            } catch (IOException | RuntimeException exception) {
                GameScene.this.loadFailure = exception;
            }

            this.finished = true;

            return 1;
        }

        /**
         * Stops the task and frees its partial work; afterwards {@link #isFinished()} returns {@code true}.
         * <p>
         * The uploads go on; no game is opened.
         */
        @Override
        public void cancel() {
            this.finished = true;
        }
    }

    /**
     * Creates the texts the selection panel shows for the current orders: those of the engine orders and the text each mode switch order,
     * the two site orders and the shutdown order have in the content ({@link HudProperties#TEXT}); the idle, guard and stop orders show none.
     *
     * @param content   the game's content
     * @param gameTexts the game's texts
     * @return the created {@link OrderTexts} instance
     */
    private static @NotNull OrderTexts createOrderTexts(@NotNull SmogfrontContent content, @NotNull GameTexts gameTexts) {
        StandardOrders orders = content.getOrders();
        OrderTexts texts = new OrderTexts();

        for (OrderType order : content.getModeOrders()) {
            String text = gameTexts.findRunningText(order);

            if (text != null && !text.isEmpty()) {
                texts.setText(order, text, false);
            }
        }

        for (OrderType order : List.of(content.getVehicleOrder(), content.getDeployAtOrder())) {
            String text = gameTexts.findRunningText(order);

            if (text != null && !text.isEmpty()) {
                texts.setText(order, text, false);
            }
        }

        String shutdownText = gameTexts.findRunningText(content.getShutdownOrder());

        if (shutdownText != null && !shutdownText.isEmpty()) {
            texts.setText(content.getShutdownOrder(), shutdownText, true);
        }

        texts.setText(orders.getType(StandardOrder.MOVE), gameTexts.get(GameText.ORDER_MOVING), false);
        texts.setText(orders.getType(StandardOrder.ATTACK), gameTexts.get(GameText.ORDER_ATTACKING), true);
        texts.setText(orders.getType(StandardOrder.ATTACK_MOVE), gameTexts.get(GameText.ORDER_ADVANCING), false);
        texts.setText(orders.getType(StandardOrder.PATROL), gameTexts.get(GameText.ORDER_PATROLLING), false);
        texts.setText(orders.getType(StandardOrder.HOLD_POSITION), gameTexts.get(GameText.ORDER_HOLDING), false);
        texts.setText(orders.getType(StandardOrder.GATHER), gameTexts.get(GameText.ORDER_GATHERING), true);
        texts.setText(orders.getType(StandardOrder.RETURN_RESOURCES), gameTexts.get(GameText.ORDER_RETURNING), false);
        texts.setText(orders.getType(StandardOrder.BUILD), gameTexts.get(GameText.ORDER_BUILDING), false);

        return texts;
    }

    /**
     * Refuses a left press on the world at a site the building that waits for its site cannot stand on: reports the engine's refusal of the
     * site to the screen's notices and takes the press, so that the building keeps waiting and the selection stays.
     *
     * @param screen the game screen
     * @param event  the input event
     * @return {@code true} if the event was such a press, {@code false} otherwise
     */
    private static boolean refuseBlockedSite(@NotNull GameScreen screen, @NotNull InputEvent event) {
        PlacementLayer placement = screen.getPlacement();

        if (event.getType() != InputEvent.Type.BUTTON_PRESSED || event.findButton() != PointerButton.LEFT || !placement.isShown()) {
            return false;
        }

        if (screen.getStandardCursorResolver().isOverHud(event.getX(), event.getY())) {
            return false;
        }

        placement.moveTo(event.getX(), event.getY());

        ActionVerdict site = placement.checkSite();

        if (site.isAllowed()) {
            return false;
        }

        screen.getNotices().reportRefusal(site);

        return true;
    }

    /**
     * Finds the cursor context of a screen's pointer: the engine's, and {@link SmogfrontSkin#RALLY} while the rally action waits for its target.
     *
     * @param screen the game screen
     * @param rally  the rally action of the screen's command card
     * @return the cursor context
     */
    private static @NotNull CursorContext findCursorContext(@NotNull GameScreen screen, @NotNull RallyAction rally) {
        CursorContext context = screen.getStandardCursorResolver().findContext();

        return context == CursorContext.TARGET && screen.getIssuer().findPendingAction() == rally ? SmogfrontSkin.RALLY : context;
    }

    /**
     * Creates the command issuer of a game's screen: the engine's issuer of the local player, whose commands also show the marks of the
     * person's orders.
     *
     * @param parts   the parts of the screen that is being built
     * @param markers the marks of the person's orders
     * @return the created {@link CommandIssuer} instance
     */
    private static @NotNull CommandIssuer createIssuer(GameScreen.@NotNull PartContext parts, @NotNull OrderMarkerLayer markers) {
        GameSession session = parts.getSession();

        return new StandardCommandIssuer(session.findLocalPlayer(), markers.wrap(session.findCommandSink()), parts.getScreenSelection().getSelection(),
                                         new KeyBindingTable<>(StandardCommandIssuer.COMPARED_MODIFIERS), parts.getTargetPicker());
    }


    private final @NotNull SmogfrontClient shared;
    private final @NotNull GameExit exit;

    private final @NotNull GameRun run;
    private boolean runOpened;
    private boolean loaded;
    private @Nullable Exception loadFailure;

    private final @NotNull ShownSession shownSession;
    private final ModContext.@NotNull LocaleListener localeListener;
    private @NotNull StandardPresentationEventBus presentationEvents;

    private @Nullable Game game;
    private @Nullable SimulationPacer pacer;

    private @Nullable GameLayers layers;
    private @Nullable GameScreen screen;
    private @Nullable GameShell shell;
    private @Nullable ViewZoom zoom;

    private @Nullable UnitPanel unitPanel;
    private @Nullable CommandGrid commandGrid;
    private @Nullable ChatPanel chat;
    private @Nullable ConsoleCommandRegistry typedCommands;
    private @Nullable GameCommands cheatCommands;
    private @Nullable IdleWorkerButton idleWorkers;
    private @Nullable GameNotices notices;
    private @Nullable ProductionWaitNotice waits;
    private @Nullable TriggerHud triggerHud;

    private @NotNull InterfaceScale hudScale;

    private long lastTime;
    private boolean centered;

    /**
     * Creates a {@link GameScene} instance of a skirmish ({@link LocalRun}); the game starts when the scene opens.
     *
     * @param shared the shared services of the game's scenes
     * @param title  the title the game returns to
     * @param setup  the game's setup, the person in the slot {@link SmogfrontGames#PERSON_SLOT}
     */
    public GameScene(@NotNull SmogfrontClient shared, @NotNull TitleScene title, @NotNull GameSetup setup) {
        this(shared, title, new LocalRun(shared, setup));
    }

    /**
     * Creates a {@link GameScene} instance of a run, which the scene opens when it opens and closes when it closes.
     *
     * @param shared the shared services of the game's scenes
     * @param title  the scene the game returns to
     * @param run    the run of the game
     */
    public GameScene(@NotNull SmogfrontClient shared, @NotNull ClientScene title, @NotNull GameRun run) {
        this(shared, new StandardGameExit(shared, title), run);
    }

    /**
     * Creates a {@link GameScene} instance of a run that is not open.
     *
     * @param shared the shared services of the game's scenes
     * @param exit   tells what follows the game
     * @param run    the run of the game, closed with the scene
     */
    public GameScene(@NotNull SmogfrontClient shared, @NotNull GameExit exit, @NotNull GameRun run) {
        this.shared = shared;
        this.exit   = exit;

        this.run         = run;
        this.runOpened   = false;
        this.loaded      = false;
        this.loadFailure = null;

        this.shownSession       = new ShownSession(shared.getClient());
        this.localeListener     = this::applyLocale;
        this.presentationEvents = new StandardPresentationEventBus();

        this.game  = null;
        this.pacer = null;

        this.layers = null;
        this.screen = null;
        this.shell  = null;
        this.zoom   = null;

        this.unitPanel     = null;
        this.commandGrid   = null;
        this.chat          = null;
        this.typedCommands = null;
        this.cheatCommands = null;
        this.idleWorkers   = null;
        this.notices       = null;
        this.waits         = null;
        this.triggerHud    = null;

        this.hudScale = InterfaceScale.ONE;

        this.lastTime = -1;
        this.centered = false;
    }

    /**
     * Returns what the scene shows, which chooses the frame limit of the run's engine settings while it is current.
     *
     * @return {@link FrameContext#GAME}: the scene shows a running game
     */
    @Override
    public @NotNull FrameContext getFrameContext() {
        return FrameContext.GAME;
    }

    /**
     * @return the scene the game returns to
     */
    public @NotNull ClientScene getTitle() {
        return this.exit.getScene();
    }

    private @NotNull GameScreen requireScreen() {
        GameScreen shown = this.screen;

        if (shown == null) {
            throw Exceptions.newIllegalStateException("The game scene is not open.");
        }

        return shown;
    }


    /**
     * Prepares what the scene shows before a loading scene switches to it or while one covers it: queues the {@link LoadingTask}s of what the
     * scene still has to load, which the loading scene advances every frame and hands over to the scene once they finished. The scene's next
     * {@link #open} uses what its tasks loaded, and loads it itself when the scene was not prepared.
     * <p>
     * Queues the loading of the sprites and the game ({@link GameLoading}).
     *
     * @param loading the loading service of the loading scene
     */
    @Override
    public void prepare(@NotNull LoadingService loading) {
        loading.enqueue(new GameLoading());
    }

    /**
     * Opens the scene and loads what it shows. A switcher calls it before the next {@link #update} each time it switches to the scene or covers a
     * scene with it, also when the scene is already open.
     * <p>
     * Opens the run, which gives the game, its session and its pacer, and creates the screen with the ground layer of the map's tileset, the
     * unit, effect and smog layers, the HUD with its skin, cursors, queue and messages, the command card and the smart action; the game of an
     * earlier open is closed. If the game cannot be opened, what was created of it is closed. The first open after a {@link #prepare} keeps the
     * game its loading opened, or throws what kept it from opening.
     *
     * @param context the client's shared services
     * @throws IOException if the run cannot be opened or the map's tileset, a sprite sheet or a picture of the effects cannot be read
     */
    @Override
    public void open(@NotNull SceneClient context) throws IOException {
        Exception failure = this.loadFailure;

        this.loadFailure = null;

        if (failure != null) {
            throw Exceptions.newIOException(failure, "The game cannot be opened: {0}", failure.getMessage());
        }

        if (!this.loaded) {
            this.load();
        }

        this.loaded = false;
    }

    /**
     * Opens the game for the next {@link #open}; the game of an earlier open is closed. If the game cannot be opened, what was created of it is
     * closed.
     */
    private void load() throws IOException {
        this.close();

        try {
            this.openGame(this.shared.getClient());
        } catch (IOException | RuntimeException exception) {
            this.close();

            throw exception;
        }

        this.loaded = true;
    }

    private void openGame(@NotNull SceneClient context) throws IOException {
        SmogfrontContent content = this.shared.getContent();
        Canvas canvas = context.getCanvas();

        this.runOpened = true;

        this.shared.getSprites().awaitResident();
        this.run.open(context, this.shownSession);

        Game created = this.run.getGame();
        MapModel map = this.shared.getMaps().getCatalog().require(created.getSetup());
        SimulationPacer startedPacer = this.run.getPacer();
        GameSession session = this.run.getSession();

        this.game  = created;
        this.pacer = startedPacer;

        this.presentationEvents = new StandardPresentationEventBus();
        this.presentationEvents.attach(session.getSimulation());

        GameView view = new SmogfrontGameView(new StandardGameView.Builder(created).setLocalPlayer(this.run.getPerson())
                                                                                   .setResourceKinds(content.getResourceKinds()));
        String tileset = map.get(StandardMapData.KEY).getTilesetName();
        GameLayers startedLayers = new GameLayers(this.shared, canvas, view, created, tileset, this.presentationEvents);

        this.layers = startedLayers;

        TypeTable<UnitType> unitTypes = created.getContent().getTable(UnitType.KIND);
        SelectionRules<Unit> selectionRules = new SmogfrontSelectionRules(view, unitTypes, content.getMarkerTag());
        SelectionFilter.Factory<Unit> filters = (capacity, rules) -> new UnitsFirstFilter(capacity, rules, unitTypes);
        GameScreen startedScreen = new GameScreen.Builder(session, view, canvas, context.getLayers(), this.shared.getFont(), new SquareProjection(),
                                                          new SmogfrontNames(this.shared.getTexts()), context.getRun().getContext().getLocale())
                .setTerrainColors(GroundColors.createMinimapColors(this.shared.getMenuSkin().findGroundColors(tileset)))
                .setPresentationEvents(this.presentationEvents)
                .setSelection(parts -> new StandardScreenSelection(view, parts.getCamera(), parts.getLayers().getPointerCapture(), selectionRules,
                                                                   OrderedSelection.UNBOUNDED_CAPACITY, filters))
                .setIssuer(parts -> createIssuer(parts, startedLayers.getMarkers()))
                .setSightingMemory(new SightingMemory.Builder().setUnitFilter(startedLayers.getUnits()::isRemembered))
                .setWorldView(startedLayers::createWorldView)
                .build();

        this.screen = startedScreen;
        this.zoom   = new ViewZoom(startedScreen.getCamera());

        startedLayers.getSnap().setScreen(startedScreen);

        this.equipScreen(startedScreen, created, view, startedLayers,
                         new DeviceStatus(created, view, content, this.shared.getTexts(), this.shared.getFont()));

        this.run.equip(startedScreen);

        context.getRun().getContext().addLocaleListener(this.localeListener);

        this.shell = new GameShell(this.shared, this.exit, this.run, view, this.presentationEvents, startedScreen,
                                   filters.create(OrderedSelection.UNBOUNDED_CAPACITY, selectionRules));

        this.lastTime = -1;
        this.centered = false;
    }

    /**
     * Shows the engine texts of the open game screen, the texts of the current orders, the help of the typed commands and the texts of the
     * game's shell in a locale.
     */
    private void applyLocale(@NotNull Locale locale) {
        GameScreen shown = this.screen;
        UnitPanel panel = this.unitPanel;
        ConsoleCommandRegistry typed = this.typedCommands;
        GameCommands cheats = this.cheatCommands;

        if (shown != null) {
            shown.setLocale(locale);
        }

        if (panel != null) {
            panel.setOrderTexts(createOrderTexts(this.shared.getContent(), this.shared.getTexts()));
        }

        if (typed != null && cheats != null) {
            cheats.register(typed);
        }

        if (this.shell != null) {
            this.shell.showTexts();
        }
    }

    /**
     * Gives a game's screen its skin and cursors and the game's HUD: the layout, the console, the resources, the selection panel with the texts
     * of the current orders and the energy of the units, the command card with the buttons of the selection and the cooldowns of the
     * abilities ({@link AbilityShades}), the production queue, the messages with the typed line and its commands and the idle worker button
     * with the notices of the game ({@link GameNotices}), and in a game of a custom map what its triggers show ({@link TriggerHud}); and the
     * ghost of a building that waits for its site and the smart action.
     *
     * @param shown  the game's screen
     * @param played the game
     * @param view   the read-only view of the game
     * @param world  the layers of the game's world, which draw the ghost of a building and keep the sites the person gave workers
     * @param status the describer of the devices, for the selection panel
     */
    private void equipScreen(@NotNull GameScreen shown, @NotNull Game played, @NotNull GameView view,
                             @NotNull GameLayers world, @NotNull DeviceStatus status) {
        SmogfrontContent content = this.shared.getContent();
        GameTexts texts = this.shared.getTexts();
        SmogfrontSkin skin = this.shared.getSkin();
        HudFont font = skin.getBodyFont();
        HudLayer hud = shown.getHud();
        RequirementNames names = new RequirementNames(new SmogfrontNames(texts), content, texts);

        CommandGrid grid = new CommandGrid(shown.getIssuer(), font, names, shown.getTexts(),
                                           GameHudLayout.COMMAND_COLUMNS, GameHudLayout.COMMAND_ROWS);
        SlotCardSource card = new SlotCardSource(played, content, texts, grid, shown::findSightingMemory, world.getSites(), shown.getNotices());
        RallyAction rally = card.getRallyAction();

        UnitPanel panel = new UnitPanel(view, shown.getSelection(), content, texts, shown.getTexts(), status, played.findSystem(EnergySystem.KEY));
        ProductionQueuePanel queue = new ProductionQueuePanel(view, shown.getSelection(), shown.getIssuer(), font, texts::getName, shown.getTexts());

        ConsoleCommandRegistry typed = new ConsoleCommandRegistry(PAGE_LINES);
        ChatPanel messages = new ChatPanel(typed, this.run::sendChat, MESSAGE_LINES, this.shared.getClient().getLayers().getClipboard());

        IdleWorkerButton workers = new IdleWorkerButton(view, shown.getSelection(), shown.getCamera(),
                                                        played.getContent().getTable(UnitType.KIND), texts, font);
        ConsoleFrame console = new ConsoleFrame();
        GameCommands cheats = new GameCommands(new PersonCheats(), texts);

        this.unitPanel     = panel;
        this.commandGrid   = grid;
        this.chat          = messages;
        this.typedCommands = typed;
        this.cheatCommands = cheats;
        this.idleWorkers   = workers;
        this.notices       = new GameNotices(played, view, messages, texts, this.run.getSeats(), this.run.getPerson());

        Player person = this.run.getPerson();
        CustomMapData customMap = CustomMapUtils.findData(played);
        boolean economyShown = customMap == null || customMap.getInfo().isEconomyShown();

        if (person != null && economyShown) {
            ProductionWaitNotice startedWaits = new ProductionWaitNotice(person, messages, shown.getTexts(), names, this.shared.getSounds());

            this.waits = startedWaits;

            this.presentationEvents.addListener(ProductionWaitStartedEvent.TYPE, startedWaits, Delivery.PREDICTED);
        }

        cheats.register(typed);
        messages.setLineTimes(MESSAGE_SHOWN_MILLISECONDS, MESSAGE_FADE_MILLISECONDS);
        panel.setOrderTexts(createOrderTexts(content, texts));
        panel.setCampStatus(new CampStatus(played, texts));
        panel.setStatusLine(new UnitStatusLine(played));
        queue.setCancelAction(card.getCancelAction());
        grid.setShades(new AbilityShades(played, shown.getSelection()));
        grid.setLights(new OrderLights(view, content, panel, card));

        hud.setHudLayout(new GameHudLayout(console, workers));
        hud.setConsolePlate(console);
        hud.setResourceDisplay(economyShown ? createResourcePlate(view, texts) : null);
        hud.setSelectionDisplay(panel);
        hud.setCommandDisplay(grid);
        hud.setQueueDisplay(queue);
        hud.setMessageDisplay(messages);
        hud.add(workers);

        if (customMap != null) {
            TriggerHud triggers = new TriggerHud(played, view, this.run.getSeats(), hud, shown.getCamera(), shown.getSelection(),
                                                 this.shared.getSounds(), this.shared.getMenuSkin(), texts);

            this.triggerHud = triggers;

            this.presentationEvents.addListener(TriggerPresentedEvent.TYPE, triggers, Delivery.PREDICTED);
            hud.add(triggers);
        }

        skin.setScale(this.hudScale);
        shown.setThemes(skin.getHudThemes(this.hudScale));
        shown.setCursor(skin.getCursor());
        shown.setCursorResolver(() -> findCursorContext(shown, rally));
        shown.getPlacement().setGhost(world.getUnits());
        shown.addListener(new RefusalMessages(messages, shown.getTexts(), names));
        shown.setCommandCardSource(card, new SmartAction(played, content.getOrders(), content.getCommands().getOrderCommand(), rally,
                                                         shown::findSightingMemory, shown.getNotices()));
    }

    /**
     * Creates the resource plate of the HUD, which shows every side of the run while the screen shows the game without a player's sight.
     *
     * @param view  the read-only view of the game
     * @param texts the texts of the game
     * @return the created {@link ResourcePlate} instance
     */
    private @NotNull ResourcePlate createResourcePlate(@NotNull GameView view, @NotNull GameTexts texts) {
        ResourcePlate plate = new ResourcePlate(view, new SmogfrontNames(texts));

        plate.setSides(this.run.getSeats());

        return plate;
    }

    /**
     * Shows the chat lines and the notices the run took since the last update: a chat line with the name of its sender in the sender's
     * colour, that of an observer in grey.
     *
     * @param shown the game's screen
     */
    private void showMessages(@NotNull GameScreen shown) {
        ChatPanel messages = this.chat;

        if (messages == null) {
            return;
        }

        for (RunMessage message : this.run.takeMessages()) {
            String sender = message.getSender();
            Player player = message.getPlayer();

            if (sender == null) {
                messages.addMessage(message.getText());
            } else {
                int color = player != null ? shown.getView().getPlayerView(player).getColor() << Byte.SIZE | OPAQUE : OBSERVER_NAME_COLOR;

                messages.addChatLine(sender, color, message.getText());
            }
        }
    }

    /**
     * Updates the scene at the supplied time.
     * <p>
     * Runs the ticks the time since the last update allows through the run, none once the game is decided, shows the chat lines and notices
     * that came, the defeated sides and the refused sites ({@link GameNotices}), then updates the screen, the idle worker button and the game's
     * shell.
     *
     * @param time the client time in milliseconds
     */
    @Override
    public void update(long time) {
        Game current = this.game;
        SimulationPacer running = this.pacer;
        GameSession session = this.shownSession.findSession();
        GameScreen shown = this.requireScreen();

        if (current == null || running == null || session == null) {
            throw Exceptions.newIllegalStateException("The game scene has no game.");
        }

        long elapsed = this.lastTime < 0 ? 0 : Math.max(0, time - this.lastTime);

        this.lastTime = time;

        this.run.update(elapsed);
        this.showMessages(shown);

        if (this.notices != null) {
            this.notices.update();
        }

        if (this.waits != null) {
            this.waits.update();
        }

        shown.setPaused(this.shell != null && this.shell.isPaused());
        shown.update(elapsed);

        if (this.idleWorkers != null) {
            this.idleWorkers.update();
        }

        if (this.triggerHud != null) {
            this.triggerHud.setCoveredTop(this.shell != null ? this.shell.getCoveredTop() : 0);
            this.triggerHud.update(elapsed);
        }

        if (this.shell != null) {
            this.shell.update(elapsed);
        }
    }

    /**
     * Draws the scene: the game screen, at the first draw of a game with the camera centred on the start location of the person, without a
     * person on that of the first side, and over it the person's outcome once the person's side is decided.
     *
     * @param surface the surface
     * @throws IOException if a resource the scene draws cannot be read
     */
    @Override
    public void draw(@NotNull Canvas surface) throws IOException {
        GameScreen shown = this.requireScreen();
        Game current = this.game;
        Player person = this.run.getPerson();
        int width = surface.getWidth();
        int height = surface.getHeight();

        if (!this.centered && current != null) {
            List<Seat> seats = this.run.getSeats();
            int firstSlot = seats.isEmpty() ? SmogfrontGames.PERSON_SLOT : seats.getFirst().getPlayer().getIndex();
            int slotIndex = person != null ? person.getIndex() : firstSlot;
            StartLocation start = this.shared.getMaps().getCatalog().require(current.getSetup()).findStartLocation(slotIndex);

            this.centered = true;

            shown.getCamera().setScreenSize(width, height);

            if (this.zoom != null) {
                this.zoom.start(height);
            }

            if (start != null) {
                shown.getCamera().centerOn(start.getX(), start.getY());
            }
        }

        this.shared.getResidency().beginFrame();
        this.applyScale(shown, InterfaceScale.of(width, height));
        shown.drawContent(width, height);

        if (this.layers != null) {
            this.layers.drawMinimapSmog(shown.getHud());
        }

        if (current != null && person != null && current.getOutcome().getOutcome(person) != PlayerOutcome.PLAYING) {
            this.drawOutcome(surface, shown.getHud(), TeamOutcomeUtils.findTeamOutcome(current, person));
        }

        this.shared.getResidency().endFrame();
        this.shared.getSprites().reportFailures();
    }

    /**
     * Gives the HUD the themes and fonts of an interface scale, unless it has them.
     *
     * @param shown the game screen
     * @param scale the interface scale of the window
     */
    private void applyScale(@NotNull GameScreen shown, @NotNull InterfaceScale scale) {
        if (scale.equals(this.hudScale)) {
            return;
        }

        SmogfrontSkin skin = this.shared.getSkin();

        this.hudScale = scale;

        skin.setScale(scale);
        shown.setThemes(skin.getHudThemes(scale));
    }

    /**
     * Draws the outcome of the person's team as one line on a dark backing at the centre of the part of the surface the HUD leaves free,
     * Knocked out while the team plays on.
     *
     * @param surface the surface
     * @param hud     the HUD of the game screen, laid out on the surface
     * @param outcome the outcome of the person's team ({@link TeamOutcomeUtils})
     */
    private void drawOutcome(@NotNull Canvas surface, @NotNull HudLayer hud, @NotNull PlayerOutcome outcome) {
        Font font = this.shared.getSkin().getHeadingFont();
        float padding = this.hudScale.of(OUTCOME_PADDING);
        GameText shown = switch (outcome) {
            case VICTORY -> GameText.OUTCOME_VICTORY;
            case DEFEAT -> GameText.OUTCOME_DEFEAT;
            case DRAW -> GameText.OUTCOME_DRAW;
            case PLAYING -> GameText.OUTCOME_KNOCKED_OUT;
        };
        String text = this.shared.getTexts().get(shown);
        float textWidth = font.measure(text);
        float left = (hud.getViewInsetLeft() + surface.getWidth() - hud.getViewInsetRight() - textWidth) / HALF;
        float top = (hud.getViewInsetTop() + surface.getHeight() - hud.getViewInsetBottom() - font.getLineHeight()) / HALF;

        surface.fillRectangle(left - padding, top - padding, textWidth + 2 * padding, font.getLineHeight() + 2 * padding, OUTCOME_BACKING_COLOR);
        font.draw(surface, text, left, top, OUTCOME_COLOR);
    }

    /**
     * Handles an input event while the scene is current and no layer over it took the event. A covered scene gets only the events the covering
     * scene hands on.
     * <p>
     * The open typed line takes the keys and the typed characters ({@link #typeLine}), and Enter opens it. A wheel movement over the map zooms
     * the world. The key of the idle workers selects the next one, and Escape runs the button of the command card with that key while no
     * action waits for its target. A left press that places a building which stands on a device is moved onto the device near it
     * ({@link SiteSnap#snapPress}). A left press on a site the waiting building cannot stand on is refused ({@link #refuseBlockedSite}); the
     * game screen takes every other event first, and the game's shell takes what it does not use.
     *
     * @param event the event
     * @return {@code true} if the scene used the event, {@code false} otherwise
     */
    @Override
    public boolean handleInput(@NotNull InputEvent event) {
        GameScreen shown = this.requireScreen();
        GameLayers world = this.layers;

        if (this.typeLine(shown, event) || this.zoomWorld(shown, event) || this.runKey(shown, event)) {
            return true;
        }

        InputEvent placed = world != null ? world.getSnap().snapPress(shown, event) : event;

        if (refuseBlockedSite(shown, placed) || shown.handleInput(placed)) {
            return true;
        }

        return this.shell != null && this.shell.handleInput(event);
    }

    /**
     * Hands a key event, a typed character or a composition to the open typed line, and opens the line on Enter. A key that goes up while
     * the line is open still goes to the game screen.
     *
     * @param shown the game screen
     * @param event the input event
     * @return {@code true} if the typed line or the game screen took the event for it, {@code false} otherwise
     */
    private boolean typeLine(@NotNull GameScreen shown, @NotNull InputEvent event) {
        ChatPanel line = this.chat;

        if (line == null || event.hasPosition()) {
            return false;
        }

        if (line.isOpen()) {
            return line.handleInput(event) || event.getType() == InputEvent.Type.KEY_RELEASED && shown.handleInput(event);
        }

        if (event.getType() == InputEvent.Type.KEY_PRESSED && (event.getKey() == Key.ENTER || event.getKey() == Key.KEYPAD_ENTER)) {
            line.open();

            return true;
        }

        return false;
    }

    /**
     * Runs the keys of the scene's own HUD parts: the key of the idle workers selects the next idle worker, and Escape runs the button of
     * the command card with that key while no action waits for its target.
     *
     * @param shown the game screen
     * @param event the input event
     * @return {@code true} if the event was such a key and did something, {@code false} otherwise
     */
    private boolean runKey(@NotNull GameScreen shown, @NotNull InputEvent event) {
        IdleWorkerButton workers = this.idleWorkers;
        CommandGrid grid = this.commandGrid;

        if (event.getType() != InputEvent.Type.KEY_PRESSED) {
            return false;
        }

        if (event.getKey() == IDLE_WORKER_KEY) {
            return workers != null && workers.selectNext();
        }

        return event.getKey() == Key.ESCAPE && grid != null && shown.getIssuer().findPendingAction() == null && grid.runEscape();
    }

    /**
     * Zooms the world on a wheel movement over the map ({@link ViewZoom#handleInput}).
     *
     * @param shown the game screen
     * @param event the input event
     * @return {@code true} if the event zoomed the world, {@code false} otherwise
     */
    private boolean zoomWorld(@NotNull GameScreen shown, @NotNull InputEvent event) {
        ViewZoom worldZoom = this.zoom;

        return worldZoom != null && event.getType() == InputEvent.Type.WHEEL_SCROLLED &&
               !shown.getStandardCursorResolver().isOverHud(event.getX(), event.getY()) && worldZoom.handleInput(event);
    }


    /**
     * Closes the scene and releases what it holds. A switcher closes a scene it opened when the scene is left or the switcher closes, and the
     * retained scene only when the switcher closes, also if it never opened it. It closes no other scene it never opened.
     * <p>
     * Closes the game's shell, the screen, the layers of the game's world and the run, if the scene opened it; the scene holds no game
     * afterwards.
     */
    @Override
    public void close() {
        GameScreen shown = this.screen;
        GameLayers shownLayers = this.layers;
        GameShell shownShell = this.shell;
        boolean opened = this.runOpened;

        this.shared.getClient().getRun().getContext().removeLocaleListener(this.localeListener);

        this.runOpened = false;
        this.loaded    = false;

        this.game  = null;
        this.pacer = null;

        this.layers = null;
        this.screen = null;
        this.shell  = null;
        this.zoom   = null;

        this.unitPanel     = null;
        this.commandGrid   = null;
        this.chat          = null;
        this.typedCommands = null;
        this.cheatCommands = null;
        this.idleWorkers   = null;
        this.notices       = null;
        this.waits         = null;
        this.triggerHud    = null;

        IgnoreException.execute(
                () -> {
                    if (shownShell != null) {
                        shownShell.close();
                    }
                },
                () -> {
                    if (shown != null) {
                        shown.close();
                    }
                },
                () -> {
                    if (shownLayers != null) {
                        shownLayers.close();
                    }
                },
                this.presentationEvents::detach,
                this.shownSession::close,
                () -> {
                    if (opened) {
                        this.run.close();
                    }
                }
        );
    }
}
