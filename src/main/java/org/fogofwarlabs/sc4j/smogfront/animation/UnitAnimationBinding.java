package org.fogofwarlabs.sc4j.smogfront.animation;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.ability.AbilityCastEvent;
import org.fogofwarlabs.sc4j.engine.animation.AnimationSet;
import org.fogofwarlabs.sc4j.engine.animation.system.UnitVisualBinding;
import org.fogofwarlabs.sc4j.engine.cargo.CargoSystem;
import org.fogofwarlabs.sc4j.engine.column.ColumnKey;
import org.fogofwarlabs.sc4j.engine.column.ColumnReset;
import org.fogofwarlabs.sc4j.engine.column.IntColumn;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.VisualProperties;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentDefinition;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.ColumnRegistrar;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.ResearchSystem;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.smogfront.combat.ShotRecords;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.transport.WreckLiftSystem;
import org.fogofwarlabs.sc4j.smogfront.work.BuildCrews;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Binds the units to the animation system. A unit shows the visual of its type and plays the kind of the engine {@link UnitVisualBinding}, with
 * these changes:
 * <ul>
 *     <li>a unit that switches its mode plays the animation of the switch ({@link ModeUtils#findAnimation}), unless it dies or is
 *     under construction;</li>
 *     <li>a unit whose type names an attack time ({@link SmogfrontUnitProperties#ATTACK_TIME}) plays its attack animation only for that time
 *     after a shot, and stands between its shots;</li>
 *     <li>a unit of any other type whose animation set has the animation kinds {@value #REFIRE} and {@value #REFIRE_AGAIN} keeps its weapon up
 *     through an engagement ({@link ShotRecords#isEngaged}): the first shot plays the attack animation, every further shot starts
 *     {@value #REFIRE} and {@value #REFIRE_AGAIN} in turn, and a standing unit keeps the last of them until the engagement is over and it has
 *     no target in range;</li>
 *     <li>a unit that used an ability ({@link AbilityCastEvent}) plays the animation kind {@value #CAST} for
 *     {@value #CAST_TICKS} ticks if its animation set has it;</li>
 *     <li>a standing unit that trains, researches, gathers, repairs or helps to build, and a standing transport with a transport order, plays
 *     the animation kind {@value #WORK} if its animation set has it;</li>
 *     <li>a unit type plays the kinds its content names in place of engine kinds ({@link SmogfrontUnitProperties#ANIMATIONS}), also in place
 *     of the construction animation.</li>
 * </ul>
 */
public final class UnitAnimationBinding extends UnitVisualBinding {
    /**
     * The name of the animation kind of a unit at work, in the namespace of the game's content.
     */
    public static final @NotNull String WORK = "work";
    /**
     * The name of the animation kind of every second shot of an engagement, in the namespace of the game's content.
     */
    public static final @NotNull String REFIRE = "refire";
    /**
     * The name of the animation kind of every third shot of an engagement and every second one after it, in the namespace of the game's
     * content.
     */
    public static final @NotNull String REFIRE_AGAIN = "refire-again";
    /**
     * The name of the animation kind of a unit that used an ability, in the namespace of the game's content.
     */
    public static final @NotNull String CAST = "cast";
    /**
     * The number of ticks a unit plays the animation kind {@value #CAST} after it used an ability.
     */
    public static final int CAST_TICKS = 12;

    /**
     * The attack time that makes the engine binding note the shots of the units, each unit's own being that of its type ({@link #getAttackTime}).
     */
    private static final int DEFAULT_ATTACK_TIME = 1;

    private static final int NO_CAST = -1;
    private static final @NotNull ColumnKey<IntColumn> CAST_TICK = ColumnKey.ofInt("smogfront.visual.cast-tick", NO_CAST, ColumnReset.ON_ALLOCATE);

    private static @Nullable AnimationKind findKind(@NotNull TypeRegistry<AnimationKind> kinds, @NotNull String name) {
        for (int index = 0; index < kinds.getCount(); index++) {
            if (kinds.get(index).getId().getName().equals(name)) {
                return kinds.get(index);
            }
        }

        return null;
    }


    private final @NotNull StandardOrders orders;

    private @Nullable Game game;

    private @Nullable TypeTable<UnitType> unitTypes;
    private @Nullable TypeRegistry<AnimationKind> kinds;
    private @Nullable AnimationKind work;
    private @Nullable AnimationKind refire;
    private @Nullable AnimationKind refireAgain;
    private @Nullable AnimationKind cast;

    private @Nullable ShotRecords shots;
    private @Nullable IntColumn castTicks;

    private @Nullable AnimationSet @Nullable [] sets;
    private @Nullable AnimationKind @Nullable [] played;

    /**
     * Creates a {@link UnitAnimationBinding} instance. It binds nothing until it is attached.
     *
     * @param orders the engine's standard order types of the content
     */
    public UnitAnimationBinding(@NotNull StandardOrders orders) {
        super(DEFAULT_ATTACK_TIME);

        this.orders = orders;

        this.game = null;

        this.unitTypes   = null;
        this.kinds       = null;
        this.work        = null;
        this.refire      = null;
        this.refireAgain = null;
        this.cast        = null;

        this.shots     = null;
        this.castTicks = null;

        this.sets   = null;
        this.played = null;
    }

    /**
     * Declares the columns the binding keeps per entity of its kind, after the visual columns. Called once per game, before the pools exist,
     * for a kind the game has a pool of.
     * <p>
     * Declares the columns of the engine binding and the tick of each unit's last use of an ability.
     *
     * @param registrar receives the columns
     */
    @Override
    public void declareColumns(@NotNull ColumnRegistrar registrar) {
        super.declareColumns(registrar);

        registrar.addColumn(Unit.KIND, CAST_TICK);
    }

    /**
     * Resolves what the binding uses from the game. Called once when the animation system is attached.
     * <p>
     * Attaches the engine binding, listens to {@link AbilityCastEvent} and finds, for every unit type, the animation set of its visual and the
     * kind it plays in place of each animation kind of the game's content.
     *
     * @param game the game
     * @throws IllegalArgumentException if a unit type names an animation kind the content does not have
     */
    @Override
    public void attach(@NotNull Game game) {
        ContentDefinition definition = game.getContent().getDefinition();
        TypeTable<UnitType> attachedUnitTypes = game.getContent().getTable(UnitType.KIND);
        TypeTable<VisualType> visuals = game.getContent().getTable(VisualType.KIND);
        TypeRegistry<AnimationKind> attachedKinds = definition.getAnimations().getKinds();
        int kindCount = attachedKinds.getCount();
        int typeCount = attachedUnitTypes.getTypeCount();
        AnimationSet[] typeSets = new AnimationSet[typeCount];
        AnimationKind[] replaced = new AnimationKind[typeCount * kindCount];

        super.attach(game);

        for (UnitType type : definition.getTypes(UnitType.KIND).getTypes()) {
            VisualType visual = attachedUnitTypes.get(UnitProperties.VISUAL, type);
            Map<String, String> names = attachedUnitTypes.get(SmogfrontUnitProperties.ANIMATIONS, type);
            int typeIndex = attachedUnitTypes.indexOf(type);
            int offset = typeIndex * kindCount;

            typeSets[typeIndex] = visual != null ? visuals.get(VisualProperties.ANIMATION_SET, visual) : null;

            for (int kind = 0; kind < kindCount; kind++) {
                String name = names.get(attachedKinds.get(kind).getId().getName());
                AnimationKind playedKind = name != null ? findKind(attachedKinds, name) : attachedKinds.get(kind);

                if (playedKind == null) {
                    throw Exceptions.newIllegalArgumentException("The content has no animation kind {0} of {1}.", name, type);
                }

                replaced[offset + kind] = playedKind;
            }
        }

        this.game = game;

        this.unitTypes   = attachedUnitTypes;
        this.kinds       = attachedKinds;
        this.work        = findKind(attachedKinds, WORK);
        this.refire      = findKind(attachedKinds, REFIRE);
        this.refireAgain = findKind(attachedKinds, REFIRE_AGAIN);
        this.cast        = findKind(attachedKinds, CAST);

        this.shots     = game.findSystem(ShotRecords.KEY);
        this.castTicks = game.getPool(Unit.KIND).getColumn(CAST_TICK);

        this.sets   = typeSets;
        this.played = replaced;

        game.getEvents().addListener(AbilityCastEvent.TYPE, this::noteCast);
    }

    /**
     * Returns the number of ticks a unit plays the attack after a shot. Asked only by a binding created with an attack time.
     * <p>
     * Returns the attack time of the unit's type ({@link SmogfrontUnitProperties#ATTACK_TIME}).
     *
     * @param unit the attacking unit
     * @return the ticks, or {@link #NO_ATTACK_TIME} to play the attack while the target is in range
     */
    @Override
    public int getAttackTime(@NotNull Unit unit) {
        TypeTable<UnitType> attachedUnitTypes = this.unitTypes;
        UnitType type = unit.findType();

        return attachedUnitTypes != null && type != null ? attachedUnitTypes.get(SmogfrontUnitProperties.ATTACK_TIME, type) : NO_ATTACK_TIME;
    }

    /**
     * Selects the animation a unit with a visual plays, by the precedence of the class description. The system starts it when it differs from
     * the running one, and plays {@link AnimationKind#IDLE} when the unit's set lacks it.
     * <p>
     * Selects the death animation of the engine binding first, then its construction animation as the unit's type names it, then the
     * animation of a running mode switch, then the animation of a used ability, then the kind the unit's type plays in place of the engine
     * binding's kind, with the animations of the shots of an engagement and the work animation applied.
     *
     * @param unit the allocated or retired unit with a visual
     * @return the kind
     * @throws IllegalStateException if the binding is not attached
     */
    @Override
    public @NotNull AnimationKind selectAnimation(@NotNull Unit unit) {
        Game attachedGame = this.game;
        TypeTable<UnitType> attachedUnitTypes = this.unitTypes;
        TypeRegistry<AnimationKind> attachedKinds = this.kinds;
        AnimationKind[] replaced = this.played;
        AnimationSet[] typeSets = this.sets;

        if (attachedGame == null || attachedUnitTypes == null || attachedKinds == null || replaced == null || typeSets == null) {
            throw Exceptions.newIllegalStateException("The unit animation binding is not attached.");
        }

        AnimationKind kind = super.selectAnimation(unit);
        UnitType type = unit.findType();

        if (type == null || kind == AnimationKind.DEATH) {
            return kind;
        }

        if (kind == AnimationKind.CONSTRUCT) {
            return replaced[attachedUnitTypes.indexOf(type) * attachedKinds.getCount() + attachedKinds.indexOf(kind)];
        }

        AnimationKind switching = ModeUtils.findAnimation(attachedGame, unit);

        if (switching != null) {
            return switching;
        }

        int typeIndex = attachedUnitTypes.indexOf(type);
        int offset = typeIndex * attachedKinds.getCount();
        AnimationSet set = typeSets[typeIndex];
        AnimationKind workKind = this.work;
        AnimationKind castKind = this.cast;

        if (castKind != null && set != null && set.contains(castKind) && this.isCasting(attachedGame, unit)) {
            return castKind;
        }

        if (this.hasRefire(unit, set)) {
            kind = this.selectShot(unit, kind);
        }

        if (kind == AnimationKind.IDLE && workKind != null && set != null && set.contains(workKind) && this.isWorking(attachedGame, unit)) {
            return workKind;
        }

        int kindIndex = attachedKinds.indexOf(kind);

        return kindIndex != TypeRegistry.NO_INDEX ? replaced[offset + kindIndex] : kind;
    }

    /**
     * Checks whether a unit plays the animations of the shots of an engagement: the combat system records the shots, the unit's type names no
     * attack time, and its animation set has both refire kinds.
     */
    private boolean hasRefire(@NotNull Unit unit, @Nullable AnimationSet set) {
        AnimationKind second = this.refire;
        AnimationKind third = this.refireAgain;

        return this.shots != null && this.getAttackTime(unit) == NO_ATTACK_TIME && set != null && second != null && set.contains(second) &&
               third != null && set.contains(third);
    }

    /**
     * Selects the animation of a unit whose type plays the animations of the shots of an engagement, for the kind the engine binding
     * selected: a unit with a target in range, and a standing unit whose engagement lasts, plays the attack animation up to its first shot,
     * then the two refire kinds in turn with every further shot.
     */
    private @NotNull AnimationKind selectShot(@NotNull Unit unit, @NotNull AnimationKind kind) {
        ShotRecords recorded = this.shots;
        AnimationKind second = this.refire;
        AnimationKind third = this.refireAgain;

        if (recorded == null || second == null || third == null) {
            return kind;
        }

        boolean engaged = recorded.isEngaged(unit);

        if (kind != AnimationKind.ATTACK && (kind != AnimationKind.IDLE || !engaged)) {
            return kind;
        }

        int count = engaged ? recorded.getShotCount(unit) : 0;

        if (count <= 1) {
            return AnimationKind.ATTACK;
        }

        return count % 2 == 0 ? second : third;
    }

    /**
     * Checks whether a unit used an ability in the last {@value #CAST_TICKS} ticks.
     */
    private boolean isCasting(@NotNull Game attachedGame, @NotNull Unit unit) {
        IntColumn attachedCastTicks = this.castTicks;
        int castTick = attachedCastTicks != null ? attachedCastTicks.get(unit.getIndex()) : NO_CAST;

        return castTick != NO_CAST && attachedGame.getTick() - castTick < CAST_TICKS;
    }

    private void noteCast(@NotNull AbilityCastEvent event) {
        Game attachedGame = this.game;
        IntColumn attachedCastTicks = this.castTicks;

        if (attachedGame != null && attachedCastTicks != null) {
            attachedCastTicks.set(event.getCaster().getIndex(), attachedGame.getTick());
        }
    }

    /**
     * Checks whether a unit works: it trains or researches, it has the gather order, it works at a device ({@link DeviceSystem#work}),
     * it repairs ({@link RepairSystem#isRepairing}), it helps to build a building ({@link BuildCrews#findSite}), or it is a transport with
     * a transport order ({@link CargoSystem}, {@link WreckLiftSystem}).
     */
    private boolean isWorking(@NotNull Game attachedGame, @NotNull Unit unit) {
        OrderType order = attachedGame.getSystem(OrderSystem.KEY).findOrderType(unit);
        boolean carrying = attachedGame.getSystem(CargoSystem.KEY).getCapacity(unit) > 0 &&
                           (order == this.orders.getType(StandardOrder.LOAD) || order == this.orders.getType(StandardOrder.UNLOAD) ||
                            order == attachedGame.getSystem(WreckLiftSystem.KEY).getLiftOrder());

        return carrying || attachedGame.getSystem(ProductionSystem.KEY).getQueueLength(unit) > 0 ||
               attachedGame.getSystem(ResearchSystem.KEY).isResearching(unit) || order == this.orders.getType(StandardOrder.GATHER) ||
               attachedGame.getSystem(DeviceSystem.KEY).getWorkTime(unit) > 0 ||
               attachedGame.getSystem(RepairSystem.KEY).isRepairing(unit) ||
               attachedGame.getSystem(BuildCrews.KEY).findSite(unit) != null;
    }
}
