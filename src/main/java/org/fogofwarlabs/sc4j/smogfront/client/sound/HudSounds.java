package org.fogofwarlabs.sc4j.smogfront.client.sound;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.client.hud.HudListener;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Plays the interface sounds of a game screen's HUD: {@link SmogfrontSounds#CLICK} for a pressed button and {@link SmogfrontSounds#REFUSE}
 * for a refused action. A selection the screen reports plays nothing; the owner of the screen plays the sound of a changed selection
 * ({@link #playSelection}).
 */
public final class HudSounds implements HudListener {
    private final @NotNull SmogfrontSounds sounds;
    private final @NotNull TypeTable<UnitType> unitTypes;

    /**
     * Creates a {@link HudSounds} instance.
     *
     * @param sounds    the sounds of the game
     * @param unitTypes the unit type table of the game the screen shows
     */
    public HudSounds(@NotNull SmogfrontSounds sounds, @NotNull TypeTable<UnitType> unitTypes) {
        this.sounds    = sounds;
        this.unitTypes = unitTypes;
    }

    /**
     * Plays the sound of a selection by its first unit: {@link SmogfrontSounds#SELECT_BUILDING} for a structure,
     * {@link SmogfrontSounds#SELECT_UNIT} for any other unit, and nothing for no unit.
     *
     * @param units the selected units in selection order
     */
    public void playSelection(@NotNull List<@NotNull Unit> units) {
        UnitType type = units.isEmpty() ? null : units.getFirst().findType();

        if (type != null) {
            boolean structure = this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE);

            this.sounds.playInterface(structure ? SmogfrontSounds.SELECT_BUILDING : SmogfrontSounds.SELECT_UNIT);
        }
    }


    /**
     * Called when a press on a HUD button runs it: a command card button or a queue slot.
     * <p>
     * Plays the click.
     */
    @Override
    public void onButtonPressed() {
        this.sounds.playInterface(SmogfrontSounds.CLICK);
    }

    /**
     * Called when an action the player runs by a button or a hotkey is refused.
     * <p>
     * Plays the refusal.
     *
     * @param refusal the refused verdict of the game's rules
     * @param message the refusal as a short message line in the HUD's locale, for example {@code Not enough Gold.}
     */
    @Override
    public void onCommandRefused(@NotNull ActionVerdict refusal, @NotNull String message) {
        this.sounds.playInterface(SmogfrontSounds.REFUSE);
    }
}
