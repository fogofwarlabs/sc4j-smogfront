package org.fogofwarlabs.sc4j.smogfront.computer.ability;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.ResearchSystem;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.combat.ShotRecords;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.jetbrains.annotations.NotNull;

/**
 * Switches the structures of a computer player into their armored mode while they are attacked, and back when the attack is over. A
 * structure that works, such as one that trains, researches or takes resources, stays open until its hit points are low; an armed structure
 * stays open and fights.
 */
public final class FortifyPart implements ComputerPart {
    /**
     * The number of ticks after a hit during which a structure counts as attacked.
     */
    private static final int ATTACK_MEMORY = 80;
    /**
     * The number of ticks without hit after which a structure opens again.
     */
    private static final int QUIET_TIME = 200;
    /**
     * The share of its hit points below which a working structure is armored, in percent.
     */
    private static final int LOW_HIT_POINTS = 35;
    /**
     * The distance within which a visible enemy army unit keeps a structure armored, in world units.
     */
    private static final int DANGER_REACH = 360;

    /**
     * Creates a {@link FortifyPart} instance.
     */
    public FortifyPart() {
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Armors the attacked structures and opens the armored ones that are safe again.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        UnitCatalog catalog = world.getCatalog();
        ShotRecords shots = world.getGame().getSystem(ShotRecords.KEY);
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);

        if (!world.getLevel().isSkilled()) {
            return;
        }

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit structure = world.getStructures().get(index);
            UnitType type = structure.findType();

            if (type == null || !structure.isComplete() || transformations.isTransforming(structure)) {
                continue;
            }

            OrderType fortify = catalog.findFortifyOrder(type);
            OrderType release = catalog.findReleaseOrder(type);

            if (fortify != null && !catalog.isArmed(type) && shots.findAttacker(structure, ATTACK_MEMORY) != null) {
                boolean low = world.getHitPointPercent(structure) < LOW_HIT_POINTS;

                if ((low || !this.isWorking(world, structure, type)) && ModeUtils.checkOrder(world.getGame(), structure, fortify).isAllowed() &&
                    world.orderPlain(structure, fortify)) {
                    world.getTally().count(ComputerDeed.LOCKDOWN);
                }
            } else if (release != null && shots.findAttacker(structure, QUIET_TIME) == null &&
                       world.getMemory().sumVisibleStrength(structure.getPositionX(), structure.getPositionY(), DANGER_REACH) == 0 &&
                       ModeUtils.checkOrder(world.getGame(), structure, release).isAllowed()) {
                world.orderPlain(structure, release);
            }
        }
    }

    private boolean isWorking(@NotNull ComputerWorld world, @NotNull Unit structure, @NotNull UnitType type) {
        return world.getGame().getSystem(ProductionSystem.KEY).getQueueLength(structure) > 0 ||
               world.getGame().getSystem(ResearchSystem.KEY).isResearching(structure) ||
               world.getCatalog().getTable().has(UnitProperties.TAGS, type, UnitTag.RESOURCE_DEPOT);
    }
}
