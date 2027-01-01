package org.fogofwarlabs.sc4j.smogfront.map;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.engine.content.property.PropertyReadContext;
import org.fogofwarlabs.sc4j.engine.content.type.DataKey;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.format.json.JsonMapSections;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainGrid;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds the decals of a map ({@link MapModel#find} with {@link #KEY}) in map order, the order they are drawn in ({@link MapDecal}).
 * <p>
 * In a map file they are the section {@value #SECTION} ({@link JsonMapSections}): an array of objects with {@code picture}, the key of the
 * picture in the pack such as {@code "decals/crater-1"}, {@code x} and {@code y}, the world position of its centre, which lies in a cell of
 * the map, and the optional {@code scale}, the world units per picture pixel in percent ({@value MapDecal#NATURAL_SCALE} by default, at least
 * {@code 1}).
 */
public final class MapDecals {
    /**
     * The key of the decals in a map.
     */
    public static final @NotNull DataKey<MapDecals> KEY = DataKey.of("smogfront:decals", MapDecals.class);
    /**
     * The field of a map file that holds the decals.
     */
    public static final @NotNull String SECTION = "decals";

    private static final @NotNull String PICTURE_FIELD = "picture";
    private static final @NotNull String X_FIELD = "x";
    private static final @NotNull String Y_FIELD = "y";
    private static final @NotNull String SCALE_FIELD = "scale";

    /**
     * Reads the decals of a map file into the map being built.
     *
     * @param value    the parsed JSON value of the section
     * @param location the location of the section, for diagnostics
     * @param terrain  the map's terrain
     * @param map      the builder of the map
     * @param types    resolves the content ids a section names
     * @throws IOException if the section is not an array of decals, a picture key is invalid, a position lies in no cell or a scale is below 1
     */
    public static void read(@NotNull Object value, @NotNull String location,
                            @NotNull TerrainGrid terrain, MapModel.@NotNull Builder map, @NotNull PropertyReadContext types) throws IOException {
        if (!(value instanceof List<?> elements)) {
            throw Exceptions.newIOException("{0}: expected an array of decals.", location);
        }

        GridTopology tiles = terrain.getTileGrid();
        List<MapDecal> decals = new ArrayList<>(elements.size());

        for (int index = 0; index < elements.size(); index++) {
            JsonObjectReader element = JsonObjectReader.of(elements.get(index), JsonObjectReader.getElementLocation(location, index));
            String picture = element.getText(PICTURE_FIELD);
            int x = element.getInt(X_FIELD);
            int y = element.getInt(Y_FIELD);
            int scale = element.getInt(SCALE_FIELD, MapDecal.NATURAL_SCALE);
            ResourceKey key;

            try {
                key = ResourceKey.of(picture);
            } catch (IllegalArgumentException exception) {
                throw Exceptions.newIOException(exception, "{0}: invalid picture key {1}.", element.getLocation(PICTURE_FIELD), picture);
            }

            if (!tiles.contains(tiles.findColumn(x, y), tiles.findRow(x, y))) {
                throw Exceptions.newIOException("{0}: the position {1},{2} lies in no cell of the map.", element.getLocation(), x, y);
            }

            if (scale < 1) {
                throw Exceptions.newIOException("{0}: the scale {1} is below 1.", element.getLocation(SCALE_FIELD), scale);
            }

            decals.add(new MapDecal(key, x, y, scale));
        }

        map.set(KEY, new MapDecals(decals));
    }

    /**
     * Writes the decals of a map as the section of a map file; the scale of a decal at {@value MapDecal#NATURAL_SCALE} is left out.
     *
     * @param map the map
     * @return the JSON value of the section, or {@code null} for a map without decals
     */
    public static @Nullable Object write(@NotNull MapModel map) {
        MapDecals decals = map.find(KEY);

        if (decals == null || decals.decals.isEmpty()) {
            return null;
        }

        List<Object> elements = new ArrayList<>(decals.decals.size());

        for (MapDecal decal : decals.decals) {
            Map<String, Object> element = new LinkedHashMap<>();

            element.put(PICTURE_FIELD, decal.getPicture().getName());
            element.put(X_FIELD, decal.getX());
            element.put(Y_FIELD, decal.getY());

            if (decal.getScale() != MapDecal.NATURAL_SCALE) {
                element.put(SCALE_FIELD, decal.getScale());
            }

            elements.add(element);
        }

        return elements;
    }


    private final @NotNull List<@NotNull MapDecal> decals;

    /**
     * Creates a {@link MapDecals} instance.
     *
     * @param decals the decals in map order, copied
     */
    public MapDecals(@NotNull List<@NotNull MapDecal> decals) {
        this.decals = List.copyOf(decals);
    }

    /**
     * @return the decals in map order, unmodifiable
     */
    public @NotNull List<@NotNull MapDecal> getDecals() {
        return this.decals;
    }
}
