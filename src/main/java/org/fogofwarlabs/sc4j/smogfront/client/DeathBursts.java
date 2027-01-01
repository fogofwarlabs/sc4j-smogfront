package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.CanvasState;
import org.fogofwarlabs.sc4j.engine.client.render.Texture;
import org.fogofwarlabs.sc4j.engine.client.render.TextureSampling;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.client.world.particle.ParticleEmitter;
import org.fogofwarlabs.sc4j.engine.client.world.particle.ParticleStyle;
import org.fogofwarlabs.sc4j.engine.client.world.particle.StandardParticleSystem;
import org.fogofwarlabs.sc4j.engine.content.value.CollisionShape;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceProvider;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.graphics.Picture;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.*;

/**
 * Shows the fall of a building ({@link SmogfrontUnitProperties#DEATH_BURST}) in the look of its faction ({@link FallStyle}) with the particles
 * of a {@link StandardParticleSystem} and a mark on the ground, sized by the collision box of the building and let out at random points over
 * it. While the building comes down:
 * <ul>
 *     <li>one short flash at its heart on its first tick;</li>
 *     <li>the blast of its style over its first ticks;</li>
 *     <li>debris thrown up over its first ticks;</li>
 *     <li>the accent of its style: sparks, glints or embers;</li>
 *     <li>dust blown out low from tick {@value #DUST_FIRST_TICK} to tick {@value #DUST_LAST_TICK}, as it settles;</li>
 *     <li>a plume of smoke that outlives the fall;</li>
 *     <li>on the ground under the particles, a scorch mark that darkens over {@value #SCORCH_IN_TICKS} ticks, stays about
 *     {@value #SCORCH_TICKS} ticks and fades over {@value #SCORCH_OUT_TICKS} ticks.</li>
 * </ul>
 * Over these calm layers it lays the loud layers of the style: fire that flares over its first {@value #FIRE_TICKS} ticks, a dense plume over
 * {@value #LOUD_PLUME_TICKS} ticks, dust and sparks. The calm layers let out {@link FallStyle#CALM_SHARE} of their particles, the debris
 * {@link FallStyle#DEBRIS_SHARE}, thrown farther by {@link FallStyle#GROWTH}, and the flash shows {@link FallStyle#FLASH_SHARE} of its alpha;
 * the loud layers let out {@link FallStyle#getLoudShare} of theirs, grown by {@link FallStyle#GROWTH}, and the plume lasts that much longer.
 * A larger building lets out more and larger particles, up to a moderate size, and a smaller one fewer and smaller.
 * <p>
 * The particles are let out on the game's ticks and move on the client's frame time; the mark follows the game's ticks, eased between them.
 * Both hold while the game time stands still. The bursts read the game but never change it. The wind drifts the plume to the right and a
 * little up the screen.
 */
public final class DeathBursts implements AutoCloseable {
    /**
     * The first tick the dust blows out at.
     */
    public static final int DUST_FIRST_TICK = 6;
    /**
     * The last tick the dust blows out at.
     */
    public static final int DUST_LAST_TICK = 20;
    /**
     * The ticks over which the loud fire flares up.
     */
    public static final int FIRE_TICKS = 10;
    /**
     * The ticks over which the loud plume is let out at an intensity of {@code 1}.
     */
    public static final int LOUD_PLUME_TICKS = 40;
    /**
     * The ticks over which the scorch mark darkens.
     */
    public static final int SCORCH_IN_TICKS = 10;
    /**
     * The ticks the scorch mark of a building of the reference side stays at its full darkness.
     */
    public static final int SCORCH_TICKS = 400;
    /**
     * The ticks over which the scorch mark fades.
     */
    public static final int SCORCH_OUT_TICKS = 140;
    /**
     * The side of the collision box, in world units, of a building whose burst has the sizes of the styles.
     */
    public static final float REFERENCE_SIDE = 96;
    /**
     * The side of the collision box, in world units, of a building whose loud layers have the sizes of the styles.
     */
    public static final float LOUD_REFERENCE_SIDE = 160;
    /**
     * The resource key of the picture of the scorch mark.
     */
    public static final @NotNull ResourceKey SCORCH = ResourceKey.of("effects/scorch");

    private static final int CAUGHT_UP_TICKS = 4;
    private static final float MILLISECONDS_PER_TICK = 50;
    private static final float LAST_SHARE = 0.99f;
    private static final float SMALLEST_SCALE = 0.5f;
    private static final float LARGEST_SCALE = 1.1f;
    private static final float INSET = 0.25f;
    private static final float HALF = 0.5f;
    private static final float HEIGHT_SHARE = 0.4f;

    private static final float FLASH_HEIGHT = 0.5f;
    private static final float BLAST_FIRST = 6;
    private static final float BLAST_PER_TICK = 1.5f;
    private static final int DEBRIS_TICKS = 2;
    private static final float DEBRIS_FIRST = 5;
    private static final float DEBRIS_PER_TICK = 2;
    private static final int PLUME_TICKS = 18;
    private static final float PLUME_PER_TICK = 0.9f;
    private static final float PLUME_DENSE_SHARE = 0.3f;
    private static final float PLUME_DENSE_FACTOR = 1.5f;
    private static final float PLUME_LONGER = 0.2f;
    private static final float DUST_PER_TICK = 0.6f;

    private static final int LOUD_PLUME_LENGTH = Math.round(LOUD_PLUME_TICKS * FallStyle.GROWTH);
    private static final float LOUD_SMALLEST_SCALE = 0.6f;
    private static final float LOUD_LARGEST_SCALE = 1.6f;
    private static final float LOUD_INSET = 0.15f;
    private static final float FIRE_PER_TICK = 2;
    private static final float FIRE_HEIGHT = 30;
    private static final float LOUD_PLUME_PER_TICK = 1;
    private static final float LOUD_PLUME_HEIGHT = 24;
    private static final float LOUD_DENSE_SHARE = 0.25f;
    private static final float LOUD_DENSE_FACTOR = 2;
    private static final int LOUD_DUST_LAST_TICK = 16;
    private static final float LOUD_DUST_PER_TICK = 2.5f;
    private static final int SPARK_TICKS = 24;
    private static final float SPARK_PER_TICK = 1.2f;
    private static final float SPARK_HEIGHT = 40;

    private static final float SCORCH_REACH = 0.85f;
    private static final float SCORCH_LONGER = 0.2f;
    private static final float GROUND_FLATNESS = 0.82f;
    private static final int BYTE_MASK = 0xFF;
    private static final int COLOR_MASK = 0xFFFFFF00;

    private static final float WIND_X = 22;
    private static final float WIND_Y = -5;
    private static final int BUDGET = 12000;
    private static final long PARTICLE_SEED = 1;
    private static final long POINT_SEED = 5;

    /**
     * Holds one shown burst: its style, its place, the half sides of its box, the height it bursts at, the scales of its calm and its loud
     * layers, the ticks of its plume, the tick it started at, its mark on the ground, the last tick it let particles out at and the share of a
     * particle still due of each layer.
     */
    public static final class Burst {
        private final @NotNull FallStyle style;

        private final float x;
        private final float y;
        private final float halfWidth;
        private final float halfHeight;
        private final float height;

        private final float scale;
        private final float loudScale;

        private final int plumeTicks;
        private final int startTick;
        private final @NotNull Mark mark;

        private int lastTick;

        private float blastDue;
        private float debrisDue;
        private float accentDue;
        private float plumeDue;
        private float dustDue;

        private float fireDue;
        private float loudPlumeDue;
        private float loudDustDue;
        private float sparkDue;

        private Burst(@NotNull FallStyle style, float x, float y, float halfWidth, float halfHeight,
                      float scale, float loudScale, int startTick, @NotNull Mark mark) {
            this.style = style;

            this.x          = x;
            this.y          = y;
            this.halfWidth  = halfWidth;
            this.halfHeight = halfHeight;
            this.height     = (float) Math.sqrt((double) halfWidth * halfHeight) * 2 * HEIGHT_SHARE;

            this.scale     = scale;
            this.loudScale = loudScale;

            this.plumeTicks = Math.round(PLUME_TICKS * (1 - PLUME_LONGER + PLUME_LONGER * scale));
            this.startTick  = startTick;
            this.mark       = mark;

            this.lastTick = startTick - 1;

            this.blastDue  = 0;
            this.debrisDue = 0;
            this.accentDue = 0;
            this.plumeDue  = 0;
            this.dustDue   = 0;

            this.fireDue      = 0;
            this.loudPlumeDue = 0;
            this.loudDustDue  = 0;
            this.sparkDue     = 0;
        }

        private boolean hasEnded(int tick) {
            int age = tick - this.startTick;

            return age >= Math.max(Math.max(this.plumeTicks, this.style.getAccentTicks()), Math.max(LOUD_PLUME_LENGTH, SPARK_TICKS)) || age < 0;
        }
    }

    /**
     * Holds one scorch mark of a fall on the ground: its place, its reach in world units, its colour, its turn, the ticks it stays and the tick it
     * started at.
     */
    private static final class Mark {
        private final float x;
        private final float y;
        private final float reach;
        private final int color;
        private final float turn;

        private final int stayTicks;
        private final int startTick;

        private Mark(float x, float y, float reach, int color, float turn, int stayTicks, int startTick) {
            this.x     = x;
            this.y     = y;
            this.reach = reach;
            this.color = color;
            this.turn  = turn;

            this.stayTicks = stayTicks;
            this.startTick = startTick;
        }

        private boolean hasEnded(int tick) {
            int age = tick - this.startTick;

            return age >= SCORCH_IN_TICKS + this.stayTicks + SCORCH_OUT_TICKS || age < 0;
        }
    }


    /**
     * Returns a packed colour with its alpha times a share.
     */
    private static int fade(int color, float share) {
        return color & COLOR_MASK | Math.round((color & BYTE_MASK) * Math.clamp(share, 0, 1));
    }


    private final @NotNull Canvas canvas;
    private final @NotNull GameView view;
    private final @NotNull FogOfWarLayer fog;

    private final @NotNull StandardParticleSystem particles;
    private final @NotNull Map<@NotNull ParticleStyle, @NotNull ParticleEmitter> emitters;
    private final @NotNull Texture scorch;
    private final @NotNull List<@NotNull Burst> bursts;
    private final @NotNull List<@NotNull Mark> marks;
    private final @NotNull SplittableRandom random;

    private long stillMilliseconds;

    /**
     * Creates a {@link DeathBursts} instance: uploads the picture of the scorch mark.
     *
     * @param canvas the canvas the bursts draw on
     * @param view   the read-only view of the game
     * @param fog    the fog of war, at whose edge the scorch marks fade
     * @param pack   the game's pack
     * @throws IOException if the picture cannot be read
     */
    public DeathBursts(@NotNull Canvas canvas, @NotNull GameView view, @NotNull FogOfWarLayer fog, @NotNull ResourceProvider pack) throws IOException {
        Picture picture = pack.load(ResourceTypes.PICTURE, SCORCH);
        int[] colors = new int[picture.getWidth() * picture.getHeight()];

        picture.getColor().copyValues(0, 0, picture.getWidth(), picture.getHeight(), colors, 0);

        this.canvas = canvas;
        this.view   = view;
        this.fog    = fog;

        this.particles = new StandardParticleSystem(BUDGET, PARTICLE_SEED);
        this.emitters  = new IdentityHashMap<>();
        this.scorch    = canvas.uploadTexture(picture.getWidth(), picture.getHeight(), colors, TextureSampling.LINEAR);
        this.bursts    = new ArrayList<>();
        this.marks     = new ArrayList<>();
        this.random    = new SplittableRandom(POINT_SEED);

        this.stillMilliseconds = 0;

        this.particles.setWind(WIND_X, WIND_Y);
    }


    /**
     * Starts the burst of a building that falls.
     *
     * @param x     the world x of the building
     * @param y     the world y of the building
     * @param box   the collision box of the building about its place
     * @param style the look of the fall
     * @return the started {@link Burst} instance
     */
    public @NotNull Burst start(int x, int y, @NotNull CollisionShape box, @NotNull FallStyle style) {
        int width = box.getLeft() + box.getRight();
        int height = box.getUp() + box.getDown();
        float side = (float) Math.sqrt((double) width * height);
        float scale = Math.clamp(side / REFERENCE_SIDE, SMALLEST_SCALE, LARGEST_SCALE);
        float loudScale = Math.clamp(side / LOUD_REFERENCE_SIDE, LOUD_SMALLEST_SCALE, LOUD_LARGEST_SCALE);

        float middleX = x + (box.getRight() - box.getLeft()) * HALF;
        float middleY = y + (box.getDown() - box.getUp()) * HALF;

        int tick = this.view.getGameTime();
        int stayTicks = Math.round(SCORCH_TICKS * (1 - SCORCH_LONGER + SCORCH_LONGER * scale));
        Mark mark = new Mark(middleX, middleY, Math.max(width, height) * HALF * SCORCH_REACH, style.getScorchColor(),
                             (float) (this.random.nextDouble() * Math.TAU), stayTicks, tick);
        Burst burst = new Burst(style, middleX, middleY, width * HALF, height * HALF, scale, loudScale, tick, mark);

        this.bursts.add(burst);
        this.marks.add(mark);

        return burst;
    }

    /**
     * Drops a burst, which lets out no more particles, and its mark; the particles it let out die away.
     *
     * @param burst the burst
     */
    public void remove(@NotNull Burst burst) {
        this.bursts.remove(burst);
        this.marks.remove(burst.mark);
    }

    /**
     * Drops every burst, every mark and every particle.
     */
    public void clear() {
        this.bursts.clear();
        this.marks.clear();
        this.particles.clear();
    }

    /**
     * Moves the particles, lets out those of every burst for the ticks since it last did, at most the last {@value #CAUGHT_UP_TICKS} of them,
     * and drops the bursts and the marks that have ended.
     *
     * @param time the time of the frame
     */
    public void update(@NotNull FrameTime time) {
        int tick = this.view.getGameTime();

        this.particles.update(time);

        if (time.getGameTicks() > 0 || time.hasJumped()) {
            this.stillMilliseconds = 0;
        } else if (!time.isPaused()) {
            this.stillMilliseconds += time.getMillis();
        }

        for (Burst burst : this.bursts) {
            for (int step = Math.max(burst.lastTick + 1, tick - CAUGHT_UP_TICKS + 1); step <= tick; step++) {
                this.emit(burst, step - burst.startTick);
            }

            burst.lastTick = Math.max(burst.lastTick, tick);
        }

        this.bursts.removeIf(burst -> burst.hasEnded(tick));
        this.marks.removeIf(mark -> mark.hasEnded(tick));
    }

    /**
     * Draws the scorch marks, flat on the ground and flattened as the selection rings show it ({@value #GROUND_FLATNESS}), as opaque as the
     * fog of war is clear over them ({@link FogOfWarLayer#findClearness}).
     *
     * @param viewport the frame's viewport
     */
    public void drawGround(@NotNull ViewTransform viewport) {
        if (this.marks.isEmpty()) {
            return;
        }

        float time = this.view.getGameTime() + Math.min(this.stillMilliseconds / MILLISECONDS_PER_TICK, LAST_SHARE);

        for (Mark mark : this.marks) {
            this.drawScorch(viewport, mark, time - mark.startTick);
        }
    }

    /**
     * Draws the particles.
     *
     * @param viewport the frame's viewport
     */
    public void draw(@NotNull ViewTransform viewport) {
        this.particles.draw(this.canvas, viewport);
    }

    private void drawScorch(@NotNull ViewTransform viewport, @NotNull Mark mark, float age) {
        float share;

        if (age < SCORCH_IN_TICKS) {
            share = age / SCORCH_IN_TICKS;
        } else if (age < SCORCH_IN_TICKS + mark.stayTicks) {
            share = 1;
        } else {
            share = 1 - (age - SCORCH_IN_TICKS - mark.stayTicks) / SCORCH_OUT_TICKS;
        }

        share *= this.fog.findClearness(mark.x, mark.y);

        float radius = mark.reach * viewport.getZoom();

        if (share <= 0 || radius <= 0) {
            return;
        }

        try (CanvasState ignored = this.canvas.save()) {
            this.canvas.translate(viewport.worldToScreenX(mark.x, mark.y), viewport.worldToScreenY(mark.x, mark.y));
            this.canvas.scale(1, GROUND_FLATNESS);
            this.canvas.rotate(mark.turn);
            this.canvas.drawTexture(this.scorch, -radius, -radius, radius * 2, radius * 2, fade(mark.color, share));
        }
    }

    /**
     * Lets out the particles of a burst for one of its ticks.
     */
    private void emit(@NotNull Burst burst, int age) {
        FallStyle style = burst.style;
        float scale = burst.scale;
        float count = scale * FallStyle.CALM_SHARE;

        if (age < 0) {
            return;
        }

        this.emitLoud(burst, age);

        if (age == 0) {
            ParticleEmitter flash = this.findEmitter(style.getFlash());

            flash.setOpacity(FallStyle.FLASH_SHARE);
            flash.setSizeScale(scale * FallStyle.GROWTH);
            flash.setPosition(burst.x, burst.y, burst.height * FLASH_HEIGHT);
            flash.emit(1);
        }

        if (age < style.getBlastTicks()) {
            burst.blastDue = this.emitOver(burst, style.getBlast(), burst.blastDue + (age == 0 ? BLAST_FIRST : BLAST_PER_TICK) * count, true, 1);
        }

        if (age < DEBRIS_TICKS) {
            float debris = (age == 0 ? DEBRIS_FIRST : DEBRIS_PER_TICK) * scale * FallStyle.DEBRIS_SHARE;

            burst.debrisDue = this.emitOver(burst, style.getDebris(), burst.debrisDue + debris, true, FallStyle.GROWTH);
        }

        if (age < style.getAccentTicks()) {
            burst.accentDue = this.emitOver(burst, style.getAccent(), burst.accentDue + style.getAccentPerTick() * count, true, 1);
        }

        if (age < burst.plumeTicks) {
            float dense = age < burst.plumeTicks * PLUME_DENSE_SHARE ? PLUME_DENSE_FACTOR : 1;

            burst.plumeDue = this.emitOver(burst, style.getSmoke(), burst.plumeDue + PLUME_PER_TICK * count * dense, true, 1);
        }

        if (age >= DUST_FIRST_TICK && age <= DUST_LAST_TICK) {
            burst.dustDue = this.emitOver(burst, style.getDust(), burst.dustDue + DUST_PER_TICK * count, false, 1);
        }
    }

    /**
     * Lets out the particles of the loud layers of a burst for one of its ticks.
     */
    private void emitLoud(@NotNull Burst burst, int age) {
        FallStyle style = burst.style;
        float scale = burst.loudScale;
        float count = scale * style.getLoudShare();
        ParticleStyle sparks = style.getLoudSparks();

        if (age < FIRE_TICKS) {
            burst.fireDue = this.emitLoudOver(burst, style.getLoudFire(), burst.fireDue + FIRE_PER_TICK * count,
                                              FIRE_HEIGHT * scale * this.random.nextFloat());
        }

        if (age < LOUD_PLUME_LENGTH) {
            float dense = age < LOUD_PLUME_LENGTH * LOUD_DENSE_SHARE ? LOUD_DENSE_FACTOR : 1;

            burst.loudPlumeDue = this.emitLoudOver(burst, style.getLoudSmoke(), burst.loudPlumeDue + LOUD_PLUME_PER_TICK * count * dense,
                                                   LOUD_PLUME_HEIGHT * scale);
        }

        if (age >= DUST_FIRST_TICK && age <= LOUD_DUST_LAST_TICK) {
            burst.loudDustDue = this.emitLoudOver(burst, style.getLoudDust(), burst.loudDustDue + LOUD_DUST_PER_TICK * count, 0);
        }

        if (sparks != null && age < SPARK_TICKS) {
            burst.sparkDue = this.emitLoudOver(burst, sparks, burst.sparkDue + SPARK_PER_TICK * count,
                                               SPARK_HEIGHT * scale * this.random.nextFloat());
        }
    }

    /**
     * Lets out the whole particles that are due from the emitter of a loud style, each at its own random point of the burst's box, inset by
     * {@value #LOUD_INSET} of its sides, at the given height and at the burst's loud scale grown by {@link FallStyle#GROWTH}.
     *
     * @return the share of a particle still due
     */
    private float emitLoudOver(@NotNull Burst burst, @NotNull ParticleStyle style, float due, float height) {
        ParticleEmitter emitter = this.findEmitter(style);
        int count = (int) due;

        emitter.setSizeScale(burst.loudScale * FallStyle.GROWTH);
        emitter.setSpeedScale(burst.loudScale * FallStyle.GROWTH);

        for (int index = 0; index < count; index++) {
            float x = burst.x + burst.halfWidth * (1 - LOUD_INSET) * (this.random.nextFloat() * 2 - 1);
            float y = burst.y + burst.halfHeight * (1 - LOUD_INSET) * (this.random.nextFloat() * 2 - 1);

            emitter.setPosition(x, y, height);
            emitter.emit(1);
        }

        return due - count;
    }

    /**
     * Lets out the whole particles that are due from the emitter of a style, each at its own random point of the burst's box, inset by
     * {@value #INSET} of its sides, at a random height up to the burst's height or on the ground, at the burst's scale and thrown faster by
     * a factor.
     *
     * @return the share of a particle still due
     */
    private float emitOver(@NotNull Burst burst, @NotNull ParticleStyle style, float due, boolean raised, float faster) {
        ParticleEmitter emitter = this.findEmitter(style);
        int count = (int) due;

        emitter.setSizeScale(burst.scale);
        emitter.setSpeedScale(burst.scale * faster);

        for (int index = 0; index < count; index++) {
            float x = burst.x + burst.halfWidth * (1 - INSET) * (this.random.nextFloat() * 2 - 1);
            float y = burst.y + burst.halfHeight * (1 - INSET) * (this.random.nextFloat() * 2 - 1);
            float height = raised ? burst.height * this.random.nextFloat() : 0;

            emitter.setPosition(x, y, height);
            emitter.emit(1);
        }

        return due - count;
    }

    /**
     * Finds the emitter of a style, creating it on the first call.
     */
    private @NotNull ParticleEmitter findEmitter(@NotNull ParticleStyle style) {
        ParticleEmitter emitter = this.emitters.get(style);

        if (emitter == null) {
            emitter = this.particles.createEmitter(style, this.emitters.size() + 1);

            this.emitters.put(style, emitter);
        }

        return emitter;
    }


    /**
     * Disposes resources: releases the particles and the picture of the scorch mark.
     */
    @Override
    public void close() {
        this.particles.close();
        this.scorch.close();
    }
}
