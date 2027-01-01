package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.animation.AnimationClip;
import org.fogofwarlabs.sc4j.engine.animation.AnimationSet;
import org.fogofwarlabs.sc4j.engine.animation.ClipTimeline;
import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.display.DetailSet;
import org.fogofwarlabs.sc4j.engine.client.projection.WorldProjection;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.material.DrawStage;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidentSheet;
import org.fogofwarlabs.sc4j.engine.client.render.sprite.SpriteDraw;
import org.fogofwarlabs.sc4j.engine.client.view.ConstructionView;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitFacets;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.client.world.layer.PlacementGhost;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.client.world.sprite.SpriteDrawer;
import org.fogofwarlabs.sc4j.engine.client.world.sprite.UnitDrawOrder;
import org.fogofwarlabs.sc4j.engine.client.world.sprite.VisualSprite;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.VisualProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.WeaponProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.UnitLifecycleState;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.movement.Direction;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.rules.combat.WeaponMount;
import org.fogofwarlabs.sc4j.engine.visibility.Sighting;
import org.fogofwarlabs.sc4j.engine.visibility.SightingMemory;
import org.fogofwarlabs.sc4j.smogfront.air.AirProperties;
import org.fogofwarlabs.sc4j.smogfront.air.FlightSystem;
import org.fogofwarlabs.sc4j.smogfront.animation.ConstructionFrames;
import org.fogofwarlabs.sc4j.smogfront.animation.WalkCycles;
import org.fogofwarlabs.sc4j.smogfront.content.FrameMuzzle;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.turret.TurretMount;
import org.fogofwarlabs.sc4j.smogfront.turret.TurretSystem;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the sprites of the units a game view shows, in draw order, each in its owner's team colour, and over the sprite of a unit whose type
 * has a module ({@link SmogfrontUnitProperties#MODULE}) the sprite of the module in the unit's heading.
 * <p>
 * A module shows its first frame, and for the ticks after a shot of the unit's first weapon the frames of the attack program of its
 * animation set for their waits ({@link AnimationKind#ATTACK}), or its frames in order, one frame per tick, if it has no such program. The
 * module of a unit type without weapon plays in a loop the frames of the first program of its animation set for their waits, or its frames
 * in order, one frame per tick, if it has no program: that of a type that repairs while the unit repairs ({@link RepairSystem#isRepairing}),
 * that of any other type always. A dying unit and a unit under construction show no module. A unit without visual or sprite draws nothing,
 * and so does a device a complete building stands on ({@link DeviceSystem#isCapped}).
 * <p>
 * The module of a unit with a turret ({@link SmogfrontUnitProperties#TURRET}) is its turret: it is drawn at the pivot of the turret in the
 * direction of the turret ({@link TurretSystem#getTurretDirection}), over the sprite of the unit and the shadow of the turret under it. A
 * unit that plays the animation of a mode switch ({@link ModeUtils#findAnimation}) shows no turret: the animation
 * shows the whole unit.
 * <p>
 * A wreck ({@link WreckSystem#isWreck}) shows the last frame of its visual in a dull team colour and is drawn before the other units,
 * which stand on it. It fades out over the last {@value #FADE_TICKS} ticks before it rusts away ({@link WreckSystem#getRemainingTime}).
 * <p>
 * A map object and a building ({@link #isRemembered}) stay on the map once the viewed player saw them: while the player does not see such a
 * unit, the layer draws what the player last saw of it ({@link UnitLook}), under the other units, until the player sees its place again
 * ({@link #setSightingMemory}).
 * <p>
 * The layer is drawn under the fog of war, which darkens the units toward the edge of the sight. A unit that comes into the viewed player's
 * sight fades in and one that leaves it fades out where it goes ({@link UnitFades}), with its shadow, module and turret.
 * <p>
 * The layer also draws the progress bars of the work of the units ({@link #drawWork}): a module swap, a repair and a wreck that has lost
 * alloy.
 * <p>
 * The layer notes the gun of each unit it draws, the turret or else the sprite of the unit, so that the muzzle of a unit drawn in the last
 * frame can be found ({@link #findMuzzle}): the muzzles the sheet holds for the drawn frame ({@link FrameMuzzle}).
 * <p>
 * The air units ({@link AirProperties#isAirborne}) are drawn over all units on the ground and hover. Each casts a soft shadow on the ground,
 * apart from it along the light by its altitude ({@link FlightSystem#getAltitude}), under the units on the ground. Another layer can draw between
 * the units on the ground and the air units ({@link #setAirUnderlay}).
 * <p>
 * The layer also draws the ghost of a building that waits for its site ({@link #drawGhost}), at the position the building takes on the site
 * ({@link DeploySites#findPositionOnSite}), so that the ghost stands where the building will.
 */
public final class ModuleUnitLayer implements WorldLayer, PlacementGhost {
    private static final int OPAQUE_WHITE = 0xFFFFFFFF;
    private static final int OPAQUE_ALPHA = 0xFF;
    private static final int WRECK_TEAM_COLOR = 0x4A4640;
    private static final int NO_TEAM_COLOR = 0;

    /**
     * The packed {@code 0xRRGGBBAA} colour of each copy of the frame that makes the shadow of an air unit: black and see-through, so that
     * where all five copies overlap the shadow is about two fifths dark.
     */
    private static final int AIR_SHADOW_COLOR = 0x00000019;
    /**
     * The shifts in world units of the copies of the frame drawn for the shadow of an air unit: one at its place and one two world units to
     * each side, which soften its edge.
     */
    private static final int @NotNull [] SHADOW_SHIFTS_X = {0, -2, 2, 0, 0};
    private static final int @NotNull [] SHADOW_SHIFTS_Y = {0, 0, 0, -2, 2};
    /**
     * How far the shadow of an air unit lies from it on the screen per world unit of its altitude.
     */
    private static final double SHADOW_REACH = 1.2;
    /**
     * The direction the shadow of a point above the ground lies in from the point on the screen, as the baked sprites are lit: to the right
     * and a little down, unit length.
     */
    private static final double SHADOW_X = 0.812;
    private static final double SHADOW_Y = 0.584;

    /**
     * The hover of an air unit at its flight height: its sprite moves up and down by up to {@value #HOVER_HEIGHT} world units, once every
     * {@value #HOVER_TICKS} ticks.
     */
    private static final int HOVER_HEIGHT = 4;
    private static final int HOVER_TICKS = 50;
    /**
     * The ticks the hover of a unit is ahead of that of the unit before it in the pool.
     */
    private static final int HOVER_SHIFT_TICKS = 7;

    /**
     * The last ticks of a wreck before it rusts away, in which it fades out.
     */
    private static final int FADE_TICKS = 200;

    /**
     * The angle above the ground from which the sprites are seen, in degrees.
     */
    private static final double VIEW_DEGREES = 55.0;
    /**
     * The share of a distance on the ground along the y axis that the sprites show, the sine of their view angle.
     */
    private static final double GROUND_DEPTH = Math.sin(Math.toRadians(VIEW_DEGREES));

    /**
     * Gives the colour that shows a sprite by a share: white with the share as its alpha.
     */
    private static int fadeColor(float share) {
        return OPAQUE_WHITE & ~OPAQUE_ALPHA | Math.round(share * OPAQUE_ALPHA);
    }

    /**
     * Gives the colour a wreck is drawn in: opaque white, with an alpha that falls to nothing over the last {@value #FADE_TICKS} ticks
     * before the wreck rusts away.
     */
    private static int fadeColor(int remainingTime) {
        int alpha = Math.clamp((long) remainingTime * OPAQUE_ALPHA / FADE_TICKS, 0, OPAQUE_ALPHA);

        return OPAQUE_WHITE & ~OPAQUE_ALPHA | alpha;
    }

    /**
     * Multiplies two packed {@code 0xRRGGBBAA} colours channel by channel.
     */
    private static int multiplyColor(int first, int second) {
        int result = 0;

        for (int shift = 0; shift < Integer.SIZE; shift += Byte.SIZE) {
            result |= (first >>> shift & OPAQUE_ALPHA) * (second >>> shift & OPAQUE_ALPHA) / OPAQUE_ALPHA << shift;
        }

        return result;
    }

    /**
     * Finds how long a shot moves a module: the ticks of a pass up to the first frame that is held, shown again right after itself.
     */
    private static int findShotLength(@NotNull ClipTimeline shot) {
        for (int index = 1; index < shot.getFrameCount(); index++) {
            if (shot.getFrame(index) == shot.getFrame(index - 1)) {
                return shot.getStartTick(index);
            }
        }

        return shot.getLength();
    }


    private final @NotNull GameView view;
    private final @NotNull GameSprites sprites;
    private final @NotNull UnitFades fades;

    private final @NotNull Game game;
    private final @NotNull TypeTable<UnitType> unitTypes;

    private final @Nullable VisualSprite @NotNull [] modules;
    private final int @NotNull [] cooldowns;
    private final boolean @NotNull [] mapObjects;

    private final @NotNull TurretMount @NotNull [] turrets;
    private final @Nullable VisualSprite @NotNull [] turretShadows;
    private final @Nullable ClipTimeline @NotNull [] shots;
    private final int @NotNull [] shotLengths;
    private final @Nullable ClipTimeline @NotNull [] loops;

    private final @Nullable VisualSprite @NotNull [] guns;
    private final int @NotNull [] gunFrames;
    private final float @NotNull [] gunX;
    private final float @NotNull [] gunY;
    private final int @NotNull [] gunDrawn;

    private @Nullable WorldLayer airUnderlay;
    private final @NotNull MutablePoint ghostPosition;

    private final @Nullable UnitLook @NotNull [] looks;
    private final @NotNull Map<@NotNull Sighting, @NotNull UnitLook> sightingLooks;
    private @Nullable UnitLook drawnLook;
    private int sightingTime;
    private @Nullable SightingMemory sightingMemory;

    private int frame;
    private int tint;

    private final @NotNull SpriteDrawer drawer;
    private final @NotNull SpriteDraw draw;
    private final @NotNull UnitDrawOrder order;
    private final @NotNull WorkBars bars;
    private final @NotNull WalkCycles walks;
    private final @NotNull ConstructionFrames constructions;

    /**
     * Creates a {@link ModuleUnitLayer} instance.
     *
     * @param canvas  the canvas the layer draws on
     * @param view    the read-only view of the game
     * @param sprites the sprites of the visuals of the game's content and the sheets of the shadows of the turrets
     * @param game    the game, which gives the modules of the unit types and the time since a unit's last shot
     */
    public ModuleUnitLayer(@NotNull Canvas canvas, @NotNull GameView view, @NotNull GameSprites sprites, @NotNull Game game) {
        TypeTable<UnitType> types = game.getContent().getTable(UnitType.KIND);
        TypeTable<WeaponType> weapons = game.getContent().getTable(WeaponType.KIND);
        TypeTable<VisualType> visuals = game.getContent().getTable(VisualType.KIND);
        int capacity = game.getPool(Unit.KIND).getCapacity() + 1;

        VisualSprite[] moduleSprites = new VisualSprite[types.getTypeCount()];
        int[] weaponCooldowns = new int[types.getTypeCount()];
        boolean[] withoutHitPoints = new boolean[types.getTypeCount()];

        TurretMount[] typeTurrets = new TurretMount[types.getTypeCount()];
        VisualSprite[] shadowSprites = new VisualSprite[types.getTypeCount()];
        ClipTimeline[] moduleShots = new ClipTimeline[types.getTypeCount()];
        int[] moduleShotLengths = new int[types.getTypeCount()];
        ClipTimeline[] moduleLoops = new ClipTimeline[types.getTypeCount()];

        for (UnitType type : game.getContent().getDefinition().getTypes(UnitType.KIND).getTypes()) {
            VisualType module = types.get(SmogfrontUnitProperties.MODULE, type);
            List<WeaponMount> mounts = types.get(UnitProperties.WEAPONS, type);
            TurretMount turret = types.get(SmogfrontUnitProperties.TURRET, type);
            AnimationSet moduleSet = module != null ? visuals.get(VisualProperties.ANIMATION_SET, module) : null;
            AnimationClip attack = moduleSet != null ? moduleSet.findClip(AnimationKind.ATTACK) : null;
            VisualSprite moduleSprite = module != null ? sprites.findSprite(module, null) : null;
            DetailSet<ResidentSheet> shadow = turret.getShadow().isEmpty() ? null : sprites.findSheet(ResourceKey.of(turret.getShadow()));
            ClipTimeline shot = attack != null ? attack.findTimeline() : null;
            int index = types.indexOf(type);

            moduleSprites[index]   = moduleSprite;
            weaponCooldowns[index] = mounts.isEmpty() ? 0 : weapons.get(WeaponProperties.COOLDOWN, mounts.getFirst().getWeapon());

            withoutHitPoints[index] = types.get(UnitProperties.HIT_POINTS, type) <= 0 && types.get(UnitProperties.VISUAL, type) != null;

            typeTurrets[index]   = turret;
            shadowSprites[index] = shadow != null && moduleSprite != null
                                   ? new VisualSprite(shadow, GameSprites.MATERIAL, moduleSprite.getRowCount(), 0)
                                   : null;

            moduleShots[index]       = shot;
            moduleShotLengths[index] = shot != null ? findShotLength(shot) : 0;
            moduleLoops[index]       = moduleSet != null && moduleSet.getAnimationCount() > 0 ? moduleSet.getClip(0).findTimeline() : null;
        }

        this.view    = view;
        this.sprites = sprites;
        this.fades   = new UnitFades(view, game);

        this.game      = game;
        this.unitTypes = types;

        this.modules    = moduleSprites;
        this.cooldowns  = weaponCooldowns;
        this.mapObjects = withoutHitPoints;

        this.turrets       = typeTurrets;
        this.turretShadows = shadowSprites;
        this.shots         = moduleShots;
        this.shotLengths   = moduleShotLengths;
        this.loops         = moduleLoops;

        this.guns      = new VisualSprite[capacity];
        this.gunFrames = new int[capacity];
        this.gunX      = new float[capacity];
        this.gunY      = new float[capacity];
        this.gunDrawn  = new int[capacity];

        this.airUnderlay   = null;
        this.ghostPosition = new MutablePoint();

        this.looks          = new UnitLook[capacity];
        this.sightingLooks  = new IdentityHashMap<>();
        this.drawnLook      = null;
        this.sightingTime   = 0;
        this.sightingMemory = null;

        this.frame = 0;
        this.tint  = OPAQUE_WHITE;

        this.drawer        = new SpriteDrawer(canvas, List.of(DrawStage.BODY));
        this.draw          = new SpriteDraw();
        this.order         = new UnitDrawOrder();
        this.bars          = new WorkBars(canvas, view, game);
        this.walks         = new WalkCycles(game);
        this.constructions = new ConstructionFrames(game);
    }

    /**
     * Sets the memory of what the viewed player last saw, whose sightings the layer draws where it draws units. The game screen sets the memory it
     * keeps and sets it again when it builds a new one.
     *
     * @param memory the memory, or {@code null} for none
     */
    @Override
    public void setSightingMemory(@Nullable SightingMemory memory) {
        this.sightingMemory = memory;
    }

    /**
     * Sets the layer that is drawn over the units on the ground and under the air units.
     *
     * @param airUnderlay the layer, or {@code null} for none
     */
    public void setAirUnderlay(@Nullable WorldLayer airUnderlay) {
        this.airUnderlay = airUnderlay;
    }

    /**
     * Checks whether the player remembers a unit out of sight: it is a map object, whose type has a visual and no hit points, or a structure,
     * and no complete building stands on it ({@link DeviceSystem#isCapped}).
     *
     * @param unit the unit
     * @return {@code true} if the player remembers the unit, {@code false} otherwise
     */
    public boolean isRemembered(@NotNull Unit unit) {
        UnitType type = unit.findType();

        if (type == null || this.game.getSystem(DeviceSystem.KEY).isCapped(unit)) {
            return false;
        }

        return this.mapObjects[this.unitTypes.indexOf(type)] || this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE);
    }


    /**
     * Updates the layer's timed visuals before the frame draws: moves the fades of the units at the edge of the sight.
     *
     * @param time the time of the frame, filled again for the next frame
     */
    @Override
    public void update(@NotNull FrameTime time) {
        this.fades.update(time);
    }

    /**
     * Draws the layer for a frame.
     * <p>
     * Draws what the player last saw of each map object out of sight, then the sprite of each visible wreck, then the shadows of the
     * visible air units, then the sprite of each other visible unit on the ground and its module or turret, then the layer under the air units
     * if one is set, then the sprites of the visible air units.
     *
     * @param viewport the frame's viewport
     * @throws IOException if the layer under the air units cannot be drawn
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) throws IOException {
        Player player = this.view.findViewedPlayer();
        WorldProjection projection = viewport.getProjection();
        SightingMemory memory = this.sightingMemory;
        DeviceSystem devices = this.game.getSystem(DeviceSystem.KEY);

        this.frame++;

        if (memory != null && memory.getPlayer() == player) {
            this.drawSightings(viewport, memory);
        }

        List<Unit> units = this.order.sort(this.view, projection);

        this.drawUnits(viewport, units, devices, true, false);
        this.drawAirShadows(viewport, units, devices);
        this.drawUnits(viewport, units, devices, false, false);

        if (this.airUnderlay != null) {
            this.airUnderlay.draw(viewport);
        }

        this.drawUnits(viewport, units, devices, false, true);
    }

    /**
     * Draws the progress bars of the work of the units the viewed player sees, for a pass after the fog of war.
     *
     * @param viewport the frame's viewport
     */
    public void drawWork(@NotNull ViewTransform viewport) {
        this.bars.draw(viewport);
    }

    /**
     * Draws the sprites of the visible units in draw order: of the wrecks, or of every other unit with its module or turret, of the units on
     * the ground or of the air units ({@link AirProperties#isAirborne}). An air unit hovers ({@link #findHover}).
     */
    private void drawUnits(@NotNull ViewTransform viewport, @NotNull List<@NotNull Unit> units, @NotNull DeviceSystem devices,
                           boolean wrecks, boolean air) {
        WorldProjection projection = viewport.getProjection();
        WreckSystem wreckSystem = this.game.getSystem(WreckSystem.KEY);

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);
            Player owner = unitView.findOwner();
            UnitType type = unitView.findType();
            VisualType visual = unitView.findVisualType();

            if (owner == null || type == null || visual == null || !this.isShown(unit, unitView, devices, wrecks, air)) {
                continue;
            }

            this.tint = fadeColor(this.fades.getShare(unit));

            VisualSprite sprite = this.sprites.findSprite(visual, unitView.findAnimationKind());
            Direction screenDirection = projection.toScreenDirection(unitView.getHeading());
            int x = unitView.getX();
            int y = air ? unitView.getY() - this.findHover(unit, type) : unitView.getY();

            int teamColor = wrecks ? WRECK_TEAM_COLOR : this.view.getPlayerView(owner).getColor();
            VisualSprite module = this.modules[this.unitTypes.indexOf(type)];
            boolean turretType = this.turrets[this.unitTypes.indexOf(type)].isTurret();
            boolean turret = turretType && module != null && sprite != null && this.showsTurret(unit);

            this.drawnLook = this.startLook(unit, type);

            if (turret) {
                this.drawTurret(viewport, unit, unitView, type, sprite, module, teamColor, true);
            }

            if (sprite != null) {
                int color = wrecks ? fadeColor(wreckSystem.getRemainingTime(unit)) : OPAQUE_WHITE;
                int frameIndex = sprite.selectFrame(this.selectFrame(unit, unitView, sprite), screenDirection);

                this.drawPart(viewport, sprite, frameIndex, x, y, teamColor, color);
                this.noteGun(unit, sprite, frameIndex, projection, x, y);
            }

            if (turret) {
                this.drawTurret(viewport, unit, unitView, type, sprite, module, teamColor, false);
            } else if (!turretType && module != null && unit.getLifecycleState() == UnitLifecycleState.COMPLETE) {
                int frameIndex = module.selectFrame(this.selectModuleFrame(unit, type, module), screenDirection);

                this.drawPart(viewport, module, frameIndex, x, y, teamColor, OPAQUE_WHITE);
            }
        }
    }

    /**
     * Finds how far an air unit hovers over its place: up to {@value #HOVER_HEIGHT} world units up and down, once every
     * {@value #HOVER_TICKS} ticks, from a start of its own, in the share of its flight height it flies at ({@link FlightSystem#getAltitude}).
     */
    private int findHover(@NotNull Unit unit, @NotNull UnitType type) {
        int height = this.unitTypes.get(AirProperties.FLIGHT_HEIGHT, type);

        if (height <= 0) {
            return 0;
        }

        int altitude = this.game.getSystem(FlightSystem.KEY).getAltitude(unit);
        double angle = Math.TAU * ((this.view.getGameTime() + unit.getIndex() * HOVER_SHIFT_TICKS) % HOVER_TICKS) / HOVER_TICKS;

        return (int) Math.round(HOVER_HEIGHT * Math.sin(angle) * altitude / height);
    }

    /**
     * Draws the shadow of each visible air unit on the ground: the silhouette of its frame, dark, see-through and soft-edged, apart from it
     * on the screen as the light falls on the baked sprites, by {@value #SHADOW_REACH} times its altitude ({@link FlightSystem#getAltitude}),
     * so that the shadow meets the unit on the ground.
     */
    private void drawAirShadows(@NotNull ViewTransform viewport, @NotNull List<@NotNull Unit> units, @NotNull DeviceSystem devices) {
        WorldProjection projection = viewport.getProjection();
        FlightSystem flight = this.game.getSystem(FlightSystem.KEY);

        for (int index = 0; index < units.size(); index++) {
            Unit unit = units.get(index);
            UnitView unitView = this.view.getUnitView(unit);
            UnitType type = unitView.findType();
            VisualType visual = unitView.findVisualType();
            VisualSprite sprite = visual != null ? this.sprites.findSprite(visual, unitView.findAnimationKind()) : null;

            if (type == null || sprite == null || unitView.findOwner() == null || !this.isShown(unit, unitView, devices, false, true)) {
                continue;
            }

            double reach = flight.getAltitude(unit) * SHADOW_REACH;
            int color = multiplyColor(AIR_SHADOW_COLOR, fadeColor(this.fades.getShare(unit)));
            int x = unitView.getX() + (int) Math.round(reach * SHADOW_X);
            int y = unitView.getY() + (int) Math.round(reach * SHADOW_Y);
            int frameIndex = sprite.selectFrame(this.selectFrame(unit, unitView, sprite), projection.toScreenDirection(unitView.getHeading()));

            for (int copy = 0; copy < SHADOW_SHIFTS_X.length; copy++) {
                this.drawTinted(viewport, sprite.getSheets(), frameIndex, x + SHADOW_SHIFTS_X[copy], y + SHADOW_SHIFTS_Y[copy], NO_TEAM_COLOR, color);
            }
        }
    }

    /**
     * Checks whether a pass draws a unit: it is placed, visible to the viewed player or still fading out and not capped, and a wreck or not and
     * an air unit or not as the pass draws them.
     */
    private boolean isShown(@NotNull Unit unit, @NotNull UnitView unitView, @NotNull DeviceSystem devices, boolean wrecks, boolean air) {
        UnitType type = unitView.findType();

        return type != null && unitView.isPlaced() && this.game.getSystem(WreckSystem.KEY).isWreck(unit) == wrecks &&
               AirProperties.isAirborne(this.unitTypes, type) == air && this.fades.getShare(unit) > 0 && !devices.isCapped(unit);
    }

    /**
     * Checks whether a unit of a type with a turret shows its turret: it is complete and it plays no animation of a mode switch.
     */
    private boolean showsTurret(@NotNull Unit unit) {
        if (unit.getLifecycleState() != UnitLifecycleState.COMPLETE) {
            return false;
        }

        return ModeUtils.findAnimation(this.game, unit) == null;
    }

    /**
     * Draws the turret of a unit at its pivot in the direction of the turret: its shadow, which lies under the sprite of the unit, or its
     * module. The pivot lies ahead of and beside the position of the unit along the facing the sprite of the unit shows, or along the
     * heading of the hull for a sprite with one facing.
     */
    private void drawTurret(@NotNull ViewTransform viewport, @NotNull Unit unit, @NotNull UnitView unitView, @NotNull UnitType type,
                            @NotNull VisualSprite sprite, @NotNull VisualSprite module, int teamColor, boolean shadow) {
        WorldProjection projection = viewport.getProjection();
        TurretSystem turretSystem = this.game.getSystem(TurretSystem.KEY);
        TurretMount turret = this.turrets[this.unitTypes.indexOf(type)];
        Direction turretDirection = projection.toScreenDirection(turretSystem.getTurretDirection(unit));
        Direction hullDirection = projection.toScreenDirection(turretSystem.getHullDirection(unit));

        int hullRow = sprite.selectFrame(0, hullDirection) / sprite.getColumnCount();
        double angle = sprite.getRowCount() > 1 ? Math.TAU * hullRow / sprite.getRowCount()
                                                : Math.TAU * hullDirection.getStep() / hullDirection.getResolution().getStepCount();
        int x = unitView.getX() + (int) Math.round(turret.getForward() * Math.sin(angle) + turret.getSide() * Math.cos(angle));
        int y = unitView.getY() + (int) Math.round((turret.getSide() * Math.sin(angle) - turret.getForward() * Math.cos(angle)) * GROUND_DEPTH);

        if (!shadow) {
            int frameIndex = module.selectFrame(this.selectModuleFrame(unit, type, module), turretDirection);

            this.drawPart(viewport, module, frameIndex, x, y, teamColor, OPAQUE_WHITE);
            this.noteGun(unit, module, frameIndex, projection, x, y);

            return;
        }

        VisualSprite shadowSprite = this.turretShadows[this.unitTypes.indexOf(type)];

        if (shadowSprite != null) {
            this.drawPart(viewport, shadowSprite, shadowSprite.selectFrame(0, turretDirection), x, y, teamColor, OPAQUE_WHITE);
        }
    }

    /**
     * Draws what the viewed player remembers of each map object that left the game or that the player does not see; a wreck in its dull team
     * colour with the last frame of its visual.
     */
    private void drawSightings(@NotNull ViewTransform viewport, @NotNull SightingMemory memory) {
        WorldProjection projection = viewport.getProjection();
        Player player = memory.getPlayer();
        List<Sighting> sightings = this.order.sort(memory, projection);

        if (this.view.getGameTime() != this.sightingTime) {
            this.sightingTime = this.view.getGameTime();

            this.sightingLooks.keySet().retainAll(memory.getSightings());
        }

        for (int index = 0; index < sightings.size(); index++) {
            Sighting sighting = sightings.get(index);
            Unit unit = sighting.findUnit();
            Player owner = sighting.findOwner();
            VisualType visual = sighting.findVisualType();
            VisualSprite sprite = visual != null ? this.sprites.findSprite(visual, sighting.findAnimationKind()) : null;

            if (unit != null && this.view.isUnitVisible(player, unit)) {
                this.sightingLooks.remove(sighting);

                continue;
            }

            if (owner == null || sprite == null) {
                continue;
            }

            UnitLook look = this.sightingLooks.get(sighting);

            if (look == null) {
                look = new UnitLook(unit != null ? this.looks[unit.getIndex()] : null);

                this.sightingLooks.put(sighting, look);
            }

            this.tint = OPAQUE_WHITE;

            if (look.isDrawn()) {
                this.drawLook(viewport, look, this.view.getPlayerView(owner).getColor());

                continue;
            }

            boolean wreck = this.game.getSystem(WreckSystem.KEY).isWreck(sighting.getType());
            int frameIndex = sprite.selectFrame(wreck ? sprite.getColumnCount() - 1 : sighting.getVisualFrame(),
                                                projection.toScreenDirection(sighting.getHeading()));

            this.drawSheet(viewport, sprite.getSheets(), frameIndex,
                           sighting.getX(), sighting.getY(), wreck ? WRECK_TEAM_COLOR : this.view.getPlayerView(owner).getColor(), OPAQUE_WHITE);
        }
    }

    /**
     * Draws what the viewed player last saw of a building: the shadow of its turret, its sprite and its turret or module.
     */
    private void drawLook(@NotNull ViewTransform viewport, @NotNull UnitLook look, int teamColor) {
        for (int index = 0; index < look.getPartCount(); index++) {
            this.drawSheet(viewport, look.getSprite(index).getSheets(), look.getFrame(index),
                           look.getX(index), look.getY(index), teamColor, OPAQUE_WHITE);
        }
    }

    /**
     * Selects the frame number of a unit's sprite: the last frame for a wreck, the frame at the progress of its construction
     * ({@link ConstructionFrames}) while it is under construction, else the frame of its walk cycle at the distance it moved
     * ({@link WalkCycles}) while it walks, else the frame its animation shows.
     */
    private int selectFrame(@NotNull Unit unit, @NotNull UnitView unitView, @NotNull VisualSprite sprite) {
        VisualType visual = unitView.findVisualType();

        if (this.game.getSystem(WreckSystem.KEY).isWreck(unit)) {
            return sprite.getColumnCount() - 1;
        }

        ConstructionView construction = unitView.find(UnitFacets.CONSTRUCTION);

        if (visual != null && construction != null) {
            return this.constructions.selectFrame(unit, visual, construction.getProgress(), unitView.getVisualFrame());
        }

        return visual != null ? this.walks.selectFrame(unit, visual, unitView.getX(), unitView.getY(), unitView.getVisualFrame())
                              : unitView.getVisualFrame();
    }

    /**
     * Selects the frame number of a unit's module: the ticks since the last shot of the unit's first weapon while the module has a frame for
     * them, else the first frame; for a unit type without weapon the frame of the loop at the game time, each unit a frame later than the
     * unit before it, or the first frame while a unit whose type repairs does not repair.
     */
    private int selectModuleFrame(@NotNull Unit unit, @NotNull UnitType type, @NotNull VisualSprite module) {
        int cooldown = this.cooldowns[this.unitTypes.indexOf(type)];

        if (cooldown <= 0) {
            RepairSystem repairs = this.game.getSystem(RepairSystem.KEY);
            boolean looping = repairs.getRepairRate(type) <= 0 || repairs.isRepairing(unit);
            ClipTimeline loop = this.loops[this.unitTypes.indexOf(type)];

            if (!looping) {
                return 0;
            }

            if (loop != null) {
                return loop.selectFrame((this.view.getGameTime() + unit.getIndex() * loop.getLength() / module.getColumnCount()) % loop.getLength());
            }

            return (this.view.getGameTime() + unit.getIndex()) % module.getColumnCount();
        }

        ClipTimeline shot = this.shots[this.unitTypes.indexOf(type)];
        CombatSystem combat = this.game.getSystem(CombatSystem.KEY);
        List<WeaponMount> mounts = combat.getMounts(unit);
        int remaining = mounts.isEmpty() ? 0 : combat.getRemainingCooldown(unit, mounts.getFirst());
        int elapsed = cooldown - remaining;

        if (remaining <= 0 || elapsed < 0) {
            return 0;
        }

        if (shot != null) {
            return elapsed < this.shotLengths[this.unitTypes.indexOf(type)] ? shot.selectFrame(elapsed) : 0;
        }

        return elapsed < module.getColumnCount() ? elapsed : 0;
    }

    /**
     * Notes the gun of a unit drawn in this frame: the sprite, its frame and the projected point of its anchor.
     */
    private void noteGun(@NotNull Unit unit, @NotNull VisualSprite gun, int frameIndex, @NotNull WorldProjection projection, int x, int y) {
        int index = unit.getIndex();

        this.guns[index]      = gun;
        this.gunFrames[index] = frameIndex;
        this.gunX[index]      = projection.toProjectedX(x, y);
        this.gunY[index]      = projection.toProjectedY(x, y);
        this.gunDrawn[index]  = this.frame;
    }

    /**
     * Finds the muzzles of a unit drawn in the last frame: those the sheet of its turret, or else of its sprite, holds for the drawn frame.
     *
     * @param unit the unit
     * @return the muzzles, {@link FrameMuzzle#NONE} for a unit that was not drawn in the last frame or whose sheet has none
     */
    public @NotNull FrameMuzzle findMuzzles(@NotNull Unit unit) {
        int index = unit.getIndex();
        VisualSprite gun = this.guns[index];

        if (gun == null || this.gunDrawn[index] != this.frame) {
            return FrameMuzzle.NONE;
        }

        return gun.getSheet().getLayout().getValues(FrameMuzzle.PROPERTY).get(this.gunFrames[index]);
    }

    /**
     * Finds one of the muzzles of a unit drawn in the last frame ({@link #findMuzzles}).
     *
     * @param unit   the unit
     * @param index  the index of the muzzle
     * @param muzzle receives the muzzle
     * @return {@code true} if the unit was drawn in the last frame and has the muzzle, {@code false} otherwise
     */
    public boolean findMuzzle(@NotNull Unit unit, int index, @NotNull UnitMuzzle muzzle) {
        FrameMuzzle muzzles = this.findMuzzles(unit);
        int unitIndex = unit.getIndex();
        VisualSprite gun = this.guns[unitIndex];

        if (gun == null || index >= muzzles.getCount()) {
            return false;
        }

        muzzle.set(muzzles, index, this.gunX[unitIndex], this.gunY[unitIndex], 1.0f / gun.getSheet().getLayout().getUnitsPerPixel());

        return true;
    }

    /**
     * Draws the ghost of a building type at a world position.
     * <p>
     * Draws the standing frame of the sprite of the type's visual anchored at the position of the building on the site around the given center
     * ({@link DeploySites#findPositionOnSite}), as the building stands there, in the local player's team colour, or that of the first player
     * without a local player, multiplied by the colour; a type without a sprite draws nothing.
     *
     * @param viewport the frame's viewport
     * @param type     the building type
     * @param x        the world x of the building's position, the center of its footprint
     * @param y        the world y of the building's position, the center of its footprint
     * @param color    the packed {@code 0xRRGGBBAA} colour the picture is multiplied by, its alpha the ghost's opacity
     */
    @Override
    public void drawGhost(@NotNull ViewTransform viewport, @NotNull UnitType type, int x, int y, int color) {
        VisualSprite sprite = this.sprites.findUnitSprite(type);
        Player owner = this.view.findLocalPlayer();
        List<Player> players = this.view.getPlayers();

        if (sprite == null) {
            return;
        }

        if (owner == null && !players.isEmpty()) {
            owner = players.getFirst();
        }

        int teamColor = owner != null ? this.view.getPlayerView(owner).getColor() : NO_TEAM_COLOR;

        this.game.getSystem(DeploySites.KEY).findPositionOnSite(type, x, y, this.ghostPosition);
        this.drawTinted(viewport, sprite.getSheets(), sprite.selectStandingFrame(),
                        this.ghostPosition.getX(), this.ghostPosition.getY(), teamColor, color);
    }

    /**
     * Starts the look of a unit before it is drawn, if the viewed player remembers buildings of its type.
     *
     * @return the emptied look of the unit, or {@code null} for a unit without a look
     */
    private @Nullable UnitLook startLook(@NotNull Unit unit, @NotNull UnitType type) {
        if (!this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE) || this.mapObjects[this.unitTypes.indexOf(type)]) {
            return null;
        }

        UnitLook look = this.looks[unit.getIndex()];

        if (look == null) {
            look = new UnitLook(null);

            this.looks[unit.getIndex()] = look;
        }

        look.clear();

        return look;
    }

    /**
     * Draws a frame of a sprite of the drawn unit and adds it to the unit's look.
     */
    private void drawPart(@NotNull ViewTransform viewport, @NotNull VisualSprite sprite, int frameIndex, int x, int y, int teamColor, int color) {
        if (this.drawnLook != null) {
            this.drawnLook.add(sprite, frameIndex, x, y);
        }

        this.drawSheet(viewport, sprite.getSheets(), frameIndex, x, y, teamColor, color);
    }

    /**
     * Draws a frame of a sheet with its anchor at a world point, in the tint of the drawn unit.
     */
    private void drawSheet(@NotNull ViewTransform viewport, @NotNull DetailSet<ResidentSheet> sheets, int frameIndex,
                           int x, int y, int teamColor, int color) {
        this.drawTinted(viewport, sheets, frameIndex, x, y, teamColor, multiplyColor(color, this.tint));
    }

    /**
     * Draws a frame of a sheet with its anchor at a world point, in a team colour, packed {@code 0xRRGGBB}, multiplied by a colour.
     */
    private void drawTinted(@NotNull ViewTransform viewport, @NotNull DetailSet<ResidentSheet> sheets, int frameIndex,
                            int x, int y, int teamColor, int color) {
        this.draw.setTeamColor(teamColor << Byte.SIZE | OPAQUE_ALPHA);
        this.draw.setTint(color);
        this.drawer.draw(sheets, frameIndex, GameSprites.MATERIAL, x, y, viewport, this.draw);
    }
}
