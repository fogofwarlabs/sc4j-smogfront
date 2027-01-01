package org.fogofwarlabs.sc4j.smogfront.trigger.action;

import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.trigger.RunningTrigger;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerAction;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerUnitFilter;
import org.fogofwarlabs.sc4j.smogfront.trigger.NamedUnits;
import org.fogofwarlabs.sc4j.smogfront.trigger.UnitInvincibility;
import org.fogofwarlabs.sc4j.smogfront.trigger.UnitMobility;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.NamedUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Changes a property of a named unit of the map, or of every unit of a filter that is in the game: its health or energy in percent of the
 * maximum, whether it takes no damage, its top speed in percent of the usual one, or whether it passes the units in its way.
 */
public final class ModifyUnitsAction implements TriggerAction {
    private static final int PERCENT = 100;

    /**
     * Tells which property the action changes.
     */
    public enum Property {
        /**
         * The hit points, in percent of the maximum, at least one hit point.
         */
        HEALTH("health"),
        /**
         * The energy, in percent of the maximum.
         */
        ENERGY("energy"),
        /**
         * Whether the unit takes no damage: {@code 0} for no, any other amount for yes.
         */
        INVINCIBLE("invincible"),
        /**
         * The top speed, in percent of the usual one of the unit ({@link UnitMobility#setSpeed}).
         */
        SPEED("speed"),
        /**
         * Whether the unit passes the units in its way while it moves ({@link UnitMobility#setPassing}): {@code 0} for no, any other amount for
         * yes.
         */
        PASSING("passing");

        /**
         * Finds the property of a name in a map file.
         *
         * @param name the name
         * @return the property, or {@code null} if no property has the name
         */
        public static @Nullable Property find(@NotNull String name) {
            for (Property property : values()) {
                if (property.mapName.equals(name)) {
                    return property;
                }
            }

            return null;
        }


        private final @NotNull String mapName;

        Property(@NotNull String mapName) {
            this.mapName = mapName;
        }

        /**
         * @return the name of the property in a map file
         */
        public @NotNull String getMapName() {
            return this.mapName;
        }
    }

    private final @Nullable NamedUnit unit;
    private final @NotNull TriggerUnitFilter units;

    private final @NotNull Property property;
    private final int amount;

    /**
     * Creates a {@link ModifyUnitsAction} instance.
     *
     * @param unit     the named unit to change, or {@code null} to change the units of the filter
     * @param units    the filter of the changed units, not used with a named unit
     * @param property the property
     * @param amount   the amount in percent, or the flag of {@link Property#INVINCIBLE} or {@link Property#PASSING}
     */
    public ModifyUnitsAction(@Nullable NamedUnit unit, @NotNull TriggerUnitFilter units, @NotNull Property property, int amount) {
        this.unit  = unit;
        this.units = units;

        this.property = property;
        this.amount   = amount;
    }

    /**
     * @return the named unit to change, or {@code null} to change the units of the filter
     */
    public @Nullable NamedUnit getUnit() {
        return this.unit;
    }

    /**
     * @return the filter of the changed units, not used with a named unit
     */
    public @NotNull TriggerUnitFilter getUnits() {
        return this.units;
    }

    /**
     * @return the property
     */
    public @NotNull Property getProperty() {
        return this.property;
    }

    /**
     * @return the amount in percent, or the flag of {@link Property#INVINCIBLE} or {@link Property#PASSING}
     */
    public int getAmount() {
        return this.amount;
    }


    /**
     * Runs the action for the player whose triggers run.
     *
     * @param context the context of the evaluation
     * @param trigger the running trigger
     * @return {@code true}: the action finishes at once
     */
    @Override
    public boolean execute(@NotNull TriggerContext context, @NotNull RunningTrigger trigger) {
        Game game = context.getGame();

        if (this.unit != null) {
            Unit found = game.getSystem(NamedUnits.KEY).find(this.unit);

            if (found != null) {
                this.modify(game, found);
            }

            return true;
        }

        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        WorldRegion area = this.units.findCurrentRegion(context);

        for (Unit candidate = pool.findFirstUsed(); candidate != null; candidate = pool.findNextUsed(candidate)) {
            if (candidate.isInGame() && this.units.matches(context, table, area, candidate)) {
                this.modify(game, candidate);
            }
        }

        return true;
    }

    private void modify(@NotNull Game game, @NotNull Unit target) {
        int percent = Math.clamp(this.amount, 0, PERCENT);

        switch (this.property) {
            case HEALTH -> {
                CombatSystem combat = game.getSystem(CombatSystem.KEY);

                combat.setHitPoints(target, Math.max(1, (int) ((long) combat.getMaximumHitPoints(target) * percent / PERCENT)));
            }
            case ENERGY -> {
                EnergySystem energy = game.getSystem(EnergySystem.KEY);

                energy.setEnergy(target, (int) ((long) energy.getMaximumEnergy(target) * percent / PERCENT));
            }
            case INVINCIBLE -> game.getSystem(UnitInvincibility.KEY).setInvincible(target, this.amount != 0);
            case SPEED -> game.getSystem(UnitMobility.KEY).setSpeed(target, this.amount);
            case PASSING -> game.getSystem(UnitMobility.KEY).setPassing(target, this.amount != 0);
        }
    }
}
