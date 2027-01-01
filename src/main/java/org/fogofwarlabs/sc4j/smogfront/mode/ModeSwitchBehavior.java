package org.fogofwarlabs.sc4j.smogfront.mode;

import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.order.OrderBehavior;
import org.fogofwarlabs.sc4j.engine.order.OrderContext;
import org.fogofwarlabs.sc4j.engine.production.Transformation;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.turret.TurretSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Switches the mode of a unit by a transformation ({@link TransformationSystem}): the behavior of every mode order ({@link ModeProperties#KIND}).
 * <p>
 * The start of the order starts the transformation of the order ({@link ModeUtils#findTransformation}); the order ends when the transformation
 * completes or is cancelled ({@link ModeTransformationSystem}), and at once when the unit may not start it.
 * <p>
 * A unit whose turret is turned ({@link TurretSystem#isHome}) first ends its aim and waits until the turret is back at its home. A unit that
 * turns into a structure ({@link ModeUtils#entersStructure}) first turns in place to the structure heading
 * ({@link ModeUtils#faceStructureHeading}). Then the transformation starts.
 * <p>
 * Determinism contract: the behavior draws no random value and allocates nothing.
 */
public final class ModeSwitchBehavior implements OrderBehavior<OrderContext> {
    /**
     * Finds the transformation of the current order of a unit.
     *
     * @return the transformation, or {@code null} for a unit without type or order and for an order that starts none for the unit's type
     */
    private static @Nullable Transformation findTransformation(@NotNull OrderContext context, @NotNull Unit unit) {
        UnitType type = unit.findType();
        OrderType order = context.getOrders().findOrderType(unit);

        return type != null && order != null ? ModeUtils.findTransformation(context.getGame(), type, order) : null;
    }


    /**
     * Creates a {@link ModeSwitchBehavior} instance.
     */
    public ModeSwitchBehavior() {
    }

    /**
     * Starts the order of a unit when it becomes the unit's current order.
     * <p>
     * Ends the aim of the unit, turns a unit that turns into a structure to the structure heading, and starts the transformation of the order
     * when the unit is ready for it.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order starts
     */
    @Override
    public void start(@NotNull OrderContext context, @NotNull Unit unit) {
        context.getGame().getSystem(TurretSystem.KEY).releaseAim(unit);

        if (this.prepare(context, unit)) {
            this.startTransformation(context, unit);
        }
    }

    /**
     * Runs the order of one unit for one tick.
     * <p>
     * Starts the transformation of a unit that has become ready for it, and ends the order of a unit that may not start it.
     *
     * @param context the context of the dispatch
     * @param unit    the unit whose order runs
     */
    @Override
    public void update(@NotNull OrderContext context, @NotNull Unit unit) {
        OrderType order = context.getOrders().findOrderType(unit);

        if (order == null || context.getGame().getSystem(TransformationSystem.KEY).isTransforming(unit)) {
            return;
        }

        boolean allowed = this.prepare(context, unit) ? this.startTransformation(context, unit)
                                                      : ModeUtils.checkOrder(context.getGame(), unit, order).isAllowed();

        if (!allowed) {
            context.getOrders().finishOrder(unit);
        }
    }

    /**
     * Readies a unit for the transformation of its current order: a unit that turns into a structure turns to the structure heading. A unit is
     * ready when its turret is at its home and it faces the heading the transformation needs.
     *
     * @return {@code true} if the unit is ready, {@code false} otherwise
     */
    private boolean prepare(@NotNull OrderContext context, @NotNull Unit unit) {
        boolean home = context.getGame().getSystem(TurretSystem.KEY).isHome(unit);
        boolean faced = this.face(context, unit);

        return home && faced;
    }

    /**
     * Turns a unit that turns into a structure by the transformation of its current order to the structure heading, unless it faces it.
     *
     * @return {@code true} if the unit faces the heading or the transformation needs none, {@code false} if the unit still turns
     */
    private boolean face(@NotNull OrderContext context, @NotNull Unit unit) {
        UnitType type = unit.findType();
        Transformation found = findTransformation(context, unit);

        return type == null || found == null || !ModeUtils.entersStructure(context.getGame(), type, found) ||
               ModeUtils.faceStructureHeading(context.getGame(), unit);
    }

    /**
     * Starts the transformation of the current order of a unit.
     *
     * @return {@code true} if the transformation started, {@code false} if it was refused
     */
    private boolean startTransformation(@NotNull OrderContext context, @NotNull Unit unit) {
        Transformation found = findTransformation(context, unit);

        return found != null &&
               context.getGame().getSystem(TransformationSystem.KEY).startTransformation(unit, found.getTarget()).isAllowed();
    }
}
