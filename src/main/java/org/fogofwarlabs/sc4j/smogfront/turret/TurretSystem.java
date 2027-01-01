package org.fogofwarlabs.sc4j.smogfront.turret;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.combat.WeaponFiringEvent;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.VisualProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.TypeRegistry;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.VisualType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.movement.*;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Turns the turrets of the units of a game ({@link SmogfrontUnitProperties#TURRET}): the gun of a unit with a turret turns toward the unit it
 * aims at while its hull keeps its heading, and fires only when it points at it.
 * <p>
 * A unit aims at a target in place of turning to it ({@link #aim}). In its tick phase the system turns each turret by at most the turn rate
 * of its type, the shorter way: toward the last target the unit aimed at, for {@value #AIM_HOLD_TICKS} ticks after the aim, and else back to
 * its home, the heading of the hull. A unit fires at a target only when its turret points at it ({@link #isAimed}). The hull of a unit type
 * whose visual has one facing faces down, half a turn from up, whatever the heading of the unit.
 * <p>
 * The system keeps the turn of each turret from its home, the direction the unit last aimed at and the tick of that aim in columns of the
 * unit pool, part of the pool's hash and snapshot.
 * <p>
 * Determinism contract: the system draws no random value, visits units in pool order and allocates nothing after it is attached.
 */
public final class TurretSystem implements GameSystem, TickPhase {
    /**
     * The key of the turret system of a game.
     */
    public static final @NotNull SystemKey<TurretSystem> KEY = SystemKey.of("smogfront.turrets", TurretSystem.class);

    /**
     * The ticks a turret keeps pointing at the target of the last aim before it turns back to its home.
     */
    public static final int AIM_HOLD_TICKS = 40;

    /**
     * The share of a turn by which a turret may miss the direction to its target and still fire, as a divisor of the step count.
     */
    public static final int AIM_TOLERANCE_DIVISOR = 32;

    private static final int NEVER = -1000000;
    private static final int HALVES = 2;

    private static final @NotNull ColumnKey<IntColumn> TURN = ColumnKey.ofInt("smogfront.turret.turn", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> AIM_STEP = ColumnKey.ofInt("smogfront.turret.aim-step", 0, ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> AIM_TICK = ColumnKey.ofInt("smogfront.turret.aim-tick", NEVER, ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The turret system is not attached.");
        }

        return value;
    }


    private final @NotNull MotionModel motionModel;

    private @Nullable Game game;
    private @Nullable MotionState motion;

    private @Nullable TypeTable<UnitType> unitTable;
    private @NotNull TurretMount @Nullable [] mounts;
    private boolean @Nullable [] fixedHulls;

    private @Nullable IntColumn turns;
    private @Nullable IntColumn aimSteps;
    private @Nullable IntColumn aimTicks;

    /**
     * Creates a {@link TurretSystem} instance.
     *
     * @param motionModel the motion model of the game, which gives the direction to a target
     */
    public TurretSystem(@NotNull MotionModel motionModel) {
        this.motionModel = motionModel;

        this.game   = null;
        this.motion = null;

        this.unitTable  = null;
        this.mounts     = null;
        this.fixedHulls = null;

        this.turns    = null;
        this.aimSteps = null;
        this.aimTicks = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the turn of each turret from its home, the direction of the last aim and the tick of that aim.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, TURN);
        registrar.addColumn(Unit.KIND, AIM_STEP);
        registrar.addColumn(Unit.KIND, AIM_TICK);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Reads the turret of each unit type and whether its hull faces down, and listens to {@link WeaponFiringEvent}.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        TypeTable<VisualType> visuals = game.getContent().getTable(VisualType.KIND);
        TypeRegistry<UnitType> types = game.getContentDefinition().getTypes(UnitType.KIND);
        TurretMount[] typeMounts = new TurretMount[table.getTypeCount()];
        boolean[] oneFacing = new boolean[table.getTypeCount()];
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        for (int index = 0; index < types.getCount(); index++) {
            UnitType type = types.get(index);
            VisualType visual = table.get(UnitProperties.VISUAL, type);
            int typeIndex = table.indexOf(type);

            typeMounts[typeIndex] = table.get(SmogfrontUnitProperties.TURRET, type);
            oneFacing[typeIndex]  = visual == null || visuals.get(VisualProperties.FACINGS, visual) <= 1;
        }

        this.game   = game;
        this.motion = game.getSystem(MovementSystem.KEY).requireMotionState();

        this.unitTable  = table;
        this.mounts     = typeMounts;
        this.fixedHulls = oneFacing;

        this.turns    = pool.getColumn(TURN);
        this.aimSteps = pool.getColumn(AIM_STEP);
        this.aimTicks = pool.getColumn(AIM_TICK);

        game.getEvents().addListener(WeaponFiringEvent.TYPE, this::onWeaponFiring);
    }


    /**
     * Returns the turret of a unit.
     *
     * @param unit the unit
     * @return the turret of the type of the unit, {@link TurretMount#NONE} for a unit without type or turret
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull TurretMount getMount(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null ? requireAttached(this.mounts)[requireAttached(this.unitTable).indexOf(type)] : TurretMount.NONE;
    }

    /**
     * Aims the turret of a unit at a target: the turret turns toward it from this tick on, for {@value #AIM_HOLD_TICKS} ticks.
     *
     * @param unit   the unit that aims
     * @param target the unit aimed at
     * @return {@code true} if the unit has a turret, which aims in place of the hull turning, {@code false} for a unit without turret
     * @throws IllegalStateException if the system is not attached
     */
    public boolean aim(@NotNull Unit unit, @NotNull Unit target) {
        if (!this.getMount(unit).isTurret()) {
            return false;
        }

        int horizontal = target.getPositionX() - unit.getPositionX();
        int vertical = target.getPositionY() - unit.getPositionY();

        if (horizontal != 0 || vertical != 0) {
            requireAttached(this.aimSteps).set(unit.getIndex(), this.motionModel.calculateDirection(horizontal, vertical));
            requireAttached(this.aimTicks).set(unit.getIndex(), requireAttached(this.game).getTick());
        }

        return true;
    }

    /**
     * Ends the aim of a unit: its turret turns back to its home from this tick on.
     *
     * @param unit the unit
     * @throws IllegalStateException if the system is not attached
     */
    public void releaseAim(@NotNull Unit unit) {
        requireAttached(this.aimTicks).set(unit.getIndex(), NEVER);
    }

    /**
     * Checks whether the turret of a unit points at a target, within {@code 1 / }{@value #AIM_TOLERANCE_DIVISOR} of a turn. A unit without
     * turret and a unit at the position of the target always point at it.
     *
     * @param unit   the unit
     * @param target the target unit
     * @return {@code true} if the unit points at the target, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isAimed(@NotNull Unit unit, @NotNull Unit target) {
        int horizontal = target.getPositionX() - unit.getPositionX();
        int vertical = target.getPositionY() - unit.getPositionY();

        if (!this.getMount(unit).isTurret() || horizontal == 0 && vertical == 0) {
            return true;
        }

        DirectionResolution resolution = requireAttached(this.motion).getDirectionResolution();
        int difference = resolution.getTurnDifference(this.getTurretStep(unit), this.motionModel.calculateDirection(horizontal, vertical));

        return Math.abs(difference) <= resolution.getStepCount() / AIM_TOLERANCE_DIVISOR;
    }

    /**
     * Checks whether the turret of a unit is at its home, the heading of the hull.
     *
     * @param unit the unit
     * @return {@code true} if the turret is at its home or the unit has no turret, {@code false} while the turret is turned
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isHome(@NotNull Unit unit) {
        return requireAttached(this.turns).get(unit.getIndex()) == 0;
    }

    /**
     * Returns the heading of the hull of a unit, the home of its turret.
     *
     * @param unit the unit
     * @return the heading of the unit, or half a turn from up for a unit type whose visual has one facing
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull Direction getHullDirection(@NotNull Unit unit) {
        return requireAttached(this.motion).getDirectionResolution().get(this.getHullStep(unit));
    }

    /**
     * Returns the direction the turret of a unit points in.
     *
     * @param unit the unit
     * @return the direction of the turret, the heading of the hull ({@link #getHullDirection}) for a unit without turret
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull Direction getTurretDirection(@NotNull Unit unit) {
        return requireAttached(this.motion).getDirectionResolution().get(this.getTurretStep(unit));
    }

    /**
     * Runs this phase of the current tick.
     * <p>
     * Turns the turret of every unit in the game toward the target of its aim while the aim holds, else toward its home; the turret of a
     * unit without turret stays at its home.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        DirectionResolution resolution = requireAttached(this.motion).getDirectionResolution();
        IntColumn turnColumn = requireAttached(this.turns);
        IntColumn stepColumn = requireAttached(this.aimSteps);
        IntColumn tickColumn = requireAttached(this.aimTicks);
        int tick = game.getTick();
        Unit unit = pool.findFirstUsed();

        while (unit != null) {
            int index = unit.getIndex();
            int turnRate = this.getMount(unit).getTurnRate();

            if (turnRate <= 0 || !unit.isInGame()) {
                turnColumn.set(index, 0);
            } else {
                int hull = this.getHullStep(unit);
                int wanted = tick - tickColumn.get(index) <= AIM_HOLD_TICKS ? stepColumn.get(index) : hull;
                int turned = resolution.turnToward(resolution.normalize(hull + turnColumn.get(index)), wanted, turnRate);

                turnColumn.set(index, resolution.getTurnDifference(hull, turned));
            }

            unit = pool.findNextUsed(unit);
        }
    }

    /**
     * Keeps a weapon from firing while the turret of the unit does not point at the target.
     */
    private void onWeaponFiring(@NotNull WeaponFiringEvent event) {
        if (!this.isAimed(event.getAttackerUnit(), event.getTargetUnit())) {
            event.setCancelled(true);
        }
    }

    /**
     * Returns the step of the heading of the hull of a unit: half a turn for a unit type whose visual has one facing.
     */
    private int getHullStep(@NotNull Unit unit) {
        UnitType type = unit.findType();
        MotionState attachedMotion = requireAttached(this.motion);

        if (type != null && requireAttached(this.fixedHulls)[requireAttached(this.unitTable).indexOf(type)]) {
            return attachedMotion.getDirectionResolution().getStepCount() / HALVES;
        }

        return attachedMotion.getHeading(unit).getStep();
    }

    /**
     * Returns the step of the direction the turret of a unit points in.
     */
    private int getTurretStep(@NotNull Unit unit) {
        DirectionResolution resolution = requireAttached(this.motion).getDirectionResolution();

        return resolution.normalize(this.getHullStep(unit) + requireAttached(this.turns).get(unit.getIndex()));
    }
}
