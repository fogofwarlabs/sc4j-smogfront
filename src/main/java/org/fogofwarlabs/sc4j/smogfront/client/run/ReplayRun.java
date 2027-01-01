package org.fogofwarlabs.sc4j.smogfront.client.run;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.app.scene.ShownSession;
import org.fogofwarlabs.sc4j.engine.client.game.GameScreen;
import org.fogofwarlabs.sc4j.engine.file.GameFileEntry;
import org.fogofwarlabs.sc4j.engine.file.GamePlayback;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.session.GameSession;
import org.fogofwarlabs.sc4j.engine.session.ReplayPlayer;
import org.fogofwarlabs.sc4j.engine.session.SessionFactory;
import org.fogofwarlabs.sc4j.engine.session.SimulationPacer;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the playback of a replay of the run's replay folder: the game of the replay's setup, played forward from its first tick by the
 * engine's replay player at the speeds {@link #SPEEDS}, in a replay session without a person. The sides have the names the replay holds.
 * The playback ends at the last recorded tick, where the game's state hash is written to the log.
 */
public final class ReplayRun implements GameRun {
    /**
     * The speeds of the playback, as multiples of the game's speed.
     */
    public static final @NotNull List<@NotNull Integer> SPEEDS = List.of(1, 2, 4, 8);

    private static final @NotNull String LOG_LABEL = "REPLAY";

    private final @NotNull SmogfrontClient shared;
    private final @NotNull GameFileEntry entry;

    private @Nullable ReplayPlayer player;
    private @Nullable GameSession session;

    private final @NotNull StateHashLog hashes;

    private final @NotNull List<@NotNull Seat> seats;

    private boolean finished;

    /**
     * Creates a {@link ReplayRun} instance; the replay is read when the run opens.
     *
     * @param shared the shared services of the game's scenes
     * @param entry  the replay, an entry of the replay list
     */
    public ReplayRun(@NotNull SmogfrontClient shared, @NotNull GameFileEntry entry) {
        this.shared = shared;
        this.entry  = entry;

        this.player  = null;
        this.session = null;

        this.hashes = new StateHashLog(LOG_LABEL);

        this.seats = new ArrayList<>();

        this.finished = false;
    }

    private @NotNull ReplayPlayer requirePlayer() {
        ReplayPlayer playing = this.player;

        if (playing == null) {
            throw Exceptions.newIllegalStateException("The run is not open.");
        }

        return playing;
    }

    /**
     * @return the game
     * @throws IllegalStateException if the run is not open
     */
    @Override
    public @NotNull Game getGame() {
        return this.requirePlayer().getSimulation().getGame();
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
        return this.requirePlayer().getPacer();
    }

    /**
     * @return {@code null}: nobody plays a replay
     */
    @Override
    public @Nullable Player getPerson() {
        return null;
    }

    /**
     * @return the playing sides of the game in slot order, a person under the name the replay holds
     */
    @Override
    public @NotNull List<@NotNull Seat> getSeats() {
        return List.copyOf(this.seats);
    }

    /**
     * @return the replay player of the playback, or {@code null} before the run opens
     */
    @Override
    public @Nullable ReplayPlayer findReplayPlayer() {
        return this.player;
    }

    /**
     * @return {@code false}: the playback is paused by its own controls
     */
    @Override
    public boolean isPausable() {
        return false;
    }

    /**
     * @return {@code false}: only this machine plays the replay
     */
    @Override
    public boolean isShared() {
        return false;
    }

    /**
     * Returns whether the game is over for this machine: the playback reached its end.
     *
     * @return {@code true} if the playback reached the last recorded tick, {@code false} otherwise
     */
    @Override
    public boolean isEnded() {
        ReplayPlayer playing = this.player;

        return playing != null && playing.isFinished();
    }

    /**
     * @return {@code null}: a playback does not fail
     */
    @Override
    public @Nullable String findFailure() {
        return null;
    }


    /**
     * Opens the run: creates or takes the game, its session and its pacer, and hands the session to the scene's holder.
     * <p>
     * Reads the replay, creates its game and the replay player that plays it forward, and the replay session, which the holder owns.
     *
     * @param client the client's shared services
     * @param holder the holder of the scene's session, which measures it
     * @throws IOException if the replay cannot be read or the game has no such map
     */
    @Override
    public void open(@NotNull SceneClient client, @NotNull ShownSession holder) throws IOException {
        GamePlayback playback = client.getRun().getReplays().readPlayback(this.entry.getFile());
        ReplayPlayer playing;

        try {
            playing = playback.createPlayer(this.shared.getGames()::createGame, ReplayPlayer.FORWARD_ONLY);
        } catch (IllegalArgumentException exception) {
            throw Exceptions.newIOException(exception, "The replay {0} is of a map the game does not have.", this.entry.getFile().getName());
        }

        Game created = playing.getSimulation().getGame();
        GameSession started = SessionFactory.createReplay(client.getWork(), playing, this.shared.getContent().getCommands().getRegistry());

        playing.getPacer().setGameClock(created.getClock());
        playing.getPacer().setSpeedSteps(SPEEDS);
        playing.getSimulation().addTickListener(this.hashes);

        this.player  = playing;
        this.session = started;

        holder.open(started, playing.getPacer());

        this.seats.clear();
        this.seats.addAll(Seat.listOf(created, this.shared.getTexts(), this.entry.getSummary()::findMemberName));
    }

    /**
     * Gives the game's screen what only the run knows, such as the names of the other machines.
     * <p>
     * A playback adds nothing.
     *
     * @param screen the game's screen
     */
    @Override
    public void equip(@NotNull GameScreen screen) {
    }

    /**
     * Runs the ticks of the game that an elapsed time allows, none once the game is decided.
     * <p>
     * Plays the recorded ticks at the speed of the playback until the last one, where the run finishes.
     *
     * @param elapsed the time since the last update in milliseconds
     */
    @Override
    public void update(long elapsed) {
        ReplayPlayer playing = this.requirePlayer();

        playing.update(elapsed);

        if (playing.isFinished()) {
            this.finish();
        }
    }

    /**
     * Sends a chat line of the person at this machine to everybody in the game.
     * <p>
     * A playback has no chat; the line is dropped.
     *
     * @param text the line
     */
    @Override
    public void sendChat(@NotNull String text) {
    }

    /**
     * Takes the chat lines and notices that came since the last call, the person's own lines included, oldest first.
     *
     * @return no line: a playback has no chat
     */
    @Override
    public @NotNull List<@NotNull RunMessage> takeMessages() {
        return List.of();
    }

    /**
     * Makes the person at this machine give up a game that is not decided: the person's side is defeated on every machine. A run without a
     * person or without other machines does nothing.
     */
    @Override
    public void leave() {
    }

    /**
     * Ends the run for this machine: saves the replay of a recorded game and writes the game's last state hash to the log. Calling it again
     * does nothing.
     * <p>
     * A playback saves nothing; it writes the state hash and the number of recorded state hashes the playback did not match.
     */
    @Override
    public void finish() {
        ReplayPlayer playing = this.player;

        if (this.finished || playing == null) {
            return;
        }

        this.finished = true;

        this.hashes.logEnd(playing.getSimulation().getGame(), playing.getMismatchCount());
    }

    /**
     * Closes the run: finishes it ({@link #finish}), leaves a game other machines run and closes the game's session if the run owns it.
     * <p>
     * Closes the replay player; the replay session belongs to the holder of the scene's session, which closes it first.
     */
    @Override
    public void close() {
        ReplayPlayer playing = this.player;

        this.player = null;

        if (playing != null) {
            playing.getSimulation().removeTickListener(this.hashes);
            playing.close();
        }
    }
}
