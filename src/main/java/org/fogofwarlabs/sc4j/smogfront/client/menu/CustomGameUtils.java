package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.smogfront.client.GameScene;
import org.fogofwarlabs.sc4j.smogfront.client.SmogfrontClient;
import org.fogofwarlabs.sc4j.smogfront.client.run.LoadingScene;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapPlayer;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapText;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Describes the sides of a game of a custom map with one person and creates its loading screen.
 */
public final class CustomGameUtils {
    /**
     * Creates the loading screen of a game with the sides of its slots.
     *
     * @param shared the shared services of the game's scenes
     * @param game   the scene of the game
     * @param map    the map
     * @param data   the data of the map
     * @param slots  the played slots of the game
     * @return the created {@link LoadingScene} instance
     */
    public static @NotNull LoadingScene createLoadingScene(@NotNull SmogfrontClient shared, @NotNull GameScene game, @NotNull MapModel map,
                                                           @NotNull CustomMapData data, @NotNull List<@NotNull PlayerSlot> slots) {
        List<LoadingScene.Entrant> entrants = new ArrayList<>(slots.size());

        for (PlayerSlot slot : slots) {
            entrants.add(new LoadingScene.Entrant(describeSide(shared, data, slot), slot.findFaction(), SetupScene.getColor(slot.getColorIndex())));
        }

        return new LoadingScene(shared, game, map, entrants, findStartColors(map, slots), null);
    }

    /**
     * Returns the shown name of a side: the name of the person, or the name the map gives the slot.
     *
     * @param shared the shared services of the game's scenes
     * @param data   the data of the map
     * @param slot   the played slot
     * @return the name in the current language
     */
    public static @NotNull String describeSide(@NotNull SmogfrontClient shared, @NotNull CustomMapData data, @NotNull PlayerSlot slot) {
        MapPlayer mapPlayer = data.findPlayer(slot.getSlotIndex());
        MapText name = mapPlayer != null ? mapPlayer.getName() : null;
        GameTexts texts = shared.getTexts();

        if (slot.getControllerKind() == ControllerKind.HUMAN) {
            return shared.getOptions().getPlayerName();
        }

        if (name != null) {
            return name.get(texts.getLanguage().getTag());
        }

        return texts.get(mapPlayer != null && mapPlayer.getController().isSeatable() ? GameText.SEAT_COMPUTER : GameText.CUSTOM_MAP_PLAYER);
    }

    /**
     * Lists the colour of the side at each start location of a map in the map's order.
     *
     * @param map   the map
     * @param slots the played slots of the game
     * @return the packed {@code 0xRRGGBBAA} colours, {@code 0} for a start nobody plays
     */
    public static @NotNull List<@NotNull Integer> findStartColors(@NotNull MapModel map, @NotNull List<@NotNull PlayerSlot> slots) {
        List<Integer> colors = new ArrayList<>();

        for (StartLocation location : map.getStartLocations()) {
            int color = 0;

            for (PlayerSlot slot : slots) {
                if (slot.getSlotIndex() == location.getSlotIndex()) {
                    color = SetupScene.getColor(slot.getColorIndex());
                }
            }

            colors.add(color);
        }

        return colors;
    }

    private CustomGameUtils() {
    }
}
