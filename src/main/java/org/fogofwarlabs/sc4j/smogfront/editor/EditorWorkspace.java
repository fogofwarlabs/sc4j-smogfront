package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.input.Key;
import org.fogofwarlabs.sc4j.engine.client.input.KeyModifier;
import org.fogofwarlabs.sc4j.engine.client.input.PointerButton;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.MapPointer;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.MapTool;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Lays out the map editor's workspace over the whole surface: the menu bar with the map's name at its right, the toolbar, the palette of the
 * tool in the left dock, the map in the middle, the minimap and the properties in the right dock, and the status bar. The docks can be hidden
 * and their widths dragged; the map gets the rest.
 * <p>
 * The workspace takes the input before its widgets for the moves of the view that work in every tool: a middle drag moves the view, and space
 * held turns a left drag into a move. After its widgets it takes the editor's keys: the commands with control, the tool keys, Delete, the arrows
 * and Escape, which stops what the tool does, then goes back to the select tool, then empties the selection.
 */
final class EditorWorkspace extends EditorLayer {
    private static final @NotNull String NAME = "map-editor";
    private static final float TITLE_WIDTH = 360;
    private static final float TITLE_DIVISOR = 3;
    private static final float MINIMAP_SHARE = 0.45f;
    private static final float PAN_STEP = 96;
    private static final float PERCENT = 100;

    private static final float CELL_WIDTH = 120;
    private static final float GROUND_WIDTH = 140;
    private static final float SELECTION_WIDTH = 120;
    private static final float ZOOM_WIDTH = 70;

    private static final @NotNull Map<@NotNull Key, @NotNull EditorTool> TOOL_KEYS = Map.ofEntries(Map.entry(Key.S, EditorTool.SELECT),
                                                                                                   Map.entry(Key.G, EditorTool.GROUND),
                                                                                                   Map.entry(Key.M, EditorTool.SMOG),
                                                                                                   Map.entry(Key.U, EditorTool.UNITS),
                                                                                                   Map.entry(Key.O, EditorTool.OBJECTS),
                                                                                                   Map.entry(Key.D, EditorTool.DECALS),
                                                                                                   Map.entry(Key.T, EditorTool.STARTS),
                                                                                                   Map.entry(Key.L, EditorTool.LOCATIONS));

    private final @NotNull EditorSession session;
    private final @NotNull EditorActions actions;
    private final @NotNull Function<@NotNull EditorTool, @NotNull MapTool> tools;

    private final @NotNull MenuBar menuBar;
    private final @NotNull TextLabel title;
    private final @NotNull ToolBar toolBar;

    private final @NotNull MapArea mapArea;
    private final @NotNull Minimap minimap;

    private final @NotNull ItemCatalog catalog;
    private final @NotNull ToolPanel toolPanel;
    private final @NotNull PropertiesPanel properties;

    private final @NotNull Dock leftDock;
    private final @NotNull Dock minimapDock;
    private final @NotNull Dock rightDock;
    private final @NotNull Splitter leftSplitter;
    private final @NotNull Splitter rightSplitter;

    private final @NotNull StatusBar statusBar;

    private boolean spaceHeld;
    private boolean panning;
    private float panX;
    private float panY;

    private @NotNull EditorTool shownTool;

    /**
     * Creates an {@link EditorWorkspace} instance.
     *
     * @param shared  the shared services of the game's scenes
     * @param skin    the skin
     * @param session the session
     * @param actions the commands beyond the map
     * @param tools   gives the tool object of a tool
     * @param view    gives the view of the map
     */
    EditorWorkspace(@NotNull SmogfrontClient shared, @NotNull EditorSkin skin, @NotNull EditorSession session, @NotNull EditorActions actions,
                    @NotNull Function<@NotNull EditorTool, @NotNull MapTool> tools, @NotNull Supplier<@Nullable EditorView> view) {
        super(NAME, skin, false);

        EditorTexts texts = session.getTexts();
        EditorOptions options = session.getOptions();

        this.session = session;
        this.actions = actions;
        this.tools   = tools;

        this.menuBar = new MenuBar(skin, shared.getClient().getLayers());
        this.title   = new TextLabel(skin, "");
        this.toolBar = new ToolBar(skin);

        this.mapArea = new MapArea(skin, session, view, tools, () -> this.spaceHeld);
        this.minimap = new Minimap(skin, session, tileset -> shared.getMenuSkin().findGroundColors(tileset),
                                   this.mapArea::findShownArea, this.mapArea::centerOn);

        this.catalog    = new ItemCatalog(shared, skin, session, view);
        this.toolPanel  = new ToolPanel(shared, skin, session, view, this.catalog, this.mapArea);
        this.properties = new PropertiesPanel(skin, session, this.catalog);

        this.leftDock      = new Dock(skin, "", texts.get(EditorText.HIDE), () -> options.setLeftDockShown(false));
        this.minimapDock   = new Dock(skin, texts.get(EditorText.MINIMAP), texts.get(EditorText.HIDE), () -> options.setMinimapShown(false));
        this.rightDock     = new Dock(skin, texts.get(EditorText.PROPERTIES), texts.get(EditorText.HIDE), () -> options.setRightDockShown(false));
        this.leftSplitter  = new Splitter(skin, distance -> this.resizeDock(true, (float) distance));
        this.rightSplitter = new Splitter(skin, distance -> this.resizeDock(false, (float) -distance));

        this.statusBar = new StatusBar(skin);

        this.spaceHeld = false;
        this.panning   = false;
        this.panX      = 0;
        this.panY      = 0;

        this.shownTool = options.getTool();

        this.setPlacement(Placement.FILL);
        this.setMenuStack(shared.getClient().getLayers());

        this.title.setRightAligned(true);
        this.title.setColor(EditorSkin.TEXT_SECONDARY);

        this.leftDock.setContent(this.toolPanel);
        this.minimapDock.setContent(this.minimap);
        this.rightDock.setContent(this.properties);

        this.addMenus(texts);
        this.addTools(texts);
        this.addStatusFields(texts);

        this.add(this.mapArea);
        this.add(this.leftDock);
        this.add(this.leftSplitter);
        this.add(this.minimapDock);
        this.add(this.rightDock);
        this.add(this.rightSplitter);
        this.add(this.toolBar);
        this.add(this.menuBar);
        this.add(this.title);
        this.add(this.statusBar);

        this.refresh();
    }


    /**
     * @return the map's area
     */
    @NotNull MapArea getMapArea() {
        return this.mapArea;
    }


    private void addMenus(@NotNull EditorTexts texts) {
        EditorSession current = this.session;
        EditorActions commands = this.actions;
        EditorOptions options = current.getOptions();

        this.menuBar.addMenu(texts.get(EditorText.MENU_FILE), () -> List.of(
                MenuItem.of(texts.get(EditorText.NEW), "new", commands::newMap, () -> true),
                MenuItem.of(texts.get(EditorText.OPEN), "open", commands::openMap, () -> true),
                MenuItem.separator(),
                MenuItem.of(texts.get(EditorText.SAVE), "save", commands::save, () -> true),
                MenuItem.of(texts.get(EditorText.SAVE_AS), null, commands::saveAs, () -> true),
                MenuItem.separator(),
                MenuItem.of(texts.get(EditorText.EXIT), null, commands::exit, () -> true)
        ));
        this.menuBar.addMenu(texts.get(EditorText.MENU_EDIT), () -> List.of(
                MenuItem.of(texts.get(EditorText.UNDO), "undo", current::undo, current::canUndo),
                MenuItem.of(texts.get(EditorText.REDO), "redo", current::redo, current::canRedo),
                MenuItem.separator(),
                MenuItem.of(texts.get(EditorText.CUT), null, current::cutSelection, this::hasSelection),
                MenuItem.of(texts.get(EditorText.COPY), null, current::copySelection, this::hasSelection),
                MenuItem.of(texts.get(EditorText.PASTE), null, commands::paste, current::canPaste),
                MenuItem.of(texts.get(EditorText.DUPLICATE), "duplicate", current::duplicateSelection, this::hasSelection),
                MenuItem.of(texts.get(EditorText.DELETE), "remove", current::deleteSelection, this::hasSelection),
                MenuItem.separator(),
                MenuItem.of(texts.get(EditorText.SELECT_ALL), null, current::selectAll, () -> true),
                MenuItem.of(texts.get(EditorText.SELECT_NONE), null, current::clearSelection, this::hasSelection)
        ));
        this.menuBar.addMenu(texts.get(EditorText.MENU_VIEW), () -> {
            List<MenuItem> items = new ArrayList<>();

            for (ViewLayer layer : ViewLayer.values()) {
                items.add(MenuItem.ofSwitch(texts.get(layer.getText()), () -> options.isShown(layer),
                                            () -> options.setShown(layer, !options.isShown(layer))));
            }

            items.add(MenuItem.separator());
            items.add(MenuItem.ofSwitch(texts.get(EditorText.PALETTE), options::isLeftDockShown,
                                        () -> options.setLeftDockShown(!options.isLeftDockShown())));
            items.add(MenuItem.ofSwitch(texts.get(EditorText.MINIMAP), options::isMinimapShown,
                                        () -> options.setMinimapShown(!options.isMinimapShown())));
            items.add(MenuItem.ofSwitch(texts.get(EditorText.PROPERTIES), options::isRightDockShown,
                                        () -> options.setRightDockShown(!options.isRightDockShown())));
            items.add(MenuItem.separator());
            items.add(MenuItem.of(texts.get(EditorText.FIT_MAP), "fit", commands::fitMap, () -> true));
            items.add(MenuItem.of(texts.get(EditorText.ACTUAL_SIZE), null, commands::showActualSize, () -> true));

            return items;
        });
        this.menuBar.addMenu(texts.get(EditorText.MENU_MAP), () -> List.of(
                MenuItem.of(texts.get(EditorText.MAP_PROPERTIES), null, this::showMapProperties, () -> true),
                MenuItem.of(texts.get(EditorText.CHECKS), "checks", commands::showChecks, () -> true)
        ));
        this.menuBar.addMenu(texts.get(EditorText.MENU_SCENARIO), () -> List.of(
                MenuItem.of(texts.get(EditorText.TRIGGERS), "triggers", commands::showTriggers, () -> true),
                MenuItem.separator(),
                MenuItem.of(texts.get(EditorText.SCENARIO_PAGE), "players", commands::showScenario, () -> true)
        ));
        this.menuBar.addMenu(texts.get(EditorText.MENU_TEST), () -> List.of(
                MenuItem.of(texts.get(EditorText.TEST_PLAY), "play", commands::testPlay, () -> true)
        ));
    }

    private boolean hasSelection() {
        return !this.session.getSelection().isEmpty();
    }

    private void showMapProperties() {
        this.session.clearSelection();
        this.session.getOptions().setRightDockShown(true);
    }

    private void addTools(@NotNull EditorTexts texts) {
        EditorSession current = this.session;
        EditorActions commands = this.actions;
        EditorOptions options = current.getOptions();

        this.toolBar.addButton("new", texts.get(EditorText.NEW), commands::newMap, () -> true);
        this.toolBar.addButton("open", texts.get(EditorText.OPEN), commands::openMap, () -> true);
        this.toolBar.addButton("save", texts.get(EditorText.SAVE), commands::save, () -> true);
        this.toolBar.addSeparator();
        this.toolBar.addButton("undo", texts.get(EditorText.UNDO), current::undo, current::canUndo);
        this.toolBar.addButton("redo", texts.get(EditorText.REDO), current::redo, current::canRedo);
        this.toolBar.addSeparator();

        for (EditorTool tool : EditorTool.values()) {
            this.toolBar.addToggle(tool.getIcon(), texts.get(tool.getText()), () -> options.setTool(tool), () -> options.getTool() == tool);
        }

        this.toolBar.addSeparator();
        this.toolBar.addMenu(() -> options.getSymmetry().getIcon(), texts.get(EditorText.SYMMETRY), () -> this.listSymmetries(texts),
                             () -> options.getSymmetry() != Symmetry.OFF);
        this.toolBar.addToggle("grid", texts.get(EditorText.GRID), () -> options.setGrid(!options.isGrid()), options::isGrid);
        this.toolBar.addSeparator();
        this.toolBar.addButton("checks", texts.get(EditorText.CHECKS), commands::showChecks, () -> true);
        this.toolBar.addButton("triggers", texts.get(EditorText.TRIGGERS), commands::showTriggers, () -> true);
        this.toolBar.addButton("play", texts.get(EditorText.TEST_PLAY), commands::testPlay, () -> true);
    }

    private @NotNull List<@NotNull MenuItem> listSymmetries(@NotNull EditorTexts texts) {
        EditorOptions options = this.session.getOptions();
        GridTopology grid = this.session.getMap().getTileGrid();
        List<MenuItem> items = new ArrayList<>();

        for (Symmetry symmetry : Symmetry.values()) {
            boolean usable = symmetry != Symmetry.QUARTER_TURN || grid.getColumnCount() == grid.getRowCount();

            if (usable) {
                items.add(MenuItem.ofSwitch(texts.get(symmetry.getText()), () -> options.getSymmetry() == symmetry,
                                            () -> options.setSymmetry(symmetry)));
            }
        }

        return items;
    }

    private void addStatusFields(@NotNull EditorTexts texts) {
        this.statusBar.addField(() -> {
            MapPointer pointer = this.mapArea.findPointer();
            EditorMap map = this.session.getMap();

            if (pointer == null) {
                return "";
            }

            int column = (int) Math.floor(pointer.getWorldX() / map.getTileGrid().getCellWidth());
            int row = (int) Math.floor(pointer.getWorldY() / map.getTileGrid().getCellHeight());

            return texts.format(EditorText.STATUS_CELL, column, row);
        }, CELL_WIDTH);
        this.statusBar.addField(() -> {
            MapPointer pointer = this.mapArea.findPointer();
            EditorMap map = this.session.getMap();

            if (pointer == null) {
                return "";
            }

            int column = (int) Math.floor(pointer.getWorldX() / map.getTileGrid().getCellWidth());
            int row = (int) Math.floor(pointer.getWorldY() / map.getTileGrid().getCellHeight());

            if (column < 0 || row < 0 || column >= map.getTileGrid().getColumnCount() || row >= map.getTileGrid().getRowCount()) {
                return "";
            }

            return texts.getGroundName(map.getTilesetName(), map.getGround(column, row));
        }, GROUND_WIDTH);
        this.statusBar.addField(() -> {
            int count = this.session.getSelection().size();

            return count > 0 ? texts.format(EditorText.SELECTED_COUNT, count) : "";
        }, SELECTION_WIDTH);
        this.statusBar.addField(() -> texts.format(EditorText.PERCENT_VALUE, Math.round(this.mapArea.getZoom() * PERCENT)), ZOOM_WIDTH);
        this.statusBar.addStretchedField(this.session::getMessage);
    }

    private void resizeDock(boolean left, float distance) {
        EditorOptions options = this.session.getOptions();
        float base = distance / this.getSkin().getScale().getValue();

        if (left) {
            options.setLeftDockWidth(options.getLeftDockWidth() + base);
        } else {
            options.setRightDockWidth(options.getRightDockWidth() + base);
        }

        this.placeParts();
    }

    /**
     * Called after the bounds changed: lays the children out.
     */
    @Override
    protected void onBoundsChanged() {
        this.placeParts();
    }

    private void placeParts() {
        EditorSkin skin = this.getSkin();
        EditorOptions options = this.session.getOptions();
        float width = this.getWidth();
        float height = this.getHeight();
        float menuHeight = skin.getMenuBarHeight();
        float toolHeight = skin.getToolBarHeight();
        float statusHeight = skin.getStatusBarHeight();
        float splitter = skin.getSplitter();
        float top = menuHeight + toolHeight;
        float bodyHeight = Math.max(0, height - top - statusHeight);
        float titleWidth = Math.min(skin.of(TITLE_WIDTH), width / TITLE_DIVISOR);
        float left = 0;
        float right = width;
        boolean rightShown = options.isRightDockShown() || options.isMinimapShown();

        this.menuBar.setBounds(0, 0, width, menuHeight);
        this.title.setBounds(width - titleWidth - skin.getPadding(), 0, titleWidth, menuHeight - skin.getLine());
        this.toolBar.setBounds(0, menuHeight, width, toolHeight);
        this.statusBar.setBounds(0, height - statusHeight, width, statusHeight);

        this.leftDock.setVisible(options.isLeftDockShown());
        this.leftSplitter.setVisible(options.isLeftDockShown());

        this.minimapDock.setVisible(options.isMinimapShown());
        this.rightDock.setVisible(options.isRightDockShown());
        this.rightSplitter.setVisible(rightShown);

        if (options.isLeftDockShown()) {
            float dockWidth = Math.round(skin.of(options.getLeftDockWidth()));

            this.leftDock.setBounds(0, top, dockWidth, bodyHeight);
            this.leftSplitter.setBounds(dockWidth, top, splitter, bodyHeight);

            left = dockWidth + splitter;
        }

        if (rightShown) {
            float dockWidth = Math.round(skin.of(options.getRightDockWidth()));
            float minimapHeight = options.isRightDockShown() ? Math.min(dockWidth + skin.getHeaderHeight(), Math.round(bodyHeight * MINIMAP_SHARE))
                                                             : bodyHeight;
            float propertiesTop = options.isMinimapShown() ? top + minimapHeight : top;

            this.minimapDock.setBounds(width - dockWidth, top, dockWidth, minimapHeight);
            this.rightDock.setBounds(width - dockWidth, propertiesTop, dockWidth, Math.max(0, top + bodyHeight - propertiesTop));
            this.rightSplitter.setBounds(width - dockWidth - splitter, top, splitter, bodyHeight);

            right = width - dockWidth - splitter;
        }

        this.mapArea.setBounds(left, top, Math.max(1, right - left), bodyHeight);
    }

    /**
     * Brings the parts that show the session up to date: the dock contents, the title, the dock layout, and stops the former tool when the
     * tool changed.
     */
    void refresh() {
        EditorOptions options = this.session.getOptions();
        EditorTexts texts = this.session.getTexts();
        EditorMap map = this.session.getMap();
        String name = this.session.isChanged() ? texts.format(EditorText.CHANGED, map.getName()) : map.getName();

        if (options.getTool() != this.shownTool) {
            this.tools.apply(this.shownTool).cancel();

            this.shownTool = options.getTool();
        }

        if (this.leftDock.isVisible() != options.isLeftDockShown() || this.rightDock.isVisible() != options.isRightDockShown() ||
            this.minimapDock.isVisible() != options.isMinimapShown()) {
            this.placeParts();
        }

        this.title.setText(name);
        this.leftDock.setTitle(texts.get(options.getTool().getText()));
        this.toolPanel.refresh();
        this.properties.refresh();
    }

    /**
     * Handles an input event whose pointer position is relative to the layer's surface, as every editor layer does. The workspace takes the
     * moves of the view and Escape before its widgets, and its other keys after them.
     *
     * @param event the event
     * @return {@code true} if the layer used the event, {@code false} otherwise
     */
    @Override
    public boolean handleInput(@NotNull InputEvent event) {
        if (this.handleView(event)) {
            return true;
        }

        if (event.getType() == InputEvent.Type.KEY_PRESSED && event.getKey() == Key.ESCAPE && !this.isTakingText()) {
            return this.handleKey(Key.ESCAPE, false, false, false);
        }

        if (super.handleInput(event)) {
            return true;
        }

        if ((event.getType() == InputEvent.Type.KEY_PRESSED || event.getType() == InputEvent.Type.KEY_REPEATED) && !this.isTakingText()) {
            return this.handleKey(event.getKey(), event.isModifierDown(KeyModifier.SHIFT), event.isModifierDown(KeyModifier.CONTROL),
                                  event.getType() == InputEvent.Type.KEY_REPEATED);
        }

        return false;
    }

    /**
     * Takes the moves of the view that work in every tool: the space key and the middle drag.
     */
    private boolean handleView(@NotNull InputEvent event) {
        switch (event.getType()) {
            case KEY_PRESSED, KEY_REPEATED -> {
                if (event.getKey() == Key.SPACE && !this.isTakingText()) {
                    this.spaceHeld = true;

                    return true;
                }
            }
            case KEY_RELEASED -> {
                if (event.getKey() == Key.SPACE) {
                    this.spaceHeld = false;
                }
            }
            case BUTTON_PRESSED -> {
                float x = event.getX() - this.getX();
                float y = event.getY() - this.getY();

                if (event.findButton() == PointerButton.MIDDLE && this.mapArea.isAt(x, y)) {
                    this.panning = true;
                    this.panX    = event.getX();
                    this.panY    = event.getY();

                    return true;
                }
            }
            case POINTER_MOVED -> {
                if (this.panning) {
                    this.mapArea.scrollBy(this.panX - event.getX(), this.panY - event.getY());

                    this.panX = event.getX();
                    this.panY = event.getY();

                    return true;
                }
            }
            case BUTTON_RELEASED -> {
                if (this.panning && event.findButton() == PointerButton.MIDDLE) {
                    this.panning = false;

                    return true;
                }
            }
            default -> {
            }
        }

        return false;
    }

    private boolean handleKey(@NotNull Key key, boolean shift, boolean control, boolean repeated) {
        EditorSession current = this.session;
        MapTool tool = this.mapArea.getTool();

        if (control) {
            return this.handleCommand(key, shift, repeated);
        }

        if (key == Key.ESCAPE) {
            if (tool.isBusy()) {
                tool.cancel();
            } else if (current.getOptions().getTool() != EditorTool.SELECT) {
                current.getOptions().setTool(EditorTool.SELECT);
            } else {
                current.clearSelection();
            }

            return true;
        }

        if (tool.handleKey(key, shift, false)) {
            return true;
        }

        EditorTool chosen = TOOL_KEYS.get(key);

        if (chosen != null && !repeated) {
            current.getOptions().setTool(chosen);

            return true;
        }

        float step = this.getSkin().of(PAN_STEP);

        switch (key) {
            case LEFT -> this.mapArea.scrollBy(-step, 0);
            case RIGHT -> this.mapArea.scrollBy(step, 0);
            case UP -> this.mapArea.scrollBy(0, -step);
            case DOWN -> this.mapArea.scrollBy(0, step);
            case DELETE -> current.deleteSelection();
            case F -> this.mapArea.fitMap();
            default -> {
                return false;
            }
        }

        return true;
    }

    private boolean handleCommand(@NotNull Key key, boolean shift, boolean repeated) {
        EditorSession current = this.session;
        EditorActions commands = this.actions;

        if (repeated && key != Key.Z && key != Key.Y) {
            return false;
        }

        switch (key) {
            case N -> commands.newMap();
            case O -> commands.openMap();
            case S -> {
                if (shift) {
                    commands.saveAs();
                } else {
                    commands.save();
                }
            }
            case Z -> {
                if (shift) {
                    current.redo();
                } else {
                    current.undo();
                }
            }
            case Y -> current.redo();
            case X -> current.cutSelection();
            case C -> current.copySelection();
            case V -> commands.paste();
            case D -> current.duplicateSelection();
            case A -> current.selectAll();
            default -> {
                return false;
            }
        }

        return true;
    }

    /**
     * Draws the layer's widgets in drawing order at the layer's position, then the parts shown over all widgets, in the layer's theme, and, when
     * the pointer has rested on a widget long enough, its tooltip. The workspace first brings its parts up to date.
     *
     * @param canvas the canvas that draws, between its {@link Canvas#begin} and {@link Canvas#end}
     */
    @Override
    public void draw(@NotNull Canvas canvas) {
        this.refresh();
        super.draw(canvas);
    }

    /**
     * Draws the widget itself, without its children: the background of the workspace.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        canvas.fillRectangle(x, y, this.getWidth(), this.getHeight(), EditorSkin.WORKSPACE);
    }


    /**
     * Frees what the workspace uploaded.
     */
    void dispose() {
        this.minimap.close();
        this.menuBar.closeMenu();
    }
}
