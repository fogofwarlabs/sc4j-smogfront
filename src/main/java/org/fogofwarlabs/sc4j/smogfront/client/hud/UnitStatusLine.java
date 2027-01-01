package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.cargo.CargoSystem;
import org.fogofwarlabs.sc4j.engine.client.hud.HudIcons;
import org.fogofwarlabs.sc4j.engine.client.hud.HudStyles;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Icon;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.IconCatalog;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.content.type.StatusType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontStatuses;
import org.fogofwarlabs.sc4j.smogfront.client.ui.DrawUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Draws one row of small icons for a selected unit on the selection panel: the units a transport carries and the wreck it lifts
 * ({@link CargoSystem}, {@link WreckLiftSystem}), each as the portrait of its type, then the statuses that hold the unit ({@link StatusSystem}):
 * slowed, hasted, taken over and hurt over time, each as its icon ({@link HudIcons#COMMAND} with {@link #SLOW}, {@link #HASTE}, {@link #CONTROL} and
 * {@link #DAMAGE}) with the seconds it has left.
 */
public final class UnitStatusLine {
    /**
     * The subject of the icon of a slowed unit ({@link HudIcons#COMMAND}).
     */
    public static final @NotNull String SLOW = "status-slow";
    /**
     * The subject of the icon of a hasted unit ({@link HudIcons#COMMAND}).
     */
    public static final @NotNull String HASTE = "status-haste";
    /**
     * The subject of the icon of a unit another player took over ({@link HudIcons#COMMAND}).
     */
    public static final @NotNull String CONTROL = "status-control";
    /**
     * The subject of the icon of a unit hurt over time ({@link HudIcons#COMMAND}).
     */
    public static final @NotNull String DAMAGE = "status-damage";

    private static final @NotNull List<@NotNull StatusType> STATUSES = List.of(SmogfrontStatuses.SLOW, SmogfrontStatuses.HASTE,
                                                                               SmogfrontStatuses.CONTROL, SmogfrontStatuses.DAMAGE);
    private static final @NotNull List<@NotNull String> STATUS_ICONS = List.of(SLOW, HASTE, CONTROL, DAMAGE);

    private static final int TICKS_PER_SECOND = 20;

    private static final float ICON_SIZE = 22;
    private static final float ICON_GAP = 3;
    private static final float SHADOW_OFFSET = 1;

    private static final int TIME_COLOR = 0xF0E6C8FF;
    private static final int NO_TINT = PictureRenderer.OPAQUE_WHITE;

    private final @NotNull Game game;

    private final @NotNull StringBuilder text;

    /**
     * Creates a {@link UnitStatusLine} instance.
     *
     * @param game the game, which gives the transports and the statuses
     */
    public UnitStatusLine(@NotNull Game game) {
        this.game = game;

        this.text = new StringBuilder();
    }

    /**
     * Draws the row of a unit, cut at the right limit.
     *
     * @param canvas    the canvas
     * @param theme     the theme, which gives the icons and the font
     * @param unit      the unit
     * @param teamColor the packed colour of the unit's owner, for the portraits of its cargo
     * @param x         the left edge of the row
     * @param y         the top edge of the row
     * @param right     the right limit of the row
     * @return the height of the row, {@code 0} if the unit has nothing to show
     */
    public float draw(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull Unit unit, int teamColor, float x, float y, float right) {
        InterfaceScale scale = InterfaceScale.of(theme);
        IconCatalog icons = theme.get(HudStyles.ICONS);
        CargoSystem cargo = this.game.findSystem(CargoSystem.KEY);
        WreckLiftSystem lifts = this.game.findSystem(WreckLiftSystem.KEY);
        StatusSystem statuses = this.game.findSystem(StatusSystem.KEY);
        float size = scale.of(ICON_SIZE);
        float pitch = size + scale.of(ICON_GAP);
        float iconX = x;

        if (cargo != null) {
            for (Unit passenger : cargo.getPassengers(unit)) {
                UnitType type = passenger.findType();

                if (type != null) {
                    iconX = this.drawIcon(canvas, icons.find(HudIcons.PORTRAIT, type), teamColor, iconX, y, size, pitch, right);
                }
            }
        }

        UnitType lifted = lifts != null ? lifts.findLiftedType(unit) : null;

        if (lifted != null) {
            iconX = this.drawIcon(canvas, icons.find(HudIcons.PORTRAIT, lifted), PictureRenderer.NO_TEAM_COLOR, iconX, y, size, pitch, right);
        }

        if (statuses != null) {
            for (int index = 0; index < STATUSES.size(); index++) {
                iconX = this.drawStatus(canvas, theme, icons.find(HudIcons.COMMAND, STATUS_ICONS.get(index)),
                                        statuses.getRemainingTime(unit, STATUSES.get(index)), iconX, y, size, pitch, right);
            }
        }

        return iconX > x ? size : 0;
    }

    /**
     * Draws one icon if it fits before the right limit.
     *
     * @return the left edge of the next icon
     */
    private float drawIcon(@NotNull Canvas canvas, @Nullable Icon icon, int teamColor, float x, float y, float size, float pitch, float right) {
        if (icon == null || x + size > right) {
            return x;
        }

        icon.draw(canvas, x, y, size, size, teamColor, NO_TINT);

        return x + pitch;
    }

    /**
     * Draws the icon of a status that still runs, with its seconds left at its lower right corner.
     *
     * @return the left edge of the next icon
     */
    private float drawStatus(@NotNull Canvas canvas, @NotNull Theme theme, @Nullable Icon icon, int ticks,
                             float x, float y, float size, float pitch, float right) {
        if (ticks <= 0) {
            return x;
        }

        float next = this.drawIcon(canvas, icon, PictureRenderer.NO_TEAM_COLOR, x, y, size, pitch, right);

        if (next == x) {
            return x;
        }

        Font font = theme.get(Widget.FONT);

        this.text.setLength(0);
        this.text.append((ticks + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND);

        DrawUtils.drawRight(canvas, font, this.text, x + size, y + size - font.getLineHeight(), InterfaceScale.of(theme).of(SHADOW_OFFSET),
                            TIME_COLOR);

        return next;
    }
}
