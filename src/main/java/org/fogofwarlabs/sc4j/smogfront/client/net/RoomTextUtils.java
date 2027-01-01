package org.fogofwarlabs.sc4j.smogfront.client.net;

import org.fogofwarlabs.sc4j.engine.net.lobby.LobbyFailure;
import org.fogofwarlabs.sc4j.net.discovery.FoundRoom;
import org.fogofwarlabs.sc4j.net.discovery.JoinRefusal;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Gives the plain lines the multiplayer screens show for the state of a found room and for a room that cannot be joined or was lost.
 */
public final class RoomTextUtils {
    /**
     * Describes the state of a found room in the room list.
     *
     * @param texts the game's texts
     * @param room  the room
     * @return the state: open, open with a password, full, in game or of another version
     */
    public static @NotNull String describeState(@NotNull GameTexts texts, @NotNull FoundRoom<?> room) {
        if (room.findJoinRefusal() != null) {
            return texts.get(GameText.ROOM_OTHER_VERSION);
        }

        if (room.getDescription().isStarted()) {
            return texts.get(GameText.ROOM_IN_GAME);
        }

        if (!room.getDescription().isOpen()) {
            return texts.get(GameText.ROOM_FULL);
        }

        return texts.get(room.isPrivate() ? GameText.ROOM_PRIVATE : GameText.ROOM_OPEN);
    }

    /**
     * Describes why this machine cannot join a found room.
     *
     * @param texts the game's texts
     * @param room  the room, which is not joinable
     * @return the line
     */
    public static @NotNull String describeRefusal(@NotNull GameTexts texts, @NotNull FoundRoom<?> room) {
        JoinRefusal refusal = room.findJoinRefusal();

        if (refusal != null) {
            return texts.get(describe(refusal));
        }

        return texts.get(room.getDescription().isStarted() ? GameText.ROOM_GAME_STARTED : GameText.ROOM_IS_FULL);
    }

    /**
     * Describes why a room ended for this machine before its game started.
     *
     * @param texts   the game's texts
     * @param failure the failure of the room's lobby, or {@code null} if the lobby names none
     * @return the line
     */
    public static @NotNull String describe(@NotNull GameTexts texts, @Nullable LobbyFailure failure) {
        JoinRefusal refusal = failure == null ? null : failure.findRefusal();

        if (failure == null) {
            return texts.get(GameText.ROOM_CLOSED);
        }

        return texts.get(switch (failure.getKind()) {
            case REFUSED -> refusal != null ? describe(refusal) : GameText.ROOM_CLOSED;
            case HOST_UNREACHABLE -> GameText.ROOM_CLOSED;
            case CONNECTION_LOST -> GameText.ROOM_HOST_LEFT;
            case KICKED -> GameText.ROOM_REMOVED;
            case MEMBER_UNREACHABLE -> GameText.ROOM_MEMBER_UNREACHABLE;
        });
    }

    private static @NotNull GameText describe(@NotNull JoinRefusal refusal) {
        return switch (refusal) {
            case ROOM_FULL -> GameText.ROOM_IS_FULL;
            case GAME_STARTED -> GameText.ROOM_GAME_STARTED;
            case ENGINE_VERSION, MOD_VERSION, PROTOCOL_VERSION -> GameText.ROOM_VERSION_MISMATCH;
            case MOD_CONTENT, IDENTITY_DATA -> GameText.ROOM_CONTENT_MISMATCH;
            case MOD_ID -> GameText.ROOM_OTHER_GAME;
            case WRONG_PASSWORD -> GameText.ROOM_WRONG_PASSWORD;
        };
    }

    private RoomTextUtils() {
    }
}
