package org.fogofwarlabs.sc4j.smogfront.editor.item;

import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.value.Footprint;
import org.fogofwarlabs.sc4j.engine.map.PreplacedUnit;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.smogfront.editor.EditorMap;
import org.jetbrains.annotations.NotNull;

/**
 * Represents a preplaced unit of a player, or a map object of the neutral slot.
 */
public final class UnitItem extends MapItem {
    private final @NotNull PreplacedUnit unit;
    private final @NotNull ItemSizes sizes;

    /**
     * Creates a {@link UnitItem} instance.
     *
     * @param unit  the unit
     * @param sizes the sizes of units, which keep a building on whole cells when it moves
     */
    public UnitItem(@NotNull PreplacedUnit unit, @NotNull ItemSizes sizes) {
        this.unit  = unit;
        this.sizes = sizes;
    }


    /**
     * @return the unit
     */
    public @NotNull PreplacedUnit getUnit() {
        return this.unit;
    }

    /**
     * @return the value of the map's list the item wraps
     */
    @Override
    public @NotNull Object getValue() {
        return this.unit;
    }

    /**
     * Returns the kind of the item on a map.
     *
     * @param map the map
     * @return the kind
     */
    @Override
    public @NotNull ItemKind getKind(@NotNull EditorMap map) {
        return this.unit.getOwnerSlotIndex() == map.getNeutralSlot() ? ItemKind.OBJECT : ItemKind.UNIT;
    }

    /**
     * @return the world x of the item's centre
     */
    @Override
    public float getX() {
        return this.unit.getX();
    }

    /**
     * @return the world y of the item's centre
     */
    @Override
    public float getY() {
        return this.unit.getY();
    }

    /**
     * @return {@code true} if the item stands on whole cells, so that it moves a cell at a time, {@code false} otherwise
     */
    @Override
    public boolean isOnCells() {
        return this.sizes.findFootprint(this.unit.getType()) != null;
    }


    /**
     * Returns the rectangle the item covers, where a click selects it.
     *
     * @param map   the map
     * @param sizes the sizes of units and pictures
     * @return the rectangle in world units
     */
    @Override
    public @NotNull WorldArea measure(@NotNull EditorMap map, @NotNull ItemSizes sizes) {
        GridTopology grid = map.getTileGrid();
        float halfWidth = sizes.getHalfWidth(this.unit.getType(), grid.getCellWidth());
        float halfHeight = sizes.getHalfHeight(this.unit.getType(), grid.getCellHeight());

        return new WorldArea(this.unit.getX() - halfWidth, this.unit.getY() - halfHeight,
                             this.unit.getX() + halfWidth, this.unit.getY() + halfHeight);
    }

    /**
     * Tells whether the map holds the item's value.
     *
     * @param map the map
     * @return {@code true} if the map holds it, {@code false} otherwise
     */
    @Override
    public boolean isIn(@NotNull EditorMap map) {
        return ItemListUtils.holds(map.getUnits(), this.unit);
    }

    /**
     * Tells whether another item is a unit of the same type, both of players or both map objects.
     *
     * @param other the other item
     * @return {@code true} if it can be the image, {@code false} otherwise
     */
    @Override
    public boolean matchesImage(@NotNull MapItem other) {
        return other instanceof UnitItem unit && unit.unit.getType() == this.unit.getType() &&
               unit.unit.findResourceKind() == this.unit.findResourceKind();
    }

    /**
     * Creates the unit moved by a distance; a building keeps its footprint on whole cells inside the map.
     *
     * @param map       the map
     * @param distanceX the distance across in world units
     * @param distanceY the distance down in world units
     * @return the moved unit
     */
    @Override
    public @NotNull MapItem moveBy(@NotNull EditorMap map, int distanceX, int distanceY) {
        return new UnitItem(this.withPlace(map, this.unit.getX() + distanceX, this.unit.getY() + distanceY), this.sizes);
    }

    /**
     * Creates the unit at another place; a building keeps its footprint on whole cells inside the map.
     *
     * @param map the map
     * @param x   the world x
     * @param y   the world y
     * @return the unit at the place
     */
    public @NotNull PreplacedUnit withPlace(@NotNull EditorMap map, int x, int y) {
        GridTopology grid = map.getTileGrid();
        Footprint footprint = this.sizes.findFootprint(this.unit.getType());
        int placedX;
        int placedY;

        if (footprint != null) {
            int left = Math.round((float) x / grid.getCellWidth() - footprint.getWidth() / 2f);
            int top = Math.round((float) y / grid.getCellHeight() - footprint.getHeight() / 2f);

            left    = ItemListUtils.clamp(left, 0, grid.getColumnCount() - footprint.getWidth());
            top     = ItemListUtils.clamp(top, 0, grid.getRowCount() - footprint.getHeight());
            placedX = left * grid.getCellWidth() + footprint.getWidth() * grid.getCellWidth() / 2;
            placedY = top * grid.getCellHeight() + footprint.getHeight() * grid.getCellHeight() / 2;
        } else {
            placedX = ItemListUtils.clamp(x, 0, grid.getWorldWidth() - 1);
            placedY = ItemListUtils.clamp(y, 0, grid.getWorldHeight() - 1);
        }

        return new PreplacedUnit(this.unit.getType(), this.unit.getOwnerSlotIndex(), placedX, placedY,
                                 this.unit.findResourceKind(), this.unit.getResourceAmount());
    }

    /**
     * Creates the unit owned by another slot.
     *
     * @param slot the slot
     * @return the unit
     */
    public @NotNull UnitItem withOwner(int slot) {
        return new UnitItem(new PreplacedUnit(this.unit.getType(), slot, this.unit.getX(), this.unit.getY(),
                                              this.unit.findResourceKind(), this.unit.getResourceAmount()), this.sizes);
    }

    /**
     * Creates the unit as another type at the same place; a building keeps its footprint on whole cells inside the map.
     *
     * @param map  the map
     * @param type the unit type
     * @return the unit
     */
    public @NotNull UnitItem withType(@NotNull EditorMap map, @NotNull UnitType type) {
        UnitItem retyped = new UnitItem(new PreplacedUnit(type, this.unit.getOwnerSlotIndex(), this.unit.getX(), this.unit.getY(),
                                                          this.unit.findResourceKind(), this.unit.getResourceAmount()), this.sizes);

        return new UnitItem(retyped.withPlace(map, this.unit.getX(), this.unit.getY()), this.sizes);
    }

    /**
     * Creates the unit with another amount of its resource; a unit without a resource stays as it is.
     *
     * @param amount the amount
     * @return the unit
     */
    public @NotNull UnitItem withAmount(int amount) {
        if (this.unit.findResourceKind() == null) {
            return this;
        }

        return new UnitItem(new PreplacedUnit(this.unit.getType(), this.unit.getOwnerSlotIndex(), this.unit.getX(), this.unit.getY(),
                                              this.unit.findResourceKind(), amount), this.sizes);
    }

    /**
     * Adds the item's value to the map.
     *
     * @param map the map
     */
    @Override
    public void addTo(@NotNull EditorMap map) {
        map.setUnits(ItemListUtils.copyWith(map.getUnits(), this.unit));
    }

    /**
     * Removes the item's value from the map.
     *
     * @param map the map
     */
    @Override
    public void removeFrom(@NotNull EditorMap map) {
        map.setUnits(ItemListUtils.copyWithout(map.getUnits(), this.unit));
    }

    /**
     * Puts another item of the same kind in the place of this one in the map's list, keeping the order of the list.
     *
     * @param map  the map
     * @param with the new item
     */
    @Override
    public void replaceIn(@NotNull EditorMap map, @NotNull MapItem with) {
        map.setUnits(ItemListUtils.replace(map.getUnits(), this.unit, ((UnitItem) with).unit));
    }
}
