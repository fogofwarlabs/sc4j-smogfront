package org.fogofwarlabs.sc4j.smogfront.computer.sight;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.PreplacedUnit;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds what a player knows of a map before it explores it: the start locations, the fields of resource containers and the devices that income
 * buildings stand on or capture. The fields are read from the units the map places; the units themselves are bound once the game has put
 * them down ({@link #bind}), and never is the state of a unit read.
 */
public final class MapKnowledge {
    /**
     * The largest distance between the containers of one field and the start location or first container of the field, in world units.
     */
    private static final int FIELD_REACH = 480;
    /**
     * The largest distance between a unit of the map and the place the map gives it, in world units.
     */
    private static final int PLACE_SLACK = 16;

    private final @NotNull UnitCatalog catalog;

    private final @NotNull List<@NotNull ResourceField> fields;

    private final @NotNull List<@NotNull Unit> siteDevices;
    private final @NotNull List<@NotNull Unit> captureDevices;

    private final @NotNull List<@NotNull StartLocation> startLocations;

    private boolean bound;

    /**
     * Creates a {@link MapKnowledge} instance from the map of a game.
     *
     * @param catalog the catalog of the game's unit types
     * @param game    the game
     */
    public MapKnowledge(@NotNull UnitCatalog catalog, @NotNull Game game) {
        MapModel map = game.findMap();

        this.catalog = catalog;

        this.fields = new ArrayList<>();

        this.siteDevices    = new ArrayList<>();
        this.captureDevices = new ArrayList<>();

        this.startLocations = map != null ? map.getStartLocations() : List.of();

        this.bound = false;

        if (map != null) {
            this.readFields(map);
        }
    }

    /**
     * @return the fields of resource containers of the map, the fields of the start locations first
     */
    public @NotNull List<@NotNull ResourceField> getFields() {
        return this.fields;
    }

    /**
     * @return the devices of the map that income buildings stand on
     */
    public @NotNull List<@NotNull Unit> getSiteDevices() {
        return this.siteDevices;
    }

    /**
     * @return the devices of the map that income buildings capture
     */
    public @NotNull List<@NotNull Unit> getCaptureDevices() {
        return this.captureDevices;
    }

    /**
     * @return the start locations of the map
     */
    public @NotNull List<@NotNull StartLocation> getStartLocations() {
        return this.startLocations;
    }


    /**
     * Binds the containers of the fields and the devices to the units of a game, once; later calls do nothing.
     *
     * @param game the game, with the units of its map put down
     */
    public void bind(@NotNull Game game) {
        TypeTable<UnitType> table = this.catalog.getTable();
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        if (this.bound) {
            return;
        }

        this.bound = true;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();

            if (type == null) {
                continue;
            }

            if (table.has(UnitProperties.TAGS, type, UnitTag.RESOURCE_CONTAINER)) {
                this.bindContainer(pool, unit);
            }

            this.bindDevice(table, unit, type);
        }
    }

    /**
     * Finds the field nearest to a position.
     *
     * @param x the x coordinate of the position
     * @param y the y coordinate of the position
     * @return the field, or {@code null} for a map without fields
     */
    public @Nullable ResourceField findNearestField(int x, int y) {
        ResourceField nearest = null;
        long nearestDistance = Long.MAX_VALUE;

        for (int index = 0; index < this.fields.size(); index++) {
            ResourceField field = this.fields.get(index);
            long distance = IntegerMathUtils.getSquaredDistance(field.getX(), field.getY(), x, y);

            if (distance < nearestDistance) {
                nearest         = field;
                nearestDistance = distance;
            }
        }

        return nearest;
    }


    private void readFields(@NotNull MapModel map) {
        List<PreplacedUnit> containers = new ArrayList<>();
        List<PreplacedUnit> members = new ArrayList<>();

        for (PreplacedUnit unit : map.getPreplacedUnits()) {
            if (this.catalog.getTable().has(UnitProperties.TAGS, unit.getType(), UnitTag.RESOURCE_CONTAINER)) {
                containers.add(unit);
            }
        }

        for (int index = 0; index < this.startLocations.size(); index++) {
            StartLocation start = this.startLocations.get(index);

            this.takeMembers(containers, members, start.getX(), start.getY());

            if (!members.isEmpty()) {
                ResourceField field = this.createField(members, start.getSlotIndex());

                field.setHallSite(start.getX(), start.getY());

                this.fields.add(field);
            }
        }

        while (!containers.isEmpty()) {
            PreplacedUnit first = containers.get(0);

            this.takeMembers(containers, members, first.getX(), first.getY());
            this.fields.add(this.createField(members, ResourceField.NO_SLOT));
        }
    }

    private void takeMembers(@NotNull List<@NotNull PreplacedUnit> containers, @NotNull List<@NotNull PreplacedUnit> members, int x, int y) {
        members.clear();

        for (int index = containers.size() - 1; index >= 0; index--) {
            PreplacedUnit unit = containers.get(index);

            if (IntegerMathUtils.isWithinDistance(unit.getX(), unit.getY(), x, y, FIELD_REACH)) {
                members.add(containers.remove(index));
            }
        }
    }

    private @NotNull ResourceField createField(@NotNull List<@NotNull PreplacedUnit> members, int startSlot) {
        int[] xs = new int[members.size()];
        int[] ys = new int[members.size()];
        long sumX = 0;
        long sumY = 0;

        for (int index = 0; index < members.size(); index++) {
            PreplacedUnit unit = members.get(members.size() - 1 - index);

            xs[index] = unit.getX();
            ys[index] = unit.getY();

            sumX += unit.getX();
            sumY += unit.getY();
        }

        return new ResourceField((int) (sumX / members.size()), (int) (sumY / members.size()), startSlot, xs, ys);
    }

    private void bindContainer(@NotNull EntityPool<Unit> pool, @NotNull Unit unit) {
        for (int index = 0; index < this.fields.size(); index++) {
            ResourceField field = this.fields.get(index);

            for (int container = 0; container < field.getContainerCount(); container++) {
                if (IntegerMathUtils.isWithinDistance(unit.getPositionX(), unit.getPositionY(),
                                                      field.getContainerX(container), field.getContainerY(container), PLACE_SLACK)) {
                    field.bindContainer(container, pool.encodeRef(unit));

                    return;
                }
            }
        }
    }

    private void bindDevice(@NotNull TypeTable<UnitType> table, @NotNull Unit unit, @NotNull UnitType type) {
        List<UnitType> types = this.catalog.getTypes();

        for (int index = 0; index < types.size(); index++) {
            UnitTag site = table.get(DeviceProperties.SITE, types.get(index));
            UnitTag capture = table.get(DeviceProperties.CAPTURE, types.get(index));

            if (site != null && table.has(UnitProperties.TAGS, type, site) && !this.siteDevices.contains(unit)) {
                this.siteDevices.add(unit);
            }

            if (capture != null && table.has(UnitProperties.TAGS, type, capture) && !this.captureDevices.contains(unit)) {
                this.captureDevices.add(unit);
            }
        }
    }
}
