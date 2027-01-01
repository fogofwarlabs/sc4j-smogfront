package org.fogofwarlabs.sc4j.smogfront.caligo;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontPlacementRules;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Lets condensers earn condensate from smog. A condenser is a unit whose type has a condense rate ({@link CaligoProperties#CONDENSE_RATE}).
 * <ul>
 *     <li>A complete condenser in the game that does not transform earns its owner, once per second, the condense rate per minute times
 *     the average density of the smog over the cells within its condense radius ({@link CaligoProperties#CONDENSE_RADIUS}), as a share of
 *     the full density ({@link SmogSystem#FULL_DENSITY}). Parts of a point add up until they make a whole one.</li>
 *     <li>A condenser is set up only where there is smog ({@link #NEEDS_SMOG}), and not closer than its condense spacing
 *     ({@link CaligoProperties#CONDENSE_SPACING}) to another condenser ({@link #TOO_CLOSE}); {@link SmogfrontPlacementRules} applies
 *     both.</li>
 * </ul>
 * The parts of a point each condenser has earned are kept in a column of the unit pool.
 * <p>
 * Determinism contract: the phase runs every {@value #INTERVAL} ticks and visits the units in pool order; the system draws no random value
 * and allocates nothing after it is attached.
 */
public final class CondenserSystem implements GameSystem, TickPhase {
    /**
     * The key of the condensers of a game.
     */
    public static final @NotNull SystemKey<CondenserSystem> KEY = SystemKey.of("smogfront.condensers", CondenserSystem.class);

    /**
     * The ticks between two payments of the condensers.
     */
    public static final int INTERVAL = 20;

    /**
     * The refusal of a condenser site without smog.
     */
    public static final @NotNull ActionVerdict NEEDS_SMOG = ActionVerdict.ofSiteRefusal("smogfront:condenser-needs-smog");
    /**
     * The refusal of a condenser site too close to another condenser.
     */
    public static final @NotNull ActionVerdict TOO_CLOSE = ActionVerdict.ofSiteRefusal("smogfront:condenser-too-close");

    private static final @NotNull ColumnKey<IntColumn> EARNED = ColumnKey.ofInt("smogfront.condenser.earned", 0, ColumnReset.ON_ALLOCATE);

    private static final int MINUTE_SECONDS = 60;
    private static final int CELL_SIZE = 32;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The condensers are not attached.");
        }

        return value;
    }


    private final @NotNull ResourceKind condensate;

    private @Nullable Game game;

    private @Nullable TypeTable<UnitType> unitTable;

    private @Nullable IntColumn earned;

    /**
     * Creates a {@link CondenserSystem} instance.
     *
     * @param condensate the resource kind the condensers earn
     */
    public CondenserSystem(@NotNull ResourceKind condensate) {
        this.condensate = condensate;

        this.game = null;

        this.unitTable = null;

        this.earned = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the parts of a point each condenser has earned.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, EARNED);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.game = game;

        this.unitTable = game.getContent().getTable(UnitType.KIND);

        this.earned = game.getPool(Unit.KIND).getColumn(EARNED);
    }


    /**
     * Returns the condensate a unit of a type earns per minute in smog of the full density.
     *
     * @param type the unit type
     * @return the condense rate, {@code 0} for a unit type that earns none
     * @throws IllegalStateException if the system is not attached
     */
    public int getRate(@NotNull UnitType type) {
        return requireAttached(this.unitTable).get(CaligoProperties.CONDENSE_RATE, type);
    }

    /**
     * Returns the average density of the smog a condenser of a type earns from at a position: over the cells whose middle lies within the
     * condense radius of the type.
     *
     * @param type the unit type
     * @param x    the world x
     * @param y    the world y
     * @return the average density, {@code 0} to {@value SmogSystem#FULL_DENSITY}
     * @throws IllegalStateException if the system is not attached
     */
    public int getDensity(@NotNull UnitType type, int x, int y) {
        SmogSystem smog = requireAttached(this.game).getSystem(SmogSystem.KEY);
        int radius = requireAttached(this.unitTable).get(CaligoProperties.CONDENSE_RADIUS, type);
        int step = CELL_SIZE;
        int total = 0;
        int count = 0;

        for (int offsetY = -radius / step * step; offsetY <= radius; offsetY += step) {
            for (int offsetX = -radius / step * step; offsetX <= radius; offsetX += step) {
                if (offsetX * offsetX + offsetY * offsetY <= radius * radius) {
                    total += smog.findDensity(x + offsetX, y + offsetY);
                    count++;
                }
            }
        }

        return total / count;
    }

    /**
     * Returns the condensate a condenser earns per minute where it stands, in parts of {@value SmogSystem#FULL_DENSITY} per point.
     *
     * @param unit the condenser
     * @return the earnings, {@code 0} for a unit that is no condenser
     * @throws IllegalStateException if the system is not attached
     */
    public int getEarnings(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null ? this.getRate(type) * this.getDensity(type, unit.getPositionX(), unit.getPositionY()) : 0;
    }

    /**
     * Checks whether a condenser of a type may be set up at a position: there is smog at the position and no other condenser stands closer
     * than the condense spacing of the type.
     *
     * @param type the unit type
     * @param x    the world x of the middle of the site
     * @param y    the world y of the middle of the site
     * @return {@link ActionVerdict#ALLOWED} if the condenser may take the site or the type is no condenser, else {@link #NEEDS_SMOG} or {@link #TOO_CLOSE}
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull ActionVerdict checkSite(@NotNull UnitType type, int x, int y) {
        Game attachedGame = requireAttached(this.game);

        if (this.getRate(type) <= 0) {
            return ActionVerdict.ALLOWED;
        }

        if (!attachedGame.getSystem(SmogSystem.KEY).isSmog(x, y)) {
            return NEEDS_SMOG;
        }

        long spacing = requireAttached(this.unitTable).get(CaligoProperties.CONDENSE_SPACING, type);
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            UnitType otherType = other.findType();
            long distanceX = other.getPositionX() - x;
            long distanceY = other.getPositionY() - y;
            boolean near = distanceX * distanceX + distanceY * distanceY < spacing * spacing;

            if (otherType != null && other.isInGame() && this.getRate(otherType) > 0 && near) {
                return TOO_CLOSE;
            }
        }

        return ActionVerdict.ALLOWED;
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Every {@value #INTERVAL} ticks, pays every complete condenser that does not transform its earnings of one second.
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
        EconomySystem economy = game.getSystem(EconomySystem.KEY);
        TransformationSystem transformations = game.getSystem(TransformationSystem.KEY);
        IntColumn column = requireAttached(this.earned);
        int point = MINUTE_SECONDS * SmogSystem.FULL_DENSITY;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            Player owner = unit.findOwner();
            UnitType type = unit.findType();

            if (owner == null || type == null || !unit.isInGame() || !unit.isComplete() || this.getRate(type) <= 0 ||
                transformations.isTransforming(unit)) {
                continue;
            }

            int total = column.get(unit.getIndex()) + this.getEarnings(unit);

            column.set(unit.getIndex(), total % point);
            economy.setAmount(owner, this.condensate, economy.getAmount(owner, this.condensate) + total / point);
        }
    }
}
