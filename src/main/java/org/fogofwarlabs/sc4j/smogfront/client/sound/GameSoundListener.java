package org.fogofwarlabs.sc4j.smogfront.client.sound;

import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.combat.UnitDamagedEvent;
import org.fogofwarlabs.sc4j.engine.combat.WeaponFiredEvent;
import org.fogofwarlabs.sc4j.engine.content.property.ReferenceProperty;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.economy.ResourcesDeliveredEvent;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.event.Delivery;
import org.fogofwarlabs.sc4j.engine.event.PresentationEventBus;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitRemovedEvent;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitTypeChangedEvent;
import org.fogofwarlabs.sc4j.engine.order.OrderStartedEvent;
import org.fogofwarlabs.sc4j.engine.production.TransformationCompletedEvent;
import org.fogofwarlabs.sc4j.engine.production.TransformationStartedEvent;
import org.fogofwarlabs.sc4j.engine.projectile.ProjectileEndedEvent;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.content.SoundProperties;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeKind;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentedEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Plays the sounds of what happens in the world of a game, from its presentation events:
 * <ul>
 *     <li>a weapon that fires: its fire sound ({@link SoundProperties#FIRE_SOUND}) at the unit;</li>
 *     <li>a projectile that ends: the impact sound of its weapon ({@link SoundProperties#IMPACT_SOUND}) where it ends;</li>
 *     <li>a unit that dies: the death sound of its type ({@link SoundProperties#DEATH_SOUND}), for a unit of the viewed player also where
 *     the player sees nothing any more;</li>
 *     <li>a unit that loses hit points and lives: the hit sound of its type ({@link SoundProperties#HIT_SOUND});</li>
 *     <li>a unit that starts a mode switch or another order: the sound of the order ({@link SoundProperties#ORDER_SOUND});</li>
 *     <li>a unit that ends the mode switch of the order {@value #DEPLOY_ORDER}: {@link WorldSounds#TAP_ON} if its type captures a device
 *     ({@link DeviceProperties#CAPTURE}), {@link WorldSounds#SCRUBBER_ON} if its type clears smog
 *     ({@link DeviceProperties#CLEAR_RADIUS});</li>
 *     <li>a device that becomes its stopped type ({@link DeviceProperties#STOPPED}): {@link WorldSounds#STACK_STOP}; one that becomes its
 *     running type ({@link DeviceProperties#RUNNING}): {@link WorldSounds#STACK_START};</li>
 *     <li>a worker that delivers its load: {@link WorldSounds#DROP_OFF};</li>
 *     <li>an effect of the triggers of a custom map for everybody or for the viewed player: its sound where it shows.</li>
 * </ul>
 * The variant of a sound follows from the game time and the position and draws nothing from the game's random generator. What goes on for a
 * time, such as gathering, has the sounds of {@link WorkSoundListener}.
 */
public final class GameSoundListener {
    /**
     * The name of the order that unfolds a building of the Faber, in the pack's namespace.
     */
    public static final @NotNull String DEPLOY_ORDER = "deploy";

    private final @NotNull SmogfrontContent content;
    private final @NotNull Game game;
    private final @NotNull GameView view;

    private final @NotNull WorldSounds world;

    /**
     * Creates a {@link GameSoundListener} instance, which plays once it is subscribed ({@link #subscribe}).
     *
     * @param content the game's content
     * @param game    the game
     * @param view    the view of the game
     * @param world   plays the sounds of the world
     */
    public GameSoundListener(@NotNull SmogfrontContent content, @NotNull Game game, @NotNull GameView view, @NotNull WorldSounds world) {
        this.content = content;
        this.game    = game;
        this.view    = view;

        this.world = world;
    }

    /**
     * Finds the name of the sound a property gives a content type.
     */
    private @Nullable String findSound(@NotNull ContentType type, @NotNull ReferenceProperty<SoundType> property) {
        SoundType sound = this.content.findValue(type, property);

        return sound != null ? sound.getId().getName() : null;
    }


    /**
     * Subscribes the listener to the presentation events of the game.
     *
     * @param events the presentation events of the game
     */
    public void subscribe(@NotNull PresentationEventBus events) {
        events.addListener(WeaponFiredEvent.TYPE, this::playFire, Delivery.PREDICTED);
        events.addListener(ProjectileEndedEvent.TYPE, this::playImpact, Delivery.PREDICTED);
        events.addListener(UnitRemovedEvent.TYPE, this::playDeath, Delivery.PREDICTED);
        events.addListener(UnitDamagedEvent.TYPE, this::playHit, Delivery.PREDICTED);
        events.addListener(TransformationStartedEvent.TYPE, this::playSwitch, Delivery.PREDICTED);
        events.addListener(TransformationCompletedEvent.TYPE, this::playUnfolded, Delivery.PREDICTED);
        events.addListener(OrderStartedEvent.TYPE, this::playOrder, Delivery.PREDICTED);
        events.addListener(UnitTypeChangedEvent.TYPE, this::playDevice, Delivery.PREDICTED);
        events.addListener(ResourcesDeliveredEvent.TYPE, this::playDelivery, Delivery.PREDICTED);
        events.addListener(TriggerPresentedEvent.TYPE, this::playEffect, Delivery.PREDICTED);
    }

    private void playFire(@NotNull WeaponFiredEvent event) {
        WeaponType weapon = event.getMount().getWeapon();

        if (weapon != null) {
            this.play(event.getAttackerUnit(), this.findSound(weapon, SoundProperties.FIRE_SOUND), WorldSoundKind.FIRE);
        }
    }

    private void playImpact(@NotNull ProjectileEndedEvent event) {
        WeaponType weapon = event.getCredit().findWeapon();

        if (weapon != null) {
            this.play(this.findSound(weapon, SoundProperties.IMPACT_SOUND), WorldSoundKind.IMPACT, event.getX(), event.getY(), false);
        }
    }

    private void playDeath(@NotNull UnitRemovedEvent event) {
        UnitView unit = this.view.getUnitView(event.getUnit());
        UnitType type = unit.findType();

        if (type != null && event.getCause().isDeath()) {
            this.play(this.findSound(type, SoundProperties.DEATH_SOUND), WorldSoundKind.DEATH, unit.getX(), unit.getY(),
                      unit.findOwner() == this.view.findViewedPlayer());
        }
    }

    private void playHit(@NotNull UnitDamagedEvent event) {
        UnitType type = event.getTargetUnit().findType();

        if (type != null && event.getDamage() > 0 && !event.isLethal()) {
            this.play(event.getTargetUnit(), this.findSound(type, SoundProperties.HIT_SOUND), WorldSoundKind.HIT);
        }
    }

    private void playSwitch(@NotNull TransformationStartedEvent event) {
        OrderType order = ModeUtils.findOrder(this.game, event.getTransformation());

        if (order != null) {
            this.play(event.getUnit(), this.findSound(order, SoundProperties.ORDER_SOUND), WorldSoundKind.MECHANISM);
        }
    }

    private void playOrder(@NotNull OrderStartedEvent event) {
        OrderType order = event.getOrderType();

        if (ModeUtils.getKind(this.game, order) == ModeKind.NONE) {
            this.play(event.getUnit(), this.findSound(order, SoundProperties.ORDER_SOUND), WorldSoundKind.MECHANISM);
        }
    }

    private void playUnfolded(@NotNull TransformationCompletedEvent event) {
        OrderType order = ModeUtils.findOrder(this.game, event.getTransformation());
        UnitType type = event.getTransformation().getTarget();
        Integer clearRadius = this.content.findValue(type, DeviceProperties.CLEAR_RADIUS);

        if (order == null || !order.getId().getName().equals(DEPLOY_ORDER)) {
            return;
        }

        if (this.content.findValue(type, DeviceProperties.CAPTURE) != null) {
            this.play(event.getUnit(), WorldSounds.TAP_ON, WorldSoundKind.MECHANISM);
        } else if (clearRadius != null && clearRadius > 0) {
            this.play(event.getUnit(), WorldSounds.SCRUBBER_ON, WorldSoundKind.MECHANISM);
        }
    }

    private void playDevice(@NotNull UnitTypeChangedEvent event) {
        UnitType previous = event.findPreviousType();
        UnitType type = event.getUnit().findType();

        if (previous == null || type == null) {
            return;
        }

        if (this.content.findValue(previous, DeviceProperties.STOPPED) == type) {
            this.play(event.getUnit(), WorldSounds.STACK_STOP, WorldSoundKind.MECHANISM);
        } else if (this.content.findValue(previous, DeviceProperties.RUNNING) == type) {
            this.play(event.getUnit(), WorldSounds.STACK_START, WorldSoundKind.MECHANISM);
        }
    }

    private void playDelivery(@NotNull ResourcesDeliveredEvent event) {
        this.play(event.getWorker(), WorldSounds.DROP_OFF, WorldSoundKind.WORK);
    }

    private void playEffect(@NotNull TriggerPresentedEvent event) {
        SoundType sound = event.getSound();

        if (event.getKind() == TriggerPresentedEvent.Kind.EFFECT && sound != null &&
            (event.getPlayer() == null || event.getPlayer() == this.view.findViewedPlayer())) {
            this.play(sound.getId().getName(), WorldSoundKind.IMPACT, event.getX(), event.getY(), false);
        }
    }

    /**
     * Plays a sound at a unit where the viewed player sees it; a unit that left the game plays none.
     */
    private void play(@NotNull Unit unit, @Nullable String name, @NotNull WorldSoundKind kind) {
        UnitView shown = this.view.getUnitView(unit);

        if (shown.findType() != null) {
            this.play(name, kind, shown.getX(), shown.getY(), false);
        }
    }

    /**
     * Asks the sounds of the world for a sound at a map position; with {@code heard} it also plays where the viewed player does not see.
     */
    private void play(@Nullable String name, @NotNull WorldSoundKind kind, int x, int y, boolean heard) {
        if (name != null) {
            this.world.request(name, kind, x, y, WorldSounds.getSeed(this.view.getGameTime(), x, y), heard);
        }
    }
}
