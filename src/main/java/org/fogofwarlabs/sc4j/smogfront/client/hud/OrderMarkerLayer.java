package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.client.camera.ViewTransform;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.client.view.UnitView;
import org.fogofwarlabs.sc4j.engine.client.world.layer.FrameTime;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldLayer;
import org.fogofwarlabs.sc4j.engine.client.world.layer.WorldStyles;
import org.fogofwarlabs.sc4j.engine.command.CommandSink;
import org.fogofwarlabs.sc4j.engine.command.CommandType;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.TypeRegistry;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.EntityRef;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.order.IssueOrderCommand;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ConstructBuildingCommand;
import org.fogofwarlabs.sc4j.engine.production.SetRallyPointCommand;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Marks over the world where the person at this machine sends units: a ring on the ground that shrinks and fades at the point of an order,
 * a site or a rally point, and the mark of a unit an order points at, which flashes {@value #FLASHES} times.
 * <p>
 * The layer takes the commands on their way to the game ({@link #wrap}): an order with a target point ({@link IssueOrderCommand}), a building
 * site ({@link ConstructBuildingCommand}) and a rally point ({@link SetRallyPointCommand}); a refused action sends no command and shows no
 * mark. A move or a patrol marks in green, an attack or an attack move in red, a rally point in the theme's rally colour
 * ({@link WorldStyles#RALLY_COLOR}) and any other order, such as gathering, repairing or building, in yellow. The commands of one press,
 * one per unit, show one mark. The marks run on the client's time and change nothing in the game.
 */
public final class OrderMarkerLayer implements WorldLayer {
    /**
     * The number of times the mark of a unit an order points at flashes.
     */
    public static final int FLASHES = 3;
    /**
     * The colour of a move or a patrol.
     */
    public static final int MOVE_COLOR = 0x5CE05AFF;
    /**
     * The colour of an attack or an attack move.
     */
    public static final int ATTACK_COLOR = 0xF0503CFF;
    /**
     * The colour of any other order.
     */
    public static final int WORK_COLOR = 0xF0C840FF;

    private static final long RING_MILLISECONDS = 520;
    private static final long FLASH_MILLISECONDS = 110;
    private static final float START_RADIUS = 22;
    private static final float END_RADIUS = 5;
    private static final float INNER_SHARE = 0.55f;
    private static final float INNER_DELAY = 0.25f;
    private static final float FLATNESS = 0.5f;
    private static final float THICKNESS = 2;
    private static final float FLASH_GROWTH = 2;
    private static final float FADE_START = 0.6f;

    private static final int ALPHA_MASK = 0xFF;

    /**
     * A mark that shows.
     */
    private static final class Mark {
        private final float x;
        private final float y;
        private final @Nullable Unit unit;
        private final int color;

        private long age;

        private Mark(float x, float y, @Nullable Unit unit, int color) {
            this.x     = x;
            this.y     = y;
            this.unit  = unit;
            this.color = color;

            this.age = 0;
        }

        private boolean isLike(float otherX, float otherY, @Nullable Unit otherUnit, int otherColor) {
            boolean samePlace = this.unit != null ? this.unit == otherUnit : otherUnit == null && this.x == otherX && this.y == otherY;

            return this.age == 0 && this.color == otherColor && samePlace;
        }
    }

    /**
     * Hands the commands to a sink and notes each one's mark.
     */
    private final class MarkingSink implements CommandSink {
        private final @NotNull CommandSink sink;

        private MarkingSink(@NotNull CommandSink sink) {
            this.sink = sink;
        }

        /**
         * Submits one command of a player.
         * <p>
         * Notes the mark of the command after the sink took it.
         *
         * @param <C>     the command class
         * @param player  the issuing player
         * @param type    the command type
         * @param command the command
         */
        @Override
        public <C> void submit(@NotNull Player player, @NotNull CommandType<C> type, @NotNull C command) {
            this.sink.submit(player, type, command);
            OrderMarkerLayer.this.note(command);
        }
    }


    private final @NotNull Canvas canvas;
    private final @NotNull GameView view;
    private final @NotNull Game game;
    private final @NotNull StandardOrders orders;
    private final @NotNull TypeTable<UnitType> unitTypes;

    private final @NotNull List<@NotNull Mark> marks;

    private int rallyColor;

    /**
     * Creates an {@link OrderMarkerLayer} instance without marks.
     *
     * @param canvas    the canvas the layer draws on
     * @param view      the read-only view of the game
     * @param game      the game, whose units and order types the commands name
     * @param orders    the engine orders of the game
     * @param unitTypes the unit types of the game, which tell the marks of the units
     */
    public OrderMarkerLayer(@NotNull Canvas canvas, @NotNull GameView view, @NotNull Game game, @NotNull StandardOrders orders,
                            @NotNull TypeTable<UnitType> unitTypes) {
        this.canvas    = canvas;
        this.view      = view;
        this.game      = game;
        this.orders    = orders;
        this.unitTypes = unitTypes;

        this.marks = new ArrayList<>();

        this.rallyColor = Theme.EMPTY.getColor(WorldStyles.RALLY_COLOR) | ALPHA_MASK;
    }

    /**
     * Sets the theme the layer takes its colours from: the rally colour.
     *
     * @param theme the theme
     */
    @Override
    public void setTheme(@NotNull Theme theme) {
        this.rallyColor = theme.getColor(WorldStyles.RALLY_COLOR) | ALPHA_MASK;
    }


    /**
     * Wraps a command sink so that the commands sent through it show their marks.
     *
     * @param sink the sink, or {@code null} for none
     * @return the wrapping sink, or {@code null} for none
     */
    public @Nullable CommandSink wrap(@Nullable CommandSink sink) {
        return sink != null ? new MarkingSink(sink) : null;
    }

    /**
     * Notes the mark of a command: an order with a target point, a building site or a rally point; other commands show none.
     *
     * @param command the command
     */
    public void note(@NotNull Object command) {
        switch (command) {
            case IssueOrderCommand order -> this.noteOrder(order);
            case ConstructBuildingCommand site -> this.add(site.getSiteX(), site.getSiteY(), null, WORK_COLOR);
            case SetRallyPointCommand rally -> this.add(rally.getX(), rally.getY(), this.resolve(rally.findTarget()), this.rallyColor);
            default -> {
            }
        }
    }

    private void noteOrder(@NotNull IssueOrderCommand command) {
        TypeRegistry<OrderType> types = this.game.getContent().getDefinition().getTypes(OrderType.KIND);
        int index = command.getOrderTypeIndex();

        if (!command.hasTargetPoint() || index < 0 || index >= types.getCount()) {
            return;
        }

        Unit unit = this.resolve(command.getUnit());
        Unit target = this.resolve(command.findTargetUnit());

        this.add(command.getTargetX(), command.getTargetY(), target != unit ? target : null, this.findColor(types.get(index)));
    }

    private int findColor(@NotNull OrderType order) {
        if (order == this.orders.getType(StandardOrder.MOVE) || order == this.orders.getType(StandardOrder.PATROL)) {
            return MOVE_COLOR;
        }

        if (order == this.orders.getType(StandardOrder.ATTACK) || order == this.orders.getType(StandardOrder.ATTACK_MOVE)) {
            return ATTACK_COLOR;
        }

        return WORK_COLOR;
    }

    private @Nullable Unit resolve(@Nullable EntityRef<Unit> reference) {
        return reference != null ? this.game.getPool(Unit.KIND).resolve(reference) : null;
    }

    /**
     * Adds a mark, unless a mark like it started in this frame.
     */
    private void add(float x, float y, @Nullable Unit unit, int color) {
        for (Mark mark : this.marks) {
            if (mark.isLike(x, y, unit, color)) {
                return;
            }
        }

        this.marks.add(new Mark(x, y, unit, color));
    }

    /**
     * Updates the layer's timed visuals before the frame draws: ages the marks and removes the ones whose time is over or whose unit left the
     * game.
     *
     * @param time the time of the frame, filled again for the next frame
     */
    @Override
    public void update(@NotNull FrameTime time) {
        long flashMilliseconds = FLASH_MILLISECONDS * 2 * FLASHES;

        for (Mark mark : this.marks) {
            mark.age += Math.max(time.getMillis(), 0);
        }

        this.marks.removeIf(mark -> mark.age >= (mark.unit != null ? flashMilliseconds : RING_MILLISECONDS) ||
                                    mark.unit != null && !mark.unit.isInGame());
    }

    /**
     * Draws the layer for a frame: the shrinking rings at their points and the flashing marks of the units.
     *
     * @param viewport the frame's viewport
     */
    @Override
    public void draw(@NotNull ViewTransform viewport) {
        float zoom = viewport.getZoom();

        for (Mark mark : this.marks) {
            Unit unit = mark.unit;

            if (unit != null) {
                this.drawFlash(viewport, mark, unit);

                continue;
            }

            float progress = Math.min((float) mark.age / RING_MILLISECONDS, 1);
            float inner = Math.max((progress - INNER_DELAY) / (1 - INNER_DELAY), 0);
            float alpha = progress < FADE_START ? 1 : (1 - progress) / (1 - FADE_START);
            float centerX = viewport.worldToScreenX(mark.x, mark.y);
            float centerY = viewport.worldToScreenY(mark.x, mark.y);
            int color = mark.color & ~ALPHA_MASK | Math.round(ALPHA_MASK * alpha);

            this.drawRing(centerX, centerY, (START_RADIUS + (END_RADIUS - START_RADIUS) * progress) * zoom, color);

            if (inner > 0) {
                this.drawRing(centerX, centerY, (START_RADIUS + (END_RADIUS - START_RADIUS) * inner) * INNER_SHARE * zoom, color);
            }
        }
    }

    private void drawRing(float centerX, float centerY, float radius, int color) {
        UnitMarkLayer.drawEllipse(this.canvas, centerX, centerY, radius, radius * FLATNESS, THICKNESS, color);
    }

    private void drawFlash(@NotNull ViewTransform viewport, @NotNull Mark mark, @NotNull Unit unit) {
        UnitView unitView = this.view.getUnitView(unit);

        if (!unitView.isPlaced() || mark.age / FLASH_MILLISECONDS % 2 != 0) {
            return;
        }

        UnitMarkLayer.drawMark(this.canvas, viewport, this.unitTypes, unitView, FLASH_GROWTH, THICKNESS, mark.color);
    }
}
