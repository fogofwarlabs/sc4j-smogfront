package org.fogofwarlabs.sc4j.smogfront.rules;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.StandardPlacementRules;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.caligo.CondenserSystem;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides where a building may stand in a Smogfront game: where the engine default placement rules let it stand, and by the game's own rules
 * of some buildings.
 * <ul>
 *     <li>A building whose type stands on a device ({@link DeviceProperties#SITE}) stands only on a free device of its site tag, with its
 *     center on the position of the device ({@link DeviceSystem#findSite}); nothing else about the site counts. A viewer knows only the
 *     devices on ground it has explored.</li>
 *     <li>A structure that captures a device from beside it ({@link DeviceProperties#CAPTURE}) needs a free device within its reach of its
 *     position on the site ({@link DeviceSystem#findCaptured}).</li>
 *     <li>A condenser needs smog and room to other condensers ({@link CondenserSystem#checkSite}).</li>
 *     <li>A drop-off, a structure of the {@link UnitTag#RESOURCE_DEPOT} tag, keeps {@value #SPACING_CELLS} cells of the site grid between its
 *     footprint and the footprint of every resource container that is a structure, such as a Husk ({@link #NEAR_RESOURCES}). The spacing counts
 *     along the columns or along the rows, whichever is larger, and holds the same for every viewer.</li>
 * </ul>
 * A site without the device it needs gets the refusal of the device tag ({@link DeviceSystem#getNeedsRefusal}).
 * <p>
 * Determinism contract: the checks read the simulation state, change nothing, draw no random value and allocate nothing, except the refusal
 * of a device tag when it is first named.
 */
public final class SmogfrontPlacementRules extends StandardPlacementRules {
    /**
     * The smallest number of cells between the footprint of a drop-off and the footprint of a resource container.
     */
    public static final int SPACING_CELLS = 3;
    /**
     * The refusal of a drop-off site within {@value #SPACING_CELLS} cells of a resource container.
     */
    public static final @NotNull ActionVerdict NEAR_RESOURCES = ActionVerdict.ofSiteRefusal("smogfront:near-resources");

    private static final int HALF = 2;

    private final @NotNull Game game;

    private final @NotNull TypeTable<UnitType> unitTable;
    private final @NotNull SpatialIndex spatialIndex;

    private final @NotNull MutablePoint scratchPosition;
    private final @NotNull UnitList scratchUnits;
    private final @NotNull UnitFilter resourceFilter;

    private int checkedLeft;
    private int checkedTop;
    private int checkedRight;
    private int checkedBottom;

    /**
     * Creates a {@link SmogfrontPlacementRules} instance for a game whose systems exist.
     *
     * @param game the game
     */
    public SmogfrontPlacementRules(@NotNull Game game) {
        super(game);

        this.game = game;

        this.unitTable    = game.getContent().getTable(UnitType.KIND);
        this.spatialIndex = game.getSystem(SpatialIndex.KEY);

        this.scratchPosition = new MutablePoint();
        this.scratchUnits    = new UnitList(1);
        this.resourceFilter  = this::isResourceNear;

        this.checkedLeft   = 0;
        this.checkedTop    = 0;
        this.checkedRight  = 0;
        this.checkedBottom = 0;
    }


    /**
     * Checks whether a site takes a building that a builder places, as a viewer knows it: the terrain under its footprint and the units on it
     * that the viewer sees, the builder only when it stays where it stands.
     * <p>
     * Applies the rules of the condensers, those of the engine, the spacing of the drop-offs and the rule of the structures that capture; a
     * building that stands on a device is checked for the free device alone.
     *
     * @param builder the unit that places the building, or {@code null} for a site without builder
     * @param type    the building type
     * @param x       the x coordinate of the site's center
     * @param y       the y coordinate of the site's center
     * @param viewer  the player whose view counts, or {@code null} for every unit
     * @return {@link ActionVerdict#ALLOWED} if the site takes the building, else why not
     */
    @Override
    public @NotNull ActionVerdict checkSite(@Nullable Unit builder, @NotNull UnitType type, int x, int y, @Nullable Player viewer) {
        UnitTag siteTag = this.unitTable.get(DeviceProperties.SITE, type);

        if (siteTag != null) {
            return this.checkDevice(siteTag, type, x, y, viewer);
        }

        ActionVerdict verdict = this.game.getSystem(CondenserSystem.KEY).checkSite(type, x, y);

        if (verdict.isAllowed()) {
            verdict = super.checkSite(builder, type, x, y, viewer);
        }

        if (verdict.isAllowed()) {
            int left = x - this.getFootprintWidth(type) / HALF;
            int top = y - this.getFootprintHeight(type) / HALF;

            verdict = this.checkSpacing(type, left, top, left + this.getFootprintWidth(type) - 1, top + this.getFootprintHeight(type) - 1);
        }

        return verdict.isAllowed() ? this.checkCapture(builder, type, x, y) : verdict;
    }

    /**
     * Checks one cell of the site grid under the footprint of a building that a builder places, as a viewer knows it: the cell's terrain and the
     * units the viewer sees on the part of the footprint the cell covers, the builder only when it stays where it stands. The site takes the
     * building when it takes the footprint and every covered cell is placeable.
     * <p>
     * A cell under a drop-off keeps the spacing itself; the rules of the devices and the condensers refuse every cell of a site.
     *
     * @param builder the unit that places the building, or {@code null} for a site without builder
     * @param type    the building type
     * @param x       the x coordinate of the site's center
     * @param y       the y coordinate of the site's center
     * @param column  the column of the cell on the site grid ({@link #findSiteGrid})
     * @param row     the row of the cell on the site grid
     * @param viewer  the player whose view counts, or {@code null} for every unit
     * @return {@link ActionVerdict#ALLOWED} if the cell is placeable, else why not
     */
    @Override
    public @NotNull ActionVerdict checkCell(@Nullable Unit builder, @NotNull UnitType type, int x, int y, int column, int row,
                                            @Nullable Player viewer) {
        UnitTag siteTag = this.unitTable.get(DeviceProperties.SITE, type);
        GridTopology grid = this.findSiteGrid();

        if (siteTag != null) {
            return this.checkDevice(siteTag, type, x, y, viewer);
        }

        ActionVerdict verdict = this.game.getSystem(CondenserSystem.KEY).checkSite(type, x, y);

        if (verdict.isAllowed()) {
            verdict = super.checkCell(builder, type, x, y, column, row, viewer);
        }

        if (verdict.isAllowed() && grid != null) {
            int left = column * grid.getCellWidth();
            int top = row * grid.getCellHeight();

            verdict = this.checkSpacing(type, left, top, left + grid.getCellWidth() - 1, top + grid.getCellHeight() - 1);
        }

        return verdict.isAllowed() ? this.checkCapture(builder, type, x, y) : verdict;
    }

    /**
     * Checks the site of a building that stands on a device: a free device of the site tag stands at the site, on ground the viewer has
     * explored.
     */
    private @NotNull ActionVerdict checkDevice(@NotNull UnitTag tag, @NotNull UnitType type, int x, int y, @Nullable Player viewer) {
        boolean known = viewer == null || this.game.getSystem(VisibilitySystem.KEY).isExplored(viewer, x, y);

        return known && this.game.getSystem(DeviceSystem.KEY).findSite(type, x, y) != null ? ActionVerdict.ALLOWED
                                                                                           : DeviceSystem.getNeedsRefusal(tag);
    }

    /**
     * Checks that a structure that captures a device finds a free device within its reach at the site, or that its builder holds a device; any
     * other building and a site without builder pass.
     */
    private @NotNull ActionVerdict checkCapture(@Nullable Unit builder, @NotNull UnitType type, int x, int y) {
        UnitTag tag = this.unitTable.get(DeviceProperties.CAPTURE, type);
        DeviceSystem devices = this.game.getSystem(DeviceSystem.KEY);
        MutablePoint position = this.scratchPosition;

        if (tag == null || builder == null || devices.findDevice(builder) != null) {
            return ActionVerdict.ALLOWED;
        }

        this.game.getSystem(DeploySites.KEY).findUnitPosition(type, x, y, position);

        return devices.findCaptured(builder, type, position.getX(), position.getY()) != null ? ActionVerdict.ALLOWED
                                                                                             : DeviceSystem.getNeedsRefusal(tag);
    }

    /**
     * Checks a rectangle of the footprint of a drop-off, grown by the spacing, against the footprints of the resource containers; any other
     * building passes.
     */
    private @NotNull ActionVerdict checkSpacing(@NotNull UnitType type, int left, int top, int right, int bottom) {
        GridTopology grid = this.findSiteGrid();

        if (grid == null || !this.unitTable.has(UnitProperties.TAGS, type, UnitTag.RESOURCE_DEPOT) ||
            !this.unitTable.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE)) {
            return ActionVerdict.ALLOWED;
        }

        this.checkedLeft   = left - SPACING_CELLS * grid.getCellWidth();
        this.checkedTop    = top - SPACING_CELLS * grid.getCellHeight();
        this.checkedRight  = right + SPACING_CELLS * grid.getCellWidth();
        this.checkedBottom = bottom + SPACING_CELLS * grid.getCellHeight();

        // The collision box of a container lies within its footprint, so the search reaches one unit past the grown rectangle.
        this.spatialIndex.findInRectangle(this.checkedLeft - 1, this.checkedTop - 1, this.checkedRight + 1, this.checkedBottom + 1,
                                          this.resourceFilter, this.scratchUnits);

        return this.scratchUnits.isEmpty() ? ActionVerdict.ALLOWED : NEAR_RESOURCES;
    }

    /**
     * Checks whether a unit is a resource container whose footprint overlaps the checked rectangle.
     */
    private boolean isResourceNear(@NotNull Unit unit) {
        UnitType type = unit.findType();

        if (type == null || !this.unitTable.has(UnitProperties.TAGS, type, UnitTag.RESOURCE_CONTAINER) ||
            !this.unitTable.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE)) {
            return false;
        }

        int left = unit.getPositionX() - this.getFootprintWidth(type) / HALF;
        int top = unit.getPositionY() - this.getFootprintHeight(type) / HALF;
        int right = left + this.getFootprintWidth(type) - 1;
        int bottom = top + this.getFootprintHeight(type) - 1;

        return left <= this.checkedRight && right >= this.checkedLeft && top <= this.checkedBottom && bottom >= this.checkedTop;
    }
}
