package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.PreplacedUnit;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.DrawUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Describes a map beside its plan: its size in tiles, its number of starts, its stacks and vents that make smog and its resource sites, each
 * on a line of a caption at the left and a value at the right.
 */
public final class MapDetailsUtils {
    /**
     * The height of the details in base units.
     */
    public static final int HEIGHT = 84;

    private static final @NotNull String SIZE_FORMAT = "%d x %d";
    private static final @NotNull String NO_TILESET = "";

    private static final @NotNull List<@NotNull String> SMOG_SOURCES = List.of("stack", "vent");

    private static final int LINE_STEP = 21;
    private static final float SHADOW = 1;

    /**
     * Returns the name of the tileset of a map.
     *
     * @param map the map
     * @return the name of the tileset, or an empty string if the map names none
     */
    public static @NotNull String getTileset(@NotNull MapModel map) {
        StandardMapData data = map.find(StandardMapData.KEY);

        return data != null ? data.getTilesetName() : NO_TILESET;
    }

    /**
     * Counts the persons that can play a map: the start locations of a melee map, the slots a person can take of a custom map.
     *
     * @param map the map
     * @return the number of persons
     */
    public static int countPlayers(@NotNull MapModel map) {
        int count = 0;

        for (StartLocation location : map.getStartLocations()) {
            if (CustomMapUtils.isSeatable(map, location.getSlotIndex())) {
                count++;
            }
        }

        return count;
    }

    /**
     * Returns the size of a map in tiles as a text.
     *
     * @param map the map
     * @return the width and the height
     */
    public static @NotNull String describeSize(@NotNull MapModel map) {
        GridTopology tiles = map.getTerrain().getTileGrid();

        return String.format(SIZE_FORMAT, tiles.getColumnCount(), tiles.getRowCount());
    }

    /**
     * Draws the details of a map.
     *
     * @param canvas the canvas
     * @param skin   the look of the menus
     * @param texts  the game's texts
     * @param scale  the scale of the menus
     * @param map    the map
     * @param left   the left edge
     * @param top    the top edge
     * @param width  the width
     */
    public static void draw(@NotNull Canvas canvas, @NotNull MenuSkin skin, @NotNull GameTexts texts, @NotNull InterfaceScale scale,
                            @NotNull MapModel map, float left, float top, float width) {
        int smogCount = 0;
        int resourceCount = 0;

        for (PreplacedUnit unit : map.getPreplacedUnits()) {
            if (SMOG_SOURCES.contains(unit.getType().getId().getName())) {
                smogCount++;
            }

            if (unit.findResourceKind() != null) {
                resourceCount++;
            }
        }

        String size = describeSize(map);
        List<String> captions = List.of(texts.get(GameText.MAP_SIZE), texts.get(GameText.MAP_STARTS), texts.get(GameText.MAP_SMOG_SOURCES),
                                        texts.get(GameText.MAP_RESOURCE_SITES));
        List<String> values = List.of(size, Integer.toString(map.getStartLocations().size()), Integer.toString(smogCount),
                                      Integer.toString(resourceCount));
        Font font = skin.getBodyFont(scale);
        float step = scale.of(LINE_STEP);

        for (int index = 0; index < captions.size(); index++) {
            float lineTop = top + index * step;

            DrawUtils.drawShadowed(canvas, font, captions.get(index), left, lineTop, SHADOW, PaletteUtils.TEXT_SECONDARY);
            DrawUtils.drawRight(canvas, font, values.get(index), left + width, lineTop, SHADOW, PaletteUtils.TEXT);
        }
    }

    private MapDetailsUtils() {
    }
}
