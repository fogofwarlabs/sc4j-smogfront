package org.fogofwarlabs.sc4j.smogfront.mode;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.AnimationKind;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.movement.Direction;
import org.fogofwarlabs.sc4j.engine.movement.DirectionResolution;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.production.Transformation;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Finds the transformations of the unit types by the orders that start them ({@link ModeProperties#MODE_ORDER}).
 */
public final class ModeUtils {
    /**
     * The number of halves of a full turn.
     */
    private static final int HALVES = 2;

    /**
     * Returns the heading a unit takes before it turns into a structure and keeps when it leaves one: half a turn from up, the heading that
     * faces the viewer, from which the structures and their set-up and pack-up animations are drawn.
     *
     * @param directions the direction resolution of the heading
     * @return the heading
     */
    public static @NotNull Direction getStructureHeading(@NotNull DirectionResolution directions) {
        return directions.get(directions.getStepCount() / HALVES);
    }

    /**
     * Stops a unit and turns it in place to the structure heading ({@link #getStructureHeading}) at its turn rate, the shorter way, unless it
     * faces it.
     *
     * @param game the game
     * @param unit the unit
     * @return {@code true} if the unit faces the structure heading, {@code false} if it still turns
     */
    public static boolean faceStructureHeading(@NotNull Game game, @NotNull Unit unit) {
        MovementSystem movement = game.getSystem(MovementSystem.KEY);
        MotionState motion = movement.requireMotionState();
        Direction heading = getStructureHeading(motion.getDirectionResolution());

        if (motion.getHeading(unit) == heading) {
            return true;
        }

        movement.stop(unit);
        movement.turnTo(unit, heading);

        return false;
    }

    /**
     * Checks whether a transformation turns a unit of a type into a structure.
     *
     * @param game           the game
     * @param type           the unit type before the transformation
     * @param transformation the transformation
     * @return {@code true} if the type is no structure and the target of the transformation is one, {@code false} otherwise
     */
    public static boolean entersStructure(@NotNull Game game, @NotNull UnitType type, @NotNull Transformation transformation) {
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);

        return !table.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE) &&
               table.has(UnitProperties.TAGS, transformation.getTarget(), UnitTag.STRUCTURE);
    }

    /**
     * Checks whether a transformation turns a structure of a type into a unit that is no structure.
     *
     * @param game           the game
     * @param type           the unit type before the transformation
     * @param transformation the transformation
     * @return {@code true} if the type is a structure and the target of the transformation is none, {@code false} otherwise
     */
    public static boolean leavesStructure(@NotNull Game game, @NotNull UnitType type, @NotNull Transformation transformation) {
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);

        return table.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE) &&
               !table.has(UnitProperties.TAGS, transformation.getTarget(), UnitTag.STRUCTURE);
    }

    /**
     * Returns what an order type does to the mode of a unit.
     *
     * @param game  the game
     * @param order the order type
     * @return the mode kind, {@link ModeKind#NONE} for an order type that switches no mode
     */
    public static @NotNull ModeKind getKind(@NotNull Game game, @NotNull OrderType order) {
        return game.getContent().getTable(OrderType.KIND).get(ModeProperties.KIND, order);
    }

    /**
     * Returns what a transformation does to the mode of a unit.
     *
     * @param game           the game
     * @param transformation the transformation
     * @return the mode kind of the order that starts the transformation, {@link ModeKind#NONE} for one no order starts
     */
    public static @NotNull ModeKind getKind(@NotNull Game game, @NotNull Transformation transformation) {
        OrderType order = findOrder(game, transformation);

        return order != null ? getKind(game, order) : ModeKind.NONE;
    }

    /**
     * Finds the order that starts a transformation.
     *
     * @param game           the game
     * @param transformation the transformation
     * @return the order type, or {@code null} for a transformation no order starts
     */
    public static @Nullable OrderType findOrder(@NotNull Game game, @NotNull Transformation transformation) {
        return game.getContent().getTable(UnitType.KIND).get(ModeProperties.MODE_ORDER, transformation.getTarget());
    }

    /**
     * Finds the transformation an order starts for units of a type.
     *
     * @param game  the game
     * @param type  the unit type
     * @param order the order type
     * @return the transformation, or {@code null} if the unit type has none the order starts
     */
    public static @Nullable Transformation findTransformation(@NotNull Game game, @NotNull UnitType type, @NotNull OrderType order) {
        List<Transformation> transformations = game.getContent().getTable(UnitType.KIND).get(UnitProperties.TRANSFORMATIONS, type);

        for (int index = 0; index < transformations.size(); index++) {
            if (findOrder(game, transformations.get(index)) == order) {
                return transformations.get(index);
            }
        }

        return null;
    }

    /**
     * Finds the structure units of a type turn into on a site.
     *
     * @param game the game
     * @param type the unit type
     * @return the target of the first transformation into a structure, or {@code null} for a structure and for a unit type that turns into none
     */
    public static @Nullable UnitType findSiteStructure(@NotNull Game game, @NotNull UnitType type) {
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        List<Transformation> transformations = table.get(UnitProperties.TRANSFORMATIONS, type);

        if (table.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE)) {
            return null;
        }

        for (int index = 0; index < transformations.size(); index++) {
            UnitType target = transformations.get(index).getTarget();

            if (table.has(UnitProperties.TAGS, target, UnitTag.STRUCTURE)) {
                return target;
            }
        }

        return null;
    }

    /**
     * Finds the animation a unit plays while it transforms: the animation of the order that starts the running transformation
     * ({@link ModeProperties#ANIMATION}).
     *
     * @param game the game
     * @param unit the unit
     * @return the animation kind, or {@code null} for a unit that runs no transformation and for an order without animation
     */
    public static @Nullable AnimationKind findAnimation(@NotNull Game game, @NotNull Unit unit) {
        Transformation running = game.getSystem(TransformationSystem.KEY).findRunningTransformation(unit);
        OrderType order = running != null ? findOrder(game, running) : null;

        return order != null ? game.getContent().getTable(OrderType.KIND).get(ModeProperties.ANIMATION, order) : null;
    }

    /**
     * Checks whether a unit may start the transformation of an order where it stands
     * ({@link TransformationSystem#checkTransformation}).
     *
     * @param game  the game
     * @param unit  the unit
     * @param order the order type
     * @return the verdict of the transformation system, or {@link ActionVerdict#UNSUPPORTED} if the type of the unit has no such transformation
     */
    public static @NotNull ActionVerdict checkOrder(@NotNull Game game, @NotNull Unit unit, @NotNull OrderType order) {
        UnitType type = unit.findType();
        Transformation found = type != null ? findTransformation(game, type, order) : null;

        return found != null ? game.getSystem(TransformationSystem.KEY).checkTransformation(unit, found.getTarget()) : ActionVerdict.UNSUPPORTED;
    }

    private ModeUtils() {
    }
}
