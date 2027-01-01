package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.action.ActionRequest;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.client.command.CommandAction;
import org.fogofwarlabs.sc4j.engine.client.command.CommandIssuer;
import org.fogofwarlabs.sc4j.engine.client.command.CommandTarget;
import org.fogofwarlabs.sc4j.engine.client.command.TargetingMode;
import org.fogofwarlabs.sc4j.engine.content.economy.ResourceCost;
import org.fogofwarlabs.sc4j.engine.content.economy.TypeAmounts;
import org.fogofwarlabs.sc4j.engine.content.type.CapacityKind;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.fogofwarlabs.sc4j.smogfront.mode.SiteBuildBehavior;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Orders a building vehicle for a site: asks for the site with the footprint of the structure the vehicle turns into, then submits one order
 * command with the order that makes a building vehicle for a site ({@link SiteBuildBehavior}) for the first selected unit of the person that
 * may train the vehicle, with the vehicle's type as the operand of the order and the middle of the site as its target.
 * <p>
 * The action is refused when no selected unit may train the vehicle, and it refuses a site that does not take the structure
 * ({@link DeploySites#checkSite}).
 */
public final class SiteVehicleAction implements CommandAction {
    private final @NotNull Game game;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull OrderType order;

    private final @NotNull UnitType vehicle;
    private final @NotNull UnitType structure;

    private final @NotNull MutableOrderTarget scratchTarget;

    /**
     * Creates a {@link SiteVehicleAction} instance.
     *
     * @param game      the game the selected units belong to
     * @param command   the order command of the game's command stream
     * @param order     the order type that makes a building vehicle for a site
     * @param vehicle   the unit type of the vehicle
     * @param structure the unit type of the structure the vehicle turns into
     */
    public SiteVehicleAction(@NotNull Game game, @NotNull IssueOrderCommandType command, @NotNull OrderType order, @NotNull UnitType vehicle,
                             @NotNull UnitType structure) {
        this.game = game;

        this.command = command;
        this.order   = order;

        this.vehicle   = vehicle;
        this.structure = structure;

        this.scratchTarget = new MutableOrderTarget();
    }

    /**
     * @return the unit type of the vehicle
     */
    public @NotNull UnitType getVehicle() {
        return this.vehicle;
    }

    /**
     * @return {@code true} if the action needs a target the player points at, {@code false} if it runs at once
     */
    @Override
    public boolean isTargeted() {
        return true;
    }

    /**
     * Finds the building type the action places at its target.
     *
     * @return the unit type of the structure the vehicle turns into
     */
    @Override
    public @NotNull UnitType findPlacementType() {
        return this.structure;
    }

    /**
     * Finds the unit that places the action's building, the builder of the site check
     * ({@link org.fogofwarlabs.sc4j.engine.production.PlacementRules#checkSite}).
     *
     * @param issuer the issuer with the local player and the selection
     * @return the first selected unit of the person that may train the vehicle, or {@code null} if there is none
     */
    @Override
    public @Nullable Unit findPlacementBuilder(@NotNull CommandIssuer issuer) {
        Player player = issuer.findPlayer();

        return player != null ? this.findProducer(issuer, player) : null;
    }

    /**
     * Finds the order type the action issues.
     *
     * @return the order type that makes a building vehicle for a site
     */
    @Override
    public @NotNull OrderType findOrderType() {
        return this.order;
    }

    /**
     * Returns the resources the action spends.
     *
     * @return the cost of the vehicle
     */
    @Override
    public @NotNull ResourceCost getCost() {
        return this.game.getSystem(ProductionSystem.KEY).getCost(this.vehicle);
    }

    /**
     * Returns the capacity of each kind the action's unit uses.
     *
     * @return the capacity the vehicle uses
     */
    @Override
    public @NotNull TypeAmounts<CapacityKind> getCapacityCost() {
        return this.game.getSystem(ProductionSystem.KEY).getCapacityCost(this.vehicle);
    }


    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Submits the order for the first selected unit of the person that may train the vehicle, unless the site does not take the structure.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        Player player = issuer.requirePlayer();
        Unit producer = this.findProducer(issuer, player);

        if (target == null || producer == null ||
            !this.game.getSystem(DeploySites.KEY).checkSite(producer, this.vehicle, target.getX(), target.getY()).isAllowed()) {
            return false;
        }

        MutableOrderTarget orderTarget = this.scratchTarget.setPoint(target.getX(), target.getY()).setOperand(this.vehicle);

        issuer.submit(this.command, this.command.create(this.game, producer, this.order, orderTarget, queued));

        return true;
    }

    /**
     * Finds why the action cannot run for the issuer's player and selection.
     * <p>
     * Refuses the action when no selected unit of the person may train the vehicle: returns the verdict of the first selected unit of the person
     * that may come to train it, or {@link ActionVerdict#UNSUPPORTED} if there is none.
     *
     * @param issuer the issuer with the local player and the selection
     * @return the refused verdict, or {@code null} if a unit may train the vehicle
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

    private @Nullable Unit findProducer(@NotNull CommandIssuer issuer, @NotNull Player player) {
        for (Unit unit : issuer.getSelection().getUnits()) {
            if (unit.findOwner() == player && this.check(player, unit).isAllowed()) {
                return unit;
            }
        }

        return null;
    }

    /**
     * Checks whether a unit of a player may get the order and train the vehicle.
     */
    private @NotNull ActionVerdict check(@NotNull Player player, @NotNull Unit unit) {
        ActionRequest request = this.game.getPlayerActions().getRequest(player).getPreview();
        MutableOrderTarget target = this.scratchTarget.setPoint(unit.getPositionX(), unit.getPositionY()).setOperand(this.vehicle);
        ActionVerdict verdict = this.game.getPlayerActions().checkOrder(request, unit, this.order, target, false);

        return verdict.isAllowed() ? this.game.getPlayerActions().checkTraining(request, unit, this.vehicle) : verdict;
    }
}
