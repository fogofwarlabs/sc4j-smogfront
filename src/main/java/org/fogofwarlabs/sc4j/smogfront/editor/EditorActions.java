package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.base.file.LocalFolder;
import org.fogofwarlabs.sc4j.base.file.RecentItems;
import org.fogofwarlabs.sc4j.engine.app.ClientScene;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayerStack;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.map.MapCatalog;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.smogfront.client.GameScene;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.menu.SetupScene;
import org.fogofwarlabs.sc4j.smogfront.client.run.LoadingScene;
import org.fogofwarlabs.sc4j.smogfront.client.run.LocalRun;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevelUtils;
import org.fogofwarlabs.sc4j.smogfront.editor.item.WorldArea;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.MapPointer;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.PickTool;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.CustomMapChecks;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.TriggerReferences;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.TriggerWindow;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.TriggerWindowHost;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.*;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapPlayer;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.NamedUnit;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.TriggerTypeRegistry;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;

/**
 * Runs the commands of the map editor's menus, toolbar and keys that reach beyond the map: the files, the dialogs, the checks, the trigger and
 * player popups, test play and the way back to the title. The commands work on the session and on the shown workspace.
 */
final class EditorActions {
    private static final @NotNull String MAP_FILE_EXTENSION = ".json";
    private static final @NotNull String RECOVERY_FOLDER = "editor";
    private static final long RECOVERY_INTERVAL = 15_000;
    private static final @NotNull String RECENT_FILE = "recent.txt";
    private static final int RECENT_COUNT = 8;

    private static final int DEFAULT_SIZE = 96;
    private static final int DEFAULT_PLAYERS = 2;
    private static final int NAME_LENGTH = 40;

    private static final float QUESTION_WIDTH = 460;
    private static final float QUESTION_HEIGHT = 150;
    private static final float NEW_WIDTH = 420;
    private static final float NEW_HEIGHT = 250;
    private static final float OPEN_WIDTH = 720;
    private static final float OPEN_HEIGHT = 460;
    private static final float MELEE_CHECKS_WIDTH = 620;
    private static final float MELEE_CHECKS_HEIGHT = 260;
    private static final float CHECKS_WIDTH = 720;
    private static final float CHECKS_HEIGHT = 340;

    private static final float LABEL_WIDTH = 110;
    private static final float FIELD_WIDTH = 240;
    private static final float FIELD_PADDING = 4;
    private static final float LIST_SHARE = 0.56f;

    private static final int NAMED_UNIT_REACH = 24;

    private static final @NotNull Set<@NotNull MapReference> TEST_MAPS = new HashSet<>();

    /**
     * Connects the trigger window to the session: its changes go to the session's history.
     */
    private static final class TriggerHost implements TriggerWindowHost {
        private final @NotNull EditorActions actions;
        private final @NotNull EditorSession session;

        private TriggerHost(@NotNull EditorActions actions) {
            this.actions = actions;
            this.session = actions.session;
        }

        /**
         * @return the edited map
         */
        @Override
        public @NotNull EditorMap getMap() {
            return this.session.getMap();
        }

        /**
         * Records a change of the map: runs it and keeps it as one step of the editor's history.
         *
         * @param change the change
         */
        @Override
        public void change(@NotNull Runnable change) {
            this.session.change(change);
        }

        /**
         * Takes the last change back.
         *
         * @return {@code true} if a change was taken back, {@code false} if there was none
         */
        @Override
        public boolean undo() {
            return this.session.undo();
        }

        /**
         * Makes the last change that was taken back again.
         *
         * @return {@code true} if a change was made again, {@code false} if there was none
         */
        @Override
        public boolean redo() {
            return this.session.redo();
        }

        /**
         * @return {@code true} if a change can be taken back, {@code false} otherwise
         */
        @Override
        public boolean canUndo() {
            return this.session.canUndo();
        }

        /**
         * @return {@code true} if a change that was taken back can be made again, {@code false} otherwise
         */
        @Override
        public boolean canRedo() {
            return this.session.canRedo();
        }

        /**
         * Tells whether a name can be picked on the map: a location or a named unit.
         *
         * @param target what the name names
         * @return {@code true} if {@link #pick} can pick it, {@code false} otherwise
         */
        @Override
        public boolean canPick(TriggerReferences.@NotNull Target target) {
            return !this.actions.listPickChoices(target).isEmpty();
        }

        /**
         * Lets the person pick a location or a named unit on the map while the trigger window steps aside. The host calls {@code done} once when
         * the pick ends, and the window then shows again.
         *
         * @param target what to pick, one {@link #canPick} takes
         * @param done   takes the name of what was picked, or {@code null} if the pick was cancelled
         */
        @Override
        public void pick(TriggerReferences.@NotNull Target target, @NotNull Consumer<@Nullable String> done) {
            this.actions.pick(target, done);
        }
    }

    private static @NotNull String toMapName(@NotNull LocalFile file) {
        String fileName = file.getName();

        return fileName.endsWith(MAP_FILE_EXTENSION) ? fileName.substring(0, fileName.length() - MAP_FILE_EXTENSION.length()) : fileName;
    }

    private static @NotNull List<@NotNull MapChoice> concat(@NotNull List<@NotNull MapChoice> first, @NotNull List<@NotNull MapChoice> second) {
        List<MapChoice> all = new ArrayList<>(first);

        all.addAll(second);

        return all;
    }

    private static @Nullable StartLocation findStart(@NotNull List<@NotNull StartLocation> starts, int slot) {
        for (StartLocation start : starts) {
            if (start.getSlotIndex() == slot) {
                return start;
            }
        }

        return null;
    }

    private final @NotNull SmogfrontClient shared;
    private final @NotNull EditorSession session;
    private final @NotNull ClientScene editor;
    private final @NotNull ClientScene title;

    private final @NotNull RecoveryCopy recovery;
    private final @NotNull RecentItems recentMaps;

    private @Nullable EditorWorkspace workspace;

    private boolean recoveryOffered;
    private boolean recoveryAnswered;
    private boolean recoveryWritten;
    private int recoveryRevision;
    private long recoveryTime;

    /**
     * Creates an {@link EditorActions} instance.
     *
     * @param shared  the shared services of the game's scenes
     * @param session the session
     * @param editor  the editor's scene, to which test play returns
     * @param title   the scene the editor returns to when it exits
     */
    EditorActions(@NotNull SmogfrontClient shared, @NotNull EditorSession session, @NotNull ClientScene editor, @NotNull ClientScene title) {
        this.shared  = shared;
        this.session = session;
        this.editor  = editor;
        this.title   = title;

        LocalFolder folder = shared.getClient().getRun().getContext().getFiles().getFolder(RECOVERY_FOLDER);

        this.recovery   = new RecoveryCopy(folder);
        this.recentMaps = RecentItems.read(folder.getFile(RECENT_FILE), RECENT_COUNT);

        this.workspace = null;

        this.recoveryOffered  = false;
        this.recoveryAnswered = false;
        this.recoveryWritten  = false;
        this.recoveryRevision = -1;
        this.recoveryTime     = 0;
    }


    /**
     * Sets the shown workspace.
     *
     * @param workspace the workspace, or {@code null} for none
     */
    void setWorkspace(@Nullable EditorWorkspace workspace) {
        this.workspace = workspace;
    }

    private @NotNull EditorTexts getTexts() {
        return this.session.getTexts();
    }

    private @NotNull UiLayerStack getStack() {
        return this.shared.getClient().getLayers();
    }

    private @Nullable EditorSkin getSkin() {
        EditorWorkspace current = this.workspace;

        return current != null ? current.getSkin() : null;
    }

    private @NotNull LocalFolder getMapFolder() {
        return this.shared.getClient().getRun().getContext().getFiles().getMapsFolder();
    }


    /**
     * Offers to restore the recovery copy an earlier run left, once; until the person answered, the copy is kept as it is.
     */
    void offerRecovery() {
        EditorSkin skin = this.getSkin();
        EditorTexts texts = this.getTexts();

        if (this.recoveryOffered || skin == null) {
            return;
        }

        this.recoveryOffered = true;

        if (!this.recovery.exists()) {
            this.recoveryAnswered = true;

            return;
        }

        EditorDialog dialog = new EditorDialog(skin, this.getStack(), texts.get(EditorText.RECOVERY_TITLE), QUESTION_WIDTH, QUESTION_HEIGHT);
        TextLabel question = new TextLabel(skin, texts.get(EditorText.RECOVERY_QUESTION));
        Runnable discard = () -> {
            dialog.close();

            this.recoveryAnswered = true;

            this.deleteRecovery();
        };

        question.setBounds(0, 0, dialog.getContent().getWidth(), skin.getRowHeight());
        dialog.getContent().add(question);

        dialog.setCancelAction(discard);
        dialog.addButton(texts.get(EditorText.DISCARD), discard, false);
        dialog.addButton(texts.get(EditorText.RESTORE), () -> {
            dialog.close();

            this.recoveryAnswered = true;

            this.restoreRecovery();
        }, true);
        dialog.show();
    }

    private void restoreRecovery() {
        try {
            EditorMap restored = this.session.getCodec().open(this.session.getCodec().read(this.recovery.read(), this.recovery.getLocation()));

            this.session.startRecovered(restored, this.recovery.readSource(this.getMapFolder()));

            this.recoveryWritten = true;

            this.session.setMessage(this.getTexts().get(EditorText.RECOVERY_RESTORED));
        } catch (IOException | RuntimeException exception) {
            this.session.setMessage(this.getTexts().format(EditorText.OPEN_FAILED, exception.getMessage()));
        }
    }

    /**
     * Keeps the recovery copy up to date: writes the map with its unsaved changes at most every few seconds, and removes the copy once the map
     * has no unsaved changes.
     */
    void keepRecovery() {
        if (!this.recoveryAnswered) {
            return;
        }

        if (!this.session.isChanged()) {
            if (this.recoveryWritten) {
                this.deleteRecovery();
            }

            return;
        }

        long now = System.currentTimeMillis();

        if (this.session.getRevision() == this.recoveryRevision || now - this.recoveryTime < RECOVERY_INTERVAL) {
            return;
        }

        this.recoveryRevision = this.session.getRevision();
        this.recoveryTime     = now;

        try {
            this.recovery.write(this.session.write(), this.session.getFile());

            this.recoveryWritten = true;
        } catch (IOException | RuntimeException exception) {
            this.session.setMessage(this.getTexts().format(EditorText.RECOVERY_FAILED, exception.getMessage()));
        }
    }

    private void deleteRecovery() {
        this.recoveryWritten  = false;
        this.recoveryRevision = -1;

        try {
            this.recovery.delete();
        } catch (IOException exception) {
            this.session.setMessage(this.getTexts().format(EditorText.RECOVERY_FAILED, exception.getMessage()));
        }
    }

    /**
     * Pastes the clipboard at the pointer over the map, else at the centre of the view.
     */
    void paste() {
        EditorWorkspace current = this.workspace;

        if (current == null) {
            return;
        }

        MapArea area = current.getMapArea();
        MapPointer pointer = area.findPointer();

        if (pointer != null) {
            this.session.paste(pointer.getWorldX(), pointer.getWorldY());
        } else {
            this.session.paste(area.getCenterWorldX(), area.getCenterWorldY());
        }
    }

    /**
     * Moves the view to show the whole map.
     */
    void fitMap() {
        EditorWorkspace current = this.workspace;

        if (current != null) {
            current.getMapArea().fitMap();
        }
    }

    /**
     * Zooms the view to one screen pixel per world unit.
     */
    void showActualSize() {
        EditorWorkspace current = this.workspace;

        if (current != null) {
            current.getMapArea().showActualSize();
        }
    }


    /**
     * Runs an action at once if the map has no unsaved changes, else after the person chose to save or discard them.
     *
     * @param action the action
     */
    void confirmDiscard(@NotNull Runnable action) {
        EditorSkin skin = this.getSkin();
        EditorTexts texts = this.getTexts();

        if (!this.session.isChanged() || skin == null) {
            action.run();

            return;
        }

        EditorDialog dialog = new EditorDialog(skin, this.getStack(), texts.get(EditorText.UNSAVED_TITLE), QUESTION_WIDTH, QUESTION_HEIGHT);
        TextLabel question = new TextLabel(skin, texts.format(EditorText.SAVE_QUESTION, this.session.getMap().getName()));

        question.setBounds(0, 0, dialog.getContent().getWidth(), skin.getRowHeight());
        dialog.getContent().add(question);

        dialog.addButton(texts.get(EditorText.CANCEL), dialog::close, false);
        dialog.addButton(texts.get(EditorText.DISCARD), () -> {
            dialog.close();
            action.run();
        }, false);
        dialog.addButton(texts.get(EditorText.SAVE), () -> {
            dialog.close();

            if (this.session.getFile() == null) {
                this.saveAs(action);
            } else if (this.save()) {
                action.run();
            }
        }, true);
        dialog.show();
    }

    /**
     * Asks for the name, size, tileset and player count of a new map and starts editing it.
     */
    void newMap() {
        this.confirmDiscard(this::askNewMap);
    }

    private void askNewMap() {
        EditorSkin skin = this.getSkin();
        EditorTexts texts = this.getTexts();

        if (skin == null) {
            return;
        }

        List<String> sizes = new ArrayList<>();
        List<String> tilesets = new ArrayList<>();
        List<String> counts = new ArrayList<>();

        BlankMapUtils.SIZES.forEach(size -> sizes.add(texts.format(EditorText.SIZE_VALUE, size, size)));
        BlankMapUtils.TILESETS.forEach(tileset -> tilesets.add(texts.getTilesetName(tileset)));

        for (int count = 1; count <= BlankMapUtils.MAXIMUM_PLAYERS; count++) {
            counts.add(String.valueOf(count));
        }

        EditorDialog dialog = new EditorDialog(skin, this.getStack(), texts.get(EditorText.NEW_TITLE), NEW_WIDTH, NEW_HEIGHT);
        EditorTextField name = new EditorTextField(skin, NAME_LENGTH);
        ChoiceField size = new ChoiceField(skin, sizes, BlankMapUtils.SIZES.indexOf(DEFAULT_SIZE), index -> {
        });
        ChoiceField tileset = new ChoiceField(skin, tilesets, 0, index -> {
        });
        ChoiceField players = new ChoiceField(skin, counts, DEFAULT_PLAYERS - 1, index -> {
        });

        name.setText(texts.get(EditorText.NEW_NAME));

        this.addField(dialog, skin, 0, texts.get(EditorText.NAME), name);
        this.addField(dialog, skin, 1, texts.get(EditorText.SIZE), size);
        this.addField(dialog, skin, 2, texts.get(EditorText.TILESET), tileset);
        this.addField(dialog, skin, 3, texts.get(EditorText.PLAYERS), players);

        dialog.addButton(texts.get(EditorText.CANCEL), dialog::close, false);
        dialog.addButton(texts.get(EditorText.CREATE), () -> {
            String typed = name.getText().strip();
            EditorMap created = EditorSession.createBlank(this.shared.getContent(), this.session.getCodec(),
                                                          typed.isEmpty() ? texts.get(EditorText.NEW_NAME) : typed,
                                                          BlankMapUtils.TILESETS.get(Math.max(0, tileset.getSelection())),
                                                          BlankMapUtils.SIZES.get(Math.max(0, size.getSelection())),
                                                          Math.max(0, players.getSelection()) + 1);

            dialog.close();
            this.session.startEditing(created, null);
        }, true);
        dialog.show();
    }

    private void addField(@NotNull EditorDialog dialog, @NotNull EditorSkin skin,
                          int row, @NotNull String label, @NotNull Widget field) {
        float rowHeight = skin.getRowHeight() + skin.of(FIELD_PADDING);
        float top = row * (rowHeight + skin.getGap() * 2);
        TextLabel caption = new TextLabel(skin, label);

        caption.setBounds(0, top, skin.of(LABEL_WIDTH), rowHeight);
        field.setBounds(skin.of(LABEL_WIDTH), top, Math.min(skin.of(FIELD_WIDTH), dialog.getContent().getWidth() - skin.of(LABEL_WIDTH)), rowHeight);

        dialog.getContent().add(caption);
        dialog.getContent().add(field);
    }

    /**
     * Shows the maps that can be opened, the person's own maps and the game's maps apart, and opens the one chosen.
     */
    void openMap() {
        this.confirmDiscard(this::askOpenMap);
    }

    private void askOpenMap() {
        EditorSkin skin = this.getSkin();

        if (skin == null) {
            return;
        }

        List<MapChoice> own = this.listOwnMaps();
        List<MapChoice> game = new ArrayList<>();
        List<MapChoice> recent = new ArrayList<>();

        this.listGameMaps().forEach(reference -> game.add(MapChoice.ofGame(reference)));

        List<MapChoice> all = concat(own, game);

        for (String key : this.recentMaps.getItems()) {
            all.stream().filter(choice -> choice.getKey().equals(key)).findFirst().ifPresent(recent::add);
        }

        new OpenMapDialog(skin, this.getStack(), this.shared, this.getTexts(), recent, own, game, this::readChoice).show(this::openChoice);
    }

    /**
     * Lists the person's map files, each by the name of its map, the file name where the map cannot be read; sorted by the map names.
     */
    private @NotNull List<@NotNull MapChoice> listOwnMaps() {
        List<MapChoice> choices = new ArrayList<>();

        for (LocalFile file : this.listMapFiles()) {
            MapModel model = this.readMapFile(file);

            choices.add(MapChoice.ofFile(file, model != null ? model.getName() : toMapName(file)));
        }

        choices.sort((first, second) -> first.getName().compareToIgnoreCase(second.getName()));

        return choices;
    }

    private @Nullable MapModel readChoice(@NotNull MapChoice choice) {
        LocalFile file = choice.getFile();
        MapReference game = choice.getGame();

        return file != null ? this.readMapFile(file) : game != null ? this.readGameMap(game) : null;
    }

    private void openChoice(@NotNull MapChoice choice) {
        LocalFile file = choice.getFile();
        MapReference game = choice.getGame();

        if (file != null) {
            this.openFile(file);
        } else if (game != null) {
            this.openGameMap(game);
        }
    }

    private @Nullable MapModel readMapFile(@NotNull LocalFile file) {
        try {
            return this.session.getCodec().read(file.readAllBytes(), file.getName());
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    private @Nullable MapModel readGameMap(@NotNull MapReference reference) {
        try {
            return this.shared.getMaps().getCatalog().require(reference);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private @NotNull List<@NotNull LocalFile> listMapFiles() {
        List<LocalFile> files = new ArrayList<>();

        try {
            for (LocalFile entry : this.getMapFolder().getFiles()) {
                if (entry.getName().toLowerCase(Locale.ROOT).endsWith(MAP_FILE_EXTENSION)) {
                    files.add(entry);
                }
            }
        } catch (IOException exception) {
            return files;
        }

        files.sort((first, second) -> first.getName().compareToIgnoreCase(second.getName()));

        return files;
    }

    private @NotNull List<@NotNull MapReference> listGameMaps() {
        List<MapReference> references = new ArrayList<>();

        for (MapReference reference : this.shared.getMaps().getReferences()) {
            if (!TEST_MAPS.contains(reference)) {
                references.add(reference);
            }
        }

        return references;
    }

    private void openFile(@NotNull LocalFile file) {
        try {
            byte[] contents = file.readAllBytes();
            EditorMap opened = this.session.getCodec().open(this.session.getCodec().read(contents, file.getName()));

            this.session.startEditing(opened, file);
            this.recentMaps.add(MapChoice.toKey(file));
        } catch (IOException | RuntimeException exception) {
            this.session.setMessage(this.getTexts().format(EditorText.OPEN_FAILED, exception.getMessage()));
        }
    }

    private void openGameMap(@NotNull MapReference reference) {
        try {
            this.session.startEditing(this.session.getCodec().open(this.shared.getMaps().getCatalog().require(reference)), null);
            this.recentMaps.add(MapChoice.toKey(reference));
        } catch (IOException | RuntimeException exception) {
            this.session.setMessage(this.getTexts().format(EditorText.OPEN_FAILED, exception.getMessage()));
        }
    }

    /**
     * Saves the map into its file; a map that has no file yet asks for a name first ({@link #saveAs}).
     *
     * @return {@code true} if the map was saved, {@code false} otherwise, such as while the name is asked
     */
    boolean save() {
        LocalFile target = this.session.getFile();

        if (target == null) {
            this.saveAs(null);

            return false;
        }

        return this.saveTo(target);
    }

    private boolean saveTo(@NotNull LocalFile target) {
        try {
            this.session.save(target);
            this.session.setMessage(this.getTexts().format(EditorText.SAVED, target.getName()));
            this.recentMaps.add(MapChoice.toKey(target));

            return true;
        } catch (IOException | RuntimeException exception) {
            this.session.setMessage(this.getTexts().format(EditorText.SAVE_FAILED, exception.getMessage()));

            return false;
        }
    }

    /**
     * Asks for a file name in the person's map folder and saves the map there.
     */
    void saveAs() {
        this.saveAs(null);
    }

    /**
     * Asks for a file name in the person's map folder, saves the map there and then runs an action.
     *
     * @param saved runs after the map was saved, or {@code null} for nothing
     */
    private void saveAs(@Nullable Runnable saved) {
        EditorSkin skin = this.getSkin();
        EditorTexts texts = this.getTexts();

        if (skin == null) {
            return;
        }

        List<MapChoice> files = this.listOwnMaps();
        List<ListEntry> ownEntries = new ArrayList<>();

        for (MapChoice found : files) {
            ownEntries.add(ListEntry.of(found.getName(), found.getFileName()));
        }

        EditorDialog dialog = new EditorDialog(skin, this.getStack(), texts.get(EditorText.SAVE_AS), OPEN_WIDTH, OPEN_HEIGHT);
        float contentWidth = dialog.getContent().getWidth();
        float contentHeight = dialog.getContent().getHeight();
        float listWidth = Math.round(contentWidth * LIST_SHARE);
        float captionHeight = skin.getRowHeight() + skin.getGap();
        float fieldHeight = skin.getRowHeight() + skin.of(FIELD_PADDING);

        TextLabel ownCaption = new TextLabel(skin, texts.get(EditorText.OWN_MAPS));
        TextLabel nameCaption = new TextLabel(skin, texts.get(EditorText.FILE_NAME));
        ListView own = new ListView(skin);
        EditorTextField name = new EditorTextField(skin, NAME_LENGTH);
        MapPicture picture = new MapPicture(skin, this.shared, texts);
        LocalFile current = this.session.getFile();

        try {
            name.setText(toMapName(current != null ? current : EditorSession.findFreeFile(this.getMapFolder(), this.session.getMap().getName())));
        } catch (IOException exception) {
            name.setText(this.session.getMap().getName());
        }

        ownCaption.setHeading(true);

        ownCaption.setBounds(0, 0, listWidth, skin.getRowHeight());
        own.setBounds(0, captionHeight, listWidth, contentHeight - captionHeight - fieldHeight - skin.getGap() * 2);
        nameCaption.setBounds(0, contentHeight - fieldHeight, skin.of(LABEL_WIDTH), fieldHeight);
        name.setBounds(skin.of(LABEL_WIDTH), contentHeight - fieldHeight, listWidth - skin.of(LABEL_WIDTH), fieldHeight);
        picture.setBounds(listWidth + skin.getPadding() * 2, 0, contentWidth - listWidth - skin.getPadding() * 2, contentHeight);

        own.setEmptyText(texts.get(EditorText.OPEN_EMPTY));
        own.setEntries(ownEntries);
        own.setOnSelected(index -> {
            name.setText(toMapName(Objects.requireNonNull(files.get(index).getFile())));
            picture.setMap(this.readChoice(files.get(index)));
        });
        picture.setMap(this.readCurrentMap());

        Runnable close = () -> {
            picture.setMap(null);
            dialog.close();
        };
        Runnable save = () -> {
            LocalFile target = EditorSession.toFile(this.getMapFolder(), name.getText());

            close.run();

            if (target.exists() && !target.equals(this.session.getFile())) {
                this.confirmReplace(target, saved);
            } else {
                this.saveThen(target, saved);
            }
        };

        dialog.getContent().add(ownCaption);
        dialog.getContent().add(own);
        dialog.getContent().add(nameCaption);
        dialog.getContent().add(name);
        dialog.getContent().add(picture);

        dialog.setCancelAction(close);
        dialog.addButton(texts.get(EditorText.CANCEL), close, false);
        dialog.addButton(texts.get(EditorText.SAVE), save, true);
        name.setOnEntered(save);

        dialog.show();
        dialog.setFocused(name);
    }

    private void saveThen(@NotNull LocalFile target, @Nullable Runnable saved) {
        if (this.saveTo(target) && saved != null) {
            saved.run();
        }
    }

    private void confirmReplace(@NotNull LocalFile target, @Nullable Runnable saved) {
        EditorSkin skin = this.getSkin();
        EditorTexts texts = this.getTexts();

        if (skin == null) {
            return;
        }

        EditorDialog dialog = new EditorDialog(skin, this.getStack(), texts.get(EditorText.REPLACE_TITLE), QUESTION_WIDTH, QUESTION_HEIGHT);
        TextLabel question = new TextLabel(skin, texts.format(EditorText.REPLACE_QUESTION, toMapName(target)));

        question.setBounds(0, 0, dialog.getContent().getWidth(), skin.getRowHeight());
        dialog.getContent().add(question);

        dialog.setCancelAction(dialog::close);
        dialog.addButton(texts.get(EditorText.CANCEL), dialog::close, false);
        dialog.addButton(texts.get(EditorText.REPLACE), () -> {
            dialog.close();
            this.saveThen(target, saved);
        }, true);
        dialog.show();
    }

    private @Nullable MapModel readCurrentMap() {
        try {
            return this.session.getCodec().read(this.session.write(), this.session.getMap().getName());
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    /**
     * Goes back to the title after the person chose what to do with unsaved changes.
     */
    void exit() {
        this.confirmDiscard(() -> {
            this.deleteRecovery();
            this.shared.getClient().getScenes().replace(this.title);
        });
    }


    /**
     * Shows the results of the map checks.
     */
    void showChecks() {
        EditorSkin skin = this.getSkin();
        EditorTexts texts = this.getTexts();

        if (skin == null) {
            return;
        }

        if (this.session.getMap().getCustomMap() != null) {
            this.showCustomChecks(skin);

            return;
        }

        EditorDialog dialog = new EditorDialog(skin, this.getStack(), texts.get(EditorText.CHECKS_TITLE), MELEE_CHECKS_WIDTH, MELEE_CHECKS_HEIGHT);
        ListView list = new ListView(skin);
        List<ListEntry> entries = new ArrayList<>();
        List<MapChecks.Result> results = MapChecks.check(this.session.getMap());

        for (MapChecks.Result result : results) {
            String state = texts.get(result.isPassed() ? EditorText.CHECK_PASSED : EditorText.CHECK_FAILED);
            String detail = result.getDetail(texts);
            String text = detail.equals(state) ? texts.get(result.getName()) : texts.get(result.getName()) + " - " + detail;

            entries.add(new ListEntry(text, state,
                                      result.isPassed() ? null : "warning", result.isPassed() ? EditorSkin.TEXT : EditorSkin.ACCENT, false));
        }

        list.setEntries(entries);
        list.setOnSelected(index -> {
            float[] place = results.get(index).getPlace();
            EditorWorkspace current = this.workspace;

            if (place != null && current != null) {
                dialog.close();
                current.getMapArea().showPlace(place[0], place[1]);
                this.session.setMessage(entries.get(index).getText());
            }
        });
        list.setBounds(0, 0, dialog.getContent().getWidth(), dialog.getContent().getHeight());

        dialog.getContent().add(list);
        dialog.addButton(texts.get(EditorText.CLOSE), dialog::close, true);
        dialog.show();
    }

    /**
     * Shows the findings of the checks of a custom map; a finding chosen shows what it is about: its trigger, its place or the declarations.
     */
    private void showCustomChecks(@NotNull EditorSkin skin) {
        EditorTexts texts = this.getTexts();
        TriggerWindow window = this.createTriggerWindow();

        if (window == null) {
            return;
        }

        List<CustomMapChecks.Finding> findings = window.checkMap();
        EditorDialog dialog = new EditorDialog(skin, this.getStack(), texts.get(EditorText.CHECKS_TITLE), CHECKS_WIDTH, CHECKS_HEIGHT);
        ListView list = new ListView(skin);
        List<ListEntry> entries = new ArrayList<>();

        for (CustomMapChecks.Finding finding : findings) {
            boolean note = finding.isNote();
            String state = texts.get(note ? EditorText.CHECK_NOTE : EditorText.CHECK_FAILED);

            entries.add(new ListEntry(finding.getText(), state, note ? null : "warning",
                                      note ? EditorSkin.TEXT_SECONDARY : EditorSkin.ACCENT, false).withTooltip(finding.getText()));
        }

        list.setEmptyText(texts.get(EditorText.CHECKS_CLEAN));
        list.setEntries(entries);
        list.setOnSelected(index -> {
            CustomMapChecks.Finding finding = findings.get(index);
            float[] place = finding.getPlace();
            EditorWorkspace current = this.workspace;

            dialog.close();

            if (place != null && current != null && finding.getTrigger() < 0) {
                current.getMapArea().showPlace(place[0], place[1]);
                this.session.setMessage(finding.getText());
            } else if (finding.getTrigger() >= 0) {
                window.showTrigger(finding.getTrigger());
            } else {
                window.showScenario();
            }
        });
        list.setBounds(0, 0, dialog.getContent().getWidth(), dialog.getContent().getHeight());

        dialog.getContent().add(list);
        dialog.addButton(texts.get(EditorText.CLOSE), dialog::close, true);
        dialog.show();
    }

    /**
     * Shows the triggers of the map.
     */
    void showTriggers() {
        TriggerWindow window = this.createTriggerWindow();

        if (window != null) {
            window.show();
        }
    }

    /**
     * Shows the players, forces, variables, counters, named units and texts of a custom map.
     */
    void showScenario() {
        TriggerWindow window = this.createTriggerWindow();

        if (window != null) {
            window.showScenario();
        }
    }

    private @Nullable TriggerWindow createTriggerWindow() {
        EditorSkin skin = this.getSkin();

        if (skin == null) {
            return null;
        }

        TriggerTypeRegistry registry = this.session.getCodec().getFormat().getTriggerTypes();

        return new TriggerWindow(this.shared, skin, this.getStack(), registry, new TriggerHost(this));
    }

    /**
     * Lists what can be picked on the map for a name: the locations, or the named units of a custom map, each with its area.
     */
    private @NotNull Map<@NotNull String, @NotNull WorldArea> listPickChoices(TriggerReferences.@NotNull Target target) {
        EditorMap map = this.session.getMap();
        CustomMapData customMap = map.getCustomMap();
        Map<String, WorldArea> choices = new LinkedHashMap<>();

        switch (target) {
            case LOCATION -> {
                for (RectangleRegion location : map.getLocations()) {
                    choices.put(location.getName(), new WorldArea(location.getLeft(), location.getTop(), location.getRight(), location.getBottom()));
                }
            }
            case NAMED_UNIT -> {
                for (NamedUnit unit : customMap != null ? customMap.getNamedUnits() : List.<NamedUnit>of()) {
                    choices.put(unit.getName(), new WorldArea(unit.getX() - NAMED_UNIT_REACH, unit.getY() - NAMED_UNIT_REACH,
                                                              unit.getX() + NAMED_UNIT_REACH, unit.getY() + NAMED_UNIT_REACH));
                }
            }
            default -> {
            }
        }

        return choices;
    }

    /**
     * Lets the person click a location or a named unit on the map, and hands its name on; Escape or a right click ends the pick without one.
     */
    private void pick(TriggerReferences.@NotNull Target target, @NotNull Consumer<@Nullable String> done) {
        EditorWorkspace current = this.workspace;
        Map<String, WorldArea> choices = this.listPickChoices(target);

        if (current == null || choices.isEmpty()) {
            done.accept(null);

            return;
        }

        MapArea area = current.getMapArea();

        this.session.setMessage(this.getTexts().get(target == TriggerReferences.Target.LOCATION ? EditorText.PICK_LOCATION : EditorText.PICK_UNIT));
        area.setStandIn(new PickTool(this.session, choices, name -> {
            area.setStandIn(null);
            this.session.setMessage("");
            done.accept(name);
        }));
    }


    /**
     * Starts a game of the map as it stands, through the loading screen: the person at the start of player 1 and a computer player at each other
     * start, or for a custom map the slots the map gives one person
     * ({@link CustomMapUtils#createSlots(CustomMapData, ControllerKind, Faction)}). The game returns to the editor when it ends.
     */
    void testPlay() {
        EditorTexts texts = this.getTexts();
        EditorMap map = this.session.getMap();
        CustomMapData customMap = map.getCustomMap();
        MapPlayer person = customMap != null ? customMap.findPlayer(SmogfrontGames.PERSON_SLOT) : null;

        if (customMap == null && (findStart(map.getStartLocations(), SmogfrontGames.PERSON_SLOT) == null || map.getStartLocations().size() < 2)) {
            this.session.setMessage(texts.get(EditorText.TEST_NEEDS_STARTS));

            return;
        }

        if (customMap != null && (person == null || !person.getController().isSeatable())) {
            this.session.setMessage(texts.get(EditorText.TEST_NEEDS_PERSON));

            return;
        }

        try {
            byte[] contents = this.session.write();
            MapModel model = this.session.getCodec().read(contents, map.getName());
            MapCatalog catalog = this.shared.getMaps().getCatalog();
            MapReference reference = MapReference.create(model.getName(), contents);

            if (catalog.find(reference) == null) {
                catalog.add(model.getName(), contents, model);
                TEST_MAPS.add(reference);
            }

            this.startGame(reference, model);
        } catch (IOException | RuntimeException exception) {
            this.session.setMessage(texts.format(EditorText.TEST_FAILED, exception.getMessage()));
        }
    }

    private void startGame(@NotNull MapReference reference, @NotNull MapModel model) {
        EditorTexts texts = this.getTexts();
        List<Faction> playable = this.shared.getGames().getPlayableFactions();
        List<Faction> computers = this.shared.getGames().getComputerFactions();
        CustomMapData customMap = model.find(CustomMapData.KEY);

        List<PlayerSlot> players = new ArrayList<>();
        List<LoadingScene.Entrant> entrants = new ArrayList<>();
        List<Integer> startColors = new ArrayList<>();

        if (customMap != null) {
            players.addAll(CustomMapUtils.createSlots(customMap, ControllerKind.HUMAN, playable.getFirst()));
        } else {
            for (StartLocation start : model.getStartLocations()) {
                int slot = start.getSlotIndex();
                boolean person = slot == SmogfrontGames.PERSON_SLOT;

                players.add(new PlayerSlot(slot, person ? ControllerKind.HUMAN : ControllerKind.COMPUTER, Team.NONE, slot,
                                           person ? playable.getFirst() : computers.get(slot % computers.size())));
            }
        }

        for (PlayerSlot player : players) {
            boolean person = player.getControllerKind() == ControllerKind.HUMAN;
            String name = person ? this.shared.getOptions().getPlayerName() : texts.format(EditorText.PLAYER_NUMBER, player.getSlotIndex() + 1);

            entrants.add(new LoadingScene.Entrant(name, player.findFaction(), SetupScene.getColor(player.getColorIndex())));
        }

        for (StartLocation start : model.getStartLocations()) {
            startColors.add(SetupScene.getColor(start.getSlotIndex()));
        }

        long seed = this.shared.getClient().getTime();
        GameSetup setup = this.shared.getGames().createSkirmishSetup(reference, players, ComputerLevelUtils.DEFAULT, seed);
        GameScene game = new GameScene(this.shared, this.editor, new LocalRun(this.shared, setup));

        this.shared.getClient().getScenes().replace(new LoadingScene(this.shared, game, model, entrants, startColors, null));
    }
}
