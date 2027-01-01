package org.fogofwarlabs.sc4j.smogfront.ability;

import org.fogofwarlabs.sc4j.engine.ability.AbilityCast;
import org.fogofwarlabs.sc4j.engine.ability.AbilityEffect;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.collision.CollisionSystem;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.CapacityKind;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitLifecycle;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.Transformation;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Builds the unit a wreck was left by again where the wreck lies: the effect {@value #NAME}. The target is a wreck of a unit of the caster's
 * faction ({@link WreckSystem#findSourceType}); a building comes back as the first unit type it switches into that is no structure, its
 * building vehicle. The owner pays the percentage of the ability ({@link AbilityProperties#PERCENT}) of the alloy cost of the unit and needs the
 * supply for it; the unit comes back complete with the amount of the ability in percent of its full hit points ({@link AbilityProperties#AMOUNT}),
 * at the nearest free place, and the wreck is removed.
 */
public final class RebuildEffect implements AbilityEffect {
    /**
     * The name of the effect in data files.
     */
    public static final @NotNull String NAME = "rebuild";

    private static final int PERCENT = 100;

    private final @NotNull ResourceKind alloy;
    private final @NotNull CapacityKind supply;

    /**
     * Creates a {@link RebuildEffect} instance.
     *
     * @param alloy  the resource kind the owner pays with
     * @param supply the capacity kind the rebuilt unit uses
     */
    public RebuildEffect(@NotNull ResourceKind alloy, @NotNull CapacityKind supply) {
        this.alloy  = alloy;
        this.supply = supply;
    }

    /**
     * Checks whether the effect may take place for a use, beyond the checks of the ability system (owner, completion, energy, cooldown, target
     * filter). Previews ask it too, so it changes nothing.
     * <p>
     * The target must be a wreck of a unit of the caster's faction, else the cast is refused with {@link ActionVerdict#INVALID_TARGET}, and the
     * owner must have the alloy and the supply for the unit, else the verdict names what is missing.
     *
     * @param cast the use: the caster, the ability and the target
     * @return {@link ActionVerdict#ALLOWED} if the effect may take place, else why not
     */
    @Override
    public @NotNull ActionVerdict check(@NotNull AbilityCast cast) {
        Game game = cast.getGame();
        Unit target = cast.getTarget().findUnit();
        Player owner = cast.getCaster().findOwner();
        UnitType rebuilt = target != null ? this.findRebuiltType(cast, target) : null;

        if (owner == null || rebuilt == null) {
            return ActionVerdict.INVALID_TARGET;
        }

        EconomySystem economy = game.getSystem(EconomySystem.KEY);

        if (economy.getAmount(owner, this.alloy) < this.getCost(cast, rebuilt)) {
            return ActionVerdict.ofMissingResource(this.alloy);
        }

        if (!economy.hasCapacityFor(owner, rebuilt)) {
            return ActionVerdict.ofMissingCapacity(this.supply);
        }

        return ActionVerdict.ALLOWED;
    }

    /**
     * Lets the effect take place for a use the ability system allowed, after the energy is paid and the cooldown started.
     *
     * @param cast the use: the caster, the ability and the target
     */
    @Override
    public void apply(@NotNull AbilityCast cast) {
        Game game = cast.getGame();
        Unit target = cast.getTarget().findUnit();
        Player owner = cast.getCaster().findOwner();
        UnitType rebuilt = target != null ? this.findRebuiltType(cast, target) : null;

        if (target == null || owner == null || rebuilt == null) {
            return;
        }

        UnitLifecycle lifecycle = game.getUnitLifecycle();
        EconomySystem economy = game.getSystem(EconomySystem.KEY);
        int x = target.getPositionX();
        int y = target.getPositionY();

        lifecycle.remove(target, RemovalCause.REMOVED);

        Unit unit = lifecycle.spawn(owner, rebuilt, x, y, game.getSystem(CollisionSystem.KEY));

        if (unit == null) {
            return;
        }

        CombatSystem combat = game.getSystem(CombatSystem.KEY);
        int percent = AbilityProperties.getValue(cast, AbilityProperties.AMOUNT);

        economy.setAmount(owner, this.alloy, economy.getAmount(owner, this.alloy) - this.getCost(cast, rebuilt));
        lifecycle.complete(unit);
        combat.setHitPoints(unit, Math.max(1, (int) ((long) combat.getMaximumHitPoints(unit) * percent / PERCENT)));
    }

    /**
     * Finds the unit type a wreck is rebuilt as for a cast, or {@code null} for a unit that is no wreck of the caster's faction.
     */
    private @Nullable UnitType findRebuiltType(@NotNull AbilityCast cast, @NotNull Unit wreck) {
        Game game = cast.getGame();
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        UnitType casterType = cast.getCaster().findType();
        UnitType source = game.getSystem(WreckSystem.KEY).isWreck(wreck) ? game.getSystem(WreckSystem.KEY).findSourceType(wreck) : null;

        if (source == null || casterType == null || table.get(UnitProperties.FACTION, source) != table.get(UnitProperties.FACTION, casterType)) {
            return null;
        }

        if (!table.has(UnitProperties.TAGS, source, UnitTag.STRUCTURE)) {
            return source;
        }

        for (Transformation listed : table.get(UnitProperties.TRANSFORMATIONS, source)) {
            if (!table.has(UnitProperties.TAGS, listed.getTarget(), UnitTag.STRUCTURE)) {
                return listed.getTarget();
            }
        }

        return null;
    }

    private int getCost(@NotNull AbilityCast cast, @NotNull UnitType type) {
        TypeTable<UnitType> table = cast.getGame().getContent().getTable(UnitType.KIND);

        return table.get(UnitProperties.COST, type, this.alloy) * AbilityProperties.getValue(cast, AbilityProperties.PERCENT) / PERCENT;
    }
}
