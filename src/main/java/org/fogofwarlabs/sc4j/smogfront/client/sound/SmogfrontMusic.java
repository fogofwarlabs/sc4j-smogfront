package org.fogofwarlabs.sc4j.smogfront.client.sound;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.base.log.Logger;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.app.SettingVolume;
import org.fogofwarlabs.sc4j.engine.client.audio.AudioBus;
import org.fogofwarlabs.sc4j.engine.client.audio.AudioMixer;
import org.fogofwarlabs.sc4j.engine.client.audio.MusicChannel;
import org.fogofwarlabs.sc4j.engine.client.audio.MusicPlayer;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.audio.EncodedSound;
import org.fogofwarlabs.sc4j.engine.resource.audio.SoundStream;
import org.fogofwarlabs.sc4j.engine.resource.pack.PackAssets;
import org.fogofwarlabs.sc4j.manifest.settings.EngineSettings;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Plays the music of the game from the raw files of its pack, each an Ogg Vorbis file. On the menus {@link #MENU} plays again and again
 * ({@link #startMenu}). In a game ({@link #startGame}) the tracks whose ids start with {@value #FIELD_PREFIX} play one after the other, in
 * an order shuffled for each game in which no track follows itself, with {@value SoundMix#MUSIC_GAP_MILLISECONDS} milliseconds of silence
 * between two tracks. While the units of the game fight ({@link #setFighting}), a track whose id starts with {@value #BATTLE_PREFIX} plays
 * again and again instead, for at least {@value SoundMix#BATTLE_HOLD_MILLISECONDS} milliseconds and until no fight was told for
 * {@value SoundMix#BATTLE_CALM_MILLISECONDS} milliseconds; then the next field track plays.
 * <p>
 * A track gives way to another once the other is read: it fades out over {@value SoundMix#MUSIC_FADE_MILLISECONDS} milliseconds while the
 * other fades in over the same time, and the next change waits for these fades. The tracks play on two engine music players
 * ({@link MusicPlayer}), each with its own bus, at {@link SoundMix#MUSIC_GAIN} under the music volume and the sound volume of the engine
 * settings ({@link EngineSettings#MUSIC_VOLUME}), and at {@link SoundMix#MUSIC_LOWERED_LEVEL} of that while the music is lowered
 * ({@link #setLowered}). A silent music volume stops the music, which starts again when the volume rises.
 * <p>
 * The file of a track is read on the background lane of the client's work when the track is about to play, and the same lane decodes the track
 * in parts while it plays ({@link SoundStream}); no track is kept. A track that cannot be read or opened is logged once and left out from then
 * on; a track whose decoding fails while it plays ends there.
 * <p>
 * The order of the tracks comes from a random generator of the music's own. {@link #update} runs the music once per frame.
 */
public final class SmogfrontMusic implements AutoCloseable {
    /**
     * The id of the track of the menus.
     */
    public static final @NotNull String MENU = "music/menu";
    /**
     * The start of the ids of the tracks of a game without a fight.
     */
    public static final @NotNull String FIELD_PREFIX = "music/field-";
    /**
     * The start of the ids of the tracks of a fight.
     */
    public static final @NotNull String BATTLE_PREFIX = "music/battle-";

    private static final @NotNull Logger LOGGER = Logger.of(SmogfrontMusic.class);

    private static final @NotNull String TASK = "music";

    private static final int DECK_COUNT = 2;
    private static final long FADE_PERIOD_MILLISECONDS = 20;
    private static final float FADE_STEP = (float) FADE_PERIOD_MILLISECONDS / SoundMix.MUSIC_FADE_MILLISECONDS;

    /**
     * A time long before every client time.
     */
    private static final long NEVER = Long.MIN_VALUE / 2;

    /**
     * Names what the music plays.
     */
    private enum Program {
        /**
         * No music.
         */
        NONE,
        /**
         * The track of the menus.
         */
        MENU,
        /**
         * The field tracks and the battle tracks of a game.
         */
        GAME
    }

    /**
     * Gives the tracks of one kind in a shuffled order in which no track follows itself.
     */
    private static final class Rotation {
        private final @NotNull List<@NotNull ResourceKey> tracks;
        private final @NotNull Random random;

        private final @NotNull List<@NotNull ResourceKey> order;
        private @Nullable ResourceKey last;

        private Rotation(@NotNull List<@NotNull ResourceKey> tracks, @NotNull Random random) {
            this.tracks = tracks;
            this.random = random;

            this.order = new ArrayList<>();
            this.last  = null;
        }

        /**
         * Drops the rest of the order, so that the next track starts a new one.
         */
        private void shuffle() {
            this.order.clear();
        }

        /**
         * Takes the next track of the order; a used up order is shuffled again, with the track taken last not at its start.
         *
         * @return the track, or {@code null} if the rotation has none
         */
        private @Nullable ResourceKey take() {
            if (this.order.isEmpty()) {
                this.order.addAll(this.tracks);
                Collections.shuffle(this.order, this.random);

                if (this.order.size() > 1 && this.order.getFirst().equals(this.last)) {
                    Collections.swap(this.order, 0, this.order.size() - 1);
                }
            }

            if (this.order.isEmpty()) {
                return null;
            }

            this.last = this.order.removeFirst();

            return this.last;
        }

        private void remove(@NotNull ResourceKey track) {
            this.tracks.remove(track);
            this.order.remove(track);
        }
    }

    private final @NotNull SceneClient client;
    private final @NotNull PackAssets pack;
    private final @NotNull SettingVolume volume;

    private final @NotNull MusicPlayer @NotNull [] decks;
    private int deckIndex;

    private final @NotNull ResourceKey menuTrack;
    private final @NotNull Rotation fieldTracks;
    private final @NotNull Rotation battleTracks;
    private final @NotNull Set<@NotNull ResourceKey> broken;

    private @NotNull Program program;
    private boolean fighting;
    private boolean battle;
    private long battleTime;
    private long fightTime;
    private long gapEnd;

    private @Nullable ResourceKey target;
    private boolean targetLooping;

    private @Nullable ResourceKey track;
    private boolean looping;
    private boolean started;
    private @Nullable CompletableFuture<EncodedSound> loading;
    private long fadeTime;

    /**
     * Creates a {@link SmogfrontMusic} instance that plays nothing: creates the two players with their buses and channels, which follow the
     * music volume of the run's engine settings, and finds the field tracks and the battle tracks of the pack.
     *
     * @param client the client
     * @param pack   the game's pack
     * @throws IllegalStateException if the client's audio mixer is closed
     */
    public SmogfrontMusic(@NotNull SceneClient client, @NotNull PackAssets pack) {
        AudioMixer mixer = client.getAudio();
        Random random = new Random();
        List<ResourceKey> field = new ArrayList<>();
        List<ResourceKey> battles = new ArrayList<>();

        for (ResourceKey key : pack.getKeys(ResourceTypes.FILE)) {
            if (key.getName().startsWith(FIELD_PREFIX)) {
                field.add(key);
            } else if (key.getName().startsWith(BATTLE_PREFIX)) {
                battles.add(key);
            }
        }

        this.client = client;
        this.pack   = pack;
        this.volume = new SettingVolume(client.getRun().getContext().getSettings(), EngineSettings.MUSIC_VOLUME);

        this.decks     = new MusicPlayer[DECK_COUNT];
        this.deckIndex = 0;

        this.menuTrack    = ResourceKey.of(MENU);
        this.fieldTracks  = new Rotation(field, random);
        this.battleTracks = new Rotation(battles, random);
        this.broken       = new HashSet<>();

        this.program    = Program.NONE;
        this.fighting   = false;
        this.battle     = false;
        this.battleTime = 0;
        this.fightTime  = 0;
        this.gapEnd     = 0;

        this.target        = null;
        this.targetLooping = false;

        this.track    = null;
        this.looping  = false;
        this.started  = false;
        this.loading  = null;
        this.fadeTime = NEVER;

        for (int index = 0; index < DECK_COUNT; index++) {
            AudioBus bus = mixer.createBus();
            MusicChannel channel = mixer.createMusicChannel(bus, client.getWork().getBackground());

            channel.setGain(SoundMix.MUSIC_GAIN);

            this.decks[index] = new MusicPlayer(channel, bus, SoundMix.MUSIC_LOWERED_LEVEL, FADE_STEP, FADE_STEP, FADE_PERIOD_MILLISECONDS);
            this.decks[index].setVolumeSource(this.volume);
        }
    }

    /**
     * Tells the music whether the units of the game fight, which the music of a game follows at its next update.
     *
     * @param fighting whether enough units of the game fight
     */
    public void setFighting(boolean fighting) {
        this.fighting = fighting;
    }

    /**
     * Sets whether the music plays at {@link SoundMix#MUSIC_LOWERED_LEVEL} of its gain, at once.
     *
     * @param lowered whether the music is lowered
     * @throws IllegalStateException if a device operation fails
     */
    public void setLowered(boolean lowered) {
        for (MusicPlayer deck : this.decks) {
            deck.setDucked(lowered);
        }
    }


    /**
     * Makes the track of the menus the music, at its full level; music of the menus that plays already goes on.
     *
     * @throws IllegalStateException if a device operation fails
     */
    public void startMenu() {
        if (this.program == Program.MENU) {
            return;
        }

        this.program  = Program.MENU;
        this.fighting = false;
        this.battle   = false;

        this.setLowered(false);
        this.aim(this.broken.contains(this.menuTrack) ? null : this.menuTrack, true);
    }

    /**
     * Makes the field tracks the music, from the first track of a new order, at its full level and without a fight.
     *
     * @throws IllegalStateException if a device operation fails
     */
    public void startGame() {
        this.program  = Program.GAME;
        this.fighting = false;
        this.battle   = false;
        this.gapEnd   = this.client.getTime();

        this.setLowered(false);
        this.fieldTracks.shuffle();
        this.aim(this.fieldTracks.take(), false);
    }

    /**
     * Ends the music of a game: the music is at its full level again and, unless other music took its place already, fades out.
     *
     * @throws IllegalStateException if a device operation fails
     */
    public void stopGame() {
        this.fighting = false;
        this.battle   = false;

        this.setLowered(false);

        if (this.program == Program.GAME) {
            this.program = Program.NONE;

            this.aim(null, false);
        }
    }

    /**
     * Runs the music at the client's time: advances the fades, follows the fights and the ends of the tracks of a game, lets the playing
     * track give way to the one that should play, and starts a track that was read.
     *
     * @throws IllegalStateException if a device operation fails
     */
    public void update() {
        long now = this.client.getTime();
        boolean audible = this.volume.getGain() > 0;

        for (MusicPlayer deck : this.decks) {
            deck.update(now);
        }

        if (audible && this.program == Program.GAME) {
            this.updateGame(now);
        }

        this.change(now, audible ? this.target : null);
        this.startLoaded(now);
    }

    /**
     * Chooses the track of a game: a battle track from the start of a fight until the fight is over, else the field tracks in turn, with
     * silence after each one that ran out.
     */
    private void updateGame(long now) {
        ResourceKey aimed = this.target;

        if (this.battle) {
            if (this.fighting) {
                this.fightTime = now;
            }

            if (now - this.battleTime >= SoundMix.BATTLE_HOLD_MILLISECONDS && now - this.fightTime >= SoundMix.BATTLE_CALM_MILLISECONDS) {
                this.battle = false;
                this.gapEnd = now + SoundMix.MUSIC_GAP_MILLISECONDS;

                this.aim(this.fieldTracks.take(), false);
            }

            return;
        }

        ResourceKey battleTrack = this.fighting ? this.battleTracks.take() : null;

        if (battleTrack != null) {
            this.battle     = true;
            this.battleTime = now;
            this.fightTime  = now;

            this.aim(battleTrack, true);
        } else if (aimed == null && now >= this.gapEnd) {
            this.gapEnd = now + SoundMix.MUSIC_GAP_MILLISECONDS;

            this.aim(this.fieldTracks.take(), false);
        } else if (aimed != null && aimed.equals(this.track) && this.started && !this.decks[this.deckIndex].isPlaying()) {
            this.gapEnd = now + SoundMix.MUSIC_GAP_MILLISECONDS;

            this.aim(null, false);
        }
    }

    private void aim(@Nullable ResourceKey aimed, boolean aimedLooping) {
        this.target        = aimed;
        this.targetLooping = aimedLooping;
    }

    /**
     * Lets the track that plays or is read give way to another, once the fades of the last change ran out: the other track is read on the
     * background lane of the client's work, and for no other track the playing track fades out.
     *
     * @param now    the client time in milliseconds
     * @param wanted the track that should play, or {@code null} for none
     */
    private void change(long now, @Nullable ResourceKey wanted) {
        if (Objects.equals(wanted, this.track) || now - this.fadeTime < SoundMix.MUSIC_FADE_MILLISECONDS) {
            return;
        }

        CompletableFuture<EncodedSound> abandoned = this.loading;

        if (abandoned != null) {
            abandoned.cancel(false);
        }

        this.track   = wanted;
        this.looping = this.targetLooping;
        this.started = false;
        this.loading = null;

        if (wanted == null) {
            this.decks[this.deckIndex].fadeOut();

            this.fadeTime = now;

            return;
        }

        PackAssets files = this.pack;

        this.loading = this.client.getWork().getBackground().submit(TASK, () -> EncodedSound.of(files.load(ResourceTypes.FILE, wanted).getContents()));
    }

    /**
     * Starts the track that was read on the player that does not hold the last track; a last track that still plays fades out while the
     * started track fades in. A track that could not be read or cannot be opened or played is dropped.
     *
     * @param now the client time in milliseconds
     */
    private void startLoaded(long now) {
        CompletableFuture<EncodedSound> loaded = this.loading;
        ResourceKey loadedTrack = this.track;
        int enteringIndex = (this.deckIndex + 1) % DECK_COUNT;
        MusicPlayer leaving = this.decks[this.deckIndex];
        MusicPlayer entering = this.decks[enteringIndex];

        if (loaded == null || loadedTrack == null || !loaded.isDone() || entering.isFadingOut()) {
            return;
        }

        this.loading = null;

        try {
            SoundStream stream = this.client.getPlatform().getSoundCodecs().open(loaded.join());

            if (leaving.isPlaying()) {
                entering.startFadeIn();
            }

            entering.play(stream, this.looping);
        } catch (IOException | RuntimeException exception) {
            this.drop(now, loadedTrack, exception instanceof CompletionException && exception.getCause() != null ? exception.getCause() : exception);

            return;
        }

        leaving.fadeOut();

        this.deckIndex = enteringIndex;
        this.started   = true;
        this.fadeTime  = now;
    }

    /**
     * Logs a track that cannot play and leaves it out of the music. The track that still plays fades out; a game goes on with its next
     * field track.
     */
    private void drop(long now, @NotNull ResourceKey dropped, @NotNull Throwable cause) {
        LOGGER.warning("MUSIC TRACK NOT PLAYED: {0} ({1})", dropped.getName(), cause.getMessage());

        this.broken.add(dropped);
        this.fieldTracks.remove(dropped);
        this.battleTracks.remove(dropped);

        this.decks[this.deckIndex].fadeOut();

        this.track    = null;
        this.fadeTime = now;

        if (dropped.equals(this.target)) {
            this.battle = false;
            this.gapEnd = now;

            this.aim(null, false);
        }
    }


    /**
     * Disposes resources: abandons a track that is being read, stops the music and closes the players with their channels.
     */
    @Override
    public void close() {
        CompletableFuture<EncodedSound> abandoned = this.loading;

        this.loading = null;
        this.program = Program.NONE;

        if (abandoned != null) {
            abandoned.cancel(false);
        }

        for (MusicPlayer deck : this.decks) {
            IgnoreException.execute(
                    deck::close
            );
        }
    }
}
