package org.fogofwarlabs.sc4j.smogfront.computer;

import org.fogofwarlabs.sc4j.engine.action.ActionRequest;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.action.PlayerActions;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerOutcome;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.StartLocation;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.MutableOrderTarget;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.fogofwarlabs.sc4j.engine.production.ProductionSystem;
import org.fogofwarlabs.sc4j.engine.production.QueueEntry;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.smogfront.computer.army.ArmyStatus;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.Blueprint;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.EnemyMemory;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.MapKnowledge;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Holds what the parts of one computer player work with: the game, the player's faction kit and level, what the player knows of the map and
 * of the enemy, and the census of the player's units, which {@link #refresh()} takes anew at each decision. Every command of the player goes
 * through the methods of this class, which give it as the player's own request ({@link PlayerActions}).
 */
public final class ComputerWorld {
    private static final int PERCENT = 100;

    /**
     * The number of entries a structure has in its queue at most when it takes a vehicle; a structure takes no vehicle while one is in its
     * queue, so that the units it trains get their turn.
     */
    private static final int VEHICLE_QUEUE = 3;
    /**
     * The distance from a structure within which a vehicle that has not left yet keeps the structure from taking the next one, in world
     * units.
     */
    private static final int EXIT_REACH = 200;

    /**
     * Checks whether a verdict refuses for nothing but resources or supply.
     *
     * @param verdict the verdict
     * @return {@code true} if the verdict allows or names a missing resource or capacity, {@code false} otherwise
     */
    public static boolean isOpen(@NotNull ActionVerdict verdict) {
        return verdict.isAllowed() || verdict.getReason() == ActionVerdict.Reason.MISSING_RESOURCE ||
               verdict.getReason() == ActionVerdict.Reason.MISSING_CAPACITY;
    }

    private final @NotNull Game game;
    private final @NotNull SmogfrontContent content;
    private final @NotNull Player player;
    private final @NotNull ComputerLevel level;

    private final @NotNull FactionKit kit;
    private final @NotNull MapKnowledge map;
    private final @NotNull EnemyMemory memory;
    private final @NotNull UnitMarks marks;
    private final @NotNull ComputerTally tally;
    private final @NotNull ArmyStatus army;

    private final @NotNull PlayerActions actions;
    private final @NotNull ActionRequest request;
    private final @NotNull EntityPool<Unit> pool;

    private final @NotNull List<@NotNull Unit> units;
    private final @NotNull List<@NotNull Unit> workers;
    private final @NotNull List<@NotNull Unit> bases;
    private final @NotNull List<@NotNull Unit> depots;
    private final @NotNull List<@NotNull Unit> structures;
    private final @NotNull List<@NotNull Unit> soldiers;
    private final @NotNull List<@NotNull Unit> vehicles;

    private final @NotNull List<@NotNull Unit> allyStructures;
    private final @NotNull List<@NotNull Unit> allySoldiers;

    private final int @NotNull [] owned;
    private final int @NotNull [] completed;
    private final int @NotNull [] ordered;

    private final @NotNull MutableOrderTarget target;

    private final int startX;
    private final int startY;

    private @NotNull Opening opening;

    private int enemyX;
    private int enemyY;
    private int enemyCount;

    private int tick;
    private int alloy;
    private int condensate;

    private int homeX;
    private int homeY;

    /**
     * Creates a {@link ComputerWorld} instance of a player.
     *
     * @param game    the game
     * @param content the content of the mod
     * @param player  the player
     * @param level   the level of the player
     * @param kit     the kit of the player's faction
     * @param map     what the player knows of the map
     */
    public ComputerWorld(@NotNull Game game, @NotNull SmogfrontContent content, @NotNull Player player, @NotNull ComputerLevel level,
                         @NotNull FactionKit kit, @NotNull MapKnowledge map) {
        int typeCount = kit.getCatalog().getTypes().size();

        this.game    = game;
        this.content = content;
        this.player  = player;
        this.level   = level;

        this.kit    = kit;
        this.map    = map;
        this.memory = new EnemyMemory(kit.getCatalog(), game, player);
        this.marks  = new UnitMarks(game.getPool(Unit.KIND));
        this.tally  = new ComputerTally();
        this.army   = new ArmyStatus();

        this.actions = game.getPlayerActions();
        this.request = this.actions.getRequest(player);
        this.pool    = game.getPool(Unit.KIND);

        this.units      = new ArrayList<>();
        this.workers    = new ArrayList<>();
        this.bases      = new ArrayList<>();
        this.depots     = new ArrayList<>();
        this.structures = new ArrayList<>();
        this.soldiers   = new ArrayList<>();
        this.vehicles   = new ArrayList<>();

        this.allyStructures = new ArrayList<>();
        this.allySoldiers   = new ArrayList<>();

        this.owned     = new int[typeCount];
        this.completed = new int[typeCount];
        this.ordered   = new int[typeCount];

        this.target = new MutableOrderTarget();

        StartLocation start = this.findStart();

        this.startX = start != null ? start.getX() : 0;
        this.startY = start != null ? start.getY() : 0;

        this.opening = Opening.OPENINGS.get(0);

        this.enemyX     = this.startX;
        this.enemyY     = this.startY;
        this.enemyCount = 0;

        this.tick       = 0;
        this.alloy      = 0;
        this.condensate = 0;

        this.homeX = this.startX;
        this.homeY = this.startY;
    }

    /**
     * @return the game
     */
    public @NotNull Game getGame() {
        return this.game;
    }

    /**
     * @return the content of the mod
     */
    public @NotNull SmogfrontContent getContent() {
        return this.content;
    }

    /**
     * @return the player
     */
    public @NotNull Player getPlayer() {
        return this.player;
    }

    /**
     * @return the level of the player
     */
    public @NotNull ComputerLevel getLevel() {
        return this.level;
    }

    /**
     * @return the kit of the player's faction
     */
    public @NotNull FactionKit getKit() {
        return this.kit;
    }

    /**
     * @return the catalog of the game's unit types
     */
    public @NotNull UnitCatalog getCatalog() {
        return this.kit.getCatalog();
    }

    /**
     * @return what the player knows of the map
     */
    public @NotNull MapKnowledge getMap() {
        return this.map;
    }

    /**
     * @return what the player remembers of the enemy
     */
    public @NotNull EnemyMemory getMemory() {
        return this.memory;
    }

    /**
     * @return the jobs the player gave its units
     */
    public @NotNull UnitMarks getMarks() {
        return this.marks;
    }

    /**
     * @return the counts of what the player did
     */
    public @NotNull ComputerTally getTally() {
        return this.tally;
    }

    /**
     * @return what the parts share about the army
     */
    public @NotNull ArmyStatus getArmy() {
        return this.army;
    }

    /**
     * @return the actions of the game, for the checks of the parts
     */
    public @NotNull PlayerActions getActions() {
        return this.actions;
    }

    /**
     * @return the request of the player's commands
     */
    public @NotNull ActionRequest getRequest() {
        return this.request;
    }

    /**
     * @return the unit pool of the game
     */
    public @NotNull EntityPool<Unit> getPool() {
        return this.pool;
    }

    /**
     * @return the units of the player that are in the game, in pool order
     */
    public @NotNull List<@NotNull Unit> getUnits() {
        return this.units;
    }

    /**
     * @return the complete workers of the player
     */
    public @NotNull List<@NotNull Unit> getWorkers() {
        return this.workers;
    }

    /**
     * @return the town halls of the player that stand as structures in any mode, complete or not
     */
    public @NotNull List<@NotNull Unit> getBases() {
        return this.bases;
    }

    /**
     * @return the complete structures of the player that take resources
     */
    public @NotNull List<@NotNull Unit> getDepots() {
        return this.depots;
    }

    /**
     * @return the structures of the player, complete or not
     */
    public @NotNull List<@NotNull Unit> getStructures() {
        return this.structures;
    }

    /**
     * @return the complete structures of the allies of the player
     */
    public @NotNull List<@NotNull Unit> getAllyStructures() {
        return this.allyStructures;
    }

    /**
     * @return the complete army units of the allies of the player
     */
    public @NotNull List<@NotNull Unit> getAllySoldiers() {
        return this.allySoldiers;
    }

    /**
     * @return the complete army units of the player in any mode
     */
    public @NotNull List<@NotNull Unit> getSoldiers() {
        return this.soldiers;
    }

    /**
     * @return the complete vehicles of the player that turn into a structure
     */
    public @NotNull List<@NotNull Unit> getVehicles() {
        return this.vehicles;
    }

    /**
     * Returns how many units of a family the player has in the game, complete or not.
     *
     * @param main the main type of the family
     * @return the number of units
     */
    public int getOwned(@NotNull UnitType main) {
        return this.owned[this.getCatalog().indexOf(main)];
    }

    /**
     * Returns how many complete units of a family the player has. A vehicle on its way to the site of its structure is not complete.
     *
     * @param main the main type of the family
     * @return the number of complete units
     */
    public int getCompleted(@NotNull UnitType main) {
        return this.completed[this.getCatalog().indexOf(main)];
    }

    /**
     * @return the opening of the player, the first opening until the controller has drawn one
     */
    public @NotNull Opening getOpening() {
        return this.opening;
    }

    /**
     * @return the tick of the decision
     */
    public int getTick() {
        return this.tick;
    }

    /**
     * @return the alloy the player may still spend at this decision
     */
    public int getAlloy() {
        return this.alloy;
    }

    /**
     * @return the condensate the player may still spend at this decision
     */
    public int getCondensate() {
        return this.condensate;
    }

    /**
     * @return the supply the units of the player use
     */
    public int getSupplyUsed() {
        return this.game.getSystem(EconomySystem.KEY).getCapacityUsed(this.player, this.content.getSupply(), this.kit.getFaction());
    }

    /**
     * @return the supply the units of the player provide
     */
    public int getSupplyProvided() {
        return this.game.getSystem(EconomySystem.KEY).getCapacityProvided(this.player, this.content.getSupply(), this.kit.getFaction());
    }

    /**
     * @return the x coordinate of the player's base nearest to its start location, the start location while it has no base
     */
    public int getHomeX() {
        return this.homeX;
    }

    /**
     * @return the y coordinate of the player's base nearest to its start location, the start location while it has no base
     */
    public int getHomeY() {
        return this.homeY;
    }

    /**
     * @return the x coordinate of the start location of the player's first enemy
     */
    public int getEnemyX() {
        return this.enemyX;
    }

    /**
     * @return the y coordinate of the start location of the player's first enemy
     */
    public int getEnemyY() {
        return this.enemyY;
    }

    /**
     * @return the number of enemies with a start location that are still in the game
     */
    public int getEnemyCount() {
        return this.enemyCount;
    }

    /**
     * Sets the opening of the player.
     *
     * @param opening the opening
     */
    public void setOpening(@NotNull Opening opening) {
        this.opening = opening;
    }


    /**
     * Takes the census of the player's units and of the complete structures and army units of its allies, and reads its resources, less the
     * cost of the buildings its workers are on the way to place.
     */
    public void refresh() {
        UnitCatalog catalog = this.getCatalog();
        EconomySystem economy = this.game.getSystem(EconomySystem.KEY);
        long homeDistance = Long.MAX_VALUE;

        this.units.clear();
        this.workers.clear();
        this.bases.clear();
        this.depots.clear();
        this.structures.clear();
        this.soldiers.clear();
        this.vehicles.clear();
        this.allyStructures.clear();
        this.allySoldiers.clear();

        Arrays.fill(this.owned, 0);
        Arrays.fill(this.completed, 0);
        Arrays.fill(this.ordered, 0);

        this.tick       = this.game.getTick();
        this.alloy      = economy.getAmount(this.player, this.content.getAlloy());
        this.condensate = economy.getAmount(this.player, this.content.getCondensate());

        this.homeX = this.startX;
        this.homeY = this.startY;

        this.findEnemy();

        for (Unit unit = this.pool.findFirstUsed(); unit != null; unit = this.pool.findNextUsed(unit)) {
            UnitType type = unit.findType();

            if (unit.findOwner() != this.player || type == null || !unit.isInGame()) {
                this.noteAlly(unit, catalog);

                continue;
            }

            UnitType main = catalog.getMainType(type);
            int mainIndex = catalog.indexOf(main);

            this.units.add(unit);
            this.owned[mainIndex]++;

            if (unit.isComplete() && catalog.isStructure(type) == catalog.isStructure(main)) {
                this.completed[mainIndex]++;
            }

            if (catalog.isStructure(type)) {
                this.structures.add(unit);

                if (main == this.kit.getTownHall()) {
                    long distance = IntegerMathUtils.getSquaredDistance(unit.getPositionX(), unit.getPositionY(), this.startX, this.startY);

                    this.bases.add(unit);

                    if (distance < homeDistance) {
                        homeDistance = distance;
                        this.homeX   = unit.getPositionX();
                        this.homeY   = unit.getPositionY();
                    }
                }

                if (unit.isComplete() && catalog.getTable().has(UnitProperties.TAGS, type, UnitTag.RESOURCE_DEPOT)) {
                    this.depots.add(unit);
                }
            } else if (!unit.isComplete()) {
                continue;
            } else if (catalog.isWorker(type)) {
                UnitType planned = this.findPlannedType(unit);

                this.workers.add(unit);

                if (planned != null) {
                    this.alloy -= catalog.getAlloyCost(planned);
                    this.condensate -= catalog.getCondensateCost(planned);
                }
            } else if (this.kit.getRole(main) != null) {
                this.soldiers.add(unit);

                if (this.marks.get(unit) == UnitMarks.BUILDER) {
                    this.readBuilder(unit);
                }
            } else if (catalog.findDeployOrder(type) != null) {
                this.vehicles.add(unit);
            }
        }
    }

    /**
     * Takes the cost of the building an army unit is on the way to place out of what the player may still spend, and drops the mark of an
     * army unit that builds no more.
     */
    private void readBuilder(@NotNull Unit builder) {
        UnitType planned = this.findPlannedType(builder);

        if (!this.isBuilding(builder)) {
            this.marks.set(builder, UnitMarks.NONE);
        } else if (planned != null) {
            this.alloy -= this.getCatalog().getAlloyCost(planned);
            this.condensate -= this.getCatalog().getCondensateCost(planned);
        }
    }

    /**
     * Notes a complete unit of an ally of the player that is on the map: a structure or an army unit.
     */
    private void noteAlly(@NotNull Unit unit, @NotNull UnitCatalog catalog) {
        Player owner = unit.findOwner();
        UnitType type = unit.findType();

        if (owner == null || owner == this.player || type == null || !unit.isInWorld() || !unit.isComplete() ||
            !this.game.getRelations().isAlly(this.player, owner)) {
            return;
        }

        if (catalog.isStructure(type)) {
            this.allyStructures.add(unit);
        } else if (catalog.isFighter(type)) {
            this.allySoldiers.add(unit);
        }
    }

    /**
     * Finds the start location of the enemy the player plays against first: the nearest start location of an enemy that is still in the
     * game, and counts the enemies with a start location that are still in the game. The place stays as it is when no such enemy is left.
     */
    private void findEnemy() {
        MapModel model = this.game.findMap();
        List<Player> players = this.game.getPlayers();
        long nearest = Long.MAX_VALUE;

        this.enemyCount = 0;

        for (int index = 0; model != null && index < players.size(); index++) {
            Player other = players.get(index);
            PlayerSlot slot = this.game.findSlot(other);
            StartLocation start = slot != null ? model.findStartLocation(slot.getSlotIndex()) : null;

            if (start == null || !this.game.getRelations().isEnemy(this.player, other) ||
                this.game.getOutcome().getOutcome(other) != PlayerOutcome.PLAYING) {
                continue;
            }

            long distance = IntegerMathUtils.getSquaredDistance(start.getX(), start.getY(), this.startX, this.startY);

            this.enemyCount++;

            if (distance < nearest) {
                nearest     = distance;
                this.enemyX = start.getX();
                this.enemyY = start.getY();
            }
        }
    }

    private @Nullable StartLocation findStart() {
        PlayerSlot slot = this.game.findSlot(this.player);
        MapModel model = this.game.findMap();

        return slot != null && model != null ? model.findStartLocation(slot.getSlotIndex()) : null;
    }


    /**
     * Checks whether another player starts at a start location.
     *
     * @param slotIndex the index of the player slot of the start location
     * @return {@code true} if a player other than this one has the slot, {@code false} otherwise
     */
    public boolean isForeignStart(int slotIndex) {
        List<Player> players = this.game.getPlayers();

        for (int index = 0; index < players.size(); index++) {
            PlayerSlot slot = this.game.findSlot(players.get(index));

            if (slot != null && slot.getSlotIndex() == slotIndex && players.get(index) != this.player) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether a worker has an order to build.
     *
     * @param worker the worker
     * @return {@code true} if the worker is on its way to a site or builds there, {@code false} otherwise
     */
    public boolean isBuilding(@NotNull Unit worker) {
        return this.game.getSystem(OrderSystem.KEY).findOrderType(worker) == this.content.getOrders().getType(StandardOrder.BUILD);
    }

    /**
     * Finds the type of the building a worker is on its way to place.
     *
     * @param worker the worker
     * @return the type, or {@code null} for a worker that has no order to build or has placed its building
     */
    public @Nullable UnitType findPlannedType(@NotNull Unit worker) {
        ConstructionSystem construction = this.game.getSystem(ConstructionSystem.KEY);

        return this.isBuilding(worker) && construction.findConstructedBuilding(worker) == null ? construction.findConstructionType(worker) : null;
    }

    /**
     * Counts the structures of a blueprint the player has or has ordered: the units of the structure's family, the buildings its workers or
     * army units are on the way to place, and the vehicles in the queues of its producers.
     *
     * @param blueprint the blueprint
     * @return the number of structures
     */
    public int countPlanned(@NotNull Blueprint blueprint) {
        int count = this.getOwned(blueprint.getStructure()) + this.ordered[this.getCatalog().indexOf(blueprint.getStructure())];

        if (blueprint.isVehicle()) {
            ProductionSystem production = this.game.getSystem(ProductionSystem.KEY);

            for (int index = 0; index < this.structures.size(); index++) {
                Unit producer = this.structures.get(index);

                for (QueueEntry entry : production.getQueueEntries(producer)) {
                    count += entry.getType() == blueprint.getOrdered() ? 1 : 0;
                }
            }
        } else {
            List<Unit> builders = this.getBuilders(blueprint);

            for (int index = 0; index < builders.size(); index++) {
                if (this.findPlannedType(builders.get(index)) == blueprint.getOrdered()) {
                    count++;
                }
            }
        }

        return count;
    }

    /**
     * Checks whether the player may still spend an amount at this decision.
     *
     * @param alloy      the alloy
     * @param condensate the condensate
     * @return {@code true} if the player has both amounts left, {@code false} otherwise
     */
    public boolean canAfford(int alloy, int condensate) {
        return this.alloy >= alloy && this.condensate >= condensate;
    }

    /**
     * Takes an amount out of what the player may still spend at this decision: the cost of a command given, or of a plan for which the
     * parts that run later must leave the resources.
     *
     * @param alloy      the alloy
     * @param condensate the condensate
     */
    public void reserve(int alloy, int condensate) {
        this.alloy -= alloy;
        this.condensate -= condensate;
    }

    /**
     * Draws whether an event of a chance happens, from the game's random source.
     *
     * @param percent the chance in percent
     * @return {@code true} if the event happens, {@code false} otherwise
     */
    public boolean draw(int percent) {
        return percent > 0 && this.game.getRandom().nextRange(0, PERCENT - 1) < percent;
    }

    /**
     * Returns the share of its full hit points a unit has.
     *
     * @param unit the unit
     * @return the share in percent
     */
    public int getHitPointPercent(@NotNull Unit unit) {
        CombatSystem combat = this.game.getSystem(CombatSystem.KEY);
        int maximum = combat.getMaximumHitPoints(unit);

        return maximum > 0 ? combat.getHitPoints(unit) * PERCENT / maximum : PERCENT;
    }

    /**
     * Checks whether a unit already carries out an order toward a place.
     *
     * @param unit  the unit
     * @param order the order
     * @param x     the x coordinate of the place
     * @param y     the y coordinate of the place
     * @param slack the distance from the place within which the target of the unit's order may lie, in world units
     * @return {@code true} if the unit has the order with a target point near the place, {@code false} otherwise
     */
    public boolean isHeading(@NotNull Unit unit, @NotNull OrderType order, int x, int y, int slack) {
        OrderSystem orders = this.game.getSystem(OrderSystem.KEY);

        return orders.findOrderType(unit) == order &&
               IntegerMathUtils.isWithinDistance(orders.getOrderTargetX(unit), orders.getOrderTargetY(unit), x, y, slack);
    }

    /**
     * Checks whether a producer could train a unit type if the player had the resources and the supply.
     *
     * @param producer the producer
     * @param type     the unit type
     * @return {@code true} if nothing but resources or supply keeps the producer from training the type, {@code false} otherwise
     */
    public boolean isOpen(@NotNull Unit producer, @NotNull UnitType type) {
        return isOpen(this.actions.checkTraining(this.request, producer, type));
    }

    /**
     * Checks whether a builder could get the order of a blueprint if the player had the resources and the supply.
     *
     * @param blueprint the blueprint
     * @param builder   the worker or the producer
     * @return {@code true} if nothing but resources or supply keeps the builder from the order, {@code false} otherwise
     */
    public boolean isOpen(@NotNull Blueprint blueprint, @NotNull Unit builder) {
        return isOpen(blueprint.isVehicle() ? this.actions.checkTraining(this.request, builder, blueprint.getOrdered())
                                            : this.actions.checkConstruction(this.request, builder, blueprint.getOrdered()));
    }

    /**
     * Finds the unit that takes the order of a blueprint for a site: the nearest worker, or army unit for a building an army unit builds,
     * that places no building and has no job, or the nearest complete producer with a free queue entry and no vehicle in its queue.
     *
     * @param blueprint the blueprint
     * @param x         the x coordinate of the middle of the site
     * @param y         the y coordinate of the middle of the site
     * @return the worker or the producer, or {@code null} if the player has none
     */
    public @Nullable Unit findBuilder(@NotNull Blueprint blueprint, int x, int y) {
        List<Unit> candidates = blueprint.isVehicle() ? this.structures : this.getBuilders(blueprint);
        ProductionSystem production = this.game.getSystem(ProductionSystem.KEY);
        Unit nearest = null;
        long nearestDistance = Long.MAX_VALUE;

        for (int index = 0; index < candidates.size(); index++) {
            Unit unit = candidates.get(index);
            long distance = IntegerMathUtils.getSquaredDistance(unit.getPositionX(), unit.getPositionY(), x, y);

            if (unit.findType() != blueprint.getSource() || !unit.isComplete() || distance >= nearestDistance ||
                blueprint.isVehicle() && this.isExitTaken(unit)) {
                continue;
            }

            if (blueprint.isVehicle() ? production.getQueueLength(unit) < Math.min(VEHICLE_QUEUE, production.getQueueCapacity(unit)) &&
                                        !this.isQueuingVehicle(unit)
                                      : !this.isBuilding(unit) && this.marks.get(unit) == UnitMarks.NONE) {
                nearest         = unit;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    /**
     * Returns the units among which the builder of a building blueprint is: the workers, or the army units for a building an army unit
     * builds.
     *
     * @param blueprint the blueprint of a building
     * @return the workers or the army units of the player
     */
    public @NotNull List<@NotNull Unit> getBuilders(@NotNull Blueprint blueprint) {
        return this.getCatalog().isWorker(blueprint.getSource()) ? this.workers : this.soldiers;
    }

    /**
     * Checks whether a structure has a vehicle in its queue: a unit that is neither a worker nor an army unit.
     */
    private boolean isQueuingVehicle(@NotNull Unit structure) {
        ProductionSystem production = this.game.getSystem(ProductionSystem.KEY);

        for (QueueEntry entry : production.getQueueEntries(structure)) {
            UnitType type = entry.getType();

            if (type != this.kit.getWorker() && this.kit.getRole(type) == null) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether a vehicle of the player that has an order to carry out stands where a structure lets out the vehicles it makes. An idle
     * vehicle there does not count: it is sent on or deployed by the part that moves the vehicles.
     */
    private boolean isExitTaken(@NotNull Unit structure) {
        OrderSystem orders = this.game.getSystem(OrderSystem.KEY);
        OrderType idle = this.content.getOrders().getType(StandardOrder.IDLE);

        for (int index = 0; index < this.vehicles.size(); index++) {
            Unit vehicle = this.vehicles.get(index);
            OrderType order = orders.findOrderType(vehicle);

            if (order != null && order != idle &&
                IntegerMathUtils.isWithinDistance(vehicle.getPositionX(), vehicle.getPositionY(),
                                                  structure.getPositionX(), structure.getPositionY(), EXIT_REACH)) {
                return true;
            }
        }

        return false;
    }


    /**
     * Gives a unit an order toward a place.
     *
     * @param unit  the unit
     * @param order the order
     * @param x     the x coordinate of the place
     * @param y     the y coordinate of the place
     * @return {@code true} if the order was given, {@code false} if it was refused
     */
    public boolean order(@NotNull Unit unit, @NotNull OrderType order, int x, int y) {
        return this.issue(unit, order, this.target.setPoint(x, y).setOperand(null));
    }

    /**
     * Gives a unit an order with a unit as target.
     *
     * @param unit       the unit
     * @param order      the order
     * @param targetUnit the target of the order
     * @return {@code true} if the order was given, {@code false} if it was refused
     */
    public boolean orderUnit(@NotNull Unit unit, @NotNull OrderType order, @NotNull Unit targetUnit) {
        return this.issue(unit, order, this.target.setUnit(targetUnit).setOperand(null));
    }

    /**
     * Gives a unit an order without target.
     *
     * @param unit  the unit
     * @param order the order
     * @return {@code true} if the order was given, {@code false} if it was refused
     */
    public boolean orderPlain(@NotNull Unit unit, @NotNull OrderType order) {
        return this.issue(unit, order, this.target.setNone().setOperand(null));
    }

    private boolean issue(@NotNull Unit unit, @NotNull OrderType order, @NotNull OrderTarget orderTarget) {
        boolean allowed = this.actions.issueOrder(this.request, unit, order, orderTarget, false).isAllowed();

        if (allowed) {
            this.tally.countCommand(this.tick);
        }

        return allowed;
    }

    /**
     * Orders the structure of a blueprint on a site and takes its cost out of what the player may still spend: a worker gets the build
     * order, a producer the order to make the vehicle for the site, an army unit the build order and the mark of a builder.
     *
     * @param blueprint the blueprint
     * @param builder   the worker or the producer
     * @param x         the x coordinate of the middle of the site
     * @param y         the y coordinate of the middle of the site
     * @return {@code true} if the order was given, {@code false} if it was refused
     */
    public boolean place(@NotNull Blueprint blueprint, @NotNull Unit builder, int x, int y) {
        boolean allowed;

        if (blueprint.isVehicle()) {
            allowed = this.actions.issueOrder(this.request, builder, this.content.getVehicleOrder(),
                                              this.target.setPoint(x, y).setOperand(blueprint.getOrdered()), false).isAllowed();
        } else {
            allowed = this.actions.build(this.request, builder, blueprint.getOrdered(), x, y).isAllowed();
        }

        if (allowed && !blueprint.isVehicle() && !this.getCatalog().isWorker(blueprint.getSource())) {
            this.marks.set(builder, UnitMarks.BUILDER);
        }

        if (allowed) {
            this.ordered[this.getCatalog().indexOf(blueprint.getStructure())]++;

            this.reserve(blueprint.getAlloy(), blueprint.getCondensate());
            this.tally.countCommand(this.tick);
        }

        return allowed;
    }

    /**
     * Adds a unit type to the queue of a producer and takes its cost out of what the player may still spend.
     *
     * @param producer the producer
     * @param type     the unit type
     * @return {@code true} if the unit type was added, {@code false} if it was refused
     */
    public boolean train(@NotNull Unit producer, @NotNull UnitType type) {
        boolean allowed = this.actions.train(this.request, producer, type).isAllowed();

        if (allowed) {
            this.reserve(this.getCatalog().getAlloyCost(type), this.getCatalog().getCondensateCost(type));
            this.tally.countCommand(this.tick);
        }

        return allowed;
    }

    /**
     * Takes an entry out of the queue of its producer.
     *
     * @param entry the entry
     * @return {@code true} if the entry was taken out, {@code false} if that was refused
     */
    public boolean cancel(@NotNull QueueEntry entry) {
        boolean allowed = this.actions.cancelTraining(this.request, entry).isAllowed();

        if (allowed) {
            this.tally.countCommand(this.tick);
        }

        return allowed;
    }

    /**
     * Starts a tech at a producer.
     *
     * @param producer the producer
     * @param tech     the tech
     * @return {@code true} if the research started, {@code false} if it was refused
     */
    public boolean research(@NotNull Unit producer, @NotNull TechType tech) {
        boolean allowed = this.actions.research(this.request, producer, tech).isAllowed();

        if (allowed) {
            this.tally.countCommand(this.tick);
            this.tally.count(ComputerDeed.RESEARCH);
        }

        return allowed;
    }

    /**
     * Starts the next level of an upgrade at a producer.
     *
     * @param producer the producer
     * @param upgrade  the upgrade
     * @return {@code true} if the research started, {@code false} if it was refused
     */
    public boolean upgrade(@NotNull Unit producer, @NotNull UpgradeType upgrade) {
        boolean allowed = this.actions.upgrade(this.request, producer, upgrade).isAllowed();

        if (allowed) {
            this.tally.countCommand(this.tick);
            this.tally.count(ComputerDeed.RESEARCH);
        }

        return allowed;
    }

    /**
     * Sets the rally target of a producer.
     *
     * @param producer   the producer
     * @param targetUnit the unit the made units go to
     * @return {@code true} if the rally target was set, {@code false} if it was refused
     */
    public boolean rally(@NotNull Unit producer, @NotNull Unit targetUnit) {
        boolean allowed = this.actions.setRallyTarget(this.request, producer, targetUnit).isAllowed();

        if (allowed) {
            this.tally.countCommand(this.tick);
        }

        return allowed;
    }

    /**
     * Sets the rally point of a producer.
     *
     * @param producer the producer
     * @param x        the x coordinate of the rally point
     * @param y        the y coordinate of the rally point
     * @return {@code true} if the rally point was set, {@code false} if it was refused
     */
    public boolean rally(@NotNull Unit producer, int x, int y) {
        boolean allowed = this.actions.setRallyPoint(this.request, producer, x, y).isAllowed();

        if (allowed) {
            this.tally.countCommand(this.tick);
        }

        return allowed;
    }
}
