package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.app.ScrollSpeedBinding;
import org.fogofwarlabs.sc4j.engine.client.camera.ContinuousScrollRate;
import org.fogofwarlabs.sc4j.engine.client.camera.StandardCameraDriver;
import org.fogofwarlabs.sc4j.engine.client.camera.ViewJumps;
import org.fogofwarlabs.sc4j.engine.client.command.ControlGroups;
import org.fogofwarlabs.sc4j.engine.client.command.EditableSelection;
import org.fogofwarlabs.sc4j.engine.client.command.SelectionFilter;
import org.fogofwarlabs.sc4j.engine.client.game.GameScreen;
import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.input.Key;
import org.fogofwarlabs.sc4j.engine.client.input.KeyModifier;
import org.fogofwarlabs.sc4j.engine.client.ui.Button;
import org.fogofwarlabs.sc4j.engine.client.ui.LayerController;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.event.PresentationEventBus;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.GameTimeUtils;
import org.fogofwarlabs.sc4j.engine.game.PlayerOutcome;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.session.ReplayPlayer;
import org.fogofwarlabs.sc4j.engine.session.SimulationPacer;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.manifest.settings.EngineSettings;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatSystem;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.run.GameRun;
import org.fogofwarlabs.sc4j.smogfront.client.run.Seat;
import org.fogofwarlabs.sc4j.smogfront.client.sound.*;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.rules.TeamOutcomeUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Gives the game of one run ({@link GameRun}) at this machine what surrounds its screen:
 * <ul>
 *     <li>the sounds: the positional sounds of the world ({@link GameSoundListener}, {@link WorkSoundListener}, {@link WorldSounds}), the
 *     alerts of the person who plays ({@link PersonSoundListener}), the interface sounds of the HUD ({@link HudSounds}), the sound of a
 *     selection that gained a unit, and the ambience while the game shows;</li>
 *     <li>the music of a game ({@link SmogfrontMusic}): the field tracks, and the battle track while the units of the person fight, in a
 *     game without a person the units of any players ({@link FightWatch}); the music is lowered while the menu is open;</li>
 *     <li>the menu, which Escape opens: Resume, Options and Leave game. A game the person may pause ({@link GameRun#isPausable}) is paused
 *     while the menu is open; a game other machines run goes on, and leaving it asks once, then gives the person's side up
 *     ({@link GameRun#leave}) and waits at most {@value #LEAVE_WAIT} milliseconds for the defeat. A playback is left at once;</li>
 *     <li>the outcome: {@value #OUTCOME_DELAY} milliseconds after the game ended for this machine ({@link GameRun#isEnded}), or at Escape
 *     before that, and at once after the person left or the run failed, the scene changes to the outcome screen ({@link OutcomeScene}) with
 *     the counts of every side ({@link GameStatistics}), the line of a failed run and the mark of a game with cheats
 *     ({@link CheatSystem#isUsed}). A playback shows no outcome screen;</li>
 *     <li>the controls of a playback ({@link ReplayBar}), which also choose whose sight the screen shows; an observer sees everything, with
 *     the resources of every side;</li>
 *     <li>the conveniences of the keys the screen does not use: Space centres the camera on the last alert ({@link ViewJumps}), Control with a
 *     digit keeps the person's selection as a control group, Shift with a digit adds the selection to it, a digit selects the group
 *     and the same digit again centres the camera on it ({@link ControlGroups});</li>
 *     <li>the scroll speed of the options on the screen's camera.</li>
 * </ul>
 * The shell only reads the game: its listeners hear the ticks and the events of the game and change nothing the game's state hash covers.
 */
public final class GameShell implements AutoCloseable {
    /**
     * The time between the decision of the game and the outcome screen, in milliseconds.
     */
    public static final long OUTCOME_DELAY = 2500;
    /**
     * The longest time the shell waits for the defeat of a person who leaves a game other machines run, in milliseconds.
     */
    public static final long LEAVE_WAIT = 3000;
    /**
     * The number of control groups, one for each digit key.
     */
    public static final int CONTROL_GROUP_COUNT = 10;

    private static final @NotNull String PAUSE_NAME = "pause";

    private static final @NotNull String COLOR_PREFIX = " (";
    private static final @NotNull String COLOR_SUFFIX = ")";

    private static final int PAUSE_WIDTH = 340;

    private static final int NO_VIEW_SLOTS = 0;
    private static final int VIEW_SNAP = 1;

    private static final long NOT_DECIDED = -1;
    private static final int NO_GROUP = -1;

    private static final @NotNull List<@NotNull Key> GROUP_KEYS = List.of(Key.DIGIT_0, Key.DIGIT_1, Key.DIGIT_2, Key.DIGIT_3, Key.DIGIT_4,
                                                                          Key.DIGIT_5, Key.DIGIT_6, Key.DIGIT_7, Key.DIGIT_8, Key.DIGIT_9);

    private final @NotNull SmogfrontClient shared;
    private final @NotNull GameExit exit;

    private final @NotNull GameRun run;
    private final @NotNull Simulation simulation;
    private final @NotNull Game game;
    private final @Nullable Player person;
    private final @NotNull GameView view;
    private final @NotNull GameScreen screen;
    private final @NotNull SimulationPacer pacer;

    private final @NotNull ViewJumps jumps;
    private final @NotNull ControlGroups groups;
    private final @NotNull SelectionFilter<Unit> groupFilter;
    private final @NotNull ScrollSpeedBinding scrollSpeed;

    private final @NotNull WorldSounds world;
    private final @NotNull FightWatch fights;
    private final @NotNull WorkSoundListener workSounds;
    private final @Nullable PersonSoundListener personSounds;
    private final @NotNull HudSounds hudSounds;
    private final @NotNull GameStatistics statistics;

    private final @NotNull Set<@NotNull Unit> selected;
    private int selectionChanges;

    private int recalledGroup;
    private int recalledChanges;

    private final @Nullable ReplayBar replayBar;

    private @Nullable UiLayer pauseMenu;
    private @Nullable UiLayer leaveQuestion;

    private long decidedTime;
    private boolean reported;
    private boolean leaving;
    private long leavingTime;
    private boolean left;

    /**
     * Creates a {@link GameShell} instance of the started game of an open run: adds its listeners to the game's simulation and events, puts the
     * interface sounds before the listener of the screen's HUD, binds the camera to the scroll speed of the options, starts the ambience and
     * the music of a game, and shows the controls of a playback.
     *
     * @param shared      the shared services of the game's scenes
     * @param exit        tells what follows the game
     * @param run         the open run of the game
     * @param view        the view of the game, whose viewed player the controls of a playback choose
     * @param events      the presentation events of the game
     * @param screen      the game's screen
     * @param groupFilter the filter of the units a recalled control group selects
     */
    public GameShell(@NotNull SmogfrontClient shared, @NotNull GameExit exit,
                     @NotNull GameRun run, @NotNull GameView view, @NotNull PresentationEventBus events, @NotNull GameScreen screen,
                     @NotNull SelectionFilter<Unit> groupFilter) {
        SmogfrontSounds sounds = shared.getSounds();
        Player localPerson = run.getPerson();
        ReplayPlayer replay = run.findReplayPlayer();
        List<Seat> seats = run.getSeats();
        ContinuousScrollRate scrollRate = new ContinuousScrollRate();

        this.shared = shared;
        this.exit   = exit;

        this.run        = run;
        this.simulation = run.getSession().getSimulation();
        this.game       = run.getGame();
        this.person     = localPerson;
        this.view       = view;
        this.screen     = screen;
        this.pacer      = run.getPacer();

        this.jumps       = new ViewJumps(screen.getCamera(), NO_VIEW_SLOTS, VIEW_SNAP);
        this.groups      = new ControlGroups(CONTROL_GROUP_COUNT);
        this.groupFilter = groupFilter;
        this.scrollSpeed = new ScrollSpeedBinding(shared.getOptions().getSettings(), EngineSettings.SCROLL_SPEED, scrollRate);

        this.world        = new WorldSounds(sounds, view, screen.getCamera());
        this.fights       = new FightWatch(localPerson, view);
        this.workSounds   = new WorkSoundListener(shared.getContent(), this.game, view, this.simulation.getEffects(), this.world);
        this.personSounds = localPerson == null ? null
                                                : new PersonSoundListener(sounds, shared.getContent(), shared.getTexts(), this.game, localPerson,
                                                                          view, screen, this.jumps);
        this.hudSounds    = new HudSounds(sounds, this.game.getContent().getTable(UnitType.KIND));
        this.statistics   = new GameStatistics(shared.getContent(), this.game, view, this.simulation.getEffects());

        this.selected         = Collections.newSetFromMap(new IdentityHashMap<>());
        this.selectionChanges = screen.getSelection().getChangeCount();

        this.recalledGroup   = NO_GROUP;
        this.recalledChanges = 0;

        this.replayBar = replay == null ? null : new ReplayBar(shared, replay, view, seats);

        this.pauseMenu     = null;
        this.leaveQuestion = null;

        this.decidedTime = NOT_DECIDED;
        this.reported    = false;
        this.leaving     = false;
        this.leavingTime = 0;
        this.left        = false;

        new GameSoundListener(shared.getContent(), this.game, view, this.world).subscribe(events);

        this.fights.subscribe(events);
        this.statistics.subscribe(events);
        this.simulation.addTickListener(this.workSounds);
        this.simulation.addTickListener(this.statistics);

        if (this.personSounds != null) {
            this.personSounds.subscribe(events);
            screen.getIssuer().addListener(this.personSounds);
        }

        screen.addListener(this.hudSounds);

        if (screen.getCameraDriver() instanceof StandardCameraDriver driver) {
            driver.setScrollRate(scrollRate);
        }

        sounds.startAmbience();
        shared.getMusic().startGame();
    }

    /**
     * @return {@code true} if the menu of a game the person may pause is open or a playback is paused, {@code false} otherwise
     */
    public boolean isPaused() {
        ReplayPlayer replay = this.run.findReplayPlayer();

        return this.pauseMenu != null && this.run.isPausable() || replay != null && replay.isPaused();
    }

    /**
     * @return the bottom of what the shell shows over the top of the game's screen, the controls of a playback, {@code 0} for nothing
     */
    public float getCoveredTop() {
        ReplayBar bar = this.replayBar;

        return bar != null ? bar.getBottom() : 0;
    }


    /**
     * Updates the shell after the game's screen: plays the sound of a selection that gained a unit, starts the sounds the ticks asked for,
     * moves the loops, runs the music, lowered while the menu is open and told whether the units fight, updates the controls of a
     * playback, and changes to the outcome screen once the game has been over for this machine for {@value #OUTCOME_DELAY} milliseconds,
     * at once after the person left or the run failed, and {@value #LEAVE_WAIT} milliseconds after the person left a game that does not
     * end.
     *
     * @param elapsed the time since the last update in milliseconds
     */
    public void update(long elapsed) {
        ReplayBar bar = this.replayBar;
        SmogfrontMusic music = this.shared.getMusic();

        this.updateSelection();

        this.workSounds.feedLoops();
        this.world.update(elapsed, !this.isPaused());

        music.setLowered(this.pauseMenu != null);
        music.setFighting(this.fights.isFighting());
        music.update();

        if (bar != null) {
            bar.update(this.shared.getClient().getCanvas());

            return;
        }

        if (this.left) {
            return;
        }

        if (this.leaving) {
            this.leavingTime += elapsed;
        }

        if (!this.run.isEnded()) {
            if (this.leaving && this.leavingTime >= LEAVE_WAIT) {
                this.showOutcome();
            }

            return;
        }

        this.decidedTime = this.decidedTime == NOT_DECIDED ? 0 : this.decidedTime + elapsed;

        this.reportOutcome();

        if (this.decidedTime >= OUTCOME_DELAY || this.leaving || this.run.findFailure() != null) {
            this.showOutcome();
        }
    }

    /**
     * Plays the selection sound when the selection changed and holds a unit it did not hold before; a selection that only lost units, such
     * as one whose unit died, plays nothing.
     */
    private void updateSelection() {
        EditableSelection selection = this.screen.getSelection();
        int changes = selection.getChangeCount();

        if (changes == this.selectionChanges) {
            return;
        }

        List<Unit> units = selection.getUnits();
        boolean gained = false;

        for (Unit unit : units) {
            gained = gained || !this.selected.contains(unit);
        }

        this.selectionChanges = changes;

        this.selected.clear();
        this.selected.addAll(units);

        if (gained) {
            this.hudSounds.playSelection(units);
        }
    }

    /**
     * Handles an input event the game's screen did not use: Escape opens the menu, or the outcome screen of a game that is over for this
     * machine; Space centres the camera on the last alert, if there was one; a digit selects its control group, with Control it keeps the
     * selection as the group and with Shift it adds the selection to the group.
     *
     * @param event the event
     * @return {@code true} if the shell used the event, {@code false} otherwise
     */
    public boolean handleInput(@NotNull InputEvent event) {
        if (event.getType() != InputEvent.Type.KEY_PRESSED) {
            return false;
        }

        if (event.getKey() == Key.ESCAPE) {
            if (this.replayBar == null && this.run.isEnded()) {
                this.showOutcome();
            } else {
                this.openPauseMenu();
            }

            return true;
        }

        if (event.getKey() == Key.SPACE) {
            if (this.personSounds != null && this.personSounds.hasAlert()) {
                this.jumps.jumpToAlert();
            }

            return true;
        }

        int group = GROUP_KEYS.indexOf(event.getKey());

        if (group < 0) {
            return false;
        }

        this.useGroup(group, event.isModifierDown(KeyModifier.CONTROL), event.isModifierDown(KeyModifier.SHIFT));

        return true;
    }


    /**
     * Opens the menu over the game's screen and pauses the pacer of a game the person may pause; does nothing while the menu is open or
     * the person is leaving.
     */
    public void openPauseMenu() {
        if (this.pauseMenu != null || this.leaving) {
            return;
        }

        this.screen.getHud().cancelPress();

        if (this.run.isPausable()) {
            this.pacer.setPaused(true);
        }

        this.showPauseMenu();
        this.shared.getSounds().playInterface(SmogfrontSounds.MENU_OPEN);
    }

    /**
     * Builds the menu in the current language and puts it over the client's other layers.
     */
    private void showPauseMenu() {
        GameTexts texts = this.shared.getTexts();
        MenuForm form = new MenuForm(PAUSE_NAME, this.shared.getMenuSkin().getTheme(), true, true, PAUSE_WIDTH);

        form.addTitle(texts.get(this.run.isPausable() ? GameText.MENU_PAUSED : GameText.MENU_TITLE));

        Button resume = form.addButton(texts.get(GameText.MENU_RESUME));
        Button options = form.addButton(texts.get(GameText.MENU_OPTIONS));
        Button leave = form.addButton(texts.get(this.replayBar != null ? GameText.MENU_LEAVE_REPLAY : GameText.MENU_LEAVE_GAME));
        UiLayer menu = form.build();
        LayerController controller = menu.getController();

        resume.setDefault(true);
        resume.setCancel(true);

        this.shared.getSounds().bind(controller);

        controller.bind(resume).onActivated(button -> this.closePauseMenu());
        controller.bind(options).onActivated(button -> OptionsPopupUtils.open(this.shared));
        controller.bind(leave).onActivated(button -> this.askToLeave());

        this.pauseMenu = menu;

        this.shared.getClient().getLayers().push(menu);
    }

    /**
     * Shows the open menu and the controls of a playback in the current language. The menu stays open and the game stays paused.
     */
    public void showTexts() {
        UiLayer menu = this.pauseMenu;

        if (this.replayBar != null) {
            this.replayBar.showViews();
        }

        if (menu != null) {
            this.shared.getClient().getLayers().remove(menu);
            this.showPauseMenu();
        }
    }

    /**
     * Closes the menu and lets the pacer of a game the person may pause run again; does nothing while the menu is not open.
     */
    public void closePauseMenu() {
        UiLayer menu = this.pauseMenu;

        if (menu == null) {
            return;
        }

        this.pauseMenu = null;

        this.shared.getClient().getLayers().remove(menu);

        if (this.run.isPausable()) {
            this.pacer.setPaused(false);
        }
    }

    /**
     * Leaves the game from the menu: a game only this machine runs at once, a game other machines run after one question. A person who
     * still plays then gives the side up, and the outcome screen follows the defeat; an observer and a person whose game is over go to
     * the title.
     */
    private void askToLeave() {
        Player local = this.person;
        boolean playing = local != null && !this.run.isEnded();

        if (!this.run.isShared()) {
            this.leave(this.exit.getScene());

            return;
        }

        if (this.leaveQuestion != null) {
            return;
        }

        GameTexts texts = this.shared.getTexts();

        this.leaveQuestion = MessagePopupUtils.ask(this.shared, texts.get(playing ? GameText.MENU_GIVE_UP_QUESTION : GameText.MENU_LEAVE_QUESTION),
                                                   texts.get(GameText.MENU_LEAVE), texts.get(GameText.MENU_STAY), () -> {
                    this.leaveQuestion = null;

                    if (local == null) {
                        this.leave(this.exit.getScene());

                        return;
                    }

                    this.closePauseMenu();
                    this.run.leave();

                    this.leaving     = true;
                    this.leavingTime = 0;
                });
    }


    /**
     * Keeps, extends or selects a control group. Only a selection of the person's own units is kept; a group forgets the units that left the
     * game before it is selected, and its structures are selected only if it holds no unit. The key of the group that was selected last,
     * pressed again while the selection is still that group, centres the camera on the group.
     */
    private void useGroup(int group, boolean assigning, boolean adding) {
        EditableSelection selection = this.screen.getSelection();
        List<Unit> units = selection.getUnits();

        if (assigning || adding) {
            if (units.isEmpty() || this.person == null || this.view.getUnitView(units.getFirst()).findOwner() != this.person) {
                return;
            }

            if (assigning) {
                this.groups.assign(group, units);
            } else {
                this.groups.add(group, units);
            }

            return;
        }

        if (group == this.recalledGroup && selection.getChangeCount() == this.recalledChanges && !units.isEmpty()) {
            this.centerOn(units);

            return;
        }

        Set<Unit> living = Collections.newSetFromMap(new IdentityHashMap<>());

        living.addAll(this.view.getUnits());
        this.groups.retain(living::contains);

        List<Unit> recalled = this.groupFilter.filterBox(this.groups.getUnits(group));

        if (!recalled.isEmpty()) {
            selection.select(recalled);
        }

        this.recalledGroup   = group;
        this.recalledChanges = selection.getChangeCount();
    }

    /**
     * Centres the camera on the middle of units.
     */
    private void centerOn(@NotNull List<@NotNull Unit> units) {
        float x = 0;
        float y = 0;

        for (Unit unit : units) {
            UnitView shown = this.view.getUnitView(unit);

            x += shown.getX();
            y += shown.getY();
        }

        this.screen.getCamera().centerOn(x / units.size(), y / units.size());
    }


    /**
     * Returns the outcome of the person's team, a team that was still playing as defeated.
     */
    private @NotNull PlayerOutcome findOutcome(@NotNull Player local) {
        PlayerOutcome decided = TeamOutcomeUtils.findTeamOutcome(this.game, local);

        return decided == PlayerOutcome.PLAYING ? PlayerOutcome.DEFEAT : decided;
    }

    /**
     * Tells the exit of the game the outcome of the person's team, once; a game without a person and a failed run tell it nothing.
     */
    private void reportOutcome() {
        Player local = this.person;

        if (this.reported || local == null || this.run.findFailure() != null) {
            return;
        }

        this.reported = true;

        this.exit.onDecided(this.game, this.findOutcome(local));
    }

    /**
     * Changes to the outcome screen: finishes the run, which saves the replay, and shows the outcome of the person's team
     * ({@link TeamOutcomeUtils}), a person whose team was still playing as defeated, an observer and a failed run without one, with the outcome
     * of each side's team and the counts of every side. A side whose name another side has shows its colour after its name. A computer side of
     * a custom map plays what the map's triggers make it do: it shows no outcome.
     */
    private void showOutcome() {
        Player local = this.person;
        String failure = this.run.findFailure();
        String gameTime = GameTimeUtils.format(this.game.getClock().getGameTime(), this.game.getClock().getTickRate());
        List<OutcomeScene.Side> sides = new ArrayList<>();
        List<String> resourceNames = new ArrayList<>();
        PlayerOutcome outcome = null;
        boolean knockedOut = false;
        Faction faction = null;
        CustomMapData customMap = CustomMapUtils.findData(this.game);

        for (Seat seat : this.run.getSeats()) {
            Player player = seat.getPlayer();
            MapPlayer mapPlayer = customMap != null && customMap.isCustom() ? customMap.findPlayer(seat.getSlot().getSlotIndex()) : null;
            boolean mapControlled = mapPlayer != null && CustomMapUtils.isMapControlled(mapPlayer, seat.getSlot());
            PlayerOutcome sideOutcome = mapControlled ? PlayerOutcome.PLAYING : TeamOutcomeUtils.findTeamOutcome(this.game, player);
            boolean sideKnockedOut = !mapControlled && TeamOutcomeUtils.isKnockedOut(this.game, player);

            sides.add(new OutcomeScene.Side(this.describe(seat), seat.getSlot().findFaction(),
                                            SetupScene.getColor(seat.getSlot().getColorIndex()), sideOutcome, sideKnockedOut,
                                            this.statistics.getCounts(player)));

            if (seat.getPlayer() == local) {
                faction = seat.getSlot().findFaction();
            }
        }

        for (ResourceKind kind : this.statistics.getResourceKinds()) {
            resourceNames.add(this.shared.getTexts().getName(kind));
        }

        if (local != null && failure == null) {
            outcome    = this.findOutcome(local);
            knockedOut = TeamOutcomeUtils.isKnockedOut(this.game, local);
        }

        this.reportOutcome();
        this.run.finish();

        boolean cheated = this.game.getSystem(CheatSystem.KEY).isUsed();

        this.leave(new OutcomeScene(this.shared, this.exit.getChoices(outcome), outcome, knockedOut, faction, failure, gameTime, cheated, sides,
                                    resourceNames));
    }

    /**
     * Returns the shown name of a seat: its name, followed by its colour when another seat has the same name.
     */
    private @NotNull String describe(@NotNull Seat seat) {
        String name = seat.getName();

        for (Seat other : this.run.getSeats()) {
            if (other != seat && other.getName().equals(seat.getName())) {
                List<GameText> colors = GameText.COLOR_NAMES;
                String color = this.shared.getTexts().get(colors.get(Math.floorMod(seat.getSlot().getColorIndex(), colors.size())));

                name = seat.getName() + COLOR_PREFIX + color + COLOR_SUFFIX;
            }
        }

        return name;
    }

    /**
     * Asks the client to change from the game to another scene, once.
     */
    private void leave(@NotNull ClientScene next) {
        if (this.left) {
            return;
        }

        this.left = true;

        this.shared.getClient().getScenes().replace(next);
    }


    /**
     * Disposes resources.
     * <p>
     * Closes the menu, the question and the controls of a playback, removes the tick listeners from the game's simulation, stops the ambience, the
     * music of the game and the sounds of the world and releases its loops.
     */
    @Override
    public void close() {
        UiLayer menu = this.pauseMenu;
        UiLayer question = this.leaveQuestion;
        ReplayBar bar = this.replayBar;
        PersonSoundListener alerts = this.personSounds;
        SmogfrontSounds sounds = this.shared.getSounds();

        this.pauseMenu     = null;
        this.leaveQuestion = null;

        IgnoreException.execute(
                () -> {
                    if (menu != null) {
                        this.shared.getClient().getLayers().remove(menu);
                    }
                },
                () -> {
                    if (question != null) {
                        this.shared.getClient().getLayers().remove(question);
                    }
                },
                () -> {
                    if (bar != null) {
                        bar.close();
                    }
                },
                () -> this.simulation.removeTickListener(this.workSounds),
                () -> {
                    if (alerts != null) {
                        this.screen.getIssuer().removeListener(alerts);
                    }
                },
                () -> this.simulation.removeTickListener(this.statistics),
                this.scrollSpeed::close,
                sounds::stopAmbience,
                this.shared.getMusic()::stopGame,
                sounds::stopWorld,
                this.world::close
        );
    }
}
