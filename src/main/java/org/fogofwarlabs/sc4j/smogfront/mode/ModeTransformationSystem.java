package org.fogofwarlabs.sc4j.smogfront.mode;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Switches units between the modes of their kind: the transformations of a game, started by the mode orders ({@link ModeSwitchBehavior}).
 * <p>
 * A unit that becomes a structure takes the site whose cells lie under the collision box of the structure around the unit
 * ({@link DeploySites#findSiteCenter}), and its position there ({@link DeploySites#findUnitPosition}). A unit keeps the mode order that started
 * its transformation, and the orders queued behind it, until the transformation completes ({@link TransformationCompletedEvent}) or is
 * cancelled ({@link TransformationCancelledEvent}): the mode order cannot be interrupted, so the unit takes no other order before.
 * <p>
 * A structure that starts to turn into a unit that is no structure ({@link ModeUtils#leavesStructure}) takes the structure heading
 * ({@link ModeUtils#getStructureHeading}), so that the unit leaves it facing the way its structure and the animation of the switch are drawn.
 * <p>
 * A transformation has no requirement of the requirement system: a unit switches to every mode its type lists.
 */
public final class ModeTransformationSystem extends StandardTransformationSystem {
    private @Nullable Game game;

    /**
     * Creates a {@link ModeTransformationSystem} instance.
     */
    public ModeTransformationSystem() {
        this.game = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Attaches the engine default system, turns every structure that starts to turn into a unit that is no structure to the structure heading
     * ({@link TransformationStartedEvent}), and ends the mode order of every unit whose transformation completes
     * ({@link TransformationCompletedEvent}) or is cancelled ({@link TransformationCancelledEvent}).
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        super.attach(game);

        this.game = game;

        game.getEvents().addListener(TransformationStartedEvent.TYPE, this::faceLeavingStructure);
        game.getEvents().addListener(TransformationCompletedEvent.TYPE, event -> this.finishModeOrder(event.getUnit()));
        game.getEvents().addListener(TransformationCancelledEvent.TYPE, event -> this.finishModeOrder(event.getUnit()));
    }


    /**
     * Checks the requirement of a transformation.
     * <p>
     * A transformation has none: a unit switches to every mode its type lists.
     *
     * @param unit           the unit, of the type before the transformation
     * @param owner          the owner of the unit
     * @param transformation the transformation
     * @return {@link ActionVerdict#ALLOWED}
     */
    @Override
    protected @NotNull ActionVerdict checkRequirement(@NotNull Unit unit, @NotNull Player owner, @NotNull Transformation transformation) {
        return ActionVerdict.ALLOWED;
    }

    /**
     * Finds the center of the site a unit that becomes a structure takes.
     * <p>
     * The site has the cells under the collision box of the structure around the unit.
     *
     * @param unit           the unit, of the type before the transformation
     * @param transformation the transformation
     * @param position       receives the center of the site
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    protected void findSitePosition(@NotNull Unit unit, @NotNull Transformation transformation, @NotNull MutablePoint position) {
        this.requireGame().getSystem(DeploySites.KEY).findSiteCenter(transformation.getTarget(), unit.getPositionX(), unit.getPositionY(), position);
    }

    /**
     * Finds the position a unit that becomes a structure takes on its site.
     * <p>
     * The collision box of the structure lies on the cells of the site at that position.
     *
     * @param unit           the unit, of the type before the transformation
     * @param transformation the transformation
     * @param siteX          the x coordinate of the center of the site
     * @param siteY          the y coordinate of the center of the site
     * @param position       receives the position of the unit
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    protected void findUnitPosition(@NotNull Unit unit, @NotNull Transformation transformation,
                                    int siteX, int siteY, @NotNull MutablePoint position) {
        this.requireGame().getSystem(DeploySites.KEY).findUnitPosition(transformation.getTarget(), siteX, siteY, position);
    }

    /**
     * Releases the orders of a unit whose transformation starts.
     * <p>
     * A unit whose current order is a mode order keeps it and the orders queued behind it.
     *
     * @param unit           the unit, of the type before the transformation
     * @param transformation the transformation
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    protected void releaseOrders(@NotNull Unit unit, @NotNull Transformation transformation) {
        if (!this.hasModeOrder(unit)) {
            super.releaseOrders(unit, transformation);
        }
    }

    /**
     * Turns a structure that starts to turn into a unit that is no structure to the structure heading at once.
     */
    private void faceLeavingStructure(@NotNull TransformationStartedEvent event) {
        Game attachedGame = this.requireGame();

        if (ModeUtils.leavesStructure(attachedGame, event.getPreviousType(), event.getTransformation())) {
            MovementSystem movement = attachedGame.getSystem(MovementSystem.KEY);

            movement.setHeading(event.getUnit(), ModeUtils.getStructureHeading(movement.requireMotionState().getDirectionResolution()));
        }
    }

    /**
     * Ends the mode order of a unit whose transformation is over, so that it goes on with its queued orders. A unit with another order or none
     * keeps it.
     */
    private void finishModeOrder(@NotNull Unit unit) {
        if (this.hasModeOrder(unit)) {
            this.requireGame().getSystem(OrderSystem.KEY).finishOrder(unit);
        }
    }

    private boolean hasModeOrder(@NotNull Unit unit) {
        OrderType order = this.requireGame().getSystem(OrderSystem.KEY).findOrderType(unit);

        return order != null && ModeUtils.getKind(this.requireGame(), order) != ModeKind.NONE;
    }

    private @NotNull Game requireGame() {
        Game attachedGame = this.game;

        if (attachedGame == null) {
            throw Exceptions.newIllegalStateException("The mode transformations are not attached.");
        }

        return attachedGame;
    }
}
