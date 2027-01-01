package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Represents a map the editor can open: a file of the person's map folder, shown by the map's name with the file's name beside it, or a map of
 * the game. Its key names it in the list of recent maps.
 */
final class MapChoice {
    private static final @NotNull String FILE_PREFIX = "file:";
    private static final @NotNull String GAME_PREFIX = "game:";

    /**
     * Creates a {@link MapChoice} instance of a file.
     *
     * @param file the file
     * @param name the name of the map in the file
     * @return the created {@link MapChoice} instance
     */
    static @NotNull MapChoice ofFile(@NotNull LocalFile file, @NotNull String name) {
        return new MapChoice(file, null, name, file.getName(), toKey(file));
    }

    /**
     * Creates a {@link MapChoice} instance of a map of the game.
     *
     * @param game the map
     * @return the created {@link MapChoice} instance
     */
    static @NotNull MapChoice ofGame(@NotNull MapReference game) {
        return new MapChoice(null, game, game.getName(), "", toKey(game));
    }

    /**
     * Returns the key of a file in the list of recent maps.
     *
     * @param file the file
     * @return the key
     */
    static @NotNull String toKey(@NotNull LocalFile file) {
        return FILE_PREFIX + file.getLocation();
    }

    /**
     * Returns the key of a map of the game in the list of recent maps.
     *
     * @param game the map
     * @return the key
     */
    static @NotNull String toKey(@NotNull MapReference game) {
        return GAME_PREFIX + game.getName();
    }

    private final @Nullable LocalFile file;
    private final @Nullable MapReference game;
    private final @NotNull String name;
    private final @NotNull String fileName;
    private final @NotNull String key;

    private MapChoice(@Nullable LocalFile file, @Nullable MapReference game, @NotNull String name, @NotNull String fileName, @NotNull String key) {
        this.file     = file;
        this.game     = game;
        this.name     = name;
        this.fileName = fileName;
        this.key      = key;
    }


    /**
     * @return the file, or {@code null} for a map of the game
     */
    @Nullable LocalFile getFile() {
        return this.file;
    }

    /**
     * @return the map of the game, or {@code null} for a file
     */
    @Nullable MapReference getGame() {
        return this.game;
    }

    /**
     * @return the name of the map
     */
    @NotNull String getName() {
        return this.name;
    }

    /**
     * @return the name of the file, empty for a map of the game
     */
    @NotNull String getFileName() {
        return this.fileName;
    }

    /**
     * @return the key in the list of recent maps
     */
    @NotNull String getKey() {
        return this.key;
    }


    /**
     * Tells whether the map's name or file name holds a text, case ignored.
     *
     * @param filter the text in lower case, empty for every map
     * @return {@code true} if the map matches, {@code false} otherwise
     */
    boolean matches(@NotNull String filter) {
        return filter.isEmpty() || this.name.toLowerCase(Locale.ROOT).contains(filter) || this.fileName.toLowerCase(Locale.ROOT).contains(filter);
    }
}
