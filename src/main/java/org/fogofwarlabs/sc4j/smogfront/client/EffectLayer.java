package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.display.DetailSet;
import org.fogofwarlabs.sc4j.engine.client.projection.WorldProjection;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.CanvasState;
import org.fogofwarlabs.sc4j.engine.client.render.Texture;
import org.fogofwarlabs.sc4j.engine.client.render.TextureSampling;
import org.fogofwarlabs.sc4j.engine.client.render.material.DrawStage;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidentSheet;
import org.fogofwarlabs.sc4j.engine.client.render.sprite.SpriteDraw;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.ProjectileView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.client.world.particle.ParticleSheet;
import org.fogofwarlabs.sc4j.engine.client.world.sprite.SpriteDrawer;
import org.fogofwarlabs.sc4j.engine.client.world.sprite.VisualSprite;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.combat.WeaponFiredEvent;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.WeaponProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.content.type.MotionProfile;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.WeaponType;
import org.fogofwarlabs.sc4j.engine.content.value.CollisionShape;
import org.fogofwarlabs.sc4j.engine.entity.Projectile;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.UnitLifecycleState;
import org.fogofwarlabs.sc4j.engine.event.*;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitRemovedEvent;
import org.fogofwarlabs.sc4j.engine.movement.Direction;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.projectile.ProjectileEndedEvent;
import org.fogofwarlabs.sc4j.engine.projectile.ProjectileLaunchedEvent;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceProvider;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.graphics.Picture;
import org.fogofwarlabs.sc4j.engine.resource.graphics.SpriteLayout;
import org.fogofwarlabs.sc4j.engine.rules.combat.WeaponMount;
import org.fogofwarlabs.sc4j.smogfront.air.AirProperties;
import org.fogofwarlabs.sc4j.smogfront.content.CombatProperties;
import org.fogofwarlabs.sc4j.smogfront.content.FrameMuzzle;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerEffect;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentedEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.*;

/**
 * Draws the projectiles and the effects of a game over its units:
 * <ul>
 *     <li>a flying projectile as the picture of its motion profile ({@link CombatProperties#PICTURE}), which points right, turned smoothly to
 *     the heading of the projectile as the screen shows it and, for a motion profile that lobs ({@link CombatProperties#LOB}), raised on an
 *     arc from where it was fired to its target with its nose along the arc;</li>
 *     <li>where a projectile ends its flight, the effect of its motion profile ({@link CombatProperties#IMPACT});</li>
 *     <li>where a shot of a weapon that fires no projectile hits, the effect of the weapon ({@link CombatProperties#HIT_EFFECT}) at the edge of
 *     the collision box of the target toward the attacker;</li>
 *     <li>where a unit fires a weapon that flashes ({@link CombatProperties#MUZZLE_FLASH}), the flash at each muzzle of the unit;</li>
 *     <li>where a unit dies, the effect of its type ({@link SmogfrontUnitProperties#DEATH_EFFECT});</li>
 *     <li>where a building falls ({@link SmogfrontUnitProperties#DEATH_BURST}) and the person sees it, the burst of {@link DeathBursts} in
 *     the look of its faction ({@link FallStyle}), whose scorch mark {@link #drawGround} draws under the units, the explosion of the style at
 *     the building, its area {@link FallStyle#LOUD_SHARE} of the sprite's, and, if the style pops, its loud share
 *     ({@link FallStyle#getLoudShare}) of a few {@value #FALL_POP} at random points of the box over its first
 *     {@value DeathBursts#FIRE_TICKS} ticks; past an intensity of {@code 1} they grow by {@link FallStyle#GROWTH}, start over that many more
 *     ticks and spread to the edge of the box and a little past it;</li>
 *     <li>where a trigger of the map shows an effect, that effect ({@link TriggerEffect}), once per {@value #AREA_EFFECT_STEP} world units of its
 *     area each way.</li>
 * </ul>
 * The layer follows the projectiles of the game view. From the presentation events of the game it hears which unit fired a projectile at what
 * ({@link ProjectileLaunchedEvent}), which shot hit without a projectile ({@link WeaponFiredEvent}), where a projectile ended
 * ({@link ProjectileEndedEvent}) and which unit dies ({@link UnitRemovedEvent}). It takes back what a retracted event started and starts over
 * from the game view when the shown course jumps.
 * <p>
 * An effect is a block sheet of the pack ({@link GameSprites}) whose frames play once in order, {@value #EFFECT_FRAME_TICKS} ticks per frame.
 * Projectiles and effects at a point the person does not see are not drawn. The layer follows the game by its ticks: it draws what the last tick
 * left.
 * <p>
 * A projectile starts where the unit that fired it stands. If that unit fired in the last {@value #FRESH_SHOT_TICKS} ticks, the layer draws the
 * projectile from the first muzzle of the unit as the unit was drawn ({@link ModuleUnitLayer#findMuzzle}), coming onto its path over twice the
 * length of the barrel.
 * <p>
 * The flash {@value #MUZZLE_FLASH} plays at {@value #FLASH_SCALE} of its size, one frame per tick, turned to the barrel. It stays at the muzzle
 * as the unit moves and the barrel recoils. A muzzle that fires later than the first one ({@link FrameMuzzle#getDelay}) flashes when its time
 * comes, if the unit is then still drawn shooting.
 * <p>
 * What leaves a muzzle that the picture of an air unit hides is drawn under the air units ({@link #drawUnderAir}).
 */
public final class EffectLayer implements WorldLayer, AutoCloseable {
    /**
     * The game time one frame of an effect shows for, in ticks.
     */
    public static final int EFFECT_FRAME_TICKS = 2;
    /**
     * The most ticks since the shot of a projectile that is drawn from the muzzle.
     */
    public static final int FRESH_SHOT_TICKS = 3;
    /**
     * The sprite sheet of the flash at a muzzle, which points right from its anchor.
     */
    public static final @NotNull String MUZZLE_FLASH = "fx-muzzle-flash";
    /**
     * The share of its size a muzzle flash is drawn at.
     */
    public static final float FLASH_SCALE = 0.5f;
    /**
     * The sprite sheet of the smaller explosions over a falling building.
     */
    public static final @NotNull String FALL_POP = "fx-explosion-small";
    /**
     * The world units each way an effect of a trigger covers; a larger area shows it more than once.
     */
    public static final int AREA_EFFECT_STEP = 96;

    private static final int CLEAR_WHITE = 0xFFFFFF00;
    private static final int OPAQUE_ALPHA = 0xFF;
    private static final int NO_TICK = -1;

    private static final float HALF = 0.5f;
    private static final float PERCENT = 100;
    private static final float POPS_PER_SIDE = 3;
    private static final int FEWEST_POPS = 2;
    private static final int MOST_POPS = 6;
    private static final float POP_INSET = 0.25f;
    private static final float POP_SPREAD = 0.3f;
    private static final long POP_SEED = 1;
    private static final float SMALLEST_SHOWN_SIZE = 0.1f;
    private static final float ARC = 4;

    /**
     * Holds who fired a projectile at what: the unit, the weapon, the target unit if there is one and the point it was fired at.
     */
    private static final class Launch {
        private final @Nullable Unit source;
        private final @Nullable WeaponType weapon;
        private final @Nullable Unit target;
        private final int targetX;
        private final int targetY;

        private Launch(@NotNull ProjectileLaunchedEvent event) {
            this.source  = event.getCredit().findAttackerUnit();
            this.weapon  = event.getCredit().findWeapon();
            this.target  = event.findTargetUnit();
            this.targetX = event.getTargetX();
            this.targetY = event.getTargetY();
        }
    }

    /**
     * Holds one projectile the layer follows: its view, the flight it was seen in, where the last tick left it, the arc it is drawn on from where
     * it was first seen to its target, and the muzzle it left.
     */
    private static final class Flight {
        private final @NotNull ProjectileView view;
        private final int flight;
        private final @NotNull MotionProfile profile;

        private int x;
        private int y;
        private @NotNull Direction heading;

        private final float lob;
        private final int startX;
        private final int startY;
        private @Nullable Unit target;
        private int targetX;
        private int targetY;

        private boolean muzzled;
        private int sourceX;
        private int sourceY;
        private float muzzleX;
        private float muzzleY;
        private boolean underAir;

        private Flight(@NotNull ProjectileView view, @NotNull MotionProfile profile, float lob, @Nullable Launch launch) {
            this.view    = view;
            this.flight  = view.getFlight();
            this.profile = profile;

            this.x       = view.getX();
            this.y       = view.getY();
            this.heading = view.getHeading();

            this.lob     = launch != null ? lob : 0;
            this.startX  = this.x;
            this.startY  = this.y;
            this.target  = launch != null ? launch.target : null;
            this.targetX = launch != null ? launch.targetX : this.x;
            this.targetY = launch != null ? launch.targetY : this.y;

            this.muzzled  = false;
            this.sourceX  = 0;
            this.sourceY  = 0;
            this.muzzleX  = 0;
            this.muzzleY  = 0;
            this.underAir = false;
        }
    }

    /**
     * Holds one muzzle flash: the projectile that left the unit or the event of the shot without one, the unit and the index of its muzzle, the
     * tick of the shot and the tick the flash starts at, and where the last frame drew the unit and the muzzle.
     */
    private static final class Flash {
        private final @Nullable Projectile projectile;
        private @Nullable PostEvent event;

        private final @NotNull Unit source;
        private final int index;
        private final int shotTick;
        private final int startTick;

        private boolean placed;
        private int sourceX;
        private int sourceY;
        private float muzzleX;
        private float muzzleY;
        private double angle;
        private boolean underAir;

        private Flash(@Nullable Projectile projectile, @Nullable PostEvent event, @NotNull Unit source, int index, int shotTick, int startTick) {
            this.projectile = projectile;
            this.event      = event;

            this.source    = source;
            this.index     = index;
            this.shotTick  = shotTick;
            this.startTick = startTick;

            this.placed   = false;
            this.sourceX  = 0;
            this.sourceY  = 0;
            this.muzzleX  = 0;
            this.muzzleY  = 0;
            this.angle    = 0;
            this.underAir = false;
        }
    }

    /**
     * Holds a shot without a projectile whose muzzle flash waits for the frame that draws the attacker firing: the event of the shot and the
     * attacker.
     */
    private static final class Shot {
        private @Nullable PostEvent event;
        private final @NotNull Unit attacker;

        private Shot(@NotNull PostEvent event, @NotNull Unit attacker) {
            this.event    = event;
            this.attacker = attacker;
        }
    }

    /**
     * Holds one playing effect: the event that started it while a retraction can take it back, its sprite, its place, the tick it starts at and
     * the share of its size it is drawn at.
     */
    private static final class Effect {
        private @Nullable PostEvent event;
        private final @NotNull VisualSprite sprite;

        private final int x;
        private final int y;
        private final int startTick;
        private final float size;

        private Effect(@NotNull PostEvent event, @NotNull VisualSprite sprite, int x, int y, int startTick) {
            this(event, sprite, x, y, startTick, 1);
        }

        private Effect(@NotNull PostEvent event, @NotNull VisualSprite sprite, int x, int y, int startTick, float size) {
            this.event  = event;
            this.sprite = sprite;

            this.x         = x;
            this.y         = y;
            this.startTick = startTick;
            this.size      = size;
        }

        private boolean hasPlayed(int tick) {
            return (tick - this.startTick) / EFFECT_FRAME_TICKS >= this.sprite.getColumnCount();
        }
    }

    /**
     * Notes the units that fire projectiles.
     */
    private final class LaunchListener implements PresentationListener<ProjectileLaunchedEvent> {
        /**
         * Called at a play step with an event of a tick that ran.
         * <p>
         * Notes the unit that fired the projectile until the layer follows its flight.
         *
         * @param event the event
         */
        @Override
        public void onEvent(@NotNull ProjectileLaunchedEvent event) {
            EffectLayer.this.sources.put(event.getProjectile(), new Launch(event));
        }

        /**
         * Called when a rollback took back a predicted event the listener received, or changed it; the changed event comes anew.
         * <p>
         * Drops the flight of the projectile and its muzzle flash.
         *
         * @param event the event the listener received
         */
        @Override
        public void onRetracted(@NotNull ProjectileLaunchedEvent event) {
            EffectLayer layer = EffectLayer.this;
            Projectile projectile = event.getProjectile();

            layer.sources.remove(projectile);
            layer.flights.removeIf(flight -> flight.view.getProjectile() == projectile);
            layer.flashes.removeIf(flash -> flash.projectile == projectile);

            layer.seenTick = NO_TICK;
        }

        /**
         * Called when the shown course jumped.
         * <p>
         * Drops everything the layer shows; it takes up the projectiles in flight at its next drawing.
         */
        @Override
        public void onResync() {
            EffectLayer layer = EffectLayer.this;

            layer.sources.clear();
            layer.flights.clear();
            layer.flashes.clear();
            layer.shots.clear();
            layer.effects.clear();
            layer.startedBursts.clear();
            layer.bursts.clear();

            layer.seenTick = NO_TICK;
        }
    }

    /**
     * Starts and takes back the impacts of the projectiles.
     */
    private final class EndListener implements PresentationListener<ProjectileEndedEvent> {
        /**
         * Called at a play step with an event of a tick that ran.
         * <p>
         * Ends the flight of the projectile with its impact effect.
         *
         * @param event the event
         */
        @Override
        public void onEvent(@NotNull ProjectileEndedEvent event) {
            EffectLayer.this.releaseEffects(event);
            EffectLayer.this.endFlight(event);
        }

        /**
         * Called when a rollback took back a predicted event the listener received, or changed it; the changed event comes anew.
         * <p>
         * Drops the impact effect; the layer takes the projectile up again at its next drawing if it is in flight.
         *
         * @param event the event the listener received
         */
        @Override
        public void onRetracted(@NotNull ProjectileEndedEvent event) {
            EffectLayer.this.effects.removeIf(effect -> effect.event == event);

            EffectLayer.this.seenTick = NO_TICK;
        }
    }

    /**
     * Starts and takes back the hits and the muzzle flashes of the shots without a projectile.
     */
    private final class FireListener implements PresentationListener<WeaponFiredEvent> {
        /**
         * Called at a play step with an event of a tick that ran.
         * <p>
         * Starts the hit effect of a shot without a projectile and lets its muzzle flash wait for the next drawing.
         *
         * @param event the event
         */
        @Override
        public void onEvent(@NotNull WeaponFiredEvent event) {
            EffectLayer.this.releaseEffects(event);
            EffectLayer.this.startHit(event);
        }

        /**
         * Called when a rollback took back a predicted event the listener received, or changed it; the changed event comes anew.
         * <p>
         * Drops the hit effect and the muzzle flash of the shot.
         *
         * @param event the event the listener received
         */
        @Override
        public void onRetracted(@NotNull WeaponFiredEvent event) {
            EffectLayer layer = EffectLayer.this;

            layer.effects.removeIf(effect -> effect.event == event);
            layer.flashes.removeIf(flash -> flash.event == event);
            layer.shots.removeIf(shot -> shot.event == event);
        }
    }

    /**
     * Starts and takes back the effects of the units that die.
     */
    private final class RemovalListener implements PresentationListener<UnitRemovedEvent> {
        /**
         * Called at a play step with an event of a tick that ran.
         * <p>
         * Starts the death effect of the unit and the fall of a building.
         *
         * @param event the event
         */
        @Override
        public void onEvent(@NotNull UnitRemovedEvent event) {
            EffectLayer.this.releaseEffects(event);
            EffectLayer.this.startedBursts.remove(event);
            EffectLayer.this.startDeath(event);
        }

        /**
         * Called when a rollback took back a predicted event the listener received, or changed it; the changed event comes anew.
         * <p>
         * Drops the effects of the death and its burst.
         *
         * @param event the event the listener received
         */
        @Override
        public void onRetracted(@NotNull UnitRemovedEvent event) {
            EffectLayer layer = EffectLayer.this;
            DeathBursts.Burst burst = layer.startedBursts.remove(event);

            layer.effects.removeIf(effect -> effect.event == event);

            if (burst != null) {
                layer.bursts.remove(burst);
            }
        }
    }

    /**
     * Starts and takes back the effects the triggers of the map show.
     */
    private final class TriggerListener implements PresentationListener<TriggerPresentedEvent> {
        /**
         * Called at a play step with an event of a tick that ran.
         * <p>
         * Starts the effect if the event shows one to the viewed player.
         *
         * @param event the event
         */
        @Override
        public void onEvent(@NotNull TriggerPresentedEvent event) {
            EffectLayer layer = EffectLayer.this;
            VisualSprite sprite = event.getKind() == TriggerPresentedEvent.Kind.EFFECT ? layer.triggerEffects.get(event.getEffect()) : null;

            layer.releaseEffects(event);

            if (sprite != null && (event.getPlayer() == null || event.getPlayer() == layer.view.findViewedPlayer())) {
                int columns = Math.max(1, Math.round((float) event.getWidth() / AREA_EFFECT_STEP));
                int rows = Math.max(1, Math.round((float) event.getHeight() / AREA_EFFECT_STEP));

                for (int cell = 0; cell < columns * rows; cell++) {
                    int x = event.getX() + event.getWidth() * (2 * (cell % columns) + 1 - columns) / (2 * columns);
                    int y = event.getY() + event.getHeight() * (2 * (cell / columns) + 1 - rows) / (2 * rows);

                    layer.effects.add(new Effect(event, sprite, x, y, layer.view.getGameTime()));
                }
            }
        }

        /**
         * Called when a rollback took back a predicted event the listener received, or changed it; the changed event comes anew.
         * <p>
         * Drops the effect.
         *
         * @param event the event the listener received
         */
        @Override
        public void onRetracted(@NotNull TriggerPresentedEvent event) {
            EffectLayer.this.effects.removeIf(effect -> effect.event == event);
        }
    }


    /**
     * Finds the sprite of an effect among the block sheets of the pack: one row of frames.
     *
     * @param sprites the block sheets of the pack
     * @param name    the resource id of the sheet, or {@code null} or empty for no effect
     * @return the sprite, or {@code null} for no effect
     * @throws IOException if the pack has no block sheet of that id
     */
    private static @Nullable VisualSprite findSprite(@NotNull GameSprites sprites, @Nullable String name) throws IOException {
        if (name == null || name.isEmpty()) {
            return null;
        }

        DetailSet<ResidentSheet> sheet = sprites.findSheet(ResourceKey.of(name));

        if (sheet == null) {
            throw Exceptions.newIOException("The pack has no block sheet {0}.", name);
        }

        return new VisualSprite(sheet, GameSprites.MATERIAL, 1, 0);
    }


    private final @NotNull Canvas canvas;
    private final @NotNull GameView view;

    private final @NotNull FogOfWarLayer fog;
    private final @NotNull ModuleUnitLayer units;
    private final @NotNull CombatSystem combat;
    private final @NotNull TypeTable<UnitType> unitTable;
    private final @NotNull TypeTable<WeaponType> weaponTable;

    private final @NotNull Map<@NotNull MotionProfile, @NotNull Texture> pictures;
    private final @NotNull Map<@NotNull MotionProfile, @NotNull VisualSprite> impacts;
    private final @NotNull Map<@NotNull UnitType, @NotNull VisualSprite> deaths;
    private final @NotNull Map<@NotNull MotionProfile, @NotNull Float> lobs;
    private final @NotNull Map<@NotNull WeaponType, @NotNull VisualSprite> hits;
    private final @NotNull Map<@NotNull UnitType, @NotNull FallStyle> falls;
    private final @NotNull Map<@NotNull FallStyle, @NotNull VisualSprite> explosions;
    private final @NotNull Map<@NotNull TriggerEffect, @Nullable VisualSprite> triggerEffects;
    private final @Nullable VisualSprite fallPop;
    private final @Nullable VisualSprite muzzleFlash;

    private final @NotNull SpriteDrawer drawer;
    private final @NotNull SpriteDraw effectDraw;
    private final @NotNull SpriteDraw flashDraw;
    private final @NotNull SpriteDraw sizedDraw;
    private final @NotNull DeathBursts bursts;

    private final @NotNull Map<@NotNull Projectile, @NotNull Launch> sources;
    private final @NotNull List<@NotNull Flight> flights;
    private final @NotNull List<@NotNull Flash> flashes;
    private final @NotNull List<@NotNull Shot> shots;
    private final @NotNull List<@NotNull Effect> effects;
    private final @NotNull Map<@NotNull UnitRemovedEvent, DeathBursts.@NotNull Burst> startedBursts;
    private final @NotNull UnitMuzzle muzzle;
    private final @NotNull SplittableRandom random;

    private int seenTick;

    private final @NotNull Subscription launches;
    private final @NotNull Subscription ends;
    private final @NotNull Subscription fires;
    private final @NotNull Subscription removals;
    private final @NotNull Subscription triggers;

    /**
     * Creates an {@link EffectLayer} instance that hears the shots, the projectiles and the deaths of the game until it is closed: uploads the
     * projectile pictures the game's content names from its pack, finds the effect sheets it names among the block sheets and reads the looks
     * of the falls of the factions.
     *
     * @param canvas  the canvas the layer draws on
     * @param view    the read-only view of the game
     * @param content the game's content with its pack
     * @param sprites the block sheets of the pack
     * @param game    the game, which gives the collision boxes and the weapons of the units
     * @param events  the presentation events of the game
     * @param fog     the fog of war, at whose edge the pictures fade
     * @param units   the layer of the units, which finds the muzzles of the units it drew
     * @param puffs   the sheet of the puffs of the bursts ({@link SmokePuffUtils})
     * @throws IOException if a picture or a sheet cannot be read or the pack has no sheet of a named effect
     */
    public EffectLayer(@NotNull Canvas canvas, @NotNull GameView view, @NotNull SmogfrontContent content, @NotNull GameSprites sprites,
                       @NotNull Game game, @NotNull PresentationEventBus events, @NotNull FogOfWarLayer fog,
                       @NotNull ModuleUnitLayer units, @NotNull ParticleSheet puffs) throws IOException {
        ResourceProvider pack = content.getPack();

        this.canvas = canvas;
        this.view   = view;

        this.fog         = fog;
        this.units       = units;
        this.combat      = game.getSystem(CombatSystem.KEY);
        this.unitTable   = game.getContent().getTable(UnitType.KIND);
        this.weaponTable = game.getContent().getTable(WeaponType.KIND);

        this.pictures       = new HashMap<>();
        this.impacts        = new HashMap<>();
        this.deaths         = new HashMap<>();
        this.lobs           = new HashMap<>();
        this.hits           = new HashMap<>();
        this.falls          = new HashMap<>();
        this.explosions     = new HashMap<>();
        this.triggerEffects = new EnumMap<>(TriggerEffect.class);
        this.fallPop        = findSprite(sprites, FALL_POP);
        this.muzzleFlash    = findSprite(sprites, MUZZLE_FLASH);

        this.drawer     = new SpriteDrawer(canvas, List.of(DrawStage.BODY));
        this.effectDraw = new SpriteDraw();
        this.flashDraw  = new SpriteDraw();
        this.sizedDraw  = new SpriteDraw();
        this.bursts     = new DeathBursts(canvas, view, fog, pack);

        this.sources       = new HashMap<>();
        this.flights       = new ArrayList<>();
        this.flashes       = new ArrayList<>();
        this.shots         = new ArrayList<>();
        this.effects       = new ArrayList<>();
        this.startedBursts = new IdentityHashMap<>();
        this.muzzle        = new UnitMuzzle();
        this.random        = new SplittableRandom(POP_SEED);

        this.seenTick = NO_TICK;

        for (MotionProfile profile : content.getMotionProfiles()) {
            String name = content.findValue(profile, CombatProperties.PICTURE);
            VisualSprite impact = findSprite(sprites, content.findValue(profile, CombatProperties.IMPACT));
            Integer lob = content.findValue(profile, CombatProperties.LOB);

            if (name != null && !name.isEmpty()) {
                Picture picture = pack.load(ResourceTypes.PICTURE, ResourceKey.of(name));
                int[] colors = new int[picture.getWidth() * picture.getHeight()];

                picture.getColor().copyValues(0, 0, picture.getWidth(), picture.getHeight(), colors, 0);

                this.pictures.put(profile, canvas.uploadTexture(picture.getWidth(), picture.getHeight(), colors, TextureSampling.LINEAR));
            }

            if (impact != null) {
                this.impacts.put(profile, impact);
            }

            if (lob != null && lob > 0) {
                this.lobs.put(profile, lob / PERCENT);
            }
        }

        for (WeaponType weapon : content.getWeaponTypes()) {
            VisualSprite hit = findSprite(sprites, content.findValue(weapon, CombatProperties.HIT_EFFECT));

            if (hit != null) {
                this.hits.put(weapon, hit);
            }
        }

        FallStyle.Sheets sheets = FallStyle.Sheets.read(pack, puffs);
        Map<Faction, FallStyle> styles = Map.of(content.getSeren(), FallStyle.createSeren(sheets), content.getFaber(), FallStyle.createFaber(sheets),
                                                content.getCaligo(), FallStyle.createCaligo(sheets));

        for (FallStyle style : styles.values()) {
            VisualSprite explosion = findSprite(sprites, style.getExplosion());

            if (explosion != null) {
                this.explosions.put(style, explosion);
            }
        }

        for (TriggerEffect effect : TriggerEffect.values()) {
            this.triggerEffects.put(effect, findSprite(sprites, effect.getSheet()));
        }

        for (UnitType type : content.getUnitTypes()) {
            VisualSprite death = findSprite(sprites, content.findValue(type, SmogfrontUnitProperties.DEATH_EFFECT));
            Faction faction = this.unitTable.get(UnitProperties.FACTION, type);
            FallStyle style = faction != null ? styles.get(faction) : null;

            if (death != null) {
                this.deaths.put(type, death);
            }

            if (style != null && Boolean.TRUE.equals(content.findValue(type, SmogfrontUnitProperties.DEATH_BURST))) {
                this.falls.put(type, style);
            }
        }

        this.launches = events.addListener(ProjectileLaunchedEvent.TYPE, new LaunchListener(), Delivery.PREDICTED);
        this.ends     = events.addListener(ProjectileEndedEvent.TYPE, new EndListener(), Delivery.PREDICTED);
        this.fires    = events.addListener(WeaponFiredEvent.TYPE, new FireListener(), Delivery.PREDICTED);
        this.removals = events.addListener(UnitRemovedEvent.TYPE, new RemovalListener(), Delivery.PREDICTED);
        this.triggers = events.addListener(TriggerPresentedEvent.TYPE, new TriggerListener(), Delivery.PREDICTED);
    }


    /**
     * Lets the playing effects an event object started before play on: the object comes again as another event.
     */
    private void releaseEffects(@NotNull PostEvent event) {
        for (Effect effect : this.effects) {
            if (effect.event == event) {
                effect.event = null;
            }
        }

        for (Flash flash : this.flashes) {
            if (flash.event == event) {
                flash.event = null;
            }
        }

        for (Shot shot : this.shots) {
            if (shot.event == event) {
                shot.event = null;
            }
        }
    }

    /**
     * Starts the hit effect of a shot without a projectile at the edge of the collision box of its target toward the attacker, and lets the
     * muzzle flash of a weapon that flashes wait for the next drawing.
     */
    private void startHit(@NotNull WeaponFiredEvent event) {
        if (event.findProjectile() != null) {
            return;
        }

        WeaponType weapon = event.getMount().getWeapon();
        Unit attacker = event.getAttackerUnit();
        Unit target = event.getTargetUnit();
        VisualSprite hit = this.hits.get(weapon);
        UnitType targetType = target.findType();

        if (hit != null && targetType != null) {
            CollisionShape box = this.unitTable.get(UnitProperties.COLLISION, targetType);
            int targetX = target.getPositionX();
            int targetY = target.getPositionY();

            float towardX = attacker.getPositionX() - targetX;
            float towardY = attacker.getPositionY() - targetY;
            float reachX = towardX > 0 ? box.getRight() / towardX : towardX < 0 ? -box.getLeft() / towardX : Float.POSITIVE_INFINITY;
            float reachY = towardY > 0 ? box.getDown() / towardY : towardY < 0 ? -box.getUp() / towardY : Float.POSITIVE_INFINITY;
            float reach = Math.min(1, Math.min(reachX, reachY));

            if (towardX == 0 && towardY == 0) {
                reach = 0;
            }

            this.effects.add(new Effect(event, hit, targetX + Math.round(towardX * reach), targetY + Math.round(towardY * reach),
                                        this.view.getGameTime()));
        }

        if (this.hasMuzzleFlash(weapon)) {
            this.shots.add(new Shot(event, attacker));
        }
    }

    /**
     * Drops the flight of a projectile that ended and starts the impact effect of its motion profile where the flight was drawn last.
     */
    private void endFlight(@NotNull ProjectileEndedEvent event) {
        for (int index = 0; index < this.flights.size(); index++) {
            Flight flight = this.flights.get(index);

            if (flight.view.getProjectile() == event.getProjectile()) {
                VisualSprite impact = this.impacts.get(flight.profile);

                if (impact != null) {
                    this.effects.add(new Effect(event, impact, flight.x, flight.y, this.view.getGameTime()));
                }

                this.flights.remove(index);

                return;
            }
        }
    }

    /**
     * Starts the death effect of a unit that dies and, if the person sees it, the fall of a building.
     */
    private void startDeath(@NotNull UnitRemovedEvent event) {
        Unit unit = event.getUnit();
        UnitType type = unit.findType();

        if (type == null || unit.getLifecycleState() != UnitLifecycleState.DYING) {
            return;
        }

        Player player = this.view.findViewedPlayer();
        VisualSprite death = this.deaths.get(type);
        FallStyle style = this.falls.get(type);

        if (death != null) {
            this.effects.add(new Effect(event, death, unit.getPositionX(), unit.getPositionY(), this.view.getGameTime()));
        }

        if (style != null && (player == null || this.view.isVisible(player, unit.getPositionX(), unit.getPositionY()))) {
            this.startFall(event, type, style);
        }
    }

    /**
     * Starts the explosions and the burst over a building that falls.
     */
    private void startFall(@NotNull UnitRemovedEvent event, @NotNull UnitType type, @NotNull FallStyle style) {
        Unit unit = event.getUnit();
        CollisionShape box = this.unitTable.get(UnitProperties.COLLISION, type);
        int width = box.getLeft() + box.getRight();
        int height = box.getUp() + box.getDown();
        int tick = this.view.getGameTime();

        float side = (float) Math.sqrt((double) width * height) / DeathBursts.LOUD_REFERENCE_SIDE;
        float size = (float) Math.sqrt(FallStyle.LOUD_SHARE);
        int count = style.isPopping() ? Math.round(style.getLoudShare() * Math.clamp(Math.round(side * POPS_PER_SIDE), FEWEST_POPS, MOST_POPS)) : 0;
        float inset = POP_INSET - POP_SPREAD * (FallStyle.GROWTH - 1);
        int ticks = Math.round(DeathBursts.FIRE_TICKS * FallStyle.GROWTH);

        VisualSprite explosion = this.explosions.get(style);

        this.startedBursts.put(event, this.bursts.start(unit.getPositionX(), unit.getPositionY(), box, style));

        if (explosion != null && size >= SMALLEST_SHOWN_SIZE) {
            this.effects.add(new Effect(event, explosion, unit.getPositionX(), unit.getPositionY(), tick, size));
        }

        for (int index = 0; index < count && this.fallPop != null; index++) {
            int x = unit.getPositionX() - box.getLeft() + Math.round(width * (inset + (1 - 2 * inset) * this.random.nextFloat()));
            int y = unit.getPositionY() - box.getUp() + Math.round(height * (inset + (1 - 2 * inset) * this.random.nextFloat()));

            this.effects.add(new Effect(event, this.fallPop, x, y, tick + index * ticks / count, FallStyle.GROWTH));
        }
    }


    /**
     * Updates the layer's timed visuals before the frame draws: moves the particles of the bursts.
     *
     * @param time the time of the frame, filled again for the next frame
     */
    @Override
    public void update(@NotNull FrameTime time) {
        this.bursts.update(time);
    }

    /**
     * Draws the scorch marks the falls of buildings leave on the ground, a pass of its own under the units.
     *
     * @param viewport the frame's viewport
     */
    public void drawGround(@NotNull ViewTransform viewport) {
        this.bursts.drawGround(viewport);
    }

    /**
     * Draws the layer for a frame: the flying projectiles, the playing effects, the bursts of the falling buildings and the muzzle flashes the
     * person sees.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        int tick = this.view.getGameTime();

        if (tick != this.seenTick) {
            this.track(tick);
        }

        this.moveFlashes(tick);
        this.drawFlights(viewport, false);

        for (Effect effect : this.effects) {
            int color = this.findColor(effect.x, effect.y);

            if (color != CLEAR_WHITE) {
                this.drawEffect(viewport, effect, tick, color);
            }
        }

        this.bursts.draw(viewport);

        this.drawFlashes(viewport, tick, false);
    }

    /**
     * Draws the projectiles and the muzzle flashes that left a hidden muzzle of an air unit, for a pass between the units on the ground and the air
     * units.
     *
     * @param viewport the frame's viewport
     */
    public void drawUnderAir(@NotNull ViewTransform viewport) {
        this.drawFlights(viewport, true);
        this.drawFlashes(viewport, this.view.getGameTime(), true);
    }

    private void drawFlights(@NotNull ViewTransform viewport, boolean underAir) {
        for (Flight flight : this.flights) {
            int color = flight.underAir == underAir ? this.findColor(flight.x, flight.y) : CLEAR_WHITE;

            if (color != CLEAR_WHITE) {
                this.drawFlight(viewport, flight, color);
            }
        }
    }

    private void drawFlashes(@NotNull ViewTransform viewport, int tick, boolean underAir) {
        for (Flash flash : this.flashes) {
            int color = flash.placed && flash.underAir == underAir ? this.findColor(flash.sourceX, flash.sourceY) : CLEAR_WHITE;

            if (color != CLEAR_WHITE) {
                this.drawFlash(viewport, flash, tick, color);
            }
        }
    }

    /**
     * Finds the colour a picture at a world point is multiplied with: white, as opaque as the fog of war is clear there
     * ({@link FogOfWarLayer#findClearness}).
     *
     * @return the packed {@code 0xRRGGBBAA} colour, {@link #CLEAR_WHITE} for a point out of sight
     */
    private int findColor(int x, int y) {
        return CLEAR_WHITE | Math.round(this.fog.findClearness(x, y) * OPAQUE_ALPHA);
    }

    /**
     * Follows the game to a tick: drops the effects and the flashes that have played and the flights whose projectile is gone, moves the others
     * and their targets, takes up the new projectiles of the view, gives them the muzzles they leave and starts the waiting flashes of the shots
     * without a projectile.
     */
    private void track(int tick) {
        List<ProjectileView> projectiles = this.view.getProjectiles();
        int flashLength = this.muzzleFlash != null ? this.muzzleFlash.getColumnCount() : 0;

        this.seenTick = tick;

        this.effects.removeIf(effect -> effect.hasPlayed(tick));
        this.flashes.removeIf(flash -> tick - flash.startTick >= flashLength || tick < flash.shotTick);
        this.flights.removeIf(flight -> flight.view.getFlight() != flight.flight || !projectiles.contains(flight.view));

        for (Flight flight : this.flights) {
            Unit target = flight.target;

            flight.x       = flight.view.getX();
            flight.y       = flight.view.getY();
            flight.heading = flight.view.getHeading();

            if (target != null && target.isInGame()) {
                flight.targetX = target.getPositionX();
                flight.targetY = target.getPositionY();
            } else {
                flight.target = null;
            }
        }

        for (ProjectileView projectile : projectiles) {
            MotionProfile profile = projectile.findMotionProfile();

            if (profile == null || this.isFollowed(projectile)) {
                continue;
            }

            Launch launch = this.sources.get(projectile.getProjectile());
            Flight flight = new Flight(projectile, profile, this.lobs.getOrDefault(profile, 0f), launch);
            Unit source = launch != null ? launch.source : null;

            this.flights.add(flight);

            if (source == null || !source.isInGame() || !this.hasJustFired(source)) {
                continue;
            }

            if (this.units.findMuzzle(source, 0, this.muzzle)) {
                flight.muzzled  = true;
                flight.sourceX  = source.getPositionX();
                flight.sourceY  = source.getPositionY();
                flight.muzzleX  = this.muzzle.getX();
                flight.muzzleY  = this.muzzle.getY();
                flight.underAir = this.muzzle.isHidden() && this.isAirborne(source);
            }

            if (launch.weapon != null && this.hasMuzzleFlash(launch.weapon)) {
                this.startFlashes(source, tick, projectile.getProjectile(), null);
            }
        }

        for (Shot shot : this.shots) {
            if (shot.attacker.isInGame()) {
                this.startFlashes(shot.attacker, tick, null, shot.event);
            }
        }

        this.sources.clear();
        this.shots.clear();
    }

    private boolean isFollowed(@NotNull ProjectileView projectile) {
        for (Flight flight : this.flights) {
            if (flight.view == projectile) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether a unit fired one of its weapons at most {@value #FRESH_SHOT_TICKS} ticks ago.
     */
    private boolean hasJustFired(@NotNull Unit unit) {
        UnitType type = unit.findType();

        if (type == null) {
            return false;
        }

        for (WeaponMount mount : this.unitTable.get(UnitProperties.WEAPONS, type)) {
            int elapsed = this.weaponTable.get(WeaponProperties.COOLDOWN, mount.getWeapon()) - this.combat.getRemainingCooldown(unit, mount);

            if (elapsed >= 0 && elapsed <= FRESH_SHOT_TICKS) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether the shots of a weapon flash at the muzzle.
     */
    private boolean hasMuzzleFlash(@NotNull WeaponType weapon) {
        return Boolean.TRUE.equals(this.weaponTable.get(CombatProperties.MUZZLE_FLASH, weapon));
    }

    private boolean isAirborne(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null && AirProperties.isAirborne(this.unitTable, type);
    }

    /**
     * Starts the flashes of a shot at the muzzles of the unit as the last frame drew it, each when its muzzle fires.
     */
    private void startFlashes(@NotNull Unit source, int tick, @Nullable Projectile projectile, @Nullable PostEvent event) {
        FrameMuzzle muzzles = this.units.findMuzzles(source);

        for (int index = 0; index < muzzles.getCount(); index++) {
            this.flashes.add(new Flash(projectile, event, source, index, tick, tick + muzzles.getDelay(index)));
        }
    }

    /**
     * Moves the flashes that play to the muzzles of their units as this frame drew them. Drops a flash whose time comes when its unit is not drawn
     * shooting, except that of the first muzzle, which plays with the shot. A flash whose unit is not drawn any more stays where it was.
     */
    private void moveFlashes(int tick) {
        this.flashes.removeIf(flash -> tick >= flash.startTick && !this.moveFlash(flash));
    }

    private boolean moveFlash(@NotNull Flash flash) {
        Unit source = flash.source;

        if (!source.isInGame() || !this.units.findMuzzle(source, flash.index, this.muzzle)) {
            return flash.placed;
        }

        if (!flash.placed && flash.index > 0 && !this.muzzle.isShot()) {
            return false;
        }

        flash.placed   = true;
        flash.sourceX  = source.getPositionX();
        flash.sourceY  = source.getPositionY();
        flash.muzzleX  = this.muzzle.getX();
        flash.muzzleY  = this.muzzle.getY();
        flash.angle    = this.muzzle.getAngle();
        flash.underAir = this.muzzle.isHidden() && this.isAirborne(source);

        return true;
    }

    /**
     * Draws the picture of a flying projectile turned to its heading as the screen shows it. A projectile that left a muzzle starts there and
     * comes onto its path over twice the length of the barrel. A projectile that lobs is raised by its arc and turned along it.
     */
    private void drawFlight(@NotNull ViewTransform viewport, @NotNull Flight flight, int color) {
        Texture picture = this.pictures.get(flight.profile);

        if (picture == null) {
            return;
        }

        WorldProjection projection = viewport.getProjection();
        double heading = Math.TAU * flight.heading.getStep() / flight.heading.getResolution().getStepCount();
        float zoom = viewport.getZoom();
        float x = projection.toProjectedX(flight.x, flight.y);
        float y = projection.toProjectedY(flight.x, flight.y);
        float alongX = projection.toProjectedX(flight.x + (float) Math.sin(heading), flight.y - (float) Math.cos(heading)) - x;
        float alongY = projection.toProjectedY(flight.x + (float) Math.sin(heading), flight.y - (float) Math.cos(heading)) - y;

        if (flight.lob > 0) {
            double travel = Math.hypot(flight.x - flight.startX, flight.y - flight.startY);
            double remaining = Math.hypot(flight.targetX - flight.x, flight.targetY - flight.y);
            float share = travel + remaining > 0 ? (float) (travel / (travel + remaining)) : 1;
            float length = (float) (travel + remaining);

            y -= ARC * flight.lob * length * share * (1 - share);
            alongY -= ARC * flight.lob * (1 - 2 * share);
        }

        double angle = Math.atan2(alongY, alongX);

        if (flight.muzzled) {
            float sourceX = projection.toProjectedX(flight.sourceX, flight.sourceY);
            float sourceY = projection.toProjectedY(flight.sourceX, flight.sourceY);
            float barrelX = flight.muzzleX - sourceX;
            float barrelY = flight.muzzleY - sourceY;
            double barrel = Math.hypot(barrelX, barrelY);
            double travel = Math.hypot(x - sourceX, y - sourceY);
            float behind = barrel > 0 ? (float) Math.max(0, 1 - travel / (2 * barrel)) : 0;

            x += barrelX * behind;
            y += barrelY * behind;
        }

        try (CanvasState ignored = this.canvas.save()) {
            this.canvas.translate(viewport.toScreenX(x), viewport.toScreenY(y));
            this.canvas.rotate((float) angle);
            this.canvas.drawTexture(picture, -picture.getWidth() * zoom * HALF, -picture.getHeight() * zoom * HALF, picture.getWidth() * zoom,
                                    picture.getHeight() * zoom, color);
        }
    }

    private void drawEffect(@NotNull ViewTransform viewport, @NotNull Effect effect, int tick, int color) {
        int frameIndex = Math.floorDiv(tick - effect.startTick, EFFECT_FRAME_TICKS);

        if (frameIndex < 0 || frameIndex >= effect.sprite.getColumnCount()) {
            return;
        }

        if (effect.size == 1) {
            this.effectDraw.setTint(color);
            this.drawer.draw(effect.sprite.getSheets(), frameIndex, effect.sprite.getMaterial(), effect.x, effect.y, viewport, this.effectDraw);

            return;
        }

        SpriteLayout layout = effect.sprite.getSheet().getLayout();
        float scale = viewport.getZoom() * effect.size / layout.getUnitsPerPixel();

        this.sizedDraw.setDestinationSize(layout.getBoxWidth() * scale, layout.getBoxHeight() * scale);
        this.sizedDraw.setTint(color);
        this.drawer.draw(effect.sprite.getSheets(), frameIndex, effect.sprite.getMaterial(), effect.x, effect.y, viewport, this.sizedDraw);
    }

    private void drawFlash(@NotNull ViewTransform viewport, @NotNull Flash flash, int tick, int color) {
        VisualSprite sprite = this.muzzleFlash;
        int frameIndex = tick - flash.startTick;

        if (sprite == null || frameIndex < 0 || frameIndex >= sprite.getColumnCount()) {
            return;
        }

        WorldProjection projection = viewport.getProjection();
        SpriteLayout layout = sprite.getSheet().getLayout();
        float scale = viewport.getZoom() * FLASH_SCALE / layout.getUnitsPerPixel();
        int muzzleX = Math.round(flash.muzzleX);
        int muzzleY = Math.round(flash.muzzleY);

        this.flashDraw.setDestinationSize(layout.getBoxWidth() * scale, layout.getBoxHeight() * scale);
        this.flashDraw.setRotation((float) (flash.angle - Math.PI / 2));
        this.flashDraw.setTint(color);
        this.drawer.draw(sprite.getSheets(), frameIndex, sprite.getMaterial(), projection.toWorldX(muzzleX, muzzleY),
                         projection.toWorldY(muzzleX, muzzleY), viewport, this.flashDraw);
    }


    /**
     * Disposes resources: stops hearing the game and releases the pictures of the projectiles and the bursts.
     */
    @Override
    public void close() {
        this.launches.close();
        this.ends.close();
        this.fires.close();
        this.removals.close();
        this.triggers.close();

        for (Texture picture : this.pictures.values()) {
            picture.close();
        }

        this.pictures.clear();
        this.bursts.close();
    }
}
