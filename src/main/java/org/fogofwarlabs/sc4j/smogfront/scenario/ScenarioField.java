package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.ability.AbilityCastEvent;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.content.type.MovementLayer;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.event.Delivery;
import org.fogofwarlabs.sc4j.engine.event.StandardPresentationEventBus;
import org.fogofwarlabs.sc4j.engine.game.*;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.movement.MotionState;
import org.fogofwarlabs.sc4j.engine.movement.MovementSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.Simulation;
import org.fogofwarlabs.sc4j.engine.spatial.UnitBounds;
import org.fogofwarlabs.sc4j.engine.terrain.GameTerrain;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Holds one game of a scripted situation ({@link ScenarioTask}): a game of two players on one of the game's maps, Seren as a person in the
 * slot {@value SmogfrontGames#PERSON_SLOT} and Faber in the slot {@value SmogfrontGames#OPPONENT_SLOT}, with the means to put units down, to
 * give orders as a player gives them, to run ticks and to measure where the units are.
 */
public final class ScenarioField {
    private final @NotNull SmogfrontContent content;

    private final @NotNull Game game;
    private final @NotNull Simulation simulation;

    /**
     * Creates a {@link ScenarioField} instance with a game in its start state.
     *
     * @param games    the games of the run's game definition
     * @param content  the game's content
     * @param maps     the game's maps
     * @param map      the map of the game
     * @param seed     the seed of the game's random generator
     * @param opponent who controls the Faber player
     */
    public ScenarioField(@NotNull SmogfrontGames games, @NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps,
                         @NotNull MapReference map, long seed, @NotNull ControllerKind opponent) {
        GameSetup.Builder builder = new GameSetup.Builder(map)
                .addPlayer(new PlayerSlot(SmogfrontGames.PERSON_SLOT, ControllerKind.HUMAN, Team.NONE, SmogfrontGames.PERSON_SLOT,
                                          content.getSeren()))
                .addPlayer(new PlayerSlot(SmogfrontGames.OPPONENT_SLOT, opponent, Team.NONE, SmogfrontGames.OPPONENT_SLOT, content.getFaber()));

        for (int slotIndex : maps.getCatalog().require(map).getNeutralSlots()) {
            builder.addPlayer(new PlayerSlot(slotIndex, ControllerKind.NEUTRAL, Team.NONE, slotIndex, null));
        }

        this.content = content;

        this.game       = games.createGame(builder.setSeed(seed).build());
        this.simulation = new Simulation(this.game);
    }

    /**
     * Creates a {@link ScenarioField} instance with the game of a setup in its start state.
     *
     * @param games   the games of the run's game definition
     * @param content the game's content
     * @param setup   the setup of the game
     */
    public ScenarioField(@NotNull SmogfrontGames games, @NotNull SmogfrontContent content, @NotNull GameSetup setup) {
        this.content = content;

        this.game       = games.createGame(setup);
        this.simulation = new Simulation(this.game);
    }


    /**
     * @return the game of the field
     */
    public @NotNull Game getGame() {
        return this.game;
    }

    /**
     * @return the Seren player
     */
    public @NotNull Player getSeren() {
        return this.game.getPlayer(SmogfrontGames.PERSON_SLOT);
    }

    /**
     * @return the Faber player
     */
    public @NotNull Player getFaber() {
        return this.game.getPlayer(SmogfrontGames.OPPONENT_SLOT);
    }

    /**
     * @return the ticks the game ran
     */
    public int getTick() {
        return this.simulation.getTick();
    }


    /**
     * Returns the unit type of a name in the pack's namespace.
     *
     * @param name the name of the unit type
     * @return the unit type
     * @throws IllegalArgumentException if the content has no unit type of the name
     */
    public @NotNull UnitType getType(@NotNull String name) {
        for (UnitType type : this.content.getUnitTypes()) {
            if (type.getId().getName().equals(name)) {
                return type;
            }
        }

        throw Exceptions.newIllegalArgumentException("The content has no unit type {0}.", name);
    }

    /**
     * Returns the order type of a name in the pack's namespace.
     *
     * @param name the name of the order type
     * @return the order type
     * @throws IllegalArgumentException if the content has no order type of the name
     */
    public @NotNull OrderType getOrder(@NotNull String name) {
        for (OrderType order : this.game.getContent().getDefinition().getTypes(OrderType.KIND).getTypes()) {
            if (order.getId().getName().equals(name)) {
                return order;
            }
        }

        throw Exceptions.newIllegalArgumentException("The content has no order type {0}.", name);
    }

    /**
     * Puts a complete unit down exactly at a position.
     *
     * @param owner the owner
     * @param type  the name of the unit type in the pack's namespace
     * @param x     the x coordinate of the position
     * @param y     the y coordinate of the position
     * @return the unit
     * @throws IllegalStateException if the unit pool is full
     */
    public @NotNull Unit spawn(@NotNull Player owner, @NotNull String type, int x, int y) {
        Unit unit = this.game.getUnitLifecycle().spawn(owner, this.getType(type), x, y);

        if (unit == null) {
            throw Exceptions.newIllegalStateException("The unit pool is full: no unit of the type {0}.", type);
        }

        this.game.getUnitLifecycle().complete(unit);

        return unit;
    }

    /**
     * Puts a block of complete units down: rows of the given length, the units the given distance apart.
     *
     * @param owner     the owner
     * @param type      the name of the unit type in the pack's namespace
     * @param count     the number of units
     * @param rowLength the units of one row
     * @param x         the x coordinate of the first unit
     * @param y         the y coordinate of the first unit
     * @param distance  the distance between two neighbours
     * @return the units, in the order they were put down
     */
    public @NotNull List<@NotNull Unit> spawnBlock(@NotNull Player owner, @NotNull String type, int count, int rowLength, int x, int y,
                                                   int distance) {
        List<Unit> units = new ArrayList<>();

        for (int index = 0; index < count; index++) {
            units.add(this.spawn(owner, type, x + index % rowLength * distance, y + index / rowLength * distance));
        }

        return units;
    }

    /**
     * Removes every unit of a player that is in the game as if it died.
     *
     * @param owner the owner
     */
    public void destroyAll(@NotNull Player owner) {
        EntityPool<Unit> pool = this.game.getPool(Unit.KIND);
        List<Unit> units = new ArrayList<>();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.isInGame() && unit.findOwner() == owner) {
                units.add(unit);
            }
        }

        for (Unit unit : units) {
            this.game.getUnitLifecycle().remove(unit, RemovalCause.DEATH);
        }
    }

    /**
     * Collects the units of a player of a type that are on the map, in pool order.
     *
     * @param owner the owner
     * @param type  the name of the unit type in the pack's namespace
     * @return the units
     */
    public @NotNull List<@NotNull Unit> findUnits(@NotNull Player owner, @NotNull String type) {
        EntityPool<Unit> pool = this.game.getPool(Unit.KIND);
        UnitType wanted = this.getType(type);
        List<Unit> units = new ArrayList<>();

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            if (unit.isInWorld() && unit.findOwner() == owner && unit.findType() == wanted) {
                units.add(unit);
            }
        }

        return units;
    }

    /**
     * Gives a unit an order as its owner gives it: checked like the order of a player and replacing the unit's orders.
     *
     * @param unit   the unit
     * @param order  the order type
     * @param target the target of the order
     * @return the verdict of the order
     */
    public @NotNull ActionVerdict order(@NotNull Unit unit, @NotNull OrderType order, @NotNull OrderTarget target) {
        return this.order(unit, order, target, false);
    }

    /**
     * Gives a unit an order as its owner gives it: checked like the order of a player.
     *
     * @param unit   the unit
     * @param order  the order type
     * @param target the target of the order
     * @param queued {@code true} to append the order to the unit's queue, {@code false} to replace the unit's orders
     * @return the verdict of the order
     */
    public @NotNull ActionVerdict order(@NotNull Unit unit, @NotNull OrderType order, @NotNull OrderTarget target, boolean queued) {
        Player owner = unit.findOwner();

        if (owner == null) {
            return ActionVerdict.NOT_OWNED;
        }

        return this.game.getPlayerActions().issueOrder(this.game.getPlayerActions().getRequest(owner), unit, order, target, queued);
    }

    /**
     * Gives every unit of a list the same order ({@link #order(Unit, OrderType, OrderTarget)}), in list order.
     *
     * @param units  the units
     * @param order  the order type
     * @param target the target of the order
     */
    public void orderAll(@NotNull List<@NotNull Unit> units, @NotNull OrderType order, @NotNull OrderTarget target) {
        for (Unit unit : units) {
            this.order(unit, order, target);
        }
    }

    /**
     * Lets a unit train a unit type as its owner asks for it.
     *
     * @param producer the producing unit
     * @param type     the name of the unit type
     * @return the verdict of the action
     */
    public @NotNull ActionVerdict train(@NotNull Unit producer, @NotNull String type) {
        Player owner = producer.findOwner();

        if (owner == null) {
            return ActionVerdict.NOT_OWNED;
        }

        return this.game.getPlayerActions().train(this.game.getPlayerActions().getRequest(owner), producer, this.getType(type));
    }

    /**
     * Lets a worker build a unit type on a site as its owner asks for it.
     *
     * @param worker the worker
     * @param type   the name of the unit type
     * @param x      the x coordinate of the middle of the site
     * @param y      the y coordinate of the middle of the site
     * @return the verdict of the action
     */
    public @NotNull ActionVerdict build(@NotNull Unit worker, @NotNull String type, int x, int y) {
        Player owner = worker.findOwner();

        if (owner == null) {
            return ActionVerdict.NOT_OWNED;
        }

        return this.game.getPlayerActions().build(this.game.getPlayerActions().getRequest(owner), worker, this.getType(type), x, y);
    }

    /**
     * Sets the alloy of a player.
     *
     * @param player the player
     * @param amount the alloy
     */
    public void setAlloy(@NotNull Player player, int amount) {
        this.game.getSystem(EconomySystem.KEY).setAmount(player, this.content.getAlloy(), amount);
    }

    /**
     * Returns the alloy of a player.
     *
     * @param player the player
     * @return the alloy
     */
    public int getAlloy(@NotNull Player player) {
        return this.game.getSystem(EconomySystem.KEY).getAmount(player, this.content.getAlloy());
    }

    /**
     * Runs ticks of the game.
     *
     * @param ticks the number of ticks
     */
    public void run(int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            this.simulation.tick();
        }
    }

    /**
     * Runs ticks of the game until every unit of a list that is in the game stood still for a number of ticks in a row. The ticks they stood still
     * are not part of the result.
     *
     * @param units     the units
     * @param restTicks the ticks in a row every unit must stand still
     * @param limit     the most ticks to run
     * @return the ticks run until the units came to rest, or {@code -1} if they did not come to rest within the limit
     */
    public int runUntilRest(@NotNull List<@NotNull Unit> units, int restTicks, int limit) {
        int[] lastX = new int[units.size()];
        int[] lastY = new int[units.size()];
        int still = 0;

        for (int tick = 0; tick < limit; tick++) {
            boolean moved = false;

            for (int index = 0; index < units.size(); index++) {
                Unit unit = units.get(index);

                if (unit.isInGame() && (unit.getPositionX() != lastX[index] || unit.getPositionY() != lastY[index])) {
                    moved = true;
                }

                lastX[index] = unit.getPositionX();
                lastY[index] = unit.getPositionY();
            }

            still = moved ? 0 : still + 1;

            if (still >= restTicks) {
                return tick - restTicks + 1;
            }

            this.simulation.tick();
        }

        return -1;
    }

    /**
     * Runs ticks of the game until no unit of a list that is in the game runs an order of a type.
     *
     * @param units the units
     * @param order the order type
     * @param limit the most ticks to run
     * @return the ticks run until no unit ran the order, or {@code -1} if a unit still ran it at the limit
     */
    public int runUntilDone(@NotNull List<@NotNull Unit> units, @NotNull OrderType order, int limit) {
        for (int tick = 0; tick < limit; tick++) {
            if (this.countOrder(units, order) == 0) {
                return tick;
            }

            this.simulation.tick();
        }

        return -1;
    }

    /**
     * Runs ticks of the game until a unit used an ability.
     *
     * @param caster the unit
     * @param limit  the most ticks to run
     * @return the ticks run until the unit used an ability, or {@code -1} if it used none within the limit
     */
    public int runUntilCast(@NotNull Unit caster, int limit) {
        StandardPresentationEventBus events = new StandardPresentationEventBus();
        AtomicBoolean cast = new AtomicBoolean();
        int ticks = 0;

        events.attach(this.simulation);
        events.addListener(AbilityCastEvent.TYPE, event -> cast.set(cast.get() || event.getCaster() == caster), Delivery.PREDICTED);

        while (!cast.get() && ticks < limit) {
            this.simulation.tick();
            this.simulation.getEffects().play();

            ticks++;
        }

        events.detach();

        return cast.get() ? ticks : -1;
    }

    /**
     * Runs ticks of the game until a player has a unit of a type that it did not have before.
     *
     * @param owner the player
     * @param type  the name of the unit type
     * @param limit the most ticks to run
     * @return the new unit, or {@code null} if the player got none within the limit
     */
    public @Nullable Unit runUntilNew(@NotNull Player owner, @NotNull String type, int limit) {
        List<Unit> known = this.findUnits(owner, type);

        for (int tick = 0; tick < limit; tick++) {
            this.simulation.tick();

            for (Unit unit : this.findUnits(owner, type)) {
                if (!known.contains(unit)) {
                    return unit;
                }
            }
        }

        return null;
    }

    /**
     * Makes a rectangle of the map impassable on the ground.
     *
     * @param left   the left edge of the rectangle in world units
     * @param top    the top edge of the rectangle in world units
     * @param right  the right edge of the rectangle in world units, inclusive
     * @param bottom the bottom edge of the rectangle in world units, inclusive
     */
    public void block(int left, int top, int right, int bottom) {
        GameTerrain terrain = this.game.getTerrain();
        MovementLayer ground = terrain.getMovementLayers().get(0);
        int cellWidth = terrain.getWalkGrid().getCellWidth();
        int cellHeight = terrain.getWalkGrid().getCellHeight();

        for (int row = top / cellHeight; row <= bottom / cellHeight; row++) {
            for (int column = left / cellWidth; column <= right / cellWidth; column++) {
                terrain.setPassable(ground, column, row, false);
            }
        }
    }


    /**
     * Counts the pairs of units of a list whose collision boxes overlap by more than a tolerance on both axes.
     *
     * @param units     the units
     * @param tolerance the overlap in world units that does not count
     * @return the number of overlapping pairs
     */
    public int countOverlaps(@NotNull List<@NotNull Unit> units, int tolerance) {
        UnitBounds bounds = this.game.getUnitBounds();
        int pairs = 0;

        for (int first = 0; first < units.size(); first++) {
            for (int second = first + 1; second < units.size(); second++) {
                Unit unit = units.get(first);
                Unit other = units.get(second);

                if (!unit.isInGame() || !other.isInGame()) {
                    continue;
                }

                int horizontal = Math.min(bounds.getRight(unit), bounds.getRight(other)) - Math.max(bounds.getLeft(unit), bounds.getLeft(other)) + 1;
                int vertical = Math.min(bounds.getBottom(unit), bounds.getBottom(other)) - Math.max(bounds.getTop(unit), bounds.getTop(other)) + 1;

                if (horizontal > tolerance && vertical > tolerance) {
                    pairs++;
                }
            }
        }

        return pairs;
    }

    /**
     * Returns the largest distance of a unit of a list from a point, the larger of the horizontal and the vertical distance.
     *
     * @param units the units
     * @param x     the x coordinate of the point
     * @param y     the y coordinate of the point
     * @return the largest distance in world units, {@code 0} for no unit in the game
     */
    public int findLargestDistance(@NotNull List<@NotNull Unit> units, int x, int y) {
        int largest = 0;

        for (Unit unit : units) {
            if (unit.isInGame()) {
                largest = Math.max(largest, Math.max(Math.abs(unit.getPositionX() - x), Math.abs(unit.getPositionY() - y)));
            }
        }

        return largest;
    }

    /**
     * Counts the units of a list that are in the game and no farther from a point than a distance, the larger of the horizontal and the
     * vertical distance.
     *
     * @param units    the units
     * @param x        the x coordinate of the point
     * @param y        the y coordinate of the point
     * @param distance the largest distance in world units
     * @return the number of units
     */
    public int countNear(@NotNull List<@NotNull Unit> units, int x, int y, int distance) {
        int count = 0;

        for (Unit unit : units) {
            if (unit.isInGame() && Math.max(Math.abs(unit.getPositionX() - x), Math.abs(unit.getPositionY() - y)) <= distance) {
                count++;
            }
        }

        return count;
    }

    /**
     * Measures how far a unit is from a point.
     *
     * @param unit the unit
     * @param x    the x coordinate of the point
     * @param y    the y coordinate of the point
     * @return the distance in world units, rounded down
     */
    public int getDistance(@NotNull Unit unit, int x, int y) {
        return (int) Math.hypot(unit.getPositionX() - x, unit.getPositionY() - y);
    }

    /**
     * Counts the units of a list that are in the game and whose collision box overlaps that of another unit.
     *
     * @param units the units
     * @param other the other unit
     * @return the number of overlapping units
     */
    public int countOverlapping(@NotNull List<@NotNull Unit> units, @NotNull Unit other) {
        UnitBounds bounds = this.game.getUnitBounds();
        int count = 0;

        for (Unit unit : units) {
            if (unit.isInGame() && unit != other && bounds.getRight(unit) >= bounds.getLeft(other) &&
                bounds.getLeft(unit) <= bounds.getRight(other) && bounds.getBottom(unit) >= bounds.getTop(other) &&
                bounds.getTop(unit) <= bounds.getBottom(other)) {
                count++;
            }
        }

        return count;
    }

    /**
     * Counts the units of a list that are in the game and whose current order is of a type.
     *
     * @param units the units
     * @param order the order type
     * @return the number of units
     */
    public int countOrder(@NotNull List<@NotNull Unit> units, @NotNull OrderType order) {
        OrderSystem orders = this.game.getSystem(OrderSystem.KEY);
        int count = 0;

        for (Unit unit : units) {
            if (unit.isInGame() && orders.findOrderType(unit) == order) {
                count++;
            }
        }

        return count;
    }

    /**
     * Describes a unit for a report: its type, position, speed and order.
     *
     * @param unit the unit
     * @return the description
     */
    public @NotNull String describe(@Nullable Unit unit) {
        if (unit == null || !unit.isInGame()) {
            return "gone";
        }

        UnitType type = unit.findType();
        OrderType order = this.game.getSystem(OrderSystem.KEY).findOrderType(unit);
        MotionState motion = this.game.getSystem(MovementSystem.KEY).requireMotionState();

        return (type != null ? type.getId().getName() : "?") + "@" + unit.getPositionX() + "," + unit.getPositionY() +
               " speed " + motion.getCurrentSpeed(unit) + " order " + (order != null ? order.getId().getName() : "none");
    }
}
