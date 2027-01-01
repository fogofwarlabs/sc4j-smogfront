package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.client.command.EditableSelection;
import org.fogofwarlabs.sc4j.engine.client.hud.*;
import org.fogofwarlabs.sc4j.engine.client.input.DoublePressDetector;
import org.fogofwarlabs.sc4j.engine.client.input.KeyModifier;
import org.fogofwarlabs.sc4j.engine.client.input.PointerButton;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Button;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.BoxStyle;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Icon;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.client.view.*;
import org.fogofwarlabs.sc4j.engine.client.world.layer.StatusBar;
import org.fogofwarlabs.sc4j.engine.content.type.ContentType;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.ability.MinuteEnergySystem;
import org.fogofwarlabs.sc4j.smogfront.client.DeviceStatus;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.*;
import org.fogofwarlabs.sc4j.smogfront.content.HudProperties;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Shows the selected units on the game's HUD, the game's {@link SelectionDisplay}, at the interface scale of the theme
 * ({@link InterfaceScale}) in the HUD's fonts.
 * <p>
 * A single unit shows in full: its portrait in the owner's team colour in the theme's portrait box ({@link HudThemeUtils#PORTRAIT}), its name in
 * the heading font, its hit points with a bar, its energy with a bar for a unit with energy ({@link EnergySystem}), and for a unit of the
 * person its armor, the damage of its weapon, the progress of its construction or research, the text of its order, what it carries, the
 * state of its device ({@link DeviceStatus}) and the help line of its type ({@link HudProperties#HELP}).
 * <p>
 * Several units show as a grid of one slot per unit in {@value #GRID_ROWS} rows of at most {@value #GRID_COLUMNS} slots, as many columns as
 * the panel's width holds, ordered by the place of their unit type in the content and then by unit: the picture of the unit over a bar of its
 * hit points. The grid shows the first units it holds and after them the number of the others. A press on a slot selects its unit alone, a
 * press with Shift takes the unit out of the selection, and a double press keeps the units of its type that were selected at its first
 * press. Without selection the panel is empty.
 */
public final class UnitPanel extends Widget implements SelectionDisplay {
    /**
     * The number of rows of the grid.
     */
    public static final int GRID_ROWS = 2;
    /**
     * The largest number of columns of the grid.
     */
    public static final int GRID_COLUMNS = 12;

    private static final float SLOT_GAP = 4;
    private static final float SECTION_GAP = 12;
    private static final float LINE_GAP = 2;
    private static final float BAR_HEIGHT = 6;
    private static final float SLOT_BAR_HEIGHT = 4;
    private static final float BAR_INSET = 4;
    private static final float METER_GAP = 8;
    private static final float PORTRAIT_INSET = 4;
    private static final float DETAILS_WIDTH = 210;
    private static final float COUNT_WIDTH = 40;
    private static final float SHADOW_OFFSET = 1;
    private static final float GLOW_SHARE = 0.7f;
    private static final float HOVER_GLOW_ALPHA = 0.3f;
    private static final float PERCENT = 100;
    private static final float HALF = 2;

    private static final int NO_COLOR = -1;
    private static final int ENERGY_COLOR = 0x6AA8E8FF;
    private static final int BAR_BACK_COLOR = 0x0A0806E0;
    private static final int HOVER_COLOR = 0xFFFFFF18;

    private static final int NO_SLOT = -1;
    private static final long NANOSECONDS_PER_MILLISECOND = 1_000_000;

    private final @NotNull GameView view;
    private final @NotNull EditableSelection selection;

    private final @NotNull GameTexts gameTexts;
    private final @NotNull HudTexts texts;
    private final @NotNull DeviceStatus status;
    private final @Nullable EnergySystem energy;

    private final @NotNull List<@NotNull Unit> shown;
    private final @NotNull Comparator<Unit> order;
    private final @NotNull StringBuilder text;

    private @Nullable OrderTexts orderTexts;
    private @Nullable Player overviewPlayer;
    private @Nullable CampStatus camps;
    private @Nullable UnitStatusLine statusLine;

    private float pointerX;
    private float pointerY;

    private final @NotNull DoublePressDetector doublePress;
    private final @NotNull List<@NotNull Unit> pressedGroup;

    /**
     * Creates a {@link UnitPanel} instance without order texts.
     *
     * @param view      the read-only view of the game
     * @param selection the selection the panel shows and its presses change
     * @param content   the game's content, which orders the unit types
     * @param gameTexts the game's texts, which name the types
     * @param texts     the engine texts of the game's language
     * @param status    the describer of the devices
     * @param energy    the energy of the units, or {@code null} for a game without energy
     */
    public UnitPanel(@NotNull GameView view, @NotNull EditableSelection selection,
                     @NotNull SmogfrontContent content, @NotNull GameTexts gameTexts, @NotNull HudTexts texts,
                     @NotNull DeviceStatus status, @Nullable EnergySystem energy) {
        List<UnitType> types = content.getUnitTypes();

        this.view      = view;
        this.selection = selection;

        this.gameTexts = gameTexts;
        this.texts     = texts;
        this.status    = status;
        this.energy    = energy;

        this.shown = new ArrayList<>();
        this.order = Comparator.<Unit>comparingInt(unit -> types.indexOf(view.getUnitView(unit).findType())).thenComparingInt(Unit::getIndex);
        this.text  = new StringBuilder();

        this.orderTexts     = null;
        this.overviewPlayer = null;
        this.camps          = null;
        this.statusLine     = null;

        this.pointerX = -1;
        this.pointerY = -1;

        this.doublePress  = new DoublePressDetector(DoublePressDetector.DEFAULT_TIME_LIMIT, 0);
        this.pressedGroup = new ArrayList<>();
    }

    /**
     * @return the widget that shows the part in the HUD layer, the same widget for the whole life of the part: the panel itself
     */
    @Override
    public @NotNull Widget getWidget() {
        return this;
    }

    /**
     * @return the texts of the current orders, or {@code null} if the display shows no order text of the engine
     */
    @Override
    public @Nullable OrderTexts findOrderTexts() {
        return this.orderTexts;
    }

    /**
     * Sets the texts of the current orders of the selected units; a display with texts of its own may ignore them.
     *
     * @param orderTexts the order texts, or {@code null} to show none
     */
    @Override
    public void setOrderTexts(@Nullable OrderTexts orderTexts) {
        this.orderTexts = orderTexts;
    }

    /**
     * @return the player whose forces the display shows while nothing is selected, or {@code null} for the local player
     */
    @Override
    public @Nullable Player findOverviewPlayer() {
        return this.overviewPlayer;
    }

    /**
     * Sets the player whose forces the display shows while nothing is selected, for example the viewed player of a replay.
     * <p>
     * The panel keeps the player and shows no forces.
     *
     * @param player the player, or {@code null} for the local player
     */
    @Override
    public void setOverviewPlayer(@Nullable Player player) {
        this.overviewPlayer = player;
    }

    /**
     * Sets the describer of the camps, whose band, level and raise a selected camp of the person shows.
     *
     * @param camps the describer, or {@code null} to show none
     */
    public void setCampStatus(@Nullable CampStatus camps) {
        this.camps = camps;
    }

    /**
     * Sets the row of a selected unit's cargo and statuses, which the panel shows above the unit's activity.
     *
     * @param statusLine the row, or {@code null} to show none
     */
    public void setStatusLine(@Nullable UnitStatusLine statusLine) {
        this.statusLine = statusLine;
    }

    /**
     * Finds the active unit of the selection: the unit the panel shows first, in full when it is alone.
     *
     * @return the unit, or {@code null} while nothing is selected
     */
    public @Nullable Unit findActiveUnit() {
        return this.sortUnits() > 0 ? this.shown.getFirst() : null;
    }

    /**
     * Returns whether the widget takes presses of every pointer button on it; such presses do not reach what lies under its layer. The default
     * is {@code false}.
     *
     * @return {@code true} always: the panel takes every press on it
     */
    @Override
    public boolean isSolid() {
        return true;
    }

    /**
     * @return {@code true} always: the panel takes presses
     */
    @Override
    public boolean isPressable() {
        return true;
    }


    /**
     * Called when the pointer moves over the widget while it is hovered and holds no press.
     * <p>
     * Keeps the pointer's place for the highlight of the slot under it.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     */
    @Override
    protected void onPointerMoved(float x, float y) {
        this.pointerX = x;
        this.pointerY = y;
    }

    /**
     * Called when a left press goes to the widget.
     * <p>
     * A press on a slot of the grid selects its unit alone and with Shift takes the unit out of the selection. The second press of a double
     * press selects the units of the type of the unit the first press selected, those that were selected then and are still in the game.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if the press changed the selection (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onPressed(float x, float y) {
        UiLayer layer = this.findLayer();
        boolean repeated = this.doublePress.press(PointerButton.LEFT, System.nanoTime() / NANOSECONDS_PER_MILLISECOND, Math.round(x), Math.round(y));
        int slot = this.sortUnits() > 1 ? this.findSlotAt(x, y) : NO_SLOT;

        this.pointerX = x;
        this.pointerY = y;

        if (repeated && !this.pressedGroup.isEmpty()) {
            this.pressedGroup.removeIf(unit -> !unit.isInGame());
            this.selection.select(this.pressedGroup);
            this.pressedGroup.clear();

            return true;
        }

        this.pressedGroup.clear();

        if (slot == NO_SLOT) {
            return false;
        }

        Unit unit = this.shown.get(slot);

        if (layer != null && (layer.getModifiers() & KeyModifier.SHIFT.getMask()) != 0) {
            this.selection.remove(unit);
        } else {
            this.pressedGroup.addAll(this.findUnitsOfType(this.view.getUnitView(unit).findType()));
            this.selection.select(unit);
        }

        return true;
    }

    /**
     * Sorts the selected units into the shown order.
     *
     * @return the number of selected units
     */
    private int sortUnits() {
        this.shown.clear();
        this.shown.addAll(this.selection.getUnits());
        this.shown.sort(this.order);

        return this.shown.size();
    }

    private @NotNull List<@NotNull Unit> findUnitsOfType(@Nullable UnitType type) {
        List<Unit> units = new ArrayList<>();

        for (Unit unit : this.shown) {
            if (this.view.getUnitView(unit).findType() == type) {
                units.add(unit);
            }
        }

        return units;
    }

    /**
     * Finds the size of a slot of the grid in whole pixels: the theme's slot size, or less where the panel is too low for the grid's rows.
     */
    private float findSlotSize(@NotNull Theme theme) {
        float gap = InterfaceScale.of(theme).round(SLOT_GAP);
        float heightLimit = (this.getHeight() + gap) / GRID_ROWS - gap;

        return Math.max((float) Math.floor(Math.min(theme.getSize(HudStyles.SLOT_SIZE), heightLimit)), 0);
    }

    /**
     * Finds the number of columns of the grid: as many as the panel's width holds, at most {@value #GRID_COLUMNS}, with room for the number
     * of the units the grid leaves out.
     */
    private int findColumns(@NotNull Theme theme) {
        InterfaceScale scale = InterfaceScale.of(theme);
        float pitch = this.findSlotSize(theme) + scale.round(SLOT_GAP);
        int columns = pitch > 0 ? Math.min(GRID_COLUMNS, (int) ((this.getWidth() + scale.round(SLOT_GAP)) / pitch)) : 0;

        if (this.shown.size() > columns * GRID_ROWS && pitch > 0) {
            columns = Math.min(columns, (int) ((this.getWidth() - scale.of(COUNT_WIDTH)) / pitch));
        }

        return Math.max(columns, 0);
    }

    /**
     * Finds the slot of the grid at a point of the widget.
     *
     * @return the index of the shown unit, or {@link #NO_SLOT} if the point is on no slot with a unit
     */
    private int findSlotAt(float x, float y) {
        Theme theme = this.getTheme();
        float size = this.findSlotSize(theme);
        float pitch = size + InterfaceScale.of(theme).round(SLOT_GAP);
        int columns = this.findColumns(theme);

        if (size <= 0 || x < 0 || y < 0 || x % pitch >= size || y % pitch >= size) {
            return NO_SLOT;
        }

        int column = (int) (x / pitch);
        int row = (int) (y / pitch);
        int slot = row * columns + column;

        return column < columns && row < GRID_ROWS && slot < this.shown.size() ? slot : NO_SLOT;
    }


    /**
     * Draws the widget itself, without its children: the panel's box, and the single selected unit in full or the grid of several.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        int count = this.sortUnits();

        theme.get(HudStyles.SELECTION_PANEL).draw(canvas, x, y, this.getWidth(), this.getHeight());

        if (count == 1) {
            this.drawUnit(canvas, theme, this.view.getUnitView(this.shown.getFirst()), x, y);
        } else if (count > 1) {
            this.drawGrid(canvas, theme, x, y);
        }
    }

    private void drawGrid(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(InterfaceThemeUtils.HEADING_FONT);
        float size = this.findSlotSize(theme);
        float pitch = size + scale.round(SLOT_GAP);
        int columns = this.findColumns(theme);
        int count = Math.min(this.shown.size(), columns * GRID_ROWS);
        int hovered = this.isHovered() ? this.findSlotAt(this.pointerX, this.pointerY) : NO_SLOT;

        for (int slot = 0; slot < count; slot++) {
            float slotX = x + slot % columns * pitch;
            float slotY = y + slot / columns * pitch;

            this.drawSlot(canvas, theme, this.view.getUnitView(this.shown.get(slot)), slotX, slotY, size, slot == hovered);
        }

        if (this.shown.size() > count) {
            this.text.setLength(0);
            this.text.append('+').append(this.shown.size() - count);

            DrawUtils.drawShadowed(canvas, font, this.text, x + columns * pitch + scale.round(SLOT_GAP),
                                   y + (GRID_ROWS * pitch - font.getLineHeight()) / HALF, scale.of(SHADOW_OFFSET), PaletteUtils.TEXT);
        }
    }

    /**
     * Draws the slot of a unit in the grid: the theme's slot box, the portrait of the unit's type in its owner's colour, the highlight of a
     * hovered slot and at the bottom the unit's hit points.
     */
    private void drawSlot(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull UnitView unit, float x, float y, float size, boolean hovered) {
        InterfaceScale scale = InterfaceScale.of(theme);
        BoxStyle box = theme.find(HudStyles.SELECTION_SLOT);
        InterfaceTextures textures = theme.find(HudThemeUtils.TEXTURES);
        CombatView combat = unit.find(UnitFacets.COMBAT);

        float inset = theme.getSize(Button.ICON_INSET);
        float barInset = scale.of(BAR_INSET);
        float barHeight = scale.of(SLOT_BAR_HEIGHT);

        if (box != null) {
            box.draw(canvas, x, y, size, size);
        }

        if (hovered) {
            canvas.fillRectangle(x, y, size, size, HOVER_COLOR);

            if (textures != null) {
                DrawUtils.drawGlow(canvas, textures, x + size / HALF, y + size / HALF, size * GLOW_SHARE, size * GLOW_SHARE,
                                   PaletteUtils.fade(theme.getColor(HudThemeUtils.ACCENT), HOVER_GLOW_ALPHA));
            }
        }

        this.drawPortrait(canvas, theme, unit, x + inset, y + inset, size - 2 * inset, size - 2 * inset - barHeight);

        if (combat != null && combat.getMaximumHitPoints() > 0) {
            this.drawBar(canvas, theme, x + barInset, y + size - barInset - barHeight, size - 2 * barInset, barHeight,
                         combat.getHitPoints(), combat.getMaximumHitPoints(), NO_COLOR);
        }
    }

    /**
     * Draws the portrait of a unit's type in its owner's colour, fitted into a box at its own aspect.
     */
    private void drawPortrait(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull UnitView unit, float x, float y, float width, float height) {
        UnitType type = unit.findType();
        Player owner = unit.findOwner();
        Icon portrait = type != null ? theme.get(HudStyles.ICONS).find(HudIcons.PORTRAIT, type) : null;

        if (portrait != null && width > 0 && height > 0) {
            portrait.draw(canvas, x, y, width, height, owner != null ? this.view.getPlayerView(owner).getColor() : PictureRenderer.NO_TEAM_COLOR,
                          PictureRenderer.OPAQUE_WHITE);
        }
    }

    /**
     * Draws a bar of a value on a dark back: in the given colour, or with {@link #NO_COLOR} in the hit point colour of the share.
     */
    private void drawBar(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y, float width, float height,
                         int value, int maximum, int color) {
        StatusBar statusBar = theme.get(HudStyles.STATUS_BAR);
        int shownColor = color != NO_COLOR ? color : statusBar.findHitPointColor(value, maximum);

        canvas.fillRectangle(x, y, width, height, BAR_BACK_COLOR);
        statusBar.draw(canvas, x, y, width, height, value, maximum, shownColor, BAR_BACK_COLOR);
    }

    /**
     * Draws a single unit in full: the portrait in its box at the left, the name, the hit points and the energy beside it with the
     * lines of a unit of the person, and right of them the activity of the unit.
     */
    private void drawUnit(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull UnitView unit, float x, float y) {
        InterfaceScale scale = InterfaceScale.of(theme);
        Font heading = theme.get(InterfaceThemeUtils.HEADING_FONT);
        BoxStyle portraitBox = theme.find(HudThemeUtils.PORTRAIT);
        UnitType type = unit.findType();
        CombatView combat = unit.find(UnitFacets.COMBAT);

        float gap = scale.of(SECTION_GAP);
        float portraitSize = Math.max(Math.min(this.getHeight(), this.getWidth() / HALF), 0);
        float portraitInset = scale.of(PORTRAIT_INSET);
        float left = x + portraitSize + gap;
        float width = Math.max(Math.min(scale.of(DETAILS_WIDTH), x + this.getWidth() - left), 0);
        float lineY = y;

        if (portraitBox != null) {
            portraitBox.draw(canvas, x, y, portraitSize, portraitSize);
        }

        this.drawPortrait(canvas, theme, unit, x + portraitInset, y + portraitInset, portraitSize - 2 * portraitInset,
                          portraitSize - 2 * portraitInset);

        if (type != null) {
            DrawUtils.drawShadowed(canvas, heading, this.gameTexts.getName(type), left, lineY, scale.of(SHADOW_OFFSET),
                                   theme.getColor(HudStyles.NAME_COLOR));
        }

        lineY += heading.getLineHeight() + scale.of(LINE_GAP);

        if (combat != null && combat.getMaximumHitPoints() > 0) {
            lineY = this.drawMeter(canvas, theme, left, lineY, width, combat.getHitPoints(), combat.getMaximumHitPoints(), NO_COLOR);
        }

        if (this.energy != null && this.energy.getMaximumEnergy(unit.getUnit()) > 0) {
            lineY = this.drawMeter(canvas, theme, left, lineY, width, MinuteEnergySystem.getPoints(this.energy, unit.getUnit()),
                                   this.energy.getMaximumEnergy(unit.getUnit()) >> FixedPointUtils.FRACTION_BITS, ENERGY_COLOR);
        }

        if (combat != null && unit.findOwner() == this.view.findViewedPlayer()) {
            this.drawStats(canvas, theme, unit, combat, left, lineY + scale.of(LINE_GAP), width);
        }

        this.drawActivity(canvas, theme, unit, left + width + gap, y, x + this.getWidth());
    }

    /**
     * Draws a meter: a bar of a value with the value over its maximum at its right end, the bar as wide as the room the widest value leaves.
     *
     * @return the top of the next line
     */
    private float drawMeter(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y, float width, int value, int maximum, int color) {
        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(Widget.FONT);
        float barHeight = scale.of(BAR_HEIGHT);

        this.text.setLength(0);
        this.text.append(maximum).append('/').append(maximum);

        float barWidth = Math.max(width - font.measure(this.text) - scale.of(METER_GAP), 0);

        this.text.setLength(0);
        this.text.append(value).append('/').append(maximum);

        this.drawBar(canvas, theme, x, y + (font.getLineHeight() - barHeight) / HALF, barWidth, barHeight, value, maximum, color);
        DrawUtils.drawRight(canvas, font, this.text, x + width, y, scale.of(SHADOW_OFFSET), theme.getColor(HudStyles.TEXT_COLOR));

        return y + font.getLineHeight() + scale.of(LINE_GAP);
    }

    /**
     * Draws the lines under the meters of a unit of the person: the progress of its construction, or its armor, the damage of its weapon,
     * the progress of its research, and for a camp its band and level and its next raise or the progress of its raise.
     */
    private void drawStats(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull UnitView unit, @NotNull CombatView combat,
                           float x, float y, float width) {
        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(Widget.FONT);
        StatusBar statusBar = theme.get(HudStyles.STATUS_BAR);
        ConstructionView construction = unit.find(UnitFacets.CONSTRUCTION);
        ResearchView research = unit.find(UnitFacets.RESEARCH);
        ContentType researched = research != null ? research.findResearchedType() : null;

        int statColor = theme.getColor(HudStyles.STAT_COLOR);
        int progressColor = theme.getColor(HudStyles.PROGRESS_COLOR);
        float lineHeight = font.getLineHeight() + scale.of(LINE_GAP);
        float barHeight = scale.of(BAR_HEIGHT);
        float lineY = y;

        if (construction != null) {
            font.draw(canvas, this.texts.format(HudText.SELECTION_BUILDING, Math.round(construction.getProgress() * PERCENT)), x, lineY, statColor);
            statusBar.drawProgress(canvas, x, lineY + lineHeight, width, barHeight, construction.getProgress(), progressColor, BAR_BACK_COLOR);

            return;
        }

        font.draw(canvas, this.texts.format(HudText.SELECTION_ARMOR, combat.getArmor()), x, lineY, statColor);
        lineY += lineHeight;

        if (combat.getWeaponDamage() > 0) {
            font.draw(canvas, this.texts.format(HudText.SELECTION_DAMAGE, combat.getWeaponDamage(), combat.getKillCount()), x, lineY, statColor);
            lineY += lineHeight;
        }

        if (research != null && researched != null) {
            int percent = Math.round(research.getProgress() * PERCENT);
            String line = this.texts.format(HudText.SELECTION_RESEARCH, this.gameTexts.getName(researched), percent);

            font.draw(canvas, line, x, lineY, statColor);
            statusBar.drawProgress(canvas, x, lineY + lineHeight, width, barHeight, research.getProgress(), progressColor, BAR_BACK_COLOR);

            return;
        }

        CampStatus shownCamps = this.camps;
        String band = shownCamps != null ? shownCamps.describeBand(unit.getUnit()) : null;
        String raise = shownCamps != null ? shownCamps.describeRaise(unit.getUnit()) : null;

        if (shownCamps == null || band == null) {
            return;
        }

        font.draw(canvas, band, x, lineY, statColor);
        lineY += lineHeight;

        if (raise != null) {
            float progress = shownCamps.findRaiseProgress(unit.getUnit());

            font.draw(canvas, raise, x, lineY, statColor);

            if (progress >= 0) {
                statusBar.drawProgress(canvas, x, lineY + lineHeight, width, barHeight, progress, progressColor, BAR_BACK_COLOR);
            }
        }
    }

    /**
     * Draws the lines beside the details of a unit, cut at the limit: the row of its cargo and statuses, the text of its order, what it
     * carries or holds, the state of its device while the person sees the unit and the help line of its type, each only if the unit has it.
     */
    private void drawActivity(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull UnitView unit, float x, float y, float right) {
        Font font = theme.get(Widget.FONT);
        Player person = this.view.findViewedPlayer();
        UnitType type = unit.findType();
        ResourceView resources = unit.find(UnitFacets.RESOURCES);
        ResourceKind carriedKind = resources != null ? resources.findCarriedKind() : null;
        ResourceKind heldKind = resources != null ? resources.findHeldKind() : null;
        String device = person == null || this.view.isUnitVisible(person, unit.getUnit()) ? this.status.describe(unit.getUnit()) : null;
        String help = type != null && unit.findOwner() == person ? this.gameTexts.findHelp(type) : null;

        int statColor = theme.getColor(HudStyles.STAT_COLOR);
        float lineHeight = font.getLineHeight() + InterfaceScale.of(theme).of(LINE_GAP);
        float lineY = y;

        if (x >= right) {
            return;
        }

        canvas.setClip(Math.round(x), Math.round(y), Math.round(right - x), Math.round(this.getHeight()));

        UnitStatusLine shownLine = this.statusLine;
        Player owner = unit.findOwner();
        int teamColor = owner != null ? this.view.getPlayerView(owner).getColor() : PictureRenderer.NO_TEAM_COLOR;
        float rowHeight = shownLine != null ? shownLine.draw(canvas, theme, unit.getUnit(), teamColor, x, lineY, right) : 0;

        if (rowHeight > 0) {
            lineY += rowHeight + InterfaceScale.of(theme).of(LINE_GAP);
        }

        if (this.writeOrderText(unit)) {
            font.draw(canvas, this.text, x, lineY, theme.getColor(HudStyles.ACTIVITY_COLOR));
            lineY += lineHeight;
        }

        if (resources != null && carriedKind != null && resources.getCarriedAmount() > 0) {
            font.draw(canvas, this.texts.format(HudText.SELECTION_CARRYING, resources.getCarriedAmount(), this.gameTexts.getName(carriedKind)),
                      x, lineY, statColor);
            lineY += lineHeight;
        } else if (resources != null && heldKind != null && resources.getHeldAmount() > 0) {
            font.draw(canvas, this.texts.format(HudText.SELECTION_HOLDING, resources.getHeldAmount(), this.gameTexts.getName(heldKind)),
                      x, lineY, statColor);
            lineY += lineHeight;
        }

        if (device != null) {
            font.draw(canvas, device, x, lineY, statColor);
            lineY += lineHeight;
        }

        if (help != null && !help.isEmpty()) {
            font.draw(canvas, help, x, lineY, theme.getColor(HudStyles.TEXT_COLOR));
        }

        canvas.setClip(0, 0, -1, -1);
    }

    /**
     * Writes the text of the current order of a unit into the panel's text, with the name of the order's target where the order names it.
     *
     * @return {@code true} if the order has a text, {@code false} otherwise
     */
    private boolean writeOrderText(@NotNull UnitView unit) {
        OrderTexts shownTexts = this.orderTexts;
        OrderType orderType = unit.findOrderType();
        String orderText = shownTexts != null ? shownTexts.findText(orderType) : null;

        if (shownTexts == null || orderType == null || orderText == null) {
            return false;
        }

        Unit target = unit.findOrderTarget();
        UnitType targetType = target != null && shownTexts.isTargetNamed(orderType) ? this.view.getUnitView(target).findType() : null;

        this.text.setLength(0);

        if (targetType != null) {
            this.text.append(this.gameTexts.format(GameText.ORDER_WITH_TARGET, orderText, this.gameTexts.getName(targetType)));
        } else {
            this.text.append(orderText);
        }

        return true;
    }
}
