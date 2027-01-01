package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.WeaponProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.combat.WeaponMount;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.air.AirProperties;
import org.fogofwarlabs.sc4j.smogfront.caligo.CaligoProperties;
import org.fogofwarlabs.sc4j.smogfront.combat.ShotRecords;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogConcealment;
import org.fogofwarlabs.sc4j.smogfront.smog.SmogSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The situation of the scenario task that shows how the Seren fare in smog ({@code smog-seren}), on the middle basin of the first map.
 * <p>
 * The situation first puts one Seren unit in the basin and an enemy unit at growing distances from it, in the same cloud and across the smog
 * edge, and reports for each distance whether the Seren side finds the enemy and why, and whether the Seren unit could fire at it. Then it
 * lets Seren groups fight Caligo and Faber groups of about equal cost in the open, in the basin and from the open into the basin, and
 * reports the share of the cost each side keeps, the shots of the Seren side and the orders of one Seren unit over the fight.
 */
final class SerenSmogScenarios {
    private static final int CELL = 32;
    private static final int HALF = 2;
    private static final int SECOND = 20;
    private static final int START_TICKS = 2;

    private static final int BASIN_X = 1536;
    private static final int BASIN_Y = 1536;
    private static final int EDGE_SEARCH = 20;

    private static final int @NotNull [] PROBE_CELLS = {2, 3, 4, 5, 6, 7, 8};
    private static final int EDGE_INSIDE_CELLS = 2;
    private static final int @NotNull [] VIEW_SHARES = {40, 60, 90};

    private static final long FIGHT_SEED = 1L;
    private static final int @NotNull [] FIGHT_OFFSETS = {-1, 0, 1};
    private static final int FIGHT_GAP = 9 * CELL;
    private static final int FIGHT_LIMIT = 120 * SECOND;
    private static final int FIGHT_STEP = 10;
    private static final int AMBUSH_CELLS = 5;
    private static final int APPROACH_CELLS = 6;
    private static final int PUSH_CELLS = 14;
    private static final int SUPPORT_CELLS = 3;
    private static final int TIMELINE_LIMIT = 16;

    private static final int ROW = 4;
    private static final int SPACING = 34;
    private static final int WIDE_SPACING = 56;

    private static final int PERCENT = 100;

    /**
     * Where a fight takes place.
     */
    private enum FightPlace {
        /**
         * Both groups on open ground.
         */
        OPEN,
        /**
         * Both groups in the basin smog.
         */
        SMOG,
        /**
         * The enemy waits in the basin smog near its edge and the Seren group comes from the open.
         */
        EDGE
    }

    /**
     * The outcome of a fight: the share of its cost each side keeps and the description of the fight.
     */
    private static final class FightResult {
        private final int serenKept;
        private final int enemyKept;
        private final @NotNull String description;

        /**
         * Creates a {@link FightResult} instance.
         *
         * @param serenKept   the share of its cost the Seren side keeps, in percent
         * @param enemyKept   the share of its cost the enemy side keeps, in percent
         * @param description the description of the fight
         */
        FightResult(int serenKept, int enemyKept, @NotNull String description) {
            this.serenKept   = serenKept;
            this.enemyKept   = enemyKept;
            this.description = description;
        }

        /**
         * @return the share of its cost the Seren side keeps, in percent
         */
        int getSerenKept() {
            return this.serenKept;
        }

        /**
         * @return the share of its cost the enemy side keeps, in percent
         */
        int getEnemyKept() {
            return this.enemyKept;
        }

        /**
         * @return the description of the fight
         */
        @NotNull String getDescription() {
            return this.description;
        }
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;

    /**
     * Creates a {@link SerenSmogScenarios} instance.
     *
     * @param content the game's content
     * @param maps    the game's maps
     */
    SerenSmogScenarios(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps) {
        this.content = content;
        this.maps    = maps;
    }


    /**
     * Runs the situation: the probes in the given game, the fights in games of their own.
     *
     * @param field the field of the game of the probes
     * @param lines receives the lines of the report
     */
    void run(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();

        field.run(START_TICKS);

        int edge = this.findEdge(game);

        lines.add("smog edge " + (edge - BASIN_X) / CELL + " cells east of the basin middle");

        for (String observer : List.of("warden", "zenith-set", "bulwark", "aerostat")) {
            for (String enemy : List.of("drover", "gleaner")) {
                lines.add(this.probe(field, observer + " in smog, " + enemy + " in the same cloud", observer, BASIN_X, enemy,
                                     BASIN_X - PROBE_CELLS[0] * CELL, -1));
            }
        }

        lines.add(this.probe(field, "warden in the open, drover in smog", "warden", edge + EDGE_INSIDE_CELLS * CELL, "drover", edge - CELL, -1));
        lines.add(this.probe(field, "warden in the open, gleaner in smog", "warden", edge + EDGE_INSIDE_CELLS * CELL, "gleaner", edge - CELL, -1));
        lines.add(this.probe(field, "warden in smog, gleaner in the open", "warden", edge - EDGE_INSIDE_CELLS * CELL, "gleaner", edge, 1));
        lines.add(this.probe(field, "aerostat over smog, den in the same cloud", "aerostat", BASIN_X, "den", BASIN_X - PROBE_CELLS[0] * CELL, -1));

        for (String observer : List.of("warden", "zenith-set", "bulwark", "aerostat")) {
            for (String enemy : List.of("drover", "gleaner")) {
                lines.add(this.describeView(field, field.getSeren(), observer, field.getFaber(), enemy));
            }
        }

        for (String observer : List.of("jack", "prowler")) {
            lines.add(this.describeView(field, field.getFaber(), observer, field.getSeren(), "tender"));
        }

        List<String[]> fights = List.of(
                new String[]{"warden:6,zenith-set:1", "prowler:15"},
                new String[]{"warden:6,zenith-set:1", "jack:10"},
                new String[]{"bulwark:4", "prowler:14"},
                new String[]{"zenith:2", "prowler:12"},
                new String[]{"aerostat:2,swift:2", "den:1,prowler:6,moth:3"}
        );

        for (String[] fight : fights) {
            for (FightPlace place : FightPlace.values()) {
                int serenKept = 0;
                int enemyKept = 0;

                for (int offset : FIGHT_OFFSETS) {
                    FightResult result = this.fight(field, fight[0], fight[1], place, offset * CELL);

                    serenKept += result.getSerenKept();
                    enemyKept += result.getEnemyKept();

                    lines.add(result.getDescription());
                }

                lines.add(place.name().toLowerCase(Locale.ROOT) + " mean of " + FIGHT_OFFSETS.length + ": " + fight[0] + " kept " +
                          serenKept / FIGHT_OFFSETS.length + "%, " + fight[1] + " kept " + enemyKept / FIGHT_OFFSETS.length + "%");
            }
        }
    }

    /**
     * Puts a Seren unit at a point of the basin row and an enemy unit at each distance of {@link #PROBE_CELLS} from it, one at a time, and
     * describes what the Seren side finds at each distance. The enemies go west of the first enemy place for the direction {@code -1}, east
     * of it for {@code 1}.
     */
    private @NotNull String probe(@NotNull ScenarioField field, @NotNull String label, @NotNull String observerType, int observerX,
                                  @NotNull String enemyType, int firstEnemyX, int direction) {
        Game game = field.getGame();
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);

        Unit observer = field.spawn(field.getSeren(), observerType, observerX, BASIN_Y);
        StringBuilder line = new StringBuilder(label);

        field.run(START_TICKS);
        line.append(": sight ").append(this.toCells(visibility.getSightRange(observer))).append(", weapon ")
            .append(this.describeRange(game, observer));

        for (int cells : PROBE_CELLS) {
            int enemyX = firstEnemyX + direction * (cells - PROBE_CELLS[0]) * CELL;
            int distance = Math.abs(enemyX - observerX) / CELL;
            Unit enemy = field.spawn(field.getFaber(), enemyType, enemyX, BASIN_Y);

            field.run(START_TICKS);
            line.append("; ").append(distance).append(" cells ").append(this.describeFind(game, observer, enemy));

            game.getUnitLifecycle().remove(enemy, RemovalCause.REMOVED);
        }

        game.getUnitLifecycle().remove(observer, RemovalCause.REMOVED);

        return line.toString();
    }

    /**
     * Puts a unit in the basin and an enemy unit in the same cloud at each share of {@link #VIEW_SHARES} of the unit's sight range outside the
     * smog, one at a time, and describes whether the owner of the unit sees the enemy unit there.
     */
    private @NotNull String describeView(@NotNull ScenarioField field, @NotNull Player owner, @NotNull String observerType,
                                         @NotNull Player enemyOwner, @NotNull String enemyType) {
        Game game = field.getGame();
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);

        UnitType type = field.getType(observerType);
        int sight = game.getContent().getTable(UnitType.KIND).get(UnitProperties.SIGHT_RANGE, type);
        Unit observer = field.spawn(owner, observerType, BASIN_X, BASIN_Y);
        StringBuilder line = new StringBuilder(observerType + " in smog, " + enemyType + " in the same cloud");

        field.run(START_TICKS);
        line.append(": sight ").append(this.toCells(sight)).append(", in smog ").append(this.toCells(visibility.getSightRange(observer)));

        for (int share : VIEW_SHARES) {
            Unit enemy = field.spawn(enemyOwner, enemyType, BASIN_X - sight * share / PERCENT, BASIN_Y);

            field.run(START_TICKS);

            boolean ground = visibility.isVisible(owner, enemy.getPositionX(), enemy.getPositionY());

            line.append("; ").append(share).append("% ").append(visibility.isUnitVisible(owner, enemy) ? "seen" : "not seen")
                .append(ground ? "" : " fogged");

            game.getUnitLifecycle().remove(enemy, RemovalCause.REMOVED);
        }

        game.getUnitLifecycle().remove(observer, RemovalCause.REMOVED);

        return line.toString();
    }

    /**
     * Describes whether the Seren side finds an enemy unit and why, and whether a Seren unit could fire at it: how it is found or
     * {@code hidden}, then {@code fire} or {@code no fire} if it is in the unit's weapon range, and {@code fogged} if it is found where the
     * Seren side does not see the ground.
     */
    private @NotNull String describeFind(@NotNull Game game, @NotNull Unit observer, @NotNull Unit enemy) {
        VisibilitySystem visibility = game.getSystem(VisibilitySystem.KEY);
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);

        Player seren = observer.findOwner();
        UnitType enemyType = enemy.findType();
        boolean shrouded = enemyType != null && table.get(CaligoProperties.SMOG_SHROUD, enemyType);
        boolean detected = seren != null && visibility.isDetected(seren, enemy);
        int gap = game.getUnitBounds().getGap(observer, enemy);

        String found;

        if (!game.getSystem(SmogSystem.KEY).isSmog(enemy.getPositionX(), enemy.getPositionY())) {
            found = "open";
        } else if (!detected) {
            found = "hidden";
        } else if (game.getSystem(ShotRecords.KEY).getShotCount(enemy) > 0) {
            found = "shot";
        } else if (!shrouded && gap <= SmogConcealment.PROXIMITY_RANGE) {
            found = "near";
        } else {
            found = "sight";
        }

        WeaponType weapon = this.findWeapon(game, observer);
        TypeTable<WeaponType> weapons = game.getContent().getTable(WeaponType.KIND);
        boolean inRange = weapon != null && gap >= weapons.get(WeaponProperties.MINIMUM_RANGE, weapon) &&
                          gap <= weapons.get(WeaponProperties.MAXIMUM_RANGE, weapon);
        String fire = inRange ? detected ? " fire" : " no fire" : "";
        boolean fogged = detected && seren != null && !visibility.isVisible(seren, enemy.getPositionX(), enemy.getPositionY());

        return found + fire + (fogged ? " fogged" : "");
    }

    /**
     * Runs one fight in a fresh game, both groups moved by a number of world units north or south, and describes its outcome.
     */
    private @NotNull FightResult fight(@NotNull ScenarioField template, @NotNull String serenGroup, @NotNull String enemyGroup,
                                       @NotNull FightPlace place, int offsetY) {
        SmogfrontGames games = new SmogfrontGames(template.getGame().getDefinition(), this.content, this.maps);
        ScenarioField field = new ScenarioField(games, this.content, this.maps, this.maps.getCatalog().getReferences().getFirst(), FIGHT_SEED,
                                                ControllerKind.HUMAN);
        Game game = field.getGame();
        SmogSystem smog = game.getSystem(SmogSystem.KEY);
        ShotRecords records = game.getSystem(ShotRecords.KEY);

        field.run(START_TICKS);

        int edge = this.findEdge(game);
        int[] open = CaligoScenarios.findOpen(game);

        int serenX;
        int serenY;
        int enemyX;
        int enemyY;

        switch (place) {
            case OPEN -> {
                serenX = open[0] + FIGHT_GAP / HALF;
                serenY = open[1] + offsetY;
                enemyX = open[0] - FIGHT_GAP / HALF;
                enemyY = open[1] + offsetY;
            }
            case SMOG -> {
                serenX = BASIN_X + FIGHT_GAP / HALF;
                serenY = BASIN_Y + offsetY;
                enemyX = BASIN_X - FIGHT_GAP / HALF;
                enemyY = BASIN_Y + offsetY;
            }
            default -> {
                serenX = edge + APPROACH_CELLS * CELL;
                serenY = BASIN_Y + offsetY;
                enemyX = edge - AMBUSH_CELLS * CELL;
                enemyY = BASIN_Y + offsetY;
            }
        }

        List<Unit> serenUnits = this.spawnGroup(field, field.getSeren(), serenGroup, serenX, serenY);
        List<Unit> enemyUnits = this.spawnGroup(field, field.getFaber(), enemyGroup, enemyX, enemyY);
        int serenCost = this.getValue(field, serenUnits, field.getSeren());
        int enemyCost = this.getValue(field, enemyUnits, field.getFaber());

        boolean enemyInSmog = smog.isSmog(enemyX, enemyY);
        boolean serenInSmog = smog.isSmog(serenX, serenY);

        int pushX = place == FightPlace.EDGE ? edge - PUSH_CELLS * CELL : enemyX - FIGHT_GAP / HALF;
        Unit traced = serenUnits.getFirst();

        for (Unit unit : serenUnits) {
            UnitType type = unit.findType();

            if (type == field.getType("zenith")) {
                field.order(unit, this.content.getOrders().getType(StandardOrder.MOVE),
                            OrderTarget.ofPoint(serenX - SUPPORT_CELLS * CELL, unit.getPositionY()));
                field.order(unit, field.getOrder("set-up"), OrderTarget.NONE, true);
            } else if (type != field.getType("zenith-set")) {
                field.order(unit, this.content.getOrders().getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(pushX, unit.getPositionY()));
            }
        }

        if (place != FightPlace.EDGE) {
            field.orderAll(this.findMovers(field, enemyUnits), this.content.getOrders().getType(StandardOrder.ATTACK_MOVE),
                           OrderTarget.ofPoint(serenX + FIGHT_GAP / HALF, serenY));
        }

        StringBuilder timeline = new StringBuilder();
        String lastState = "";
        int entries = 0;

        int switches = 0;
        int stalls = 0;
        Unit[] targets = new Unit[serenUnits.size()];

        int ticks = 0;

        while (ticks < FIGHT_LIMIT && this.countLiving(serenUnits, field.getSeren()) > 0 &&
               this.countLiving(enemyUnits, field.getFaber()) > 0) {
            String state = this.describeState(game, traced);

            for (int index = 0; index < serenUnits.size(); index++) {
                Unit unit = serenUnits.get(index);
                Unit target = unit.isInGame() ? game.getSystem(OrderSystem.KEY).findOrderTargetUnit(unit) : null;

                if (target != null && targets[index] != null && target != targets[index]) {
                    switches++;
                }

                if (target == null && unit.isInGame() && this.hasEnemyInRange(game, unit, enemyUnits)) {
                    stalls++;
                }

                targets[index] = target != null ? target : targets[index];
            }

            if (!state.equals(lastState) && entries < TIMELINE_LIMIT) {
                timeline.append(' ').append(ticks / SECOND).append("s ").append(state);
                lastState = state;
                entries++;
            }

            field.run(FIGHT_STEP);
            ticks += FIGHT_STEP;
        }

        int shots = 0;

        for (Unit unit : serenUnits) {
            shots += records.getShotCount(unit);
        }

        int serenKept = this.getValue(field, serenUnits, field.getSeren()) * PERCENT / Math.max(1, serenCost);
        int enemyKept = this.getValue(field, enemyUnits, field.getFaber()) * PERCENT / Math.max(1, enemyCost);

        String description = place.name().toLowerCase(Locale.ROOT) + " (seren in smog " + serenInSmog + ", enemy in smog " + enemyInSmog + ", row " +
                             offsetY / CELL + "): " + serenGroup + " (" + serenCost + ") vs " + enemyGroup + " (" + enemyCost + "): after " +
                             ticks / SECOND + " s seren kept " + serenKept + "% with " + shots + " shots, " + switches + " target switches, " +
                             stalls + " samples with an enemy in weapon range and no target, enemy kept " + enemyKept + "%; first " +
                             this.describeType(traced) + ":" + timeline;

        return new FightResult(serenKept, enemyKept, description);
    }

    /**
     * Checks whether a living enemy unit lies in the weapon range of a unit that has a weapon and stands still or moves.
     */
    private boolean hasEnemyInRange(@NotNull Game game, @NotNull Unit unit, @NotNull List<@NotNull Unit> enemies) {
        WeaponType weapon = this.findWeapon(game, unit);
        TypeTable<WeaponType> table = game.getContent().getTable(WeaponType.KIND);

        if (weapon == null) {
            return false;
        }

        for (Unit enemy : enemies) {
            if (!enemy.isInGame()) {
                continue;
            }

            int gap = game.getUnitBounds().getGap(unit, enemy);

            if (gap >= table.get(WeaponProperties.MINIMUM_RANGE, weapon) && gap <= table.get(WeaponProperties.MAXIMUM_RANGE, weapon) &&
                this.canHit(game, weapon, enemy)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether a weapon hits the layer of a unit: air units only by weapons that hit air, ground units only by weapons that hit the
     * ground.
     */
    private boolean canHit(@NotNull Game game, @NotNull WeaponType weapon, @NotNull Unit unit) {
        TypeTable<UnitType> table = game.getContent().getTable(UnitType.KIND);
        boolean air = AirProperties.isAirborne(table, unit.findType());
        Set<MovementLayer> layers = game.getContent().getTable(WeaponType.KIND).get(WeaponProperties.TARGETS, weapon).getLayers();

        return layers.isEmpty() || layers.contains(air ? MovementLayer.AIR : MovementLayer.GROUND);
    }

    /**
     * Describes the order of a unit and the distance to the unit it targets, in cells.
     */
    private @NotNull String describeState(@NotNull Game game, @NotNull Unit unit) {
        if (!unit.isInGame()) {
            return "gone";
        }

        OrderSystem orders = game.getSystem(OrderSystem.KEY);
        OrderType order = orders.findOrderType(unit);
        Unit target = orders.findOrderTargetUnit(unit);
        String name = order != null ? order.getId().getName() : "none";

        return target != null && target.isInGame() ? name + "@" + game.getUnitBounds().getGap(unit, target) / CELL : name;
    }

    /**
     * Puts down a group described as {@code type:count,type:count} in rows around a point, the first type nearest the other side.
     */
    private @NotNull List<@NotNull Unit> spawnGroup(@NotNull ScenarioField field, @NotNull Player owner, @NotNull String group, int x, int y) {
        TypeTable<UnitType> table = field.getGame().getContent().getTable(UnitType.KIND);
        List<Unit> units = new ArrayList<>();
        int rowY = y - SPACING;

        for (String part : group.split(",")) {
            String[] entry = part.split(":");
            int count = Integer.parseInt(entry[1]);
            boolean wide = table.has(UnitProperties.TAGS, field.getType(entry[0]), UnitTag.STRUCTURE) ||
                           !table.has(UnitProperties.TAGS, field.getType(entry[0]), this.content.getInfantryTag());
            int size = wide ? WIDE_SPACING : SPACING;

            units.addAll(field.spawnBlock(owner, entry[0], count, ROW, x - (Math.min(count, ROW) - 1) * size / HALF, rowY, size));
            rowY += (count + ROW - 1) / ROW * size;
        }

        return units;
    }

    /**
     * Returns the units of a list that move: those with a motion profile.
     */
    private @NotNull List<@NotNull Unit> findMovers(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> units) {
        TypeTable<UnitType> table = field.getGame().getContent().getTable(UnitType.KIND);
        List<Unit> movers = new ArrayList<>();

        for (Unit unit : units) {
            UnitType type = unit.findType();

            if (type != null && table.get(UnitProperties.MOTION_PROFILE, type) != null) {
                movers.add(unit);
            }
        }

        return movers;
    }

    /**
     * Returns the cost of the units of a list that still live for their owner, alloy and condensate together, each in the share of its hit
     * points it has left.
     */
    private int getValue(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> units, @NotNull Player owner) {
        CombatSystem combat = field.getGame().getSystem(CombatSystem.KEY);
        TypeTable<UnitType> table = field.getGame().getContent().getTable(UnitType.KIND);
        long value = 0;

        for (Unit unit : units) {
            UnitType type = unit.findType();

            if (type == null || !this.isLiving(unit, owner)) {
                continue;
            }

            int alloy = table.get(UnitProperties.COST, type, this.content.getAlloy());
            int cost = alloy + table.get(UnitProperties.COST, type, this.content.getCondensate());

            value += (long) cost * combat.getHitPoints(unit) / Math.max(1, combat.getMaximumHitPoints(unit));
        }

        return (int) value;
    }

    /**
     * Counts the units of a list that still live for their owner.
     */
    private int countLiving(@NotNull List<@NotNull Unit> units, @NotNull Player owner) {
        int count = 0;

        for (Unit unit : units) {
            if (this.isLiving(unit, owner)) {
                count++;
            }
        }

        return count;
    }

    /**
     * Checks whether a unit of a group still lives for the owner of the group: it is in the game and owned by the owner, as the wrecks of the
     * map's neutral player are not.
     */
    private boolean isLiving(@NotNull Unit unit, @NotNull Player owner) {
        return unit.isInGame() && unit.findOwner() == owner && unit.findType() != null;
    }

    /**
     * Returns the weapon of the first mount of a unit, or {@code null} for a unit without weapons.
     */
    private @Nullable WeaponType findWeapon(@NotNull Game game, @NotNull Unit unit) {
        UnitType type = unit.findType();
        List<WeaponMount> mounts = type != null ? game.getContent().getTable(UnitType.KIND).get(UnitProperties.WEAPONS, type) : List.of();

        return mounts.isEmpty() ? null : mounts.getFirst().getWeapon();
    }

    /**
     * Describes the weapon range of a unit in cells as {@code minimum-maximum}, or {@code none} for a unit without weapons.
     */
    private @NotNull String describeRange(@NotNull Game game, @NotNull Unit unit) {
        WeaponType weapon = this.findWeapon(game, unit);
        TypeTable<WeaponType> table = game.getContent().getTable(WeaponType.KIND);

        if (weapon == null) {
            return "none";
        }

        int minimum = table.get(WeaponProperties.MINIMUM_RANGE, weapon);
        int maximum = table.get(WeaponProperties.MAXIMUM_RANGE, weapon);

        return this.toCells(minimum) + "-" + this.toCells(maximum);
    }

    /**
     * Finds the world x of the centre of the first cell east of the basin middle, on its row, that is not in smog.
     */
    private int findEdge(@NotNull Game game) {
        SmogSystem smog = game.getSystem(SmogSystem.KEY);

        for (int cells = 0; cells < EDGE_SEARCH; cells++) {
            if (!smog.isSmog(BASIN_X + cells * CELL, BASIN_Y)) {
                return BASIN_X + cells * CELL;
            }
        }

        throw Exceptions.newIllegalStateException("The smog of the middle basin reaches beyond {0} cells.", EDGE_SEARCH);
    }

    /**
     * Returns the type name of a unit, or {@code gone} for a removed unit.
     */
    private @NotNull String describeType(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null ? type.getId().getName() : "gone";
    }

    /**
     * Returns a distance in world units as cells.
     */
    private @NotNull String toCells(int distance) {
        return String.valueOf((float) distance / CELL);
    }
}
