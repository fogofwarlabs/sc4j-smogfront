package org.fogofwarlabs.sc4j.smogfront.rules;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.StandardRallyPoints;
import org.fogofwarlabs.sc4j.engine.production.UnitProducedEvent;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Sends the units the producers make where they are needed, over the engine default rally points ({@link StandardRallyPoints}), which keep
 * the rally points: a unit that was made for a site goes there to turn into its structure ({@link DeploySites}), a worker gathers from the
 * rally target it can gather from, a unit follows a rally target of its owner, and every other unit moves to the rally point.
 * <p>
 * Determinism contract: the system adds no random value and no allocation to the engine default rally points.
 */
public final class DispatchRallyPoints extends StandardRallyPoints {
    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The rally points are not attached.");
        }

        return value;
    }


    private final @NotNull OrderType gatherOrder;
    private final @NotNull OrderType deployOrder;

    private final @NotNull MutablePoint scratchPoint;
    private final @NotNull MutableOrderTarget scratchTarget;

    private @Nullable Game game;

    /**
     * Creates a {@link DispatchRallyPoints} instance.
     *
     * @param moveOrder   the order that sends a unit to a rally point or after a rally target
     * @param gatherOrder the order of a worker that gathers from a rally target
     * @param deployOrder the order that sends a unit to the site it was made for
     */
    public DispatchRallyPoints(@NotNull OrderType moveOrder, @NotNull OrderType gatherOrder, @NotNull OrderType deployOrder) {
        super(moveOrder);

        this.gatherOrder = gatherOrder;
        this.deployOrder = deployOrder;

        this.scratchPoint  = new MutablePoint();
        this.scratchTarget = new MutableOrderTarget();

        this.game = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        super.attach(game);

        this.game = game;
    }

    /**
     * Gives a made unit its first order. A unit that was made for a site gets the order to turn into its structure there. A worker gets the
     * gather order on a rally target it can gather from, and any unit the move order on a rally target of its owner, which it follows; every
     * other unit gets the move order on the rally point, if the producer has one.
     *
     * @param event the event of the made unit
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    protected void onUnitProduced(@NotNull UnitProducedEvent event) {
        Game attachedGame = requireAttached(this.game);
        OrderSystem orders = attachedGame.getSystem(OrderSystem.KEY);
        Unit producer = event.getProducer();
        Unit unit = event.getUnit();
        Unit target = this.findRallyTarget(producer);

        if (attachedGame.getSystem(DeploySites.KEY).takeFinishedSite(producer, this.scratchPoint)) {
            orders.assignOrder(unit, this.deployOrder, this.scratchTarget.setPoint(this.scratchPoint.getX(), this.scratchPoint.getY()));
        } else if (target != null && this.isGathered(unit, target)) {
            orders.assignOrder(unit, this.gatherOrder, this.scratchTarget.setUnit(target));
        } else if (target != null && target != unit && target.findOwner() == unit.findOwner()) {
            orders.assignOrder(unit, this.getRallyOrder(), this.scratchTarget.setUnit(target));
        } else if (this.getRallyPoint(producer, this.scratchPoint)) {
            orders.assignOrder(unit, this.getRallyOrder(), this.scratchTarget.setPoint(this.scratchPoint.getX(), this.scratchPoint.getY()));
        }
    }

    /**
     * Checks whether a unit gathers from a rally target: the unit is a worker and the target holds resources.
     */
    private boolean isGathered(@NotNull Unit unit, @NotNull Unit target) {
        Game attachedGame = requireAttached(this.game);
        TypeTable<UnitType> table = attachedGame.getContent().getTable(UnitType.KIND);
        UnitType type = unit.findType();

        return type != null && table.has(UnitProperties.TAGS, type, UnitTag.WORKER) &&
               attachedGame.getSystem(HarvestSystem.KEY).getResourceAmount(target) > 0;
    }
}
