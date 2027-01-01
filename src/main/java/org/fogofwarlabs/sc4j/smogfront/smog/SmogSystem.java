package org.fogofwarlabs.sc4j.smogfront.smog;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.content.type.MovementLayer;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.StateHashContributor;
import org.fogofwarlabs.sc4j.engine.state.StateScope;
import org.fogofwarlabs.sc4j.engine.state.snapshot.SnapshotContributor;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotBuffer;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.map.SmogBasins;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Keeps the smog of a game: a density from {@code 0} to {@value #FULL_DENSITY} on each cell of the map's tile grid that spreads from the
 * units that make smog, stands in the basins of the map ({@link SmogBasins}) and is pushed back by the units that clear it, and
 * beside it the sight and weapon range the cleaners add for their owners.
 * <p>
 * Every {@value #UPDATE_INTERVAL} ticks the phase updates the field:
 * <ul>
 *     <li>The reach of each unit that makes smog ({@link DeviceProperties#SMOG_RADIUS}) starts at its smog radius and grows by one cell
 *     width every growth time of its type up to its largest reach, those of the captured kind while a unit captured it
 *     ({@link DeviceProperties#CAPTURE}). A unit that makes no smog (its type makes none, or a complete building seals it,
 *     {@link DeviceSystem#isSealed}) or whose reach is beyond its largest reach loses one cell width every recede time of its type, or its
 *     whole reach if the type has none. The reach is a unit column.</li>
 *     <li>Each complete unit that clears smog ({@link DeviceProperties#CLEAR_RADIUS}) makes the cells whose center lies within its clear
 *     radius clean, adds its clear rate ({@link DeviceProperties#CLEAR_RATE}) to theirs, lowers their floor to its clear floor
 *     ({@link DeviceProperties#CLEAR_FLOOR}), and adds its sight and range bonus ({@link DeviceProperties#SIGHT_BONUS},
 *     {@link DeviceProperties#RANGE_BONUS}) for its owner on them.</li>
 *     <li>The smog of each reach spreads from the cell of its unit over the cells the ground passes that are not clean, and over clean ones
 *     too for a unit whose smog refills ({@link DeviceProperties#SMOG_REFILL}), where it raises their refill to its own, by the distance
 *     between cell centers; it also crosses blocked cells within {@value #SOURCE_REACH} world units of the unit and lies on the first blocked
 *     cell beyond the ground. A cell gets the density {@value #SMOG_DENSITY} at the reach, more inside it and less outside it over
 *     {@value #EDGE_WIDTH} world units, with the reach moved by a fixed offset of the cell of up to {@value #EDGE_NOISE} world units.</li>
 *     <li>The density of a clean cell falls by its clear rate less its refill, not below its floor, or, where the refill is larger, rises by
 *     the difference, at most {@value #RISE_STEP}, up to the density the reaches give it; a clean cell below its floor keeps its density.
 *     Another cell rises to the density the reaches give it by {@value #RISE_STEP} or falls to it by {@value #FALL_STEP}. A cell of a basin also
 *     rises to the density of its basin: by {@value #RISE_STEP} while it is in smog, by {@value #CREEP_STEP} while a neighbour is in smog, by
 *     {@value #SEEP_STEP} in every {@value #SEEP_UPDATES}th update otherwise, so cleared basin smog creeps back from its edge. The first update
 *     sets the densities at once.</li>
 * </ul>
 * The start areas of the map are clean ground for the smog of the map: the smog of the units of the neutral players and of the basins stays
 * below a cap on each cell, nothing within {@value #START_CLEAR_RADIUS} world units of a start location and rising to
 * {@value #FULL_DENSITY} over the next {@value #START_FADE_WIDTH} world units. The smog of the units of the other players has no cap.
 * <p>
 * A cell is in smog from the density {@value #SMOG_DENSITY} ({@link #isSmogCell}); the cells in smog that touch each other form a cloud
 * ({@link #findCloud}).
 * <p>
 * A unit that stands in smog sees the share of its sight range its faction keeps in smog ({@link DeviceProperties#SMOG_SIGHT_SHARE},
 * {@link #getSmogSight}), unless its type ignores the smog ({@link DeviceProperties#IGNORES_SMOG}); the sight bonus of the cleaners of its
 * owner is added where it stands ({@link #getSightRange}), and their range bonus to its weapons ({@link #getWeaponRange}).
 * <p>
 * The densities, the bonuses and whether the field was updated once are part of the state hash and the snapshot; the clouds are found again
 * from the densities. The basins come from the map and are part of the snapshot, and of the state hash once they were changed
 * ({@link #setBasinDensity}). A game without map has no field.
 * <p>
 * Determinism contract: the phase visits the units in pool order and the cells in row order or by ground distance, with integer arithmetic
 * only; the system draws no random value and allocates nothing after it is attached.
 */
public final class SmogSystem implements GameSystem, TickPhase, StateHashContributor, SnapshotContributor {
    /**
     * The key of the smog system of a game.
     */
    public static final @NotNull SystemKey<SmogSystem> KEY = SystemKey.of("smogfront.smog", SmogSystem.class);

    /**
     * The number of ticks between two updates of the field.
     */
    public static final int UPDATE_INTERVAL = 10;
    /**
     * The density of a cell full of smog.
     */
    public static final int FULL_DENSITY = 255;
    /**
     * The density from which a cell is in smog.
     */
    public static final int SMOG_DENSITY = 128;
    /**
     * The most a density rises in one update.
     */
    public static final int RISE_STEP = 8;
    /**
     * The most a density falls in one update outside the cleaners.
     */
    public static final int FALL_STEP = 12;
    /**
     * The density a clean cell loses in one update from one unit that clears smog at the default rate.
     */
    public static final int CLEAN_STEP = DeviceProperties.DEFAULT_CLEAR_RATE;
    /**
     * The most the density of a basin cell out of smog rises in one update while a neighbour is in smog.
     */
    public static final int CREEP_STEP = 3;
    /**
     * The most the density of a basin cell out of smog rises in every {@value #SEEP_UPDATES}th update while no neighbour is in smog.
     */
    public static final int SEEP_STEP = 1;
    /**
     * The number of updates between two rises of a basin cell out of smog without a neighbour in smog.
     */
    public static final int SEEP_UPDATES = 4;
    /**
     * The distance from a start location within which the smog of the map stays away, in world units.
     */
    public static final int START_CLEAR_RADIUS = 512;
    /**
     * The width of the ring beyond the clear radius of a start location over which the smog of the map comes back, in world units.
     */
    public static final int START_FADE_WIDTH = 128;

    private static final int EDGE_WIDTH = 48;
    private static final int EDGE_NOISE = 32;
    private static final int NOISE_SPACING = 4;
    private static final int SOURCE_REACH = 64;
    private static final int REACH_SCALE = 256;
    private static final int DENSITY_MASK = 0xFF;

    private static final int NO_CLOUD = 0;
    private static final int CELL_BITS = 32;
    private static final long CELL_MASK = 0xFFFFFFFFL;

    private static final int HASH_COLUMN_PRIME = 73856093;
    private static final int HASH_ROW_PRIME = 19349663;
    private static final int HASH_MIX_PRIME = 0x45D9F3B;
    private static final int HASH_SHIFT = 16;

    private static final int PERCENT = 100;

    private static final @NotNull ColumnKey<IntColumn> REACH = ColumnKey.ofInt("smogfront.smog.reach", 0, ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The smog system is not attached.");
        }

        return value;
    }

    /**
     * Gives the fixed edge offset of a point of the noise lattice.
     *
     * @return the offset, from {@code -EDGE_NOISE} to {@code EDGE_NOISE} world units
     */
    private static int findLatticeOffset(int column, int row) {
        int value = column * HASH_COLUMN_PRIME ^ row * HASH_ROW_PRIME;

        value = (value ^ value >>> HASH_SHIFT) * HASH_MIX_PRIME;
        value = (value ^ value >>> HASH_SHIFT) & Integer.MAX_VALUE;

        return value % (2 * EDGE_NOISE + 1) - EDGE_NOISE;
    }


    private @Nullable EntityPool<Unit> units;
    private @Nullable TypeTable<UnitType> unitTable;
    private @Nullable TypeTable<Faction> factionTable;
    private @Nullable DeviceSystem devices;
    private @Nullable IntColumn reaches;
    private @Nullable GridTopology grid;

    private byte @NotNull [] density;
    private int @NotNull [] sightBonuses;
    private int @NotNull [] rangeBonuses;
    private boolean started;

    private byte @NotNull [] basins;
    private boolean basinsChanged;
    private int @NotNull [] clouds;
    private int @NotNull [] edgeOffsets;
    private boolean @NotNull [] open;
    private int @NotNull [] mapCaps;

    private boolean @NotNull [] neutralPlayers;

    private int @NotNull [] targets;
    private int @NotNull [] clearRates;
    private int @NotNull [] clearFloors;
    private int @NotNull [] refills;
    private boolean @NotNull [] fed;
    private int @NotNull [] cleanMarks;
    private int cleanMark;

    private int @NotNull [] distances;
    private int @NotNull [] distanceMarks;
    private int distanceMark;
    private long @NotNull [] queue;
    private int queueSize;

    private int @NotNull [] cloudStack;

    private long revision;

    /**
     * Creates a {@link SmogSystem} instance. It keeps no field until it is attached.
     */
    public SmogSystem() {
        this.units        = null;
        this.unitTable    = null;
        this.factionTable = null;
        this.devices      = null;
        this.reaches      = null;
        this.grid         = null;

        this.density      = new byte[0];
        this.sightBonuses = new int[0];
        this.rangeBonuses = new int[0];
        this.started      = false;

        this.basins        = new byte[0];
        this.basinsChanged = false;
        this.clouds        = new int[0];
        this.edgeOffsets   = new int[0];
        this.open          = new boolean[0];
        this.mapCaps       = new int[0];

        this.neutralPlayers = new boolean[0];

        this.targets     = new int[0];
        this.clearRates  = new int[0];
        this.clearFloors = new int[0];
        this.refills     = new int[0];
        this.fed         = new boolean[0];
        this.cleanMarks  = new int[0];
        this.cleanMark   = 0;

        this.distances     = new int[0];
        this.distanceMarks = new int[0];
        this.distanceMark  = 0;
        this.queue         = new long[0];
        this.queueSize     = 0;

        this.cloudStack = new int[0];

        this.revision = 0;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the unit column of the reach of the smog.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, REACH);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Creates the field over the tile grid of the game's terrain, without smog, with the basins of the game's map, the fixed edge offset of
     * each cell, whether the ground passes it and the cap of the smog of the map on it.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        GameTerrain terrain = game.findTerrain();
        GridTopology tiles = terrain != null ? terrain.getTileGrid() : null;
        int cellCount = tiles != null ? tiles.getColumnCount() * tiles.getRowCount() : 0;
        int neighbourCount = tiles != null ? tiles.getNeighbourCount() : 0;
        SmogBasins mapBasins = terrain != null ? game.getMap().find(SmogBasins.KEY) : null;

        this.units        = game.getPool(Unit.KIND);
        this.unitTable    = game.getContent().getTable(UnitType.KIND);
        this.factionTable = game.getContent().getTable(Faction.KIND);
        this.devices      = game.getSystem(DeviceSystem.KEY);
        this.reaches      = this.units.getColumn(REACH);
        this.grid         = tiles;

        this.density      = new byte[cellCount];
        this.sightBonuses = new int[cellCount * game.getPlayerCount()];
        this.rangeBonuses = new int[cellCount * game.getPlayerCount()];
        this.started      = false;

        this.basins        = mapBasins != null ? mapBasins.getDensities() : new byte[cellCount];
        this.basinsChanged = false;
        this.clouds        = new int[cellCount];
        this.edgeOffsets   = new int[cellCount];
        this.open          = new boolean[cellCount];
        this.mapCaps       = new int[cellCount];

        this.neutralPlayers = new boolean[game.getPlayerCount()];

        this.targets     = new int[cellCount];
        this.clearRates  = new int[cellCount];
        this.clearFloors = new int[cellCount];
        this.refills     = new int[cellCount];
        this.fed         = new boolean[cellCount];
        this.cleanMarks  = new int[cellCount];
        this.cleanMark   = 0;

        this.distances     = new int[cellCount];
        this.distanceMarks = new int[cellCount];
        this.distanceMark  = 0;
        this.queue         = new long[cellCount * neighbourCount + 1];
        this.queueSize     = 0;

        this.cloudStack = new int[cellCount];

        for (Player player : game.getPlayers()) {
            PlayerSlot slot = game.findSlot(player);

            this.neutralPlayers[player.getIndex()] = slot != null && slot.getControllerKind() == ControllerKind.NEUTRAL;
        }

        if (terrain != null && tiles != null) {
            this.findCellTraits(terrain, tiles);
            this.findMapCaps(game.findMap(), tiles);
        }

        game.addStateContributor(KEY.getName(), this, StateScope.SHARED);
    }


    /**
     * Returns a number that changes whenever the field may have changed, for a reader that keeps a copy of the field.
     *
     * @return the revision of the field, {@code 0} or more
     */
    public long getRevision() {
        return this.revision;
    }

    /**
     * Returns the density of the smog on a cell of the map's tile grid.
     *
     * @param column the column of the cell
     * @param row    the row of the cell
     * @return the density, {@code 0} to {@value #FULL_DENSITY}, {@code 0} for a cell outside the grid
     */
    public int getDensity(int column, int row) {
        GridTopology tiles = this.grid;

        return tiles != null && tiles.contains(column, row) ? this.density[row * tiles.getColumnCount() + column] & DENSITY_MASK : 0;
    }

    /**
     * Returns the density of the smog at a world position.
     *
     * @param x the world x
     * @param y the world y
     * @return the density of the cell of the position, {@code 0} to {@value #FULL_DENSITY}, {@code 0} outside the map
     */
    public int findDensity(int x, int y) {
        GridTopology tiles = this.grid;

        return tiles != null ? this.getDensity(tiles.findColumn(x, y), tiles.findRow(x, y)) : 0;
    }

    /**
     * Returns the density the map's basin gives a cell of the map's tile grid.
     *
     * @param column the column of the cell
     * @param row    the row of the cell
     * @return the density of the basin, {@code 0} to {@value #FULL_DENSITY}, {@code 0} outside the basins and for a cell outside the grid
     */
    public int getBasinDensity(int column, int row) {
        GridTopology tiles = this.grid;

        return tiles != null && tiles.contains(column, row) ? this.basins[row * tiles.getColumnCount() + column] & DENSITY_MASK : 0;
    }

    /**
     * Sets the density the basins give every cell of the map's tile grid whose center is in a region. The smog of the cells then rises or
     * falls towards it as it does towards the map's basins; the start areas of the map do not lower it.
     *
     * @param region  the region
     * @param density the density of the basin, {@code 0} for no basin up to {@value #FULL_DENSITY}
     */
    public void setBasinDensity(@NotNull WorldRegion region, int density) {
        GridTopology tiles = this.grid;

        if (tiles == null) {
            return;
        }

        byte value = (byte) Math.clamp(density, 0, FULL_DENSITY);

        for (int row = 0; row < tiles.getRowCount(); row++) {
            for (int column = 0; column < tiles.getColumnCount(); column++) {
                if (region.contains(tiles.getCenterX(column, row), tiles.getCenterY(column, row))) {
                    this.basins[row * tiles.getColumnCount() + column] = value;
                }
            }
        }

        this.basinsChanged = true;
        this.revision++;
    }

    /**
     * Sets the density the basins give every cell of a region, as {@link #setBasinDensity} does, and the density of the cells themselves at
     * once.
     *
     * @param region  the region
     * @param density the density, {@code 0} for clear air up to {@value #FULL_DENSITY}
     */
    public void setDensity(@NotNull WorldRegion region, int density) {
        GridTopology tiles = this.grid;

        if (tiles == null) {
            return;
        }

        byte value = (byte) Math.clamp(density, 0, FULL_DENSITY);

        this.setBasinDensity(region, density);

        for (int row = 0; row < tiles.getRowCount(); row++) {
            for (int column = 0; column < tiles.getColumnCount(); column++) {
                if (region.contains(tiles.getCenterX(column, row), tiles.getCenterY(column, row))) {
                    this.density[row * tiles.getColumnCount() + column] = value;
                }
            }
        }

        this.findClouds(tiles);
    }

    /**
     * Checks whether a cell of the map's tile grid is in smog.
     *
     * @param column the column of the cell
     * @param row    the row of the cell
     * @return {@code true} if the cell is on the grid and its density is {@value #SMOG_DENSITY} or more, {@code false} otherwise
     */
    public boolean isSmogCell(int column, int row) {
        return this.getDensity(column, row) >= SMOG_DENSITY;
    }

    /**
     * Checks whether a world position is in smog.
     *
     * @param x the world x
     * @param y the world y
     * @return {@code true} if the position is on the map and its cell is in smog, {@code false} otherwise
     */
    public boolean isSmog(int x, int y) {
        return this.findDensity(x, y) >= SMOG_DENSITY;
    }

    /**
     * Finds the cloud a world position lies in: the cells in smog that touch the cell of the position through other cells in smog.
     *
     * @param x the world x
     * @param y the world y
     * @return the number of the cloud, the same for every cell of it, or {@code 0} if the position is not in smog
     */
    public int findCloud(int x, int y) {
        GridTopology tiles = this.grid;

        if (tiles == null) {
            return NO_CLOUD;
        }

        int column = tiles.findColumn(x, y);
        int row = tiles.findRow(x, y);

        return tiles.contains(column, row) ? this.clouds[row * tiles.getColumnCount() + column] : NO_CLOUD;
    }

    /**
     * Returns the reach of the smog of a unit.
     *
     * @param unit the unit
     * @return the reach in world units, {@code 0} for a unit whose smog has no reach
     * @throws IllegalStateException if the system is not attached
     */
    public int getReach(@NotNull Unit unit) {
        return requireAttached(this.reaches).get(unit.getIndex()) / REACH_SCALE;
    }

    /**
     * Returns the sight range the cleaners of a player add to its units at a world position.
     *
     * @param player the player
     * @param x      the world x
     * @param y      the world y
     * @return the added sight range in world units, {@code 0} away from the cleaners of the player and outside the map
     */
    public int getSightBonus(@NotNull Player player, int x, int y) {
        return this.findBonus(this.sightBonuses, player, x, y);
    }

    /**
     * Returns the weapon range the cleaners of a player add to its units at a world position.
     *
     * @param player the player
     * @param x      the world x
     * @param y      the world y
     * @return the added weapon range in world units, {@code 0} away from the cleaners of the player and outside the map
     */
    public int getRangeBonus(@NotNull Player player, int x, int y) {
        return this.findBonus(this.rangeBonuses, player, x, y);
    }

    /**
     * Returns the sight range a unit of a type keeps in smog: the share of the range its faction keeps
     * ({@link DeviceProperties#SMOG_SIGHT_SHARE}); the range itself for a type without faction.
     *
     * @param type  the type of the unit
     * @param range the sight range of the unit outside the smog, in world units
     * @return the sight range in smog in world units
     * @throws IllegalStateException if the system is not attached
     */
    public int getSmogSight(@NotNull UnitType type, int range) {
        Faction faction = requireAttached(this.unitTable).get(UnitProperties.FACTION, type);

        if (faction == null) {
            return range;
        }

        int share = requireAttached(this.factionTable).get(DeviceProperties.SMOG_SIGHT_SHARE, faction);

        return range * share / PERCENT;
    }

    /**
     * Returns the range within which a unit that stands in or flies over a cloud finds the units in smog of that cloud: its sight range, which
     * already is its sight in smog there ({@link #getSightRange}), and the sight range its type keeps in smog ({@link #getSmogSight}) for a
     * type that ignores the smog ({@link DeviceProperties#IGNORES_SMOG}), which sees over the smog with its whole range.
     *
     * @param type  the type of the unit
     * @param sight the current sight range of the unit, in world units
     * @return the range in world units
     * @throws IllegalStateException if the system is not attached
     */
    public int getCloudSight(@NotNull UnitType type, int sight) {
        return requireAttached(this.unitTable).get(DeviceProperties.IGNORES_SMOG, type) ? this.getSmogSight(type, sight) : sight;
    }

    /**
     * Returns the sight range of a unit where it stands: in smog the sight range its type keeps in smog ({@link #getSmogSight}) unless its type
     * ignores the smog, then with the sight bonus of the cleaners of the unit's owner added.
     *
     * @param unit  the unit
     * @param type  the type of the unit
     * @param range the sight range of the unit before the smog, in world units
     * @return the sight range in world units
     * @throws IllegalStateException if the system is not attached
     */
    public int getSightRange(@NotNull Unit unit, @NotNull UnitType type, int range) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        Player owner = unit.findOwner();
        int x = unit.getPositionX();
        int y = unit.getPositionY();
        int seen = this.isSmog(x, y) && !table.get(DeviceProperties.IGNORES_SMOG, type) ? this.getSmogSight(type, range) : range;

        return owner != null ? seen + this.getSightBonus(owner, x, y) : seen;
    }

    /**
     * Returns the range of a weapon of a unit where it stands: the range with the range bonus of the cleaners of the unit's owner added.
     *
     * @param unit  the unit
     * @param range the range of the weapon before the smog, in world units
     * @return the range in world units
     */
    public int getWeaponRange(@NotNull Unit unit, int range) {
        Player owner = unit.findOwner();

        return owner != null ? range + this.getRangeBonus(owner, unit.getPositionX(), unit.getPositionY()) : range;
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Updates the field in the first tick it runs and then in every tick whose number is a multiple of {@value #UPDATE_INTERVAL}.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        if (this.started && game.getTick() % UPDATE_INTERVAL != 0) {
            return;
        }

        this.update(game.getTick() / UPDATE_INTERVAL % SEEP_UPDATES == 0);
    }

    /**
     * Updates the reaches, the clean cells with the bonuses, the densities and the clouds.
     *
     * @param seeping whether the basin cells without a neighbour in smog rise in this update
     */
    private void update(boolean seeping) {
        EntityPool<Unit> pool = requireAttached(this.units);
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        GridTopology tiles = this.grid;

        if (tiles == null) {
            return;
        }

        int mark = this.advanceCleanMark();

        Arrays.fill(this.targets, 0);
        Arrays.fill(this.clearRates, 0);
        Arrays.fill(this.clearFloors, FULL_DENSITY);
        Arrays.fill(this.refills, 0);
        Arrays.fill(this.sightBonuses, 0);
        Arrays.fill(this.rangeBonuses, 0);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();

            if (type != null) {
                this.updateReach(unit, type, tiles);
            }

            if (type != null && unit.isInWorld() && unit.isComplete() && table.get(DeviceProperties.CLEAR_RADIUS, type) > 0) {
                this.clean(unit, type, tiles, mark);
            }
        }

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            int reach = this.getReach(unit);

            if (reach > 0) {
                this.spread(unit, reach, tiles, mark);
            }
        }

        this.findFedCells(tiles);

        for (int cell = 0; cell < this.density.length; cell++) {
            this.density[cell] = (byte) this.findNextDensity(cell, mark, seeping);
        }

        this.findClouds(tiles);

        this.started = true;
        this.revision++;
    }

    /**
     * Finds the density of a cell after the update: by its clear rate and refill on a clean cell ({@link #findClearedDensity}), else toward the
     * density of the reaches and of the basin.
     */
    private int findNextDensity(int cell, int mark, boolean seeping) {
        int current = this.density[cell] & DENSITY_MASK;
        int target = this.targets[cell];
        int basin = this.basins[cell] & DENSITY_MASK;

        if (this.cleanMarks[cell] == mark) {
            return this.findClearedDensity(cell, current, target);
        }

        if (!this.started) {
            return Math.max(target, basin);
        }

        if (basin > target && basin > current) {
            int step = current >= SMOG_DENSITY ? RISE_STEP : this.fed[cell] ? CREEP_STEP : seeping ? SEEP_STEP : 0;

            return Math.max(Math.min(basin, current + step), Math.min(target, current + RISE_STEP));
        }

        int goal = Math.max(target, basin);

        return goal > current ? Math.min(goal, current + RISE_STEP) : Math.max(goal, current - FALL_STEP);
    }

    /**
     * Finds the density of a clean cell after the update: down by its clear rate less its refill, not below its floor, or up by the
     * difference, at most {@value #RISE_STEP}, to the density of the reaches where the refill is larger.
     */
    private int findClearedDensity(int cell, int current, int target) {
        int change = this.refills[cell] - this.clearRates[cell];
        int floor = this.clearFloors[cell];

        if (change >= 0) {
            return current < target ? Math.min(target, current + Math.min(change, RISE_STEP)) : current;
        }

        return current > floor ? Math.max(floor, current + change) : current;
    }

    /**
     * Marks the cells that have a neighbour in smog before the update.
     */
    private void findFedCells(@NotNull GridTopology tiles) {
        int columnCount = tiles.getColumnCount();

        for (int cell = 0; cell < this.fed.length; cell++) {
            int column = cell % columnCount;
            int row = cell / columnCount;
            boolean fedCell = false;

            for (int neighbour = 0; neighbour < tiles.getNeighbourCount() && !fedCell; neighbour++) {
                int neighbourColumn = tiles.getNeighbourColumn(column, row, neighbour);
                int neighbourRow = tiles.getNeighbourRow(column, row, neighbour);

                fedCell = tiles.contains(neighbourColumn, neighbourRow) &&
                          (this.density[neighbourRow * columnCount + neighbourColumn] & DENSITY_MASK) >= SMOG_DENSITY;
            }

            this.fed[cell] = fedCell;
        }
    }

    /**
     * Moves the reach of the smog of a unit by one update: up to its largest reach while it makes smog, down at its recede time while it
     * makes none or is beyond its largest reach.
     */
    private void updateReach(@NotNull Unit unit, @NotNull UnitType type, @NotNull GridTopology tiles) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        IntColumn column = requireAttached(this.reaches);
        int reach = column.get(unit.getIndex());
        int radius = table.get(DeviceProperties.SMOG_RADIUS, type) * REACH_SCALE;
        int next;

        if (radius <= 0 && reach <= 0) {
            return;
        }

        if (radius <= 0 || requireAttached(this.devices).isSealed(unit)) {
            next = this.recede(type, tiles, reach, 0);
        } else {
            boolean captured = this.isCaptured(unit);
            int freeReach = Math.max(radius, table.get(DeviceProperties.SMOG_REACH, type) * REACH_SCALE);
            int capturedReach = table.get(DeviceProperties.CAPTURED_SMOG_REACH, type) * REACH_SCALE;
            int freeGrowth = table.get(DeviceProperties.SMOG_GROWTH_TIME, type);
            int capturedGrowth = table.get(DeviceProperties.CAPTURED_SMOG_GROWTH_TIME, type);

            int largest = captured && capturedReach > 0 ? Math.max(radius, capturedReach) : freeReach;
            int growth = captured && capturedGrowth > 0 ? capturedGrowth : freeGrowth;
            int current = Math.max(reach, radius);

            if (current > largest) {
                next = this.recede(type, tiles, current, largest);
            } else if (growth > 0) {
                next = Math.min(largest, current + this.findStep(tiles, growth));
            } else {
                next = current;
            }
        }

        if (next != reach) {
            column.set(unit.getIndex(), next);
        }
    }

    /**
     * Shrinks a reach by one update of the recede time of a unit type, not below a floor; to the floor at once if the type has no recede time.
     */
    private int recede(@NotNull UnitType type, @NotNull GridTopology tiles, int reach, int floor) {
        int time = requireAttached(this.unitTable).get(DeviceProperties.SMOG_RECEDE_TIME, type);

        return time > 0 ? Math.max(floor, reach - this.findStep(tiles, time)) : floor;
    }

    /**
     * Finds the change of a reach in one update for a time per cell width, in the fixed point of the reach column.
     */
    private int findStep(@NotNull GridTopology tiles, int time) {
        return (int) ((long) tiles.getCellWidth() * REACH_SCALE * UPDATE_INTERVAL / time);
    }

    /**
     * Checks whether a unit that captures devices holds a unit.
     */
    private boolean isCaptured(@NotNull Unit unit) {
        Unit holder = requireAttached(this.devices).findHolder(unit);
        UnitType holderType = holder != null ? holder.findType() : null;

        return holderType != null && requireAttached(this.unitTable).get(DeviceProperties.CAPTURE, holderType) != null;
    }

    /**
     * Marks the cells whose center lies within the clear radius of a unit clean, adds the unit type's clear rate to theirs, lowers their floor
     * to its clear floor, and raises the bonuses of the unit's owner on them to those of the unit's type.
     */
    private void clean(@NotNull Unit unit, @NotNull UnitType type, @NotNull GridTopology tiles, int mark) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        Player owner = unit.findOwner();

        int radius = table.get(DeviceProperties.CLEAR_RADIUS, type);
        int rate = table.get(DeviceProperties.CLEAR_RATE, type);
        int floor = table.get(DeviceProperties.CLEAR_FLOOR, type);
        int sightBonus = table.get(DeviceProperties.SIGHT_BONUS, type);
        int rangeBonus = table.get(DeviceProperties.RANGE_BONUS, type);

        int x = unit.getPositionX();
        int y = unit.getPositionY();
        int column = tiles.findColumn(x, y);
        int row = tiles.findRow(x, y);

        int columnCount = tiles.getColumnCount();
        int bonusStart = owner != null ? owner.getIndex() * columnCount * tiles.getRowCount() : -1;
        int ringCount = tiles.getRingCount(radius + tiles.getCellWidth() + tiles.getCellHeight());

        for (int distance = 0; distance <= ringCount; distance++) {
            for (int index = 0; index < tiles.getRingCellCount(distance); index++) {
                int ringColumn = tiles.getRingColumn(column, row, distance, index);
                int ringRow = tiles.getRingRow(column, row, distance, index);

                if (!tiles.contains(ringColumn, ringRow) ||
                    !IntegerMathUtils.isWithinDistance(x, y, tiles.getCenterX(ringColumn, ringRow), tiles.getCenterY(ringColumn, ringRow), radius)) {
                    continue;
                }

                int cell = ringRow * columnCount + ringColumn;

                this.cleanMarks[cell]  = mark;
                this.clearRates[cell]  = Math.min(FULL_DENSITY, this.clearRates[cell] + rate);
                this.clearFloors[cell] = Math.min(this.clearFloors[cell], floor);

                if (bonusStart >= 0) {
                    this.sightBonuses[bonusStart + cell] = Math.max(this.sightBonuses[bonusStart + cell], sightBonus);
                    this.rangeBonuses[bonusStart + cell] = Math.max(this.rangeBonuses[bonusStart + cell], rangeBonus);
                }
            }
        }
    }

    /**
     * Spreads the smog of a reach from the cell of its unit by ground distance and raises the target density and the refill of each cell it
     * reaches; the smog of a unit without refill keeps out of clean cells.
     */
    private void spread(@NotNull Unit unit, int reach, @NotNull GridTopology tiles, int mark) {
        Player owner = unit.findOwner();
        UnitType type = unit.findType();
        boolean capped = owner != null && this.neutralPlayers[owner.getIndex()];
        int refill = type != null ? requireAttached(this.unitTable).get(DeviceProperties.SMOG_REFILL, type) : 0;

        int x = unit.getPositionX();
        int y = unit.getPositionY();
        int column = tiles.findColumn(x, y);
        int row = tiles.findRow(x, y);

        if (!tiles.contains(column, row)) {
            return;
        }

        int columnCount = tiles.getColumnCount();
        int limit = reach + EDGE_WIDTH + EDGE_NOISE;
        int distanceMark = this.advanceDistanceMark();
        int start = row * columnCount + column;

        this.queueSize            = 0;
        this.distances[start]     = 0;
        this.distanceMarks[start] = distanceMark;

        this.push(0, start);

        while (this.queueSize > 0) {
            long entry = this.pop();
            int distance = (int) (entry >>> CELL_BITS);
            int cell = (int) (entry & CELL_MASK);

            if (distance > this.distances[cell]) {
                continue;
            }

            this.raiseTarget(cell, reach - distance, capped);
            this.refills[cell] = Math.max(this.refills[cell], refill);

            int cellColumn = cell % columnCount;
            int cellRow = cell / columnCount;
            int cellX = tiles.getCenterX(cellColumn, cellRow);
            int cellY = tiles.getCenterY(cellColumn, cellRow);

            for (int neighbour = 0; neighbour < tiles.getNeighbourCount(); neighbour++) {
                int neighbourColumn = tiles.getNeighbourColumn(cellColumn, cellRow, neighbour);
                int neighbourRow = tiles.getNeighbourRow(cellColumn, cellRow, neighbour);

                if (!tiles.contains(neighbourColumn, neighbourRow)) {
                    continue;
                }

                int next = neighbourRow * columnCount + neighbourColumn;
                int step = IntegerMathUtils.getDistance(cellX, cellY, tiles.getCenterX(neighbourColumn, neighbourRow),
                                                        tiles.getCenterY(neighbourColumn, neighbourRow));
                int nextDistance = distance + step;

                if (this.cleanMarks[next] == mark && refill == 0 || nextDistance > limit ||
                    this.distanceMarks[next] == distanceMark && this.distances[next] <= nextDistance) {
                    continue;
                }

                this.distances[next]     = nextDistance;
                this.distanceMarks[next] = distanceMark;

                if (this.open[next] || nextDistance <= SOURCE_REACH) {
                    this.push(nextDistance, next);
                } else {
                    this.raiseTarget(next, reach - nextDistance, capped);
                    this.refills[next] = Math.max(this.refills[next], refill);
                }
            }
        }
    }

    /**
     * Raises the target density of a cell to that of a margin inside the reach, moved by the cell's edge offset, and not above the cap of the
     * smog of the map on the cell for capped smog.
     */
    private void raiseTarget(int cell, int margin, boolean capped) {
        int target = SMOG_DENSITY + (margin + this.edgeOffsets[cell]) * SMOG_DENSITY / EDGE_WIDTH;
        int limit = capped ? this.mapCaps[cell] : FULL_DENSITY;

        this.targets[cell] = Math.max(this.targets[cell], Math.clamp(target, 0, limit));
    }

    /**
     * Adds an entry to the queue of the spread, ordered by distance and then by cell.
     */
    private void push(int distance, int cell) {
        long entry = (long) distance << CELL_BITS | cell;
        int index = this.queueSize;

        this.queueSize++;

        while (index > 0) {
            int parent = (index - 1) / 2;

            if (this.queue[parent] <= entry) {
                break;
            }

            this.queue[index] = this.queue[parent];

            index = parent;
        }

        this.queue[index] = entry;
    }

    /**
     * Takes the entry with the smallest distance, then the smallest cell, from the queue of the spread.
     */
    private long pop() {
        long first = this.queue[0];

        this.queueSize--;

        long last = this.queue[this.queueSize];
        int index = 0;

        while (true) {
            int child = 2 * index + 1;

            if (child >= this.queueSize) {
                break;
            }

            if (child + 1 < this.queueSize && this.queue[child + 1] < this.queue[child]) {
                child++;
            }

            if (last <= this.queue[child]) {
                break;
            }

            this.queue[index] = this.queue[child];

            index = child;
        }

        this.queue[index] = last;

        return first;
    }

    /**
     * Numbers the clouds: the cells in smog that touch each other through cells in smog get one number, counted from {@code 1} in row order of
     * their first cell.
     */
    private void findClouds(@NotNull GridTopology tiles) {
        int columnCount = tiles.getColumnCount();
        int cloud = NO_CLOUD;

        Arrays.fill(this.clouds, NO_CLOUD);

        for (int cell = 0; cell < this.clouds.length; cell++) {
            if (this.clouds[cell] != NO_CLOUD || (this.density[cell] & DENSITY_MASK) < SMOG_DENSITY) {
                continue;
            }

            int stackSize = 1;

            cloud++;

            this.clouds[cell]  = cloud;
            this.cloudStack[0] = cell;

            while (stackSize > 0) {
                stackSize--;

                int current = this.cloudStack[stackSize];
                int currentColumn = current % columnCount;
                int currentRow = current / columnCount;

                for (int neighbour = 0; neighbour < tiles.getNeighbourCount(); neighbour++) {
                    int neighbourColumn = tiles.getNeighbourColumn(currentColumn, currentRow, neighbour);
                    int neighbourRow = tiles.getNeighbourRow(currentColumn, currentRow, neighbour);

                    if (!tiles.contains(neighbourColumn, neighbourRow)) {
                        continue;
                    }

                    int next = neighbourRow * columnCount + neighbourColumn;

                    if (this.clouds[next] == NO_CLOUD && (this.density[next] & DENSITY_MASK) >= SMOG_DENSITY) {
                        this.clouds[next]          = cloud;
                        this.cloudStack[stackSize] = next;

                        stackSize++;
                    }
                }
            }
        }
    }

    /**
     * Finds the fixed edge offset of every cell, interpolated between the points of a lattice of {@value #NOISE_SPACING} cells, and whether the
     * ground passes the walk cell under the center of every cell.
     */
    private void findCellTraits(@NotNull GameTerrain terrain, @NotNull GridTopology tiles) {
        GridTopology walkCells = terrain.getWalkGrid();
        boolean passabilityKnown = terrain.findPassability(MovementLayer.GROUND) != null;
        int columnCount = tiles.getColumnCount();
        int weightSum = NOISE_SPACING * NOISE_SPACING;

        for (int row = 0; row < tiles.getRowCount(); row++) {
            for (int column = 0; column < columnCount; column++) {
                int latticeColumn = column / NOISE_SPACING;
                int latticeRow = row / NOISE_SPACING;
                int right = column % NOISE_SPACING;
                int down = row % NOISE_SPACING;
                int left = NOISE_SPACING - right;
                int up = NOISE_SPACING - down;

                int offset = findLatticeOffset(latticeColumn, latticeRow) * left * up +
                             findLatticeOffset(latticeColumn + 1, latticeRow) * right * up +
                             findLatticeOffset(latticeColumn, latticeRow + 1) * left * down +
                             findLatticeOffset(latticeColumn + 1, latticeRow + 1) * right * down;

                int centerX = tiles.getCenterX(column, row);
                int centerY = tiles.getCenterY(column, row);
                int walkColumn = walkCells.findColumn(centerX, centerY);
                int walkRow = walkCells.findRow(centerX, centerY);

                int cell = row * columnCount + column;

                this.edgeOffsets[cell] = offset / weightSum;
                this.open[cell]        = !passabilityKnown || walkCells.contains(walkColumn, walkRow) &&
                                                              terrain.isPassable(MovementLayer.GROUND, walkColumn, walkRow);
            }
        }
    }

    /**
     * Finds the cap of the smog of the map on every cell from its distance to the nearest start location of a map, and lowers the basins to
     * it.
     */
    private void findMapCaps(@Nullable MapModel map, @NotNull GridTopology tiles) {
        int columnCount = tiles.getColumnCount();

        for (int row = 0; row < tiles.getRowCount(); row++) {
            for (int column = 0; column < columnCount; column++) {
                int cell = row * columnCount + column;
                int centerX = tiles.getCenterX(column, row);
                int centerY = tiles.getCenterY(column, row);
                int cap = FULL_DENSITY;

                for (StartLocation location : map != null ? map.getStartLocations() : List.<StartLocation>of()) {
                    int distance = IntegerMathUtils.getDistance(centerX, centerY, location.getX(), location.getY());
                    int ring = Math.clamp(distance - START_CLEAR_RADIUS, 0, START_FADE_WIDTH);

                    cap = Math.min(cap, ring * FULL_DENSITY / START_FADE_WIDTH);
                }

                this.mapCaps[cell] = cap;
                this.basins[cell]  = (byte) Math.min(this.basins[cell] & DENSITY_MASK, cap);
            }
        }
    }

    /**
     * Returns the bonus of a player on the cell of a world position in an array of bonuses per player and cell.
     */
    private int findBonus(int @NotNull [] bonuses, @NotNull Player player, int x, int y) {
        GridTopology tiles = this.grid;

        if (tiles == null) {
            return 0;
        }

        int column = tiles.findColumn(x, y);
        int row = tiles.findRow(x, y);
        int cellCount = tiles.getColumnCount() * tiles.getRowCount();

        return tiles.contains(column, row) ? bonuses[player.getIndex() * cellCount + row * tiles.getColumnCount() + column] : 0;
    }

    private int advanceCleanMark() {
        this.cleanMark++;

        if (this.cleanMark == Integer.MAX_VALUE) {
            Arrays.fill(this.cleanMarks, 0);
            this.cleanMark = 1;
        }

        return this.cleanMark;
    }

    private int advanceDistanceMark() {
        this.distanceMark++;

        if (this.distanceMark == Integer.MAX_VALUE) {
            Arrays.fill(this.distanceMarks, 0);
            this.distanceMark = 1;
        }

        return this.distanceMark;
    }


    /**
     * Mixes this part of the simulation state into the hash, as the pass of a scope holds it.
     * <p>
     * Mixes whether the field was updated once, the densities, the bonuses and, once they were changed, the basins.
     *
     * @param hash  the hash being computed
     * @param scope the scope of the pass, {@link StateScope#SHARED} for the shared state hash or {@link StateScope#MACHINE} for the full one
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash, @NotNull StateScope scope) {
        hash.mixBoolean(this.started);
        hash.mixBytes(this.density, 0, this.density.length);
        hash.mixInts(this.sightBonuses, 0, this.sightBonuses.length);
        hash.mixInts(this.rangeBonuses, 0, this.rangeBonuses.length);

        if (this.basinsChanged) {
            hash.mixBytes(this.basins, 0, this.basins.length);
        }
    }

    /**
     * Tests whether this part can write its state concurrently with the other parts of its game that answer {@code true}
     * ({@link StateSnapshotBuffer#capture}). Such a part's {@link #writeSnapshot} only reads, or changes only state that no other part's
     * {@link #writeSnapshot}, {@link StateHashContributor#contributeStateHash} or getter reads, and writes the same values on any thread. It
     * never runs while the game runs a tick or while the same part writes its state for another capture. A part made of other contributors
     * answers for them too ({@link SnapshotContributor#isConcurrentCaptureReady}). A part that answers {@code false} is written alone, after
     * every part before it and before every part after it, as a single writer writes it.
     * <p>
     * Writing reads only this part's own state.
     *
     * @return {@code true}
     */
    @Override
    public boolean canCaptureConcurrently() {
        return true;
    }

    /**
     * Returns the revision of the values this part writes. A capture copies the values of a part from an earlier capture with the same revision
     * ({@link StateSnapshotWriter#writePart}). The revision changes whenever a written value may change, {@link #readSnapshot} included, and never
     * repeats an earlier value.
     *
     * @return the revision of the field ({@link #getRevision()})
     */
    @Override
    public long getSnapshotRevision() {
        return this.revision;
    }

    /**
     * Writes this part of the simulation state.
     * <p>
     * Writes whether the field was updated once, the densities, the bonuses, whether the basins were changed and the basins.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeBoolean(this.started);
        writer.writeBytes(this.density);
        writer.writeInts(this.sightBonuses);
        writer.writeInts(this.rangeBonuses);
        writer.writeBoolean(this.basinsChanged);
        writer.writeBytes(this.basins);
    }

    /**
     * Reads this part of the simulation state back, replacing the current values.
     * <p>
     * Finds the clouds of the densities.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit this part
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        GridTopology tiles = this.grid;

        this.started = reader.readBoolean();
        reader.readBytes(this.density);
        reader.readInts(this.sightBonuses);
        reader.readInts(this.rangeBonuses);
        this.basinsChanged = reader.readBoolean();
        reader.readBytes(this.basins);

        if (tiles != null) {
            this.findClouds(tiles);
        }

        this.revision++;
    }
}
