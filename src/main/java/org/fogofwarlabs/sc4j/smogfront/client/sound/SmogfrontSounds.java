package org.fogofwarlabs.sc4j.smogfront.client.sound;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.app.SettingVolume;
import org.fogofwarlabs.sc4j.engine.client.audio.*;
import org.fogofwarlabs.sc4j.engine.client.ui.LayerController;
import org.fogofwarlabs.sc4j.engine.content.type.SoundType;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.audio.SoundClip;
import org.fogofwarlabs.sc4j.engine.resource.audio.SoundCodecs;
import org.fogofwarlabs.sc4j.engine.resource.pack.PackAssets;
import org.fogofwarlabs.sc4j.manifest.settings.value.SettingValues;
import org.fogofwarlabs.sc4j.smogfront.client.menu.SmogfrontOptions;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plays the sounds of the game's pack. A sound has a name: the id of one pack sound, or the common part of the ids of its variants
 * {@code <name>-1}, {@code <name>-2} and so on, of which one plays. The pack sounds whose id ends with {@value #LOOP_SUFFIX}, or with it and a
 * number, are loops ({@link #createLoop}).
 * <p>
 * The sounds play on three buses under the sound volume of the engine settings: the sounds of the world, the interface sounds and alerts,
 * which follow the interface volume of the game's options ({@link SmogfrontOptions#INTERFACE_VOLUME}), and the ambience, which follows the
 * ambience volume ({@link SmogfrontOptions#AMBIENCE_VOLUME}). The world has {@value SoundMix#WORLD_CHANNELS} channels, where a sound takes a
 * free channel or that of a sound of lower priority; the interface has {@value SoundMix#INTERFACE_CHANNELS} and the alerts
 * {@value SoundMix#ALERT_CHANNELS}, where the oldest sound gives way. The gains are those of the game's mix ({@link SoundMix}). The buffers
 * stay uploaded until the sounds are closed.
 */
public final class SmogfrontSounds implements AutoCloseable {
    /**
     * The sound of a pressed button.
     */
    public static final @NotNull String CLICK = "interface/click";
    /**
     * The sound of a menu button under the pointer, played quietly.
     */
    public static final @NotNull String HOVER = "interface/hover";
    /**
     * The sound of a refused action.
     */
    public static final @NotNull String REFUSE = "interface/refuse";
    /**
     * The sound of a building that got its site.
     */
    public static final @NotNull String PLACE_BUILDING = "interface/place-building";
    /**
     * The sound of a selected unit.
     */
    public static final @NotNull String SELECT_UNIT = "interface/select-unit";
    /**
     * The sound of a selected building.
     */
    public static final @NotNull String SELECT_BUILDING = "interface/select-building";
    /**
     * The sound of a set rally point.
     */
    public static final @NotNull String RALLY_SET = "interface/rally-set";
    /**
     * The sound of an opened menu.
     */
    public static final @NotNull String MENU_OPEN = "interface/menu-open";

    /**
     * The alert of a trained unit.
     */
    public static final @NotNull String UNIT_DONE = "interface/unit-done";
    /**
     * The alert of a finished building.
     */
    public static final @NotNull String BUILDING_DONE = "interface/building-done";
    /**
     * The alert of a finished research.
     */
    public static final @NotNull String RESEARCH_DONE = "interface/research-done";
    /**
     * The alert of a unit or building that takes damage.
     */
    public static final @NotNull String UNDER_ATTACK = "interface/under-attack";
    /**
     * The sting of a won game.
     */
    public static final @NotNull String VICTORY = "interface/victory";
    /**
     * The sting of a lost game.
     */
    public static final @NotNull String DEFEAT = "interface/defeat";

    /**
     * The loop of the wind, the ambience of a running game.
     */
    public static final @NotNull String WIND_LOOP = "ambience/wind-loop";

    /**
     * The end of the id of a pack sound that is a loop, before the number of a numbered loop.
     */
    public static final @NotNull String LOOP_SUFFIX = "-loop";

    private static final char VARIANT_SEPARATOR = '-';

    private static final int HIGHEST_PRIORITY = 8;
    private static final int INTERFACE_PRIORITY = 1;

    private static final float CENTER = 0;

    /**
     * Opens the sounds of the game: creates the buses and the channels, binds the interface and ambience buses to the volumes of the run's
     * options, and uploads every pack sound that is no loop.
     *
     * @param client  the client
     * @param content the game's content with its pack
     * @return the created {@link SmogfrontSounds} instance, closed by the caller
     * @throws IOException if a pack sound cannot be read or a sound type of the content has no pack sound
     */
    public static @NotNull SmogfrontSounds open(@NotNull SceneClient client, @NotNull SmogfrontContent content) throws IOException {
        SoundClip wind = client.getPlatform().getSoundCodecs().decode(content.getPack().load(ResourceTypes.SOUND, ResourceKey.of(WIND_LOOP)));
        SmogfrontSounds sounds = new SmogfrontSounds(client, content.getPack(), wind);

        try {
            sounds.load(content);
        } catch (IOException | RuntimeException exception) {
            IgnoreException.execute(
                    sounds::close
            );

            throw exception;
        }

        return sounds;
    }

    /**
     * Finds the name of the sound a pack sound is a variant of: the id without its last {@code -<number>}.
     *
     * @param id the id of the pack sound
     * @return the name, or {@code null} if the id ends with no number
     */
    private static @Nullable String findVariantName(@NotNull String id) {
        int separator = id.lastIndexOf(VARIANT_SEPARATOR);

        if (separator <= 0 || separator == id.length() - 1) {
            return null;
        }

        for (int index = separator + 1; index < id.length(); index++) {
            if (!Character.isDigit(id.charAt(index))) {
                return null;
            }
        }

        return id.substring(0, separator);
    }


    private final @NotNull SceneClient client;
    private final @NotNull PackAssets pack;

    private final @NotNull AudioBus worldBus;
    private final @NotNull AudioBus interfaceBus;
    private final @NotNull AudioBus ambienceBus;

    private final @NotNull SoundChannels worldChannels;
    private final @NotNull SoundChannels interfaceChannels;
    private final @NotNull SoundChannels alertChannels;

    private final @NotNull SoundCue @NotNull [] cues;

    private final @NotNull List<@NotNull AudioBuffer> buffers;
    private final @NotNull Map<@NotNull String, @NotNull List<@NotNull AudioBuffer>> variants;
    private final @NotNull Map<@NotNull String, @NotNull SoundClip> loops;
    private final @NotNull Map<@NotNull String, @NotNull Integer> turns;

    private final @NotNull SoundLoop wind;

    private SmogfrontSounds(@NotNull SceneClient client, @NotNull PackAssets pack, @NotNull SoundClip wind) {
        AudioMixer mixer = client.getAudio();
        SettingValues options = client.getRun().getOptions();

        this.client = client;
        this.pack   = pack;

        this.worldBus     = mixer.createBus();
        this.interfaceBus = mixer.createBus();
        this.ambienceBus  = mixer.createBus();

        this.worldChannels     = mixer.createChannels(this.worldBus, SoundMix.WORLD_CHANNELS, new PriorityChannelPolicy());
        this.interfaceChannels = mixer.createChannels(this.interfaceBus, SoundMix.INTERFACE_CHANNELS, new OldestChannelPolicy());
        this.alertChannels     = mixer.createChannels(this.interfaceBus, SoundMix.ALERT_CHANNELS, new OldestChannelPolicy());

        this.cues = new SoundCue[HIGHEST_PRIORITY + 1];

        this.buffers  = new ArrayList<>();
        this.variants = new LinkedHashMap<>();
        this.loops    = new LinkedHashMap<>();
        this.turns    = new LinkedHashMap<>();

        for (int priority = 0; priority <= HIGHEST_PRIORITY; priority++) {
            this.cues[priority] = SoundCue.of(priority);
        }

        this.wind = new SoundLoop(mixer, this.ambienceBus, client.getWork().getBackground(), wind);

        client.bindVolume(this.interfaceBus, new SettingVolume(options, SmogfrontOptions.INTERFACE_VOLUME));
        client.bindVolume(this.ambienceBus, new SettingVolume(options, SmogfrontOptions.AMBIENCE_VOLUME));
    }

    /**
     * Uploads every pack sound that is no loop under its id and under the name it is a variant of, keeps the samples of the loops, and checks
     * that every sound type of the content has a pack sound.
     */
    private void load(@NotNull SmogfrontContent content) throws IOException {
        AudioMixer mixer = this.client.getAudio();
        SoundCodecs codecs = this.client.getPlatform().getSoundCodecs();

        for (ResourceKey key : this.pack.getKeys(ResourceTypes.SOUND)) {
            String id = key.getName();
            String variantName = findVariantName(id);
            SoundClip clip = codecs.decode(this.pack.load(ResourceTypes.SOUND, key));

            if (id.endsWith(LOOP_SUFFIX) || variantName != null && variantName.endsWith(LOOP_SUFFIX)) {
                this.loops.put(id, clip);

                continue;
            }

            AudioBuffer buffer = mixer.createBuffer(clip);

            this.buffers.add(buffer);
            this.variants.computeIfAbsent(id, name -> new ArrayList<>()).add(buffer);

            if (variantName != null) {
                this.variants.computeIfAbsent(variantName, name -> new ArrayList<>()).add(buffer);
            }
        }

        for (SoundType type : content.getSoundTypes()) {
            String name = type.getId().getName();

            if (!this.variants.containsKey(name) && !this.loops.containsKey(name)) {
                throw Exceptions.newIOException("The sound type {0} has no pack sound.", name);
            }
        }
    }

    /**
     * Plays an interface sound at the centre, {@link #HOVER} quietly. The variants of a sound play in turn.
     *
     * @param name the name of the sound, such as {@link #CLICK}
     * @return the playing sound, or {@code null} if the pack has no such sound
     * @throws IllegalStateException if a device operation fails
     */
    public @Nullable PlayingSound playInterface(@NotNull String name) {
        AudioBuffer buffer = this.findBuffer(name, this.takeTurn(name));

        if (buffer == null) {
            return null;
        }

        float gain = name.equals(HOVER) ? SoundMix.HOVER_GAIN : SoundMix.INTERFACE_GAIN;

        return this.interfaceChannels.play(this.cues[INTERFACE_PRIORITY], buffer, false, gain, CENTER);
    }

    /**
     * Plays an alert or a sting at the centre on the channels of the alerts, which the interface sounds do not take.
     *
     * @param name the name of the sound, such as {@link #UNDER_ATTACK}
     * @return the playing sound, or {@code null} if the pack has no such sound
     * @throws IllegalStateException if a device operation fails
     */
    public @Nullable PlayingSound playAlert(@NotNull String name) {
        AudioBuffer buffer = this.findBuffer(name, this.takeTurn(name));

        if (buffer == null) {
            return null;
        }

        return this.alertChannels.play(this.cues[INTERFACE_PRIORITY], buffer, false, SoundMix.ALERT_GAIN, CENTER);
    }

    /**
     * Plays a sound of the world on a free channel, or on that of a playing sound of lower priority.
     *
     * @param name     the name of the sound
     * @param variant  chooses the variant of the sound: the variant of the index {@code variant} modulo the number of variants plays
     * @param priority the priority of the sound from {@code 0} to {@value #HIGHEST_PRIORITY}
     * @param gain     the linear gain of the sound
     * @param pan      the stereo position from {@code -1} (left) to {@code 1} (right)
     * @return the playing sound, or {@code null} if the pack has no such sound or no channel took it
     * @throws IllegalStateException if a device operation fails
     */
    public @Nullable PlayingSound playWorld(@NotNull String name, int variant, int priority, float gain, float pan) {
        AudioBuffer buffer = this.findBuffer(name, variant);

        if (buffer == null) {
            return null;
        }

        return this.worldChannels.play(this.cues[Math.clamp(priority, 0, HIGHEST_PRIORITY)], buffer, false, gain, pan);
    }

    /**
     * Binds the interface sounds of a menu to the widgets of its layer: {@link #CLICK} for an activated widget and {@link #HOVER} for a widget
     * under the pointer.
     *
     * @param controller the controller of the menu's layer
     */
    public void bind(@NotNull LayerController controller) {
        controller.bindAll().onActivated(widget -> this.playInterface(CLICK)).onHovered(widget -> this.playInterface(HOVER));
    }

    private @Nullable AudioBuffer findBuffer(@NotNull String name, int variant) {
        List<AudioBuffer> found = this.variants.get(name);

        return found != null ? found.get(Math.floorMod(variant, found.size())) : null;
    }

    /**
     * Returns the turn of a sound and advances it, so that the variants of a sound play one after the other.
     */
    private int takeTurn(@NotNull String name) {
        int turn = this.turns.getOrDefault(name, 0);

        this.turns.put(name, turn + 1);

        return turn;
    }


    /**
     * Creates a loop of the world, silent until its gain is set.
     *
     * @param name the id of the pack sound of the loop, such as {@code mechanisms/construct-loop-1}
     * @return the created {@link SoundLoop} instance, closed by the caller
     * @throws IllegalArgumentException if the pack has no loop of the id
     */
    public @NotNull SoundLoop createLoop(@NotNull String name) {
        SoundClip clip = this.loops.get(name);

        if (clip == null) {
            throw Exceptions.newIllegalArgumentException("The pack has no sound loop {0}.", name);
        }

        return new SoundLoop(this.client.getAudio(), this.worldBus, this.client.getWork().getBackground(), clip);
    }

    /**
     * Starts the ambience of a running game, the loop of the wind.
     *
     * @throws IllegalStateException if a device operation fails
     */
    public void startAmbience() {
        this.wind.setGain(SoundMix.AMBIENCE_GAIN);
    }

    /**
     * Stops the ambience.
     *
     * @throws IllegalStateException if a device operation fails
     */
    public void stopAmbience() {
        this.wind.stop();
    }

    /**
     * Stops the sounds of the world that play.
     *
     * @throws IllegalStateException if a device operation fails
     */
    public void stopWorld() {
        this.worldChannels.stopAll();
    }


    /**
     * Disposes resources: stops the channels and the ambience, unbinds the buses from their volumes and releases the buffers.
     */
    @Override
    public void close() {
        IgnoreException.execute(
                this.wind::close,
                this.worldChannels::close,
                this.interfaceChannels::close,
                this.alertChannels::close,
                () -> this.client.unbindVolume(this.interfaceBus),
                () -> this.client.unbindVolume(this.ambienceBus)
        );

        for (AudioBuffer buffer : this.buffers) {
            buffer.release();
        }

        this.buffers.clear();
        this.variants.clear();
        this.loops.clear();
    }
}
