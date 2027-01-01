package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.base.file.LocalFolder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Keeps a copy of the edited map with its unsaved changes in a folder of its own, so that the changes can be restored after the game ended
 * without saving them. The copy never takes the place of the map's file: it is a map file and a note of the map's own file beside it.
 */
public final class RecoveryCopy {
    private static final @NotNull String MAP_FILE = "recovery.json";
    private static final @NotNull String SOURCE_FILE = "recovery-source.txt";

    private final @NotNull LocalFile mapFile;
    private final @NotNull LocalFile sourceFile;

    /**
     * Creates a {@link RecoveryCopy} instance of a folder.
     *
     * @param folder the folder of the copy
     */
    public RecoveryCopy(@NotNull LocalFolder folder) {
        this.mapFile    = folder.getFile(MAP_FILE);
        this.sourceFile = folder.getFile(SOURCE_FILE);
    }


    /**
     * @return {@code true} if a copy is kept, {@code false} otherwise
     */
    public boolean exists() {
        return this.mapFile.exists();
    }

    /**
     * @return the location of the copy, for messages about it
     */
    public @NotNull String getLocation() {
        return this.mapFile.getName();
    }


    /**
     * Writes the copy: the bytes are written to a temporary file first, which then replaces the copy.
     *
     * @param contents the map file of the edited map
     * @param source   the map's own file, or {@code null} for a map without one
     * @throws IOException if the copy cannot be written
     */
    public void write(byte @NotNull [] contents, @Nullable LocalFile source) throws IOException {
        this.mapFile.write(contents);
        this.sourceFile.writeText(source != null ? source.getLocation() : "");
    }

    /**
     * @return the map file of the copy
     * @throws IOException if the copy cannot be read
     */
    public byte @NotNull [] read() throws IOException {
        return this.mapFile.readAllBytes();
    }

    /**
     * Reads the note of the map's own file. A file outside the folder of the maps is not used, as a noted path gives no permission to it.
     *
     * @param maps the folder of the person's maps
     * @return the map's own file, or {@code null} for a map without one, for a file outside the folder or if the note cannot be read
     */
    public @Nullable LocalFile readSource(@NotNull LocalFolder maps) {
        try {
            String text = this.sourceFile.exists() ? this.sourceFile.readText().strip() : "";

            return text.isEmpty() ? null : maps.getFile(text);
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    /**
     * Removes the copy if one is kept.
     *
     * @throws IOException if the copy cannot be removed
     */
    public void delete() throws IOException {
        this.mapFile.delete();
        this.sourceFile.delete();
    }
}
