package org.fogofwarlabs.sc4j.smogfront.scenario;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.math.FixedPointUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.smogfront.combat.SmogfrontCombatSystem;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * The situations of the scenario task that show the target a unit on an attack move takes when an enemy that can fire back is out of its
 * weapon range ({@link SmogfrontCombatSystem#findThreat}): Wardens beside an enemy Smelter in weapon range and an enemy Picket at the edge of
 * their acquisition range, out of the range of both weapons ({@code target-reach}).
 */
final class TargetScenarios {
    /**
     * The names of the situations, in the order they run.
     */
    static final @NotNull List<@NotNull String> NAMES = List.of("target-reach");

    private static final int WARDENS_X = 1000;
    private static final int WARDENS_Y = 1130;
    private static final int WARDEN_COUNT = 4;
    private static final int WARDEN_ROW = 2;
    private static final int UNIT_GAP = 40;

    private static final int SMELTER_X = 1160;
    private static final int SMELTER_Y = 1150;
    private static final int PICKET_X = 1020;
    private static final int PICKET_Y = 1430;

    private static final int ADVANCE_X = 1060;
    private static final int ADVANCE_Y = 1150;

    private static final int STEP_TICKS = 25;
    private static final int STEPS = 16;

    private final @NotNull SmogfrontContent content;

    /**
     * Creates a {@link TargetScenarios} instance.
     *
     * @param content the game's content
     */
    TargetScenarios(@NotNull SmogfrontContent content) {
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
            case "target-reach" -> this.runReach(field, lines);
            default -> throw Exceptions.newIllegalArgumentException("No situation has the name {0}.", name);
        }
    }

    /**
     * Sends four Wardens on an attack move beside an enemy Smelter in their weapon range and an enemy Picket in their acquisition range but
     * out of the range of both weapons, and reports every {@value #STEP_TICKS} ticks the target of each Warden, how many Wardens have the
     * Picket in weapon range and the hit points of the Smelter, the Picket and the Wardens.
     */
    private void runReach(@NotNull ScenarioField field, @NotNull List<@NotNull String> lines) {
        OrderSystem orders = field.getGame().getSystem(OrderSystem.KEY);
        SmogfrontCombatSystem combat = SmogfrontCombatSystem.of(field.getGame());

        List<Unit> wardens = field.spawnBlock(field.getSeren(), "warden", WARDEN_COUNT, WARDEN_ROW, WARDENS_X, WARDENS_Y, UNIT_GAP);
        Unit smelter = field.spawn(field.getFaber(), "smelter", SMELTER_X, SMELTER_Y);
        Unit picket = field.spawn(field.getFaber(), "picket", PICKET_X, PICKET_Y);

        field.orderAll(wardens, this.content.getOrders().getType(StandardOrder.ATTACK_MOVE), OrderTarget.ofPoint(ADVANCE_X, ADVANCE_Y));

        for (int step = 1; step <= STEPS; step++) {
            field.run(STEP_TICKS);

            StringBuilder line = new StringBuilder("tick " + field.getTick() + ": warden targets");
            int inRange = 0;
            int hitPoints = 0;

            for (Unit warden : wardens) {
                Unit target = warden.isInGame() ? orders.findOrderTargetUnit(warden) : null;
                UnitType type = target != null ? target.findType() : null;

                line.append(' ').append(warden.isInGame() ? type != null ? type.getId().getName() : "none" : "dead");
                inRange += warden.isInGame() && picket.isInGame() && combat.isInRange(warden, picket) ? 1 : 0;
                hitPoints += warden.isInGame() ? combat.getHitPoints(warden) / FixedPointUtils.ONE : 0;
            }

            line.append(", picket in range of ").append(inRange).append(", smelter hit points ")
                .append(smelter.isInGame() ? combat.getHitPoints(smelter) / FixedPointUtils.ONE : 0).append(", picket hit points ")
                .append(picket.isInGame() ? combat.getHitPoints(picket) / FixedPointUtils.ONE : 0).append(", warden hit points ")
                .append(hitPoints);
            lines.add(line.toString());
        }
    }
}
