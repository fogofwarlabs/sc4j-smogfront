package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.cargo.CargoSystem;
import org.fogofwarlabs.sc4j.engine.client.command.*;
import org.fogofwarlabs.sc4j.engine.client.game.ScreenNotices;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.visibility.SightingMemory;
import org.fogofwarlabs.sc4j.smogfront.combat.SmogfrontCombatSystem;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WorkerSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Orders the selected units by what a right press points at: a worker on a resource container gathers, on a wreck only if its type gathers from
 * wrecks ({@link WorkerSystem#canSalvage}); a unit that repairs on a unit of the person that has lost hit points repairs it, and a worker that
 * builds on a building of the person under construction helps to build it ({@link RepairSystem}); a worker that shuts devices down on a running
 * device shuts it down; a transport on a unit of the person it may carry loads it, and such a unit on the transport boards it; a unit that lifts
 * wrecks on a wreck lifts it, and on a depot of the person brings the wreck it holds there ({@link CargoSystem}, {@link WreckLiftSystem}); a unit on
 * an enemy it can attack attacks it; and every other press moves there. One order command goes out per selected unit of the person that is not a
 * structure; a unit that cannot move takes only the attack, and a unit that may not shut the device down ({@link DeviceSystem#checkShutdown}) or
 * repair the unit ({@link RepairSystem#checkRepair}) takes no order and its refusal is reported to the screen's notices. The selected structures of
 * the person that train set their rally point there ({@link RallyAction}).
 * <p>
 * A press on a map object the person remembers but does not see ({@link TargetUtils}) points at that map object. A press on an enemy building the
 * person remembers but does not see sends the units with weapons there on an attack move.
 */
public final class SmartAction implements CommandAction {
    private final @NotNull Game game;

    private final @NotNull StandardOrders orders;
    private final @NotNull IssueOrderCommandType command;

    private final @NotNull RallyAction rally;
    private final @NotNull Supplier<@Nullable SightingMemory> sightings;
    private final @NotNull ScreenNotices notices;

    /**
     * Creates a {@link SmartAction} instance.
     *
     * @param game      the game the selected units belong to
     * @param orders    the game's order types
     * @param command   the order command of the game's command stream
     * @param rally     the rally action of the command card, which sets the rally points
     * @param sightings gives the memory of what the person saw
     * @param notices   the notices of the screen, which report a refused target
     */
    public SmartAction(@NotNull Game game, @NotNull StandardOrders orders, @NotNull IssueOrderCommandType command, @NotNull RallyAction rally,
                       @NotNull Supplier<@Nullable SightingMemory> sightings, @NotNull ScreenNotices notices) {
        this.game = game;

        this.orders  = orders;
        this.command = command;

        this.rally     = rally;
        this.sightings = sightings;
        this.notices   = notices;
    }

    /**
     * @return {@code true} if the action needs a target the player points at, {@code false} if it runs at once
     */
    @Override
    public boolean isTargeted() {
        return true;
    }


    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Submits one order command for each selected unit of the person that is not a structure, none for a move of a unit that cannot move and
     * none for a shutdown or a repair the unit may not start, whose refusal it reports, and hands the target to the rally action if a
     * structure of the person is selected, with the map object the person remembers there as its unit, so that a rally on a husk makes the
     * workers gather. Refuses a missing target.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        if (target == null) {
            return false;
        }

        Player player = issuer.requirePlayer();
        TypeTable<UnitType> unitTypes = this.game.getContent().getTable(UnitType.KIND);
        Unit targetUnit = TargetUtils.findUnit(this.game, target, this.sightings.get());
        DeviceSystem devices = this.game.getSystem(DeviceSystem.KEY);
        RepairSystem repairs = this.game.getSystem(RepairSystem.KEY);

        ActionVerdict refusal = null;
        boolean rememberedEnemy = TargetUtils.isRememberedEnemy(this.game, player, target, this.sightings.get());
        boolean structureSelected = false;

        for (Unit unit : issuer.getSelection().getUnits()) {
            UnitType type = unit.findType();

            if (unit.findOwner() != player || type == null) {
                continue;
            }

            if (unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE)) {
                structureSelected = true;

                continue;
            }

            OrderType order = this.chooseOrder(unitTypes, unit, type, targetUnit);
            Unit orderUnit = order == this.orders.getType(StandardOrder.MOVE) ? null : targetUnit;

            if (order == this.orders.getType(StandardOrder.MOVE) && unitTypes.get(UnitProperties.MOTION_PROFILE, type) == null) {
                continue;
            }

            if (order == this.orders.getType(StandardOrder.MOVE) && rememberedEnemy && !unitTypes.get(UnitProperties.WEAPONS, type).isEmpty() &&
                !unitTypes.has(UnitProperties.TAGS, type, UnitTag.WORKER)) {
                order = this.orders.getType(StandardOrder.ATTACK_MOVE);
            }

            ActionVerdict verdict = ActionVerdict.ALLOWED;

            if (order == devices.getShutdownOrder() && targetUnit != null) {
                verdict = devices.checkShutdown(unit, targetUnit);
            } else if (order == repairs.getRepairOrder() && targetUnit != null) {
                verdict = repairs.checkRepair(unit, targetUnit);
            }

            if (!verdict.isAllowed()) {
                refusal = refusal != null ? refusal : verdict;

                continue;
            }

            issuer.submit(this.command, this.command.create(this.game, unit, order, OrderTarget.of(target.getX(), target.getY(), orderUnit), queued));
        }

        if (refusal != null) {
            this.notices.reportRefusal(refusal);
        }

        if (structureSelected) {
            CommandTarget rallyTarget = target.findUnit() == null && targetUnit != null ? CommandTarget.at(target.getX(), target.getY(), targetUnit)
                                                                                        : target;

            this.rally.issue(issuer, rallyTarget, queued);
        }

        return true;
    }

    /**
     * Chooses the order of a unit for the unit a right press points at: the gather order for a worker on a resource container it gathers from,
     * the repair order for a unit that repairs on a unit it repairs or helps to build, the shutdown order for a unit that shuts devices down
     * on a running device, a transport order ({@link #chooseTransportOrder}), the attack order on an enemy the ordered unit can attack, else
     * the move order.
     *
     * @param unitTypes  the unit type table of the game
     * @param unit       the ordered unit
     * @param type       the type of the ordered unit
     * @param targetUnit the unit the press points at, or {@code null} for none
     * @return the chosen order
     */
    private @NotNull OrderType chooseOrder(@NotNull TypeTable<UnitType> unitTypes, @NotNull Unit unit, @NotNull UnitType type,
                                           @Nullable Unit targetUnit) {
        UnitType targetType = targetUnit != null ? targetUnit.findType() : null;

        if (targetUnit == null || targetType == null) {
            return this.orders.getType(StandardOrder.MOVE);
        }

        if (unitTypes.has(UnitProperties.TAGS, type, UnitTag.WORKER) && unitTypes.has(UnitProperties.TAGS, targetType, UnitTag.RESOURCE_CONTAINER)) {
            boolean taken = !this.game.getSystem(WreckSystem.KEY).isWreck(targetUnit) || this.game.getSystem(WorkerSystem.KEY).canSalvage(unit);

            return taken ? this.orders.getType(StandardOrder.GATHER) : this.orders.getType(StandardOrder.MOVE);
        }

        RepairSystem repairs = this.game.getSystem(RepairSystem.KEY);

        if (repairs.canRepair(unit) && (repairs.isSite(unit, targetUnit) || repairs.isRepairable(unit, targetUnit))) {
            return repairs.getRepairOrder();
        }

        DeviceSystem devices = this.game.getSystem(DeviceSystem.KEY);

        if (devices.getShutdownTime(type) > 0 && devices.canStop(targetUnit)) {
            return devices.getShutdownOrder();
        }

        OrderType transportOrder = this.chooseTransportOrder(unit, targetUnit);

        if (transportOrder != null) {
            return transportOrder;
        }

        if (SmogfrontCombatSystem.of(this.game).canAcquire(unit, targetUnit)) {
            return this.orders.getType(StandardOrder.ATTACK);
        }

        return this.orders.getType(StandardOrder.MOVE);
    }

    /**
     * Chooses the transport order of a unit for the unit a right press points at: loading for a transport on a unit it may carry and for a
     * unit on a transport that may carry it, lifting for a unit that lifts wrecks on a wreck it may lift or, while it holds one, on a depot.
     *
     * @return the order, or {@code null} for none
     */
    private @Nullable OrderType chooseTransportOrder(@NotNull Unit unit, @NotNull Unit targetUnit) {
        CargoSystem cargo = this.game.getSystem(CargoSystem.KEY);

        if (cargo.checkLoad(targetUnit, unit).isAllowed() || cargo.checkLoad(unit, targetUnit).isAllowed()) {
            return this.orders.getType(StandardOrder.LOAD);
        }

        WreckLiftSystem lifts = this.game.getSystem(WreckLiftSystem.KEY);
        boolean lifting = lifts.findLiftedType(unit) != null ? lifts.isDepot(unit, targetUnit) : lifts.checkLift(unit, targetUnit).isAllowed();

        return lifting ? lifts.getLiftOrder() : null;
    }
}
