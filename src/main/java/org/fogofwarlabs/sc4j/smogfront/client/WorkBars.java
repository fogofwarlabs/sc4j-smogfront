package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.Transformation;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeKind;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Draws the progress bars of the work of the units the viewed player sees:
 * <ul>
 *     <li>over a unit that swaps its module ({@link ModeKind#MODULE}), the share of the swap time that has passed;</li>
 *     <li>under a unit another unit repairs in this tick ({@link RepairSystem#isRepairing}), the share of its hit points it has;</li>
 *     <li>under a wreck that has lost alloy ({@link WreckSystem#getFullAmount}), the share of its alloy it still holds.</li>
 * </ul>
 */
final class WorkBars {
    private static final float BAR_WIDTH = 44;
    private static final float BAR_HEIGHT = 5;
    private static final float BAR_BORDER = 1;
    private static final float BAR_RISE = 30;
    private static final float BAR_DROP = 12;

    private static final int BACKING_COLOR = 0x000000C8;
    private static final int SWAP_COLOR = 0xE8B040FF;
    private static final int REPAIR_COLOR = 0x70D060FF;
    private static final int WRECK_COLOR = 0xB0A898FF;

    private static final float HALF = 0.5f;

    private final @NotNull Canvas canvas;
    private final @NotNull GameView view;
    private final @NotNull Game game;

    /**
     * Creates a {@link WorkBars} instance.
     *
     * @param canvas the canvas the bars are drawn on
     * @param view   the read-only view of the game
     * @param game   the game, which gives the work of the units
     */
    WorkBars(@NotNull Canvas canvas, @NotNull GameView view, @NotNull Game game) {
        this.canvas = canvas;
        this.view   = view;
        this.game   = game;
    }

    /**
     * Draws the bars for a frame.
     *
     * @param viewport the frame's viewport
     */
    void draw(@NotNull ViewTransform viewport) {
        Player player = this.view.findViewedPlayer();
        List<Unit> units = this.view.getUnits();
        TransformationSystem transformations = this.game.getSystem(TransformationSystem.KEY);
        RepairSystem repairs = this.game.getSystem(RepairSystem.KEY);
        WreckSystem wrecks = this.game.getSystem(WreckSystem.KEY);

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);

            if (unitView.findType() == null || !unitView.isPlaced() || player != null && !this.view.isUnitVisible(player, unit)) {
                continue;
            }

            Transformation running = transformations.findRunningTransformation(unit);

            if (running != null && running.getTime() > 0 && ModeUtils.getKind(this.game, running) == ModeKind.MODULE) {
                this.drawBar(viewport, unitView.getX(), unitView.getTop() - BAR_RISE,
                             1 - (float) transformations.getRemainingTime(unit) / running.getTime(), SWAP_COLOR);
            }

            if (repairs.isRepairing(unit)) {
                this.drawRepair(viewport, unit);
            }

            if (wrecks.isWreck(unit)) {
                int full = wrecks.getFullAmount(unit);
                int amount = this.game.getSystem(HarvestSystem.KEY).getResourceAmount(unit);

                if (full > 0 && amount < full) {
                    this.drawBar(viewport, unitView.getX(), unitView.getBottom() + BAR_DROP, (float) amount / full, WRECK_COLOR);
                }
            }
        }
    }

    /**
     * Draws the bar of the unit a repairing unit repairs: the share of its hit points the repaired unit has.
     */
    private void drawRepair(@NotNull ViewTransform viewport, @NotNull Unit unit) {
        Unit target = this.game.getSystem(OrderSystem.KEY).findOrderTargetUnit(unit);

        if (target == null || !target.isInGame()) {
            return;
        }

        CombatSystem combat = this.game.getSystem(CombatSystem.KEY);
        UnitView targetView = this.view.getUnitView(target);
        int full = combat.getMaximumHitPoints(target);

        if (full > 0 && targetView.isPlaced()) {
            this.drawBar(viewport, targetView.getX(), targetView.getBottom() + BAR_DROP, (float) combat.getHitPoints(target) / full, REPAIR_COLOR);
        }
    }

    /**
     * Draws a progress bar centred at a world point.
     *
     * @param viewport the frame's viewport
     * @param x        the x coordinate of the bar's centre
     * @param y        the y coordinate of the bar's top
     * @param share    the filled share of the bar, {@code 0} to {@code 1}
     * @param color    the packed colour of the filled part
     */
    private void drawBar(@NotNull ViewTransform viewport, float x, float y, float share, int color) {
        float zoom = viewport.getZoom();
        float width = BAR_WIDTH * zoom;
        float height = BAR_HEIGHT * zoom;
        float left = viewport.worldToScreenX(x, y) - width * HALF;
        float top = viewport.worldToScreenY(x, y);

        this.canvas.fillRectangle(left - BAR_BORDER, top - BAR_BORDER, width + 2 * BAR_BORDER, height + 2 * BAR_BORDER, BACKING_COLOR);
        this.canvas.fillRectangle(left, top, width * Math.clamp(share, 0, 1), height, color);
    }
}
