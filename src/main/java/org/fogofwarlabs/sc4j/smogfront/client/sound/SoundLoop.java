package org.fogofwarlabs.sc4j.smogfront.client.sound;

import org.fogofwarlabs.sc4j.engine.client.audio.AudioBus;
import org.fogofwarlabs.sc4j.engine.client.audio.AudioMixer;
import org.fogofwarlabs.sc4j.engine.client.audio.MusicChannel;
import org.fogofwarlabs.sc4j.engine.resource.audio.SoundClip;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.Executor;

/**
 * Plays one sound of the pack again and again on a bus while its gain is above silence. The loop starts when its gain rises above
 * {@value SoundMix#LOOP_SILENT_GAIN} and stops when it falls to it; a loop has no stereo position.
 */
public final class SoundLoop implements AutoCloseable {
    private final @NotNull AudioMixer mixer;
    private final @NotNull MusicChannel channel;
    private final @NotNull SoundClip clip;

    private boolean playing;

    /**
     * Creates a {@link SoundLoop} instance that does not play yet.
     *
     * @param mixer   the client's audio mixer
     * @param bus     the bus the loop plays on
     * @param decoder the decoder of the loop's channel, which a loop of decoded samples does not use
     * @param clip    the samples of the loop
     */
    SoundLoop(@NotNull AudioMixer mixer, @NotNull AudioBus bus, @NotNull Executor decoder, @NotNull SoundClip clip) {
        this.mixer   = mixer;
        this.channel = mixer.createMusicChannel(bus, decoder);
        this.clip    = clip;

        this.playing = false;
    }

    /**
     * @return {@code true} if the loop plays, {@code false} otherwise
     */
    public boolean isPlaying() {
        return this.playing;
    }

    /**
     * @return the gain of the loop under its bus
     */
    public float getGain() {
        return this.playing ? this.channel.getGain() : 0;
    }

    /**
     * Sets the gain of the loop under its bus: starts the loop when the gain rises above {@value SoundMix#LOOP_SILENT_GAIN} and stops it when
     * the gain falls to it.
     *
     * @param gain the linear gain
     * @throws IllegalStateException if a device operation fails
     */
    public void setGain(float gain) {
        if (gain <= SoundMix.LOOP_SILENT_GAIN) {
            this.stop();

            return;
        }

        this.channel.setGain(gain);

        if (!this.playing) {
            this.channel.play(this.mixer.createBuffer(this.clip), true);

            this.playing = true;
        }
    }

    /**
     * Stops the loop.
     *
     * @throws IllegalStateException if a device operation fails
     */
    public void stop() {
        if (!this.playing) {
            return;
        }

        this.playing = false;

        this.channel.stop();
    }


    /**
     * Disposes resources: stops the loop and releases its voice.
     */
    @Override
    public void close() {
        this.playing = false;

        this.channel.close();
    }
}
