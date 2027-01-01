package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.action.ActionRequest;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.action.PlayerActions;
import org.fogofwarlabs.sc4j.engine.client.command.*;
import org.fogofwarlabs.sc4j.engine.client.game.ScreenNotices;
import org.fogofwarlabs.sc4j.engine.content.economy.ResourceCost;
import org.fogofwarlabs.sc4j.engine.content.economy.TypeAmounts;
import org.fogofwarlabs.sc4j.engine.content.type.CapacityKind;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.PlacementRules;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Constructs a building as the engine's {@link ConstructAction} does, and with the queue modifier queues the sites of one worker: the placement
 * stays open, and each site after the first becomes a build order queued after the worker's orders, with the building type as the operand of the
 * order and the center of the building as its target. The first queued site of a worker that neither builds nor has a queued order or a waiting
 * site replaces its orders, as without the modifier. Each queued site shows the ghost of its building until the worker places it
 * ({@link SiteQueue}).
 * <p>
 * A queued site is refused, and the placement keeps waiting, when the worker may not construct the type now, by its cost, its requirement
 * or its capacity, and the refusal goes to the screen's notices; the cost is spent when the worker places the building.
 */
public final class QueuedConstructAction implements CommandAction {
    private final @NotNull ConstructAction construct;
    private final @NotNull SiteQueue sites;

    private final @NotNull Game game;
    private final @NotNull IssueOrderCommandType command;
    private final @NotNull OrderType buildOrder;
    private final @NotNull ScreenNotices notices;

    private final @NotNull MutableOrderTarget scratchTarget;

    /**
     * Creates a {@link QueuedConstructAction} instance.
     *
     * @param construct  the engine's action that constructs the building
     * @param sites      the sites the person gave workers
     * @param game       the game the selected units belong to
     * @param command    the order command of the game's command stream
     * @param buildOrder the order of a worker that builds
     * @param notices    the notices of the screen, which report a refused site
     */
    public QueuedConstructAction(@NotNull ConstructAction construct, @NotNull SiteQueue sites,
                                 @NotNull Game game, @NotNull IssueOrderCommandType command, @NotNull OrderType buildOrder,
                                 @NotNull ScreenNotices notices) {
        this.construct = construct;
        this.sites     = sites;

        this.game       = game;
        this.command    = command;
        this.buildOrder = buildOrder;
        this.notices    = notices;

        this.scratchTarget = new MutableOrderTarget();
    }

    /**
     * @return {@code true} if the action needs a target the player points at, {@code false} if it runs at once
     */
    @Override
    public boolean isTargeted() {
        return this.construct.isTargeted();
    }

    /**
     * Finds the building type the action places at its target.
     *
     * @return the building type to construct
     */
    @Override
    public @NotNull UnitType findPlacementType() {
        return this.construct.findPlacementType();
    }

    /**
     * Finds the unit that places the action's building, the builder of the site check ({@link PlacementRules#checkSite}).
     *
     * @param issuer the issuer with the local player and the selection
     * @return the first selected unit of the local player that may construct the type, or {@code null} if there is none
     */
    @Override
    public @Nullable Unit findPlacementBuilder(@NotNull CommandIssuer issuer) {
        return this.construct.findPlacementBuilder(issuer);
    }

    /**
     * Returns the resources the action spends.
     *
     * @return the cost of the building type
     */
    @Override
    public @NotNull ResourceCost getCost() {
        return this.construct.getCost();
    }

    /**
     * Returns the capacity of each kind the action's unit uses.
     *
     * @return the capacity amounts of the building type
     */
    @Override
    public @NotNull TypeAmounts<CapacityKind> getCapacityCost() {
        return this.construct.getCapacityCost();
    }


    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Without the queue modifier, runs the engine's action. With it, gives the first selected unit of the person that may construct the type
     * the site, as the first or a queued one, and keeps the placement open.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target without the queue modifier, {@code false} if it refused the target or queued its site
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        if (!queued) {
            return this.construct.issue(issuer, target, false);
        }

        Unit worker = this.construct.findPlacementBuilder(issuer);

        if (target == null || worker == null) {
            return false;
        }

        UnitType type = this.construct.findPlacementType();
        OrderSystem orders = this.game.getSystem(OrderSystem.KEY);
        boolean behind = orders.findOrderType(worker) == this.buildOrder || orders.getQueuedOrderCount(worker) > 0 || this.sites.hasSites(worker);

        if (!behind) {
            if (this.construct.issue(issuer, target, false)) {
                this.sites.add(worker, type, target.getX(), target.getY());
            }

            return false;
        }

        PlayerActions actions = this.game.getPlayerActions();
        ActionRequest request = actions.getRequest(issuer.requirePlayer()).getPreview();
        MutableOrderTarget site = this.scratchTarget.setPoint(target.getX(), target.getY()).setOperand(type);
        ActionVerdict verdict = actions.checkConstruction(request, worker, type);

        if (verdict.isAllowed()) {
            verdict = actions.checkOrder(request, worker, this.buildOrder, site, true);
        }

        if (!verdict.isAllowed()) {
            this.notices.reportRefusal(verdict);

            return false;
        }

        issuer.submit(this.command, this.command.create(this.game, worker, this.buildOrder, site, true));
        this.sites.add(worker, type, target.getX(), target.getY());

        return false;
    }

    /**
     * Finds why the action cannot run for the issuer's player and selection.
     *
     * @param issuer the issuer with the local player and the selection
     * @return the refused verdict, or {@code null} if the action may run
     */
    @Override
    public @Nullable ActionVerdict findRefusal(@NotNull CommandIssuer issuer) {
        return this.construct.findRefusal(issuer);
    }
}
