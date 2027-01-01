package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.client.world.particle.*;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the smoke that rises from each device with a plume ({@link DeviceProperties#PLUME_SCALE}), such as a stack, as billowing puffs of a
 * {@link ParticleSystem}: born at the plume's height over the device ({@link DeviceProperties#PLUME_HEIGHT}), dark soot at the mouth that
 * grows, turns, slows and leans with a light wind of slow gusts while it lightens to the sand of the smog and fades out under a ceiling. The
 * plume's scale scales the puffs, their speed and their ceiling.
 * <p>
 * The strength of a plume follows its device: {@code 1} while the device makes smog, {@value #CAPTURED_STRENGTH} while a unit holds it, as a
 * tap holds a captured stack, with more, larger, faster and darker puffs, and {@code 0} while it makes none, stopped or sealed. The strength
 * rises by {@value #RISE_PER_SECOND} and falls by {@value #FALL_PER_SECOND} per second, so that a device that stops leaves a thinning wisp
 * of smaller, fainter puffs that dies out over a few seconds.
 * <p>
 * The layer shows the plume of a device as the viewed player knows it: it starts when the player first sees the device, at once at its full
 * stream; a device the player does not see keeps the strength the player last saw; a device the player never saw shows no smoke. Without a
 * viewed player every device shows its plume. The puffs move on the client's frame time and hold while the game is paused; they read the game
 * but never change it.
 */
public final class DeviceSmokeLayer implements WorldLayer, AutoCloseable {
    /**
     * The strength of a plume while a unit holds its device.
     */
    public static final float CAPTURED_STRENGTH = 1.4f;
    /**
     * The rise of the strength of a plume per second.
     */
    public static final float RISE_PER_SECOND = 0.8f;
    /**
     * The fall of the strength of a plume per second.
     */
    public static final float FALL_PER_SECOND = 0.25f;

    private static final int BUDGET = 900;
    private static final int CAPACITY = 72;
    private static final float RATE = 5;
    private static final float PREWARM_SECONDS = 6;
    private static final long SEED = 1;

    private static final int SOOT_COLOR = 0x3B332B00;
    private static final int MOUTH_COLOR = 0x564A3DB0;
    private static final int SMOKE_COLOR = 0x86776290;
    private static final int DUST_COLOR = 0xAE987670;
    private static final int HAZE_COLOR = 0xCDB38844;
    private static final int SAND_COLOR = 0xD6B47A00;

    private static final float WIND_X = 22;
    private static final float WIND_Y = -5;
    private static final float GUST_SHARE = 0.3f;
    private static final float GUST_RATE = 0.21f;
    private static final float SLOW_GUST_RATE = 0.067f;

    private static final float WISP_SIZE = 0.45f;
    private static final float WISP_SPEED = 0.6f;
    private static final float WISP_OPACITY = 0.45f;
    private static final float CAPTURED_SIZE = 0.2f;
    private static final float CAPTURED_SPEED = 0.15f;
    private static final float CAPTURED_DARKENING = 0.15f;

    private static final float PERCENT = 100;
    private static final float MILLISECONDS_PER_SECOND = 1000;
    private static final long SEED_MULTIPLIER = 0x9E3779B97F4A7C15L;

    private static final int BYTE_MASK = 0xFF;
    private static final int RED_SHIFT = 24;
    private static final int GREEN_SHIFT = 16;
    private static final int BLUE_SHIFT = 8;

    /**
     * The smoke of one device as the viewed player knows it.
     */
    private static final class Plume {
        private final @NotNull Unit device;
        private final @NotNull ParticleEmitter emitter;

        private float scale;
        private float strength;
        private float target;

        private long frame;

        private Plume(@NotNull Unit device, @NotNull ParticleEmitter emitter) {
            this.device  = device;
            this.emitter = emitter;

            this.scale    = 1;
            this.strength = 0;
            this.target   = 0;

            this.frame = 0;
        }
    }


    /**
     * Creates the style of the puffs of a plume of the scale {@code 1}: soot at the mouth that lightens to the sand of the smog.
     *
     * @param puffs the sheet of the puffs
     * @return the created {@link ParticleStyle} instance
     */
    private static @NotNull ParticleStyle createSmoke(@NotNull ParticleSheet puffs) {
        ColorRamp colors = ColorRamp.of(0, SOOT_COLOR, 6, MOUTH_COLOR, 22, SMOKE_COLOR, 50, DUST_COLOR, 78, HAZE_COLOR, 100, SAND_COLOR);

        return new ParticleStyle.Builder().setSheet(puffs)
                                          .setCapacity(CAPACITY)
                                          .setRate(RATE)
                                          .setLife(3.6f, 5.2f)
                                          .setRise(60, 80)
                                          .setSpeed(0, 14)
                                          .addForce(new AccelerationForce(0, 0, 12))
                                          .addForce(new DragForce(0.7f, 0.7f))
                                          .setCeiling(190, 0.4f)
                                          .setSize(38, 56)
                                          .setGrowth(3.5f, 5)
                                          .setGrowthCurve(LifeCurve.EASE_OUT)
                                          .setSpin(10, 40)
                                          .setColors(colors)
                                          .build();
    }


    private final @NotNull Canvas canvas;
    private final @NotNull GameView view;

    private final @NotNull DeviceSystem devices;
    private final @NotNull TypeTable<UnitType> unitTypes;

    private final @NotNull ParticleStyle smoke;
    private final @NotNull StandardParticleSystem particles;
    private final @NotNull List<@NotNull Plume> plumes;
    private final @NotNull Map<@NotNull Unit, @NotNull Plume> plumesByDevice;

    private long frame;
    private float seconds;

    /**
     * Creates a {@link DeviceSmokeLayer} instance.
     *
     * @param canvas the canvas the layer draws on
     * @param view   the read-only view of the game
     * @param game   the game, which gives the devices
     * @param puffs  the sheet of the puffs ({@link SmokePuffUtils})
     */
    public DeviceSmokeLayer(@NotNull Canvas canvas, @NotNull GameView view, @NotNull Game game, @NotNull ParticleSheet puffs) {
        this.canvas = canvas;
        this.view   = view;

        this.devices   = game.getSystem(DeviceSystem.KEY);
        this.unitTypes = game.getContent().getTable(UnitType.KIND);

        this.smoke          = createSmoke(puffs);
        this.particles      = new StandardParticleSystem(BUDGET, SEED);
        this.plumes         = new ArrayList<>();
        this.plumesByDevice = new HashMap<>();

        this.frame   = 0;
        this.seconds = 0;
    }


    /**
     * Updates the layer's timed visuals before the frame draws: unless the game is paused, takes what the viewed player sees of the devices,
     * moves the strength of each plume toward its device, turns the wind and moves the puffs by the frame time.
     *
     * @param time the time of the frame, filled again for the next frame
     */
    @Override
    public void update(@NotNull FrameTime time) {
        if (time.isPaused()) {
            return;
        }

        float elapsed = Math.min(time.getMillis(), StandardParticleSystem.LONGEST_FRAME_MILLIS) / MILLISECONDS_PER_SECOND;
        float gust = 1 + GUST_SHARE * (float) (Math.sin(this.seconds * GUST_RATE) * Math.cos(this.seconds * SLOW_GUST_RATE));

        this.frame++;
        this.seconds += elapsed;

        this.particles.setWind(WIND_X * gust, WIND_Y * gust);
        this.noteDevices();

        for (int index = this.plumes.size() - 1; index >= 0; index--) {
            this.updatePlume(this.plumes.get(index), elapsed);
        }

        this.particles.advance(time.getMillis());
    }

    /**
     * Draws the layer for a frame: the puffs of every plume.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        this.particles.draw(this.canvas, viewport);
    }

    /**
     * Notes what the viewed player sees of each device with a plume in this frame: its place, plume and strength; starts the plume of a device
     * the player sees for the first time at its strength, with its stream already full.
     */
    private void noteDevices() {
        Player player = this.view.findViewedPlayer();
        List<Unit> units = this.view.getUnits();

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);
            UnitType type = unitView.findType();

            if (type == null || !unitView.isPlaced()) {
                continue;
            }

            int scale = this.unitTypes.get(DeviceProperties.PLUME_SCALE, type);
            Plume plume = this.plumesByDevice.get(unit);

            if (plume == null && scale <= 0) {
                continue;
            }

            if (player != null && !this.view.isUnitVisible(player, unit)) {
                if (plume != null) {
                    plume.frame = this.frame;
                }

                continue;
            }

            float target = this.findStrength(unit, type);
            boolean started = plume == null;

            if (plume == null) {
                plume = new Plume(unit, this.particles.createEmitter(this.smoke, (unit.getIndex() + 1) * SEED_MULTIPLIER));

                plume.strength = target;

                this.plumes.add(plume);
                this.plumesByDevice.put(unit, plume);
            }

            if (scale > 0) {
                plume.scale = scale / PERCENT;

                plume.emitter.setPosition(unitView.getX(), unitView.getY(), this.unitTypes.get(DeviceProperties.PLUME_HEIGHT, type));
            }

            plume.target = target;
            plume.frame  = this.frame;

            if (started) {
                this.shapePlume(plume);

                plume.emitter.prewarm(PREWARM_SECONDS);
            }
        }
    }

    /**
     * Finds the strength of the plume of a device the viewed player sees.
     *
     * @return {@code 0} for a device that makes no smog, {@value #CAPTURED_STRENGTH} for a device a unit holds, {@code 1} otherwise
     */
    private float findStrength(@NotNull Unit device, @NotNull UnitType type) {
        if (this.unitTypes.get(DeviceProperties.SMOG_RADIUS, type) <= 0 || this.devices.isSealed(device)) {
            return 0;
        }

        return this.devices.findHolder(device) != null ? CAPTURED_STRENGTH : 1;
    }

    /**
     * Moves the strength of a plume toward its target over a time and shapes its emitter; a plume whose device left the game dies out like
     * that of a stopped device and is removed once its last puff is gone.
     */
    private void updatePlume(@NotNull Plume plume, float elapsed) {
        if (plume.frame != this.frame) {
            plume.target = 0;

            if (plume.strength == 0 && plume.emitter.getParticleCount() == 0) {
                this.plumes.remove(plume);
                this.plumesByDevice.remove(plume.device);
                this.particles.removeEmitter(plume.emitter);

                return;
            }
        }

        if (plume.strength < plume.target) {
            plume.strength = Math.min(plume.target, plume.strength + RISE_PER_SECOND * elapsed);
        } else {
            plume.strength = Math.max(plume.target, plume.strength - FALL_PER_SECOND * elapsed);
        }

        this.shapePlume(plume);
    }

    /**
     * Gives the emitter of a plume the rate, sizes, speeds, opacity and tint of its strength.
     */
    private void shapePlume(@NotNull Plume plume) {
        ParticleEmitter emitter = plume.emitter;
        float running = Math.min(plume.strength, 1);
        float captured = Math.max(0, plume.strength - 1) / (CAPTURED_STRENGTH - 1);
        float lightness = 1 - CAPTURED_DARKENING * captured;
        int level = Math.round(BYTE_MASK * lightness);

        emitter.setRate(RATE * plume.strength);
        emitter.setSizeScale(plume.scale * (WISP_SIZE + (1 - WISP_SIZE) * running) * (1 + CAPTURED_SIZE * captured));
        emitter.setSpeedScale(plume.scale * (WISP_SPEED + (1 - WISP_SPEED) * running) * (1 + CAPTURED_SPEED * captured));
        emitter.setOpacity(WISP_OPACITY + (1 - WISP_OPACITY) * running);
        emitter.setTint(level << RED_SHIFT | level << GREEN_SHIFT | level << BLUE_SHIFT | BYTE_MASK);
    }


    /**
     * Disposes resources: removes the plumes and releases the particles.
     */
    @Override
    public void close() {
        this.plumes.clear();
        this.plumesByDevice.clear();
        this.particles.close();
    }
}
