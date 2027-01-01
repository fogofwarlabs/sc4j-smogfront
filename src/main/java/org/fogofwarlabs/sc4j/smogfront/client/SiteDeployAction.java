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
import org.fogofwarlabs.sc4j.engine.production.PlacementRules;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.fogofwarlabs.sc4j.smogfront.mode.SiteDeployBehavior;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Sends a building vehicle to a site: asks for the site with the footprint of the structure the vehicle turns into, then submits one order
 * command with the order that drives to a site and deploys there ({@link SiteDeployBehavior}) for the first selected vehicle of the type that
 * belongs to the person, with the middle of the site as the target of the order.
 * <p>
 * The action is refused when no selected unit is such a vehicle that takes the order, and it refuses a site that does not take the
 * structure ({@link DeploySites#checkSite}).
 */
public final class SiteDeployAction implements CommandAction {
    private final @NotNull Game game;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull OrderType order;

    private final @NotNull UnitType vehicle;
    private final @NotNull UnitType structure;

    private final @NotNull MutableOrderTarget scratchTarget;

    /**
     * Creates a {@link SiteDeployAction} instance.
     *
     * @param game      the game the selected units belong to
     * @param command   the order command of the game's command stream
     * @param order     the order type that drives to a site and deploys there
     * @param vehicle   the unit type of the vehicle
     * @param structure the unit type of the structure the vehicle turns into
     */
    public SiteDeployAction(@NotNull Game game, @NotNull IssueOrderCommandType command, @NotNull OrderType order,
                            @NotNull UnitType vehicle, @NotNull UnitType structure) {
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
     * Finds the unit that places the action's building, the builder of the site check ({@link PlacementRules#checkSite}).
     *
     * @param issuer the issuer with the local player and the selection
     * @return the first selected vehicle of the type that takes the order, or {@code null} if the selection has none
     */
    @Override
    public @Nullable Unit findPlacementBuilder(@NotNull CommandIssuer issuer) {
        return this.findVehicle(issuer, issuer.requirePlayer());
    }

    /**
     * Finds the order type the action issues.
     *
     * @return the order type that drives to a site and deploys there
     */
    @Override
    public @NotNull OrderType findOrderType() {
        return this.order;
    }


    /**
     * Checks whether a unit of a player is a vehicle of the action's type.
     *
     * @param player the player
     * @param unit   the unit
     * @return {@code true} if the command card of the unit shows the action, {@code false} otherwise
     */
    public boolean isOffered(@NotNull Player player, @NotNull Unit unit) {
        return unit.findOwner() == player && unit.findType() == this.vehicle && unit.isComplete();
    }

    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Submits the order for the first selected vehicle of the type that takes it, unless the site does not take the structure.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        Unit unit = this.findVehicle(issuer, issuer.requirePlayer());

        if (target == null || unit == null ||
            !this.game.getSystem(DeploySites.KEY).checkSite(unit, this.vehicle, target.getX(), target.getY()).isAllowed()) {
            return false;
        }

        MutableOrderTarget orderTarget = this.scratchTarget.setPoint(target.getX(), target.getY());

        issuer.submit(this.command, this.command.create(this.game, unit, this.order, orderTarget, queued));

        return true;
    }

    /**
     * Finds why the action cannot run for the issuer's player and selection.
     * <p>
     * Refuses the action when no selected vehicle of the type takes the order.
     *
     * @param issuer the issuer with the local player and the selection
     * @return the refused verdict of the first selected vehicle of the type, or {@code null} if a vehicle takes the order
     */
    @Override
    public @Nullable ActionVerdict findRefusal(@NotNull CommandIssuer issuer) {
        Player player = issuer.requirePlayer();
        ActionVerdict refusal = null;

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (!this.isOffered(player, unit)) {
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

    private @Nullable Unit findVehicle(@NotNull CommandIssuer issuer, @NotNull Player player) {
        for (Unit unit : issuer.getSelection().getUnits()) {
            if (this.isOffered(player, unit) && this.check(player, unit).isAllowed()) {
                return unit;
            }
        }

        return null;
    }

    private @NotNull ActionVerdict check(@NotNull Player player, @NotNull Unit unit) {
        ActionRequest request = this.game.getPlayerActions().getRequest(player).getPreview();
        MutableOrderTarget target = this.scratchTarget.setPoint(unit.getPositionX(), unit.getPositionY());

        return this.game.getPlayerActions().checkOrder(request, unit, this.order, target, false);
    }
}
