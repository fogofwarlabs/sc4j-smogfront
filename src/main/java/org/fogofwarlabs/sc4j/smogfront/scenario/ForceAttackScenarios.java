package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.combat.CombatSystem;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.economy.HarvestSystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerRelation;
import org.fogofwarlabs.sc4j.engine.game.PlayerRelations;
import org.fogofwarlabs.sc4j.engine.lifecycle.RemovalCause;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.spatial.UnitFilter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.combat.ShotRecords;
import org.fogofwarlabs.sc4j.smogfront.combat.SmogfrontCombatSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * The situations of the scenario task that show the attack order on a unit that is no enemy ({@link SmogfrontCombatSystem#canAttack}):
 * Wardens that attack an own Warden, then an own Habitat, while the victim and idle own Wardens beside it do not answer, and a move on an own
 * unit that fires no shot ({@code force-own}); Wardens that attack an allied unit ({@code force-ally}); Wardens on an attack move past own
 * Wardens to an enemy ({@code force-advance}); a set-up Zenith that attacks an own Habitat at range beside own Wardens ({@code force-zenith});
 * Wardens ordered to attack a Stack and a Husk ({@code force-neutral}); and a set-up Zenith with an enemy Crawler in weapon range that its side
 * sees only while an own Tender stands beside it ({@code unseen-target}).
 */
final class ForceAttackScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("force-own", "force-ally", "force-advance", "force-zenith", "force-neutral",
                                                                "unseen-target");

    private static final int CELL = 32;

    private static final int ATTACKERS_X = 1000;
    private static final int ATTACKERS_Y = 1100;
    private static final int ATTACKER_COUNT = 4;
    private static final int ATTACKER_ROW = 2;
    private static final int UNIT_GAP = 40;
    private static final int VICTIM_X = 1180;
    private static final int VICTIM_Y = 1120;
    private static final int BYSTANDERS_X = 1140;
    private static final int BYSTANDERS_Y = 1220;
    private static final int BYSTANDER_COUNT = 3;
    private static final int HABITAT_X = 1008;
    private static final int HABITAT_Y = 1328;

    private static final int ADVANCE_TARGET_X = 1560;
    private static final int ADVANCE_STANDING_X = 1280;
    private static final int ADVANCE_STANDING_COUNT = 4;
    private static final int ADVANCE_STANDING_ROW = 1;

    private static final int ZENITH_X = 1000;
    private static final int ZENITH_Y = 1120;
    private static final int ZENITH_HABITAT_X = 1296;
    private static final int ZENITH_HABITAT_Y = 1136;
    private static final int GUARD_OFFSET = 64;

    private static final int UNSEEN_X = 1360;
    private static final int UNSEEN_Y = 1136;
    private static final int SPOTTER_OFFSET = 128;
    private static final int WATCH_TICKS = 240;

    private static final int SETTLE_TICKS = 20;
    private static final int FIGHT_LIMIT = 1200;
    private static final int SIEGE_LIMIT = 3000;
    private static final int MOVE_TICKS = 200;
    private static final int REFUSAL_TICKS = 10;
    private static final int NEUTRAL_SEARCH = 4096;

    private final @NotNull SmogfrontContent content;

    /**
     * Creates a {@link ForceAttackScenarios} instance.
     *
     * @param content the game's content
     */
    ForceAttackScenarios(@NotNull SmogfrontContent content) {
        this.content = content;
    }


    /**
     * Runs a situation in a game of its own.
     *
     * @param name  the name of the situation, one of {@link #NAMES}
     * @param field the field of the game
     * @param lines receives the lines of the report
     * @throws IllegalArgumentException if no situation has the name
     */
    void run(@NotNull String name, @NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        switch (name) {
            case "force-own" -> this.runOwn(field, lines);
            case "force-ally" -> this.runAlly(field, lines);
            case "force-advance" -> this.runAdvance(field, lines);
            case "force-zenith" -> this.runZenith(field, lines);
            case "force-neutral" -> this.runNeutral(field, lines);
            case "unseen-target" -> this.runUnseen(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Lets four Wardens attack an own Warden beside three idle own Wardens, then an own Habitat, and reports the verdicts, how long each
     * victim lasted, the shots of the victim and of the idle Wardens and the hit points of the attackers; then moves the attackers onto an
     * idle Warden and reports whether they fired.
     */
    private void runOwn(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(field.getGame());
        ShotRecords records = field.getGame().getSystem(ShotRecords.KEY);

        List<Unit> attackers = field.spawnBlock(field.getSeren(), "warden", ATTACKER_COUNT, ATTACKER_ROW, ATTACKERS_X, ATTACKERS_Y, UNIT_GAP);
        Unit victim = field.spawn(field.getSeren(), "warden", VICTIM_X, VICTIM_Y);
        List<Unit> bystanders = field.spawnBlock(field.getSeren(), "warden", BYSTANDER_COUNT, BYSTANDER_COUNT, BYSTANDERS_X, BYSTANDERS_Y,
                                                 UNIT_GAP);
        Unit habitat = field.spawn(field.getSeren(), "habitat", HABITAT_X, HABITAT_Y);
        Unit first = attackers.getFirst();

        field.run(SETTLE_TICKS);

        lines.add("own warden before the order: can attack " + combat.canAttack(first, victim) + ", takes on its own " +
                  combat.canAcquire(first, victim) + "; own habitat: can attack " + combat.canAttack(first, habitat));

        ActionVerdict verdict = this.orderAll(field, attackers, victim);
        int victimTicks = this.runUntilGone(field, victim, FIGHT_LIMIT);

        field.run(SETTLE_TICKS);
        lines.add("4 wardens attack an own warden: verdict " + verdict + ", gone after " + victimTicks + " ticks " + !victim.isInGame() +
                  ", shots of the victim " + records.getShotCount(victim) + ", shots of the 3 idle wardens beside it " +
                  this.sumShots(records, bystanders) + ", hit points of the idle wardens " + this.sumHitPoints(combat, bystanders) + "/" +
                  this.sumMaximumHitPoints(combat, bystanders) + ", of the attackers " + this.sumHitPoints(combat, attackers) + "/" +
                  this.sumMaximumHitPoints(combat, attackers) + ", attackers still in an attack order " +
                  field.countOrder(attackers, orders.getType(StandardOrder.ATTACK)));

        verdict = this.orderAll(field, attackers, habitat);

        int habitatTicks = this.runUntilGone(field, habitat, SIEGE_LIMIT);

        lines.add("4 wardens attack an own habitat: verdict " + verdict + ", gone after " + habitatTicks + " ticks " + !habitat.isInGame() +
                  ", shots of the idle wardens " + this.sumShots(records, bystanders));

        Unit followed = bystanders.getFirst();
        boolean acquired = combat.canAcquire(first, followed);

        field.orderAll(attackers, orders.getType(StandardOrder.MOVE), OrderTarget.ofUnit(followed));
        field.run(MOVE_TICKS);

        lines.add("right press on an own warden: taken on its own " + acquired + ", so a move on it; after " + MOVE_TICKS +
                  " ticks its hit points " + this.toWhole(combat.getHitPoints(followed)) + "/" +
                  this.toWhole(combat.getMaximumHitPoints(followed)) + ", attackers in an attack order " +
                  field.countOrder(attackers, orders.getType(StandardOrder.ATTACK)));
    }

    /**
     * Makes the Faber player an ally of the Seren player both ways and lets four Wardens attack an armed allied Runt beside another one, and
     * reports the verdict, how long the Runt lasted and the shots of the two Runts.
     */
    private void runAlly(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        PlayerRelations relations = game.getRelations();
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(game);
        ShotRecords records = game.getSystem(ShotRecords.KEY);

        List<Unit> attackers = field.spawnBlock(field.getSeren(), "warden", ATTACKER_COUNT, ATTACKER_ROW, ATTACKERS_X, ATTACKERS_Y, UNIT_GAP);
        Unit victim = field.spawn(field.getFaber(), "runt", VICTIM_X, VICTIM_Y);
        Unit beside = field.spawn(field.getFaber(), "runt", VICTIM_X, VICTIM_Y + UNIT_GAP);

        relations.setRelation(field.getSeren(), field.getFaber(), PlayerRelation.ALLY);
        relations.setRelation(field.getFaber(), field.getSeren(), PlayerRelation.ALLY);
        field.run(SETTLE_TICKS);

        boolean acquired = combat.canAcquire(attackers.getFirst(), victim);
        ActionVerdict verdict = this.orderAll(field, attackers, victim);
        int ticks = this.runUntilGone(field, victim, FIGHT_LIMIT);

        lines.add("4 wardens attack an allied runt: taken on its own before " + acquired + ", verdict " + verdict + ", gone after " + ticks +
                  " ticks " + !victim.isInGame() + ", shots of the victim " + records.getShotCount(victim) + ", of the runt beside it " +
                  records.getShotCount(beside) + ", hit points of the attackers " + this.sumHitPoints(combat, attackers) + "/" +
                  this.sumMaximumHitPoints(combat, attackers));
    }

    /**
     * Sends four Wardens on an attack move through a line of own idle Wardens to an enemy Runt and reports the hit points and shots of the
     * own Wardens and whether the Runt fell.
     */
    private void runAdvance(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        StandardOrders orders = this.content.getOrders();
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(field.getGame());
        ShotRecords records = field.getGame().getSystem(ShotRecords.KEY);

        List<Unit> movers = field.spawnBlock(field.getSeren(), "warden", ATTACKER_COUNT, ATTACKER_ROW, ATTACKERS_X, ATTACKERS_Y, UNIT_GAP);
        List<Unit> standing = field.spawnBlock(field.getSeren(), "warden", ADVANCE_STANDING_COUNT, ADVANCE_STANDING_ROW, ADVANCE_STANDING_X,
                                               ATTACKERS_Y - UNIT_GAP, UNIT_GAP);
        Unit enemy = field.spawn(field.getFaber(), "runt", ADVANCE_TARGET_X, ATTACKERS_Y);

        field.run(SETTLE_TICKS);
        field.orderAll(movers, orders.getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(ADVANCE_TARGET_X, ATTACKERS_Y));

        int ticks = this.runUntilGone(field, enemy, FIGHT_LIMIT);

        lines.add("4 wardens attack-move past 4 own wardens to an enemy runt: runt gone after " + ticks + " ticks " + !enemy.isInGame() +
                  ", shots of the movers " + this.sumShots(records, movers) + ", hit points of the own wardens they passed " +
                  this.sumHitPoints(combat, standing) + "/" + this.sumMaximumHitPoints(combat, standing) + ", their shots " +
                  this.sumShots(records, standing));
    }

    /**
     * Lets a set-up Zenith attack an own Habitat at range with own Wardens on both sides of the Habitat, and reports the verdict, the distance,
     * how long the Habitat lasted and the hit points of the Wardens.
     */
    private void runZenith(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(field.getGame());
        ShotRecords records = field.getGame().getSystem(ShotRecords.KEY);

        Unit zenith = field.spawn(field.getSeren(), "zenith-set", ZENITH_X, ZENITH_Y);
        Unit habitat = field.spawn(field.getSeren(), "habitat", ZENITH_HABITAT_X, ZENITH_HABITAT_Y);
        List<Unit> guards = List.of(field.spawn(field.getSeren(), "warden", ZENITH_HABITAT_X, ZENITH_HABITAT_Y - GUARD_OFFSET),
                                    field.spawn(field.getSeren(), "warden", ZENITH_HABITAT_X, ZENITH_HABITAT_Y + GUARD_OFFSET));

        field.run(SETTLE_TICKS);

        ActionVerdict verdict = field.order(zenith, this.content.getOrders().getType(StandardOrder.ATTACK), OrderTarget.ofUnit(habitat));
        int ticks = this.runUntilGone(field, habitat, SIEGE_LIMIT);

        lines.add("set-up zenith attacks an own habitat " + field.getDistance(zenith, ZENITH_HABITAT_X, ZENITH_HABITAT_Y) / CELL +
                  " cells away: verdict " + verdict + ", gone after " + ticks + " ticks " + !habitat.isInGame() + ", zenith shots " +
                  records.getShotCount(zenith) + ", hit points of the own wardens beside the habitat " + this.sumHitPoints(combat, guards) + "/" +
                  this.sumMaximumHitPoints(combat, guards));
    }

    /**
     * Sets up a Zenith with an enemy Crawler in its weapon range and beyond its sight, places an own unarmed unit that sees the Crawler, takes it
     * away again, and reports for each step whether the Crawler is seen and how many shots the Zenith fired.
     */
    private void runUnseen(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Unit zenith = field.spawn(field.getSeren(), "zenith-set", ZENITH_X, ZENITH_Y);
        Unit crawler = field.spawn(field.getFaber(), "crawler", UNSEEN_X, UNSEEN_Y);

        lines.add("enemy crawler " + field.getDistance(zenith, UNSEEN_X, UNSEEN_Y) / CELL + " cells from a set-up zenith: " +
                  this.watch(field, zenith, crawler));

        Unit spotter = field.spawn(field.getSeren(), "tender", UNSEEN_X, UNSEEN_Y + SPOTTER_OFFSET);

        lines.add("with a spotter: " + this.watch(field, zenith, crawler));

        if (spotter.isInGame()) {
            field.getGame().getUnitLifecycle().remove(spotter, RemovalCause.REMOVED);
        }

        lines.add("the spotter gone: " + this.watch(field, zenith, crawler));
    }

    /**
     * Runs a while and describes whether the owner of a unit sees a target and how many shots the unit fired in that time.
     */
    private @NotNull String watch(@NotNull ScenarioField field, @NotNull Unit unit, @NotNull Unit target) {
        Game game = field.getGame();
        ShotRecords records = game.getSystem(ShotRecords.KEY);

        field.run(SETTLE_TICKS);

        int before = records.getShotCount(unit);

        field.run(WATCH_TICKS);

        return "seen " + game.getSystem(VisibilitySystem.KEY).isUnitVisible(field.getSeren(), target) + ", shots in " + WATCH_TICKS + " ticks " +
               (records.getShotCount(unit) - before);
    }

    /**
     * Orders Wardens to attack a Stack and a Husk of the map and reports the verdicts, whether the Wardens can attack them and what the Wardens
     * do a moment later.
     */
    private void runNeutral(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        Game game = field.getGame();
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(game);
        ShotRecords records = game.getSystem(ShotRecords.KEY);
        OrderSystem orders = game.getSystem(OrderSystem.KEY);

        Unit husk = game.getSystem(HarvestSystem.KEY).findResourceContainer(this.content.getAlloy(), ATTACKERS_X, ATTACKERS_Y, NEUTRAL_SEARCH,
                                                                            UnitFilter.ANY);
        Player neutral = husk != null ? husk.findOwner() : null;

        if (husk == null || neutral == null) {
            throw Exceptions.newIllegalStateException("The map has no Husk with an owner.");
        }

        List<Unit> stacks = field.findUnits(neutral, "stack");

        if (stacks.isEmpty()) {
            throw Exceptions.newIllegalStateException("The map has no Stack.");
        }

        for (Unit target : List.of(stacks.getFirst(), husk)) {
            Unit warden = field.spawn(field.getSeren(), "warden", target.getPositionX(), target.getPositionY() + 3 * CELL);

            field.run(SETTLE_TICKS);

            ActionVerdict verdict = field.order(warden, this.content.getOrders().getType(StandardOrder.ATTACK), OrderTarget.ofUnit(target));

            field.run(REFUSAL_TICKS);

            String name = target == husk ? "husk" : "stack";
            OrderType order = orders.findOrderType(warden);

            lines.add("warden attacks a " + name + ": verdict " + verdict + ", can attack " + combat.canAttack(warden, target) + ", hit points " +
                      this.toWhole(combat.getHitPoints(target)) + ", order " + REFUSAL_TICKS + " ticks later " +
                      (order != null ? order.getId().getName() : "none") + ", shots " + records.getShotCount(warden) + ", " + name +
                      " in the game " + target.isInGame());
        }
    }

    /**
     * Orders every unit of a list to attack a target and returns the verdict of the last refused order, or
     * {@link ActionVerdict#ALLOWED} if none was refused.
     */
    private @NotNull ActionVerdict orderAll(@NotNull ScenarioField field, @NotNull List<@NotNull Unit> units, @NotNull Unit target) {
        ActionVerdict result = ActionVerdict.ALLOWED;

        for (Unit unit : units) {
            ActionVerdict verdict = field.order(unit, this.content.getOrders().getType(StandardOrder.ATTACK), OrderTarget.ofUnit(target));

            if (!verdict.isAllowed()) {
                result = verdict;
            }
        }

        return result;
    }

    /**
     * Runs ticks until a unit left the game or a limit of ticks ran.
     *
     * @return the ticks run
     */
    private int runUntilGone(@NotNull ScenarioField field, @NotNull Unit unit, int limit) {
        int ticks = 0;

        while (ticks < limit && unit.isInGame()) {
            field.run(1);
            ticks++;
        }

        return ticks;
    }

    private int sumShots(@NotNull ShotRecords records, @NotNull List<@NotNull Unit> units) {
        int shots = 0;

        for (Unit unit : units) {
            shots += records.getShotCount(unit);
        }

        return shots;
    }

    private int sumHitPoints(@NotNull CombatSystem combat, @NotNull List<@NotNull Unit> units) {
        int hitPoints = 0;

        for (Unit unit : units) {
            hitPoints += unit.isInGame() ? this.toWhole(combat.getHitPoints(unit)) : 0;
        }

        return hitPoints;
    }

    private int sumMaximumHitPoints(@NotNull CombatSystem combat, @NotNull List<@NotNull Unit> units) {
        int hitPoints = 0;

        for (Unit unit : units) {
            hitPoints += this.toWhole(combat.getMaximumHitPoints(unit));
        }

        return hitPoints;
    }

    private int toWhole(int fixedPoint) {
        return fixedPoint / FixedPointUtils.ONE;
    }
}
