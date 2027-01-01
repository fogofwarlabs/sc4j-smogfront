package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.PreplacedUnit;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.graphics.TilesetLegend;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariable;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariableScope;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.editor.*;
import org.fogofwarlabs.sc4j.smogfront.editor.item.ItemKind;
import org.fogofwarlabs.sc4j.smogfront.editor.item.MapItem;
import org.fogofwarlabs.sc4j.smogfront.editor.item.UnitItem;
import org.fogofwarlabs.sc4j.smogfront.editor.item.WorldArea;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.GroundTool;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.MapPointer;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.StartTool;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.UnitTool;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.CustomMapEdits;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.TriggerDurationUtils;
import org.fogofwarlabs.sc4j.smogfront.editor.trigger.TriggerReferences;
import org.fogofwarlabs.sc4j.smogfront.map.MapDecal;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.*;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The situations of the scenario task that show the map editor's data: every map of the game opened in the editor and saved back gives the
 * map file the engine writes of the map itself, and the tiles the editor lays from the grounds are the map's own ({@code editor-maps}); a new
 * map painted, placed on, saved and opened again holds what was made, and taking every change back and making it again gives the same map
 * file ({@code editor-new-map}); a custom map with a location, a force, a variable and a trigger with fields is saved and read back by the
 * game's map format, a renamed location is renamed in the trigger, and taking every change back gives the blank map again
 * ({@code editor-custom-map}); a game map's units are selected, moved, copied, pasted, deleted, cut and pasted through the editor's session,
 * and taking every change back gives the opened map again with the selection of each step; the amount of several objects is edited as one
 * step, a half turn symmetry paints and sets starts at the images and repeats moves, edits and deletions of units on their images, and after
 * another map opened the session undoes that map's changes ({@code editor-session}).
 */
final class EditorScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("editor-maps", "editor-new-map", "editor-custom-map", "editor-session");

    private static final int NEW_MAP_SIZE = 64;
    private static final int NEW_MAP_PLAYERS = 2;
    private static final int CELL = 32;
    private static final int BASE_CELLS = 4;
    private static final int HUSK_ALLOY = 3000;

    private static final int POOL_LEFT = 20;
    private static final int POOL_TOP = 24;
    private static final int POOL_SIZE = 6;
    private static final int PLATING_LEFT = 8;
    private static final int PLATING_TOP = 8;
    private static final int PLATING_SIZE = 10;
    private static final int SMOG_LEVEL = 5;

    private static final int GATE_START = 20 * CELL;
    private static final int GATE_END = 24 * CELL;
    private static final int LIVES = 20;

    private static final int SESSION_UNITS = 4;
    private static final float SESSION_REACH = 12 * CELL;
    private static final int MOVE_X = 64;
    private static final int MOVE_Y = 32;
    private static final float PASTE_X = 1024;
    private static final float PASTE_Y = 1536;
    private static final int UNDONE_TO_PASTE = 3;
    private static final int EDITED_AMOUNT = 1234;

    private static final int SYMMETRY_COLUMN = 5;
    private static final int SYMMETRY_ROW = 9;
    private static final int SYMMETRY_START = 12;

    private static final long @NotNull [] TIME_TICKS = {0, 7, 20, 30, 601};

    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;
    private final @NotNull EditorMapCodec codec;
    private final @NotNull EditorTexts texts;

    /**
     * Creates an {@link EditorScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    EditorScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
        this.codec   = new EditorMapCodec(content.getSchema(), maps.getFormat());
        this.texts   = EditorTexts.of(Locale.ENGLISH);
    }


    /**
     * Runs a situation.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     * @throws IllegalStateException    if a map cannot be read or written
     */
    void run(@NotNull String name, @NotNull List<@NotNull String> lines) {
        try {
            switch (name) {
                case "editor-maps" -> this.runMaps(lines);
                case "editor-new-map" -> this.runNewMap(lines);
                case "editor-custom-map" -> this.runCustomMap(lines);
                case "editor-session" -> this.runSession(lines);
                default -> throw Exceptions.newIllegalArgumentException("No editor situation is named {0}.", name);
            }
        } catch (IOException exception) {
            throw Exceptions.newIllegalStateException(exception, "The editor situation {0} failed: {1}", name, exception.getMessage());
        }
    }

    private void runMaps(@NotNull List<@NotNull String> lines) throws IOException {
        for (MapReference reference : this.maps.getCatalog().getReferences()) {
            MapModel map = this.maps.getCatalog().require(reference);
            byte[] written = this.codec.write(map);

            EditorMap edited = this.codec.open(map);
            byte[] saved = this.codec.write(edited);

            MapModel reopened = this.codec.read(saved, map.getName());
            byte[] rewritten = this.codec.write(this.codec.open(reopened));

            int[] tiles = this.countLaidTiles(edited);

            lines.add(map.getName() + ": saved from the editor equal to the engine's map file " + Arrays.equals(written, saved) +
                      ", opened again and saved equal " + Arrays.equals(saved, rewritten) + ", " + saved.length + " bytes; tiles laid again " +
                      "from the grounds equal to the map's " + tiles[0] + " of " + tiles[1]);
            lines.add(map.getName() + ": checks " + this.describeChecks(edited));
        }
    }

    private @NotNull String describeChecks(@NotNull EditorMap map) {
        List<String> results = new ArrayList<>();

        for (MapChecks.Result result : MapChecks.check(map)) {
            results.add(this.texts.get(result.getName()) + " " + (result.isPassed() ? "passed" : "failed") + " (" + result.getDetail(this.texts) +
                        ")");
        }

        return String.join("; ", results);
    }

    private int @NotNull [] countLaidTiles(@NotNull EditorMap map) throws IOException {
        EditorMap laid = this.codec.open(this.codec.build(map));
        int equal = 0;
        int count = 0;

        this.createTiling(laid).layTiles(laid);

        for (int row = 0; row < map.getTileGrid().getRowCount(); row++) {
            for (int column = 0; column < map.getTileGrid().getColumnCount(); column++) {
                equal += laid.getTile(column, row) == map.getTile(column, row) ? 1 : 0;
                count++;
            }
        }

        return new int[]{equal, count};
    }

    private @NotNull GroundTiling createTiling(@NotNull EditorMap map) throws IOException {
        TilesetLegend legend = this.content.getPack().load(ResourceTypes.TILESET_LEGEND, ResourceKey.of(map.getTilesetName()));

        return new GroundTiling(legend, BlankMapUtils.SUNKEN_GROUND, map.getTileGrid());
    }

    private void runNewMap(@NotNull List<@NotNull String> lines) throws IOException {
        EditorMap map = BlankMapUtils.create(this.codec, "Editor Test", BlankMapUtils.TILESETS.getFirst(), NEW_MAP_SIZE, NEW_MAP_PLAYERS);
        GroundTiling tiling = this.createTiling(map);
        EditHistory history = new EditHistory();

        tiling.layTiles(map);
        history.markSaved();

        byte[] blank = this.codec.write(map);

        history.add(this.paint(map, tiling, PLATING_LEFT, PLATING_TOP, PLATING_SIZE, 'p'));
        history.add(this.paint(map, tiling, POOL_LEFT, POOL_TOP, POOL_SIZE, BlankMapUtils.SUNKEN_GROUND));
        history.add(this.paintSmog(map));
        history.add(this.place(map));

        byte[] saved = this.codec.write(map);
        EditorMap reopened = this.codec.open(this.codec.read(saved, map.getName()));
        byte[] resaved = this.codec.write(reopened);

        int undone = 0;

        while (history.undo(map)) {
            undone++;
        }

        byte[] undoneFile = this.codec.write(map);

        while (history.redo(map)) {
            undone--;
        }

        byte[] redoneFile = this.codec.write(map);
        String text = new String(saved, StandardCharsets.UTF_8);

        lines.add("new map " + NEW_MAP_SIZE + "x" + NEW_MAP_SIZE + ": saved " + saved.length + " bytes with " + reopened.getStartLocations().size() +
                  " start locations, " + reopened.getUnits().size() + " units, " + reopened.getDecals().size() + " decals, smog " +
                  text.contains("\"smog\"") + ", decals section " + text.contains("\"decals\"") + "; opened again and saved equal " +
                  Arrays.equals(saved, resaved));
        lines.add("every change taken back equal to the blank map " + Arrays.equals(blank, undoneFile) + ", made again equal to the saved map " +
                  Arrays.equals(saved, redoneFile) + ", changes left " + undone + ", changed since saved " + history.isChanged());
        lines.add("ground at the pool " + reopened.getGround(POOL_LEFT + 1, POOL_TOP + 1) + ", tile " +
                  reopened.getTile(POOL_LEFT + 1, POOL_TOP + 1) + "; at the plating " + reopened.getGround(PLATING_LEFT + 1, PLATING_TOP + 1) +
                  ", tile " + reopened.getTile(PLATING_LEFT + 1, PLATING_TOP + 1));
    }

    private void runSession(@NotNull List<@NotNull String> lines) throws IOException {
        MapReference reference = this.maps.getCatalog().getReferences().getFirst();
        MapModel model = this.maps.getCatalog().require(reference);
        EditorSession session = new EditorSession(this.content, this.codec, this.texts, this.codec.open(model));
        EditorMap map = session.getMap();

        StartLocation start = map.getStartLocations().getFirst();
        WorldArea near = new WorldArea(start.getX() - SESSION_REACH, start.getY() - SESSION_REACH, start.getX() + SESSION_REACH,
                                       start.getY() + SESSION_REACH);

        byte[] opened = session.write();
        List<MapItem> units = new ArrayList<>();

        for (MapItem item : session.findItemsIn(near)) {
            if (item.getKind(map) != ItemKind.START && item.getKind(map) != ItemKind.LOCATION && units.size() < SESSION_UNITS) {
                units.add(item);
            }
        }

        int before = map.getUnits().size();
        float firstX = units.getFirst().getX();
        float firstY = units.getFirst().getY();

        session.select(units);
        session.moveSelection(MOVE_X, MOVE_Y);

        MapItem moved = session.getSelection().getItems().getFirst();
        List<MapItem> movedItems = session.getSelection().getItems();

        session.copySelection();
        session.paste(PASTE_X, PASTE_Y);

        int pasted = map.getUnits().size() - before;
        float[] centre = this.findCentre(session.getSelection().getItems());
        List<MapItem> pastedItems = session.getSelection().getItems();

        session.deleteSelection();

        int afterDelete = map.getUnits().size();

        session.select(movedItems);
        session.cutSelection();

        int afterCut = map.getUnits().size();

        session.paste(PASTE_X, PASTE_Y);

        int afterPaste = map.getUnits().size();
        byte[] edited = session.write();

        int undone = 0;
        boolean pasteSelectionRestored = false;

        while (session.undo()) {
            undone++;

            if (undone == UNDONE_TO_PASTE) {
                pasteSelectionRestored = session.getSelection().getItems().equals(pastedItems);
            }
        }

        byte[] undoneFile = session.write();

        while (session.redo()) {
            undone--;
        }

        lines.add(model.getName() + ": " + units.size() + " units near the first start selected; moved by " + MOVE_X + ", " + MOVE_Y + " to " +
                  (moved.getX() - firstX) + ", " + (moved.getY() - firstY) + "; pasted " + pasted + " centred at " + centre[0] + ", " + centre[1] +
                  "; units " + before + ", after the delete " + afterDelete + ", after the cut " + afterCut + ", after the paste " + afterPaste);
        lines.add("every change taken back equal to the opened map " + Arrays.equals(opened, undoneFile) + ", the pasted units selected again " +
                  pasteSelectionRestored + ", made again equal to the edited map " + Arrays.equals(edited, session.write()) + ", changes left " +
                  undone + ", changed " + session.isChanged());

        this.runSessionEdits(session, units, lines);
    }

    /**
     * Edits the amount of the selected objects at once, paints and places with a half turn symmetry, and opens another map: the history the
     * session undoes is the new map's.
     */
    private void runSessionEdits(@NotNull EditorSession session, @NotNull List<@NotNull MapItem> units, @NotNull List<@NotNull String> lines) throws IOException {
        EditorMap map = session.getMap();
        byte[] before = session.write();
        List<MapItem> stocked = new ArrayList<>();

        for (MapItem item : units) {
            if (item instanceof UnitItem unit && unit.getUnit().findResourceKind() != null) {
                stocked.add(item);
            }
        }

        session.select(stocked);

        boolean edited = session.editSelection(item -> ((UnitItem) item).withAmount(EDITED_AMOUNT));
        int changedAmounts = 0;

        for (MapItem item : session.getSelection().getItems()) {
            changedAmounts += ((UnitItem) item).getUnit().getResourceAmount() == EDITED_AMOUNT ? 1 : 0;
        }

        if (edited) {
            session.undo();
        }

        boolean amountsUndone = Arrays.equals(before, session.write());

        EditHistory former = session.getHistory();
        EditorMap blank = EditorSession.createBlank(this.content, this.codec, "Symmetry Test", BlankMapUtils.TILESETS.getFirst(), NEW_MAP_SIZE,
                                                    NEW_MAP_PLAYERS);

        session.startEditing(blank, null);
        session.getOptions().setSymmetry(Symmetry.HALF_TURN);
        session.getOptions().setPaintMode(PaintMode.BRUSH);
        session.getOptions().setBrushShape(BrushShape.SQUARE);
        session.getOptions().setBrushSize(1);
        session.getOptions().setGround(BlankMapUtils.SUNKEN_GROUND);

        GroundTool ground = new GroundTool(session);
        MapPointer cell = new MapPointer((SYMMETRY_COLUMN + 0.5f) * CELL, (SYMMETRY_ROW + 0.5f) * CELL, 0, 0, 1, false, false);

        ground.press(cell);
        ground.release(cell);

        int imageColumn = NEW_MAP_SIZE - 1 - SYMMETRY_COLUMN;
        int imageRow = NEW_MAP_SIZE - 1 - SYMMETRY_ROW;
        boolean painted = blank.getGround(SYMMETRY_COLUMN, SYMMETRY_ROW) == BlankMapUtils.SUNKEN_GROUND &&
                          blank.getGround(imageColumn, imageRow) == BlankMapUtils.SUNKEN_GROUND;

        StartTool starts = new StartTool(session);

        session.getOptions().setPlayer(0);
        starts.press(new MapPointer(SYMMETRY_START * CELL, SYMMETRY_START * CELL, 0, 0, 1, false, false));

        StartLocation second = blank.getStartLocations().size() == NEW_MAP_PLAYERS ? blank.getStartLocations().get(1) : null;
        boolean canUndo = session.canUndo();

        session.undo();
        session.undo();

        boolean bothUndone = !session.isChanged();
        String mirrored = this.checkMirroredEdits(session);

        lines.add("amount of " + stocked.size() + " selected objects edited at once: " + changedAmounts + " changed, one undo gives the map back " +
                  amountsUndone);
        lines.add("half turn: painted cell " + SYMMETRY_COLUMN + ", " + SYMMETRY_ROW + " and its image " + imageColumn + ", " + imageRow + " " +
                  painted + "; start 1 set at " + SYMMETRY_START + ", " + SYMMETRY_START + " cells gives start 2 at " +
                  (second != null ? second.getX() / CELL + ", " + second.getY() / CELL : "none") + "; after another map opened the session " +
                  "undoes it " + canUndo + ", new history " + (former != session.getHistory()) + ", both changes undone " + bothUndone);
        lines.add(mirrored);

        StringBuilder times = new StringBuilder("times in seconds:");
        boolean kept = true;

        for (long ticks : TIME_TICKS) {
            String shown = TriggerDurationUtils.format(ticks);
            Long read = TriggerDurationUtils.parse(shown);

            times.append(' ').append(ticks).append(" ticks ").append(shown);
            kept &= read != null && read == ticks;
        }

        lines.add(times + "; each read back to the same ticks " + kept + ", 0.33 seconds refused " + (TriggerDurationUtils.parse("0.33") == null));
    }

    /**
     * Places a unit with a half turn symmetry, which places its image too, and moves, edits and deletes the unit alone: each step changes the
     * image the same way and is one step of the history.
     */
    private @NotNull String checkMirroredEdits(@NotNull EditorSession session) {
        EditorMap map = session.getMap();
        UnitTool units = UnitTool.createUnits(session);
        MapPointer place = new MapPointer(SYMMETRY_START * CELL, SYMMETRY_START * CELL, 0, 0, 1, false, false);
        UnitType warden = this.findUnitType("warden");

        session.getOptions().setPlayer(0);
        session.getOptions().setUnitType(warden);
        units.press(place);
        units.release(place);

        int placed = map.getUnits().size();
        MapItem first = session.listItems().stream().filter(item -> item instanceof UnitItem unit && unit.getUnit().getType() == warden &&
                                                                    unit.getUnit().getX() < map.getTileGrid().getColumnCount() * CELL / 2)
                               .findFirst().orElseThrow();

        session.select(List.of(first));
        session.moveSelection(CELL, 0);

        int[] moved = this.findWardenColumns(map, warden);

        UnitType bulwark = this.findUnitType("bulwark");

        session.editSelection(item -> ((UnitItem) item).withType(map, bulwark), MirroredItems.ImageChange.EDIT);

        int edited = (int) map.getUnits().stream().filter(unit -> unit.getType() == bulwark).count();

        session.deleteSelection();

        int deleted = map.getUnits().size();
        boolean undone = session.undo() && map.getUnits().size() == placed;

        session.getOptions().setSymmetry(Symmetry.OFF);

        return "half turn edits: placed " + placed + " wardens, after a move of the first the wardens at " + moved[0] + " and " + moved[1] +
               " cells, type changed on " + edited + ", after the delete " + deleted + ", one undo gives both back " + undone;
    }

    private int @NotNull [] findWardenColumns(@NotNull EditorMap map, @NotNull UnitType warden) {
        List<Integer> columns = new ArrayList<>();

        for (PreplacedUnit unit : map.getUnits()) {
            if (unit.getType() == warden) {
                columns.add(unit.getX() / CELL);
            }
        }

        columns.sort(null);

        return columns.size() == 2 ? new int[]{columns.get(0), columns.get(1)} : new int[]{-1, -1};
    }

    private float @NotNull [] findCentre(@NotNull List<@NotNull MapItem> items) {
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

        return new float[]{(left + right) / 2, (top + bottom) / 2};
    }

    private void runCustomMap(@NotNull List<@NotNull String> lines) throws IOException {
        EditorMap map = BlankMapUtils.create(this.codec, "Custom Test", BlankMapUtils.TILESETS.getFirst(), NEW_MAP_SIZE, NEW_MAP_PLAYERS);
        EditHistory history = new EditHistory();

        this.createTiling(map).layTiles(map);

        byte[] blank = this.codec.write(map);
        MapStateEdit custom = MapStateEdit.start(map);

        MapForce defenders = new MapForce(1, MapText.of("Defenders"), true, true);
        TriggerVariable lives = new TriggerVariable("lives", TriggerVariableScope.GAME, LIVES);
        CustomMapData.Builder declarations = new CustomMapData.Builder().setInfo(CustomMapEdits.createCustomMap(NEW_MAP_PLAYERS).getInfo())
                                                                        .addForce(defenders)
                                                                        .addVariable(lives);

        for (int slot = 0; slot < NEW_MAP_PLAYERS; slot++) {
            declarations.addPlayer(new MapPlayer(slot, slot == 0 ? MapPlayerController.HUMAN : MapPlayerController.COMPUTER, null,
                                                 slot == 0 ? defenders : null, null, MapPlayer.RULES_START_RESOURCES, true));
        }

        map.setCustomMap(declarations.build());
        map.setLocations(List.of(new RectangleRegion("gate", GATE_START, GATE_START, GATE_END, GATE_END)));

        List<Map<String, Object>> triggers = new ArrayList<>(map.getTriggers());
        Map<String, Object> trigger = new LinkedHashMap<>();

        trigger.put("players", "all");
        trigger.put("repeating", true);
        trigger.put("conditions", List.of(Map.of("type", "unit-count", "player", 1L, "comparison", "at-least", "amount", 1L, "location", "gate")));
        trigger.put("actions", List.of(Map.of("type", "set-variable", "variable", "lives", "operation", "subtract", "amount", 1L),
                                       Map.of("type", "display-message", "player", "all", "text", "A unit got through.")));
        triggers.add(trigger);
        map.setTriggers(triggers);

        custom.finish(map);
        history.add(custom);

        byte[] saved = this.codec.write(map);
        MapModel read = this.codec.read(saved, map.getName());
        CustomMapData readData = read.find(CustomMapData.KEY);
        EditorMap reopened = this.codec.open(read);
        byte[] resaved = this.codec.write(reopened);

        MapStateEdit rename = MapStateEdit.start(map);

        map.setLocations(List.of(new RectangleRegion("north gate", GATE_START, GATE_START, GATE_END, GATE_END)));
        new TriggerReferences(this.codec.getFormat().getTriggerTypes()).renameLocationReferences(map, "gate", "north gate");

        rename.finish(map);
        history.add(rename);

        String renamed = new String(this.codec.write(map), StandardCharsets.UTF_8);
        int undone = 0;

        while (history.undo(map)) {
            undone++;
        }

        byte[] blankAgain = this.codec.write(map);

        lines.add("custom map: saved " + saved.length + " bytes, read back as a custom map " + (readData != null && readData.isCustom()) +
                  ", players " + (readData != null ? readData.getPlayers().size() : 0) + ", forces " +
                  (readData != null ? readData.getForces().size() : 0) +
                  ", variables " + (readData != null ? readData.getVariables().size() : 0) + ", locations " + reopened.getLocations().size() +
                  ", triggers " + reopened.getTriggers().size() + "; opened again and saved equal " + Arrays.equals(saved, resaved));
        lines.add("location renamed in the trigger " + renamed.contains("\"location\": \"north gate\"") + ", old name left " +
                  renamed.contains("\"gate\"") + "; " + undone + " changes taken back equal to the blank map " + Arrays.equals(blank, blankAgain));
    }

    private @NotNull CellEdit paint(@NotNull EditorMap map, @NotNull GroundTiling tiling, int left, int top, int size, char ground) {
        CellEdit.Builder edit = new CellEdit.Builder(map);

        for (int row = top; row < top + size; row++) {
            for (int column = left; column < left + size; column++) {
                edit.setGround(column, row, ground);
            }
        }

        tiling.layTiles(edit, left, top, left + size - 1, top + size - 1);

        return edit.build();
    }

    private @NotNull CellEdit paintSmog(@NotNull EditorMap map) {
        CellLayer smog = map.requireLayer(EditorMapCodec.SMOG_LAYER, EditorMapCodec.SMOG_LEVELS);
        CellEdit.Builder edit = new CellEdit.Builder(map);

        for (int row = POOL_TOP - 1; row <= POOL_TOP + POOL_SIZE; row++) {
            for (int column = POOL_LEFT - 1; column <= POOL_LEFT + POOL_SIZE; column++) {
                edit.setValue(smog, column, row, SMOG_LEVEL);
            }
        }

        return edit.build();
    }

    private @NotNull MapStateEdit place(@NotNull EditorMap map) {
        MapStateEdit edit = MapStateEdit.start(map);

        UnitType husk = this.findUnitType("husk");
        UnitType vent = this.findUnitType("vent");
        List<PreplacedUnit> units = new ArrayList<>(map.getUnits());
        int far = (NEW_MAP_SIZE - PLATING_LEFT) * CELL;

        map.setStartLocations(List.of(new StartLocation(0, (PLATING_LEFT + BASE_CELLS) * CELL, (PLATING_TOP + BASE_CELLS) * CELL),
                                      new StartLocation(1, far - BASE_CELLS * CELL, far - BASE_CELLS * CELL)));
        units.add(new PreplacedUnit(husk, map.getNeutralSlot(), BASE_CELLS * CELL, BASE_CELLS * CELL, this.content.getAlloy(), HUSK_ALLOY));
        units.add(new PreplacedUnit(vent, map.getNeutralSlot(), (POOL_LEFT + 2) * CELL, (POOL_TOP - 3) * CELL));
        map.setUnits(units);
        map.setDecals(List.of(new MapDecal(ResourceKey.of("decals/crater-1"), 30 * CELL, 12 * CELL, MapDecal.NATURAL_SCALE)));

        edit.finish(map);

        return edit;
    }

    private @NotNull UnitType findUnitType(@NotNull String name) {
        for (UnitType type : this.content.getUnitTypes()) {
            if (type.getId().getName().equals(name)) {
                return type;
            }
        }

        throw Exceptions.newIllegalStateException("The content has no unit type {0}.", name);
    }
}
