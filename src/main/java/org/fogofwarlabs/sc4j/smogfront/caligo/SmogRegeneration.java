package org.fogofwarlabs.sc4j.smogfront.caligo;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Lets units regain hit points in smog: a complete unit in the game whose type has a smog regeneration
 * ({@link CaligoProperties#SMOG_REGENERATION}) and that stands in smog ({@link SmogSystem#isSmog}) regains that many hit points per minute,
 * up to its full hit points.
 * <p>
 * Determinism contract: the phase runs every {@value #INTERVAL} ticks and visits the units in pool order; the system draws no random value
 * and allocates nothing after it is attached.
 */
public final class SmogRegeneration implements GameSystem, TickPhase {
    /**
     * The key of the smog regeneration of a game.
     */
    public static final @NotNull SystemKey<SmogRegeneration> KEY = SystemKey.of("smogfront.smog-regeneration", SmogRegeneration.class);

    /**
     * The ticks between two passes that give back hit points.
     */
    public static final int INTERVAL = 10;

    private static final int MINUTE_TICKS = 1200;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The smog regeneration is not attached.");
        }

        return value;
    }


    private @Nullable TypeTable<UnitType> unitTable;

    /**
     * Creates a {@link SmogRegeneration} instance. It keeps no state until it is attached.
     */
    public SmogRegeneration() {
        this.unitTable = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.unitTable = game.getContent().getTable(UnitType.KIND);
    }


    /**
     * Returns the hit points a unit of a type regains per minute in smog.
     *
     * @param type the unit type
     * @return the smog regeneration of the type, {@code 0} for a unit type that regains none
     * @throws IllegalStateException if the system is not attached
     */
    public int getRegeneration(@NotNull UnitType type) {
        return requireAttached(this.unitTable).get(CaligoProperties.SMOG_REGENERATION, type);
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Every {@value #INTERVAL} ticks, gives each complete unit with a smog regeneration that stands in smog the hit points of that many
     * ticks.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        if (game.getTick() % INTERVAL != 0) {
            return;
        }

        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        SmogSystem smog = game.getSystem(SmogSystem.KEY);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            UnitType type = unit.findType();
            int rate = type != null && unit.isInGame() && unit.isComplete() ? this.getRegeneration(type) : 0;

            if (rate <= 0 || !smog.isSmog(unit.getPositionX(), unit.getPositionY())) {
                continue;
            }

            int hitPoints = combat.getHitPoints(unit);
            int maximum = combat.getMaximumHitPoints(unit);

            if (hitPoints > 0 && hitPoints < maximum) {
                combat.setHitPoints(unit, Math.min(maximum, hitPoints + (rate << FixedPointUtils.FRACTION_BITS) * INTERVAL / MINUTE_TICKS));
            }
        }
    }
}
