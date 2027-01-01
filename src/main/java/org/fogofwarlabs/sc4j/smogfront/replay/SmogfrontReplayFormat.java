package org.fogofwarlabs.sc4j.smogfront.replay;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.identity.SessionIdentity;
import org.fogofwarlabs.sc4j.engine.command.CommandType;
import org.fogofwarlabs.sc4j.engine.file.*;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.GameSetupCodec;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.map.MapSource;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.replay.EngineReplayFormat;
import org.fogofwarlabs.sc4j.engine.simulation.StatePart;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.util.*;
import java.util.function.LongSupplier;

/**
 * Describes the replay files of the game: an engine replay ({@link EngineReplayFormat}) behind a header with what the replay list shows of
 * the game without playing it back.
 * <p>
 * A file starts with the magic {@code SFRP}, then holds the time the recording began in milliseconds since the epoch (eight bytes), the
 * name of the map as the menus show it, the number of persons (one byte) and for each person the slot index (one byte) and the name, the
 * length of the engine replay (four bytes) and the engine replay. The texts are in the modified UTF-8 form of {@link DataOutputStream}.
 * The map, the factions and the length of the game come from the engine replay.
 */
public final class SmogfrontReplayFormat implements GameFileFormat<GameFileSummary> {
    /**
     * The file name extension of the format's files, without the dot.
     */
    public static final @NotNull String FILE_EXTENSION = "sfrp";
    /**
     * The name of the format for people.
     */
    public static final @NotNull String NAME = "Smogfront replay";

    private static final byte @NotNull [] MAGIC = {'S', 'F', 'R', 'P'};
    private static final int MAXIMUM_PERSONS = 0xFF;

    /**
     * Holds what a replay file has before its engine replay.
     */
    private static final class Header {
        private final long recordedTime;
        private final @NotNull String mapName;
        private final @NotNull Map<@NotNull Integer, @NotNull String> names;

        private final byte @NotNull [] replay;

        private Header(long recordedTime, @NotNull String mapName, @NotNull Map<@NotNull Integer, @NotNull String> names, byte @NotNull [] replay) {
            this.recordedTime = recordedTime;
            this.mapName      = mapName;
            this.names        = names;

            this.replay = replay;
        }
    }

    /**
     * Records one game: the engine recording of the game, written behind the header of its start.
     */
    private static final class Recording implements GameRecording {
        private final @NotNull GameRecording recording;

        private final long recordedTime;
        private final @NotNull String mapName;
        private final @NotNull Map<@NotNull Integer, @NotNull String> names;

        private Recording(@NotNull GameRecording recording,
                          long recordedTime, @NotNull String mapName, @NotNull Map<@NotNull Integer, @NotNull String> names) {
            this.recording = recording;

            this.recordedTime = recordedTime;
            this.mapName      = mapName;
            this.names        = names;
        }

        /**
         * Saves the current values, between two ticks.
         *
         * @return the saved values of the engine's recording
         */
        @Override
        public StatePart.@NotNull SavedValues saveValues() {
            return this.recording.saveValues();
        }

        /**
         * Submits one command of a player.
         *
         * @param <C>     the command class
         * @param player  the issuing player
         * @param type    the command type
         * @param command the command
         */
        @Override
        public <C> void submit(@NotNull Player player, @NotNull CommandType<C> type, @NotNull C command) {
            this.recording.submit(player, type, command);
        }

        /**
         * Called once per recorded tick, before the tick's commands.
         *
         * @param tick     the tick
         * @param tickHash supplies the shared state hash before the tick's commands
         */
        @Override
        public void recordTick(int tick, @NotNull LongSupplier tickHash) {
            this.recording.recordTick(tick, tickHash);
        }

        /**
         * Tests whether the recorder reads the state hash of a tick when the tick is recorded ({@link #recordTick}).
         *
         * @param tick the tick
         * @return {@code true} if the recorder may read the state hash of the tick, {@code false} otherwise
         */
        @Override
        public boolean isHashTick(int tick) {
            return this.recording.isHashTick(tick);
        }

        /**
         * Called for each command of the game's session that the game does not run, such as a chat line or an observer's departure.
         *
         * @param <C>     the command class
         * @param tick    the tick that ran next when the session took the command
         * @param player  the player of the participant the command comes from, or {@code null} for an observer or the session itself
         * @param type    the command type, whose codec encodes the command
         * @param command the command
         */
        @Override
        public <C> void recordSessionCommand(int tick, @Nullable Player player, @NotNull CommandType<C> type, @NotNull C command) {
            this.recording.recordSessionCommand(tick, player, type, command);
        }

        /**
         * Writes the file of the game recorded so far.
         *
         * @return the file contents in the format that created the recording
         */
        @Override
        public byte @NotNull [] write() {
            byte[] replay = this.recording.write();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(replay.length + MAGIC.length);

            try (DataOutputStream output = new DataOutputStream(bytes)) {
                output.write(MAGIC);
                output.writeLong(this.recordedTime);
                output.writeUTF(this.mapName);
                output.writeByte(this.names.size());

                for (Map.Entry<Integer, String> name : this.names.entrySet()) {
                    output.writeByte(name.getKey());
                    output.writeUTF(name.getValue());
                }

                output.writeInt(replay.length);
                output.write(replay);
            } catch (IOException exception) {
                throw Exceptions.newUncheckedIOException(exception);
            }

            return bytes.toByteArray();
        }
    }

    /**
     * Creates the replay format of a run: the game's header before the engine replays of the game's commands and setups.
     *
     * @param identity the identity of the running mod; a replay of another identity is refused
     * @param content  the game's content, which holds the command types and the factions of the game's setups
     * @param maps     the game's maps, which name the map of a recorded game
     * @return the created {@link SmogfrontReplayFormat} instance
     */
    public static @NotNull SmogfrontReplayFormat create(@NotNull SessionIdentity identity, @NotNull SmogfrontContent content,
                                                        @NotNull MapSource maps) {
        GameSetupCodec codec = new GameSetupCodec(List.of(content.getSeren(), content.getFaber(), content.getCaligo()), SmogfrontGames.SETUP_OPTIONS);

        return new SmogfrontReplayFormat(new EngineReplayFormat(identity, content.getCommands().getRegistry(), codec), maps);
    }

    private static @NotNull Header readHeader(byte @NotNull [] contents) throws IOException {
        if (contents.length < MAGIC.length || !Arrays.equals(contents, 0, MAGIC.length, MAGIC, 0, MAGIC.length)) {
            throw Exceptions.newIOException("The file is no {0}.", NAME);
        }

        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(contents, MAGIC.length, contents.length - MAGIC.length))) {
            long recordedTime = input.readLong();
            String mapName = input.readUTF();
            int personCount = input.readUnsignedByte();
            Map<Integer, String> names = new LinkedHashMap<>();

            for (int index = 0; index < personCount; index++) {
                int slotIndex = input.readUnsignedByte();

                names.put(slotIndex, input.readUTF());
            }

            int length = input.readInt();

            if (length < 0 || length != input.available()) {
                throw Exceptions.newIOException("The replay holds {0} bytes of the game where its header names {1}.", input.available(), length);
            }

            return new Header(recordedTime, mapName, names, input.readAllBytes());
        }
    }


    private final @NotNull EngineReplayFormat engine;
    private final @NotNull MapSource maps;

    /**
     * Creates a {@link SmogfrontReplayFormat} instance.
     *
     * @param engine the engine replay format of the run, which records and plays the games
     * @param maps   the game's maps, which name the map of a recorded game
     */
    public SmogfrontReplayFormat(@NotNull EngineReplayFormat engine, @NotNull MapSource maps) {
        this.engine = engine;
        this.maps   = maps;
    }

    /**
     * @return the name of the format for people, {@value #NAME}
     */
    @Override
    public @NotNull String getName() {
        return NAME;
    }

    /**
     * @return the file name extension of the format's files, without the dot, {@value #FILE_EXTENSION}
     */
    @Override
    public @NotNull String getFileExtension() {
        return FILE_EXTENSION;
    }


    /**
     * Tests whether file contents start like a file of this format; the contents may still be damaged.
     * <p>
     * The file starts with the magic {@code SFRP}.
     *
     * @param contents the file contents
     * @return {@code true} if the contents start like a file of this format, {@code false} otherwise
     */
    @Override
    public boolean matches(byte @NotNull [] contents) {
        return contents.length >= MAGIC.length && Arrays.equals(contents, 0, MAGIC.length, MAGIC, 0, MAGIC.length);
    }

    /**
     * Reads the summary of a file: its map, its tick and its players.
     * <p>
     * The summary also holds the names of the persons and the time the recording began.
     *
     * @param contents the file contents
     * @return the created summary
     * @throws IOException if the contents are no readable file of this format for the running mod
     */
    @Override
    public @NotNull GameFileSummary readSummary(byte @NotNull [] contents) throws IOException {
        Header header = readHeader(contents);
        GameFileSummary summary = this.engine.readSummary(header.replay);

        List<GameFileSummary.Member> members = new ArrayList<>();

        for (PlayerSlot slot : summary.getPlayers()) {
            String name = header.names.get(slot.getSlotIndex());

            if (name != null) {
                members.add(new GameFileSummary.Member(name, slot));
            }
        }

        return new GameFileSummary(header.mapName, summary.getTick(), summary.getPlayers(), members, header.recordedTime);
    }

    /**
     * Creates the recording of a game from its current tick on. The caller sets it as the recorder of the game's simulation before the next
     * tick. The start holds what the file needs beside the ticks: the game, the session members, the session rules and the game's own start data.
     * <p>
     * The header of the file takes the names of the start's members who play and the current time of this machine.
     *
     * @param start              the start of the game, between ticks
     * @param checkpointInterval the ticks between two state hash checkpoints, {@code 0} for none
     * @return the created recording
     * @throws IllegalArgumentException if the interval is negative, or more persons play than the header holds
     */
    @Override
    public @NotNull GameRecording createRecording(@NotNull GameFileStart start, int checkpointInterval) {
        Game game = start.getGame();
        Map<Integer, String> names = new LinkedHashMap<>();

        for (GameFileStart.Member member : start.getMembers()) {
            Player player = member.findPlayer();
            PlayerSlot slot = player == null ? null : game.findSlot(player);

            if (slot != null) {
                names.put(slot.getSlotIndex(), member.getName());
            }
        }

        if (names.size() > MAXIMUM_PERSONS) {
            throw Exceptions.newIllegalArgumentException("Too many persons for a replay: {0}", names.size());
        }

        return new Recording(this.engine.createRecording(start, checkpointInterval), System.currentTimeMillis(),
                             this.maps.require(game.getSetup()).getName(), names);
    }

    /**
     * Reads a replay for playback.
     * <p>
     * The playback is the one of the engine replay behind the header.
     *
     * @param contents the file contents
     * @return the created playback
     * @throws IOException if the contents are no readable replay of this format for the running mod
     */
    @Override
    public @NotNull GamePlayback readPlayback(byte @NotNull [] contents) throws IOException {
        return this.engine.readPlayback(readHeader(contents).replay);
    }
}
