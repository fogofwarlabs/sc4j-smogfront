package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.definition.PlayerProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.economy.ResourceCost;
import org.fogofwarlabs.sc4j.engine.content.table.PlayerTable;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.UpgradeType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.production.ResearchSystem;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.ability.ModulePart;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontUnitProperties;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Researches for a computer player. A tech is started as soon as the player has a first producer and income from condensate, and its cost is
 * saved while the player cannot pay it; an upgrade level is started when the army is worth it and the player can pay.
 */
public final class ResearchPart implements ComputerPart {
    /**
     * The strength of the army from which upgrades are researched.
     */
    private static final int UPGRADE_STRENGTH = 500;

    /**
     * Creates a {@link ResearchPart} instance.
     */
    public ResearchPart() {
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Starts a tech or an upgrade level at each complete structure that researches nothing.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        ResearchSystem research = world.getGame().getSystem(ResearchSystem.KEY);
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);

        if (!world.getLevel().isSkilled() || !this.hasIncome(world)) {
            return;
        }

        for (int index = 0; index < world.getStructures().size(); index++) {
            Unit producer = world.getStructures().get(index);
            UnitType type = producer.findType();

            if (type == null || !producer.isComplete() || !world.getKit().getResearchers().contains(type) || research.isResearching(producer) ||
                transformations.isTransforming(producer)) {
                continue;
            }

            if (!this.researchTech(world, producer, type) && world.getArmy().getStrength() >= UPGRADE_STRENGTH) {
                this.researchUpgrade(world, producer, type);
            }
        }
    }


    private boolean hasIncome(@NotNull ComputerWorld world) {
        Blueprint site = world.getKit().getSiteIncome();
        Blueprint capture = world.getKit().getCaptureIncome();

        return site != null && world.getCompleted(site.getStructure()) > 0 || capture != null && world.getCompleted(capture.getStructure()) > 0;
    }

    private boolean researchTech(@NotNull ComputerWorld world, @NotNull Unit producer, @NotNull UnitType type) {
        ResearchSystem research = world.getGame().getSystem(ResearchSystem.KEY);
        PlayerTable<TechType> researched = world.getGame().getContent().getPlayerTable(TechType.KIND);
        List<TechType> techs = world.getGame().getContentDefinition().getDefinition(type).get(UnitProperties.RESEARCHES);

        for (int index = 0; techs != null && index < techs.size(); index++) {
            TechType tech = techs.get(index);

            if (researched.get(PlayerProperties.TECH_RESEARCHED, world.getPlayer(), tech) || !this.isWanted(world, tech)) {
                continue;
            }

            ActionVerdict verdict = world.getActions().checkResearch(world.getRequest(), producer, tech);
            ResourceCost cost = research.getCost(tech);
            int alloy = cost.getAmount(world.getContent().getAlloy());
            int condensate = cost.getAmount(world.getContent().getCondensate());

            if (!ComputerWorld.isOpen(verdict)) {
                continue;
            }

            if (world.canAfford(alloy, condensate) && world.research(producer, tech)) {
                world.reserve(alloy, condensate);

                return true;
            }

            if (condensate <= Math.max(0, world.getCondensate())) {
                world.reserve(alloy, condensate);
            }

            return true;
        }

        return false;
    }

    /**
     * Checks whether the player uses what a tech opens: a tech that opens only modules is wanted while the army wants one of them.
     */
    private boolean isWanted(@NotNull ComputerWorld world, @NotNull TechType tech) {
        UnitCatalog catalog = world.getCatalog();
        boolean opening = false;

        for (int index = 0; index < catalog.getTypes().size(); index++) {
            UnitType type = catalog.getTypes().get(index);

            if (catalog.getTable().get(SmogfrontUnitProperties.REQUIRED_TECH, type) != tech) {
                continue;
            }

            if (!catalog.isModule(type) || ModulePart.countWanted(world, type) > 0) {
                return true;
            }

            opening = true;
        }

        return !opening;
    }

    private void researchUpgrade(@NotNull ComputerWorld world, @NotNull Unit producer, @NotNull UnitType type) {
        ResearchSystem research = world.getGame().getSystem(ResearchSystem.KEY);
        PlayerTable<UpgradeType> levels = world.getGame().getContent().getPlayerTable(UpgradeType.KIND);
        List<UpgradeType> upgrades = world.getGame().getContentDefinition().getDefinition(type).get(UnitProperties.UPGRADES);

        for (int index = 0; upgrades != null && index < upgrades.size(); index++) {
            UpgradeType upgrade = upgrades.get(index);
            ResourceCost cost = research.getCost(upgrade, levels.get(PlayerProperties.UPGRADE_LEVEL, world.getPlayer(), upgrade) + 1);
            int alloy = cost.getAmount(world.getContent().getAlloy());
            int condensate = cost.getAmount(world.getContent().getCondensate());

            if (world.getActions().checkUpgrade(world.getRequest(), producer, upgrade).isAllowed() && world.canAfford(alloy, condensate) &&
                world.upgrade(producer, upgrade)) {
                world.reserve(alloy, condensate);

                return;
            }
        }
    }
}
