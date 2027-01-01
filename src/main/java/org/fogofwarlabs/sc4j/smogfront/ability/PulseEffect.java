package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.DamageCredit;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.path.PathfindingSystem;
import org.fogofwarlabs.sc4j.engine.spatial.SpatialIndex;
import org.fogofwarlabs.sc4j.engine.spatial.UnitList;
import org.fogofwarlabs.sc4j.engine.status.StatusSystem;
import org.fogofwarlabs.sc4j.smogfront.air.AirProperties;
import org.fogofwarlabs.sc4j.smogfront.movement.DistanceUtils;
import org.jetbrains.annotations.NotNull;

/**
 * Hits the units around the point of the ability: every unit within the radius of the ability ({@link AbilityProperties#RADIUS}) that the
 * ability takes effect on ({@link AbilityCast#affects}) loses the amount of the ability in hit points, is slowed by the percentage of the
 * ability for its duration ({@link SmogfrontStatuses#SLOW}) and is pushed away from the point by the distance of the ability. The effect
 * {@value #NAME}.
 * <p>
 * A unit at the point is pushed along the line from the caster to the point. A building is not pushed. A ground unit is pushed as far as its
 * way is clear ({@link PathfindingSystem#isClear}): the whole distance, else half, else a quarter, else not at all. An air unit is
 * pushed the whole distance.
 */
public final class PulseEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "pulse";

    private static final int SEARCH_CAPACITY = 64;
    private static final int TRIES = 3;

    private final @NotNull UnitList scratchUnits;
    private final @NotNull DamageCredit credit;

    /**
     * Creates a {@link PulseEffect} instance.
     */
    public PulseEffect() {
        this.scratchUnits = new UnitList(SEARCH_CAPACITY);
        this.credit       = new DamageCredit();
    }

    /**
     * Lets the effect take place for a use the ability system allowed, after the energy is paid and the cooldown started.
     *
     * @param cast the use: the caster, the ability and the target
     */
    @Override
    public void apply(@NotNull AbilityCast cast) {
        Game game = cast.getGame();
        int x = cast.getTargetX();
        int y = cast.getTargetY();
        int radius = AbilityProperties.getValue(cast, AbilityProperties.RADIUS);

        this.scratchUnits.clear();
        game.getSystem(SpatialIndex.KEY).findInRectangle(x - radius, y - radius, x + radius, y + radius, cast::affects, this.scratchUnits);

        for (int position = 0; position < this.scratchUnits.size(); position++) {
            Unit unit = this.scratchUnits.get(position);
            long horizontal = (long) unit.getPositionX() - x;
            long vertical = (long) unit.getPositionY() - y;

            if (horizontal * horizontal + vertical * vertical <= (long) radius * radius && unit.isInGame()) {
                this.hit(cast, unit);
            }
        }

        this.scratchUnits.clear();
    }

    private void hit(@NotNull AbilityCast cast, @NotNull Unit unit) {
        Game game = cast.getGame();
        int percent = AbilityProperties.getValue(cast, AbilityProperties.PERCENT);
        int duration = AbilityProperties.getValue(cast, AbilityProperties.DURATION);
        int amount = AbilityProperties.getValue(cast, AbilityProperties.AMOUNT);

        if (percent > 0 && duration > 0) {
            game.getSystem(StatusSystem.KEY).apply(unit, SmogfrontStatuses.SLOW, percent, duration, cast.getCaster().findOwner());
        }

        if (AbilityProperties.getValue(cast, AbilityProperties.DISTANCE) > 0) {
            this.push(cast, unit);
        }

        if (amount > 0) {
            this.credit.set(cast.getCaster(), cast.getCaster().findOwner(), null);
            game.getSystem(CombatSystem.KEY).dealDamage(unit, amount * FixedPointUtils.ONE, this.credit);
        }
    }

    private void push(@NotNull AbilityCast cast, @NotNull Unit unit) {
        Game game = cast.getGame();
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        UnitType type = unit.findType();

        if (type == null || table.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE)) {
            return;
        }

        long horizontal = (long) unit.getPositionX() - cast.getTargetX();
        long vertical = (long) unit.getPositionY() - cast.getTargetY();

        if (horizontal == 0 && vertical == 0) {
            horizontal = (long) cast.getTargetX() - cast.getCaster().getPositionX();
            vertical   = (long) cast.getTargetY() - cast.getCaster().getPositionY();
        }

        long length = DistanceUtils.sqrt(horizontal * horizontal + vertical * vertical);

        if (length == 0) {
            return;
        }

        int distance = AbilityProperties.getValue(cast, AbilityProperties.DISTANCE);
        boolean airborne = AirProperties.isAirborne(table, type);
        PathfindingSystem pathfinding = game.getSystem(PathfindingSystem.KEY);

        for (int attempt = 0; attempt < TRIES; attempt++) {
            int toX = (int) (unit.getPositionX() + horizontal * distance / length);
            int toY = (int) (unit.getPositionY() + vertical * distance / length);

            if (airborne || pathfinding.isClear(unit, unit.getPositionX(), unit.getPositionY(), toX, toY)) {
                game.getSystem(MovementSystem.KEY).place(unit, toX, toY);

                return;
            }

            distance /= 2;
        }
    }
}
