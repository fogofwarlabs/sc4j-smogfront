package org.fogofwarlabs.sc4j.smogfront.cheat;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.game.tick.PhaseSchedule;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainChangeListener;
import org.fogofwarlabs.sc4j.engine.terrain.TerrainLayerKey;
import org.fogofwarlabs.sc4j.engine.visibility.StandardVisibilitySystem;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Shows the whole map to the players with the reveal cheat or a trigger that shows it ({@link CheatSystem#isRevealed}), over the engine default
 * visibility system ({@link StandardVisibilitySystem}), which does everything else: such a player sees and has explored every position and sees
 * every unit, also those the smog hides, or only the units that are not hidden if a trigger shows the map so ({@link MapReveal#DETECTED}). A
 * structure is seen as soon as a part of it is: a cell its bounds touch. What a unit detects, and so what it can attack, stays as the wrapped
 * system knows it.
 * <p>
 * Determinism contract: the system adds no random value and no allocation to the wrapped system.
 */
public final class RevealingVisibilitySystem implements VisibilitySystem, TickPhase, TerrainChangeListener {
    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The visibility system is not attached.");
        }

        return value;
    }


    private final @NotNull StandardVisibilitySystem visibility;

    private @Nullable CheatSystem cheats;

    /**
     * Creates a {@link RevealingVisibilitySystem} instance.
     *
     * @param visibility the visibility system that knows what the players see
     */
    public RevealingVisibilitySystem(@NotNull StandardVisibilitySystem visibility) {
        this.visibility = visibility;

        this.cheats = null;
    }

    /**
     * Declares the columns this system keeps per entity; the game creates them in its pools after the columns of the game definition, in system
     * registration order. Called once per game, after every system is created and before the pools exist.
     * <p>
     * Declares the columns of the wrapped system.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        this.visibility.declareColumns(registrar);
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Attaches the wrapped system.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.visibility.attach(game);

        this.cheats = game.getSystem(CheatSystem.KEY);
    }


    /**
     * Checks whether a player currently sees a point.
     * <p>
     * A player who is shown the map sees every position.
     *
     * @param player the player
     * @param x      the x coordinate
     * @param y      the y coordinate
     * @return {@code true} if the point is in the player's sight, {@code false} otherwise
     */
    @Override
    public boolean isVisible(@NotNull Player player, int x, int y) {
        return this.isGroundRevealed(player) || this.visibility.isVisible(player, x, y);
    }

    /**
     * Checks whether a player has ever seen a point.
     * <p>
     * A player who is shown the map has explored every position.
     *
     * @param player the player
     * @param x      the x coordinate
     * @param y      the y coordinate
     * @return {@code true} if the point is explored by the player, {@code false} otherwise
     */
    @Override
    public boolean isExplored(@NotNull Player player, int x, int y) {
        return this.isGroundRevealed(player) || this.visibility.isExplored(player, x, y);
    }

    /**
     * Checks whether a player sees a unit: any part of the ground it covers is in the player's sight and, if it is cloaked, the player detects it.
     * <p>
     * A unit covers the cell of its position and, while its bounds are placed ({@link UnitBounds#isPlaced}), every cell they overlap.
     * <p>
     * A player with the reveal cheat sees every unit, and a player who is shown the map without hidden units every detected one.
     *
     * @param player the player
     * @param unit   the unit
     * @return {@code true} if the player sees the unit, {@code false} otherwise
     */
    @Override
    public boolean isUnitVisible(@NotNull Player player, @NotNull Unit unit) {
        return this.isRevealed(player) || this.visibility.isUnitVisible(player, unit) ||
               this.isGroundRevealed(player) && unit.isInWorld() && this.visibility.isDetected(player, unit);
    }

    /**
     * Checks whether a player detects a unit that may be hidden from it, such as a cloaked unit.
     *
     * @param player the player
     * @param unit   the unit
     * @return {@code true} if the unit is not hidden from the player, {@code false} otherwise
     */
    @Override
    public boolean isDetected(@NotNull Player player, @NotNull Unit unit) {
        return this.visibility.isDetected(player, unit);
    }

    /**
     * Returns the current sight range of a unit, after its stat modifiers.
     *
     * @param unit the unit
     * @return the sight range in world units
     */
    @Override
    public int getSightRange(@NotNull Unit unit) {
        return this.visibility.getSightRange(unit);
    }

    /**
     * Updates the sight a unit gives its owner after it moved, changed type or changed its sight range.
     *
     * @param unit the unit
     */
    @Override
    public void updateSight(@NotNull Unit unit) {
        this.visibility.updateSight(unit);
    }

    /**
     * Sets whether a unit is cloaked: hidden from the players that do not detect it.
     *
     * @param unit    the unit
     * @param cloaked whether the unit is cloaked
     */
    @Override
    public void setCloaked(@NotNull Unit unit, boolean cloaked) {
        this.visibility.setCloaked(unit, cloaked);
    }

    /**
     * Tells whether a unit is cloaked, whichever players detect it.
     *
     * @param unit the unit
     * @return {@code true} if the unit is cloaked, {@code false} otherwise
     */
    @Override
    public boolean isCloaked(@NotNull Unit unit) {
        return this.visibility.isCloaked(unit);
    }

    /**
     * @return the ticks this phase runs in; {@link PhaseSchedule#RUNNING} unless overridden
     */
    @Override
    public @NotNull PhaseSchedule getSchedule() {
        return this.visibility.getSchedule();
    }

    /**
     * Runs this phase of the current tick.
     *
     * @param game the game
     */
    @Override
    public void run(@NotNull Game game) {
        this.visibility.run(game);
    }

    /**
     * Called when cells of a layer of the terrain changed.
     *
     * @param key         the key of the changed layer
     * @param firstColumn the first column of the rectangle that holds the changed cells
     * @param firstRow    the first row of the rectangle
     * @param lastColumn  the last column of the rectangle, inclusive
     * @param lastRow     the last row of the rectangle, inclusive
     */
    @Override
    public void onTerrainChanged(@NotNull TerrainLayerKey key, int firstColumn, int firstRow, int lastColumn, int lastRow) {
        this.visibility.onTerrainChanged(key, firstColumn, firstRow, lastColumn, lastRow);
    }

    private boolean isRevealed(@NotNull Player player) {
        return requireAttached(this.cheats).isRevealed(player);
    }

    private boolean isGroundRevealed(@NotNull Player player) {
        return requireAttached(this.cheats).isGroundRevealed(player);
    }
}
