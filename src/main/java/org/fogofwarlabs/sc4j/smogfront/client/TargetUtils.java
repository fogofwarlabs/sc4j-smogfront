package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.command.CommandTarget;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.visibility.Sighting;
import org.fogofwarlabs.sc4j.engine.visibility.SightingMemory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the units the targets of the person's actions point at.
 */
public final class TargetUtils {
    /**
     * Finds the unit a target points at: the unit of the target, else the map object still in the game that the person remembers with its center
     * at the point of the target, else the one remembered there that is still in the game.
     *
     * @param game   the game
     * @param target the target
     * @param memory the memory of what the person saw, or {@code null} for none
     * @return the unit, or {@code null} for a target on the ground
     */
    public static @Nullable Unit findUnit(@NotNull Game game, @NotNull CommandTarget target, @Nullable SightingMemory memory) {
        if (target.findUnit() != null || memory == null) {
            return target.findUnit();
        }

        for (Sighting sighting : memory.getSightings()) {
            Unit unit = sighting.findUnit();

            if (sighting.getX() == target.getX() && sighting.getY() == target.getY() && unit != null && unit.isInGame() &&
                isMapObject(game, sighting.getType())) {
                return unit;
            }
        }

        Sighting covering = memory.findSightingAt(target.getX(), target.getY());
        Unit unit = covering != null && isMapObject(game, covering.getType()) ? covering.findUnit() : null;

        return unit != null && unit.isInGame() ? unit : null;
    }

    /**
     * Checks whether a target on the ground points at an enemy building the person remembers but does not see.
     *
     * @param game   the game
     * @param player the person's player
     * @param target the target
     * @param memory the memory of what the person saw, or {@code null} for none
     * @return {@code true} if the target points at such a building, {@code false} otherwise
     */
    public static boolean isRememberedEnemy(@NotNull Game game, @NotNull Player player, @NotNull CommandTarget target,
                                            @Nullable SightingMemory memory) {
        Sighting covering = target.findUnit() == null && memory != null ? memory.findSightingAt(target.getX(), target.getY()) : null;
        Player owner = covering != null ? covering.findOwner() : null;

        return owner != null && !isMapObject(game, covering.getType()) && game.getRelations().isEnemy(player, owner);
    }

    /**
     * Checks whether a type is one of a map object, which has no hit points.
     */
    private static boolean isMapObject(@NotNull Game game, @NotNull UnitType type) {
        return game.getContent().getTable(UnitType.KIND).get(UnitProperties.HIT_POINTS, type) <= 0;
    }

    private TargetUtils() {
    }
}
