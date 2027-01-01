package org.fogofwarlabs.sc4j.smogfront.mode;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.property.ReferenceListProperty;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentDefinition;
import org.fogofwarlabs.sc4j.engine.content.type.ContentType;
import org.fogofwarlabs.sc4j.engine.content.type.TechType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.UpgradeType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.production.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Holds what a unit makes while the unit cannot make it ({@link #isHeld}): while it transforms, and while it is of a unit type that does
 * not train the front entry of its queue or does not research what it researches, such as a building that is locked down or a building vehicle
 * that is packed. A held queue and a held research keep the time they still need and go on when the unit can make them again.
 * <p>
 * Determinism contract: the system keeps no state and draws no random value.
 */
public final class ProductionHold implements GameSystem {
    /**
     * The key of the production hold of a game.
     */
    public static final @NotNull SystemKey<ProductionHold> KEY = SystemKey.of("smogfront.production-hold", ProductionHold.class);

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The production hold is not attached.");
        }

        return value;
    }

    /**
     * Checks whether the content of a unit type lists a subject under a property.
     */
    private static <T extends ContentType> boolean lists(@NotNull ContentDefinition definition, @NotNull UnitType type,
                                                         @NotNull ReferenceListProperty<T> property, @NotNull T subject) {
        List<T> listed = definition.getDefinition(type).get(property);

        return listed != null && listed.contains(subject);
    }


    private @Nullable Game game;

    /**
     * Creates a {@link ProductionHold} instance.
     */
    public ProductionHold() {
        this.game = null;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * Holds back the queues and the researches of the held units.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.game = game;

        game.getEvents().addListener(ProductionAdvancingEvent.TYPE, this::onProductionAdvancing);
        game.getEvents().addListener(ResearchAdvancingEvent.TYPE, this::onResearchAdvancing);
    }

    /**
     * Checks whether what a unit makes is held: the unit transforms, or its unit type does not train the front entry of its queue, or does not
     * research the tech or the upgrade it researches.
     *
     * @param producer the unit
     * @return {@code true} if the queue and the research of the unit wait, {@code false} otherwise and for a unit that makes nothing
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isHeld(@NotNull Unit producer) {
        Game attachedGame = requireAttached(this.game);
        ContentDefinition definition = attachedGame.getContent().getDefinition();
        ProductionSystem production = attachedGame.getSystem(ProductionSystem.KEY);
        ResearchSystem research = attachedGame.getSystem(ResearchSystem.KEY);
        UnitType type = producer.findType();
        boolean training = production.getQueueLength(producer) > 0;
        boolean researching = research.isResearching(producer);

        if (type == null || !training && !researching) {
            return false;
        }

        if (attachedGame.getSystem(TransformationSystem.KEY).isTransforming(producer)) {
            return true;
        }

        if (training && !lists(definition, type, UnitProperties.TRAINS, production.getQueueEntries(producer).getFirst().getType())) {
            return true;
        }

        TechType tech = research.findResearchedTech(producer);
        UpgradeType upgrade = research.findResearchedUpgrade(producer);

        return tech != null && !lists(definition, type, UnitProperties.RESEARCHES, tech) ||
               upgrade != null && !lists(definition, type, UnitProperties.UPGRADES, upgrade);
    }

    /**
     * Holds back the queue of a held unit for the tick.
     */
    private void onProductionAdvancing(@NotNull ProductionAdvancingEvent event) {
        if (this.isHeld(event.getProducer())) {
            event.setCancelled(true);
        }
    }

    /**
     * Holds back the research of a held unit for the tick.
     */
    private void onResearchAdvancing(@NotNull ResearchAdvancingEvent event) {
        if (this.isHeld(event.getProducer())) {
            event.setCancelled(true);
        }
    }
}
