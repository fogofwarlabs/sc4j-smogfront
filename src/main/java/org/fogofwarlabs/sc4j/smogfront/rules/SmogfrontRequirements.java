package org.fogofwarlabs.sc4j.smogfront.rules;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.cargo.CargoSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.OrderProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.PlayerProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.property.ReferenceListProperty;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentDefinition;
import org.fogofwarlabs.sc4j.engine.content.table.GameContent;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.content.value.OrderTargetKind;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.rules.requirement.RequirementAction;
import org.fogofwarlabs.sc4j.engine.rules.requirement.RequirementResult;
import org.fogofwarlabs.sc4j.engine.rules.requirement.StandardRequirementResult;
import org.fogofwarlabs.sc4j.engine.rules.requirement.declarative.DeclarativeRequirements;
import org.fogofwarlabs.sc4j.engine.rules.requirement.declarative.StandardRequirementSystem;
import org.fogofwarlabs.sc4j.smogfront.ability.AbilityProperties;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontAbilitySystem;
import org.fogofwarlabs.sc4j.smogfront.caligo.BandSystem;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeKind;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Checks the requirements of Smogfront games: the declarative requirements of the pack's content and, before them, the game's own rules.
 * <ul>
 *     <li>A unit off the map, such as one in a transport, takes no order.</li>
 *     <li>A mode order is only for a unit whose type has a transformation the order starts ({@link ModeUtils#findTransformation}).</li>
 *     <li>The order that shuts a device down is only for a unit whose type has a shutdown time ({@link DeviceSystem#getShutdownTime}).</li>
 *     <li>The repair order is only for a unit whose type has a repair rate ({@link RepairSystem#getRepairRate}).</li>
 *     <li>The order that makes a building vehicle for a site is only for a unit whose type trains a unit type that turns into a structure
 *     on a site ({@link ModeUtils#findSiteStructure}), and the order that drives to a site and deploys there only for a unit of such a
 *     type.</li>
 *     <li>Any other order with a point as its target is not for a unit whose type has no motion profile.</li>
 *     <li>A unit trains, builds and researches only what the content of its type lists ({@link UnitProperties#TRAINS},
 *     {@link UnitProperties#BUILDS}, {@link UnitProperties#RESEARCHES}, {@link UnitProperties#UPGRADES}); a check without actor asks whether
 *     any unit type lists it. A unit type that no unit type lists, such as the other mode of a unit, is made by no unit.</li>
 *     <li>A unit that transforms trains, builds and researches nothing.</li>
 *     <li>A camp trains no member of its band while the band is full ({@link BandSystem#hasRoom}).</li>
 *     <li>A unit type that names a tech ({@link SmogfrontUnitProperties#REQUIRED_TECH}) is trained and built only once the player has
 *     researched it.</li>
 *     <li>A unit that uses supply is not trained while it would take the player's used supply over the supply limit, unless the player's
 *     supply limit is lifted ({@link CheatSystem#hasNoSupplyLimit}). The units in a transport keep using their supply
 *     ({@link CargoSystem}).</li>
 *     <li>An ability order is only for a unit whose type lists the ability ({@link SmogfrontAbilitySystem#getAbilities}); an unload order only for a
 *     transport with a cargo capacity, a lift order only for a transport that lifts wrecks, and a load order for any unit that moves.</li>
 *     <li>A tech that names another tech ({@link AbilityProperties#REQUIRED_TECH}) is researched only once the player has researched that
 *     one.</li>
 * </ul>
 * <p>
 * Determinism contract: a check reads the simulation state, changes nothing and draws no random value.
 */
public final class SmogfrontRequirements extends StandardRequirementSystem {
    private static <T extends ContentType> boolean isListed(@NotNull ContentDefinition definition, @NotNull UnitType type, @NotNull T subject,
                                                            @NotNull ReferenceListProperty<T> first, @Nullable ReferenceListProperty<T> second) {
        List<T> listed = definition.getDefinition(type).get(first);
        List<T> alsoListed = second != null ? definition.getDefinition(type).get(second) : null;

        return listed != null && listed.contains(subject) || alsoListed != null && alsoListed.contains(subject);
    }


    private final @NotNull StandardOrders orders;
    private final @NotNull CapacityKind supply;

    private @Nullable Game game;

    /**
     * Creates a {@link SmogfrontRequirements} instance.
     *
     * @param requirements the declarative requirements of the pack's content
     * @param orders       the engine's standard order types of the content
     * @param supply       the supply, the capacity kind of the supply limit
     */
    public SmogfrontRequirements(@NotNull DeclarativeRequirements requirements, @NotNull StandardOrders orders, @NotNull CapacityKind supply) {
        super(requirements);

        this.orders = orders;
        this.supply = supply;

        this.game = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Resolves the declarative requirements.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        super.attach(game);

        this.game = game;
    }

    /**
     * Checks whether a player may do an action with a type.
     * <p>
     * Checks the game's own rules of the action, then the declarative requirements.
     *
     * @param <T>    the identity type of the action's subject kind
     * @param action the action
     * @param type   the type
     * @param player the player
     * @param actor  the acting unit, which the requirement may test, or {@code null} without one
     * @return the result, met ({@link RequirementResult#isMet()}) if the player may do the action
     * @throws IllegalStateException if the system is not attached
     */
    @Override
    public <T extends ContentType> @NotNull RequirementResult check(@NotNull RequirementAction<T> action, @NotNull T type,
                                                                    @NotNull Player player, @Nullable Unit actor) {
        Game attachedGame = this.game;

        if (attachedGame == null) {
            throw Exceptions.newIllegalStateException("The requirement system is not attached.");
        }

        RequirementResult own = StandardRequirementResult.MET;

        if (action == RequirementAction.ISSUE_ORDER && type instanceof OrderType order) {
            own = this.checkOrder(attachedGame, order, actor);
        } else if (action == RequirementAction.BUILD_UNIT && type instanceof UnitType unitType) {
            own = this.checkUnit(attachedGame, unitType, player, actor);
        } else if (action == RequirementAction.RESEARCH_TECH && type instanceof TechType tech) {
            own = this.checkTech(attachedGame, tech, player, actor);
        } else if (action == RequirementAction.RESEARCH_UPGRADE && type instanceof UpgradeType upgrade) {
            own = this.checkActor(attachedGame, actor, upgrade, UnitProperties.UPGRADES, null);
        }

        return own.isMet() ? super.check(action, type, player, actor) : own;
    }

    private @NotNull RequirementResult checkOrder(@NotNull Game attachedGame, @NotNull OrderType order, @Nullable Unit actor) {
        UnitType actorType = actor != null ? actor.findType() : null;

        if (actorType == null) {
            return StandardRequirementResult.MET;
        }

        if (!actor.isInWorld()) {
            return StandardRequirementResult.UNAVAILABLE;
        }

        GameContent content = attachedGame.getContent();

        if (ModeUtils.getKind(attachedGame, order) != ModeKind.NONE) {
            return ModeUtils.findTransformation(attachedGame, actorType, order) != null ? StandardRequirementResult.MET
                                                                                        : StandardRequirementResult.WRONG_ACTOR;
        }

        DeviceSystem devices = attachedGame.getSystem(DeviceSystem.KEY);

        if (order == devices.getShutdownOrder()) {
            return devices.getShutdownTime(actorType) > 0 ? StandardRequirementResult.MET : StandardRequirementResult.WRONG_ACTOR;
        }

        RepairSystem repairs = attachedGame.getSystem(RepairSystem.KEY);

        if (order == repairs.getRepairOrder()) {
            return repairs.getRepairRate(actorType) > 0 ? StandardRequirementResult.MET : StandardRequirementResult.WRONG_ACTOR;
        }

        if (SmogfrontAbilitySystem.isAbility(attachedGame, order)) {
            boolean listed = SmogfrontAbilitySystem.getAbilities(attachedGame, actorType).contains(order);

            return listed ? StandardRequirementResult.MET : StandardRequirementResult.WRONG_ACTOR;
        }

        if (order == this.orders.getType(StandardOrder.UNLOAD)) {
            boolean carrying = content.getTable(UnitType.KIND).get(UnitProperties.CARGO_CAPACITY, actorType) > 0;

            return carrying ? StandardRequirementResult.MET : StandardRequirementResult.WRONG_ACTOR;
        }

        WreckLiftSystem lifts = attachedGame.getSystem(WreckLiftSystem.KEY);

        if (order == lifts.getLiftOrder()) {
            return lifts.canLift(actorType) ? StandardRequirementResult.MET : StandardRequirementResult.WRONG_ACTOR;
        }

        DeploySites sites = attachedGame.getSystem(DeploySites.KEY);

        if (order == sites.getVehicleOrder()) {
            return this.canTrainSiteVehicles(attachedGame, actorType) ? StandardRequirementResult.MET : StandardRequirementResult.WRONG_ACTOR;
        }

        if (order == sites.getDeployOrder()) {
            return ModeUtils.findSiteStructure(attachedGame, actorType) != null ? StandardRequirementResult.MET
                                                                                : StandardRequirementResult.WRONG_ACTOR;
        }

        OrderTargetKind targetKind = content.getTable(OrderType.KIND).get(OrderProperties.TARGET_KIND, order);
        boolean moving = targetKind == OrderTargetKind.POINT || targetKind == OrderTargetKind.POINT_OR_UNIT ||
                         order == this.orders.getType(StandardOrder.LOAD);

        if (moving && content.getTable(UnitType.KIND).get(UnitProperties.MOTION_PROFILE, actorType) == null) {
            return StandardRequirementResult.WRONG_ACTOR;
        }

        return StandardRequirementResult.MET;
    }

    /**
     * Checks a research of a tech: the actor ({@link #checkActor}), and the tech the tech needs ({@link AbilityProperties#REQUIRED_TECH}),
     * which the player must have researched.
     */
    private @NotNull RequirementResult checkTech(@NotNull Game attachedGame, @NotNull TechType tech, @NotNull Player player, @Nullable Unit actor) {
        RequirementResult actorResult = this.checkActor(attachedGame, actor, tech, UnitProperties.RESEARCHES, null);
        GameContent content = attachedGame.getContent();
        TechType needed = content.getTable(TechType.KIND).get(AbilityProperties.REQUIRED_TECH, tech);

        if (!actorResult.isMet()) {
            return actorResult;
        }

        if (needed != null && !content.getPlayerTable(TechType.KIND).get(PlayerProperties.TECH_RESEARCHED, player, needed)) {
            return StandardRequirementResult.MISSING_TECH;
        }

        return StandardRequirementResult.MET;
    }

    /**
     * Checks whether the content of a unit type lists a unit type to train that turns into a structure on a site.
     */
    private boolean canTrainSiteVehicles(@NotNull Game attachedGame, @NotNull UnitType type) {
        List<UnitType> trained = attachedGame.getContent().getDefinition().getDefinition(type).get(UnitProperties.TRAINS);

        if (trained == null) {
            return false;
        }

        for (UnitType vehicle : trained) {
            if (ModeUtils.findSiteStructure(attachedGame, vehicle) != null) {
                return true;
            }
        }

        return false;
    }

    private @NotNull RequirementResult checkUnit(@NotNull Game attachedGame, @NotNull UnitType type, @NotNull Player player, @Nullable Unit actor) {
        BandSystem bands = attachedGame.getSystem(BandSystem.KEY);

        if (actor != null && bands.findBand(actor) == type && !bands.hasRoom(actor)) {
            return SmogfrontRequirementResult.BAND_FULL;
        }

        RequirementResult actorResult = this.checkActor(attachedGame, actor, type, UnitProperties.TRAINS, UnitProperties.BUILDS);

        if (!actorResult.isMet()) {
            return actorResult;
        }

        GameContent content = attachedGame.getContent();
        TechType tech = content.getTable(UnitType.KIND).get(SmogfrontUnitProperties.REQUIRED_TECH, type);

        if (tech != null && !content.getPlayerTable(TechType.KIND).get(PlayerProperties.TECH_RESEARCHED, player, tech)) {
            return StandardRequirementResult.MISSING_TECH;
        }

        int used = content.getTable(UnitType.KIND).get(UnitProperties.CAPACITY_USED, type, this.supply);
        Faction faction = content.getTable(UnitType.KIND).get(UnitProperties.FACTION, type);

        EconomySystem economy = attachedGame.getSystem(EconomySystem.KEY);

        if (used > 0 && economy.getCapacityUsed(player, this.supply, faction) + used > economy.getCapacityLimit(player, this.supply, faction)) {
            return SmogfrontRequirementResult.SUPPLY_LIMIT;
        }

        return StandardRequirementResult.MET;
    }

    /**
     * Checks the actor of a training, a construction or a research: the content of its type lists the subject and it does not transform. A
     * check without actor asks whether the content of any unit type lists the subject.
     *
     * @param <T>          the type of the subject
     * @param attachedGame the game
     * @param actor        the unit that takes the action, or {@code null} for a check without actor
     * @param subject      the unit type, tech or upgrade
     * @param first        the property that lists the subjects of the action
     * @param second       another property that lists them, or {@code null} for none
     * @return {@link StandardRequirementResult#MET}, or why the actor does not take the action
     */
    private <T extends ContentType> @NotNull RequirementResult checkActor(@NotNull Game attachedGame, @Nullable Unit actor, @NotNull T subject,
                                                                          @NotNull ReferenceListProperty<T> first,
                                                                          @Nullable ReferenceListProperty<T> second) {
        ContentDefinition definition = attachedGame.getContent().getDefinition();

        if (actor == null) {
            for (UnitType type : definition.getTypes(UnitType.KIND).getTypes()) {
                if (isListed(definition, type, subject, first, second)) {
                    return StandardRequirementResult.MET;
                }
            }

            return StandardRequirementResult.UNAVAILABLE;
        }

        UnitType actorType = actor.findType();

        if (actorType == null || !isListed(definition, actorType, subject, first, second)) {
            return StandardRequirementResult.WRONG_ACTOR;
        }

        return attachedGame.getSystem(TransformationSystem.KEY).isTransforming(actor) ? StandardRequirementResult.UNAVAILABLE
                                                                                      : StandardRequirementResult.MET;
    }
}
