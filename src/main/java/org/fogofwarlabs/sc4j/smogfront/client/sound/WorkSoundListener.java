package org.fogofwarlabs.sc4j.smogfront.client.sound;

import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.ResourceView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitFacets;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.content.economy.TypeAmounts;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.simulation.TickEffects;
import org.fogofwarlabs.sc4j.engine.simulation.TickListener;
import org.fogofwarlabs.sc4j.smogfront.content.DeviceProperties;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.work.RepairSystem;
import org.fogofwarlabs.sc4j.smogfront.work.WorkerSystem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Plays the sounds of the work that goes on in a game, from its state after each tick:
 * <ul>
 *     <li>a worker that stands at its resource without a load: {@link WorldSounds#GATHER} every {@value SoundMix#GATHER_TICKS} ticks, at a
 *     wreck ({@link WorkerSystem#isSalvaging}) {@link WorldSounds#SALVAGE};</li>
 *     <li>a unit that repairs ({@link RepairSystem#isRepairing}): {@link WorldSounds#REPAIR} every {@value SoundMix#GATHER_TICKS} ticks.</li>
 * </ul>
 * A unit is silent in the tick it appears in. Each of these sounds is an effect of its tick, so a tick that runs again plays nothing twice.
 * <p>
 * The places of the last tick feed the loops ({@link #feedLoops}): a unit under construction feeds the construction loop of its faction, a
 * unit of the Faber that runs the order {@value GameSoundListener#DEPLOY_ORDER} the Faber construction loop, and a complete building that
 * stands on a device ({@link DeviceProperties#SITE}) and earns from it ({@link DeviceProperties#INCOME}) {@link WorldSounds#EXTRACTOR_LOOP}.
 */
public final class WorkSoundListener implements TickListener {
    /**
     * Holds one place that feeds a loop.
     */
    private static final class Site {
        private final @NotNull String loop;

        private final int x;
        private final int y;

        private Site(@NotNull String loop, int x, int y) {
            this.loop = loop;

            this.x = x;
            this.y = y;
        }
    }

    /**
     * Checks whether the sound of a work is due for a unit: at the tick the work starts and every {@value SoundMix#GATHER_TICKS} ticks while it
     * goes on. The method keeps the tick each working unit started the work at in {@code starts}.
     */
    private static boolean isDue(@NotNull Map<@NotNull Unit, @NotNull Integer> starts, @NotNull Unit unit, boolean working, int tick) {
        if (!working) {
            starts.remove(unit);

            return false;
        }

        Integer start = starts.putIfAbsent(unit, tick);

        return start == null || (tick - start) % SoundMix.GATHER_TICKS == 0;
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull GameView view;

    private final @NotNull TickEffects effects;
    private final @NotNull WorldSounds world;

    private final @Nullable WorkerSystem workers;
    private final @Nullable RepairSystem repairs;

    private final @NotNull Set<@NotNull Unit> units;
    private final @NotNull Map<@NotNull Unit, @NotNull Integer> gatherStarts;
    private final @NotNull Map<@NotNull Unit, @NotNull Integer> repairStarts;
    private final @NotNull List<@NotNull Site> sites;

    /**
     * Creates a {@link WorkSoundListener} instance.
     *
     * @param content the game's content
     * @param game    the game
     * @param view    the view of the game
     * @param effects the tick effect journal of the game's simulation
     * @param world   plays the sounds of the world
     */
    public WorkSoundListener(@NotNull SmogfrontContent content, @NotNull Game game, @NotNull GameView view, @NotNull TickEffects effects,
                             @NotNull WorldSounds world) {
        this.content = content;
        this.view    = view;

        this.effects = effects;
        this.world   = world;

        this.workers = game.findSystem(WorkerSystem.KEY);
        this.repairs = game.findSystem(RepairSystem.KEY);

        this.units        = Collections.newSetFromMap(new IdentityHashMap<>());
        this.gatherStarts = new IdentityHashMap<>();
        this.repairStarts = new IdentityHashMap<>();
        this.sites        = new ArrayList<>();
    }


    /**
     * Called after a tick ran, for the first time or again after a restore.
     * <p>
     * Submits the sounds of the work that are due and keeps the places that feed a loop.
     *
     * @param game the game in its state after the tick
     * @param tick the tick, {@code 0} for the first
     */
    @Override
    public void onTick(@NotNull Game game, int tick) {
        this.sites.clear();
        this.units.removeIf(unit -> !unit.isInGame());

        for (Unit unit : this.view.getUnits()) {
            UnitView unitView = this.view.getUnitView(unit);
            UnitType type = unitView.findType();

            if (type == null) {
                continue;
            }

            boolean known = !this.units.add(unit);

            if (isDue(this.gatherStarts, unit, this.isGathering(unitView), tick) && known) {
                boolean salvaging = this.workers != null && unit.isInGame() && this.workers.isSalvaging(unit);

                this.submit(tick, unitView, salvaging ? WorldSounds.SALVAGE : WorldSounds.GATHER);
            }

            if (isDue(this.repairStarts, unit, this.repairs != null && unit.isInGame() && this.repairs.isRepairing(unit), tick) && known) {
                this.submit(tick, unitView, WorldSounds.REPAIR);
            }

            this.addSite(unitView, type);
        }
    }

    /**
     * Called after the game is restored to its state before a tick, which runs next. The systems have rebuilt their local state.
     * <p>
     * Forgets the units and the work that went on.
     *
     * @param game the game in its restored state
     * @param tick the tick that runs next
     */
    @Override
    public void onRestore(@NotNull Game game, int tick) {
        this.units.clear();
        this.gatherStarts.clear();
        this.repairStarts.clear();
        this.sites.clear();
    }

    /**
     * Feeds the loops from the places of the last tick ({@link WorldSounds#feedLoop}); called once per frame.
     */
    public void feedLoops() {
        for (Site site : this.sites) {
            this.world.feedLoop(site.loop, site.x, site.y);
        }
    }

    private boolean isGathering(@NotNull UnitView unit) {
        ResourceView resources = unit.find(UnitFacets.RESOURCES);

        return unit.findOrderType() == this.content.getOrders().getType(StandardOrder.GATHER) && !unit.isMoving() &&
               (resources == null || resources.getCarriedAmount() == 0);
    }

    private void submit(int tick, @NotNull UnitView unit, @NotNull String name) {
        int x = unit.getX();
        int y = unit.getY();

        this.effects.submit(tick, unit.getUnit(), name,
                            () -> this.world.request(name, WorldSoundKind.WORK, x, y, WorldSounds.getSeed(tick, x, y), false));
    }

    /**
     * Keeps the place of a unit that feeds a loop: a unit under construction, a unit of the Faber that unfolds, or a complete building that
     * earns from the device it stands on.
     */
    private void addSite(@NotNull UnitView unit, @NotNull UnitType type) {
        Player owner = unit.findOwner();
        OrderType order = unit.findOrderType();
        boolean faber = owner != null && this.view.getPlayerView(owner).findFaction() == this.content.getFaber();
        String loop = null;

        if (unit.find(UnitFacets.CONSTRUCTION) != null) {
            loop = faber ? WorldSounds.FABER_CONSTRUCTION_LOOP : WorldSounds.SEREN_CONSTRUCTION_LOOP;
        } else if (faber && order != null && order.getId().getName().equals(GameSoundListener.DEPLOY_ORDER)) {
            loop = WorldSounds.FABER_CONSTRUCTION_LOOP;
        } else if (this.isEarningSite(type)) {
            loop = WorldSounds.EXTRACTOR_LOOP;
        }

        if (loop != null) {
            this.sites.add(new Site(loop, unit.getX(), unit.getY()));
        }
    }

    private boolean isEarningSite(@NotNull UnitType type) {
        TypeAmounts<ResourceKind> income = this.content.findValue(type, DeviceProperties.INCOME);

        return income != null && income.getCount() > 0 && this.content.findValue(type, DeviceProperties.SITE) != null;
    }
}
