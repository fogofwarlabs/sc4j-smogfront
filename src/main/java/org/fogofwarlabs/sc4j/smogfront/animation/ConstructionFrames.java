package org.fogofwarlabs.sc4j.smogfront.animation;

import org.fogofwarlabs.sc4j.engine.animation.AnimationClip;
import org.fogofwarlabs.sc4j.engine.animation.AnimationSet;
import org.fogofwarlabs.sc4j.engine.animation.ClipTimeline;
import org.fogofwarlabs.sc4j.engine.animation.system.AnimationSystem;
import org.fogofwarlabs.sc4j.engine.animation.system.VisualState;
import org.fogofwarlabs.sc4j.engine.content.definition.VisualProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.AnimationKind;
import org.fogofwarlabs.sc4j.engine.content.type.VisualType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Gives the frames of the units under construction by the progress of their construction, for the client: a unit under construction shows
 * the frame of one pass of its running animation program at the share of its construction that is done, so the clip ends when the
 * construction does.
 * <p>
 * A visual whose running program waits no tick shows the frame of the animation system. The passes are read once per clip on the
 * client and are never part of the game's state.
 */
public final class ConstructionFrames {
    private final @NotNull Game game;
    private final @NotNull TypeTable<VisualType> visualTypes;

    private final @NotNull Map<@NotNull AnimationClip, @NotNull ClipTimeline> passes;

    /**
     * Creates a {@link ConstructionFrames} instance.
     *
     * @param game the game, which gives the content and the running animations
     */
    public ConstructionFrames(@NotNull Game game) {
        this.game        = game;
        this.visualTypes = game.getContent().getTable(VisualType.KIND);

        this.passes = new HashMap<>();
    }

    /**
     * Selects the frame a unit under construction shows: the frame of one pass of its running animation program at the share of its
     * construction that is done.
     *
     * @param unit     the unit under construction
     * @param visual   the visual the unit shows
     * @param progress the share of the construction that is done, {@code 0} to {@code 1}
     * @param frame    the frame of the animation system
     * @return the frame
     */
    public int selectFrame(@NotNull Unit unit, @NotNull VisualType visual, float progress, int frame) {
        VisualState visuals = this.game.getSystem(AnimationSystem.KEY).findVisuals(Unit.KIND);
        AnimationKind kind = visuals != null ? visuals.findAnimationKind(unit) : null;
        ClipTimeline pass = kind != null ? this.findPass(visual, kind) : null;

        if (pass == null) {
            return frame;
        }

        double share = Math.clamp(progress, 0.0, Math.nextDown(1.0));

        return pass.selectFrame((int) (share * pass.getLength()));
    }

    private @Nullable ClipTimeline findPass(@NotNull VisualType visual, @NotNull AnimationKind kind) {
        AnimationSet set = this.visualTypes.get(VisualProperties.ANIMATION_SET, visual);
        AnimationClip clip = set != null ? set.findClip(kind) : null;

        return clip != null ? this.passes.computeIfAbsent(clip, AnimationClip::findTimeline) : null;
    }
}
