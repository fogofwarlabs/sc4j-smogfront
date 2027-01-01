package org.fogofwarlabs.sc4j.smogfront.map;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.engine.content.property.PropertyReadContext;
import org.fogofwarlabs.sc4j.engine.content.type.DataKey;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.format.json.JsonMapSections;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainGrid;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Holds the smog basins of a map ({@link MapModel#find} with {@link #KEY}): the density of the smog that stands on each cell of the tile grid.
 * <p>
 * In a map file they are the section {@value #SECTION} ({@link JsonMapSections}): an object whose {@code rows} hold one text per row of the
 * tile grid with one digit per cell, {@code 0} for no basin up to {@code 9} for a basin full of smog.
 */
public final class SmogBasins {
    /**
     * The key of the basins in a map.
     */
    public static final @NotNull DataKey<SmogBasins> KEY = DataKey.of("smogfront:smog-basins", SmogBasins.class);
    /**
     * The field of a map file that holds the basins.
     */
    public static final @NotNull String SECTION = "smog";

    private static final @NotNull String ROWS_FIELD = "rows";

    private static final char NO_BASIN = '0';
    private static final int BASIN_LEVELS = 9;
    private static final int FULL_BASIN = 255;

    /**
     * Reads the basins of a map file into the map being built.
     *
     * @param value    the parsed JSON value of the section
     * @param location the location of the section, for diagnostics
     * @param terrain  the map's terrain
     * @param map      the builder of the map
     * @param types    resolves the content ids a section names
     * @throws IOException if the rows do not fit the tile grid or hold another character than a digit
     */
    public static void read(@NotNull Object value, @NotNull String location,
                            @NotNull TerrainGrid terrain, MapModel.@NotNull Builder map, @NotNull PropertyReadContext types) throws IOException {
        JsonObjectReader section = JsonObjectReader.of(value, location);
        GridTopology tiles = terrain.getTileGrid();
        List<String> rows = section.getTextList(ROWS_FIELD);
        int columnCount = tiles.getColumnCount();
        byte[] densities = new byte[columnCount * tiles.getRowCount()];

        if (rows.size() != tiles.getRowCount()) {
            throw Exceptions.newIOException("{0}: {1} rows for {2} grid rows.", section.getLocation(ROWS_FIELD), rows.size(), tiles.getRowCount());
        }

        for (int row = 0; row < rows.size(); row++) {
            String text = rows.get(row);

            if (text.length() != columnCount) {
                throw Exceptions.newIOException("{0}: row {1} has {2} cells for {3} grid columns.", section.getLocation(ROWS_FIELD), row,
                                                text.length(), columnCount);
            }

            for (int column = 0; column < columnCount; column++) {
                int level = text.charAt(column) - NO_BASIN;

                if (level < 0 || level > BASIN_LEVELS) {
                    throw Exceptions.newIOException("{0}: row {1} has the character {2}, not a digit.", section.getLocation(ROWS_FIELD), row,
                                                    text.charAt(column));
                }

                densities[row * columnCount + column] = (byte) (level * FULL_BASIN / BASIN_LEVELS);
            }
        }

        map.set(KEY, new SmogBasins(densities, columnCount));
    }

    /**
     * Writes the basins of a map as the section of a map file, each density as its nearest level.
     *
     * @param map the map
     * @return the JSON value of the section, or {@code null} for a map without basins
     */
    public static @Nullable Object write(@NotNull MapModel map) {
        SmogBasins basins = map.find(KEY);

        if (basins == null) {
            return null;
        }

        List<String> rows = new ArrayList<>();

        for (int start = 0; start < basins.densities.length; start += basins.columnCount) {
            StringBuilder text = new StringBuilder(basins.columnCount);

            for (int cell = start; cell < start + basins.columnCount; cell++) {
                text.append((char) (NO_BASIN + Math.round((float) Byte.toUnsignedInt(basins.densities[cell]) * BASIN_LEVELS / FULL_BASIN)));
            }

            rows.add(text.toString());
        }

        return Map.of(ROWS_FIELD, rows);
    }


    private final byte @NotNull [] densities;
    private final int columnCount;

    private SmogBasins(byte @NotNull [] densities, int columnCount) {
        this.densities   = densities;
        this.columnCount = columnCount;
    }

    /**
     * @return a copy of the density of the basin on each cell of the map's tile grid in row order, {@code 0} to {@code 255}, unsigned
     */
    public byte @NotNull [] getDensities() {
        return this.densities.clone();
    }
}
