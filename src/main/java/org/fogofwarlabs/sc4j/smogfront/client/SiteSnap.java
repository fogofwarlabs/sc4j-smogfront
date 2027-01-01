package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.game.GameScreen;
import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.input.PointerButton;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.PlacementLayer;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Pulls the ghost of a building that stands on a device ({@link DeviceProperties#SITE}) onto the free device near the pointer: the nearest
 * device of the building's site tag within {@value #SNAP_DISTANCE} world units of the pointer that no unit holds and whose place the person
 * has explored.
 * <p>
 * As a world layer drawn before the engine's placement layer it moves the ghost onto the device for the frame ({@link #draw}); a left press
 * that places the building is moved onto the device the same way ({@link #snapPress}). Away from every such device the ghost follows the
 * pointer and the game's placement rules refuse the site.
 */
public final class SiteSnap implements WorldLayer {
    /**
     * The greatest distance between the pointer and the center of a device the ghost is pulled onto, in world units.
     */
    public static final int SNAP_DISTANCE = 96;

    private final @NotNull Game game;
    private final @NotNull GameView view;

    private final @NotNull TypeTable<UnitType> unitTypes;

    private @Nullable GameScreen screen;

    /**
     * Creates a {@link SiteSnap} instance without a screen.
     *
     * @param game the game, which gives the devices
     * @param view the read-only view of the game
     */
    public SiteSnap(@NotNull Game game, @NotNull GameView view) {
        this.game = game;
        this.view = view;

        this.unitTypes = game.getContent().getTable(UnitType.KIND);

        this.screen = null;
    }

    /**
     * Sets the game screen whose ghost the snap moves.
     *
     * @param screen the game screen, or {@code null} for none
     */
    public void setScreen(@Nullable GameScreen screen) {
        this.screen = screen;
    }

    /**
     * Finds the free device a building type would stand on near a world point: one of the type's site tag within {@value #SNAP_DISTANCE} world
     * units.
     *
     * @param type the building type
     * @param x    the x coordinate of the point
     * @param y    the y coordinate of the point
     * @return the nearest such device on a place the person explored, or {@code null} if there is none or the type stands on the ground
     */
    public @Nullable Unit findSite(@NotNull UnitType type, float x, float y) {
        UnitTag tag = this.unitTypes.get(DeviceProperties.SITE, type);
        DeviceSystem devices = this.game.getSystem(DeviceSystem.KEY);
        Player person = this.view.findLocalPlayer();
        List<Unit> units = this.view.getUnits();
        Unit nearest = null;
        float nearestDistance = (float) SNAP_DISTANCE * SNAP_DISTANCE;

        for (int index = 0; tag != null && index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);
            UnitType unitType = unitView.findType();
            float distance = (unitView.getX() - x) * (unitView.getX() - x) + (unitView.getY() - y) * (unitView.getY() - y);

            if (unitType == null || !unitView.isPlaced() || distance > nearestDistance ||
                !this.unitTypes.has(UnitProperties.TAGS, unitType, tag) || devices.findHolder(unit) != null ||
                person != null && !this.view.isExplored(person, unitView.getX(), unitView.getY())) {
                continue;
            }

            nearest         = unit;
            nearestDistance = distance;
        }

        return nearest;
    }

    /**
     * Finds the device the ghost of a screen is pulled onto for a pointer position.
     *
     * @param shown the game screen
     * @param x     the logical column of the pointer
     * @param y     the logical row of the pointer
     * @return the device, or {@code null} while no building that stands on a device waits for its site or no such device is near
     */
    private @Nullable Unit findSite(@NotNull GameScreen shown, float x, float y) {
        PlacementLayer placement = shown.getPlacement();
        UnitType type = placement.isShown() ? placement.findType() : null;
        ViewTransform viewport = shown.getCamera().getTransform();

        return type != null ? this.findSite(type, viewport.screenToWorldX(x, y), viewport.screenToWorldY(x, y)) : null;
    }


    /**
     * Draws the layer for a frame.
     * <p>
     * Draws nothing: moves the ghost of the screen onto the device near the pointer.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        GameScreen shown = this.screen;

        if (shown == null) {
            return;
        }

        Unit device = this.findSite(shown, shown.getPointer().getPointerX(), shown.getPointer().getPointerY());

        if (device != null) {
            shown.getPlacement().moveTo(viewport.worldToScreenX(device.getPositionX(), device.getPositionY()),
                                        viewport.worldToScreenY(device.getPositionX(), device.getPositionY()));
        }
    }

    /**
     * Moves a left press that places a building onto the device near it.
     *
     * @param shown the game screen
     * @param event the input event
     * @return the press at the screen position of the device, or the event itself if it is no left press on the world or no such device is near
     */
    public @NotNull InputEvent snapPress(@NotNull GameScreen shown, @NotNull InputEvent event) {
        if (event.getType() != InputEvent.Type.BUTTON_PRESSED || event.findButton() != PointerButton.LEFT ||
            shown.getStandardCursorResolver().isOverHud(event.getX(), event.getY())) {
            return event;
        }

        Unit device = this.findSite(shown, event.getX(), event.getY());
        ViewTransform viewport = shown.getCamera().getTransform();

        if (device == null) {
            return event;
        }

        return event.createAt(viewport.worldToScreenX(device.getPositionX(), device.getPositionY()),
                              viewport.worldToScreenY(device.getPositionX(), device.getPositionY()));
    }
}
