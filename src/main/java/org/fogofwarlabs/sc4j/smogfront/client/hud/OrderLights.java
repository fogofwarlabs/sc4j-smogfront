package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.client.hud.CommandButton;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.smogfront.content.HudProperties;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Lights the command button of what the active unit of the selection does ({@link UnitPanel#findActiveUnit}): the button that stands for
 * the order the unit runs ({@link SlotCardSource#findOrder}), or the button of the order the content names for it
 * ({@link HudProperties#LIGHTS}). A button lights only while the card shows it; without an active unit the order lit last stays.
 */
public final class OrderLights implements CommandGrid.Lights {
    private final @NotNull GameView view;
    private final @NotNull SmogfrontContent content;
    private final @NotNull UnitPanel panel;
    private final @NotNull SlotCardSource source;

    private @Nullable OrderType litOrder;

    /**
     * Creates an {@link OrderLights} instance that lights nothing yet.
     *
     * @param view    the read-only view of the game
     * @param content the game's content
     * @param panel   the selection panel, which names the active unit
     * @param source  the source of the card's buttons, which names the order of a button
     */
    public OrderLights(@NotNull GameView view, @NotNull SmogfrontContent content, @NotNull UnitPanel panel, @NotNull SlotCardSource source) {
        this.view    = view;
        this.content = content;
        this.panel   = panel;
        this.source  = source;

        this.litOrder = null;
    }

    /**
     * Finds the lit button among the buttons of the card.
     *
     * @param buttons the buttons the card shows
     * @return the button that stands for the order lit for the active unit, or {@code null} for none
     */
    @Override
    public @Nullable CommandButton findLit(@NotNull List<@NotNull CommandButton> buttons) {
        Unit active = this.panel.findActiveUnit();

        if (active != null) {
            OrderType order = this.view.getUnitView(active).findOrderType();
            OrderType named = order != null ? this.content.findValue(order, HudProperties.LIGHTS) : null;

            this.litOrder = named != null ? named : order;
        }

        if (this.litOrder == null) {
            return null;
        }

        for (CommandButton button : buttons) {
            if (this.source.findOrder(button) == this.litOrder) {
                return button;
            }
        }

        return null;
    }
}
