package org.fogofwarlabs.sc4j.smogfront.mode;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.definition.PlayerProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.TransformationStartingEvent;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.fogofwarlabs.sc4j.smogfront.content.WorkProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Rules where and when a unit swaps its module. A module is a mode: a unit swaps its module by the transformation into the unit type that
 * carries the other module, which a mode order of the kind {@link ModeKind#MODULE} starts.
 * <p>
 * A module swap starts only once the owner of the unit has researched the tech the unit type names ({@link SmogfrontUnitProperties#REQUIRED_TECH})
 * and while a swap station of its owner for the module is near: a complete unit whose type is one ({@link WorkProperties#SWAP_STATION}) and lists
 * the module or no module ({@link WorkProperties#SWAP_MODULES}), with at most {@value #RANGE} world units between the edges of the two.
 * <p>
 * Determinism contract: the system draws no random value, visits units in pool order and allocates nothing.
 */
public final class ModuleSwaps implements GameSystem {
    /**
     * The key of the module swaps of a game.
     */
    public static final @NotNull SystemKey<ModuleSwaps> KEY = SystemKey.of("smogfront.module-swaps", ModuleSwaps.class);

    /**
     * The largest distance in world units between the edges of a unit and of the swap station it swaps its module at.
     */
    public static final int RANGE = 128;

    /**
     * The refusal of a module swap without a swap station near the unit.
     */
    public static final @NotNull ActionVerdict NO_STATION = ActionVerdict.ofSiteRefusal("smogfront:no-swap-station");
    /**
     * The refusal of a module swap to a module whose tech the owner of the unit has not researched.
     */
    public static final @NotNull ActionVerdict NOT_RESEARCHED = ActionVerdict.ofSiteRefusal("smogfront:module-not-researched");

    /**
     * Checks whether units of a game swap to a unit type at a unit type: it is a swap station ({@link WorkProperties#SWAP_STATION}) whose
     * list of modules ({@link WorkProperties#SWAP_MODULES}) is empty or names the type.
     *
     * @param game    the game
     * @param station the unit type of the station
     * @param target  the unit type units swap to
     * @return {@code true} if units swap to the type at the station, {@code false} otherwise
     */
    public static boolean isStationFor(@NotNull Game game, @NotNull UnitType station, @NotNull UnitType target) {
        List<UnitType> modules = game.getContentDefinition().getDefinition(station).get(WorkProperties.SWAP_MODULES);

        if (!game.getContent().getTable(UnitType.KIND).get(WorkProperties.SWAP_STATION, station)) {
            return false;
        }

        return modules == null || modules.isEmpty() || modules.contains(target);
    }

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The module swaps are not attached.");
        }

        return value;
    }


    private @Nullable Game game;

    private @Nullable TypeTable<UnitType> unitTable;

    /**
     * Creates a {@link ModuleSwaps} instance.
     */
    public ModuleSwaps() {
        this.game = null;

        this.unitTable = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Refuses the module swaps without tech or without station ({@link TransformationStartingEvent}).
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.game = game;

        this.unitTable = game.getContent().getTable(UnitType.KIND);

        game.getEvents().addListener(TransformationStartingEvent.TYPE, this::onTransformationStarting);
    }


    /**
     * Finds the swap station a unit swaps its module at: the nearest complete unit of its owner whose type is a swap station, with at most
     * {@value #RANGE} world units between the edges of the two.
     *
     * @param unit the unit
     * @return the swap station, the first in pool order among equally near ones, or {@code null} if none is near
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findStation(@NotNull Unit unit) {
        return this.findStation(unit, null);
    }

    /**
     * Finds the swap station a unit swaps its module at for a unit type: the nearest complete unit of its owner whose type is a swap station
     * for the type ({@link #isStationFor}), with at most {@value #RANGE} world units between the edges of the two.
     *
     * @param unit   the unit
     * @param target the unit type the unit swaps to, or {@code null} for any
     * @return the swap station, the first in pool order among equally near ones, or {@code null} if none is near
     * @throws IllegalStateException if the system is not attached
     */
    public @Nullable Unit findStation(@NotNull Unit unit, @Nullable UnitType target) {
        Game attachedGame = requireAttached(this.game);
        TypeTable<UnitType> table = requireAttached(this.unitTable);
        UnitBounds bounds = attachedGame.getUnitBounds();
        EntityPool<Unit> pool = attachedGame.getPool(Unit.KIND);
        Unit nearest = null;
        int nearestGap = RANGE + 1;

        for (Unit other = pool.findFirstUsed(); other != null; other = pool.findNextUsed(other)) {
            UnitType type = other.findType();

            if (other == unit || type == null || other.findOwner() != unit.findOwner() || !other.isInWorld() || !other.isComplete() ||
                !table.get(WorkProperties.SWAP_STATION, type) || target != null && !isStationFor(attachedGame, type, target)) {
                continue;
            }

            int gap = bounds.getGap(unit, other);

            if (gap < nearestGap) {
                nearest    = other;
                nearestGap = gap;
            }
        }

        return nearest;
    }

    /**
     * Checks whether the owner of a unit has researched the tech of a unit type the unit swaps to
     * ({@link SmogfrontUnitProperties#REQUIRED_TECH}).
     *
     * @param unit   the unit
     * @param target the unit type the unit swaps to
     * @return {@code true} if the tech is researched and for a unit type without tech, {@code false} otherwise and for a unit without owner
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isResearched(@NotNull Unit unit, @NotNull UnitType target) {
        TechType tech = requireAttached(this.unitTable).get(SmogfrontUnitProperties.REQUIRED_TECH, target);
        Player owner = unit.findOwner();

        if (tech == null || owner == null) {
            return tech == null;
        }

        return requireAttached(this.game).getContent().getPlayerTable(TechType.KIND).get(PlayerProperties.TECH_RESEARCHED, owner, tech);
    }

    /**
     * Refuses a module swap of a unit whose owner has not researched the tech of the module ({@link #NOT_RESEARCHED}) or that has no swap
     * station near it ({@link #NO_STATION}).
     */
    private void onTransformationStarting(@NotNull TransformationStartingEvent event) {
        Game attachedGame = requireAttached(this.game);
        Unit unit = event.getUnit();
        UnitType target = event.getTransformation().getTarget();

        if (ModeUtils.getKind(attachedGame, event.getTransformation()) != ModeKind.MODULE) {
            return;
        }

        if (!this.isResearched(unit, target)) {
            event.setRefusal(NOT_RESEARCHED);
        } else if (this.findStation(unit, target) == null) {
            event.setRefusal(NO_STATION);
        }
    }
}
