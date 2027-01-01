package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.economy.ResourceCost;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.production.Transformation;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.caligo.BandSystem;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeKind;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Describes a camp ({@link BandSystem}) for the selection panel: its band and level, the cost of its next raise ({@link ModeKind#RAISE}) and
 * the progress of a raise it runs.
 */
public final class CampStatus {
    private static final @NotNull String COST_SEPARATOR = ", ";

    private static final int NOT_RAISING = -1;

    private final @NotNull Game game;
    private final @NotNull GameTexts texts;

    private final @NotNull StringBuilder text;

    /**
     * Creates a {@link CampStatus} instance.
     *
     * @param game  the game, which gives the camps
     * @param texts the game's texts, which name the resource kinds
     */
    public CampStatus(@NotNull Game game, @NotNull GameTexts texts) {
        this.game  = game;
        this.texts = texts;

        this.text = new StringBuilder();
    }

    /**
     * Describes the band and level of a camp, for example "Band 7/10, level 2".
     *
     * @param unit the unit
     * @return the line, or {@code null} for a unit that is no camp
     */
    public @Nullable String describeBand(@NotNull Unit unit) {
        BandSystem bands = this.game.findSystem(BandSystem.KEY);

        if (bands == null || bands.findBand(unit) == null) {
            return null;
        }

        return this.texts.format(GameText.CAMP_BAND, bands.countMembers(unit), bands.getBandSize(unit), bands.getLevel(unit));
    }

    /**
     * Describes the raise of a camp: the level it is raised to while it runs, else the cost of its next raise.
     *
     * @param unit the unit
     * @return the line, or {@code null} for a unit that is no camp or a camp at its last level
     */
    public @Nullable String describeRaise(@NotNull Unit unit) {
        BandSystem bands = this.game.findSystem(BandSystem.KEY);
        Transformation running = this.findRaise(unit);

        if (bands == null || bands.findBand(unit) == null) {
            return null;
        }

        if (running != null) {
            return this.texts.format(GameText.CAMP_RAISING, bands.getLevel(unit) + 1);
        }

        Transformation next = this.findNextRaise(unit);

        if (next == null) {
            return null;
        }

        ResourceCost cost = next.getCost();

        this.text.setLength(0);

        for (int index = 0; index < cost.getCount(); index++) {
            if (index > 0) {
                this.text.append(COST_SEPARATOR);
            }

            this.text.append(cost.getAmount(index)).append(' ').append(this.texts.getName(cost.getKind(index)));
        }

        return this.texts.format(GameText.CAMP_RAISE, this.text);
    }

    /**
     * Finds the progress of the raise a camp runs.
     *
     * @param unit the unit
     * @return the progress from {@code 0} to {@code 1}, or a negative value for a unit that runs no raise
     */
    public float findRaiseProgress(@NotNull Unit unit) {
        Transformation running = this.findRaise(unit);

        if (running == null || running.getTime() <= 0) {
            return NOT_RAISING;
        }

        return 1 - (float) this.game.getSystem(TransformationSystem.KEY).getRemainingTime(unit) / running.getTime();
    }

    /**
     * Finds the raise a camp runs.
     */
    private @Nullable Transformation findRaise(@NotNull Unit unit) {
        Transformation running = this.game.getSystem(TransformationSystem.KEY).findRunningTransformation(unit);

        return running != null && ModeUtils.getKind(this.game, running) == ModeKind.RAISE ? running : null;
    }

    /**
     * Finds the raise a camp can start next.
     */
    private @Nullable Transformation findNextRaise(@NotNull Unit unit) {
        UnitType type = unit.findType();
        List<Transformation> transformations = type != null ? this.game.getContent().getTable(UnitType.KIND).get(UnitProperties.TRANSFORMATIONS, type)
                                                            : List.of();

        for (Transformation candidate : transformations) {
            if (ModeUtils.getKind(this.game, candidate) == ModeKind.RAISE) {
                return candidate;
            }
        }

        return null;
    }
}
