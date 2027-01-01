package org.fogofwarlabs.sc4j.smogfront.computer.ability;

import org.fogofwarlabs.sc4j.engine.ability.EnergySystem;
import org.fogofwarlabs.sc4j.engine.content.definition.OrderProperties;
import org.fogofwarlabs.sc4j.engine.content.property.ConstantProperty;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.value.OrderTargetKind;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.order.OrderTarget;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.ability.*;
import org.fogofwarlabs.sc4j.smogfront.caligo.CaligoProperties;
import org.fogofwarlabs.sc4j.smogfront.caligo.CloudEffect;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerDeed;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerPart;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerWorld;
import org.fogofwarlabs.sc4j.smogfront.computer.UnitMarks;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.EnemyMemory;
import org.fogofwarlabs.sc4j.smogfront.device.DeviceSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WreckSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Lets the army units of a computer player use their abilities, at a level that plays with skill. Each decision every army unit without a
 * job tries its abilities in their listed order and uses the first one that has a target, by its effect, and keeps the caster mark until
 * its ability order is over:
 * <ul>
 *     <li>a pulse, and a cloud that harms, on the spot where at least {@value #CLUMP_MINIMUM} enemy units the ability hits stand together
 *     ({@value #FOCUSED_CLUMP_MINIMUM} at a level that focuses its fire) and more of them than of the player's own units;</li>
 *     <li>a cloud that harms no one on the caster's own spot while an armed enemy unit is near;</li>
 *     <li>a control on the visible enemy unit worth most, from {@value #CONTROL_VALUE};</li>
 *     <li>a heal on the player's own unit with the lowest hit points below {@value #HEAL_PERCENT} percent;</li>
 *     <li>a haste on the player's own unit nearest to the caster while an armed enemy unit is near;</li>
 *     <li>a rebuild, while no armed enemy unit is near, on the visible wreck worth most within {@value #WRECK_REACH} world units that has
 *     no enemy army near it;</li>
 *     <li>a device seizure on the nearest free device without enemy army near it;</li>
 *     <li>a device stop on the nearest device an enemy holds.</li>
 * </ul>
 * A unit that has a control ability keeps the energy for it while the enemy has units it can control. Abilities with other effects are not
 * used.
 */
public final class AbilityPart implements ComputerPart {
    private static final int CLUMP_MINIMUM = 3;
    /**
     * The smallest clump an ability is used on at a level that focuses its fire.
     */
    private static final int FOCUSED_CLUMP_MINIMUM = 2;

    private static final int CONTROL_VALUE = 150;
    private static final int HEAL_PERCENT = 60;

    /**
     * The distance beyond its cast range within which a caster looks for targets.
     */
    private static final int SEARCH_SLACK = 96;
    /**
     * The distance within which an enemy unit counts as near the caster.
     */
    private static final int FIGHT_REACH = 320;
    private static final int DANGER_REACH = 320;
    /**
     * The distance within which a caster looks for a device to seize.
     */
    private static final int DEVICE_REACH = 640;
    /**
     * The distance within which a caster looks for a wreck to rebuild.
     */
    private static final int WRECK_REACH = 640;

    /**
     * Returns the value of a property of an ability.
     */
    private static int getValue(@NotNull ComputerWorld world, @NotNull ConstantProperty<Integer> property, @NotNull OrderType ability) {
        return world.getGame().getContent().getTable(OrderType.KIND).get(property, ability);
    }


    /**
     * Creates an {@link AbilityPart} instance.
     */
    public AbilityPart() {
    }

    /**
     * Decides and gives the commands of the part's job.
     * <p>
     * Frees the units whose ability order is over first.
     *
     * @param world the world of the part's player, refreshed for this decision
     */
    @Override
    public void update(@NotNull ComputerWorld world) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        OrderSystem orders = world.getGame().getSystem(OrderSystem.KEY);

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit unit = world.getSoldiers().get(index);
            UnitType type = unit.findType();
            OrderType current = orders.findOrderType(unit);
            boolean casting = current != null && SmogfrontAbilitySystem.isAbility(world.getGame(), current);

            if (world.getMarks().get(unit) == UnitMarks.CASTER && !casting) {
                world.getMarks().set(unit, UnitMarks.NONE);
            }

            if (type == null || world.getMarks().get(unit) != UnitMarks.NONE || !world.getLevel().isSkilled()) {
                continue;
            }

            List<OrderType> owned = SmogfrontAbilitySystem.getAbilities(world.getGame(), type);

            if (!owned.isEmpty() && this.useAny(world, unit, owned)) {
                world.getMarks().set(unit, UnitMarks.CASTER);
                world.getTally().count(ComputerDeed.CAST);
            }
        }
    }

    private boolean useAny(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull List<@NotNull OrderType> owned) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        int energy = MinuteEnergySystem.getPoints(world.getGame().getSystem(EnergySystem.KEY), unit);
        int saved = this.findSavedEnergy(world, unit, owned);

        for (int index = 0; index < owned.size(); index++) {
            OrderType ability = owned.get(index);
            String effect = world.getGame().getContent().getTable(OrderType.KIND).get(AbilityProperties.EFFECT, ability);
            boolean spare = effect.equals(ControlEffect.NAME) || energy - getValue(world, OrderProperties.ENERGY_COST, ability) >= saved;

            if (spare && abilities.checkReady(unit, ability).isAllowed() && this.use(world, unit, ability, effect)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Returns the energy a unit keeps for its control ability: its cost while the enemy shows a unit the ability can control, else
     * {@code 0}.
     */
    private int findSavedEnergy(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull List<@NotNull OrderType> owned) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        EnemyMemory memory = world.getMemory();

        for (int index = 0; index < owned.size(); index++) {
            OrderType ability = owned.get(index);

            if (!world.getGame().getContent().getTable(OrderType.KIND).get(AbilityProperties.EFFECT, ability).equals(ControlEffect.NAME)) {
                continue;
            }

            for (int entry = 0; entry < memory.getVisibleCount(); entry++) {
                Unit enemy = memory.getVisibleUnit(entry);

                if (enemy != null && abilities.isSelected(unit, ability, enemy)) {
                    return getValue(world, OrderProperties.ENERGY_COST, ability);
                }
            }
        }

        return 0;
    }

    private boolean use(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability, @NotNull String effect) {
        if (effect.equals(PulseEffect.NAME)) {
            int radius = world.getGame().getContent().getTable(OrderType.KIND).get(AbilityProperties.RADIUS, ability);

            return this.useOnClump(world, unit, ability, radius);
        }

        if (effect.equals(CloudEffect.NAME)) {
            return this.useCloud(world, unit, ability);
        }

        if (effect.equals(ControlEffect.NAME)) {
            return this.useOnUnit(world, unit, ability, this.findControlled(world, unit, ability));
        }

        if (effect.equals(HealEffect.NAME)) {
            return this.useOnUnit(world, unit, ability, this.findHealed(world, unit, ability));
        }

        if (effect.equals(HasteEffect.NAME)) {
            return this.isFighting(world, unit) && this.useOnUnit(world, unit, ability, this.findHastened(world, unit, ability));
        }

        if (effect.equals(RebuildEffect.NAME)) {
            return !this.isFighting(world, unit) && this.useOnUnit(world, unit, ability, this.findRebuilt(world, unit, ability));
        }

        if (effect.equals(SeizeDeviceEffect.NAME) || effect.equals(StopDeviceEffect.NAME)) {
            return this.useOnUnit(world, unit, ability, this.findDevice(world, unit, ability, effect.equals(SeizeDeviceEffect.NAME)));
        }

        return false;
    }

    private boolean useCloud(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability) {
        UnitType cloud = world.getGame().getContentDefinition().getDefinition(ability).get(CaligoProperties.CLOUD);

        if (cloud == null) {
            return false;
        }

        UnitCatalog catalog = world.getCatalog();

        if (catalog.getTable().get(CaligoProperties.GAS_DAMAGE, cloud) > 0) {
            return this.useOnClump(world, unit, ability, catalog.getTable().get(CaligoProperties.GAS_RADIUS, cloud));
        }

        return this.isFighting(world, unit) && this.useOnPoint(world, unit, ability, unit.getPositionX(), unit.getPositionY());
    }

    /**
     * Uses an ability on the spot of the enemy unit that has the most enemy units the ability hits within a radius around it, if they are
     * at least {@value #CLUMP_MINIMUM}, or {@value #FOCUSED_CLUMP_MINIMUM} at a level that focuses its fire, and more than the player's own
     * units there.
     */
    private boolean useOnClump(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability, int radius) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        EnemyMemory memory = world.getMemory();
        int reach = getValue(world, OrderProperties.CAST_RANGE, ability) + SEARCH_SLACK;
        Unit best = null;
        int bestCount = (world.getLevel().isFocusing() ? FOCUSED_CLUMP_MINIMUM : CLUMP_MINIMUM) - 1;

        for (int entry = 0; entry < memory.getVisibleCount(); entry++) {
            Unit enemy = memory.getVisibleUnit(entry);

            if (enemy == null || !this.isWithin(unit, enemy.getPositionX(), enemy.getPositionY(), reach) ||
                !abilities.isSelected(unit, ability, enemy)) {
                continue;
            }

            int count = this.countHit(world, unit, ability, enemy, radius);

            if (count > bestCount && count > this.countOwn(world, enemy.getPositionX(), enemy.getPositionY(), radius)) {
                best      = enemy;
                bestCount = count;
            }
        }

        return best != null && this.useOnPoint(world, unit, ability, best.getPositionX(), best.getPositionY());
    }

    private int countHit(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability, @NotNull Unit center, int radius) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        EnemyMemory memory = world.getMemory();
        int count = 0;

        for (int entry = 0; entry < memory.getVisibleCount(); entry++) {
            Unit enemy = memory.getVisibleUnit(entry);
            UnitType type = enemy != null ? enemy.findType() : null;

            if (type != null && !world.getCatalog().isStructure(type) && this.isWithin(center, enemy.getPositionX(), enemy.getPositionY(), radius) &&
                abilities.isSelected(unit, ability, enemy)) {
                count++;
            }
        }

        return count;
    }

    private int countOwn(@NotNull ComputerWorld world, int x, int y, int radius) {
        int count = 0;

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit soldier = world.getSoldiers().get(index);
            long distance = IntegerMathUtils.getSquaredDistance(soldier.getPositionX(), soldier.getPositionY(), x, y);

            count += distance <= (long) radius * radius ? 1 : 0;
        }

        return count;
    }

    private @Nullable Unit findControlled(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        EnemyMemory memory = world.getMemory();
        int reach = getValue(world, OrderProperties.CAST_RANGE, ability) + SEARCH_SLACK;
        Unit best = null;
        int bestValue = CONTROL_VALUE - 1;

        for (int entry = 0; entry < memory.getVisibleCount(); entry++) {
            Unit enemy = memory.getVisibleUnit(entry);
            UnitType type = enemy != null ? enemy.findType() : null;

            if (type == null || !this.isWithin(unit, enemy.getPositionX(), enemy.getPositionY(), reach) ||
                world.getCatalog().getValue(type) <= bestValue || !abilities.isSelected(unit, ability, enemy)) {
                continue;
            }

            best      = enemy;
            bestValue = world.getCatalog().getValue(type);
        }

        return best;
    }

    private @Nullable Unit findRebuilt(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        WreckSystem wrecks = world.getGame().getSystem(WreckSystem.KEY);
        VisibilitySystem visibility = world.getGame().getSystem(VisibilitySystem.KEY);
        EntityPool<Unit> pool = world.getPool();
        Unit best = null;
        int bestValue = 0;

        for (Unit wreck = pool.findFirstUsed(); wreck != null; wreck = pool.findNextUsed(wreck)) {
            UnitType source = wreck.isInGame() && wrecks.isWreck(wreck) ? wrecks.findSourceType(wreck) : null;

            if (source == null || !this.isWithin(unit, wreck.getPositionX(), wreck.getPositionY(), WRECK_REACH) ||
                !visibility.isVisible(world.getPlayer(), wreck.getPositionX(), wreck.getPositionY()) ||
                !abilities.isSelected(unit, ability, wreck) || world.getCatalog().getValue(source) <= bestValue ||
                world.getMemory().sumVisibleStrength(wreck.getPositionX(), wreck.getPositionY(), DANGER_REACH) > 0) {
                continue;
            }

            best      = wreck;
            bestValue = world.getCatalog().getValue(source);
        }

        return best;
    }

    private @Nullable Unit findHealed(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        int reach = getValue(world, OrderProperties.CAST_RANGE, ability) + SEARCH_SLACK;
        Unit best = null;
        int bestPercent = HEAL_PERCENT;

        for (int index = 0; index < world.getUnits().size(); index++) {
            Unit own = world.getUnits().get(index);
            int percent = world.getHitPointPercent(own);

            if (own == unit || !own.isComplete() || percent >= bestPercent || !this.isWithin(unit, own.getPositionX(), own.getPositionY(), reach) ||
                !abilities.isSelected(unit, ability, own)) {
                continue;
            }

            best        = own;
            bestPercent = percent;
        }

        return best;
    }

    private @Nullable Unit findHastened(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        Unit nearest = null;
        int reach = getValue(world, OrderProperties.CAST_RANGE, ability);
        long nearestDistance = (long) reach * reach;

        for (int index = 0; index < world.getSoldiers().size(); index++) {
            Unit own = world.getSoldiers().get(index);
            long distance = IntegerMathUtils.getSquaredDistance(own.getPositionX(), own.getPositionY(), unit.getPositionX(), unit.getPositionY());

            if (distance <= nearestDistance && abilities.isSelected(unit, ability, own)) {
                nearest         = own;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    /**
     * Finds the device nearest to a caster that it seizes or stops: for a seizure a device without holder and without enemy army near it,
     * for a stop a device an enemy holds.
     */
    private @Nullable Unit findDevice(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability, boolean seizing) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        DeviceSystem devices = world.getGame().getSystem(DeviceSystem.KEY);
        List<Unit> captures = world.getMap().getCaptureDevices();
        int reach = seizing ? DEVICE_REACH : getValue(world, OrderProperties.CAST_RANGE, ability) + SEARCH_SLACK;
        Unit nearest = null;
        long nearestDistance = (long) reach * reach;

        for (int index = 0; index < captures.size(); index++) {
            Unit device = captures.get(index);
            Unit holder = device.isInGame() ? devices.findHolder(device) : null;
            long distance = IntegerMathUtils.getSquaredDistance(device.getPositionX(), device.getPositionY(),
                                                                unit.getPositionX(), unit.getPositionY());
            boolean wanted = seizing
                             ? holder == null && world.getMemory().sumVisibleStrength(device.getPositionX(), device.getPositionY(), DANGER_REACH) == 0
                             : holder != null && holder.findOwner() != world.getPlayer() && !devices.isStopped(device);

            if (!device.isInGame() || !wanted || distance > nearestDistance ||
                !abilities.check(unit, ability, OrderTarget.ofUnit(device)).isAllowed()) {
                continue;
            }

            nearest         = device;
            nearestDistance = distance;
        }

        return nearest;
    }

    private boolean isFighting(@NotNull ComputerWorld world, @NotNull Unit unit) {
        Unit enemy = world.getMemory().findNearestVisible(unit.getPositionX(), unit.getPositionY(), true);

        return enemy != null && this.isWithin(unit, enemy.getPositionX(), enemy.getPositionY(), FIGHT_REACH);
    }

    private boolean isWithin(@NotNull Unit unit, int x, int y, int reach) {
        return IntegerMathUtils.getSquaredDistance(unit.getPositionX(), unit.getPositionY(), x, y) <= (long) reach * reach;
    }

    private boolean useOnUnit(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability, @Nullable Unit target) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());

        if (target == null || !abilities.check(unit, ability, OrderTarget.ofUnit(target)).isAllowed()) {
            return false;
        }

        return world.orderUnit(unit, ability, target);
    }

    private boolean useOnPoint(@NotNull ComputerWorld world, @NotNull Unit unit, @NotNull OrderType ability, int x, int y) {
        SmogfrontAbilitySystem abilities = SmogfrontAbilitySystem.of(world.getGame());
        OrderTargetKind kind = world.getGame().getContent().getTable(OrderType.KIND).get(OrderProperties.TARGET_KIND, ability);

        if (kind != OrderTargetKind.POINT || !abilities.check(unit, ability, OrderTarget.ofPoint(x, y)).isAllowed()) {
            return false;
        }

        return world.order(unit, ability, x, y);
    }
}
