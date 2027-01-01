package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.PlacementGhost;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.OrderSystem;
import org.fogofwarlabs.sc4j.engine.production.ConstructionSystem;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the building sites the person gave workers while the placement of a building stayed open ({@link QueuedConstructAction}) and draws
 * the ghost of the building of each site, half transparent, until the worker places it.
 * <p>
 * A site leaves the list when its worker leaves the game, when the worker places its building, or once the worker's orders no longer hold
 * it: a worker whose current order is the build order on a later site has left the earlier ones behind, and {@value #SETTLE_TICKS} ticks
 * after a site was given the list keeps no more sites of its worker than the worker has build orders, current and queued, the latest ones.
 */
public final class SiteQueue implements WorldLayer {
    /**
     * The ticks after which a given site must have reached the orders of its worker.
     */
    public static final int SETTLE_TICKS = 40;

    private static final int GHOST_COLOR = 0xFFFFFF90;

    /**
     * Holds one site: the worker, the building type, the center of the building and the tick it was given in.
     */
    private static final class Site {
        private final @NotNull Unit worker;
        private final @NotNull UnitType type;

        private final int x;
        private final int y;
        private final int tick;

        private Site(@NotNull Unit worker, @NotNull UnitType type, int x, int y, int tick) {
            this.worker = worker;
            this.type   = type;

            this.x    = x;
            this.y    = y;
            this.tick = tick;
        }
    }


    private final @NotNull GameView view;
    private final @NotNull PlacementGhost ghost;

    private final @NotNull OrderSystem orders;
    private final @NotNull ConstructionSystem construction;
    private final @NotNull OrderType buildOrder;

    private final @NotNull List<@NotNull Site> sites;

    /**
     * Creates a {@link SiteQueue} instance.
     *
     * @param game       the game of the workers
     * @param view       the read-only view of the game
     * @param ghost      the ghost of a building
     * @param buildOrder the order of a worker that builds
     */
    public SiteQueue(@NotNull Game game, @NotNull GameView view, @NotNull PlacementGhost ghost, @NotNull OrderType buildOrder) {
        this.view  = view;
        this.ghost = ghost;

        this.orders       = game.getSystem(OrderSystem.KEY);
        this.construction = game.getSystem(ConstructionSystem.KEY);
        this.buildOrder   = buildOrder;

        this.sites = new ArrayList<>();
    }

    /**
     * Adds a site the person gave a worker.
     *
     * @param worker the worker
     * @param type   the building type
     * @param x      the x coordinate of the center of the building
     * @param y      the y coordinate of the center of the building
     */
    public void add(@NotNull Unit worker, @NotNull UnitType type, int x, int y) {
        this.sites.add(new Site(worker, type, x, y, this.view.getGameTime()));
    }

    /**
     * Checks whether the list holds a site of a worker.
     *
     * @param worker the worker
     * @return {@code true} if a site of the worker waits for its building, {@code false} otherwise
     */
    public boolean hasSites(@NotNull Unit worker) {
        this.trim();

        for (Site site : this.sites) {
            if (site.worker == worker) {
                return true;
            }
        }

        return false;
    }


    /**
     * Draws the layer for a frame.
     * <p>
     * Drops the sites the workers' orders no longer hold, then draws the ghost of each other site.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        this.trim();

        for (Site site : this.sites) {
            this.ghost.drawGhost(viewport, site.type, site.x, site.y, GHOST_COLOR);
        }
    }

    /**
     * Drops the sites whose worker left the game, placed the building or no longer holds them in its orders.
     */
    private void trim() {
        int tick = this.view.getGameTime();

        this.sites.removeIf(site -> !site.worker.isInGame());

        for (int index = 0; index < this.sites.size(); index++) {
            Unit worker = this.sites.get(index).worker;

            if (this.findIndex(worker, 0) == index) {
                this.trim(worker, tick);
            }
        }
    }

    /**
     * Drops the sites of one worker that its orders no longer hold.
     */
    private void trim(@NotNull Unit worker, int tick) {
        boolean building = this.orders.findOrderType(worker) == this.buildOrder;
        boolean placed = building && this.construction.findConstructedBuilding(worker) != null;
        int current = building ? this.findCurrent(worker) : -1;

        if (current >= 0) {
            for (int index = this.findIndex(worker, 0); index >= 0 && index < current; index = this.findIndex(worker, 0)) {
                this.sites.remove(index);
                current--;
            }

            if (placed) {
                this.sites.remove(current);
            }
        }

        int held = (building && !placed ? 1 : 0) + this.orders.getQueuedOrderCount(worker);
        int count = this.count(worker);

        for (int index = this.findIndex(worker, 0); index >= 0 && count > held; index = this.findIndex(worker, index)) {
            if (this.sites.get(index).tick + SETTLE_TICKS > tick) {
                break;
            }

            this.sites.remove(index);
            count--;
        }
    }

    /**
     * Finds the site of a worker that is the target of its current build order.
     *
     * @return the index of the site in the list, or {@code -1} if none is
     */
    private int findCurrent(@NotNull Unit worker) {
        int x = this.orders.getOrderTargetX(worker);
        int y = this.orders.getOrderTargetY(worker);

        for (int index = 0; index < this.sites.size(); index++) {
            Site site = this.sites.get(index);

            if (site.worker == worker && site.x == x && site.y == y) {
                return index;
            }
        }

        return -1;
    }

    /**
     * Finds the first site of a worker at or after a place in the list.
     *
     * @return the index of the site, or {@code -1} if there is none
     */
    private int findIndex(@NotNull Unit worker, int from) {
        for (int index = from; index < this.sites.size(); index++) {
            if (this.sites.get(index).worker == worker) {
                return index;
            }
        }

        return -1;
    }

    private int count(@NotNull Unit worker) {
        int count = 0;

        for (Site site : this.sites) {
            if (site.worker == worker) {
                count++;
            }
        }

        return count;
    }
}
