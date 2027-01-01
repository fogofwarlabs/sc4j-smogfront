package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.ability.AbilitySystem;
import org.fogofwarlabs.sc4j.engine.client.command.OrderAction;
import org.fogofwarlabs.sc4j.engine.client.command.Selection;
import org.fogofwarlabs.sc4j.engine.client.hud.CommandButton;
import org.fogofwarlabs.sc4j.engine.content.definition.OrderProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontAbilitySystem;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Gives the share of the cooldown of an ability button still to go ({@link AbilitySystem}): for a button whose action gives an ability order, the
 * least cooldown still to go among the selected units whose type lists the ability, over the ability's cooldown ({@link OrderProperties#COOLDOWN});
 * {@code 0} for any other button and in a game without abilities.
 */
public final class AbilityShades implements CommandGrid.Shades {
    private final @NotNull Game game;
    private final @NotNull Selection selection;
    private final @NotNull TypeTable<OrderType> orderTypes;

    /**
     * Creates an {@link AbilityShades} instance.
     *
     * @param game      the game
     * @param selection the selection whose units the buttons command
     */
    public AbilityShades(@NotNull Game game, @NotNull Selection selection) {
        this.game       = game;
        this.selection  = selection;
        this.orderTypes = game.getContent().getTable(OrderType.KIND);
    }

    /**
     * Finds the share of a button's cooldown still to go.
     *
     * @param button the button
     * @return the share from {@code 0} (ready) to {@code 1} (just used)
     */
    @Override
    public float findShade(@NotNull CommandButton button) {
        AbilitySystem abilities = this.game.findSystem(AbilitySystem.KEY);

        if (abilities == null || !(button.getAction() instanceof OrderAction action)) {
            return 0;
        }

        OrderType ability = action.getOrderType();
        int cooldown = SmogfrontAbilitySystem.isAbility(this.game, ability) ? this.orderTypes.get(OrderProperties.COOLDOWN, ability) : 0;

        if (cooldown <= 0) {
            return 0;
        }

        List<Unit> units = this.selection.getUnits();
        int least = Integer.MAX_VALUE;

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitType type = unit.findType();

            if (type != null && SmogfrontAbilitySystem.getAbilities(this.game, type).contains(ability)) {
                least = Math.min(least, abilities.getCooldown(unit, ability));
            }
        }

        return least == Integer.MAX_VALUE ? 0 : Math.min((float) least / cooldown, 1);
    }
}
