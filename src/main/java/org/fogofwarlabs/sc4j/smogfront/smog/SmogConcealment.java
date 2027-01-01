package org.fogofwarlabs.sc4j.smogfront.smog;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.combat.WeaponFiredEvent;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerRelations;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.player.PlayerSet;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.engine.visibility.UnitConcealingEvent;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.air.AirProperties;
import org.fogofwarlabs.sc4j.smogfront.caligo.CaligoProperties;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Conceals the units that stand in smog from the players that do not see them there: the answer of Smogfront games to
 * {@link UnitConcealingEvent}.
 * <p>
 * A unit of a faction that is placed on a cell in smog ({@link SmogSystem#isSmog}) and is neither an air unit
 * ({@link AirProperties#isAirborne}) nor a structure ({@link UnitTag#STRUCTURE}) is concealed. The players that detect it there are: the vision
 * recipients of the owner of each other unit whose bounds lie within {@value #PROXIMITY_RANGE} world units of the unit's bounds, unless the
 * unit's type shrouds it in smog ({@link CaligoProperties#SMOG_SHROUD}); those of the owner of each unit standing in or flying over the same
 * cloud ({@link SmogSystem#findCloud}) whose sight range in smog reaches the unit ({@link SmogSystem#getCloudSight}); those of the owner of
 * each complete unit of a type with its own detection range ({@link UnitProperties#DETECTION_RANGE}) that reaches the unit; and the players a
 * shot of the unit revealed it to. A unit that fires a shot is revealed for {@value #ATTACK_REVEAL_TICKS} ticks to the vision recipients of
 * the owner of the target, or to every enemy of its owner if the target has no enemy owner, and stays revealed as long to the players it is
 * revealed to already. A unit something else conceals keeps that answer.
 * <p>
 * The last tick each unit is revealed to each player is a unit column, part of the pool's hash and snapshot.
 * <p>
 * Determinism contract: the answer joins the players that see a unit as a set, with integer arithmetic only; the system draws no random value.
 */
public final class SmogConcealment implements GameSystem {
    /**
     * The key of the concealment of a game.
     */
    public static final @NotNull SystemKey<SmogConcealment> KEY = SystemKey.of("smogfront.smog-concealment", SmogConcealment.class);

    /**
     * The largest gap between the bounds of two units within which the owner of each sees the other in smog, in world units.
     */
    public static final int PROXIMITY_RANGE = 32;
    /**
     * The number of ticks a unit stays revealed to the side of its target after a shot.
     */
    public static final int ATTACK_REVEAL_TICKS = 40;

    private static final int NEVER = -1000000;
    private static final int NO_CLOUD = 0;

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The smog concealment is not attached.");
        }

        return value;
    }

    /**
     * Finds the largest distance from which a unit type of a game sees a unit in smog: the largest range of sight with the largest bonus of
     * the cleaners, or the largest range of detection.
     */
    private static int findLargestReach(@NotNull Game game, @NotNull TypeTable<UnitType> table) {
        int sight = 0;
        int bonus = 0;
        int reach = PROXIMITY_RANGE;

        for (UnitType type : game.getContentDefinition().getTypes(UnitType.KIND).getTypes()) {
            sight = Math.max(sight, table.get(UnitProperties.SIGHT_RANGE, type));
            bonus = Math.max(bonus, table.get(DeviceProperties.SIGHT_BONUS, type));
            reach = Math.max(reach, table.get(UnitProperties.DETECTION_RANGE, type));
        }

        return Math.max(reach, sight + bonus);
    }


    private final @NotNull ColumnKey<IntColumn> revealedUntilKey;

    private @Nullable Game game;
    private @Nullable TypeTable<UnitType> unitTable;
    private @Nullable SmogSystem smog;
    private @Nullable VisibilitySystem visibility;
    private @Nullable SpatialIndex spatialIndex;
    private int searchDistance;

    private @Nullable IntColumn revealedUntil;

    private final @NotNull UnitFilter observerFilter;
    private final @NotNull UnitList observers;
    private @Nullable Player searchedOwner;

    /**
     * Creates a {@link SmogConcealment} instance.
     *
     * @param playerCount the number of players of the game
     */
    public SmogConcealment(int playerCount) {
        this.revealedUntilKey = ColumnKey.ofInts("smogfront.smog.revealed-until", playerCount, NEVER, ColumnReset.ON_ALLOCATE);

        this.game           = null;
        this.unitTable      = null;
        this.smog           = null;
        this.visibility     = null;
        this.spatialIndex   = null;
        this.searchDistance = 0;

        this.revealedUntil = null;

        this.observerFilter = this::isObserver;
        this.observers      = new UnitList(1);
        this.searchedOwner  = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the last tick each unit is revealed to each player.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        registrar.addColumn(Unit.KIND, this.revealedUntilKey);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Listens to {@link UnitConcealingEvent} and {@link WeaponFiredEvent}, and finds the largest distance from which a unit type sees a unit in
     * smog.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);

        this.game           = game;
        this.unitTable      = table;
        this.smog           = game.getSystem(SmogSystem.KEY);
        this.visibility     = game.getSystem(VisibilitySystem.KEY);
        this.spatialIndex   = game.getSystem(SpatialIndex.KEY);
        this.searchDistance = findLargestReach(game, table);

        this.revealedUntil = pool.getColumn(this.revealedUntilKey);

        game.getEvents().addListener(UnitConcealingEvent.TYPE, this::onUnitConcealing);
        game.getEvents().addListener(WeaponFiredEvent.TYPE, this::onWeaponFired);
    }


    /**
     * Conceals a unit in smog and names the players that see it there.
     */
    private void onUnitConcealing(@NotNull UnitConcealingEvent event) {
        Unit unit = event.getUnit();

        if (!event.isConcealed() && this.isInSmog(unit)) {
            event.setConcealed(true);
            event.setDetectingPlayers(this.findSeers(unit, event.getDetectingPlayers()));
        }
    }

    /**
     * Reveals a unit that fired to the side of its target.
     */
    private void onWeaponFired(@NotNull WeaponFiredEvent event) {
        Game attachedGame = requireAttached(this.game);
        PlayerRelations relations = attachedGame.getRelations();
        IntColumn until = requireAttached(this.revealedUntil);

        Unit unit = event.getAttackerUnit();
        Player owner = unit.findOwner();
        Player targetOwner = event.getTargetUnit().findOwner();
        int index = unit.getIndex();
        int tick = attachedGame.getTick();

        if (owner == null) {
            return;
        }

        PlayerSet players = targetOwner != null && relations.isEnemy(owner, targetOwner) ? relations.getVisionRecipients(targetOwner)
                                                                                         : relations.getEnemies(owner);

        for (Player player : attachedGame.getPlayers()) {
            if (players.contains(player) || tick <= until.get(index, player.getIndex())) {
                until.set(index, player.getIndex(), tick + ATTACK_REVEAL_TICKS);
            }
        }
    }

    /**
     * Checks whether the smog conceals a unit: a placed ground unit of a faction and an owner that is no structure, on a cell in smog.
     */
    private boolean isInSmog(@NotNull Unit unit) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitType type = unit.findType();

        return type != null && unit.findOwner() != null && requireAttached(this.game).getUnitBounds().isPlaced(unit) &&
               table.get(UnitProperties.FACTION, type) != null && !AirProperties.isAirborne(table, type) &&
               !table.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE) &&
               requireAttached(this.smog).isSmog(unit.getPositionX(), unit.getPositionY());
    }

    /**
     * Finds the players that see a unit in smog, besides its owner and the players its owner shares its vision with.
     */
    private @NotNull PlayerSet findSeers(@NotNull Unit unit, @NotNull PlayerSet noPlayers) {
        Game attachedGame = requireAttached(this.game);
        IntColumn until = requireAttached(this.revealedUntil);
        Player owner = unit.findOwner();
        int cloud = requireAttached(this.smog).findCloud(unit.getPositionX(), unit.getPositionY());
        int tick = attachedGame.getTick();
        PlayerSet seers = noPlayers;

        for (Player player : attachedGame.getPlayers()) {
            if (tick <= until.get(unit.getIndex(), player.getIndex())) {
                seers = seers.with(player);
            }
        }

        this.findObservers(attachedGame, unit, owner);

        for (int position = 0; position < this.observers.size(); position++) {
            Unit observer = this.observers.get(position);
            Player observerOwner = observer.findOwner();

            if (observerOwner != null && !seers.contains(observerOwner) && this.canSee(attachedGame, observer, unit, cloud)) {
                PlayerSet recipients = attachedGame.getRelations().getVisionRecipients(observerOwner);

                seers = seers.isEmpty() ? recipients : seers.union(recipients);
            }
        }

        return seers;
    }

    /**
     * Collects the placed units of other owners near enough to a unit to see it in smog.
     */
    private void findObservers(@NotNull Game game, @NotNull Unit unit, @Nullable Player owner) {
        UnitBounds bounds = game.getUnitBounds();

        this.observers.ensureCapacity(game.getPool(Unit.KIND).getCapacity());
        this.searchedOwner = owner;

        requireAttached(this.spatialIndex).findInRectangle(bounds.getLeft(unit) - this.searchDistance, bounds.getTop(unit) - this.searchDistance,
                                                           bounds.getRight(unit) + this.searchDistance, bounds.getBottom(unit) + this.searchDistance,
                                                           this.observerFilter, this.observers);

        this.searchedOwner = null;
    }

    /**
     * Checks whether an observer sees a unit in smog: it stands close to a unit whose type does not shroud it, stands in or flies over the same
     * cloud with the unit in its sight range in smog, or has the unit in its detection range. A unit without sight and detection sees none.
     */
    private boolean canSee(@NotNull Game game, @NotNull Unit observer, @NotNull Unit unit, int cloud) {
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        SmogSystem field = requireAttached(this.smog);
        UnitType observerType = observer.findType();
        UnitType type = unit.findType();
        int x = observer.getPositionX();
        int y = observer.getPositionY();

        if (observerType == null || type == null) {
            return false;
        }

        int sight = requireAttached(this.visibility).getSightRange(observer);
        int detection = observer.isComplete() ? table.get(UnitProperties.DETECTION_RANGE, observerType) : 0;

        if (sight <= 0 && detection <= 0) {
            return false;
        }

        return !table.get(CaligoProperties.SMOG_SHROUD, type) && game.getUnitBounds().getGap(observer, unit) <= PROXIMITY_RANGE ||
               cloud != NO_CLOUD && field.findCloud(x, y) == cloud && this.isWithin(unit, x, y, field.getCloudSight(observerType, sight)) ||
               detection > 0 && this.isWithin(unit, x, y, detection);
    }

    private boolean isWithin(@NotNull Unit unit, int x, int y, int distance) {
        return IntegerMathUtils.isWithinDistance(x, y, unit.getPositionX(), unit.getPositionY(), distance);
    }

    /**
     * Checks whether a unit can see a unit of the searched owner in smog: it has another owner and is placed.
     */
    private boolean isObserver(@NotNull Unit unit) {
        Player owner = unit.findOwner();

        return owner != null && owner != this.searchedOwner && requireAttached(this.game).getUnitBounds().isPlaced(unit);
    }
}
