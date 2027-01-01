package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.ability.StandardEnergySystem;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The engine default energy system ({@link StandardEnergySystem}) with a regeneration per minute: every complete unit gains the energy rate of
 * its type ({@link AbilityProperties#ENERGY_RATE}) in each minute, spread over the ticks of the minute, up to its maximum energy.
 * <p>
 * The part of a tick is the whole share of the minute up to the end of the tick less the share up to its start, so any {@value #MINUTE_TICKS}
 * ticks in a row add exactly the rate.
 * <p>
 * Determinism contract: the phase visits the units in pool order; the system draws no random value and allocates nothing after it is attached.
 */
public final class MinuteEnergySystem extends StandardEnergySystem {
    /**
     * The ticks of one minute.
     */
    public static final int MINUTE_TICKS = 1200;

    /**
     * Returns the energy a unit has in whole points.
     *
     * @param energy the energy system of the game
     * @param unit   the unit
     * @return the whole points, {@code 0} for a unit without energy
     */
    public static int getPoints(@NotNull EnergySystem energy, @NotNull Unit unit) {
        return energy.getEnergy(unit) >> FixedPointUtils.FRACTION_BITS;
    }

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The energy system is not attached.");
        }

        return value;
    }

    /**
     * Returns the energy a rate per minute gives from tick {@code 0} up to the start of a tick, in the engine's fixed-point format.
     */
    private static long getShare(int rate, long tick) {
        return tick * rate * FixedPointUtils.ONE / MINUTE_TICKS;
    }


    private @Nullable TypeTable<UnitType> unitTable;

    /**
     * Creates a {@link MinuteEnergySystem} instance that holds no energy until it is attached.
     */
    public MinuteEnergySystem() {
        this.unitTable = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        super.attach(game);

        this.unitTable = game.getContent().getTable(UnitType.KIND);
    }

    /**
     * Runs this phase of the current tick.
     * <p>
     * Runs the phase of the engine default system, then adds the part of the energy rate of its type to each complete unit.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        super.run(game);

        TypeTable<UnitType> table = requireAttached(this.unitTable);
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        long tick = game.getTick();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();
            int rate = type != null && unit.isComplete() ? table.get(AbilityProperties.ENERGY_RATE, type) : 0;

            if (rate > 0) {
                this.setEnergy(unit, this.getEnergy(unit) + (int) (getShare(rate, tick + 1) - getShare(rate, tick)));
            }
        }
    }
}
