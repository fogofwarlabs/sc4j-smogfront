package org.fogofwarlabs.sc4j.smogfront.client.run;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.log.Logger;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.app.scene.ShownSession;
import org.fogofwarlabs.sc4j.engine.client.game.GameScreen;
import org.fogofwarlabs.sc4j.engine.file.AutomaticReplay;
import org.fogofwarlabs.sc4j.engine.file.GameFileFormat;
import org.fogofwarlabs.sc4j.engine.file.GameFileStart;
import org.fogofwarlabs.sc4j.engine.file.GameRecording;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.GameSetup;
import org.fogofwarlabs.sc4j.engine.net.room.RoomSession;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.session.GameSession;
import org.fogofwarlabs.sc4j.engine.session.ReplayPlayer;
import org.fogofwarlabs.sc4j.engine.session.SessionFactory;
import org.fogofwarlabs.sc4j.engine.session.SimulationPacer;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs a skirmish of the person at this machine against computer players in a local session: the person plays the slot
 * {@link SmogfrontGames#PERSON_SLOT}, may pause the game, and the game is recorded in the run's replay format and saved when it ends or is
 * left. The person's chat lines show only on this machine.
 */
public final class LocalRun implements GameRun {
    private static final @NotNull Logger LOGGER = Logger.of(LocalRun.class);

    private static final @NotNull String LOG_LABEL = "GAME";

    private final @NotNull SmogfrontClient shared;
    private final @NotNull GameSetup setup;

    private @Nullable Game game;
    private @Nullable GameSession session;
    private @Nullable SimulationPacer pacer;
    private @Nullable Player person;

    private @Nullable GameRecording recording;
    private final @NotNull StateHashLog hashes;

    private final @NotNull List<@NotNull Seat> seats;
    private final @NotNull List<@NotNull RunMessage> messages;

    private boolean finished;

    /**
     * Creates a {@link LocalRun} instance; the game is created when the run opens.
     *
     * @param shared the shared services of the game's scenes
     * @param setup  the game's setup, the person in the slot {@link SmogfrontGames#PERSON_SLOT}
     */
    public LocalRun(@NotNull SmogfrontClient shared, @NotNull GameSetup setup) {
        this.shared = shared;
        this.setup  = setup;

        this.game    = null;
        this.session = null;
        this.pacer   = null;
        this.person  = null;

        this.recording = null;
        this.hashes    = new StateHashLog(LOG_LABEL);

        this.seats    = new ArrayList<>();
        this.messages = new ArrayList<>();

        this.finished = false;
    }

    /**
     * @return the game
     * @throws IllegalStateException if the run is not open
     */
    @Override
    public @NotNull Game getGame() {
        Game current = this.game;

        if (current == null) {
            throw Exceptions.newIllegalStateException("The run is not open.");
        }

        return current;
    }

    /**
     * @return the session of the game
     * @throws IllegalStateException if the run is not open
     */
    @Override
    public @NotNull GameSession getSession() {
        GameSession current = this.session;

        if (current == null) {
            throw Exceptions.newIllegalStateException("The run is not open.");
        }

        return current;
    }

    /**
     * @return the pacer that runs the ticks of the game
     * @throws IllegalStateException if the run is not open
     */
    @Override
    public @NotNull SimulationPacer getPacer() {
        SimulationPacer current = this.pacer;

        if (current == null) {
            throw Exceptions.newIllegalStateException("The run is not open.");
        }

        return current;
    }

    /**
     * @return the player the person at this machine plays, or {@code null} before the run opens
     */
    @Override
    public @Nullable Player getPerson() {
        return this.person;
    }

    /**
     * @return the playing sides of the game in slot order: the person as {@link GameText#SEAT_YOU}, a computer player as {@link GameText#SEAT_OPPONENT}
     */
    @Override
    public @NotNull List<@NotNull Seat> getSeats() {
        return List.copyOf(this.seats);
    }

    /**
     * @return {@code null}: the game is played
     */
    @Override
    public @Nullable ReplayPlayer findReplayPlayer() {
        return null;
    }

    /**
     * @return {@code true}: the person may pause a skirmish
     */
    @Override
    public boolean isPausable() {
        return true;
    }

    /**
     * @return {@code false}: only this machine runs the game
     */
    @Override
    public boolean isShared() {
        return false;
    }

    /**
     * Returns whether the game is over for this machine: it is decided.
     *
     * @return {@code true} if the game is decided, {@code false} otherwise
     */
    @Override
    public boolean isEnded() {
        Game current = this.game;

        return current != null && current.getOutcome().isGameOver();
    }

    /**
     * @return {@code null}: a skirmish does not fail
     */
    @Override
    public @Nullable String findFailure() {
        return null;
    }


    /**
     * Opens the run: creates or takes the game, its session and its pacer, and hands the session to the scene's holder.
     * <p>
     * Creates the game of the setup, its local session with the person as the local player, the recording of the game under the person's
     * name of the options, and the pacer at the game's tick rate. The holder owns the session.
     *
     * @param client the client's shared services
     * @param holder the holder of the scene's session, which measures it
     * @throws IOException if the game cannot be created
     */
    @Override
    public void open(@NotNull SceneClient client, @NotNull ShownSession holder) throws IOException {
        Game created = this.shared.getGames().createGame(this.setup);
        Player localPerson = created.getPlayer(SmogfrontGames.PERSON_SLOT);
        SimulationPacer startedPacer = new SimulationPacer(created.getClock().getTickRate());
        GameSession started = SessionFactory.createLocal(client.getWork(), created, this.shared.getContent().getCommands().getRegistry(),
                                                         localPerson);
        GameFileFormat<?> format = client.getRun().getReplays().findWritingFormat();

        startedPacer.setGameClock(created.getClock());
        holder.open(started, startedPacer);

        if (format != null) {
            GameFileStart start = new GameFileStart.Builder(created).addMember(this.shared.getOptions().getPlayerName(), localPerson).build();
            GameRecording startedRecording = format.createRecording(start, RoomSession.CHECKPOINT_INTERVAL);

            started.getSimulation().setRecorder(startedRecording);

            this.recording = startedRecording;
        }

        started.getSimulation().addTickListener(this.hashes);

        this.game    = created;
        this.session = started;
        this.pacer   = startedPacer;
        this.person  = localPerson;

        GameTexts texts = this.shared.getTexts();

        this.seats.clear();
        this.seats.addAll(Seat.listOf(created, texts, slotIndex -> texts.get(slotIndex == SmogfrontGames.PERSON_SLOT ? GameText.SEAT_YOU
                                                                                                                     : GameText.SEAT_OPPONENT)));
    }

    /**
     * Gives the game's screen what only the run knows, such as the names of the other machines.
     * <p>
     * A skirmish adds nothing.
     *
     * @param screen the game's screen
     */
    @Override
    public void equip(@NotNull GameScreen screen) {
    }

    /**
     * Runs the ticks of the game that an elapsed time allows, none once the game is decided.
     *
     * @param elapsed the time since the last update in milliseconds
     */
    @Override
    public void update(long elapsed) {
        Game current = this.getGame();
        GameSession running = this.getSession();

        this.getPacer().update(elapsed, () -> !current.getOutcome().isGameOver() && running.runTick());
    }

    /**
     * Sends a chat line of the person at this machine to everybody in the game.
     * <p>
     * The line shows as a message of the person on this machine.
     *
     * @param text the line
     */
    @Override
    public void sendChat(@NotNull String text) {
        this.messages.add(new RunMessage(this.shared.getTexts().get(GameText.SEAT_YOU), this.person, text));
    }

    /**
     * Takes the chat lines and notices that came since the last call, the person's own lines included, oldest first.
     *
     * @return the lines
     */
    @Override
    public @NotNull List<@NotNull RunMessage> takeMessages() {
        List<RunMessage> taken = List.copyOf(this.messages);

        this.messages.clear();

        return taken;
    }

    /**
     * Makes the person at this machine give up a game that is not decided: the person's side is defeated on every machine. A run without a
     * person or without other machines does nothing.
     * <p>
     * A skirmish is left without a decision.
     */
    @Override
    public void leave() {
    }

    /**
     * Ends the run for this machine: saves the replay of a recorded game and writes the game's last state hash to the log. Calling it again
     * does nothing.
     */
    @Override
    public void finish() {
        Game current = this.game;
        GameRecording recorded = this.recording;

        if (this.finished || current == null) {
            return;
        }

        this.finished = true;

        this.hashes.logEnd(current);

        if (recorded != null) {
            new AutomaticReplay(this.shared.getClient().getRun().getReplays(), recorded::write).storeAtEnd();
        }
    }

    /**
     * Closes the run: finishes it ({@link #finish}), leaves a game other machines run and closes the game's session if the run owns it.
     * <p>
     * The session of a skirmish belongs to the holder of the scene's session, which closes it; the run closes the skirmish's game.
     */
    @Override
    public void close() {
        GameSession current = this.session;
        Game played = this.game;

        this.finish();

        if (current != null) {
            current.getSimulation().removeTickListener(this.hashes);
        }

        if (played != null) {
            played.close();
        }
    }
}
