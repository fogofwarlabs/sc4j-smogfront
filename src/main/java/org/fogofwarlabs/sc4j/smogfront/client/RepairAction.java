package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.client.command.CommandAction;
import org.fogofwarlabs.sc4j.engine.client.command.CommandIssuer;
import org.fogofwarlabs.sc4j.engine.client.command.CommandTarget;
import org.fogofwarlabs.sc4j.engine.client.command.TargetingMode;
import org.fogofwarlabs.sc4j.engine.client.game.ScreenNotices;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Sends the selected units to repair a unit or to help to build one: submits one order command with the repair order
 * ({@link RepairSystem#getRepairOrder}) for each selected unit of the person that may take it on the pointed unit
 * ({@link RepairSystem#checkRepair}).
 * <p>
 * A target no selected unit may take is refused and its refusal is reported to the screen's notices: that of the first selected unit of the person
 * whose type repairs, for example a unit that has all its hit points.
 */
public final class RepairAction implements CommandAction {
    private final @NotNull Game game;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull ScreenNotices notices;

    /**
     * Creates a {@link RepairAction} instance.
     *
     * @param game    the game the selected units belong to
     * @param command the order command of the game's command stream
     * @param notices the notices of the screen, which report a refused target
     */
    public RepairAction(@NotNull Game game, @NotNull IssueOrderCommandType command, @NotNull ScreenNotices notices) {
        this.game = game;

        this.command = command;
        this.notices = notices;
    }

    /**
     * @return {@code true} if the action needs a target the player points at, {@code false} if it runs at once
     */
    @Override
    public boolean isTargeted() {
        return true;
    }

    /**
     * Finds the order type the action issues.
     *
     * @return the repair order
     */
    @Override
    public @NotNull OrderType findOrderType() {
        return this.game.getSystem(RepairSystem.KEY).getRepairOrder();
    }


    /**
     * Checks whether a unit of a player may come to repair: the unit is complete and its type repairs.
     *
     * @param player the player
     * @param unit   the unit
     * @return {@code true} if the command card of the unit shows the action, {@code false} otherwise
     */
    public boolean isOffered(@NotNull Player player, @NotNull Unit unit) {
        return unit.findOwner() == player && this.game.getSystem(RepairSystem.KEY).canRepair(unit);
    }

    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Submits one order command for each selected unit of the person that may repair the target unit or help to build it. Refuses a
     * missing target, a target without unit and a unit no selected unit may take, whose refusal it reports.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        Unit repaired = target != null ? target.findUnit() : null;

        if (target == null || repaired == null) {
            this.notices.reportRefusal(ActionVerdict.INVALID_TARGET);

            return false;
        }

        Player player = issuer.requirePlayer();
        RepairSystem repairs = this.game.getSystem(RepairSystem.KEY);
        OrderType order = repairs.getRepairOrder();
        ActionVerdict refusal = null;
        boolean issued = false;

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (!this.isOffered(player, unit)) {
                continue;
            }

            ActionVerdict verdict = repairs.checkRepair(unit, repaired);

            if (!verdict.isAllowed()) {
                refusal = refusal != null ? refusal : verdict;

                continue;
            }

            issuer.submit(this.command, this.command.create(this.game, unit, order, OrderTarget.of(target.getX(), target.getY(), repaired), queued));

            issued = true;
        }

        if (!issued) {
            this.notices.reportRefusal(refusal != null ? refusal : ActionVerdict.UNSUPPORTED);
        }

        return issued;
    }

    /**
     * Finds why the action cannot run for the issuer's player and selection.
     * <p>
     * Refuses the action when no selected unit of the person repairs.
     *
     * @param issuer the issuer with the local player and the selection
     * @return {@link ActionVerdict#UNSUPPORTED} if no selected unit of the person repairs, else {@code null}
     */
    @Override
    public @Nullable ActionVerdict findRefusal(@NotNull CommandIssuer issuer) {
        Player player = issuer.requirePlayer();

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (this.isOffered(player, unit)) {
                return null;
            }
        }

        return ActionVerdict.UNSUPPORTED;
    }
}
