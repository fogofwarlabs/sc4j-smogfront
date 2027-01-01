package org.fogofwarlabs.sc4j.smogfront.map;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentSchema;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.map.MapCatalog;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.MapSource;
import org.fogofwarlabs.sc4j.engine.map.format.json.JsonMapSections;
import org.fogofwarlabs.sc4j.engine.map.storage.MapFolders;
import org.fogofwarlabs.sc4j.engine.net.lobby.FileMapReceiver;
import org.fogofwarlabs.sc4j.engine.net.lobby.FolderLobbyMaps;
import org.fogofwarlabs.sc4j.engine.net.lobby.LobbyMaps;
import org.fogofwarlabs.sc4j.engine.net.lobby.MapExchange;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayerKey;
import org.fogofwarlabs.sc4j.net.transfer.ByteArrayTransferSource;
import org.fogofwarlabs.sc4j.net.transfer.TransferSource;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.SmogfrontTriggerTypeUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapFormat;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * Holds the maps of the game, files of the engine map format in the game's resources, in an engine {@link MapCatalog}: a game setup names its
 * map by {@link MapReference}, and the game definition takes the catalog as its {@link MapSource}.
 * <p>
 * The maps are also the maps of a network lobby ({@link LobbyMaps}), together with the map files of the game's map folders, through the
 * engine's {@link FolderLobbyMaps}: a map file of the folders is loaded into the catalog once a lobby names it.
 * <p>
 * A map file may hold the smog basins ({@link SmogBasins}) and the decals ({@link MapDecals}) of the map as sections beside the fields of the
 * engine format, and the sections of a custom map ({@link CustomMapFormat}).
 */
public final class SmogfrontMaps implements LobbyMaps {
    /**
     * The resource folder of the maps.
     */
    public static final @NotNull String MAP_ROOT = "smogfront/maps/";

    /**
     * The file names of the maps in the resource folder, in menu order: the maps of two players, then the maps of four, then the map of
     * eight.
     */
    private static final @NotNull List<@NotNull String> MAP_FILES = List.of(
            "ash-basin.json", "sootfall.json", "rustwater-cut.json",
            "pall-crater.json", "crossdrain.json", "bitterfen.json",
            "rimeworks.json"
    );
    /**
     * The custom maps in the resource folder, in menu order.
     */
    private static final @NotNull List<@NotNull String> CUSTOM_MAP_FILES = List.of(
            "last-vent.json", "pall-runner.json", "long-seal.json", "stack-barons.json", "smog-hunt.json"
    );

    /**
     * The file name extension of a map file in the map folders.
     */
    private static final @NotNull String MAP_FILE_EXTENSION = ".json";

    /**
     * Loads the maps from the resources of a class loader over the types of the game's content.
     *
     * @param loader  the class loader of the game's classes and resources
     * @param schema  the content whose unit types and resource kinds the maps name
     * @param folders the game's map folders, which hold the maps received in network lobbies
     * @return the created {@link SmogfrontMaps} instance
     * @throws IOException if a map is missing, is not a valid map of the engine format or has no ground tiles
     */
    public static @NotNull SmogfrontMaps load(@NotNull ClassLoader loader, @NotNull ContentSchema schema,
                                              @NotNull MapFolders folders) throws IOException {
        CustomMapFormat format = new CustomMapFormat(schema, SmogfrontTriggerTypeUtils.createRegistry(), SmogfrontMaps::addSections);
        MapCatalog catalog = new MapCatalog();
        List<String> files = new ArrayList<>(MAP_FILES);

        files.addAll(CUSTOM_MAP_FILES);

        for (String file : files) {
            byte[] contents = readResource(loader, MAP_ROOT + file);
            MapModel map = readMap(format, contents, MAP_ROOT + file);

            catalog.add(map.getName(), contents, map);
        }

        FolderLobbyMaps folderMaps = new FolderLobbyMaps(folders, MAP_FILE_EXTENSION, FolderLobbyMaps.DEFAULT_MAXIMUM_MAP_LENGTH, (map, file) -> {
            byte[] contents = file.readAllBytes();

            catalog.add(map.getName(), contents, readMap(format, contents, map.getName()));
        });

        return new SmogfrontMaps(loader, format, catalog, folderMaps);
    }

    private static byte @NotNull [] readResource(@NotNull ClassLoader loader, @NotNull String resource) throws IOException {
        try (InputStream input = loader.getResourceAsStream(resource)) {
            if (input == null) {
                throw Exceptions.newIOException("The map {0} is missing.", resource);
            }

            return input.readAllBytes();
        }
    }

    /**
     * Adds the sections of a map file beside the fields of the engine format and the sections of custom maps: the smog basins
     * ({@link SmogBasins}) and the decals ({@link MapDecals}).
     */
    private static void addSections(JsonMapSections.@NotNull Builder builder) {
        builder.addSection(SmogBasins.SECTION, SmogBasins::read, SmogBasins::write)
               .addSection(MapDecals.SECTION, MapDecals::read, MapDecals::write);
    }

    /**
     * Reads a map file and checks that it holds the ground picture of every cell, which the game draws.
     */
    private static @NotNull MapModel readMap(@NotNull CustomMapFormat format, byte @NotNull [] contents, @NotNull String location) throws IOException {
        MapModel map = format.read(contents, location);

        if (map.getTerrain().findLayer(TerrainLayerKey.FINAL_TILE) == null) {
            throw Exceptions.newIOException("{0}: the map has no ground tiles.", location);
        }

        return map;
    }


    private final @NotNull ClassLoader loader;
    private final @NotNull CustomMapFormat format;
    private final @NotNull MapCatalog catalog;
    private final @NotNull FolderLobbyMaps files;

    private final @NotNull Set<@NotNull MapReference> missions;

    private SmogfrontMaps(@NotNull ClassLoader loader, @NotNull CustomMapFormat format, @NotNull MapCatalog catalog, @NotNull FolderLobbyMaps files) {
        this.loader  = loader;
        this.format  = format;
        this.catalog = catalog;
        this.files   = files;

        this.missions = Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /**
     * @return the format of the map files, which reads and writes the sections of custom maps and the game's trigger types
     */
    public @NotNull CustomMapFormat getFormat() {
        return this.format;
    }

    /**
     * @return the catalog of the maps, in menu order, with the maps of the missions a person cannot choose ({@link #getReferences()})
     */
    public @NotNull MapCatalog getCatalog() {
        return this.catalog;
    }

    /**
     * @return the references of the maps a person chooses from for a game, in menu order: every map of the catalog but those of the missions
     */
    public @NotNull List<@NotNull MapReference> getReferences() {
        List<MapReference> references = new ArrayList<>(this.catalog.getReferences());

        references.removeAll(this.missions);

        return references;
    }

    /**
     * Returns the maps of {@link #getReferences()} of one kind, in menu order: the maps for melee games, or the custom maps, which bring their
     * own players and triggers ({@link CustomMapUtils#isCustom}).
     *
     * @param custom {@code true} for the custom maps, {@code false} for the maps for melee games
     * @return the references of the maps
     */
    public @NotNull List<@NotNull MapReference> getReferences(boolean custom) {
        List<MapReference> references = new ArrayList<>();

        for (MapReference reference : this.getReferences()) {
            if (CustomMapUtils.isCustom(this.catalog.require(reference)) == custom) {
                references.add(reference);
            }
        }

        return references;
    }


    /**
     * Loads the map of a mission from the resource folder of the maps into the catalog. The map is no map a person chooses for a game
     * ({@link #getReferences()}), but setups and replays find it. A map the catalog has already stays as it is.
     *
     * @param file the file name of the map in the resource folder
     * @return the reference of the map
     * @throws IOException if the map is missing or is not a valid custom map with ground tiles
     */
    public @NotNull MapReference loadMission(@NotNull String file) throws IOException {
        byte[] contents = readResource(this.loader, MAP_ROOT + file);
        MapModel map = readMap(this.format, contents, MAP_ROOT + file);
        MapReference reference = MapReference.create(map.getName(), contents);

        if (!CustomMapUtils.isCustom(map)) {
            throw Exceptions.newIOException("The map {0} is not a custom map.", MAP_ROOT + file);
        }

        for (MapReference known : this.catalog.getReferences()) {
            if (known.isSameMap(reference)) {
                return known;
            }
        }

        MapReference added = this.catalog.add(map.getName(), contents, map);

        this.missions.add(added);

        return added;
    }

    /**
     * Checks whether this machine has a map.
     * <p>
     * A map file of the map folders with the reference's size and digest is loaded and added to the catalog under the reference's name; a file
     * that is no map of the engine format or has no ground tiles does not count.
     *
     * @param map the map reference
     * @return {@code true} if this machine has the reference's map, {@code false} otherwise
     */
    @Override
    public boolean hasMap(@NotNull MapReference map) {
        if (this.catalog.find(map) != null) {
            return true;
        }

        try {
            byte[] contents = this.files.readMap(map);

            if (contents == null) {
                return false;
            }

            this.catalog.add(map.getName(), contents, readMap(this.format, contents, map.getName()));

            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    /**
     * Opens the file contents of a map for the members that miss it ({@link MapExchange}). The lobby reads them while it offers the map and
     * closes the source when the offer ends. The contents must have the reference's size and digest; a member's download of other contents
     * fails.
     * <p>
     * A map of the game's resources is sent from memory, any other from its file in the map folders.
     *
     * @param map the map reference
     * @return the source of the contents of the reference's map, or {@code null} if this machine cannot send it
     * @throws IOException if the map cannot be opened
     */
    @Override
    public @Nullable TransferSource openMap(@NotNull MapReference map) throws IOException {
        byte[] contents = this.catalog.findContents(map);

        return contents != null ? new ByteArrayTransferSource(contents) : this.files.openMap(map);
    }

    /**
     * Creates the receiver a guest receives a missing map into ({@link MapExchange}). The receiver sets how large a map it takes, holds the
     * bytes received so far, and keeps the map once its download is complete and matches the reference's size and digest.
     * <p>
     * The map is received into the map folders ({@link FolderLobbyMaps#createReceiver}); once complete it is loaded as a map of the engine
     * format, added to the catalog and saved.
     *
     * @param map the map reference
     * @return the created {@link FileMapReceiver} instance
     * @throws IOException if the receiver cannot be created
     */
    @Override
    public @NotNull FileMapReceiver createReceiver(@NotNull MapReference map) throws IOException {
        return this.files.createReceiver(map);
    }
}
