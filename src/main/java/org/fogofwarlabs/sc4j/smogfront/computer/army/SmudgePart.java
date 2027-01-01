package org.fogofwarlabs.sc4j.smogfront.computer.army;

import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.economy.SiteOrders;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.jetbrains.annotations.NotNull;

/**
 * Lets the army units of a computer player that build smog makers put them up ahead of the army, at a level that plays with skill, so that
 * the army fights in smog. While the army attacks with at least {@value #ARMY_MINIMUM} units and no smog maker of the player stands within
 * {@value #SPACING} world units of it, a builder in the army orders one {@value #LEAD} world units ahead of the army toward its target. The
 * player keeps one smog maker and one more for each {@value #SOLDIERS_PER_MAKER} army units, at most {@value #MAKER_LIMIT}.
 */
public final class SmudgePart implements ComputerPart {
    private static final int ARMY_MINIMUM = 6;
    private static final int SPACING = 400;
    private static final int LEAD = 160;
    private static final int SOLDIERS_PER_MAKER = 12;
    private static final int MAKER_LIMIT = 4;

    private final @NotNull SiteOrders orders;

    /**
     * Creates a {@link SmudgePart} instance.
     *
     * @param orders the orders of the player's structures
     */
    public SmudgePart(@NotNull SiteOrders orders) {
        this.orders = orders;
    }

    /**
     * Decides and gives the commands of the part's job.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        Blueprint maker = world.getKit().getSmogMaker();
        ArmyStatus army = world.getArmy();

        if (maker == null || !world.getLevel().isSkilled() || army.getStance() != ArmyStatus.ATTACK || army.getCount() < ARMY_MINIMUM ||
            this.orders.isPaused(world)) {
            return;
        }

        int wanted = Math.min(MAKER_LIMIT, 1 + world.getSoldiers().size() / SOLDIERS_PER_MAKER);

        if (world.countPlanned(maker) >= wanted || this.isCovered(world, maker, army.getCenterX(), army.getCenterY())) {
            return;
        }

        int distance = Math.max(1, IntegerMathUtils.getDistance(army.getCenterX(), army.getCenterY(), army.getTargetX(), army.getTargetY()));
        int leadX = army.getCenterX() + (army.getTargetX() - army.getCenterX()) * LEAD / distance;
        int leadY = army.getCenterY() + (army.getTargetY() - army.getCenterY()) * LEAD / distance;

        if (this.orders.pursue(world, maker, army.getCenterX(), army.getCenterY(), leadX, leadY) && this.orders.isPaused(world)) {
            world.getTally().count(ComputerDeed.SMUDGE);
        }
    }

    private boolean isCovered(@NotNull ComputerWorld world, @NotNull Blueprint maker, int x, int y) {
        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit structure = world.getStructures().get(index);
            UnitType type = structure.findType();
            long distance = IntegerMathUtils.getSquaredDistance(structure.getPositionX(), structure.getPositionY(), x, y);

            if (type != null && world.getCatalog().getMainType(type) == maker.getStructure() && distance <= (long) SPACING * SPACING) {
                return true;
            }
        }

        return false;
    }
}
