package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.client.hud.HudIcons;
import org.fogofwarlabs.sc4j.engine.client.hud.HudStyles;
import org.fogofwarlabs.sc4j.engine.client.hud.ResourceDisplay;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.BoxStyle;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Icon;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.IconCatalog;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.client.view.ContentNames;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.content.type.CapacityKind;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.client.run.Seat;
import org.fogofwarlabs.sc4j.smogfront.client.ui.DrawUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows the resources and the capacities of the player at this machine, or of the viewed player without one, on a plate that hangs from the
 * top right corner of the game's HUD, the game's {@link ResourceDisplay}, at the interface scale of the theme ({@link InterfaceScale}).
 * <p>
 * The plate is the theme's resource bar box ({@link HudStyles#RESOURCE_BAR}), as wide as its entries: each resource kind with its icon and
 * amount, then each capacity kind with its icon and its used over its provided amount; a kind without icon shows its name. Without a player
 * at this machine the viewed player's name leads the entries in the player's colour, and without a viewed player either the HUD's frame
 * ({@link HudThemeUtils#FRAME}) shows a row of entries for each side of the game ({@link #setSides}), one under the other. The widget spans
 * the top of the screen and takes presses only on the plate.
 */
public final class ResourcePlate extends Widget implements ResourceDisplay {
    private static final float PADDING = 22;
    private static final float ENTRY_GAP = 18;
    private static final float ICON_SIZE = 20;
    private static final float ICON_GAP = 5;
    private static final float TEXT_RISE = 2;
    private static final float SHADOW_OFFSET = 1;
    private static final float HALF = 2;

    private static final int OPAQUE_ALPHA = 0xFF;

    private final @NotNull GameView view;
    private final @NotNull ContentNames names;

    private final @NotNull StringBuilder text;

    private @Nullable Player viewedPlayer;
    private float plateWidth;

    private final @NotNull List<@NotNull Seat> sides;

    /**
     * Creates a {@link ResourcePlate} instance without viewed player.
     *
     * @param view  the read-only view of the game
     * @param names the names of the resource and capacity kinds without icon
     */
    public ResourcePlate(@NotNull GameView view, @NotNull ContentNames names) {
        this.view  = view;
        this.names = names;

        this.text = new StringBuilder();

        this.viewedPlayer = null;
        this.plateWidth   = 0;

        this.sides = new ArrayList<>();
    }

    /**
     * @return the widget that shows the part in the HUD layer, the same widget for the whole life of the part: the plate itself
     */
    @Override
    public @NotNull Widget getWidget() {
        return this;
    }

    /**
     * @return the player whose resources the plate shows, or {@code null} for those of the sides
     */
    @Override
    public @Nullable Player findViewedPlayer() {
        return this.viewedPlayer;
    }

    /**
     * Sets the player whose resources the plate shows.
     *
     * @param player the player, or {@code null} for the resources of the sides
     * @param name   the name of the player, which the plate does not show
     */
    @Override
    public void setViewedPlayer(@Nullable Player player, @NotNull String name) {
        this.viewedPlayer = player;
    }

    /**
     * Sets the sides the plate shows while there is no viewed player, in their order.
     *
     * @param sides the sides, copied
     */
    public void setSides(@NotNull List<@NotNull Seat> sides) {
        this.sides.clear();
        this.sides.addAll(sides);
    }

    /**
     * Returns whether the widget takes presses of every pointer button on it; such presses do not reach what lies under its layer. The default
     * is {@code false}.
     *
     * @return {@code true} always: the plate takes every press on it
     */
    @Override
    public boolean isSolid() {
        return true;
    }

    /**
     * Checks whether a point is on the widget: on the plate as last drawn.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if the point is inside the plate, {@code false} otherwise
     */
    @Override
    public boolean contains(float x, float y) {
        return super.contains(x, y) && x >= this.getWidth() - this.plateWidth;
    }


    /**
     * Draws the widget itself, without its children: the plate and the entries of the shown player, or a row for each side; nothing without either.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        int rowCount = this.viewedPlayer != null ? 1 : this.sides.size();

        if (rowCount == 0) {
            this.plateWidth = 0;

            return;
        }

        InterfaceScale scale = InterfaceScale.of(theme);
        float padding = scale.of(PADDING);
        float right = x + this.getWidth();
        float rowHeight = this.getHeight();
        float contentWidth = 0;

        for (int row = 0; row < rowCount; row++) {
            contentWidth = Math.max(contentWidth, this.drawRow(canvas, theme, row, 0, y, false));
        }

        this.plateWidth = contentWidth + 2 * padding;

        BoxStyle plate = theme.get(rowCount == 1 ? HudStyles.RESOURCE_BAR : HudThemeUtils.FRAME);

        plate.draw(canvas, right - this.plateWidth, y, this.plateWidth, rowHeight * rowCount);

        for (int row = 0; row < rowCount; row++) {
            this.drawRow(canvas, theme, row, right - padding - contentWidth, y + rowHeight * row, true);
        }
    }

    /**
     * Measures or draws a row from a left edge: the entries of the viewed player, or without one those of the side of the row led by its name.
     *
     * @return the width of the entries
     */
    private float drawRow(@NotNull Canvas canvas, @NotNull Theme theme, int row, float left, float top, boolean drawn) {
        Player shown = this.viewedPlayer;

        if (shown != null) {
            return this.drawEntries(canvas, theme, shown, null, left, top, drawn);
        }

        Seat side = this.sides.get(row);

        return this.drawEntries(canvas, theme, side.getPlayer(), side.getName(), left, top, drawn);
    }

    /**
     * Measures or draws the entries of a player from a left edge, led by the player's name if one is given.
     *
     * @return the width of the entries
     */
    private float drawEntries(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull Player player, @Nullable String name,
                              float left, float top, boolean drawn) {
        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(Widget.FONT);
        IconCatalog icons = theme.get(HudStyles.ICONS);
        float textY = top + (this.getHeight() - font.getLineHeight()) / HALF - scale.of(TEXT_RISE);
        float entryGap = scale.of(ENTRY_GAP);
        float x = left;

        if (name != null) {
            int color = this.view.getPlayerView(player).getColor() << Byte.SIZE | OPAQUE_ALPHA;

            this.text.setLength(0);
            this.text.append(name);

            x += this.drawEntry(canvas, theme, null, textY, x, top, color, drawn) + entryGap;
        }

        for (ResourceKind kind : this.view.getResourceKinds()) {
            Icon icon = icons.find(HudIcons.RESOURCE, kind);

            this.text.setLength(0);

            if (icon == null) {
                this.text.append(this.names.getName(kind)).append(' ');
            }

            this.text.append(this.view.getResourceAmount(player, kind));
            x += this.drawEntry(canvas, theme, icon, textY, x, top, PaletteUtils.TEXT, drawn) + entryGap;
        }

        List<CapacityKind> capacities = this.view.getCapacityKinds();

        for (CapacityKind kind : capacities) {
            Icon icon = icons.find(HudIcons.CAPACITY, kind);
            int used = this.view.getCapacityUsed(player, kind);
            int provided = this.view.getCapacityProvided(player, kind);

            this.text.setLength(0);

            if (icon == null) {
                this.text.append(this.names.getName(kind)).append(' ');
            }

            this.text.append(used).append('/').append(provided);
            x += this.drawEntry(canvas, theme, icon, textY, x, top, used > provided ? PaletteUtils.DANGER : PaletteUtils.TEXT, drawn) + entryGap;
        }

        return Math.max(x - left - entryGap, 0);
    }

    /**
     * Measures or draws one entry, the icon and the panel's text.
     *
     * @return the width of the entry
     */
    private float drawEntry(@NotNull Canvas canvas, @NotNull Theme theme, @Nullable Icon icon,
                            float textY, float left, float top, int color, boolean drawn) {
        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(Widget.FONT);
        float iconSize = scale.of(ICON_SIZE);
        float iconWidth = icon != null ? iconSize + scale.of(ICON_GAP) : 0;

        if (drawn) {
            if (icon != null) {
                icon.draw(canvas, left, top + (this.getHeight() - iconSize) / HALF - scale.of(TEXT_RISE), iconSize, iconSize,
                          PictureRenderer.NO_TEAM_COLOR, PictureRenderer.OPAQUE_WHITE);
            }

            DrawUtils.drawShadowed(canvas, font, this.text, left + iconWidth, textY, scale.of(SHADOW_OFFSET), color);
        }

        return iconWidth + font.measure(this.text);
    }
}
