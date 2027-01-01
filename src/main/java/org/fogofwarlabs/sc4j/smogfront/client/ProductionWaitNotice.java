package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.hud.HudText;
import org.fogofwarlabs.sc4j.engine.client.hud.HudTexts;
import org.fogofwarlabs.sc4j.engine.client.hud.MessageDisplay;
import org.fogofwarlabs.sc4j.engine.client.view.ContentNames;
import org.fogofwarlabs.sc4j.engine.event.PresentationListener;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ProductionWaitStartedEvent;
import org.fogofwarlabs.sc4j.smogfront.client.sound.SmogfrontSounds;
import org.jetbrains.annotations.NotNull;

/**
 * Tells the person that a producer of the person starts waiting with its front queue entry, for example for supply: a message line with the
 * reason and the sound of a refusal, for at most one producer per frame.
 */
public final class ProductionWaitNotice implements PresentationListener<ProductionWaitStartedEvent> {
    private final @NotNull Player person;

    private final @NotNull MessageDisplay messages;
    private final @NotNull HudTexts texts;
    private final @NotNull ContentNames names;
    private final @NotNull SmogfrontSounds sounds;

    private boolean told;

    /**
     * Creates a {@link ProductionWaitNotice} instance.
     *
     * @param person   the person's player
     * @param messages the message lines
     * @param texts    the texts of the HUD
     * @param names    the names of the content in the message
     * @param sounds   the sounds of the game
     */
    public ProductionWaitNotice(@NotNull Player person, @NotNull MessageDisplay messages, @NotNull HudTexts texts, @NotNull ContentNames names,
                                @NotNull SmogfrontSounds sounds) {
        this.person = person;

        this.messages = messages;
        this.texts    = texts;
        this.names    = names;
        this.sounds   = sounds;

        this.told = false;
    }


    /**
     * Begins a frame, in which the next wait is told again.
     */
    public void update() {
        this.told = false;
    }

    /**
     * Called at a play step with an event of a tick that ran.
     * <p>
     * Shows the reason of the wait and plays the refusal.
     *
     * @param event the event
     */
    @Override
    public void onEvent(@NotNull ProductionWaitStartedEvent event) {
        if (this.told || event.getProducer().findOwner() != this.person) {
            return;
        }

        this.told = true;

        this.messages.addMessage(this.texts.format(HudText.MESSAGE, this.texts.describe(event.getVerdict(), this.names)));
        this.sounds.playInterface(SmogfrontSounds.REFUSE);
    }
}
