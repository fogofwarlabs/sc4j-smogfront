package org.fogofwarlabs.sc4j.smogfront.animation;

import org.fogofwarlabs.sc4j.engine.animation.AnimationClip;
import org.fogofwarlabs.sc4j.engine.animation.AnimationSet;
import org.fogofwarlabs.sc4j.engine.animation.ClipTimeline;
import org.fogofwarlabs.sc4j.engine.animation.system.AnimationSystem;
import org.fogofwarlabs.sc4j.engine.animation.system.VisualState;
import org.fogofwarlabs.sc4j.engine.content.definition.MotionProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.VisualProperties;
import org.fogofwarlabs.sc4j.engine.content.property.IntProperty;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.AnimationKind;
import org.fogofwarlabs.sc4j.engine.content.type.MotionProfile;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.VisualType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Gives the frames of the walk and drive clips of the units by the distance they move, for the client: a unit whose running animation is
 * {@link AnimationKind#WALK} shows the frame of its walk program at the share of a cycle it has moved through, so its feet and wheels keep pace
 * with its current speed and stand still while it does not move.
 * <p>
 * A cycle covers the distance the clip was made for: the clip speed of the unit type's motion profile ({@link #CLIP_SPEED}) for the ticks
 * the walk program shows its frames in one pass. A unit type without clip speed, and a visual whose walk program waits no tick, shows the
 * frame of the animation system. The distance of each unit is kept per unit index on the client and is never part of the game's state; a
 * jump of more than {@value #MAXIMUM_STEP} world units between two looks at a unit does not count.
 */
public final class WalkCycles {
    /**
     * The speed the walk and drive clips of the units of the motion profile were made for, fixed-point world units per tick like
     * {@link MotionProperties#TOP_SPEED}; {@code 0} by default, clips that play at the rate of their programs.
     */
    public static final @NotNull IntProperty CLIP_SPEED = new IntProperty("clipSpeed");

    /**
     * The longest move between two looks at a unit, in world units, that advances its cycle.
     */
    public static final int MAXIMUM_STEP = 64;

    private static final int FIXED_POINT_ONE = 256;
    private static final int NO_POSITION = Integer.MIN_VALUE;
    private static final int INITIAL_UNITS = 256;

    private final @NotNull Game game;
    private final @NotNull TypeTable<UnitType> unitTypes;
    private final @NotNull TypeTable<VisualType> visualTypes;

    private final int @NotNull [] clipSpeeds;
    private final @Nullable ClipTimeline @NotNull [] cycles;

    private int @NotNull [] lastX;
    private int @NotNull [] lastY;
    private double @NotNull [] shares;

    /**
     * Creates a {@link WalkCycles} instance.
     *
     * @param game the game, which gives the content, the running animations and the units
     */
    public WalkCycles(@NotNull Game game) {
        TypeTable<UnitType> types = game.getContent().getTable(UnitType.KIND);
        TypeTable<MotionProfile> profiles = game.getContent().getTable(MotionProfile.KIND);
        TypeTable<VisualType> visuals = game.getContent().getTable(VisualType.KIND);
        int[] speeds = new int[types.getTypeCount()];
        ClipTimeline[] walkCycles = new ClipTimeline[visuals.getTypeCount()];

        for (UnitType type : game.getContent().getDefinition().getTypes(UnitType.KIND).getTypes()) {
            MotionProfile profile = types.get(UnitProperties.MOTION_PROFILE, type);

            speeds[types.indexOf(type)] = profile != null ? profiles.get(CLIP_SPEED, profile) : 0;
        }

        for (VisualType visual : game.getContent().getDefinition().getTypes(VisualType.KIND).getTypes()) {
            AnimationSet set = visuals.get(VisualProperties.ANIMATION_SET, visual);
            AnimationClip walk = set != null ? set.findClip(AnimationKind.WALK) : null;

            walkCycles[visuals.indexOf(visual)] = walk != null ? walk.findTimeline() : null;
        }

        this.game        = game;
        this.unitTypes   = types;
        this.visualTypes = visuals;

        this.clipSpeeds = speeds;
        this.cycles     = walkCycles;

        this.lastX  = new int[INITIAL_UNITS];
        this.lastY  = new int[INITIAL_UNITS];
        this.shares = new double[INITIAL_UNITS];

        Arrays.fill(this.lastX, NO_POSITION);
    }

    /**
     * Selects the frame a unit shows: the frame of its walk cycle at the distance it moved while its running animation is
     * {@link AnimationKind#WALK}, else the frame of the animation system. Notes the unit's position either way, so the frame stays the same
     * when it is asked again at the same position.
     *
     * @param unit   the unit
     * @param visual the visual the unit shows
     * @param x      the x coordinate of the unit's position
     * @param y      the y coordinate of the unit's position
     * @param frame  the frame of the animation system
     * @return the frame
     */
    public int selectFrame(@NotNull Unit unit, @NotNull VisualType visual, int x, int y, int frame) {
        int index = unit.getIndex();

        this.reserve(index);

        int previousX = this.lastX[index];
        int previousY = this.lastY[index];

        this.lastX[index] = x;
        this.lastY[index] = y;

        UnitType type = unit.findType();
        ClipTimeline cycle = this.cycles[this.visualTypes.indexOf(visual)];
        int clipSpeed = type != null ? this.clipSpeeds[this.unitTypes.indexOf(type)] : 0;
        VisualState visuals = this.game.getSystem(AnimationSystem.KEY).findVisuals(Unit.KIND);

        if (cycle == null || clipSpeed <= 0 || visuals == null || visuals.findAnimationKind(unit) != AnimationKind.WALK) {
            return frame;
        }

        double step = previousX != NO_POSITION ? Math.hypot(x - previousX, y - previousY) : 0;

        if (step <= MAXIMUM_STEP) {
            double share = this.shares[index] + step * FIXED_POINT_ONE / ((double) clipSpeed * cycle.getLength());

            this.shares[index] = share - Math.floor(share);
        }

        return cycle.selectFrame((int) (this.shares[index] * cycle.getLength()));
    }

    /**
     * Grows the kept positions and shares to hold a unit index.
     */
    private void reserve(int index) {
        if (index < this.lastX.length) {
            return;
        }

        int length = Math.max(index + 1, this.lastX.length * 2);
        int oldLength = this.lastX.length;

        this.lastX  = Arrays.copyOf(this.lastX, length);
        this.lastY  = Arrays.copyOf(this.lastY, length);
        this.shares = Arrays.copyOf(this.shares, length);

        Arrays.fill(this.lastX, oldLength, length, NO_POSITION);
    }
}
