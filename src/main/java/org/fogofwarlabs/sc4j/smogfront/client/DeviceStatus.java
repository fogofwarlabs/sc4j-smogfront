package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Describes the state of a device or of a unit that holds one in one short line, and draws the line of the one selected unit on the
 * selection panel, in the row of the unit's name, after the name:
 * <ul>
 *     <li>a device that can be stopped: that it runs, and whose unit holds it, the person's, an ally's or an enemy's;</li>
 *     <li>a stopped device: that it is stopped, or the seconds until its holder starts it again;</li>
 *     <li>every other device that makes smog: whether a complete building stands on it;</li>
 *     <li>a unit that holds a device: what it earns per second, the seconds until it starts its stopped device again, or that it earns
 *     nothing.</li>
 * </ul>
 * A unit the person does not see shows no line.
 */
public final class DeviceStatus {
    private static final int SECOND_MILLISECONDS = 1000;

    private static final int TEXT_COLOR = 0xE6D49AFF;
    private static final float PADDING = 6;
    private static final float NAME_GAP = 18;

    private final @NotNull Game game;
    private final @NotNull GameView view;
    private final @NotNull SmogfrontContent content;
    private final @NotNull GameTexts texts;
    private final @NotNull Font font;

    private final @NotNull TypeTable<UnitType> unitTypes;

    /**
     * Creates a {@link DeviceStatus} instance.
     *
     * @param game    the game, which gives the devices
     * @param view    the read-only view of the game
     * @param content the game's content, which gives the resource kinds
     * @param texts   the game's texts
     * @param font    the font of the line
     */
    public DeviceStatus(@NotNull Game game, @NotNull GameView view, @NotNull SmogfrontContent content, @NotNull GameTexts texts, @NotNull Font font) {
        this.game    = game;
        this.view    = view;
        this.content = content;
        this.texts   = texts;
        this.font    = font;

        this.unitTypes = game.getContent().getTable(UnitType.KIND);
    }

    /**
     * Describes the state of a unit as a device or as the holder of one.
     *
     * @param unit the unit
     * @return the line, or {@code null} for a unit that is no device and holds none
     */
    public @Nullable String describe(@NotNull Unit unit) {
        DeviceSystem devices = this.game.getSystem(DeviceSystem.KEY);
        UnitType type = unit.findType();

        if (type == null) {
            return null;
        }

        if (devices.canStop(unit)) {
            return this.describeHolder(devices.findHolder(unit));
        }

        if (devices.isStopped(unit)) {
            int restart = devices.getRestartTime(unit);

            return restart > 0 ? this.describeRestart(restart) : this.texts.get(GameText.DEVICE_STOPPED);
        }

        if (this.unitTypes.get(DeviceProperties.SMOG_RADIUS, type) > 0) {
            return this.texts.get(devices.isSealed(unit) ? GameText.DEVICE_CAPPED : GameText.DEVICE_OPEN);
        }

        Unit device = devices.findDevice(unit);

        if (device == null) {
            return null;
        }

        for (ResourceKind kind : this.content.getResourceKinds()) {
            int income = devices.getIncome(unit, kind);

            if (income > 0) {
                return this.texts.format(GameText.DEVICE_INCOME, income, this.texts.getName(kind));
            }
        }

        int restart = devices.isStopped(device) && unit.isComplete() ? devices.getRestartTime(device) : 0;

        return restart > 0 ? this.describeRestart(restart) : this.texts.get(GameText.DEVICE_NO_INCOME);
    }

    /**
     * Describes the holder of a running device: whose it is for the person and the name of its unit type, or nothing for a free device and
     * for a building that stands on the device.
     */
    private @NotNull String describeHolder(@Nullable Unit holder) {
        UnitType holderType = holder != null ? holder.findType() : null;
        Player owner = holder != null ? holder.findOwner() : null;
        Player person = this.view.findViewedPlayer();

        if (holderType == null || owner == null || this.unitTypes.get(DeviceProperties.CAPTURE, holderType) == null) {
            return this.texts.get(GameText.DEVICE_RUNNING);
        }

        boolean hostile = owner != person && person != null && this.view.getRelations().isEnemy(person, owner);
        GameText side = owner == person ? GameText.DEVICE_RUNNING_OWN
                                        : hostile ? GameText.DEVICE_RUNNING_ENEMY : GameText.DEVICE_RUNNING_ALLIED;

        return this.texts.format(side, this.texts.getName(holderType));
    }

    private @NotNull String describeRestart(int ticks) {
        int milliseconds = ticks * SmogfrontRules.TICK_MILLISECONDS;

        return this.texts.format(GameText.DEVICE_RESTARTS, (milliseconds + SECOND_MILLISECONDS - 1) / SECOND_MILLISECONDS);
    }


    /**
     * Draws the line of a selection on the selection panel: nothing unless exactly one unit is selected, the person sees it and it has a
     * line.
     *
     * @param canvas    the canvas, begun
     * @param panel     the widget of the selection panel, laid out
     * @param selection the selected units
     */
    public void draw(@NotNull Canvas canvas, @NotNull Widget panel, @NotNull List<@NotNull Unit> selection) {
        Player person = this.view.findViewedPlayer();

        if (selection.size() != 1 || !panel.isVisible() || person != null && !this.view.isUnitVisible(person, selection.getFirst())) {
            return;
        }

        UnitType type = selection.getFirst().findType();
        String line = this.describe(selection.getFirst());

        if (type != null && line != null) {
            this.font.draw(canvas, line, panel.getLeft() + PADDING + this.font.measure(this.texts.getName(type)) + NAME_GAP,
                           panel.getTop() + PADDING, TEXT_COLOR);
        }
    }
}
