package org.fogofwarlabs.sc4j.smogfront.work;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityRefColumn;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.ConstructionAdvancingEvent;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Speeds the construction of a building up by the workers that build it together. The builders of a building under construction are the
 * worker that placed it, while it stays on its build order, and the workers that help at it ({@link #join}) on the help order.
 * <p>
 * When the construction of a building advances ({@link ConstructionAdvancingEvent}), it gets half a tick more for every builder after the
 * first, for up to {@value #MAXIMUM_BUILDERS} builders: a whole tick whenever two halves have come together.
 * <p>
 * The system keeps the building each worker helps at and the half ticks of each building in columns of the unit pool.
 * <p>
 * Determinism contract: the system draws no random value and allocates nothing.
 */
public final class BuildCrews implements GameSystem {
    /**
     * The key of the build crews of a game.
     */
    public static final @NotNull SystemKey<BuildCrews> KEY = SystemKey.of("smogfront.build-crews", BuildCrews.class);

    /**
     * The most builders that speed one construction up.
     */
    public static final int MAXIMUM_BUILDERS = 4;

    private static final @NotNull ColumnKey<EntityRefColumn<Unit>> SITE = EntityRefColumn.key("smogfront.crew.site", Unit.KIND,
                                                                                              ColumnReset.ON_ALLOCATE);
    private static final @NotNull ColumnKey<IntColumn> HALF_TICKS = ColumnKey.ofInt("smogfront.crew.half-ticks", 0, ColumnReset.ON_ALLOCATE);

    private static final int WHOLE = 2;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The build crews are not attached.");
        }

        return value;
    }


    private final @NotNull OrderType buildOrder;
    private final @NotNull OrderType helpOrder;

    private @Nullable Game game;

    private @Nullable EntityRefColumn<Unit> sites;
    private @Nullable IntColumn halfTicks;

    /**
     * Creates a {@link BuildCrews} instance.
     *
     * @param buildOrder the order of a worker that places a building and builds it
     * @param helpOrder  the order of a worker that helps at a building
     */
    public BuildCrews(@NotNull OrderType buildOrder, @NotNull OrderType helpOrder) {
        this.buildOrder = buildOrder;
        this.helpOrder  = helpOrder;

        this.game = null;

        this.sites     = null;
        this.halfTicks = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the building each worker helps at and the half ticks of each building.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, SITE);
        registrar.addColumn(Unit.KIND, HALF_TICKS);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        this.game = game;

        this.sites     = pool.getColumn(SITE);
        this.halfTicks = pool.getColumn(HALF_TICKS);

        game.getEvents().addListener(ConstructionAdvancingEvent.TYPE, this::onConstructionAdvancing);
    }


    /**
     * Makes a worker a builder of a building for as long as it stays on the help order and the building is under construction.
     *
     * @param worker the worker
     * @param site   the building
     * @throws IllegalStateException if the system is not attached
     */
    public void join(@NotNull Unit worker, @NotNull Unit site) {
        requireAttached(this.sites).set(worker.getIndex(), site);
    }

    /**
     * Ends the help of a worker at its building.
     *
     * @param worker the worker
     * @throws IllegalStateException if the system is not attached
     */
    public void leave(@NotNull Unit worker) {
        requireAttached(this.sites).set(worker.getIndex(), null);
    }

    /**
     * Finds the building a worker helps at while it is on the help order.
     *
     * @param worker the worker
     * @return the building, or {@code null} for a worker that helps at none
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findSite(@NotNull Unit worker) {
        OrderType order = worker.isInGame() ? requireAttached(this.game).getSystem(OrderSystem.KEY).findOrderType(worker) : null;

        return order == this.helpOrder ? requireAttached(this.sites).get(worker.getIndex()) : null;
    }

    /**
     * Returns the speed of the construction of a building with a number of builders.
     *
     * @param builders the number of builders
     * @return the half ticks per tick: two, and one more for each builder after the first, for up to {@value #MAXIMUM_BUILDERS} builders
     */
    public int getHalfTicks(int builders) {
        return WHOLE + Math.max(0, Math.min(builders, MAXIMUM_BUILDERS) - 1);
    }

    /**
     * Counts the builders of a building under construction.
     *
     * @param site the building
     * @return the number of workers on their build order at the building and of workers that help at it
     * @throws IllegalStateException if the system is not attached
     */
    public int countBuilders(@NotNull Unit site) {
        Game attachedGame = requireAttached(this.game);
        ConstructionSystem construction = attachedGame.getSystem(ConstructionSystem.KEY);
        OrderSystem orders = attachedGame.getSystem(OrderSystem.KEY);
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);

        int count = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            boolean builds = unit.isInGame() && orders.findOrderType(unit) == this.buildOrder && construction.findConstructedBuilding(unit) == site;

            if (builds || this.findSite(unit) == site) {
                count++;
            }
        }

        return count;
    }

    /**
     * Adds the half ticks of the builders after the first to those of a building, and the whole ticks they give to its construction.
     */
    private void onConstructionAdvancing(@NotNull ConstructionAdvancingEvent event) {
        IntColumn halves = requireAttached(this.halfTicks);
        Unit site = event.getBuilding();
        int gathered = halves.get(site.getIndex()) + this.getHalfTicks(this.countBuilders(site)) - WHOLE;

        event.setAmount(event.getAmount() + gathered / WHOLE);
        halves.set(site.getIndex(), gathered % WHOLE);
    }
}
