package org.fogofwarlabs.sc4j.smogfront.transport;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitRemovedEvent;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.smogfront.content.WorkProperties;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Lets units carry wrecks: a unit whose type lifts wrecks ({@link TransportProperties#LIFTS_WRECKS}) takes up a wreck ({@link #lift}), which
 * leaves the game, and keeps its type and alloy; at a drop-off of its owner ({@link UnitTag#RESOURCE_DEPOT}) it hands the alloy in
 * ({@link #deliver}), counted by the wreck bonus of the drop-off ({@link WorkProperties#WRECK_BONUS}) like the alloy a worker brings from a
 * wreck. A unit that leaves the game loses its wreck.
 * <p>
 * The type and the alloy of the lifted wreck are kept in a column of the unit pool.
 * <p>
 * Determinism contract: the system draws no random value and allocates nothing after it is attached.
 */
public final class WreckLiftSystem implements GameSystem {
    /**
     * The key of the wreck lift system of a game.
     */
    public static final @NotNull SystemKey<WreckLiftSystem> KEY = SystemKey.of("smogfront.wreck-lift", WreckLiftSystem.class);

    /**
     * The largest distance in world units at which a unit finds a drop-off.
     */
    public static final int DEPOT_SEARCH_DISTANCE = 8192;

    /**
     * The removal cause of a wreck a unit lifts.
     */
    public static final @NotNull RemovalCause LIFTED = new RemovalCause("lifted", false);

    private static final int PERCENT = 100;

    private static final int LIFTED_TYPE = 0;
    private static final int LIFTED_AMOUNT = 1;
    private static final int LIFTED_FIELDS = 2;

    private static final @NotNull ColumnKey<IntColumn> LIFTED_WRECK = ColumnKey.ofInts("smogfront.transport.lifted", LIFTED_FIELDS,
                                                                                       TypeRegistry.NO_INDEX, ColumnReset.ON_ALLOCATE);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The wreck lift system is not attached.");
        }

        return value;
    }


    private final @NotNull ResourceKind alloy;
    private final @NotNull OrderType liftOrder;

    private final @NotNull UnitFilter depotFilter;

    private @Nullable Game game;
    private @Nullable TypeTable<UnitType> unitTable;
    private @Nullable TypeRegistry<UnitType> unitTypes;

    private @Nullable IntColumn liftedWrecks;

    private @Nullable Unit searchingUnit;
    private boolean searchingBonus;

    /**
     * Creates a {@link WreckLiftSystem} instance. It keeps no wreck until it is attached.
     *
     * @param alloy     the resource kind the wrecks hold
     * @param liftOrder the order that lifts a wreck and brings it to a drop-off
     */
    public WreckLiftSystem(@NotNull ResourceKind alloy, @NotNull OrderType liftOrder) {
        this.alloy     = alloy;
        this.liftOrder = liftOrder;

        this.depotFilter = this::acceptsDepot;

        this.game      = null;
        this.unitTable = null;
        this.unitTypes = null;

        this.liftedWrecks = null;

        this.searchingUnit  = null;
        this.searchingBonus = false;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the lifted wreck of each unit.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, LIFTED_WRECK);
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
        this.unitTypes = game.getContentDefinition().getTypes(UnitType.KIND);

        this.liftedWrecks = game.getPool(Unit.KIND).getColumn(LIFTED_WRECK);

        game.getEvents().addListener(UnitRemovedEvent.TYPE, event -> this.clear(event.getUnit()));
    }


    /**
     * @return the order that lifts a wreck and brings it to a drop-off
     */
    public @NotNull OrderType getLiftOrder() {
        return this.liftOrder;
    }

    /**
     * Checks whether the units of a type lift wrecks.
     *
     * @param type the unit type
     * @return {@code true} if the type lifts wrecks, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean canLift(@NotNull UnitType type) {
        return requireAttached(this.unitTable).get(TransportProperties.LIFTS_WRECKS, type);
    }

    /**
     * Returns the alloy of the wreck a transport lifted.
     *
     * @param transport the transport
     * @return the alloy, {@code 0} for a transport without wreck
     * @throws IllegalStateException if the system is not attached
     */
    public int getLiftedAmount(@NotNull Unit transport) {
        return this.findLiftedType(transport) != null ? requireAttached(this.liftedWrecks).get(transport.getIndex(), LIFTED_AMOUNT) : 0;
    }

    /**
     * Finds the unit type of the wreck a transport lifted.
     *
     * @param transport the transport
     * @return the wreck type, or {@code null} for a transport without wreck
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable UnitType findLiftedType(@NotNull Unit transport) {
        return requireAttached(this.unitTypes).resolve(requireAttached(this.liftedWrecks).get(transport.getIndex(), LIFTED_TYPE));
    }

    /**
     * Checks whether a transport may lift a wreck. A unit that lifts no wrecks is refused with {@link ActionVerdict#UNSUPPORTED}, a transport
     * that holds a wreck with {@link ActionVerdict#BUSY} and a unit that is no wreck with {@link ActionVerdict#INVALID_TARGET}.
     *
     * @param transport the transport
     * @param wreck     the wreck
     * @return {@link ActionVerdict#ALLOWED} if the transport may lift the wreck, else why not
     * @throws IllegalStateException if the system is not attached
     */
    public @NotNull ActionVerdict checkLift(@NotNull Unit transport, @NotNull Unit wreck) {
        Game attachedGame = requireAttached(this.game);
        UnitType type = transport.findType();

        if (type == null || !this.canLift(type) || !transport.isComplete()) {
            return ActionVerdict.UNSUPPORTED;
        }

        if (this.findLiftedType(transport) != null) {
            return ActionVerdict.BUSY;
        }

        if (!wreck.isInGame() || !attachedGame.getSystem(WreckSystem.KEY).isWreck(wreck) ||
            attachedGame.getSystem(HarvestSystem.KEY).getResourceAmount(wreck) <= 0) {
            return ActionVerdict.INVALID_TARGET;
        }

        return ActionVerdict.ALLOWED;
    }

    /**
     * Lifts a wreck into a transport if it may ({@link #checkLift}): the transport keeps the alloy left in the wreck and its type, and the
     * wreck leaves the game ({@link #LIFTED}).
     *
     * @param transport the transport
     * @param wreck     the wreck
     * @return {@code true} if the transport holds the wreck, {@code false} if it may not lift it
     * @throws IllegalStateException if the system is not attached
     */
    public boolean lift(@NotNull Unit transport, @NotNull Unit wreck) {
        UnitType type = wreck.findType();

        if (type == null || !this.checkLift(transport, wreck).isAllowed()) {
            return false;
        }

        Game attachedGame = requireAttached(this.game);
        IntColumn lifted = requireAttached(this.liftedWrecks);

        lifted.set(transport.getIndex(), LIFTED_TYPE, requireAttached(this.unitTypes).requireIndex(type));
        lifted.set(transport.getIndex(), LIFTED_AMOUNT, attachedGame.getSystem(HarvestSystem.KEY).getResourceAmount(wreck));
        attachedGame.getUnitLifecycle().remove(wreck, LIFTED);

        return true;
    }

    /**
     * Checks whether a unit is a drop-off a transport hands its wreck in at: a complete unit of the transport's owner with the tag of the
     * drop-offs.
     *
     * @param transport the transport
     * @param depot     the unit
     * @return {@code true} if the transport may hand its wreck in at the unit, {@code false} otherwise
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isDepot(@NotNull Unit transport, @NotNull Unit depot) {
        UnitType type = depot.findType();

        return type != null && depot.isInGame() && depot.isComplete() && depot.findOwner() == transport.findOwner() &&
               requireAttached(this.unitTable).has(UnitProperties.TAGS, type, UnitTag.RESOURCE_DEPOT);
    }

    /**
     * Finds the drop-off of a transport's owner a wreck is best brought to: the nearest one with a wreck bonus
     * ({@link WorkProperties#WRECK_BONUS}), else the nearest one.
     *
     * @param transport the transport
     * @return the drop-off within {@value #DEPOT_SEARCH_DISTANCE} world units, or {@code null} if the owner has none there
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findDepot(@NotNull Unit transport) {
        SpatialIndex index = requireAttached(this.game).getSystem(SpatialIndex.KEY);
        int x = transport.getPositionX();
        int y = transport.getPositionY();

        this.searchingUnit  = transport;
        this.searchingBonus = true;

        try {
            Unit bonusDepot = index.findNearest(x, y, DEPOT_SEARCH_DISTANCE, this.depotFilter);

            this.searchingBonus = false;

            return bonusDepot != null ? bonusDepot : index.findNearest(x, y, DEPOT_SEARCH_DISTANCE, this.depotFilter);
        } finally {
            this.searchingUnit  = null;
            this.searchingBonus = false;
        }
    }

    /**
     * Hands the alloy of the wreck of a transport in at a drop-off: the owner gets the alloy, counted by the wreck bonus of the drop-off's
     * type ({@link WorkProperties#WRECK_BONUS}) if it has one, and the transport holds no wreck any more.
     *
     * @param transport the transport
     * @param depot     the drop-off ({@link #isDepot})
     * @return the alloy the owner got, {@code 0} for a transport without wreck or a unit that is no drop-off of its owner
     * @throws IllegalStateException if the system is not attached
     */
    public int deliver(@NotNull Unit transport, @NotNull Unit depot) {
        UnitType depotType = depot.findType();
        Player owner = transport.findOwner();
        int amount = this.getLiftedAmount(transport);

        if (depotType == null || owner == null || amount <= 0 || !this.isDepot(transport, depot)) {
            return 0;
        }

        EconomySystem economy = requireAttached(this.game).getSystem(EconomySystem.KEY);
        int bonus = requireAttached(this.unitTable).get(WorkProperties.WRECK_BONUS, depotType);
        int delivered = bonus > 0 ? amount * bonus / PERCENT : amount;

        economy.setAmount(owner, this.alloy, economy.getAmount(owner, this.alloy) + delivered);
        this.clear(transport);

        return delivered;
    }

    /**
     * Takes the wreck of a unit away.
     */
    private void clear(@NotNull Unit unit) {
        requireAttached(this.liftedWrecks).set(unit.getIndex(), LIFTED_TYPE, TypeRegistry.NO_INDEX);
        requireAttached(this.liftedWrecks).set(unit.getIndex(), LIFTED_AMOUNT, 0);
    }

    /**
     * Checks whether a unit is a drop-off of the searching transport's owner, with a wreck bonus while the search asks for one.
     */
    private boolean acceptsDepot(@NotNull Unit unit) {
        Unit transport = this.searchingUnit;
        UnitType type = unit.findType();

        return transport != null && type != null && this.isDepot(transport, unit) &&
               (!this.searchingBonus || requireAttached(this.unitTable).get(WorkProperties.WRECK_BONUS, type) > 0);
    }
}
