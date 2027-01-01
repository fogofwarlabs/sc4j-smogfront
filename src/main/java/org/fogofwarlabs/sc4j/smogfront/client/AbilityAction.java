package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.ability.AbilitySystem;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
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
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommandType;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontAbilitySystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Uses an ability of the selected units ({@link AbilitySystem}): submits the ability order for one selected unit of the person, the closest
 * to the target of those that may use it there, or for each such unit for an ability without target.
 * <p>
 * A target no selected unit may take is refused and its refusal is reported to the screen's notices, for example the missing energy of the first
 * selected unit that lists the ability.
 */
public final class AbilityAction implements CommandAction {
    private final @NotNull Game game;

    private final @NotNull IssueOrderCommandType command;
    private final @NotNull OrderType ability;
    private final @NotNull ScreenNotices notices;

    /**
     * Creates an {@link AbilityAction} instance.
     *
     * @param game    the game the selected units belong to
     * @param command the order command of the game's command stream
     * @param ability the ability order
     * @param notices the notices of the screen, which report a refused target
     */
    public AbilityAction(@NotNull Game game, @NotNull IssueOrderCommandType command, @NotNull OrderType ability, @NotNull ScreenNotices notices) {
        this.game = game;

        this.command = command;
        this.ability = ability;
        this.notices = notices;
    }

    /**
     * @return {@code true} if the action needs a target the player points at, {@code false} if it runs at once
     */
    @Override
    public boolean isTargeted() {
        return this.game.getContent().getTable(OrderType.KIND).get(OrderProperties.TARGET_KIND, this.ability) != OrderTargetKind.NONE;
    }

    /**
     * Finds the order type the action issues.
     *
     * @return the ability order
     */
    @Override
    public @NotNull OrderType findOrderType() {
        return this.ability;
    }


    /**
     * Checks whether the command card of a unit of a player shows the ability: the unit is the player's and its type lists the ability.
     *
     * @param player the player
     * @param unit   the unit
     * @return {@code true} if the command card of the unit shows the action, {@code false} otherwise
     */
    public boolean isOffered(@NotNull Player player, @NotNull Unit unit) {
        UnitType type = unit.findType();

        return unit.findOwner() == player && type != null && SmogfrontAbilitySystem.getAbilities(this.game, type).contains(this.ability);
    }

    /**
     * Submits the action's commands. A targeted action stays the pending action of the issuer's {@link TargetingMode} while it is issued; if it
     * refuses the target, it keeps waiting for another.
     * <p>
     * Submits the ability order for the selected unit of the person closest to the target that may use the ability on it, or for each
     * selected unit of the person that may use an ability without target. Refuses a target no selected unit may take, whose refusal it
     * reports.
     *
     * @param issuer the issuer with the local player, the selection and the command sink
     * @param target the target the player pointed at, or {@code null} for an action without a target
     * @param queued whether the commands queue after the units' current orders
     * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
     */
    @Override
    public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
        if (this.isTargeted() && target == null) {
            this.notices.reportRefusal(ActionVerdict.INVALID_TARGET);

            return false;
        }

        Player player = issuer.requirePlayer();
        AbilitySystem abilities = this.game.getSystem(AbilitySystem.KEY);
        OrderTarget orderTarget = target != null ? OrderTarget.of(target.getX(), target.getY(), target.findUnit()) : OrderTarget.NONE;
        ActionVerdict refusal = null;
        Unit closest = null;
        long closestDistance = Long.MAX_VALUE;
        boolean issued = false;

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (!this.isOffered(player, unit)) {
                continue;
            }

            ActionVerdict verdict = abilities.check(unit, this.ability, orderTarget);

            if (!verdict.isAllowed()) {
                refusal = refusal != null ? refusal : verdict;

                continue;
            }

            if (target == null) {
                issuer.submit(this.command, this.command.create(this.game, unit, this.ability, orderTarget, queued));

                issued = true;

                continue;
            }

            long distance = IntegerMathUtils.getSquaredDistance(unit.getPositionX(), unit.getPositionY(), target.getX(), target.getY());

            if (distance < closestDistance) {
                closest         = unit;
                closestDistance = distance;
            }
        }

        if (closest != null && target != null) {
            issuer.submit(this.command, this.command.create(this.game, closest, this.ability, orderTarget, queued));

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
     * Refuses the action when no selected unit of the person is ready to use the ability ({@link SmogfrontAbilitySystem#checkReady}): returns
     * the refusal of the first selected unit that lists the ability, or {@link ActionVerdict#UNSUPPORTED} if none lists it.
     *
     * @param issuer the issuer with the local player and the selection
     * @return the refused verdict, or {@code null} if a selected unit is ready
     */
    @Override
    public @Nullable ActionVerdict findRefusal(@NotNull CommandIssuer issuer) {
        Player player = issuer.requirePlayer();
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(this.game);
        ActionVerdict refusal = null;

        for (Unit unit : issuer.getSelection().getUnits()) {
            if (!this.isOffered(player, unit)) {
                continue;
            }

            ActionVerdict verdict = abilities.checkReady(unit, this.ability);

            if (verdict.isAllowed()) {
                return null;
            }

            refusal = refusal != null ? refusal : verdict;
        }

        return refusal != null ? refusal : ActionVerdict.UNSUPPORTED;
    }
}
