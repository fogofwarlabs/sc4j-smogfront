package org.fogofwarlabs.sc4j.smogfront.air;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.UnitLifecycleState;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitSpawnedEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the altitude of the air units ({@link AirProperties#isAirborne}): an air unit takes off when it appears and climbs to the flight
 * height of its type ({@link AirProperties#FLIGHT_HEIGHT}) over {@value #TAKE_OFF_TICKS} ticks, flies at that height, and comes down to
 * the ground over the dying time of its type while it dies. Every other unit stays on the ground.
 * <p>
 * The altitude only shows: it moves the shadow the client draws under an air unit and changes no rule. The tick an air unit took off is
 * kept in a column of the unit pool.
 * <p>
 * Determinism contract: the system draws no random value and allocates nothing after it is attached.
 */
public final class FlightSystem implements GameSystem {
    /**
     * The key of the flight system of a game.
     */
    public static final @NotNull SystemKey<FlightSystem> KEY = SystemKey.of("smogfront.flight", FlightSystem.class);

    /**
     * The ticks an air unit climbs from the ground to its flight height.
     */
    public static final int TAKE_OFF_TICKS = 30;

    private static final @NotNull ColumnKey<IntColumn> TAKE_OFF = ColumnKey.ofInt("smogfront.flight.takeOff", 0, ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The flight system is not attached.");
        }

        return value;
    }


    private @Nullable Game game;
    private @Nullable TypeTable<UnitType> unitTable;
    private @Nullable IntColumn takeOffs;

    /**
     * Creates a {@link FlightSystem} instance. It keeps no pool until it is attached.
     */
    public FlightSystem() {
        this.game      = null;
        this.unitTable = null;
        this.takeOffs  = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the tick each unit took off.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, TAKE_OFF);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.game      = game;
        this.unitTable = game.getContent().getTable(UnitType.KIND);
        this.takeOffs  = game.getPool(Unit.KIND).getColumn(TAKE_OFF);

        game.getEvents().addListener(UnitSpawnedEvent.TYPE, this::onUnitSpawned);
    }


    /**
     * Returns the altitude of a unit.
     * <p>
     * An air unit climbs evenly from the ground to the flight height of its type in the {@value #TAKE_OFF_TICKS} ticks after it appeared,
     * and while it dies comes down evenly to reach the ground when its dying time ends. Every other unit has the altitude {@code 0}.
     *
     * @param unit the unit
     * @return the height over the ground in world units, from {@code 0} to the flight height of the type of the unit
     * @throws IllegalStateException if the system is not attached
     */
    public int getAltitude(@NotNull Unit unit) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitType type = unit.findType();

        if (!AirProperties.isAirborne(table, type)) {
            return 0;
        }

        int height = table.get(AirProperties.FLIGHT_HEIGHT, type);
        int tick = requireAttached(this.game).getTick();

        if (unit.getLifecycleState() == UnitLifecycleState.DYING) {
            int dyingTime = table.get(UnitProperties.DYING_TIME, type);

            return dyingTime > 0 ? height * Math.clamp(unit.getReleaseTime() - tick, 0, dyingTime) / dyingTime : 0;
        }

        int climbed = Math.clamp(tick - requireAttached(this.takeOffs).get(unit.getIndex()), 0, TAKE_OFF_TICKS);

        return height * climbed / TAKE_OFF_TICKS;
    }

    /**
     * Notes the tick a spawned air unit takes off.
     */
    private void onUnitSpawned(@NotNull UnitSpawnedEvent event) {
        requireAttached(this.takeOffs).set(event.getUnit().getIndex(), requireAttached(this.game).getTick());
    }
}
