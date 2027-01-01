package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.cargo.CargoSystem;
import org.fogofwarlabs.sc4j.engine.client.command.CommandAction;
import org.fogofwarlabs.sc4j.engine.client.command.CommandIssuer;
import org.fogofwarlabs.sc4j.engine.client.command.CommandTarget;
import org.fogofwarlabs.sc4j.engine.client.command.TargetingMode;
import org.fogofwarlabs.sc4j.engine.client.game.ScreenNotices;
import org.fogofwarlabs.sc4j.engine.content.definition.OrderProperties;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.value.OrderTargetKind;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Gives a transport order to the selected transports of the person ({@link CargoSystem}, {@link WreckLiftSystem}): loading a pointed unit,
 * unloading at a pointed place, or lifting a pointed wreck and bringing it to a depot.
 * <p>
 * Loading and lifting go to the first selected transport that may take the target; a lifting transport that holds a wreck takes a pointed
 * depot. Unloading goes to each selected transport with cargo. A target no selected transport may take is refused and its refusal is
 * reported to the screen's notices.
 */
public final class CargoAction implements CommandAction {
    private final @NotNull Game game;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull OrderType order;
    private final @NotNull ScreenNotices notices;

    /**
     * Creates a {@link CargoAction} instance.
     *
     * @param game    the game the selected units belong to
     * @param command the order command of the game's command stream
     * @param order   the load, unload or lift order
     * @param notices the notices of the screen, which report a refused target
     */
    public CargoAction(@NotNull Game game, @NotNull IssueOrderCommandType command, @NotNull OrderType order, @NotNull ScreenNotices notices) {
        this.game = game;

        this.command = command;
        this.order   = order;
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
     * @return the transport order
     */
    @Override
    public @NotNull OrderType findOrderType() {
        return this.order;
    }


    /**
     * Checks whether the command card of a unit of a player shows the order: the unit is the player's, and it carries units for loading and
     * unloading, or lifts wrecks for lifting.
     *
     * @param player the player
     * @param unit   the unit
     * @return {@code true} if the command card of the unit shows the action, {@code false} otherwise
     */
    public boolean isOffered(@NotNull Player player, @NotNull Unit unit) {
        UnitType type = unit.findType();

        if (unit.findOwner() != player || type == null) {
            return false;
        }

        WreckLiftSystem lifts = this.game.getSystem(WreckLiftSystem.KEY);

        return this.order == lifts.getLiftOrder() ? lifts.canLift(type) : this.game.getSystem(CargoSystem.KEY).getCapacity(unit) > 0;
    }

    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Submits the transport order for the first selected transport of the person that may take the pointed unit, or for each one with
     * cargo when unloading. Refuses a missing target and a target no selected transport may take, whose refusal it reports.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        if (target == null) {
            this.notices.reportRefusal(ActionVerdict.INVALID_TARGET);

            return false;
        }

        Player player = issuer.requirePlayer();
        Unit pointed = target.findUnit();
        boolean unloading = !this.isAimedAtUnit();
        ActionVerdict refusal = null;
        boolean issued = false;

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (!this.isOffered(player, unit)) {
                continue;
            }

            ActionVerdict verdict = this.check(unit, pointed);

            if (!verdict.isAllowed()) {
                refusal = refusal != null ? refusal : verdict;

                continue;
            }

            OrderTarget orderTarget = OrderTarget.of(target.getX(), target.getY(), unloading ? null : pointed);

            issuer.submit(this.command, this.command.create(this.game, unit, this.order, orderTarget, queued));

            issued = true;

            if (!unloading) {
                break;
            }
        }

        if (!issued) {
            this.notices.reportRefusal(refusal != null ? refusal : ActionVerdict.UNSUPPORTED);
        }

        return issued;
    }

    /**
     * Finds why the action cannot run for the issuer's player and selection.
     * <p>
     * Refuses the action when no selected unit of the person takes the order.
     *
     * @param issuer the issuer with the local player and the selection
     * @return the refused verdict, or {@code null} if the action may run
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

    /**
     * Checks whether the order is aimed at a unit: loading and lifting are, unloading is aimed at a place.
     */
    private boolean isAimedAtUnit() {
        return this.game.getContent().getTable(OrderType.KIND).get(OrderProperties.TARGET_KIND, this.order) == OrderTargetKind.UNIT;
    }

    /**
     * Checks whether a transport may take a pointed unit, or the pointed place for unloading.
     */
    private @NotNull ActionVerdict check(@NotNull Unit transport, @Nullable Unit pointed) {
        CargoSystem cargo = this.game.getSystem(CargoSystem.KEY);
        WreckLiftSystem lifts = this.game.getSystem(WreckLiftSystem.KEY);

        if (!this.isAimedAtUnit()) {
            return cargo.getPassengerCount(transport) > 0 ? ActionVerdict.ALLOWED : ActionVerdict.UNSUPPORTED;
        }

        if (pointed == null) {
            return ActionVerdict.INVALID_TARGET;
        }

        if (this.order != lifts.getLiftOrder()) {
            return cargo.checkLoad(pointed, transport);
        }

        if (lifts.findLiftedType(transport) != null) {
            return lifts.isDepot(transport, pointed) ? ActionVerdict.ALLOWED : ActionVerdict.INVALID_TARGET;
        }

        return lifts.checkLift(transport, pointed);
    }
}
