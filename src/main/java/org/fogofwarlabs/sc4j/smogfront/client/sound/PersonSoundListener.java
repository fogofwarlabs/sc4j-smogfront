package org.fogofwarlabs.sc4j.smogfront.client.sound;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewJumps;
import org.fogofwarlabs.sc4j.engine.client.command.CommandIssuer;
import org.fogofwarlabs.sc4j.engine.client.game.GameScreen;
import org.fogofwarlabs.sc4j.engine.client.hud.MessageDisplay;
import org.fogofwarlabs.sc4j.engine.client.hud.MinimapDisplay;
import org.fogofwarlabs.sc4j.engine.client.hud.MinimapPingKind;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.combat.UnitDamagedEvent;
import org.fogofwarlabs.sc4j.engine.command.CommandType;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.event.Delivery;
import org.fogofwarlabs.sc4j.engine.event.PresentationEventBus;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerRelations;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitCompletedEvent;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitOwnerChangedEvent;
import org.fogofwarlabs.sc4j.engine.order.OrderStartedEvent;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ResearchCompletedEvent;
import org.fogofwarlabs.sc4j.engine.production.UnitProducedEvent;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells the person at this machine what happens to its units, from the presentation events of the game:
 * <ul>
 *     <li>a unit of the person that is complete, the marks abilities put down not counted: {@link SmogfrontSounds#BUILDING_DONE} for a
 *     structure, {@link SmogfrontSounds#UNIT_DONE} for any other unit, with a message; so is a complete unit that the person becomes the
 *     owner of;</li>
 *     <li>a completed research: {@link SmogfrontSounds#RESEARCH_DONE} with a message;</li>
 *     <li>a complete unit that loses hit points and lives is under attack, unless the person or an ally did it:
 *     {@link SmogfrontSounds#UNDER_ATTACK} with a message at most once per {@value SoundMix#ATTACK_ALERT_TICKS} ticks, which pings the
 *     minimap where the unit stands;</li>
 *     <li>a unit that starts the build order: {@link SmogfrontSounds#PLACE_BUILDING};</li>
 *     <li>a rally point the person sets: {@link SmogfrontSounds#RALLY_SET}.</li>
 * </ul>
 * The place of a unit that is complete, of a completed research and of an attack is kept as the last alert of the view jumps
 * ({@link ViewJumps#storeAlert}).
 */
public final class PersonSoundListener implements CommandIssuer.Listener {
    /**
     * The colour of the minimap ping of an attack, packed {@code 0xRRGGBBAA}.
     */
    public static final int ATTACK_PING_COLOR = 0xFF4020FF;
    /**
     * The kind of the minimap ping of an attack, drawn in {@link #ATTACK_PING_COLOR}.
     */
    public static final @NotNull MinimapPingKind ATTACK_PING = MinimapPingKind.of("attack", ATTACK_PING_COLOR);

    private static final int NO_ATTACK = -SoundMix.ATTACK_ALERT_TICKS;

    private final @NotNull SmogfrontSounds sounds;
    private final @NotNull SmogfrontContent content;
    private final @NotNull GameTexts texts;

    private final @NotNull Player person;
    private final @NotNull GameView view;
    private final @NotNull TypeTable<UnitType> unitTypes;
    private final @NotNull PlayerRelations relations;

    private final boolean customMap;
    private final boolean economyShown;

    private final @NotNull GameScreen screen;
    private final @NotNull ViewJumps jumps;

    private int lastAttackTime;
    private boolean alerted;

    /**
     * Creates a {@link PersonSoundListener} instance, which tells what happens once it is subscribed ({@link #subscribe}) and added to the
     * issuer of the screen.
     *
     * @param sounds  the sounds of the game
     * @param content the game's content
     * @param texts   the game's texts
     * @param game    the game
     * @param person  the player of the person at this machine
     * @param view    the view of the game
     * @param screen  the game's screen, whose HUD shows the messages and the pings
     * @param jumps   the view jumps of the screen's camera, which keep the place of the last alert
     */
    public PersonSoundListener(@NotNull SmogfrontSounds sounds, @NotNull SmogfrontContent content, @NotNull GameTexts texts,
                               @NotNull Game game, @NotNull Player person, @NotNull GameView view,
                               @NotNull GameScreen screen, @NotNull ViewJumps jumps) {
        CustomMapData customMap = CustomMapUtils.findData(game);

        this.sounds  = sounds;
        this.content = content;
        this.texts   = texts;

        this.person    = person;
        this.view      = view;
        this.unitTypes = game.getContent().getTable(UnitType.KIND);
        this.relations = game.getRelations();

        this.customMap    = customMap != null && customMap.isCustom();
        this.economyShown = customMap == null || customMap.getInfo().isEconomyShown();

        this.screen = screen;
        this.jumps  = jumps;

        this.lastAttackTime = NO_ATTACK;
        this.alerted        = false;
    }

    /**
     * @return {@code true} if an alert has kept its place as the last alert of the view jumps, {@code false} otherwise
     */
    public boolean hasAlert() {
        return this.alerted;
    }


    /**
     * Subscribes the listener to the presentation events of the game.
     *
     * @param events the presentation events of the game
     */
    public void subscribe(@NotNull PresentationEventBus events) {
        events.addListener(UnitCompletedEvent.TYPE, event -> this.notifyComplete(event.getUnit()), Delivery.CONFIRMED);
        events.addListener(UnitProducedEvent.TYPE, event -> this.notifyProduced(event.getUnit()), Delivery.CONFIRMED);
        events.addListener(UnitOwnerChangedEvent.TYPE, this::notifyTaken, Delivery.CONFIRMED);
        events.addListener(ResearchCompletedEvent.TYPE, this::notifyResearch, Delivery.CONFIRMED);
        events.addListener(UnitDamagedEvent.TYPE, this::notifyAttack, Delivery.CONFIRMED);
        events.addListener(OrderStartedEvent.TYPE, this::playPlacement, Delivery.CONFIRMED);
    }

    /**
     * Called when the issuer submitted a command of its player to the command receiver.
     * <p>
     * Plays the sound of a rally point.
     *
     * @param <C>     the command class
     * @param type    the command type
     * @param command the command
     */
    @Override
    public <C> void onCommandSubmitted(@NotNull CommandType<C> type, @NotNull C command) {
        if (type == this.content.getCommands().getRallyCommand()) {
            this.sounds.playInterface(SmogfrontSounds.RALLY_SET);
        }
    }

    /**
     * Announces a unit that is complete. In a custom map triggers create units too, so a unit that is no structure is announced there by
     * {@link #notifyProduced}.
     */
    private void notifyComplete(@NotNull Unit unit) {
        UnitType type = unit.findType();

        if (!this.customMap || type != null && this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE)) {
            this.notifyDone(unit);
        }
    }

    private void notifyProduced(@NotNull Unit unit) {
        UnitType type = unit.findType();

        if (this.customMap && type != null && !this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE)) {
            this.notifyDone(unit);
        }
    }

    private void notifyTaken(@NotNull UnitOwnerChangedEvent event) {
        if (event.getUnit().isComplete()) {
            this.notifyDone(event.getUnit());
        }
    }

    private void notifyDone(@NotNull Unit unit) {
        UnitType type = unit.findType();

        if (!this.economyShown || type == null || unit.findOwner() != this.person ||
            this.unitTypes.has(UnitProperties.TAGS, type, this.content.getMarkerTag())) {
            return;
        }

        String name = this.texts.getName(type);

        if (this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE)) {
            this.alert(unit, SmogfrontSounds.BUILDING_DONE, this.texts.format(GameText.ALERT_BUILDING_COMPLETE, name));
        } else {
            this.alert(unit, SmogfrontSounds.UNIT_DONE, this.texts.format(GameText.ALERT_UNIT_READY, name));
        }
    }

    private void notifyResearch(@NotNull ResearchCompletedEvent event) {
        if (this.economyShown && event.getPlayer() == this.person) {
            this.alert(event.getProducer(), SmogfrontSounds.RESEARCH_DONE, this.texts.get(GameText.ALERT_RESEARCH_COMPLETE));
        }
    }

    private void notifyAttack(@NotNull UnitDamagedEvent event) {
        Unit unit = event.getTargetUnit();
        MinimapDisplay minimap = this.screen.getHud().findMinimapDisplay();
        int time = this.view.getGameTime();

        if (unit.findOwner() != this.person || !unit.isComplete() || event.getDamage() <= 0 || event.isLethal() ||
            this.isFriendly(event.getCredit().findAttackerPlayer()) || Math.abs(time - this.lastAttackTime) < SoundMix.ATTACK_ALERT_TICKS) {
            return;
        }

        this.lastAttackTime = time;

        this.alert(unit, SmogfrontSounds.UNDER_ATTACK, this.texts.get(GameText.ALERT_UNDER_ATTACK));

        if (minimap != null) {
            minimap.addPing(this.view.getUnitView(unit).getX(), this.view.getUnitView(unit).getY(), ATTACK_PING);
        }
    }

    private boolean isFriendly(@Nullable Player attacker) {
        return attacker != null && (attacker == this.person || this.relations.isAlly(this.person, attacker));
    }

    private void playPlacement(@NotNull OrderStartedEvent event) {
        if (event.getUnit().findOwner() == this.person && event.getOrderType() == this.content.getOrders().getType(StandardOrder.BUILD)) {
            this.sounds.playInterface(SmogfrontSounds.PLACE_BUILDING);
        }
    }

    /**
     * Plays an alert with its message and keeps the place of its unit as the last alert.
     */
    private void alert(@NotNull Unit unit, @NotNull String sound, @NotNull String message) {
        UnitView shown = this.view.getUnitView(unit);
        MessageDisplay messages = this.screen.getHud().findMessageDisplay();

        this.sounds.playAlert(sound);

        if (messages != null) {
            messages.addMessage(message);
        }

        this.jumps.storeAlert(shown.getX(), shown.getY());
        this.alerted = true;
    }
}
