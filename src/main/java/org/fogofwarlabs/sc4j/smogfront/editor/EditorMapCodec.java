package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.base.json.JsonWriterUtils;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentSchema;
import org.fogofwarlabs.sc4j.engine.content.type.ContentId;
import org.fogofwarlabs.sc4j.engine.content.type.ContentKind;
import org.fogofwarlabs.sc4j.engine.content.type.ContentType;
import org.fogofwarlabs.sc4j.engine.content.type.MovementLayer;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.PreplacedUnit;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.map.format.json.JsonMapWriter;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapTile;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainGrid;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayer;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayerKey;
import org.fogofwarlabs.sc4j.engine.trigger.Trigger;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariable;
import org.fogofwarlabs.sc4j.smogfront.map.MapDecals;
import org.fogofwarlabs.sc4j.smogfront.map.SmogBasins;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapFormat;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes the maps of the editor: turns an engine map model into an {@link EditorMap} and back, and reads and writes map files through
 * the game's map format ({@link CustomMapFormat}), which writes the engine JSON map format ({@link JsonMapWriter}) with the game's sections.
 * <p>
 * The smog basins become the cell layer {@value #SMOG_LAYER} of levels {@code 0} to {@value #SMOG_LEVELS}, the decals the map's decal list and
 * the declarations of a custom map its {@link CustomMapData}. The triggers are kept as the JSON objects the format writes
 * ({@link #write(EditorMap)}).
 */
public final class EditorMapCodec {
    /**
     * The cell layer of the smog basins, the level of a basin in every cell.
     */
    public static final @NotNull String SMOG_LAYER = SmogBasins.SECTION;
    /**
     * The highest level of a smog basin.
     */
    public static final int SMOG_LEVELS = 9;

    private static final @NotNull String SMOG_ROWS_FIELD = "rows";
    private static final char NO_SMOG = '0';

    private static final @NotNull String TRIGGERS_FIELD = "triggers";
    private static final int LINE_WIDTH = 150;

    @SuppressWarnings("unchecked")
    private static @NotNull List<@NotNull Map<@NotNull String, @Nullable Object>> readTriggers(byte @NotNull [] contents, @NotNull String location) throws IOException {
        List<Map<String, Object>> triggers = new ArrayList<>();

        for (Object element : JsonObjectReader.parse(contents, location).getArray(TRIGGERS_FIELD)) {
            triggers.add((Map<String, Object>) element);
        }

        return triggers;
    }

    private static void setTerrain(@NotNull TerrainGrid terrain, @NotNull StandardMapTile tile, int column, int row, int walkDivisions) {
        terrain.setBuildable(column, row, tile.isBuildable());

        for (int walkRow = row * walkDivisions; walkRow < (row + 1) * walkDivisions; walkRow++) {
            for (int walkColumn = column * walkDivisions; walkColumn < (column + 1) * walkDivisions; walkColumn++) {
                terrain.setElevation(walkColumn, walkRow, tile.getElevation());

                for (MovementLayer layer : tile.getPassableLayers()) {
                    terrain.setPassable(layer, walkColumn, walkRow, true);
                }
            }
        }
    }

    private final @NotNull ContentSchema schema;
    private final @NotNull CustomMapFormat format;

    /**
     * Creates an {@link EditorMapCodec} instance.
     *
     * @param schema the content schema the maps name their types in
     * @param format the format of the game's map files
     */
    public EditorMapCodec(@NotNull ContentSchema schema, @NotNull CustomMapFormat format) {
        this.schema = schema;
        this.format = format;
    }

    /**
     * @return the content schema the maps name their types in
     */
    public @NotNull ContentSchema getSchema() {
        return this.schema;
    }

    /**
     * @return the format of the game's map files, with the trigger types of the maps
     */
    public @NotNull CustomMapFormat getFormat() {
        return this.format;
    }


    /**
     * Reads a map file.
     *
     * @param contents the bytes of the file
     * @param location the location of the file, for diagnostics
     * @return the read map
     * @throws IOException if the file is not a valid map
     */
    public @NotNull MapModel read(byte @NotNull [] contents, @NotNull String location) throws IOException {
        return this.format.read(contents, location);
    }

    /**
     * Writes a map file of an edited map: the file the format writes of the map without triggers gets the map's triggers in its
     * {@value #TRIGGERS_FIELD} field, and the format reads it back and writes the read map, so that the file is checked and in the form the
     * format writes.
     *
     * @param map the edited map
     * @return the bytes of the file
     * @throws IOException if the map cannot be built or written, or the written file is not a valid map
     */
    public byte @NotNull [] write(@NotNull EditorMap map) throws IOException {
        byte[] written = this.format.write(this.assemble(map, List.of()));
        JsonObjectReader file = JsonObjectReader.parse(written, map.getName());
        Map<String, Object> root = new LinkedHashMap<>();

        for (Object name : file.getNames()) {
            root.put(String.valueOf(name), file.get(String.valueOf(name)));
        }

        root.put(TRIGGERS_FIELD, new ArrayList<>(map.getTriggers()));

        byte[] contents;

        try {
            contents = JsonWriterUtils.write(root, LINE_WIDTH).getBytes(StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            throw Exceptions.newIOException(exception, "{0}: a trigger is not a JSON value.", map.getName());
        }

        return this.format.write(this.format.read(contents, map.getName()));
    }

    /**
     * Writes a map file of a map model.
     *
     * @param map the map
     * @return the bytes of the file
     * @throws IOException if the format cannot hold the map
     */
    public byte @NotNull [] write(@NotNull MapModel map) throws IOException {
        return this.format.write(map);
    }

    /**
     * Writes triggers in the form of the map file, as the format writes them in a file of an edited map.
     *
     * @param map      the edited map, whose locations the triggers name
     * @param triggers the triggers
     * @return the JSON object of every trigger, in order
     * @throws IOException if the format cannot write a trigger
     */
    public @NotNull List<@NotNull Map<@NotNull String, @Nullable Object>> writeTriggers(@NotNull EditorMap map,
                                                                                        @NotNull List<@NotNull Trigger> triggers) throws IOException {
        return readTriggers(this.format.write(this.assemble(map, triggers)), map.getName());
    }

    /**
     * Turns a map into an edited map.
     *
     * @param model the map, of the engine JSON map format
     * @return the edited map
     * @throws IOException if the map has no data of the format, no single neutral slot or no ground of a cell in its legend
     */
    public @NotNull EditorMap open(@NotNull MapModel model) throws IOException {
        StandardMapData data = model.find(StandardMapData.KEY);
        TerrainGrid terrain = model.getTerrain();
        TerrainLayer grounds = terrain.findLayer(TerrainLayerKey.TILE);
        TerrainLayer tiles = terrain.findLayer(TerrainLayerKey.FINAL_TILE);
        GridTopology tileGrid = terrain.getTileGrid();

        if (data == null || grounds == null || data.getLegend().isEmpty()) {
            throw Exceptions.newIOException("{0}: the map is not a map of the JSON map format.", model.getName());
        }

        if (model.getNeutralSlots().size() != 1) {
            throw Exceptions.newIOException("{0}: the map has {1} neutral slots, not one.", model.getName(), model.getNeutralSlots().size());
        }

        int walkDivisions = terrain.getWalkGrid().getColumnCount() / tileGrid.getColumnCount();
        char firstGround = data.getLegend().keySet().iterator().next();
        EditorMap map = new EditorMap(model.getName(), data.getTilesetName(), tileGrid, walkDivisions,
                                      data.getLegend(), firstGround, model.getNeutralSlots().getFirst());

        for (int row = 0; row < tileGrid.getRowCount(); row++) {
            for (int column = 0; column < tileGrid.getColumnCount(); column++) {
                map.setGround(column, row, (char) grounds.get(column, row));
                map.setTile(column, row, tiles != null ? tiles.get(column, row) : 0);
            }
        }

        map.setStartLocations(model.getStartLocations());
        map.setUnits(model.getPreplacedUnits());
        map.setLocations(data.getLocations());
        map.setTriggers(readTriggers(this.format.write(model), model.getName()));
        map.setCustomMap(model.find(CustomMapData.KEY));

        MapDecals decals = model.find(MapDecals.KEY);

        if (decals != null) {
            map.setDecals(decals.getDecals());
        }

        this.openSmog(model, map);

        return map;
    }

    private void openSmog(@NotNull MapModel model, @NotNull EditorMap map) throws IOException {
        if (!(SmogBasins.write(model) instanceof Map<?, ?> section) || !(section.get(SMOG_ROWS_FIELD) instanceof List<?> rows)) {
            return;
        }

        CellLayer smog = map.requireLayer(SMOG_LAYER, SMOG_LEVELS);

        for (int row = 0; row < rows.size(); row++) {
            String text = String.valueOf(rows.get(row));

            for (int column = 0; column < text.length(); column++) {
                smog.set(column, row, text.charAt(column) - NO_SMOG);
            }
        }
    }

    /**
     * Builds the map model of an edited map, as the format reads the map file of it ({@link #write(EditorMap)}).
     *
     * @param map the edited map
     * @return the built map
     * @throws IOException if the map cannot be built or written, or its file is not a valid map
     */
    public @NotNull MapModel build(@NotNull EditorMap map) throws IOException {
        return this.format.read(this.write(map), map.getName());
    }

    /**
     * Assembles the map model of an edited map with engine triggers: its terrain from the legend entries of its grounds, its resource containers
     * before its other preplaced units, its smog basins, decals and custom map declarations.
     */
    private @NotNull MapModel assemble(@NotNull EditorMap map, @NotNull List<@NotNull Trigger> triggers) throws IOException {
        GridTopology tileGrid = map.getTileGrid();
        TerrainGrid terrain = new TerrainGrid(tileGrid, tileGrid.subdivide(map.getWalkDivisions()));
        TerrainLayer grounds = terrain.addLayer(TerrainLayerKey.TILE);
        TerrainLayer tiles = terrain.addLayer(TerrainLayerKey.FINAL_TILE);

        for (int row = 0; row < tileGrid.getRowCount(); row++) {
            for (int column = 0; column < tileGrid.getColumnCount(); column++) {
                char ground = map.getGround(column, row);

                grounds.set(column, row, ground);
                tiles.set(column, row, map.getTile(column, row));
                setTerrain(terrain, map.getLegend().get(ground), column, row, map.getWalkDivisions());
            }
        }

        CustomMapData customMap = map.getCustomMap();
        List<TriggerVariable> variables = customMap != null ? customMap.getVariables() : List.of();
        MapModel.Builder builder = new MapModel.Builder(map.getName(), terrain);

        builder.addNeutralSlot(map.getNeutralSlot());
        builder.set(StandardMapData.KEY, new StandardMapData(map.getTilesetName(), map.getLegend(), map.getLocations(), variables, triggers));

        for (StartLocation start : map.getStartLocations()) {
            builder.addStartLocation(start);
        }

        for (PreplacedUnit unit : this.orderUnits(map.getUnits())) {
            builder.addPreplacedUnit(unit);
        }

        if (!map.getDecals().isEmpty()) {
            builder.set(MapDecals.KEY, new MapDecals(map.getDecals()));
        }

        Object smog = this.buildSmog(map);

        if (smog != null) {
            SmogBasins.read(smog, SmogBasins.SECTION, terrain, builder, this::resolve);
        }

        if (customMap != null) {
            builder.set(CustomMapData.KEY, customMap);
        }

        return builder.build();
    }

    private @NotNull List<@NotNull PreplacedUnit> orderUnits(@NotNull List<@NotNull PreplacedUnit> units) {
        List<PreplacedUnit> ordered = new ArrayList<>(units.size());

        for (PreplacedUnit unit : units) {
            if (unit.findResourceKind() != null) {
                ordered.add(unit);
            }
        }

        for (PreplacedUnit unit : units) {
            if (unit.findResourceKind() == null) {
                ordered.add(unit);
            }
        }

        return ordered;
    }

    private @Nullable Object buildSmog(@NotNull EditorMap map) {
        CellLayer smog = map.findLayer(SMOG_LAYER);

        if (smog == null || !smog.hasValues()) {
            return null;
        }

        List<String> rows = new ArrayList<>(smog.getRowCount());

        for (int row = 0; row < smog.getRowCount(); row++) {
            StringBuilder text = new StringBuilder(smog.getColumnCount());

            for (int column = 0; column < smog.getColumnCount(); column++) {
                text.append((char) (NO_SMOG + smog.get(column, row)));
            }

            rows.add(text.toString());
        }

        return Map.of(SMOG_ROWS_FIELD, rows);
    }

    private <T extends ContentType> @NotNull T resolve(@NotNull ContentKind<T> kind, @NotNull String text, @NotNull String location) throws IOException {
        ContentId id;
        T type;

        try {
            id   = ContentId.parse(text);
            type = this.schema.getTypes(kind).find(id);
        } catch (IllegalArgumentException exception) {
            throw Exceptions.newIOException(exception, "{0}: invalid {1} id {2}.", location, kind, text);
        }

        if (type == null) {
            throw Exceptions.newIOException("{0}: the content has no {1} {2}.", location, kind, text);
        }

        return type;
    }
}
