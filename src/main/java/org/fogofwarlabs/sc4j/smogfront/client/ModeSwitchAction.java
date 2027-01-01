package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.action.ActionRequest;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.client.command.CommandAction;
import org.fogofwarlabs.sc4j.engine.client.command.CommandIssuer;
import org.fogofwarlabs.sc4j.engine.client.command.CommandTarget;
import org.fogofwarlabs.sc4j.engine.client.command.TargetingMode;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Switches the mode of the selected units: submits one order command with a mode switch order for each selected unit of the person that the
 * game's rules ({@link Game#getPlayerActions()}) and the transformation system ({@link ModeUtils#checkOrder}) let start the switch.
 * <p>
 * The action is refused when no selected unit may start the switch; the refusal is that of the first selected unit of the person whose type
 * has the switch, for example the site a building vehicle cannot deploy on.
 */
public final class ModeSwitchAction implements CommandAction {
    private final @NotNull Game game;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull OrderType order;

    private final @NotNull MutableOrderTarget scratchTarget;

    /**
     * Creates a {@link ModeSwitchAction} instance.
     *
     * @param game    the game the selected units belong to
     * @param command the order command of the game's command stream
     * @param order   the order type that starts the mode switch
     */
    public ModeSwitchAction(@NotNull Game game, @NotNull IssueOrderCommandType command, @NotNull OrderType order) {
        this.game = game;

        this.command = command;
        this.order   = order;

        this.scratchTarget = new MutableOrderTarget();
    }

    /**
     * @return {@code true} if the action needs a target the player points at, {@code false} if it runs at once
     */
    @Override
    public boolean isTargeted() {
        return false;
    }

    /**
     * Finds the order type the action issues.
     *
     * @return the order type that starts the mode switch
     */
    @Override
    public @NotNull OrderType findOrderType() {
        return this.order;
    }


    /**
     * Checks whether a unit of a player may come to start the switch: the unit is complete and its type has a switch of the order.
     *
     * @param player the player
     * @param unit   the unit
     * @return {@code true} if the command card of the unit shows the action, {@code false} otherwise
     */
    public boolean isOffered(@NotNull Player player, @NotNull Unit unit) {
        UnitType type = unit.findType();

        return unit.findOwner() == player && type != null && unit.isComplete() &&
               ModeUtils.findTransformation(this.game, type, this.order) != null;
    }

    /**
     * Checks whether a unit of a player may start the switch.
     *
     * @param player the player
     * @param unit   the unit
     * @return the verdict of the game's rules for the order, or that of the transformation system if the rules allow the order
     */
    public @NotNull ActionVerdict check(@NotNull Player player, @NotNull Unit unit) {
        ActionVerdict verdict = this.checkOrder(player, unit);

        return verdict.isAllowed() ? ModeUtils.checkOrder(this.game, unit, this.order) : verdict;
    }

    private @NotNull ActionVerdict checkOrder(@NotNull Player player, @NotNull Unit unit) {
        MutableOrderTarget target = this.scratchTarget.setPoint(unit.getPositionX(), unit.getPositionY());
        ActionRequest request = this.game.getPlayerActions().getRequest(player).getPreview();

        return this.game.getPlayerActions().checkOrder(request, unit, this.order, target, false);
    }

    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Submits one order command for each selected unit of the person that may start the switch.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        Player player = issuer.requirePlayer();

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (unit.findOwner() != player || !this.check(player, unit).isAllowed()) {
                continue;
            }

            MutableOrderTarget orderTarget = this.scratchTarget.setPoint(unit.getPositionX(), unit.getPositionY());

            issuer.submit(this.command, this.command.create(this.game, unit, this.order, orderTarget, false));
        }

        return true;
    }

    /**
     * Finds why the action cannot run for the issuer's player and selection.
     * <p>
     * Refuses the action when no selected unit of the person may start the switch.
     *
     * @param issuer the issuer with the local player and the selection
     * @return the refused verdict of the first selected unit of the person whose type has the switch, or {@code null} if a unit may start it
     */
    @Override
    public @Nullable ActionVerdict findRefusal(@NotNull CommandIssuer issuer) {
        Player player = issuer.requirePlayer();
        ActionVerdict refusal = null;

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (unit.findOwner() != player) {
                continue;
            }

            ActionVerdict verdict = this.check(player, unit);

            if (verdict.isAllowed()) {
                return null;
            }

            if (refusal == null && verdict.isAttainable()) {
                refusal = verdict;
            }
        }

        return refusal != null ? refusal : ActionVerdict.UNSUPPORTED;
    }
}
