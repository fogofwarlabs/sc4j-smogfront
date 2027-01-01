package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.client.command.CommandAction;
import org.fogofwarlabs.sc4j.engine.client.command.CommandIssuer;
import org.fogofwarlabs.sc4j.engine.client.hud.*;
import org.fogofwarlabs.sc4j.engine.client.input.*;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.text.StyledText;
import org.fogofwarlabs.sc4j.engine.client.ui.Button;
import org.fogofwarlabs.sc4j.engine.client.ui.Tooltip;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.ButtonStyle;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Icon;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.client.view.ContentNames;
import org.fogofwarlabs.sc4j.engine.content.economy.ResourceCost;
import org.fogofwarlabs.sc4j.engine.content.economy.TypeAmounts;
import org.fogofwarlabs.sc4j.engine.content.type.CapacityKind;
import org.fogofwarlabs.sc4j.smogfront.client.ui.DrawUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceTextures;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shows the command buttons of the selection in a grid of square cells on the game's HUD, the game's {@link CommandDisplay}.
 * <p>
 * The grid lays its cells as large squares as its bounds allow, centred in them with the gap {@value #BUTTON_GAP} in whole pixels at the
 * interface scale of the theme ({@link InterfaceScale}). Every cell shows a box of the theme's HUD button style: an empty cell the normal
 * box darkened, a cell with a button the box of the button's state, and on it the button's picture fitted into the square inside the
 * theme's icon inset ({@link Button#ICON_INSET}) at its own aspect, or the button's label where it has no picture. The highlight of the
 * hovered cell eases in and out. A button is greyed while nothing is selected or its action is refused for the selection ({@link
 * CommandAction#findRefusal}), shows pressed while the pointer holds it, and shows pressed with a glow of the faction's accent ({@link
 * HudThemeUtils#ACCENT}) while its action waits for its target. The button of what the active unit does ({@link Lights}) shows lit: in its
 * hovered box with a steady glow and a rim of the accent. A button whose action cools down shows the share still to go as a shade over its
 * picture ({@link Shades}). A press on a button runs its action through the issuer, queued with Shift; the issuer reports the refusal of a
 * greyed one. The key of each button runs its action through the issuer's key bindings, except Escape, which {@link #runEscape} serves so
 * that the key stays free while its button is greyed.
 * <p>
 * The grid keeps the open page of the card ({@link CommandPage}).
 * <p>
 * The pointer resting on a button for {@value #TOOLTIP_DELAY} milliseconds shows the button's tooltip over the grid: the label with the
 * key, the cost, the button's description and why the action is refused or will wait.
 */
public final class CommandGrid extends Widget implements CommandDisplay {
    /**
     * The time the pointer rests on a button before its tooltip shows, in milliseconds.
     */
    public static final long TOOLTIP_DELAY = 350;
    /**
     * The gap between two cells at the interface scale {@code 1}.
     */
    public static final float BUTTON_GAP = 4;

    private static final float LABEL_INSET = 3;
    private static final float GLOW_SHARE = 0.75f;
    private static final float HOVER_GLOW_ALPHA = 0.22f;
    private static final float HELD_GLOW_ALPHA = 0.5f;
    private static final float LIT_GLOW_ALPHA = 0.42f;
    private static final float LIT_RIM_INSET = 3;
    private static final float LIT_RIM_THICKNESS = 2;
    private static final float HALF = 2;

    private static final float RISE_MILLISECONDS = 90;
    private static final float FALL_MILLISECONDS = 260;
    private static final long NANOSECONDS_PER_MILLISECOND = 1_000_000;

    private static final int EMPTY_SHADE = 0x00000070;
    private static final int GREYED_COLOR = 0x7C7C7CB0;
    private static final int COOLDOWN_SHADE = 0x000000A8;

    private static final int NO_CELL = -1;

    private static final @NotNull String ESCAPE_KEY_NAME = "Esc";

    /**
     * Gives the share of a command button's cooldown still to go.
     */
    @FunctionalInterface
    public interface Shades {
        /**
         * Finds the share of a button's cooldown still to go.
         *
         * @param button the button
         * @return the share from {@code 0} (ready) to {@code 1} (just used)
         */
        float findShade(@NotNull CommandButton button);
    }

    /**
     * Finds the button the card lights for what the selection does.
     */
    @FunctionalInterface
    public interface Lights {
        /**
         * Finds the lit button among the buttons of the card.
         *
         * @param buttons the buttons the card shows
         * @return the lit button, one of the buttons, or {@code null} for none
         */
        @Nullable CommandButton findLit(@NotNull List<@NotNull CommandButton> buttons);
    }

    /**
     * Returns the gap between the cells of the grid at an interface scale, in whole pixels.
     *
     * @param scale the interface scale
     * @return the gap
     */
    public static int getGap(@NotNull InterfaceScale scale) {
        return scale.round(BUTTON_GAP);
    }

    /**
     * Writes the key of a button as its tooltip shows it: the capital of a character key, {@code Esc} for Escape, else the key's name.
     */
    private static @NotNull String writeKey(@NotNull Hotkey hotkey) {
        if (hotkey.isCharacter()) {
            return new String(Character.toChars(hotkey.getCharacter())).toUpperCase(Locale.ROOT);
        }

        return hotkey.getKey() == Key.ESCAPE ? ESCAPE_KEY_NAME : hotkey.getKey().name();
    }

    private static boolean isEscape(@Nullable Hotkey hotkey) {
        return hotkey != null && !hotkey.isCharacter() && hotkey.getKey() == Key.ESCAPE;
    }

    /**
     * Draws the rim of a lit cell: a line of the faction's accent just inside the bevel of the button.
     */
    private static void drawRim(@NotNull Canvas canvas, @NotNull Theme theme, float cellX, float cellY, float size, int color) {
        InterfaceScale scale = InterfaceScale.of(theme);
        float inset = scale.round(LIT_RIM_INSET);
        float thickness = Math.max(scale.round(LIT_RIM_THICKNESS), 1);
        float left = cellX + inset;
        float top = cellY + inset;
        float side = size - 2 * inset;

        if (side <= 2 * thickness) {
            return;
        }

        canvas.fillRectangle(left, top, side, thickness, color);
        canvas.fillRectangle(left, top + side - thickness, side, thickness, color);
        canvas.fillRectangle(left, top + thickness, thickness, side - 2 * thickness, color);
        canvas.fillRectangle(left + side - thickness, top + thickness, thickness, side - 2 * thickness, color);
    }


    private final @NotNull CommandIssuer issuer;

    private final @NotNull ContentNames names;
    private final @NotNull HudTexts texts;

    private final @NotNull List<@NotNull CommandButton> buttons;
    private @Nullable CommandButton @NotNull [] cells;
    private float @NotNull [] fades;

    private int columns;
    private int rows;

    private @NotNull CommandPage page;

    private @Nullable Shades shades;
    private @Nullable Lights lights;
    private @Nullable CommandButton lit;

    private final @NotNull Tooltip tooltip;
    private final @NotNull StringBuilder text;

    private float pointerX;
    private float pointerY;

    private int restingCell;
    private long restingSince;
    private long drawnAt;

    /**
     * Creates a {@link CommandGrid} instance without buttons and without an open page.
     *
     * @param issuer  the issuer that runs the buttons' actions and holds their key bindings
     * @param font    the font of the tooltip, at the HUD's interface scale
     * @param names   the names of the resource and capacity kinds, for the costs
     * @param texts   the engine texts of the run's locale, for the costs and the refusals
     * @param columns the number of button columns
     * @param rows    the number of button rows
     */
    public CommandGrid(@NotNull CommandIssuer issuer, @NotNull Font font, @NotNull ContentNames names, @NotNull HudTexts texts,
                       int columns, int rows) {
        this.issuer = issuer;

        this.names = names;
        this.texts = texts;

        this.buttons = new ArrayList<>();
        this.cells   = new CommandButton[columns * rows];
        this.fades   = new float[columns * rows];

        this.columns = columns;
        this.rows    = rows;

        this.page = CommandPage.ROOT;

        this.shades = null;
        this.lights = null;
        this.lit    = null;

        this.tooltip = new Tooltip(font);
        this.text    = new StringBuilder();

        this.pointerX = -1;
        this.pointerY = -1;

        this.restingCell  = NO_CELL;
        this.restingSince = 0;
        this.drawnAt      = 0;
    }

    /**
     * @return the widget that shows the part in the HUD layer, the same widget for the whole life of the part: the grid itself
     */
    @Override
    public @NotNull Widget getWidget() {
        return this;
    }

    /**
     * @return a copy of the shown buttons in the order they were set
     */
    @Override
    public @NotNull List<@NotNull CommandButton> getButtons() {
        return List.copyOf(this.buttons);
    }

    /**
     * Sets the shown buttons: a button that names its cell shows there, the others take the free cells row by row
     * ({@link CommandDisplay#findCells}).
     * <p>
     * The keys of the replaced buttons leave the issuer's key bindings and those of the new buttons join them, except Escape.
     *
     * @param buttons the buttons; the ones without a cell in the order they take the free cells
     * @throws IllegalArgumentException if the buttons do not fit the grid ({@link CommandDisplay#findCells} returns {@code null})
     */
    @Override
    public void setButtons(@NotNull List<@NotNull CommandButton> buttons) {
        int[] placed = CommandDisplay.findCells(buttons, this.columns, this.rows);

        if (placed == null) {
            throw Exceptions.newIllegalArgumentException("{0} buttons do not fit the cells of a {1}x{2} command grid",
                                                         buttons.size(), this.columns, this.rows);
        }

        KeyBindingTable<CommandAction> bindings = this.issuer.getBindings();
        CommandButton[] shown = new CommandButton[this.columns * this.rows];

        for (CommandButton replaced : this.buttons) {
            Hotkey hotkey = replaced.findHotkey();
            KeyBinding<CommandAction> binding = hotkey != null ? bindings.find(hotkey) : null;

            if (hotkey != null && binding != null && binding.getAction() == replaced.getAction()) {
                bindings.unbind(hotkey);
            }
        }

        this.buttons.clear();
        this.buttons.addAll(buttons);

        for (int index = 0; index < buttons.size(); index++) {
            CommandButton button = buttons.get(index);
            Hotkey hotkey = button.findHotkey();

            shown[placed[index]] = button;

            if (hotkey != null && button.isEnabled() && !isEscape(hotkey)) {
                bindings.bind(hotkey, button.getAction(), false);
            }
        }

        this.cells       = shown;
        this.restingCell = NO_CELL;

        if (this.fades.length != shown.length) {
            this.fades = new float[shown.length];
        }
    }

    /**
     * @return the number of button cells: the grid's columns times its rows
     */
    @Override
    public int getCellCount() {
        return this.columns * this.rows;
    }

    /**
     * Sets the grid of the buttons, for example from the HUD layout: the buttons keep their cells in the new grid, or are all dropped if they do
     * not all fit it.
     *
     * @param columns the number of button columns
     * @param rows    the number of button rows
     * @throws IllegalArgumentException if a count is not positive
     */
    @Override
    public void setGrid(int columns, int rows) {
        if (columns < 1 || rows < 1) {
            throw Exceptions.newIllegalArgumentException("Invalid command grid of {0} columns and {1} rows", columns, rows);
        }

        if (columns == this.columns && rows == this.rows) {
            return;
        }

        List<CommandButton> kept = CommandDisplay.findCells(this.buttons, columns, rows) != null ? List.copyOf(this.buttons) : List.of();

        this.columns = columns;
        this.rows    = rows;

        this.setButtons(kept);
    }

    /**
     * Returns the open page.
     *
     * @return the open page, {@link CommandPage#ROOT} while no other page is open
     */
    @Override
    public @NotNull CommandPage getPage() {
        return this.page;
    }

    /**
     * Opens a page in place of the open one; {@link CommandPage#ROOT} closes the open page.
     *
     * @param page the page
     */
    @Override
    public void openPage(@NotNull CommandPage page) {
        this.page = page;
    }

    /**
     * Sets the shares of the buttons' cooldowns still to go.
     *
     * @param shades the shares, or {@code null} for none
     */
    public void setShades(@Nullable Shades shades) {
        this.shades = shades;
    }

    /**
     * Sets what finds the button the card lights for what the selection does.
     *
     * @param lights the finder, or {@code null} for no lit button
     */
    public void setLights(@Nullable Lights lights) {
        this.lights = lights;
    }

    /**
     * Returns whether the widget takes presses of every pointer button on it; such presses do not reach what lies under its layer. The default
     * is {@code false}.
     *
     * @return {@code true} always: the grid takes every press on it
     */
    @Override
    public boolean isSolid() {
        return true;
    }

    /**
     * @return {@code true} always: the grid takes presses
     */
    @Override
    public boolean isPressable() {
        return true;
    }

    private float getCellGap() {
        return getGap(InterfaceScale.of(this.getTheme()));
    }

    /**
     * @return the side of a cell: the largest square the grid's bounds give each cell
     */
    private float getCellSize() {
        float gap = this.getCellGap();
        float byWidth = (this.getWidth() - (this.columns - 1) * gap) / this.columns;
        float byHeight = (this.getHeight() - (this.rows - 1) * gap) / this.rows;

        return Math.max(Math.min(byWidth, byHeight), 0);
    }

    private float getGridLeft() {
        return (this.getWidth() - this.columns * this.getCellSize() - (this.columns - 1) * this.getCellGap()) / HALF;
    }

    private float getGridTop() {
        return (this.getHeight() - this.rows * this.getCellSize() - (this.rows - 1) * this.getCellGap()) / HALF;
    }

    private boolean isAvailable(@NotNull CommandButton button) {
        return !this.issuer.getSelection().isEmpty() && button.isEnabled() && button.getAction().findRefusal(this.issuer) == null;
    }


    /**
     * Runs the action of the button with the Escape key, unless the button is greyed.
     *
     * @return {@code true} if the grid has an available button with the Escape key and its action ran, {@code false} otherwise
     */
    public boolean runEscape() {
        for (CommandButton button : this.buttons) {
            if (isEscape(button.findHotkey()) && this.isAvailable(button)) {
                return this.issuer.run(button.getAction(), false);
            }
        }

        return false;
    }

    /**
     * Finds the cell at a point of the widget.
     *
     * @return the index of the cell, row by row, or {@link #NO_CELL} if the point is on none
     */
    private int findCellAt(float x, float y) {
        float gap = this.getCellGap();
        float pitch = this.getCellSize() + gap;
        float gridX = x - this.getGridLeft();
        float gridY = y - this.getGridTop();

        if (gridX < 0 || gridY < 0 || pitch <= gap || gridX % pitch >= pitch - gap || gridY % pitch >= pitch - gap) {
            return NO_CELL;
        }

        int column = (int) (gridX / pitch);
        int row = (int) (gridY / pitch);

        return column < this.columns && row < this.rows ? row * this.columns + column : NO_CELL;
    }

    /**
     * Called when the pointer moves over the widget while it is hovered and holds no press.
     * <p>
     * Keeps the pointer's place for the highlight and the tooltip of the button under it.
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
     * A press on a button runs its action through the issuer, queued with Shift.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if the press was on a button (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onPressed(float x, float y) {
        UiLayer layer = this.findLayer();
        int cell = this.findCellAt(x, y);
        CommandButton button = cell != NO_CELL ? this.cells[cell] : null;

        this.pointerX = x;
        this.pointerY = y;

        if (button == null || !button.isEnabled()) {
            return false;
        }

        this.restingCell = NO_CELL;
        this.issuer.run(button.getAction(), layer != null && (layer.getModifiers() & KeyModifier.SHIFT.getMask()) != 0);

        return true;
    }


    /**
     * Draws the widget itself, without its children: the theme's command card box and the cells with their buttons.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        float size = this.getCellSize();
        float pitch = size + this.getCellGap();
        float left = x + this.getGridLeft();
        float top = y + this.getGridTop();
        int hovered = this.isHovered() ? this.findCellAt(this.pointerX, this.pointerY) : NO_CELL;
        long now = System.nanoTime();
        float elapsed = this.drawnAt == 0 ? 0 : (now - this.drawnAt) / (float) NANOSECONDS_PER_MILLISECOND;

        this.drawnAt = now;

        theme.get(HudStyles.COMMAND_CARD).draw(canvas, x, y, this.getWidth(), this.getHeight());

        if (hovered != this.restingCell) {
            this.restingCell  = hovered;
            this.restingSince = now;
        }

        this.lit = this.lights != null ? this.lights.findLit(this.buttons) : null;

        for (int cell = 0; cell < this.cells.length; cell++) {
            float target = cell == hovered && this.cells[cell] != null ? 1 : 0;
            float step = elapsed / (target > this.fades[cell] ? RISE_MILLISECONDS : FALL_MILLISECONDS);

            this.fades[cell] = target > this.fades[cell] ? Math.min(target, this.fades[cell] + step) : Math.max(target, this.fades[cell] - step);

            this.drawCell(canvas, theme, cell, left + cell % this.columns * pitch, top + cell / this.columns * pitch, size, cell == hovered);
        }
    }

    /**
     * Draws a cell: its box, and the picture or label of its button with the highlight and the shade of its cooldown.
     */
    private void drawCell(@NotNull Canvas canvas, @NotNull Theme theme, int cell, float cellX, float cellY, float size, boolean hovered) {
        ButtonStyle style = theme.get(HudStyles.BUTTON);
        CommandButton button = this.cells[cell];

        if (button == null) {
            style.getNormal().draw(canvas, cellX, cellY, size, size);
            canvas.fillRectangle(cellX, cellY, size, size, EMPTY_SHADE);

            return;
        }

        InterfaceTextures textures = theme.find(HudThemeUtils.TEXTURES);
        int accent = theme.getColor(HudThemeUtils.ACCENT);
        float inset = theme.getSize(Button.ICON_INSET);
        float iconSize = Math.max(size - 2 * inset, 0);
        float centerX = cellX + size / HALF;
        float centerY = cellY + size / HALF;

        boolean available = this.isAvailable(button);
        boolean held = this.issuer.findPendingAction() == button.getAction();
        boolean pressed = held || hovered && this.isPressed();
        boolean lit = button == this.lit && !pressed;

        float glow = held ? HELD_GLOW_ALPHA : Math.max(HOVER_GLOW_ALPHA * this.fades[cell], lit ? LIT_GLOW_ALPHA : 0);
        float shade = this.shades != null && available ? this.shades.findShade(button) : 0;
        Icon icon = button.findIcon(theme.get(HudStyles.ICONS));

        style.findStyle(available, pressed, hovered || lit).draw(canvas, cellX, cellY, size, size);

        if (lit) {
            drawRim(canvas, theme, cellX, cellY, size, accent);
        }

        if (textures != null && available && glow > 0) {
            DrawUtils.drawGlow(canvas, textures, centerX, centerY, size * GLOW_SHARE, size * GLOW_SHARE, PaletteUtils.fade(accent, glow));
        }

        if (icon != null) {
            icon.draw(canvas, cellX + inset, cellY + inset, iconSize, iconSize, PictureRenderer.NO_TEAM_COLOR,
                      available ? PictureRenderer.OPAQUE_WHITE : GREYED_COLOR);
        } else {
            Font font = theme.get(Widget.FONT);

            canvas.setClip(Math.round(cellX + LABEL_INSET), Math.round(cellY), Math.round(size - 2 * LABEL_INSET), Math.round(size));
            font.draw(canvas, button.getLabel(), cellX + LABEL_INSET, centerY - font.getLineHeight() / HALF,
                      available ? PaletteUtils.TEXT : PaletteUtils.TEXT_MUTED);
            canvas.setClip(0, 0, -1, -1);
        }

        if (shade > 0) {
            canvas.fillRectangle(cellX + inset, cellY + inset, iconSize, iconSize * Math.min(shade, 1), COOLDOWN_SHADE);
        }
    }

    /**
     * Draws the part of the widget shown over all widgets of its layer; called after every widget is drawn: the tooltip of the button the
     * pointer rests on.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawOverlay(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        int cell = this.isHovered() ? this.restingCell : NO_CELL;
        CommandButton button = cell != NO_CELL ? this.cells[cell] : null;

        if (button == null || (System.nanoTime() - this.restingSince) / NANOSECONDS_PER_MILLISECOND < TOOLTIP_DELAY) {
            return;
        }

        boolean selected = !this.issuer.getSelection().isEmpty();
        CommandAction action = button.getAction();
        Hotkey hotkey = button.findHotkey();
        StyledText description = button.findDescription();
        ActionVerdict refusal = selected ? action.findRefusal(this.issuer) : null;
        ActionVerdict warning = refusal == null && selected ? action.findWarning(this.issuer) : null;
        Tooltip shown = this.tooltip;

        shown.clear();
        shown.addLine(hotkey != null ? button.getLabel() + " (" + writeKey(hotkey) + ")" : button.getLabel(), theme.getColor(HudStyles.TEXT_COLOR));
        shown.addLine(this.writeCost(action).toString(), theme.getColor(HudStyles.COST_COLOR));

        if (description != null) {
            shown.addLine(description, theme.getColor(HudStyles.STAT_COLOR));
        }

        if (refusal != null) {
            shown.addLine(this.texts.describe(refusal, this.names), theme.getColor(HudStyles.REFUSAL_COLOR));
        } else if (warning != null) {
            shown.addLine(this.texts.describe(warning, this.names), theme.getColor(HudStyles.WARNING_COLOR));
        }

        shown.draw(canvas, theme, x + this.getGridLeft() + cell % this.columns * (this.getCellSize() + this.getCellGap()), y,
                   y + this.getHeight());
    }

    private @NotNull StringBuilder writeCost(@NotNull CommandAction action) {
        ResourceCost cost = action.getCost();
        TypeAmounts<CapacityKind> capacityCost = action.getCapacityCost();
        StringBuilder written = this.text;
        String separator = this.texts.get(HudText.COST_SEPARATOR);

        written.setLength(0);

        for (int index = 0; index < cost.getCount(); index++) {
            if (!written.isEmpty()) {
                written.append(separator);
            }

            written.append(this.texts.format(HudText.COST, cost.getAmount(index), this.names.getName(cost.getKind(index))));
        }

        for (int index = 0; index < capacityCost.getCount(); index++) {
            if (!written.isEmpty()) {
                written.append(separator);
            }

            written.append(this.texts.format(HudText.COST, capacityCost.getAmount(index), this.names.getName(capacityCost.getType(index))));
        }

        return written;
    }
}
