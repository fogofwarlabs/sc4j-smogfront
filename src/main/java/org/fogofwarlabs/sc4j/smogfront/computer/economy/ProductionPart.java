package org.fogofwarlabs.sc4j.smogfront.computer.economy;

import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.TransformationSystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.ArmyRole;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.EnemyMemory;
import org.fogofwarlabs.sc4j.smogfront.transport.TransportProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Trains the army of a computer player. Each free producer gets the army unit type whose role is furthest below its weight in the army: the
 * weights of the player's opening, changed at a level that adapts by what the player remembers of the enemy. A level that does not mix its
 * army trains its plain army unit type only. A camp that keeps a band trains its members by itself and gets no orders here.
 * <p>
 * Units that hit only air units are trained only while the enemy shows air units, and then all units that hit air units weigh more.
 * Specialists without weapons are trained once the army has {@value #CLEANER_ARMY} units, up to {@value #SPECIALIST_LIMIT} of each
 * type, and from the same army size up to {@value #TRANSPORT_LIMIT} transport that lifts wrecks; other transports are not trained.
 */
public final class ProductionPart implements ComputerPart {
    /**
     * The alloy above which a producer gets a second queue entry.
     */
    private static final int RICH_ALLOY = 500;
    /**
     * The most siege units the army holds.
     */
    private static final int SIEGE_LIMIT = 4;
    /**
     * The number of army units from which the army gets a smog cleaner.
     */
    private static final int CLEANER_ARMY = 6;
    /**
     * The number of ticks after a fight in smog during which the army gets a smog cleaner however small it is.
     */
    private static final int SMOG_MEMORY = 3600;
    /**
     * The share of contact fighters in the remembered enemy army from which a level that adapts trains more ranged units, in percent.
     */
    private static final int CONTACT_SHARE = 40;
    /**
     * The weight added to the roles of the army unit types that hit air units while the enemy shows air units.
     */
    private static final int AIR_WEIGHT = 3;
    /**
     * The factor of the weight of siege units while the enemy shows several towers.
     */
    private static final int TOWER_FACTOR = 2;
    /**
     * The weight added to a role that answers the army or the towers of the enemy.
     */
    private static final int ANSWER_WEIGHT = 2;

    private static final int SPECIALIST_LIMIT = 2;
    private static final int TRANSPORT_LIMIT = 1;
    private static final int SCALE = 1000;

    private final int @NotNull [] weights;
    private final int @NotNull [] values;

    /**
     * Creates a {@link ProductionPart} instance.
     */
    public ProductionPart() {
        this.weights = new int[ArmyRole.values().length];
        this.values  = new int[ArmyRole.values().length];
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Gives each complete producer with a free queue the army unit type its army needs most, the producers the player got last first, since
     * they train what the first ones cannot.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        ProductionSystem production = world.getGame().getSystem(ProductionSystem.KEY);
        TransformationSystem transformations = world.getGame().getSystem(TransformationSystem.KEY);

        this.readArmy(world);

        for (int index = world.getStructures().size() - 1; index >= 0; index--) {
            Unit producer = world.getStructures().get(index);
            UnitType type = producer.findType();
            List<UnitType> offers = type != null ? world.getGame().getContentDefinition().getDefinition(type).get(UnitProperties.TRAINS) : null;
            int queued = production.getQueueLength(producer);

            if (offers == null || !producer.isComplete() || transformations.isTransforming(producer) ||
                queued > (world.getAlloy() >= RICH_ALLOY ? 1 : 0) || world.getCatalog().findBand(type) != null) {
                continue;
            }

            UnitType wanted = this.choose(world, producer, offers);

            if (wanted != null && !world.draw(world.getLevel().getHesitation()) && world.train(producer, wanted)) {
                ArmyRole role = world.getKit().getRole(wanted);

                if (role != null) {
                    this.values[role.ordinal()] += world.getCatalog().getValue(wanted);
                }
            }
        }
    }


    /**
     * Reads the weights of the roles for this decision and the value the army holds of each role.
     */
    private void readArmy(@NotNull ComputerWorld world) {
        ArmyRole[] roles = ArmyRole.values();
        EnemyMemory memory = world.getMemory();

        for (int index = 0; index < roles.length; index++) {
            this.weights[index] = world.getOpening().getWeight(roles[index]);
            this.values[index]  = 0;
        }

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            UnitType type = world.getSoldiers().get(index).findType();
            ArmyRole role = type != null ? world.getKit().getRole(world.getCatalog().getMainType(type)) : null;

            if (role != null) {
                this.values[role.ordinal()] += world.getCatalog().getValue(type);
            }
        }

        if (!world.getLevel().isAdapting()) {
            return;
        }

        if (memory.getTowerCount() > 1) {
            this.weights[ArmyRole.SIEGE.ordinal()] *=   TOWER_FACTOR;
            this.weights[ArmyRole.SUPPORT.ordinal()] += ANSWER_WEIGHT;
        }

        if (memory.getContactShare() >= CONTACT_SHARE) {
            this.weights[ArmyRole.LINE.ordinal()] +=    ANSWER_WEIGHT;
            this.weights[ArmyRole.SUPPORT.ordinal()] += ANSWER_WEIGHT;
        } else if (memory.getArmyStrength() > 0) {
            this.weights[ArmyRole.SIEGE.ordinal()] += ANSWER_WEIGHT;
        }
    }

    /**
     * Chooses the army unit type a producer trains: the open type whose role lies furthest below its weight. While the player lacks alloy
     * for it the producer waits; while it lacks condensate for it the producer trains the best type it can pay that costs no condensate, or
     * waits, so that the condensate is saved for the wanted type.
     */
    private @Nullable UnitType choose(@NotNull ComputerWorld world, @NotNull Unit producer, @NotNull List<@NotNull UnitType> offers) {
        UnitCatalog catalog = world.getCatalog();
        UnitType wanted = null;
        UnitType payable = null;
        int wantedScore = Integer.MIN_VALUE;
        int payableScore = Integer.MIN_VALUE;
        int weightSum = 1;
        int valueSum = 1;

        for (int index = 0; index < this.weights.length; index++) {
            weightSum += this.weights[index];
            valueSum += this.values[index];
        }

        for (int index = 0; index < offers.size(); index++) {
            UnitType type = offers.get(index);
            ArmyRole role = world.getKit().getRole(type);

            if (role == null || !world.isOpen(producer, type)) {
                continue;
            }

            int score = this.getWeight(world, type, role) * SCALE / weightSum - this.values[role.ordinal()] * SCALE / valueSum;

            if (this.getWeight(world, type, role) == 0) {
                continue;
            }

            if (score > wantedScore) {
                wanted      = type;
                wantedScore = score;
            }

            if (score > payableScore && world.canAfford(catalog.getAlloyCost(type), catalog.getCondensateCost(type))) {
                payable      = type;
                payableScore = score;
            }
        }

        if (wanted == null || wanted == payable) {
            return wanted;
        }

        if (catalog.getCondensateCost(wanted) <= world.getCondensate()) {
            return null;
        }

        return payable != null && catalog.getCondensateCost(payable) == 0 ? payable : null;
    }

    private int getWeight(@NotNull ComputerWorld world, @NotNull UnitType type, @NotNull ArmyRole role) {
        if (!world.getLevel().isMixing()) {
            return type == world.getKit().getPlainArmyType() ? 1 : 0;
        }

        if (role == ArmyRole.CLEANER) {
            int smogFight = world.getArmy().getSmogFightTick();
            boolean smogFought = smogFight >= 0 && world.getTick() - smogFight <= SMOG_MEMORY;
            boolean wanted = (world.getSoldiers().size() >= CLEANER_ARMY || smogFought) && world.getOwned(type) == 0;

            return wanted ? this.weights[ArmyRole.LINE.ordinal()] : 0;
        }

        if (role == ArmyRole.SIEGE && world.getOwned(type) >= SIEGE_LIMIT) {
            return 0;
        }

        boolean flying = world.getMemory().getAirStrength() > 0;

        if (role == ArmyRole.ANTI_AIR) {
            return flying ? this.weights[ArmyRole.LINE.ordinal()] + AIR_WEIGHT : 0;
        }

        if (role == ArmyRole.TRANSPORT) {
            boolean wanted = world.getSoldiers().size() >= CLEANER_ARMY && world.getOwned(type) < TRANSPORT_LIMIT &&
                             world.getCatalog().getTable().get(TransportProperties.LIFTS_WRECKS, type);

            return wanted ? this.weights[ArmyRole.LINE.ordinal()] : 0;
        }

        if (role == ArmyRole.SPECIALIST) {
            boolean wanted = world.getSoldiers().size() >= CLEANER_ARMY && world.getOwned(type) < SPECIALIST_LIMIT;

            return wanted ? this.weights[ArmyRole.LINE.ordinal()] : 0;
        }

        return this.weights[role.ordinal()] + (flying && world.getCatalog().hitsAir(type) ? AIR_WEIGHT : 0);
    }
}
