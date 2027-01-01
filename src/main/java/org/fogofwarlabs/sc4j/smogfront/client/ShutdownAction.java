package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.client.command.CommandAction;
import org.fogofwarlabs.sc4j.engine.client.command.CommandIssuer;
import org.fogofwarlabs.sc4j.engine.client.command.CommandTarget;
import org.fogofwarlabs.sc4j.engine.client.command.TargetingMode;
import org.fogofwarlabs.sc4j.engine.client.game.ScreenNotices;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.visibility.SightingMemory;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Sends the selected workers to shut a device down: submits one order command with the shutdown order ({@link DeviceSystem#getShutdownOrder})
 * for each selected unit of the person that may shut the pointed device down ({@link DeviceSystem#checkShutdown}).
 * <p>
 * A target no selected unit may shut down is refused and its refusal is reported to the screen's notices: that of the first selected
 * unit of the person whose type shuts devices down, for example a device an enemy holds. A target on a device the person remembers but
 * does not see ({@link TargetUtils}) points at that device.
 */
public final class ShutdownAction implements CommandAction {
    private final @NotNull Game game;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull Supplier<@Nullable SightingMemory> sightings;
    private final @NotNull ScreenNotices notices;

    /**
     * Creates a {@link ShutdownAction} instance.
     *
     * @param game      the game the selected units belong to
     * @param command   the order command of the game's command stream
     * @param sightings gives the memory of what the person saw
     * @param notices   the notices of the screen, which report a refused target
     */
    public ShutdownAction(@NotNull Game game, @NotNull IssueOrderCommandType command, @NotNull Supplier<@Nullable SightingMemory> sightings,
                          @NotNull ScreenNotices notices) {
        this.game = game;

        this.command   = command;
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
     * Finds the order type the action issues.
     *
     * @return the shutdown order
     */
    @Override
    public @NotNull OrderType findOrderType() {
        return this.game.getSystem(DeviceSystem.KEY).getShutdownOrder();
    }


    /**
     * Checks whether a unit of a player may come to shut a device down: the unit is complete and its type shuts devices down.
     *
     * @param player the player
     * @param unit   the unit
     * @return {@code true} if the command card of the unit shows the action, {@code false} otherwise
     */
    public boolean isOffered(@NotNull Player player, @NotNull Unit unit) {
        UnitType type = unit.findType();

        return unit.findOwner() == player && type != null && unit.isComplete() && this.game.getSystem(DeviceSystem.KEY).getShutdownTime(type) > 0;
    }

    /**
     * Checks whether a unit the pointer is on is a device the action may take: a device that runs and can be stopped.
     *
     * @param unit the unit
     * @return {@code true} if the type of the unit names its stopped unit type, {@code false} otherwise
     */
    public boolean isTarget(@NotNull Unit unit) {
        return this.game.getSystem(DeviceSystem.KEY).canStop(unit);
    }

    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Submits one order command for each selected unit of the person that may shut the target unit down. Refuses a missing target, a target
     * without unit and a unit no selected unit may shut down, whose refusal it reports.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        Unit device = target != null ? TargetUtils.findUnit(this.game, target, this.sightings.get()) : null;

        if (target == null || device == null) {
            this.notices.reportRefusal(ActionVerdict.INVALID_TARGET);

            return false;
        }

        Player player = issuer.requirePlayer();
        DeviceSystem devices = this.game.getSystem(DeviceSystem.KEY);
        OrderType order = devices.getShutdownOrder();
        ActionVerdict refusal = null;
        boolean issued = false;

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (!this.isOffered(player, unit)) {
                continue;
            }

            ActionVerdict verdict = devices.checkShutdown(unit, device);

            if (!verdict.isAllowed()) {
                refusal = refusal != null ? refusal : verdict;

                continue;
            }

            issuer.submit(this.command, this.command.create(this.game, unit, order, OrderTarget.of(target.getX(), target.getY(), device), queued));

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
     * Refuses the action when no selected unit of the person shuts devices down.
     *
     * @param issuer the issuer with the local player and the selection
     * @return {@link ActionVerdict#UNSUPPORTED} if no selected unit of the person shuts devices down, else {@code null}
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
