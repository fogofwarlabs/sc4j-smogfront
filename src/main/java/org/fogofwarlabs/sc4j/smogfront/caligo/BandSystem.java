package org.fogofwarlabs.sc4j.smogfront.caligo;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionRequest;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityRefColumn;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.QueueEntry;
import org.fogofwarlabs.sc4j.engine.production.UnitProducedEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the bands of the camps of a game. A camp is a unit whose type has a band ({@link CaligoProperties#BAND}): the unit type of its
 * members and their number ({@link CaligoProperties#BAND_SIZE}).
 * <ul>
 *     <li>A unit a camp trains joins the band of that camp.</li>
 *     <li>A complete unit of a band's unit type that belongs to no band, such as a unit the game starts with or a member whose camp was
 *     lost, joins the band of the first complete camp of its owner, in pool order, that has room for it.</li>
 *     <li>A complete camp that trains nothing and has fewer members than its band size trains one more, as long as its owner pays for
 *     it and has the supply for it under the supply limit: a camp takes no supply itself, its members and the member it trains take
 *     theirs.</li>
 *     <li>A lost camp trains no more and its living members keep on without band, until another camp takes them in.</li>
 * </ul>
 * The members of a camp get the bonuses of the camp's current type ({@link BandModifier}).
 * <p>
 * The camp of each member is kept in a column of the unit pool.
 * <p>
 * Determinism contract: the phase runs every {@value #REFILL_INTERVAL} ticks and visits the units in pool order; the system draws no
 * random value.
 */
public final class BandSystem implements GameSystem, TickPhase {
    /**
     * The key of the band system of a game.
     */
    public static final @NotNull SystemKey<BandSystem> KEY = SystemKey.of("smogfront.bands", BandSystem.class);

    /**
     * The ticks between two passes that take units into bands and let camps train.
     */
    public static final int REFILL_INTERVAL = 10;

    private static final @NotNull ColumnKey<EntityRefColumn<Unit>> CAMP = EntityRefColumn.key("smogfront.band.camp", Unit.KIND,
                                                                                              ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The band system is not attached.");
        }

        return value;
    }


    private @Nullable Game game;

    private @Nullable TypeTable<UnitType> unitTable;
    private boolean @Nullable [] memberTypes;

    private @Nullable EntityRefColumn<Unit> camps;

    /**
     * Creates a {@link BandSystem} instance. It keeps no state until it is attached.
     */
    public BandSystem() {
        this.game = null;

        this.unitTable   = null;
        this.memberTypes = null;

        this.camps = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the camp of each member.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, CAMP);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Notes the unit types that are the band of a camp type.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        boolean[] members = new boolean[table.getTypeCount()];

        for (UnitType type : game.getContent().getDefinition().getTypes(UnitType.KIND).getTypes()) {
            UnitType band = table.get(CaligoProperties.BAND, type);

            if (band != null) {
                members[table.indexOf(band)] = true;
            }
        }

        this.game = game;

        this.unitTable   = table;
        this.memberTypes = members;

        this.camps = game.getPool(Unit.KIND).getColumn(CAMP);

        game.getEvents().addListener(UnitProducedEvent.TYPE, this::onUnitProduced);
    }


    /**
     * Returns the unit type of the members of a camp.
     *
     * @param camp the camp
     * @return the unit type, or {@code null} for a unit that is no camp
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable UnitType findBand(@NotNull Unit camp) {
        UnitType type = camp.findType();

        return type != null ? requireAttached(this.unitTable).get(CaligoProperties.BAND, type) : null;
    }

    /**
     * Returns the number of members a camp keeps.
     *
     * @param camp the camp
     * @return the band size of the camp's type, {@code 0} for a unit that is no camp
     * @throws IllegalStateException if the system is not attached
     */
    public int getBandSize(@NotNull Unit camp) {
        UnitType type = camp.findType();

        return type != null ? requireAttached(this.unitTable).get(CaligoProperties.BAND_SIZE, type) : 0;
    }

    /**
     * Returns the level of a camp.
     *
     * @param camp the camp
     * @return the camp level of the camp's type, {@code 0} for a unit that is no camp
     * @throws IllegalStateException if the system is not attached
     */
    public int getLevel(@NotNull Unit camp) {
        UnitType type = camp.findType();

        return type != null ? requireAttached(this.unitTable).get(CaligoProperties.CAMP_LEVEL, type) : 0;
    }

    /**
     * Returns the camp a unit belongs to.
     *
     * @param unit the unit
     * @return the camp, or {@code null} for a unit without a camp of its owner in the game
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findCamp(@NotNull Unit unit) {
        Unit camp = requireAttached(this.camps).get(unit.getIndex());

        return camp != null && camp.isInGame() && camp.findOwner() == unit.findOwner() ? camp : null;
    }

    /**
     * Counts the members of a camp: the units in the game whose camp it is.
     *
     * @param camp the camp
     * @return the number of members
     * @throws IllegalStateException if the system is not attached
     */
    public int countMembers(@NotNull Unit camp) {
        EntityPool<Unit> pool = requireAttached(this.game).getPool(Unit.KIND);
        EntityRefColumn<Unit> column = requireAttached(this.camps);
        int count = 0;

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.isInGame() && column.get(unit.getIndex()) == camp) {
                count++;
            }
        }

        return count;
    }

    /**
     * Counts the members a camp is training: the entries of its production queue of its band's unit type.
     *
     * @param camp the camp
     * @return the number of queued members
     * @throws IllegalStateException if the system is not attached
     */
    public int countQueued(@NotNull Unit camp) {
        ProductionSystem production = requireAttached(this.game).getSystem(ProductionSystem.KEY);
        UnitType band = this.findBand(camp);
        int count = 0;

        for (QueueEntry entry : production.getQueueEntries(camp)) {
            if (entry.getType() == band) {
                count++;
            }
        }

        return count;
    }

    /**
     * Checks whether a camp has room for one more member: its members and the members it is training are fewer than its band size.
     *
     * @param camp the camp
     * @return {@code true} if the camp may take in or train one more member, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean hasRoom(@NotNull Unit camp) {
        return this.countMembers(camp) + this.countQueued(camp) < this.getBandSize(camp);
    }

    /**
     * Lets a unit join the band of a camp, as the member of the band's unit type that the camp trained. A unit that had all its hit points
     * keeps all of them after the bonuses of the camp.
     *
     * @param unit the unit
     * @param camp the camp
     * @throws IllegalStateException if the system is not attached
     */
    public void join(@NotNull Unit unit, @NotNull Unit camp) {
        CombatSystem combat = requireAttached(this.game).getSystem(CombatSystem.KEY);
        boolean whole = combat.getHitPoints(unit) >= combat.getMaximumHitPoints(unit);

        requireAttached(this.camps).set(unit.getIndex(), camp);

        if (whole) {
            combat.setHitPoints(unit, combat.getMaximumHitPoints(unit));
        }
    }


    /**
     * Runs this phase of the current tick.
     * <p>
     * Every {@value #REFILL_INTERVAL} ticks, takes the units without band into the bands of camps with room, with no more hit points than
     * their type gives without camp, then lets every complete camp that trains nothing and has room train one member of its band while
     * its owner has the supply for it.
     *
     * @param game the game
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public void run(@NotNull Game game) {
        if (game.getTick() % REFILL_INTERVAL != 0) {
            return;
        }

        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        CombatSystem combat = game.getSystem(CombatSystem.KEY);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (this.isOrphan(unit)) {
                combat.setHitPoints(unit, Math.min(combat.getHitPoints(unit), combat.getMaximumHitPoints(unit)));

                this.adopt(pool, unit);
            }
        }

        ProductionSystem production = game.getSystem(ProductionSystem.KEY);
        EconomySystem economy = game.getSystem(EconomySystem.KEY);

        for (Unit camp = pool.findFirstUsed(); camp != null; camp = pool.findNextUsed(camp)) {
            UnitType band = this.findBand(camp);
            Player owner = camp.findOwner();

            if (band != null && owner != null && camp.isInGame() && camp.isComplete() && production.getQueueLength(camp) == 0 &&
                this.countMembers(camp) < this.getBandSize(camp) && economy.hasCapacityFor(owner, band)) {
                production.enqueue(ActionRequest.of(owner), camp, band, OrderTarget.NONE);
            }
        }
    }

    /**
     * Lets a unit a camp made join the camp's band if it is of the band's unit type.
     */
    private void onUnitProduced(@NotNull UnitProducedEvent event) {
        Unit camp = event.getProducer();
        Unit unit = event.getUnit();

        if (unit.findType() != null && this.findBand(camp) == unit.findType()) {
            this.join(unit, camp);
        }
    }

    /**
     * Checks whether a unit is a complete unit of a player whose type is the band of a camp type and that belongs to no camp.
     */
    private boolean isOrphan(@NotNull Unit unit) {
        UnitType type = unit.findType();
        TypeTable<UnitType> table = requireAttached(this.unitTable);

        return type != null && unit.findOwner() != null && unit.isInGame() && unit.isComplete() &&
               requireAttached(this.memberTypes)[table.indexOf(type)] && this.findCamp(unit) == null;
    }

    /**
     * Lets a unit without band join the band of the first complete camp of its owner, in pool order, whose band is the unit's type and that
     * has room.
     */
    private void adopt(@NotNull EntityPool<Unit> pool, @NotNull Unit unit) {
        for (Unit camp = pool.findFirstUsed(); camp != null; camp = pool.findNextUsed(camp)) {
            if (camp.findOwner() == unit.findOwner() && camp.isInGame() && camp.isComplete() && this.findBand(camp) == unit.findType() &&
                this.hasRoom(camp)) {
                this.join(unit, camp);

                return;
            }
        }
    }
}
