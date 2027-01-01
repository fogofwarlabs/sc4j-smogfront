package org.fogofwarlabs.sc4j.smogfront.trigger.condition;

import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerCondition;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.fogofwarlabs.sc4j.smogfront.trigger.NamedUnits;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.NamedUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tests whether a named unit of the map lives, is owned by a player of a group and, if a location is given, stands in it.
 */
public final class OwnerOfCondition implements TriggerCondition {
    private final @NotNull NamedUnit unit;
    private final @NotNull PlayerSelector player;
    private final @Nullable WorldRegion region;

    /**
     * Creates an {@link OwnerOfCondition} instance.
     *
     * @param unit   the named unit
     * @param player the players one of which must own the unit
     * @param region the location the unit must stand in, or {@code null} for anywhere
     */
    public OwnerOfCondition(@NotNull NamedUnit unit, @NotNull PlayerSelector player, @Nullable WorldRegion region) {
        this.unit   = unit;
        this.player = player;
        this.region = region;
    }

    /**
     * @return the named unit
     */
    public @NotNull NamedUnit getUnit() {
        return this.unit;
    }

    /**
     * @return the players one of which must own the unit
     */
    public @NotNull PlayerSelector getPlayer() {
        return this.player;
    }

    /**
     * @return the location the unit must stand in, or {@code null} for anywhere
     */
    public @Nullable WorldRegion getRegion() {
        return this.region;
    }


    /**
     * Tests the condition for the player whose triggers run.
     *
     * @param context the context of the evaluation
     * @return {@code true} if the unit lives, a player of the group owns it and it stands in the location, {@code false} otherwise
     */
    @Override
    public boolean test(@NotNull TriggerContext context) {
        Unit found = context.getGame().getSystem(NamedUnits.KEY).find(this.unit);
        Player owner = found != null ? found.findOwner() : null;

        if (found == null || owner == null || !this.player.selects(context, owner)) {
            return false;
        }

        return this.region == null || context.resolveRegion(this.region).contains(found.getPositionX(), found.getPositionY());
    }
}
