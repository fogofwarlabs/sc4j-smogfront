package org.fogofwarlabs.sc4j.smogfront.client.sound;

import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.combat.UnitDamagedEvent;
import org.fogofwarlabs.sc4j.engine.combat.WeaponFiredEvent;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.event.Delivery;
import org.fogofwarlabs.sc4j.engine.event.PresentationEventBus;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Tells whether the units of a game are in a fight, for the game's music, from the presentation events of the game. A unit fights for
 * {@value SoundMix#FIGHT_TICKS} ticks after it fired a weapon or lost hit points and lived. For a person, {@value SoundMix#BATTLE_UNITS} units
 * of the person that fight at a time are a fight, and the units of the other players do not count; without a person,
 * {@value SoundMix#VIEWED_BATTLE_UNITS} units of any players are.
 */
public final class FightWatch {
    private final @Nullable Player person;
    private final int fightUnits;

    private final @NotNull GameView view;

    private final @NotNull Map<@NotNull Unit, @NotNull Integer> fights;

    /**
     * Creates a {@link FightWatch} instance without a fight, which sees the fights once it is subscribed ({@link #subscribe}).
     *
     * @param person the player whose units the watch counts, or {@code null} to count the units of every player
     * @param view   the view of the game
     */
    public FightWatch(@Nullable Player person, @NotNull GameView view) {
        this.person     = person;
        this.fightUnits = person != null ? SoundMix.BATTLE_UNITS : SoundMix.VIEWED_BATTLE_UNITS;

        this.view = view;

        this.fights = new IdentityHashMap<>();
    }

    /**
     * @return {@code true} if enough units fought within the last {@value SoundMix#FIGHT_TICKS} ticks, {@code false} otherwise
     */
    public boolean isFighting() {
        int time = this.view.getGameTime();
        int count = 0;

        for (int fought : this.fights.values()) {
            if (fought <= time && time - fought < SoundMix.FIGHT_TICKS) {
                count++;
            }
        }

        return count >= this.fightUnits;
    }


    /**
     * Subscribes the watch to the presentation events of the game.
     *
     * @param events the presentation events of the game
     */
    public void subscribe(@NotNull PresentationEventBus events) {
        events.addListener(WeaponFiredEvent.TYPE, event -> this.addFight(event.getAttackerUnit()), Delivery.PREDICTED);
        events.addListener(UnitDamagedEvent.TYPE, this::addHit, Delivery.PREDICTED);
    }

    private void addHit(@NotNull UnitDamagedEvent event) {
        if (event.getDamage() > 0 && !event.isLethal()) {
            this.addFight(event.getTargetUnit());
        }
    }

    private void addFight(@NotNull Unit unit) {
        if (this.person == null || unit.findOwner() == this.person) {
            this.fights.put(unit, this.view.getGameTime());
        }
    }
}
