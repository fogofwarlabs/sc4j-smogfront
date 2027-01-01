package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.engine.client.camera.Camera;
import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.projection.WorldProjection;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.CanvasState;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.smogfront.editor.item.MapItem;
import org.fogofwarlabs.sc4j.smogfront.editor.item.WorldArea;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.MapOverlay;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.MapPointer;
import org.fogofwarlabs.sc4j.smogfront.editor.tool.MapTool;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.ContextMenuSource;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.EditorSkin;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.EditorWidget;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.MenuItem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Shows the edited map in the middle of the workspace and hands the pointer to the chosen tool. A left press with space held, or a middle drag
 * that the workspace hands on, moves the view; the wheel zooms at the pointer; a right click opens the tool's context menu. The selection shows
 * as frames in the accent colour over the map, the tool's marks over it.
 */
public final class MapArea extends EditorWidget implements ContextMenuSource, MapOverlay {
    private static final float HALF = 0.5f;

    private static final float ZOOM_STEP = 1.15f;
    private static final float FIT_SHARE = 0.96f;

    private static final float HANDLE_SIZE = 7;
    private static final float SMALLEST_SELECTION = 20;
    private static final int SELECTION_FILL = 0xE8A04020;

    private static final float PLACE_MARK_SIZE = 48;
    private static final long PLACE_MARK_TIME = 2400;
    private static final long PLACE_BLINK = 300;

    /**
     * Widens an area around its centre to a smallest width and height, so that the frame of a small item stays visible around it.
     */
    private static @NotNull WorldArea widen(@NotNull WorldArea area, float smallest) {
        float halfWidth = Math.max(area.getWidth(), smallest) * HALF;
        float halfHeight = Math.max(area.getHeight(), smallest) * HALF;
        float centerX = (area.getLeft() + area.getRight()) * HALF;
        float centerY = (area.getTop() + area.getBottom()) * HALF;

        return new WorldArea(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight);
    }

    private final @NotNull EditorSession session;
    private final @NotNull Supplier<@Nullable EditorView> view;
    private final @NotNull Function<@NotNull EditorTool, @NotNull MapTool> tools;
    private final @NotNull BooleanSupplier spaceHeld;

    private final EditorView.@NotNull Marks marks;
    private final float @NotNull [] corners;

    private float pointerX;
    private float pointerY;
    private boolean panning;
    private boolean pressedTool;
    private @Nullable MapTool standIn;

    private @Nullable Canvas overlayCanvas;
    private float overlayX;
    private float overlayY;

    private float shownPlaceX;
    private float shownPlaceY;
    private long shownPlaceTime;

    /**
     * Creates a {@link MapArea} instance.
     *
     * @param skin      the skin
     * @param session   the session
     * @param view      gives the view of the map, or {@code null} while it is not open
     * @param tools     gives the tool object of a tool
     * @param spaceHeld tells whether the space key is held
     */
    public MapArea(@NotNull EditorSkin skin, @NotNull EditorSession session, @NotNull Supplier<@Nullable EditorView> view,
                   @NotNull Function<@NotNull EditorTool, @NotNull MapTool> tools, @NotNull BooleanSupplier spaceHeld) {
        super(skin);

        this.session   = session;
        this.view      = view;
        this.tools     = tools;
        this.spaceHeld = spaceHeld;

        this.marks   = new EditorView.Marks();
        this.corners = new float[WorldProjection.OUTLINE_LENGTH];

        this.pointerX    = 0;
        this.pointerY    = 0;
        this.panning     = false;
        this.pressedTool = false;
        this.standIn     = null;

        this.overlayCanvas = null;
        this.overlayX      = 0;
        this.overlayY      = 0;

        this.shownPlaceX    = 0;
        this.shownPlaceY    = 0;
        this.shownPlaceTime = -PLACE_MARK_TIME - 1;
    }


    /**
     * @return the tool object of the chosen tool
     */
    public @NotNull MapTool getTool() {
        MapTool standIn = this.standIn;

        return standIn != null ? standIn : this.tools.apply(this.session.getOptions().getTool());
    }

    /**
     * Lets a tool stand in for the chosen tool for a while, such as for a pick on the map.
     *
     * @param standIn the tool, or {@code null} to go back to the chosen tool
     */
    public void setStandIn(@Nullable MapTool standIn) {
        this.standIn = standIn;
    }

    /**
     * @return the world x at the centre of the area
     */
    public float getCenterWorldX() {
        Camera camera = this.findCamera();

        return camera != null ? camera.toWorldX(this.getWidth() * HALF, this.getHeight() * HALF) : 0;
    }

    /**
     * @return the world y at the centre of the area
     */
    public float getCenterWorldY() {
        Camera camera = this.findCamera();

        return camera != null ? camera.toWorldY(this.getWidth() * HALF, this.getHeight() * HALF) : 0;
    }

    /**
     * @return the zoom of the view, screen pixels per world unit
     */
    public float getZoom() {
        Camera camera = this.findCamera();

        return camera != null ? camera.getZoom() : 1;
    }

    /**
     * @return {@code true} if the widget takes presses, {@code false} otherwise
     */
    @Override
    public boolean isPressable() {
        return true;
    }


    /**
     * @return the pointer over the map, or {@code null} while it is elsewhere
     */
    public @Nullable MapPointer findPointer() {
        return this.isHovered() || this.isPressed() ? this.createPointer(this.pointerX, this.pointerY) : null;
    }

    private @Nullable Camera findCamera() {
        EditorView shown = this.view.get();

        return shown != null ? shown.getCamera() : null;
    }

    private @Nullable MapPointer createPointer(float x, float y) {
        Camera camera = this.findCamera();

        if (camera == null) {
            return null;
        }

        return new MapPointer(camera.toWorldX(x, y), camera.toWorldY(x, y), x, y, camera.getZoom(), this.isShiftDown(), this.isControlDown());
    }

    /**
     * Returns where the view stands, to show the same part of the map later with {@link #restoreView}.
     *
     * @return the x and the y of the view's top left corner in world units and the zoom, or {@code null} without a view
     */
    public float @Nullable [] saveView() {
        Camera camera = this.findCamera();

        return camera != null ? new float[]{camera.getX(), camera.getY(), camera.getZoom()} : null;
    }

    /**
     * Shows the part of the map a {@link #saveView} gave.
     *
     * @param saved the x and the y of the view's top left corner in world units and the zoom
     */
    public void restoreView(float @NotNull [] saved) {
        Camera camera = this.findCamera();

        if (camera == null) {
            return;
        }

        camera.setScreenSize(Math.max(1, Math.round(this.getWidth())), Math.max(1, Math.round(this.getHeight())));
        camera.setZoom(Math.clamp(saved[2], camera.getMinimumZoom(), camera.getMaximumZoom()));
        camera.moveTo(saved[0], saved[1]);
    }

    /**
     * Moves the view and zooms it to show the whole map in the area.
     */
    public void fitMap() {
        Camera camera = this.findCamera();
        int width = Math.max(1, Math.round(this.getWidth()));
        int height = Math.max(1, Math.round(this.getHeight()));

        if (camera == null) {
            return;
        }

        float zoom = Math.min((float) width / camera.getMapWidth(), (float) height / camera.getMapHeight()) * FIT_SHARE;

        camera.setScreenSize(width, height);
        camera.setZoom(Math.clamp(zoom, camera.getMinimumZoom(), camera.getMaximumZoom()));
        camera.centerOn(camera.getMapWidth() * HALF, camera.getMapHeight() * HALF);
    }

    /**
     * Zooms the view to one screen pixel per world unit at the centre of the area.
     */
    public void showActualSize() {
        Camera camera = this.findCamera();

        if (camera != null) {
            camera.setZoom(Math.clamp(1, camera.getMinimumZoom(), camera.getMaximumZoom()), this.getWidth() * HALF, this.getHeight() * HALF);
        }
    }

    /**
     * Centres the view on a world position.
     *
     * @param worldX the world x
     * @param worldY the world y
     */
    public void centerOn(float worldX, float worldY) {
        Camera camera = this.findCamera();

        if (camera != null) {
            camera.centerOn(worldX, worldY);
        }
    }

    /**
     * Centres the view on a place and marks it for a moment with a blinking frame, such as the place of a problem a check found.
     *
     * @param worldX the world x
     * @param worldY the world y
     */
    public void showPlace(float worldX, float worldY) {
        this.centerOn(worldX, worldY);

        this.shownPlaceX    = worldX;
        this.shownPlaceY    = worldY;
        this.shownPlaceTime = System.currentTimeMillis();
    }

    /**
     * Moves the view by a distance on the screen.
     *
     * @param distanceX the distance across in pixels
     * @param distanceY the distance down in pixels
     */
    public void scrollBy(float distanceX, float distanceY) {
        Camera camera = this.findCamera();

        if (camera != null) {
            camera.scroll(distanceX, distanceY);
        }
    }

    /**
     * Returns the part of the world the view shows.
     *
     * @return the rectangle in world units, or {@code null} while the view is not open
     */
    public @Nullable WorldArea findShownArea() {
        Camera camera = this.findCamera();

        if (camera == null) {
            return null;
        }

        return new WorldArea(camera.toWorldX(0, 0), camera.toWorldY(0, 0),
                             camera.toWorldX(this.getWidth(), this.getHeight()), camera.toWorldY(this.getWidth(), this.getHeight()));
    }


    /**
     * Called when the pointer moves over the widget while it is hovered and holds no press.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     */
    @Override
    protected void onPointerMoved(float x, float y) {
        this.pointerX = x;
        this.pointerY = y;

        MapPointer pointer = this.createPointer(x, y);

        if (pointer != null) {
            this.getTool().hover(pointer);
        }
    }

    /**
     * Called when a left press goes to the widget.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if the press itself activates the widget (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onPressed(float x, float y) {
        MapPointer pointer = this.createPointer(x, y);

        this.pointerX = x;
        this.pointerY = y;

        if (this.spaceHeld.getAsBoolean()) {
            this.panning = true;

            return false;
        }

        if (pointer != null) {
            this.pressedTool = true;

            this.getTool().press(pointer);
        }

        return false;
    }

    /**
     * Called when the pointer moves while the widget holds the press.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     */
    @Override
    protected void onDragged(float x, float y) {
        float lastX = this.pointerX;
        float lastY = this.pointerY;

        this.pointerX = x;
        this.pointerY = y;

        if (this.panning) {
            this.scrollBy(lastX - x, lastY - y);

            return;
        }

        MapPointer pointer = this.createPointer(x, y);

        if (pointer != null && this.pressedTool) {
            this.getTool().drag(pointer);
        }
    }

    /**
     * Called when the press of the widget is released, on the widget or elsewhere. The widget no longer holds the press ({@link #isPressed}).
     *
     * @param x      the x relative to the widget
     * @param y      the y relative to the widget
     * @param inside {@code true} if the release lies on the widget (a press there would go to it), {@code false} if it lies elsewhere
     * @return {@code true} if a release on the widget activates it (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onReleased(float x, float y, boolean inside) {
        MapPointer pointer = this.createPointer(x, y);

        if (pointer != null && this.pressedTool) {
            this.getTool().release(pointer);
        }

        this.panning     = false;
        this.pressedTool = false;

        return false;
    }

    /**
     * Called when the layer drops the press of the widget without a release. The widget no longer holds the press and nothing activates.
     */
    @Override
    protected void onPressCancelled() {
        if (this.pressedTool) {
            this.getTool().cancel();
        }

        this.panning     = false;
        this.pressedTool = false;
    }

    /**
     * Takes wheel steps while the widget is hovered or focused.
     *
     * @param steps the steps, positive toward the end
     * @return {@code true} if the widget used the steps, {@code false} otherwise
     */
    @Override
    public boolean handleWheel(int steps) {
        Camera camera = this.findCamera();

        if (camera == null) {
            return false;
        }

        float factor = (float) Math.pow(ZOOM_STEP, -steps);

        camera.setZoom(Math.clamp(camera.getZoom() * factor, camera.getMinimumZoom(), camera.getMaximumZoom()), this.pointerX, this.pointerY);

        return true;
    }

    /**
     * Finds the entries of the context menu at a point of the widget, after the widget reacted to the right click (such as choosing the row
     * under it).
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return the entries, or {@code null} for no menu
     */
    @Override
    public @Nullable List<@NotNull MenuItem> findContextMenu(float x, float y) {
        MapPointer pointer = this.createPointer(x, y);

        return pointer != null ? this.getTool().findContextMenu(pointer) : null;
    }

    /**
     * Draws the widget itself, without its children: the view of the map, the frames of the selection and the
     * marks of the tool.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        EditorView shown = this.view.get();
        int width = Math.max(1, Math.round(this.getWidth()));
        int height = Math.max(1, Math.round(this.getHeight()));
        MapTool tool = this.getTool();

        if (shown == null) {
            canvas.fillRectangle(x, y, width, height, EditorSkin.WORKSPACE);

            return;
        }

        this.marks.clear();

        if (this.isHovered() || tool.isBusy()) {
            tool.mark(this.marks);
        } else {
            tool.hover(null);
        }

        for (ViewLayer layer : ViewLayer.values()) {
            shown.setShown(layer, this.session.getOptions().isShown(layer));
        }

        shown.setStrongSmog(this.session.getOptions().getTool() == EditorTool.SMOG);

        try (CanvasState ignored = canvas.save()) {
            canvas.translate(Math.round(x), Math.round(y));
            shown.draw(canvas, width, height, this.marks, this.getSkin().getFont());
        }

        this.overlayCanvas = canvas;
        this.overlayX      = Math.round(x);
        this.overlayY      = Math.round(y);

        canvas.setClip(Math.round(x), Math.round(y), width, height);

        float smallest = this.getSkin().of(SMALLEST_SELECTION) / this.getZoom();

        for (MapItem item : this.session.getSelection().getItems()) {
            WorldArea area = widen(item.measure(this.session.getMap(), this.session.getSizes()), smallest);

            this.fill(area, SELECTION_FILL);
            this.drawFrame(area, EditorSkin.ACCENT);
        }

        if (this.session.getOptions().getSymmetry() != Symmetry.OFF) {
            for (MapItem image : this.session.findSelectionImages().getImages()) {
                this.drawFrame(widen(image.measure(this.session.getMap(), this.session.getSizes()), smallest), EditorSkin.TEXT_SECONDARY);
            }
        }

        tool.draw(this);
        this.drawShownPlace();
        canvas.setClip(0, 0, -1, -1);

        this.overlayCanvas = null;
    }

    private void drawShownPlace() {
        long shownFor = System.currentTimeMillis() - this.shownPlaceTime;

        if (shownFor > PLACE_MARK_TIME || shownFor / PLACE_BLINK % 2 == 1) {
            return;
        }

        float half = this.getSkin().of(PLACE_MARK_SIZE) / this.getZoom() * HALF;

        this.drawFrame(new WorldArea(this.shownPlaceX - half, this.shownPlaceY - half, this.shownPlaceX + half, this.shownPlaceY + half),
                       EditorSkin.ACCENT);
    }

    private boolean outline(@NotNull WorldArea area) {
        EditorView shown = this.view.get();

        if (shown == null) {
            return false;
        }

        ViewTransform transform = shown.getCamera().getTransform();

        transform.outlineOnScreen(area.getLeft(), area.getTop(), area.getRight(), area.getBottom(), this.corners);

        return true;
    }

    /**
     * Draws the frame of a rectangle.
     *
     * @param area  the rectangle in world units
     * @param color the colour, packed {@code 0xRRGGBBAA}
     */
    @Override
    public void drawFrame(@NotNull WorldArea area, int color) {
        Canvas canvas = this.overlayCanvas;

        if (canvas != null && this.outline(area)) {
            float left = Math.round(this.overlayX + this.corners[EditorView.OUTLINE_LEFT]);
            float top = Math.round(this.overlayY + this.corners[EditorView.OUTLINE_TOP]);
            float right = Math.round(this.overlayX + this.corners[EditorView.OUTLINE_RIGHT]);
            float bottom = Math.round(this.overlayY + this.corners[EditorView.OUTLINE_BOTTOM]);

            this.getSkin().drawFrame(canvas, left, top, Math.max(1, right - left), Math.max(1, bottom - top), this.getSkin().getLine(), color);
        }
    }

    /**
     * Fills a rectangle.
     *
     * @param area  the rectangle in world units
     * @param color the colour, packed {@code 0xRRGGBBAA}
     */
    @Override
    public void fill(@NotNull WorldArea area, int color) {
        Canvas canvas = this.overlayCanvas;

        if (canvas != null && this.outline(area)) {
            canvas.fillRectangle(this.overlayX + this.corners[EditorView.OUTLINE_LEFT], this.overlayY + this.corners[EditorView.OUTLINE_TOP],
                                 this.corners[EditorView.OUTLINE_RIGHT] - this.corners[EditorView.OUTLINE_LEFT],
                                 this.corners[EditorView.OUTLINE_BOTTOM] - this.corners[EditorView.OUTLINE_TOP], color);
        }
    }

    /**
     * Draws a square handle of a fixed size on the screen around a point.
     *
     * @param x the world x
     * @param y the world y
     */
    @Override
    public void drawHandle(float x, float y) {
        Canvas canvas = this.overlayCanvas;
        EditorView shown = this.view.get();

        if (canvas == null || shown == null) {
            return;
        }

        ViewTransform transform = shown.getCamera().getTransform();
        float size = this.getSkin().of(HANDLE_SIZE);
        float left = Math.round(this.overlayX + transform.worldToScreenX(x, y) - size * HALF);
        float top = Math.round(this.overlayY + transform.worldToScreenY(x, y) - size * HALF);

        canvas.fillRectangle(left, top, size, size, EditorSkin.ACCENT);
        this.getSkin().drawFrame(canvas, left, top, size, size, this.getSkin().getLine(), EditorSkin.WORKSPACE);
    }
}
