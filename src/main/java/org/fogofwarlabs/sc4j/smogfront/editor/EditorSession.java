package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.base.file.LocalFolder;
import org.fogofwarlabs.sc4j.engine.map.PreplacedUnit;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.graphics.TilesetLegend;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.editor.item.*;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.CustomMapEdits;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.TriggerReferences;
import org.fogofwarlabs.sc4j.smogfront.map.MapDecal;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.*;
import java.util.function.UnaryOperator;

/**
 * Holds what the map editor works on: the edited map with its tiling and the file it saves to, the history of its changes, the selection, the
 * clipboard, the person's choices ({@link EditorOptions}) and the last message. Every change of the map goes through the session, which records
 * it in the history with the selection before and after it, and tells its listeners what changed. The session needs no screen.
 */
public final class EditorSession {
    private static final @NotNull String MAP_FILE_EXTENSION = ".json";
    private static final @NotNull String MAP_FILE_PREFIX = "map-";
    private static final @NotNull String DEFAULT_MAP_FILE = "map";

    private static final float LOCATION_EDGE = 6;
    private static final float LOCATION_LABEL_HEIGHT = 18;
    private static final float LOCATION_LABEL_WIDTH = 90;
    private static final float SMALLEST_DECAL = 20;

    /**
     * Names what changed in a session.
     */
    public enum Change {
        /**
         * Another map is edited.
         */
        MAP,
        /**
         * The edited map changed.
         */
        CONTENT,
        /**
         * The selection changed.
         */
        SELECTION,
        /**
         * A choice of the person changed.
         */
        OPTIONS,
        /**
         * The message changed.
         */
        MESSAGE
    }

    /**
     * Takes the changes of a session.
     */
    @FunctionalInterface
    public interface Listener {
        /**
         * Takes a change.
         *
         * @param change what changed
         */
        void sessionChanged(@NotNull Change change);
    }

    /**
     * Records a change of the map with the selection before and after it, so that taking it back selects again what was selected.
     */
    private final class SessionEdit implements MapEdit {
        private final @NotNull MapEdit edit;

        private final @NotNull List<@NotNull MapItem> before;
        private final @NotNull List<@NotNull MapItem> after;

        private SessionEdit(@NotNull MapEdit edit, @NotNull List<@NotNull MapItem> before, @NotNull List<@NotNull MapItem> after) {
            this.edit = edit;

            this.before = before;
            this.after  = after;
        }

        /**
         * Takes the change back: the map returns to its state before the change.
         *
         * @param map the edited map, in its state after the change
         */
        @Override
        public void undo(@NotNull EditorMap map) {
            this.edit.undo(map);
            EditorSession.this.selection.set(this.before);
        }

        /**
         * Makes the change again: the map returns to its state after the change.
         *
         * @param map the edited map, in its state before the change
         */
        @Override
        public void redo(@NotNull EditorMap map) {
            this.edit.redo(map);
            EditorSession.this.selection.set(this.after);
        }
    }

    /**
     * Creates an {@link EditorMap} instance of a new map for melee games with its tiles laid.
     *
     * @param content     the game's content
     * @param codec       the codec of the editor's maps
     * @param name        the name of the map
     * @param tilesetName the name of the tileset
     * @param size        the cells along each side
     * @param playerCount the number of players
     * @return the created {@link EditorMap} instance
     * @throws IllegalStateException if the map or the legend of the tileset cannot be made
     */
    public static @NotNull EditorMap createBlank(@NotNull SmogfrontContent content, @NotNull EditorMapCodec codec,
                                                 @NotNull String name, @NotNull String tilesetName, int size, int playerCount) {
        try {
            EditorMap created = BlankMapUtils.create(codec, name, tilesetName, size, playerCount);

            createTiling(content, created).layTiles(created);

            return created;
        } catch (IOException exception) {
            throw Exceptions.newIllegalStateException(exception, "{0}", exception.getMessage());
        }
    }

    private static @NotNull GroundTiling createTiling(@NotNull SmogfrontContent content, @NotNull EditorMap edited) {
        try {
            TilesetLegend legend = content.getPack().load(ResourceTypes.TILESET_LEGEND, ResourceKey.of(edited.getTilesetName()));

            return new GroundTiling(legend, BlankMapUtils.SUNKEN_GROUND, edited.getTileGrid());
        } catch (IOException exception) {
            throw Exceptions.newIllegalStateException(exception, "{0}", exception.getMessage());
        }
    }

    /**
     * Finds a free file name in a folder for a name: the name in lowercase with dashes, numbered from 2.
     *
     * @param folder the folder
     * @param name   the name
     * @return the file
     * @throws IOException if the folder cannot be read
     */
    public static @NotNull LocalFile findFreeFile(@NotNull LocalFolder folder, @NotNull String name) throws IOException {
        String stem = name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-").replaceAll("^-+|-+$", "");

        return folder.getFreeFile(getMapFile(folder, stem).getName());
    }

    /**
     * Returns the file name of a typed name in a folder, with the extension of map files.
     *
     * @param folder the folder
     * @param name   the typed name
     * @return the file
     */
    public static @NotNull LocalFile toFile(@NotNull LocalFolder folder, @NotNull String name) {
        String stripped = name.strip();
        String stem = stripped.toLowerCase(Locale.ROOT).endsWith(MAP_FILE_EXTENSION)
                      ? stripped.substring(0, stripped.length() - MAP_FILE_EXTENSION.length())
                      : stripped;
        String safe = stem.replaceAll("[\\\\/:*?\"<>|]+", "-");

        return getMapFile(folder, safe);
    }

    /**
     * Returns the map file of a name in a folder. A name no file may have, such as {@code con}, gets the prefix {@value #MAP_FILE_PREFIX}.
     */
    private static @NotNull LocalFile getMapFile(@NotNull LocalFolder folder, @NotNull String stem) {
        String fileName = (stem.isEmpty() ? DEFAULT_MAP_FILE : stem) + MAP_FILE_EXTENSION;

        try {
            return folder.getFile(fileName);
        } catch (IllegalArgumentException exception) {
            return folder.getFile(MAP_FILE_PREFIX + fileName);
        }
    }

    private final @NotNull SmogfrontContent content;
    private final @NotNull EditorMapCodec codec;
    private final @NotNull ItemSizes sizes;

    private final @NotNull EditorOptions options;
    private final @NotNull List<@NotNull Listener> listeners;
    private @NotNull EditorTexts texts;
    private @NotNull String message;

    private @NotNull EditorMap map;
    private @NotNull EditHistory history;
    private @NotNull GroundTiling tiling;
    private @Nullable LocalFile file;
    private int revision;

    private final @NotNull Selection selection;

    private final @NotNull List<@NotNull MapItem> clipboard;
    private float clipboardX;
    private float clipboardY;

    private @Nullable MapStateEdit longChange;
    private @NotNull List<@NotNull MapItem> longChangeSelection;

    /**
     * Creates an {@link EditorSession} instance of a map that has no file yet.
     *
     * @param content the game's content
     * @param codec   the codec of the editor's maps
     * @param texts   the editor's texts
     * @param map     the map
     */
    public EditorSession(@NotNull SmogfrontContent content, @NotNull EditorMapCodec codec, @NotNull EditorTexts texts, @NotNull EditorMap map) {
        this.content = content;
        this.codec   = codec;
        this.sizes   = new ItemSizes(content);

        this.options   = new EditorOptions(() -> this.fire(Change.OPTIONS));
        this.listeners = new ArrayList<>();
        this.texts     = texts;
        this.message   = "";

        this.map      = map;
        this.history  = new EditHistory();
        this.tiling   = createTiling(content, map);
        this.file     = null;
        this.revision = 0;

        this.selection = new Selection();

        this.clipboard  = new ArrayList<>();
        this.clipboardX = 0;
        this.clipboardY = 0;

        this.longChange          = null;
        this.longChangeSelection = List.of();
    }


    /**
     * @return the game's content
     */
    public @NotNull SmogfrontContent getContent() {
        return this.content;
    }

    /**
     * @return the codec of the editor's maps
     */
    public @NotNull EditorMapCodec getCodec() {
        return this.codec;
    }

    /**
     * @return the sizes of what stands on the map
     */
    public @NotNull ItemSizes getSizes() {
        return this.sizes;
    }

    /**
     * @return the editor's texts
     */
    public @NotNull EditorTexts getTexts() {
        return this.texts;
    }

    /**
     * Sets the editor's texts, after the language changed.
     *
     * @param texts the texts
     */
    public void setTexts(@NotNull EditorTexts texts) {
        this.texts = texts;
    }

    /**
     * @return the person's choices
     */
    public @NotNull EditorOptions getOptions() {
        return this.options;
    }

    /**
     * @return the selection; change it through the session's methods
     */
    public @NotNull Selection getSelection() {
        return this.selection;
    }

    /**
     * @return the edited map
     */
    public @NotNull EditorMap getMap() {
        return this.map;
    }

    /**
     * @return the history of the map's changes
     */
    public @NotNull EditHistory getHistory() {
        return this.history;
    }

    /**
     * @return the tiling that lays the tiles of painted ground
     */
    public @NotNull GroundTiling getTiling() {
        return this.tiling;
    }

    /**
     * @return the file the map saves to, or {@code null} for a map without one
     */
    public @Nullable LocalFile getFile() {
        return this.file;
    }

    /**
     * @return {@code true} if the map has changes that are not saved, {@code false} otherwise
     */
    public boolean isChanged() {
        return this.history.isChanged();
    }

    /**
     * @return {@code true} if the clipboard holds items, {@code false} otherwise
     */
    public boolean canPaste() {
        return !this.clipboard.isEmpty();
    }

    /**
     * @return {@code true} if the map's history has a change to take back, {@code false} otherwise
     */
    public boolean canUndo() {
        return this.history.canUndo();
    }

    /**
     * @return {@code true} if the map's history has a change that was taken back, {@code false} otherwise
     */
    public boolean canRedo() {
        return this.history.canRedo();
    }

    /**
     * @return a number that grows with every change of the map, for views that build pictures of it
     */
    public int getRevision() {
        return this.revision;
    }

    /**
     * @return the last message, empty for none
     */
    public @NotNull String getMessage() {
        return this.message;
    }

    /**
     * Sets the message.
     *
     * @param message the message, empty for none
     */
    public void setMessage(@NotNull String message) {
        this.message = message;

        this.fire(Change.MESSAGE);
    }


    /**
     * Adds a listener of the changes.
     *
     * @param listener the listener
     */
    public void addListener(@NotNull Listener listener) {
        this.listeners.add(listener);
    }

    /**
     * Removes a listener of the changes.
     *
     * @param listener the listener
     */
    public void removeListener(@NotNull Listener listener) {
        this.listeners.remove(listener);
    }

    private void fire(@NotNull Change change) {
        if (change == Change.CONTENT || change == Change.MAP) {
            this.revision++;
        }

        for (Listener listener : List.copyOf(this.listeners)) {
            listener.sessionChanged(change);
        }
    }


    /**
     * Starts editing another map: a new history, an empty selection and the file it saves to.
     *
     * @param edited the map
     * @param path   the file it saves to, or {@code null} for a map without one
     */
    public void startEditing(@NotNull EditorMap edited, @Nullable LocalFile path) {
        this.finishLongChange();

        this.map     = edited;
        this.history = new EditHistory();
        this.tiling  = createTiling(this.content, edited);
        this.file    = path;

        this.message = "";

        this.selection.clear();
        this.options.setPlayer(Math.min(this.options.getPlayer(), edited.getNeutralSlot() - 1));
        this.fire(Change.MAP);
    }

    /**
     * Starts editing a map restored from a recovery copy: as {@link #startEditing}, with the map marked as not saved.
     *
     * @param edited the map
     * @param path   the file it saves to, or {@code null} for a map without one
     */
    public void startRecovered(@NotNull EditorMap edited, @Nullable LocalFile path) {
        this.startEditing(edited, path);
        this.history.markUnsaved();
        this.fire(Change.CONTENT);
    }

    /**
     * Runs a change of the map other than its cells and records it in the history if it changed the map, with the selection before and after.
     *
     * @param change the change
     * @return {@code true} if the map changed, {@code false} otherwise
     */
    public boolean change(@NotNull Runnable change) {
        List<MapItem> before = this.selection.getItems();
        MapStateEdit edit = MapStateEdit.start(this.map);

        change.run();

        if (!edit.finish(this.map)) {
            return false;
        }

        this.selection.retainIn(this.map);
        this.history.add(new SessionEdit(edit, before, this.selection.getItems()));
        this.fire(Change.CONTENT);
        this.fire(Change.SELECTION);

        return true;
    }

    /**
     * Records a change of the cells that was made already.
     *
     * @param edit the change
     */
    public void addEdit(@NotNull MapEdit edit) {
        List<MapItem> items = this.selection.getItems();

        this.history.add(new SessionEdit(edit, items, items));
        this.fire(Change.CONTENT);
    }

    /**
     * Tells the listeners that cells changed while a stroke goes on.
     */
    public void reportCellsChanged() {
        this.fire(Change.CONTENT);
    }

    /**
     * Starts a change that lasts while the person drags, such as a move: the changes until {@link #finishLongChange} make one step of the
     * history.
     */
    public void startLongChange() {
        this.finishLongChange();

        this.longChange          = MapStateEdit.start(this.map);
        this.longChangeSelection = this.selection.getItems();
    }

    /**
     * Finishes the change that lasts while the person drags and records it if it changed the map.
     */
    public void finishLongChange() {
        MapStateEdit edit = this.longChange;

        this.longChange = null;

        if (edit != null && edit.finish(this.map)) {
            this.history.add(new SessionEdit(edit, this.longChangeSelection, this.selection.getItems()));
            this.fire(Change.CONTENT);
        }
    }

    /**
     * Puts items in the place of others on the map and in the selection, without recording it; used inside a long change.
     *
     * @param old  the items on the map
     * @param next the items that take their places, in the same order
     */
    public void replaceItems(@NotNull List<@NotNull MapItem> old, @NotNull List<@NotNull MapItem> next) {
        List<MapItem> selected = new ArrayList<>(this.selection.getItems());

        for (int index = 0; index < old.size(); index++) {
            MapItem item = old.get(index);
            MapItem with = next.get(index);
            int place = selected.indexOf(item);

            item.replaceIn(this.map, with);

            if (place >= 0) {
                selected.set(place, with);
            }
        }

        this.selection.set(selected);
        this.selection.retainIn(this.map);
        this.fire(Change.CONTENT);
        this.fire(Change.SELECTION);
    }

    /**
     * Takes the last change back.
     *
     * @return {@code true} if a change was taken back, {@code false} otherwise
     */
    public boolean undo() {
        this.finishLongChange();

        if (!this.history.undo(this.map)) {
            return false;
        }

        this.selection.retainIn(this.map);
        this.fire(Change.CONTENT);
        this.fire(Change.SELECTION);

        return true;
    }

    /**
     * Makes the last change that was taken back again.
     *
     * @return {@code true} if a change was made again, {@code false} otherwise
     */
    public boolean redo() {
        this.finishLongChange();

        if (!this.history.redo(this.map)) {
            return false;
        }

        this.selection.retainIn(this.map);
        this.fire(Change.CONTENT);
        this.fire(Change.SELECTION);

        return true;
    }


    /**
     * Selects items in the place of the selected ones.
     *
     * @param items the items
     */
    public void select(@NotNull Collection<? extends @NotNull MapItem> items) {
        this.selection.set(items);
        this.fire(Change.SELECTION);
    }

    /**
     * Adds items to the selection.
     *
     * @param items the items
     */
    public void addToSelection(@NotNull Collection<? extends @NotNull MapItem> items) {
        this.selection.addAll(items);
        this.fire(Change.SELECTION);
    }

    /**
     * Selects an item that is not selected and takes a selected one out of the selection.
     *
     * @param item the item
     */
    public void toggleSelected(@NotNull MapItem item) {
        this.selection.toggle(item);
        this.fire(Change.SELECTION);
    }

    /**
     * Takes everything out of the selection.
     */
    public void clearSelection() {
        if (!this.selection.isEmpty()) {
            this.selection.clear();
            this.fire(Change.SELECTION);
        }
    }

    /**
     * Selects everything on the map.
     */
    public void selectAll() {
        this.select(this.listItems());
    }

    /**
     * Lists everything on the map: the units and objects, the decals, the starts and the locations.
     *
     * @return the items
     */
    public @NotNull List<@NotNull MapItem> listItems() {
        List<MapItem> items = new ArrayList<>();

        this.map.getUnits().forEach(unit -> items.add(new UnitItem(unit, this.sizes)));
        this.map.getDecals().forEach(decal -> items.add(new DecalItem(decal)));
        this.map.getStartLocations().forEach(start -> items.add(new StartItem(start)));
        this.map.getLocations().forEach(location -> items.add(new LocationItem(location)));

        return items;
    }

    /**
     * Wraps a value of the map's lists in its item.
     *
     * @param unit the unit
     * @return the item
     */
    public @NotNull UnitItem createItem(@NotNull PreplacedUnit unit) {
        return new UnitItem(unit, this.sizes);
    }

    /**
     * Finds the item a click at a world position picks: the unit drawn on top, then a start, then a decal, then a location whose edge or name
     * lies under the position. A small decal is picked within a smallest size on the screen.
     *
     * @param x     the world x
     * @param y     the world y
     * @param reach the distance in world units within which a click still picks an item
     * @param zoom  the zoom of the view, by which the width of location edges and the smallest decal are given
     * @return the item, or {@code null} for none
     */
    public @Nullable MapItem findItemAt(float x, float y, float reach, float zoom) {
        List<PreplacedUnit> units = new ArrayList<>(this.map.getUnits());

        units.sort(Comparator.comparingInt(PreplacedUnit::getY).reversed());

        for (PreplacedUnit unit : units) {
            UnitItem item = new UnitItem(unit, this.sizes);

            if (item.measure(this.map, this.sizes).grow(reach).contains(x, y)) {
                return item;
            }
        }

        for (StartLocation start : this.map.getStartLocations()) {
            StartItem item = new StartItem(start);

            if (item.measure(this.map, this.sizes).contains(x, y)) {
                return item;
            }
        }

        List<MapDecal> decals = this.map.getDecals();
        float smallestDecal = SMALLEST_DECAL / zoom;

        for (int index = decals.size() - 1; index >= 0; index--) {
            DecalItem item = new DecalItem(decals.get(index));
            WorldArea area = item.measure(this.map, this.sizes);
            float halfWidth = Math.max(area.getWidth(), smallestDecal) / 2;
            float halfHeight = Math.max(area.getHeight(), smallestDecal) / 2;

            if (Math.abs(x - item.getX()) <= halfWidth && Math.abs(y - item.getY()) <= halfHeight) {
                return item;
            }
        }

        return this.findLocationAt(x, y, zoom);
    }

    /**
     * Finds the location whose edge or name label lies under a world position, the smallest first.
     *
     * @param x    the world x
     * @param y    the world y
     * @param zoom the zoom of the view
     * @return the location, or {@code null} for none
     */
    public @Nullable LocationItem findLocationAt(float x, float y, float zoom) {
        float edge = LOCATION_EDGE / zoom;
        float labelHeight = LOCATION_LABEL_HEIGHT / zoom;
        float labelWidth = LOCATION_LABEL_WIDTH / zoom;
        LocationItem found = null;
        float foundSize = Float.MAX_VALUE;

        for (RectangleRegion location : this.map.getLocations()) {
            LocationItem item = new LocationItem(location);
            WorldArea area = item.measure(this.map, this.sizes);
            boolean onEdge = area.grow(edge).contains(x, y) && !area.grow(-edge).contains(x, y);
            boolean onLabel = new WorldArea(area.getLeft(), area.getTop(), area.getLeft() + labelWidth, area.getTop() + labelHeight).contains(x, y);
            float size = area.getWidth() * area.getHeight();

            if ((onEdge || onLabel) && size < foundSize) {
                found     = item;
                foundSize = size;
            }
        }

        return found;
    }

    /**
     * Finds the items a box selects: units, decals and starts whose centre lies in it, and locations that lie wholly in it.
     *
     * @param area the box in world units
     * @return the items
     */
    public @NotNull List<@NotNull MapItem> findItemsIn(@NotNull WorldArea area) {
        List<MapItem> found = new ArrayList<>();

        for (MapItem item : this.listItems()) {
            boolean inside = item instanceof LocationItem ? area.contains(item.measure(this.map, this.sizes))
                                                          : area.contains(item.getX(), item.getY());

            if (inside) {
                found.add(item);
            }
        }

        return found;
    }


    /**
     * Finds the selection with its images under the chosen symmetry.
     *
     * @return the selected items with their images
     */
    public @NotNull MirroredItems findSelectionImages() {
        return MirroredItems.find(this, this.selection.getItems());
    }

    /**
     * Moves the selection by a distance, and its images by the images of the move, as one change.
     *
     * @param distanceX the distance across in world units
     * @param distanceY the distance down in world units
     */
    public void moveSelection(int distanceX, int distanceY) {
        MirroredItems old = this.findSelectionImages();

        if (old.getItems().isEmpty()) {
            return;
        }

        this.change(() -> this.replaceSilently(old, old.moveAll(this.map, distanceX, distanceY)));
    }

    /**
     * Puts the items in the place of the selection and its images, and selects the items that took the place of the selection.
     */
    private void replaceSilently(@NotNull MirroredItems old, @NotNull List<@NotNull MapItem> next) {
        List<MapItem> all = old.listAll();

        for (int index = 0; index < all.size(); index++) {
            all.get(index).replaceIn(this.map, next.get(index));
        }

        this.selection.set(next.subList(0, old.getItems().size()));
    }

    /**
     * Puts an edited version of each selected item in its place as one change, and selects the edited items; the images of the selection stay.
     *
     * @param edit gives the edited version of an item, or the item itself to keep it
     * @return {@code true} if the map changed, {@code false} otherwise
     */
    public boolean editSelection(@NotNull UnaryOperator<@NotNull MapItem> edit) {
        return this.editSelection(edit, MirroredItems.ImageChange.KEEP);
    }

    /**
     * Puts an edited version of each selected item in its place, and changes the images of the selection as asked, as one change; selects
     * the edited items.
     *
     * @param edit   gives the edited version of an item, or the item itself to keep it
     * @param change how the images of the selection follow
     * @return {@code true} if the map changed, {@code false} otherwise
     */
    public boolean editSelection(@NotNull UnaryOperator<@NotNull MapItem> edit, MirroredItems.@NotNull ImageChange change) {
        List<MapItem> items = this.selection.getItems();

        if (items.isEmpty()) {
            return false;
        }

        MirroredItems old = change == MirroredItems.ImageChange.KEEP ? MirroredItems.alone(items) : this.findSelectionImages();

        return this.change(() -> this.replaceSilently(old, old.editAll(this.map, edit, change)));
    }

    /**
     * Removes the selection and its images from the map as one change.
     */
    public void deleteSelection() {
        MirroredItems old = this.findSelectionImages();

        if (!old.getItems().isEmpty()) {
            this.removeItems(old.listAll());
        }
    }

    private void removeItems(@NotNull List<@NotNull MapItem> items) {
        this.change(() -> {
            items.forEach(item -> item.removeFrom(this.map));
            this.selection.clear();
        });
    }

    /**
     * Copies the selection to the clipboard.
     */
    public void copySelection() {
        List<MapItem> items = this.selection.getItems();

        if (items.isEmpty()) {
            return;
        }

        float left = Float.MAX_VALUE;
        float top = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;

        for (MapItem item : items) {
            left   = Math.min(left, item.getX());
            top    = Math.min(top, item.getY());
            right  = Math.max(right, item.getX());
            bottom = Math.max(bottom, item.getY());
        }

        this.clipboard.clear();
        this.clipboard.addAll(items);

        this.clipboardX = (left + right) / 2;
        this.clipboardY = (top + bottom) / 2;

        this.fire(Change.SELECTION);
    }

    /**
     * Copies the selection to the clipboard and removes it from the map.
     */
    public void cutSelection() {
        List<MapItem> items = this.selection.getItems();

        if (!items.isEmpty()) {
            this.copySelection();
            this.removeItems(items);
        }
    }

    /**
     * Places the items of the clipboard with their centre at a world position as one change, and selects them.
     *
     * @param x the world x
     * @param y the world y
     */
    public void paste(float x, float y) {
        if (!this.clipboard.isEmpty()) {
            this.placeCopies(this.clipboard, Math.round(x - this.clipboardX), Math.round(y - this.clipboardY));
        }
    }

    /**
     * Places copies of the selection one cell to the right and down as one change, and selects them.
     */
    public void duplicateSelection() {
        List<MapItem> items = this.selection.getItems();

        if (!items.isEmpty()) {
            this.placeCopies(items, this.map.getTileGrid().getCellWidth(), this.map.getTileGrid().getCellHeight());
        }
    }

    private void placeCopies(@NotNull List<@NotNull MapItem> items, int distanceX, int distanceY) {
        this.change(() -> {
            List<MapItem> placed = new ArrayList<>();

            for (MapItem item : items) {
                MapItem copy = item.moveBy(this.map, distanceX, distanceY);

                if (copy instanceof LocationItem location) {
                    copy = location.withName(this.findFreeName(location.getLocation().getName()));
                }

                if (copy instanceof StartItem || copy instanceof UnitItem unit && unit.getUnit().getOwnerSlotIndex() > this.map.getNeutralSlot()) {
                    continue;
                }

                copy.addTo(this.map);
                placed.add(copy);
            }

            this.selection.set(placed);
        });
    }

    /**
     * Finds a location name that no location of the map has: the name itself, else the name with the first free number from 2.
     *
     * @param name the wanted name
     * @return the free name
     */
    public @NotNull String findFreeName(@NotNull String name) {
        String candidate = name;

        for (int number = 2; this.findLocation(candidate) != null; number++) {
            candidate = name + " " + number;
        }

        return candidate;
    }

    /**
     * Finds the first location name of the form of new locations that no location has.
     *
     * @return the free name
     */
    public @NotNull String findNewLocationName() {
        for (int number = 1; ; number++) {
            String name = this.texts.format(EditorText.LOCATION_NAME, number);

            if (this.findLocation(name) == null) {
                return name;
            }
        }
    }

    /**
     * Finds a location by its name.
     *
     * @param name the name
     * @return the location, or {@code null} for none
     */
    public @Nullable LocationItem findLocation(@NotNull String name) {
        for (RectangleRegion location : this.map.getLocations()) {
            if (location.getName().equals(name)) {
                return new LocationItem(location);
            }
        }

        return null;
    }


    /**
     * Renames the map.
     *
     * @param name the name; a blank name is not taken
     */
    public void renameMap(@NotNull String name) {
        String typed = name.strip();

        if (!typed.isEmpty()) {
            this.change(() -> this.map.setName(typed));
        }
    }

    /**
     * Renames a location, and the references of the map's triggers and counters to it; a name another location has is not taken.
     *
     * @param location the location
     * @param name     the new name
     * @return {@code true} if the location was renamed, {@code false} otherwise
     */
    public boolean renameLocation(@NotNull LocationItem location, @NotNull String name) {
        String typed = name.strip();
        String old = location.getLocation().getName();

        if (typed.isEmpty() || typed.equals(old) || this.findLocation(typed) != null || !location.isIn(this.map)) {
            return false;
        }

        return this.change(() -> {
            LocationItem renamed = location.withName(typed);

            location.replaceIn(this.map, renamed);
            new TriggerReferences(this.codec.getFormat().getTriggerTypes()).renameLocationReferences(this.map, old, typed);

            if (this.selection.contains(location)) {
                List<MapItem> items = new ArrayList<>(this.selection.getItems());

                items.set(items.indexOf(location), renamed);
                this.selection.set(items);
            }
        });
    }

    /**
     * Changes the player count: the neutral slot moves to the count, its objects with it, the units and starts of the slots from the count on are
     * removed, and a custom map gets the player slots of the count.
     *
     * @param count the number of players
     */
    public void changePlayerCount(int count) {
        int neutral = this.map.getNeutralSlot();

        if (count == neutral || count < 1 || count > BlankMapUtils.MAXIMUM_PLAYERS) {
            return;
        }

        this.change(() -> {
            CustomMapData customMap = this.map.getCustomMap();
            List<PreplacedUnit> units = new ArrayList<>();
            List<StartLocation> starts = new ArrayList<>();

            for (PreplacedUnit placed : this.map.getUnits()) {
                if (placed.getOwnerSlotIndex() == neutral) {
                    units.add(new PreplacedUnit(placed.getType(), count, placed.getX(), placed.getY(),
                                                placed.findResourceKind(), placed.getResourceAmount()));
                } else if (placed.getOwnerSlotIndex() < count) {
                    units.add(placed);
                }
            }

            for (StartLocation start : this.map.getStartLocations()) {
                if (start.getSlotIndex() < count) {
                    starts.add(start);
                }
            }

            this.map.setNeutralSlot(count);
            this.map.setUnits(units);
            this.map.setStartLocations(starts);

            if (customMap != null) {
                this.map.setCustomMap(CustomMapEdits.changePlayerCount(customMap, count));
            }
        });

        this.options.setPlayer(Math.min(this.options.getPlayer(), count - 1));
    }

    /**
     * Makes the map a custom map, with new declarations of its players, or a map for melee games, without declarations.
     *
     * @param custom {@code true} for a custom map
     */
    public void changeMode(boolean custom) {
        if (custom != (this.map.getCustomMap() != null)) {
            this.change(() -> this.map.setCustomMap(custom ? CustomMapEdits.createCustomMap(this.map.getNeutralSlot()) : null));
        }
    }


    /**
     * Writes the map file of the map.
     *
     * @return the bytes of the file
     * @throws IOException if the map cannot be written
     */
    public byte @NotNull [] write() throws IOException {
        return this.codec.write(this.map);
    }

    /**
     * Saves the map into a file: the bytes are written to a temporary file first, which then replaces the file. The file becomes the map's file.
     *
     * @param target the file
     * @throws IOException if the file cannot be written
     */
    public void save(@NotNull LocalFile target) throws IOException {
        target.write(this.write());

        this.file = target;

        this.history.markSaved();
        this.fire(Change.CONTENT);
    }
}
