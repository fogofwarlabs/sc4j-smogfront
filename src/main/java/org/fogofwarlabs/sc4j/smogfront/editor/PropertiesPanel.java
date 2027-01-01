package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.Container;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.grid.GridTopology;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.smogfront.client.menu.SetupScene;
import org.fogofwarlabs.sc4j.smogfront.editor.item.*;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.EditorSkin;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.PictureDrawer;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.PictureRow;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.PropertyList;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;

/**
 * Fills the dock of the properties: the properties of the map while nothing is selected, else those of the selection. The selection is
 * summed up by kind of item, each kind as a row with its picture, its name and how many are selected, and a click on a row selects only those.
 * When every selected item is of one sort, the fields the items share follow and change them all at once: owner and type of units, type and
 * amount of objects, picture and scale of decals, player of a start, and the name and edges of a location; a value the items do not share
 * shows as mixed. The place of a single item can be typed in.
 */
public final class PropertiesPanel extends Container {
    private static final int NO_REVISION = -1;
    private static final int MOST_KIND_ROWS = 8;

    private static final int LARGEST_AMOUNT = 999_999;
    private static final int SMALLEST_SCALE = 10;
    private static final int LARGEST_SCALE = 400;

    private static final float PICTURE_ROW = 1.6f;
    private static final float START_INSET = 0.2f;
    private static final int OPAQUE_ALPHA = 0xFF;

    private static @NotNull EditorText getKindText(@NotNull ItemKind kind) {
        return switch (kind) {
            case UNIT -> EditorText.KIND_UNIT;
            case OBJECT -> EditorText.KIND_OBJECT;
            case DECAL -> EditorText.KIND_DECAL;
            case START -> EditorText.KIND_START;
            case LOCATION -> EditorText.KIND_LOCATION;
        };
    }

    /**
     * Finds the value every item has, or {@code -1} if the items differ.
     */
    private static int findShared(@NotNull List<@NotNull MapItem> items, @NotNull ToIntFunction<@NotNull MapItem> value) {
        int first = value.applyAsInt(items.getFirst());

        for (MapItem item : items) {
            if (value.applyAsInt(item) != first) {
                return -1;
            }
        }

        return first;
    }

    private static int getAreaWidth(@NotNull RectangleRegion area) {
        return area.getRight() - area.getLeft();
    }

    private static int getAreaHeight(@NotNull RectangleRegion area) {
        return area.getBottom() - area.getTop();
    }

    private final @NotNull EditorSkin skin;
    private final @NotNull EditorSession session;
    private final @NotNull ItemCatalog catalog;

    private final @NotNull PropertyList properties;

    private @NotNull List<@NotNull MapItem> builtSelection;
    private int builtRevision;
    private boolean built;

    /**
     * Creates a {@link PropertiesPanel} instance.
     *
     * @param skin    the skin
     * @param session the session
     * @param catalog the lists and pictures of what the editor places
     */
    public PropertiesPanel(@NotNull EditorSkin skin, @NotNull EditorSession session, @NotNull ItemCatalog catalog) {
        this.skin    = skin;
        this.session = session;
        this.catalog = catalog;

        this.properties = new PropertyList(skin);

        this.builtSelection = List.of();
        this.builtRevision  = NO_REVISION;
        this.built          = false;

        this.add(this.properties);
    }


    /**
     * Builds the properties again after the selection or the map changed, unless one of their fields is being edited.
     */
    public void refresh() {
        List<MapItem> selection = this.session.getSelection().getItems();
        UiLayer layer = this.findLayer();
        Widget focused = layer != null ? layer.findFocused() : null;

        if (this.built && selection.equals(this.builtSelection) && this.builtRevision == this.session.getRevision()) {
            return;
        }

        if (focused != null && focused.findParent() == this.properties) {
            return;
        }

        this.builtSelection = selection;
        this.builtRevision  = this.session.getRevision();
        this.built          = true;

        this.properties.clear();

        if (selection.isEmpty()) {
            this.addMap();
        } else {
            this.addSelection(selection);
        }

        this.placeParts();
    }

    private void addMap() {
        EditorTexts texts = this.session.getTexts();
        EditorMap map = this.session.getMap();
        GridTopology grid = map.getTileGrid();
        List<String> counts = new ArrayList<>();

        for (int count = 1; count <= BlankMapUtils.MAXIMUM_PLAYERS; count++) {
            counts.add(String.valueOf(count));
        }

        this.properties.addHeading(texts.get(EditorText.MAP_PROPERTIES));
        this.properties.addText(texts.get(EditorText.NAME), map.getName(), this.session::renameMap);
        this.properties.addValue(texts.get(EditorText.SIZE), texts.format(EditorText.SIZE_VALUE, grid.getColumnCount(), grid.getRowCount()));
        this.properties.addValue(texts.get(EditorText.TILESET), texts.getTilesetName(map.getTilesetName()));
        this.properties.addChoice(texts.get(EditorText.PLAYERS), counts, map.getNeutralSlot() - 1,
                                  index -> this.session.changePlayerCount(index + 1));
        this.properties.addChoice(texts.get(EditorText.MODE), List.of(texts.get(EditorText.MODE_MELEE), texts.get(EditorText.MODE_CUSTOM)),
                                  map.getCustomMap() != null ? 1 : 0, index -> this.session.changeMode(index == 1));
    }

    private void addSelection(@NotNull List<@NotNull MapItem> selection) {
        EditorTexts texts = this.session.getTexts();
        EditorMap map = this.session.getMap();
        Map<ItemKind, List<MapItem>> byKind = new EnumMap<>(ItemKind.class);

        for (MapItem item : selection) {
            byKind.computeIfAbsent(item.getKind(map), kind -> new ArrayList<>()).add(item);
        }

        this.properties.addHeading(selection.size() == 1 ? texts.get(getKindText(selection.getFirst().getKind(map)))
                                                         : texts.format(EditorText.SELECTED_COUNT, selection.size()));
        this.addSorts(selection);

        if (byKind.size() != 1) {
            return;
        }

        switch (byKind.keySet().iterator().next()) {
            case UNIT -> this.addUnitFields(selection);
            case OBJECT -> this.addObjectFields(selection);
            case DECAL -> this.addDecalFields(selection);
            case START -> this.addStartFields(selection);
            case LOCATION -> this.addLocationFields(selection);
        }

        if (selection.size() == 1 && !(selection.getFirst() instanceof LocationItem)) {
            this.addPlace(selection.getFirst());
        }
    }

    /**
     * Adds a row for each sort of selected item, with its picture, its name and how many are selected; a click selects only those.
     */
    private void addSorts(@NotNull List<@NotNull MapItem> selection) {
        Map<Object, List<MapItem>> sorts = new LinkedHashMap<>();

        for (MapItem item : selection) {
            sorts.computeIfAbsent(this.findSort(item), sort -> new ArrayList<>()).add(item);
        }

        int shown = 0;

        for (List<MapItem> items : sorts.values()) {
            if (shown == MOST_KIND_ROWS) {
                this.properties.addValue("", this.session.getTexts().format(EditorText.MORE_KINDS, sorts.size() - shown));

                return;
            }

            MapItem first = items.getFirst();
            String count = items.size() > 1 ? this.session.getTexts().format(EditorText.TIMES_VALUE, items.size()) : "";
            Runnable choose = sorts.size() > 1 ? () -> this.session.select(items) : null;

            this.properties.addField("", new PictureRow(this.skin, this.createPicture(first), this.findName(first), count, choose),
                                     Math.round(this.skin.getRowHeight() * PICTURE_ROW));

            shown++;
        }
    }

    private @NotNull Object findSort(@NotNull MapItem item) {
        return switch (item) {
            case UnitItem unit -> List.of(unit.getUnit().getType(), unit.getUnit().getOwnerSlotIndex());
            case DecalItem decal -> decal.getDecal().getPicture();
            case StartItem start -> start.getStart().getSlotIndex();
            case LocationItem location -> location.getLocation().getName();
            default -> item.getKind(this.session.getMap());
        };
    }

    private @NotNull String findName(@NotNull MapItem item) {
        EditorTexts texts = this.session.getTexts();

        return switch (item) {
            case UnitItem unit -> this.catalog.getName(unit.getUnit().getType());
            case DecalItem decal -> texts.getDecalName(decal.getDecal().getPicture().getName());
            case StartItem start -> texts.format(EditorText.PLAYER_NUMBER, start.getStart().getSlotIndex() + 1);
            case LocationItem location -> location.getLocation().getName();
            default -> "";
        };
    }

    private @NotNull PictureDrawer createPicture(@NotNull MapItem item) {
        EditorMap map = this.session.getMap();

        return switch (item) {
            case UnitItem unit when unit.getKind(map) == ItemKind.OBJECT -> (canvas, x, y, size) ->
                    this.catalog.drawSprite(canvas, unit.getUnit().getType(), unit.getUnit().getOwnerSlotIndex(), x, y, size);
            case UnitItem unit -> (canvas, x, y, size) ->
                    this.catalog.drawUnit(canvas, unit.getUnit().getType(), unit.getUnit().getOwnerSlotIndex(), x, y, size);
            case DecalItem decal -> (canvas, x, y, size) -> this.catalog.drawDecal(canvas, decal.getDecal().getPicture(), x, y, size);
            case StartItem start -> (canvas, x, y, size) -> this.drawStart(canvas, start.getStart().getSlotIndex(), x, y, size);
            default -> (canvas, x, y, size) -> this.skin.drawIcon(canvas, item.getKind(map) == ItemKind.LOCATION ? "locations" : "select", x, y, size,
                                                                  EditorSkin.TEXT_SECONDARY);
        };
    }

    private void drawStart(@NotNull Canvas canvas, int slot, float x, float y, float size) {
        float inset = Math.round(size * START_INSET);

        canvas.fillRectangle(x + inset, y + inset, size - 2 * inset, size - 2 * inset, SetupScene.getColor(slot) | OPAQUE_ALPHA);
        this.skin.drawFrame(canvas, x + inset, y + inset, size - 2 * inset, size - 2 * inset, this.skin.getLine(), EditorSkin.WORKSPACE);
    }

    private void addUnitFields(@NotNull List<@NotNull MapItem> selection) {
        EditorTexts texts = this.session.getTexts();
        List<UnitType> types = this.catalog.listUnitTypes();
        List<String> typeNames = new ArrayList<>();
        List<String> owners = new ArrayList<>();

        for (UnitType type : types) {
            String name = this.catalog.getName(type);

            typeNames.add(this.catalog.isForm(type) ? texts.format(EditorText.FORM_NAME, name) : name);
        }

        for (int slot = 0; slot < this.session.getMap().getNeutralSlot(); slot++) {
            owners.add(texts.format(EditorText.PLAYER_NUMBER, slot + 1));
        }

        int owner = findShared(selection, item -> ((UnitItem) item).getUnit().getOwnerSlotIndex());
        int type = findShared(selection, item -> types.indexOf(((UnitItem) item).getUnit().getType()));

        this.properties.addChoice(texts.get(EditorText.OWNER), owners, owner,
                                  slot -> this.session.editSelection(item -> ((UnitItem) item).withOwner(slot)))
                       .setPlaceholder(texts.get(EditorText.MIXED));
        this.properties.addChoice(texts.get(EditorText.TYPE), typeNames, type,
                                  index -> this.editWithImages(item -> ((UnitItem) item).withType(this.session.getMap(), types.get(index))))
                       .setPlaceholder(texts.get(EditorText.MIXED));
    }

    private void addObjectFields(@NotNull List<@NotNull MapItem> selection) {
        EditorTexts texts = this.session.getTexts();
        List<UnitType> types = this.catalog.listObjectTypes();
        List<String> typeNames = new ArrayList<>();

        for (UnitType type : types) {
            typeNames.add(this.catalog.getName(type));
        }

        int type = findShared(selection, item -> types.indexOf(((UnitItem) item).getUnit().getType()));

        this.properties.addChoice(texts.get(EditorText.TYPE), typeNames, type,
                                  index -> this.editWithImages(item -> ((UnitItem) item).withType(this.session.getMap(), types.get(index))))
                       .setPlaceholder(texts.get(EditorText.MIXED));

        List<MapItem> withResource = new ArrayList<>();

        for (MapItem item : selection) {
            if (((UnitItem) item).getUnit().findResourceKind() != null) {
                withResource.add(item);
            }
        }

        if (withResource.size() == selection.size()) {
            this.addNumber(texts.get(EditorText.AMOUNT), selection, item -> ((UnitItem) item).getUnit().getResourceAmount(),
                           0, LARGEST_AMOUNT, amount -> this.editWithImages(item -> ((UnitItem) item).withAmount(amount)));
        }
    }

    private void addDecalFields(@NotNull List<@NotNull MapItem> selection) {
        EditorTexts texts = this.session.getTexts();
        List<ResourceKey> decals = this.catalog.listDecals();
        List<String> names = new ArrayList<>();

        for (ResourceKey key : decals) {
            names.add(texts.getDecalName(key.getName()));
        }

        int picture = findShared(selection, item -> decals.indexOf(((DecalItem) item).getDecal().getPicture()));

        this.properties.addChoice(texts.get(EditorText.PICTURE), names, picture,
                                  index -> this.editWithImages(item -> ((DecalItem) item).withPicture(decals.get(index))))
                       .setPlaceholder(texts.get(EditorText.MIXED));
        this.addNumber(texts.get(EditorText.SCALE_PERCENT), selection, item -> ((DecalItem) item).getDecal().getScale(),
                       SMALLEST_SCALE, LARGEST_SCALE, scale -> this.editWithImages(item -> ((DecalItem) item).withScale(scale)));
    }

    private void addStartFields(@NotNull List<@NotNull MapItem> selection) {
        if (selection.size() != 1) {
            return;
        }

        EditorTexts texts = this.session.getTexts();
        List<String> players = new ArrayList<>();

        for (int slot = 0; slot < this.session.getMap().getNeutralSlot(); slot++) {
            players.add(texts.format(EditorText.PLAYER_NUMBER, slot + 1));
        }

        this.properties.addChoice(texts.get(EditorText.PLAYER), players, ((StartItem) selection.getFirst()).getStart().getSlotIndex(),
                                  slot -> this.session.editSelection(item -> ((StartItem) item).withSlot(slot)));
    }

    private void addLocationFields(@NotNull List<@NotNull MapItem> selection) {
        EditorTexts texts = this.session.getTexts();
        EditorMap map = this.session.getMap();
        int largest = Math.max(map.getTileGrid().getWorldWidth(), map.getTileGrid().getWorldHeight());

        if (selection.size() == 1) {
            LocationItem location = (LocationItem) selection.getFirst();

            this.properties.addText(texts.get(EditorText.NAME), location.getLocation().getName(), name -> {
                if (!this.session.renameLocation(location, name)) {
                    this.builtRevision = NO_REVISION;
                }
            });
        }

        this.addNumber(texts.get(EditorText.LEFT), selection, item -> ((LocationItem) item).getLocation().getLeft(), 0, largest,
                       left -> this.editArea(area -> new int[]{left, area.getTop(), getAreaWidth(area), getAreaHeight(area)}));
        this.addNumber(texts.get(EditorText.TOP), selection, item -> ((LocationItem) item).getLocation().getTop(), 0, largest,
                       top -> this.editArea(area -> new int[]{area.getLeft(), top, getAreaWidth(area), getAreaHeight(area)}));
        this.addNumber(texts.get(EditorText.WIDTH), selection, item -> getAreaWidth(((LocationItem) item).getLocation()), 1, largest,
                       width -> this.editArea(area -> new int[]{area.getLeft(), area.getTop(), width, getAreaHeight(area)}));
        this.addNumber(texts.get(EditorText.HEIGHT), selection, item -> getAreaHeight(((LocationItem) item).getLocation()), 1, largest,
                       height -> this.editArea(area -> new int[]{area.getLeft(), area.getTop(), getAreaWidth(area), height}));
    }

    private void editArea(@NotNull Function<@NotNull RectangleRegion, int @NotNull []> edges) {
        this.session.editSelection(item -> {
            LocationItem location = (LocationItem) item;
            int[] area = edges.apply(location.getLocation());

            return location.withArea(this.session.getMap(), area[0], area[1], area[2], area[3]);
        });
    }

    /**
     * Edits the selection and gives its images under the chosen symmetry the same edit.
     */
    private void editWithImages(@NotNull UnaryOperator<@NotNull MapItem> edit) {
        this.session.editSelection(edit, MirroredItems.ImageChange.EDIT);
    }

    private void addPlace(@NotNull MapItem item) {
        EditorTexts texts = this.session.getTexts();
        EditorMap map = this.session.getMap();
        int x = Math.round(item.getX());
        int y = Math.round(item.getY());

        this.properties.addNumber(texts.get(EditorText.POSITION_X), x, 0, map.getTileGrid().getWorldWidth(),
                                  value -> this.session.editSelection(selected -> selected.moveTo(this.session.getMap(), value, y),
                                                                      MirroredItems.ImageChange.MOVE));
        this.properties.addNumber(texts.get(EditorText.POSITION_Y), y, 0, map.getTileGrid().getWorldHeight(),
                                  value -> this.session.editSelection(selected -> selected.moveTo(this.session.getMap(), x, value),
                                                                      MirroredItems.ImageChange.MOVE));
    }

    private void addNumber(@NotNull String label, @NotNull List<@NotNull MapItem> selection, @NotNull ToIntFunction<@NotNull MapItem> value,
                           int minimum, int maximum, @NotNull IntConsumer committed) {
        int first = value.applyAsInt(selection.getFirst());
        boolean same = selection.stream().allMatch(item -> value.applyAsInt(item) == first);

        this.properties.addNumber(label, same ? first : null, minimum, maximum, this.session.getTexts().get(EditorText.MIXED), committed);
    }

    /**
     * Called after the bounds changed: lays the children out.
     */
    @Override
    protected void onBoundsChanged() {
        this.placeParts();
    }

    private void placeParts() {
        float padding = this.skin.getPadding();

        this.properties.setBounds(padding, padding, Math.max(0, this.getWidth() - 2 * padding), Math.max(0, this.getHeight() - padding));
    }
}
