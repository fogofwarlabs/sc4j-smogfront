package org.fogofwarlabs.sc4j.smogfront.client.run;

import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.app.scene.ShownSession;
import org.fogofwarlabs.sc4j.engine.client.game.GameScreen;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.session.GameSession;
import org.fogofwarlabs.sc4j.engine.session.ReplayPlayer;
import org.fogofwarlabs.sc4j.engine.session.SimulationPacer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Runs the game a game scene shows: a skirmish of this machine ({@link LocalRun}), the game of a room on a network ({@link NetworkRun}) or
 * the playback of a replay ({@link ReplayRun}). The run creates the game and its session, runs its ticks, names its sides, carries its chat
 * and saves its replay; the scene shows the game the same way for each.
 * <p>
 * A run is opened once ({@link #open}) and used from the thread of the client.
 */
public interface GameRun extends AutoCloseable {
    /**
     * Opens the run: creates or takes the game, its session and its pacer, and hands the session to the scene's holder.
     *
     * @param client the client's shared services
     * @param holder the holder of the scene's session, which measures it
     * @throws IOException if the game cannot be created
     */
    void open(@NotNull SceneClient client, @NotNull ShownSession holder) throws IOException;

    /**
     * @return the game
     * @throws IllegalStateException if the run is not open
     */
    @NotNull Game getGame();

    /**
     * @return the session of the game
     * @throws IllegalStateException if the run is not open
     */
    @NotNull GameSession getSession();

    /**
     * @return the pacer that runs the ticks of the game
     * @throws IllegalStateException if the run is not open
     */
    @NotNull SimulationPacer getPacer();

    /**
     * @return the player the person at this machine plays, or {@code null} for an observer and a replay
     */
    @Nullable Player getPerson();

    /**
     * @return the playing sides of the game in slot order
     */
    @NotNull List<@NotNull Seat> getSeats();

    /**
     * @return the replay player of a playback, or {@code null} for a game that is played
     */
    @Nullable ReplayPlayer findReplayPlayer();

    /**
     * @return {@code true} if the person at this machine may pause the game, {@code false} otherwise
     */
    boolean isPausable();

    /**
     * @return {@code true} if other machines run the game too, {@code false} otherwise
     */
    boolean isShared();

    /**
     * Returns whether the game is over for this machine: it is decided, the person's side is decided, the playback reached its end or the
     * run failed.
     *
     * @return {@code true} if the game is over for this machine, {@code false} otherwise
     */
    boolean isEnded();

    /**
     * @return the line that says why the run failed, such as a game that went out of sync, or {@code null} if it did not fail
     */
    @Nullable String findFailure();

    /**
     * Gives the game's screen what only the run knows, such as the names of the other machines.
     *
     * @param screen the game's screen
     */
    void equip(@NotNull GameScreen screen);

    /**
     * Runs the ticks of the game that an elapsed time allows, none once the game is decided.
     *
     * @param elapsed the time since the last update in milliseconds
     */
    void update(long elapsed);

    /**
     * Sends a chat line of the person at this machine to everybody in the game.
     *
     * @param text the line
     */
    void sendChat(@NotNull String text);

    /**
     * Takes the chat lines and notices that came since the last call, the person's own lines included, oldest first.
     *
     * @return the lines
     */
    @NotNull List<@NotNull RunMessage> takeMessages();

    /**
     * Makes the person at this machine give up a game that is not decided: the person's side is defeated on every machine. A run without a
     * person or without other machines does nothing.
     */
    void leave();

    /**
     * Ends the run for this machine: saves the replay of a recorded game and writes the game's last state hash to the log. Calling it again
     * does nothing.
     */
    void finish();

    /**
     * Closes the run: finishes it ({@link #finish}), leaves a game other machines run and closes the game's session if the run owns it.
     */
    @Override
    void close();
}
