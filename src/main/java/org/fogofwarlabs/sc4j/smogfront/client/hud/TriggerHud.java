package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.client.camera.Camera;
import org.fogofwarlabs.sc4j.engine.client.command.EditableSelection;
import org.fogofwarlabs.sc4j.engine.client.hud.*;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.render.PictureScaling;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.WidgetDrawException;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Icon;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.content.type.SoundType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.event.PresentationListener;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.trigger.StandardTriggerSystem;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerContext;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerSystem;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuSkin;
import org.fogofwarlabs.sc4j.smogfront.client.run.Seat;
import org.fogofwarlabs.sc4j.smogfront.client.sound.SmogfrontSounds;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.client.ui.DrawUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.fogofwarlabs.sc4j.smogfront.client.ui.PaletteUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.TextWrapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentation;
import org.fogofwarlabs.sc4j.smogfront.trigger.TriggerPresentedEvent;
import org.fogofwarlabs.sc4j.smogfront.trigger.ViewerTriggerContext;
import org.fogofwarlabs.sc4j.smogfront.trigger.action.CountdownAction;
import org.fogofwarlabs.sc4j.smogfront.trigger.action.LeaderboardAction;
import org.fogofwarlabs.sc4j.smogfront.trigger.action.ObjectivesAction;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapPlayer;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.MapText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows what the triggers of a custom map present to the viewed player ({@link TriggerPresentation}): their messages in the message panel,
 * their sounds as alerts, their pings on the minimap and their camera moves, and over the game's view the countdown at the top centre, the
 * transmission box with the picture and the name of who speaks at the top left, and the objectives and the leaderboard at the top right, below what
 * covers the top of the screen, such as the controls of a playback. Units a trigger selects become the selection of the screen.
 * <p>
 * A shown text may name variables of the map: {@code {name}} shows the value of a variable for the viewed player, and
 * {@code {name:time}} shows a value of seconds as minutes and seconds.
 * <p>
 * The widget covers the view between the resource bar and the console. A click on the objectives or the leaderboard folds the panel to its
 * title and unfolds it again; the widget takes no other input.
 */
public final class TriggerHud extends Widget implements PresentationListener<TriggerPresentedEvent> {
    private static final float PADDING = 12;
    private static final float LINE_GAP = 2;
    private static final float BOX_GAP = 6;
    private static final float SHADOW_OFFSET = 1;
    private static final float PANEL_WIDTH = 200;
    private static final float PANEL_OPACITY = 0.6f;
    private static final float TRANSMISSION_WIDTH = 360;
    private static final float PORTRAIT_SIZE = 64;
    private static final float PICTURE_SIZE = 88;
    private static final float TOP_GAP = 8;

    private static final @NotNull String FOLDED_MARK = "+";

    private static final int TICKS_PER_SECOND = 20;
    private static final long MILLISECONDS_PER_TICK = 50;

    /**
     * Holds a panel at the right: whether it is folded and where it was drawn last, relative to the widget.
     */
    private static final class Panel {
        private boolean folded;
        private boolean shown;

        private float left;
        private float top;
        private float width;
        private float height;

        private Panel() {
            this.folded = false;
            this.shown  = false;

            this.left   = 0;
            this.top    = 0;
            this.width  = 0;
            this.height = 0;
        }

        private boolean contains(float x, float y) {
            return this.shown && x >= this.left && y >= this.top && x < this.left + this.width && y < this.top + this.height;
        }
    }


    private final @NotNull Game game;
    private final @NotNull GameView view;
    private final @NotNull CustomMapData data;
    private final @NotNull List<@NotNull Seat> seats;

    private final @NotNull HudLayer hud;
    private final @NotNull Camera camera;
    private final @NotNull EditableSelection selection;
    private final @NotNull SmogfrontSounds sounds;
    private final @NotNull MenuSkin skin;
    private final @NotNull GameTexts texts;
    private final @NotNull MapTextFiller filler;

    private final @NotNull StringBuilder line;
    private final @NotNull List<@NotNull String> wrapped;
    private final @NotNull Panel objectivesPanel;
    private final @NotNull Panel leaderboardPanel;

    private @Nullable UnitType portrait;
    private @Nullable ResourceKey picture;
    private @Nullable MapText speaker;
    private @Nullable MapText transmission;
    private long transmissionEnd;

    private long time;
    private float coveredTop;

    /**
     * Creates a {@link TriggerHud} instance.
     *
     * @param game      the game of a custom map
     * @param view      the read-only view of the game
     * @param seats     the playing sides of the game, which name the rows of the leaderboard
     * @param hud       the game's HUD, whose message panel and minimap show the messages and pings
     * @param camera    the camera of the game's view
     * @param selection the selection of the game's screen
     * @param sounds    the sounds of the game
     * @param skin      the skin of the client, which draws the pictures of the pack
     * @param texts     the texts of the game
     * @throws IllegalArgumentException if the game's map is not a custom map
     */
    public TriggerHud(@NotNull Game game, @NotNull GameView view, @NotNull List<@NotNull Seat> seats, @NotNull HudLayer hud,
                      @NotNull Camera camera, @NotNull EditableSelection selection, @NotNull SmogfrontSounds sounds, @NotNull MenuSkin skin,
                      @NotNull GameTexts texts) {
        CustomMapData mapData = CustomMapUtils.findData(game);

        if (mapData == null) {
            throw Exceptions.newIllegalArgumentException("The map {0} is not a custom map.", game.getMap().getName());
        }

        this.game  = game;
        this.view  = view;
        this.data  = mapData;
        this.seats = List.copyOf(seats);

        this.hud       = hud;
        this.camera    = camera;
        this.selection = selection;
        this.sounds    = sounds;
        this.skin      = skin;
        this.texts     = texts;
        this.filler    = new MapTextFiller(game, view, texts);

        this.line             = new StringBuilder();
        this.wrapped          = new ArrayList<>();
        this.objectivesPanel  = new Panel();
        this.leaderboardPanel = new Panel();

        this.portrait        = null;
        this.picture         = null;
        this.speaker         = null;
        this.transmission    = null;
        this.transmissionEnd = 0;

        this.time       = 0;
        this.coveredTop = 0;
    }

    /**
     * Keeps the panels at the right below a part of the screen that something else covers at the top.
     *
     * @param bottom the bottom of the covered part on the HUD, {@code 0} for none
     */
    public void setCoveredTop(float bottom) {
        this.coveredTop = bottom;
    }

    /**
     * Checks whether a point is on the widget: on the objectives or the leaderboard, which a click folds. Elsewhere presses go to what lies
     * under the widget.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code true} if the point is on a shown panel, {@code false} otherwise
     */
    @Override
    public boolean contains(float x, float y) {
        return this.objectivesPanel.contains(x, y) || this.leaderboardPanel.contains(x, y);
    }

    /**
     * @return {@code true} always: the panels take presses
     */
    @Override
    public boolean isPressable() {
        return true;
    }


    /**
     * Called when the press of the widget is released, on the widget or elsewhere. The widget no longer holds the press ({@link #isPressed}).
     * <p>
     * Folds or unfolds the panel the press is released on.
     *
     * @param x      the x relative to the widget
     * @param y      the y relative to the widget
     * @param inside {@code true} if the release lies on a panel, {@code false} if it lies elsewhere
     * @return {@code false} always: the widget reports no activation
     */
    @Override
    protected boolean onReleased(float x, float y, boolean inside) {
        if (inside) {
            Panel panel = this.objectivesPanel.contains(x, y) ? this.objectivesPanel : this.leaderboardPanel;

            panel.folded = !panel.folded;
        }

        return false;
    }

    /**
     * Places the widget over the game's view and moves the time of the transmission box on. Called once per frame.
     *
     * @param elapsed the milliseconds since the last update
     */
    public void update(long elapsed) {
        float top = this.hud.getViewInsetTop();
        float bottom = Math.max(this.hud.getHeight() - this.hud.getViewInsetBottom(), top);

        this.time += elapsed;

        if (this.transmission != null && this.time >= this.transmissionEnd) {
            this.transmission = null;
            this.portrait     = null;
            this.picture      = null;
            this.speaker      = null;
        }

        this.setBounds(0, top, this.hud.getWidth(), bottom - top);
    }

    /**
     * Called when an event of a type the listener is registered for is published.
     * <p>
     * Shows what the event presents if it is for the viewed player.
     *
     * @param event the event, valid only during the call
     */
    @Override
    public void onEvent(@NotNull TriggerPresentedEvent event) {
        Player viewed = this.view.findViewedPlayer();

        if (event.getKind() == TriggerPresentedEvent.Kind.OBJECTIVES || event.getKind() == TriggerPresentedEvent.Kind.LEADERBOARD ||
            event.getKind() == TriggerPresentedEvent.Kind.COUNTDOWN || viewed == null || event.getPlayer() != viewed) {
            return;
        }

        MapText text = event.getText();
        SoundType sound = event.getSound();

        switch (event.getKind()) {
            case MESSAGE -> this.showMessage(text);
            case SOUND -> this.playSound(sound);
            case PING -> this.ping(event.getX(), event.getY());
            case CAMERA -> this.camera.centerOn(event.getX(), event.getY());
            case TRANSMISSION -> {
                this.portrait        = event.getPortrait();
                this.picture         = event.getPicture();
                this.speaker         = event.getSpeaker();
                this.transmission    = text;
                this.transmissionEnd = this.time + event.getDuration() * MILLISECONDS_PER_TICK;

                this.playSound(sound);
            }
            case SELECTION -> this.selection.select(event.getUnits().stream().filter(Unit::isInGame).toList());
            default -> {
            }
        }
    }

    private void showMessage(@Nullable MapText text) {
        MessageDisplay messages = this.hud.findMessageDisplay();

        if (text != null && messages != null) {
            messages.addMessage(this.filler.fill(text));
        }
    }

    private void playSound(@Nullable SoundType sound) {
        if (sound != null) {
            this.sounds.playAlert(sound.getId().getName());
        }
    }

    private void ping(int x, int y) {
        MinimapDisplay minimap = this.hud.findMinimapDisplay();

        if (minimap != null) {
            minimap.addPing(x, y, MinimapPingKind.ALERT);
        }
    }


    /**
     * Draws the widget itself, without its children: the countdown at the top middle, the transmission box at the
     * top left, and the objectives and the leaderboard at the right under the resource plate, which has a row for each side while no player is
     * viewed.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     * @throws WidgetDrawException if the picture of the transmission cannot be read
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        InterfaceScale scale = InterfaceScale.of(theme);
        TriggerPresentation presentation = this.game.getSystem(TriggerPresentation.KEY);
        Player viewed = this.view.findViewedPlayer();
        float top = y + scale.of(TOP_GAP);
        float right = x + this.getWidth() - scale.of(TOP_GAP);

        this.drawCountdown(canvas, theme, presentation.getCountdown(), x + this.getWidth() / 2, top);
        this.drawTransmission(canvas, theme, x + scale.of(TOP_GAP), top);

        ResourceDisplay resources = this.hud.findResourceDisplay();
        float panelTop = Math.max(top, y + this.coveredTop - this.getY() + scale.of(BOX_GAP));

        if (resources != null) {
            int rowCount = resources.findViewedPlayer() != null ? 1 : this.seats.size();
            Widget plate = resources.getWidget();

            panelTop = Math.max(panelTop, plate.getY() + plate.getHeight() * rowCount + scale.of(BOX_GAP));
        }

        ObjectivesAction objectives = viewed != null ? presentation.getObjectives(viewed) : null;
        LeaderboardAction leaderboard = presentation.getLeaderboard();

        this.objectivesPanel.shown  = objectives != null && objectives.getText() != null;
        this.leaderboardPanel.shown = leaderboard != null;

        if (objectives != null && objectives.getText() != null) {
            String body = this.filler.fill(objectives.getText());

            panelTop = this.drawPanel(canvas, theme, this.objectivesPanel, this.texts.get(GameText.TRIGGER_OBJECTIVES), body,
                                      x, y, right, panelTop) + scale.of(BOX_GAP);
        }

        if (leaderboard != null) {
            String body = this.describeLeaderboard(leaderboard);

            this.drawPanel(canvas, theme, this.leaderboardPanel, this.filler.fill(leaderboard.getTitle()), body, x, y, right, panelTop);
        }
    }

    private void drawCountdown(@NotNull Canvas canvas, @NotNull Theme theme, @Nullable CountdownAction countdown, float centerX, float top) {
        if (countdown == null || !(this.game.getSystem(TriggerSystem.KEY) instanceof StandardTriggerSystem triggers) ||
            countdown.getTimer() >= triggers.getTimers().getCount()) {
            return;
        }

        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(HudThemeUtils.COUNTDOWN_FONT);
        int seconds = (triggers.getTimers().get(countdown.getTimer()) + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND;
        MapText label = countdown.getLabel();
        float padding = scale.of(PADDING);

        this.line.setLength(0);

        if (label != null) {
            this.line.append(this.filler.fill(label)).append("  ");
        }

        MapTextFiller.appendTime(this.line, seconds);

        float width = font.measure(this.line) + 2 * padding;
        float height = font.getLineHeight() + 2 * padding;

        theme.get(HudThemeUtils.FRAME).draw(canvas, centerX - width / 2, top, width, height);
        DrawUtils.drawCentered(canvas, font, this.line, centerX, top + padding, scale.of(SHADOW_OFFSET), PaletteUtils.AMBER_BRIGHT);
    }

    private void drawTransmission(@NotNull Canvas canvas, @NotNull Theme theme, float left, float top) {
        MapText text = this.transmission;

        if (text == null) {
            return;
        }

        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(HudThemeUtils.BOX_FONT);
        Font heading = theme.get(HudThemeUtils.BOX_TITLE_FONT);

        ResourceKey face = this.picture;
        MapText name = this.speaker;
        UnitType shown = this.portrait;
        Icon icon = face == null && shown != null ? theme.get(HudStyles.ICONS).find(HudIcons.UNIT, shown) : null;

        float padding = scale.of(PADDING);
        float portraitSize = face != null ? scale.of(PICTURE_SIZE) : icon != null ? scale.of(PORTRAIT_SIZE) : 0;
        float textLeft = left + padding + (portraitSize > 0 ? portraitSize + padding : 0);
        float width = scale.of(TRANSMISSION_WIDTH);
        float lineHeight = font.getLineHeight() + scale.of(LINE_GAP);
        float nameHeight = name != null ? heading.getLineHeight() + scale.of(LINE_GAP) : 0;

        this.wrap(font, this.filler.fill(text), left + width - padding - textLeft);

        float height = Math.max(portraitSize, nameHeight + this.wrapped.size() * lineHeight) + 2 * padding;

        theme.get(HudThemeUtils.FRAME).draw(canvas, left, top, width, height);

        if (face != null) {
            this.drawFace(canvas, face, left + padding, top + padding, portraitSize);
        }

        if (name != null) {
            DrawUtils.drawShadowed(canvas, heading, this.filler.fill(name), textLeft, top + padding, scale.of(SHADOW_OFFSET),
                                   PaletteUtils.AMBER_BRIGHT);
        }

        if (icon != null) {
            Player viewed = this.view.findViewedPlayer();
            int color = viewed != null ? this.view.getPlayerView(viewed).getColor() : 0;

            icon.draw(canvas, left + padding, top + padding, portraitSize, portraitSize, color, PictureRenderer.OPAQUE_WHITE);
        }

        for (int index = 0; index < this.wrapped.size(); index++) {
            DrawUtils.drawShadowed(canvas, font, this.wrapped.get(index), textLeft, top + padding + nameHeight + index * lineHeight,
                                   scale.of(SHADOW_OFFSET), PaletteUtils.TEXT);
        }
    }

    private void drawFace(@NotNull Canvas canvas, @NotNull ResourceKey face, float left, float top, float size) {
        try {
            this.skin.drawPicture(canvas, face, left, top, size, size, PictureScaling.FILL, PictureRenderer.OPAQUE_WHITE);
        } catch (IOException exception) {
            throw WidgetDrawException.create(exception, "The picture {0} cannot be drawn: {1}", face.getName(), exception.getMessage());
        }
    }

    /**
     * Draws a panel at the right on a see-through backing: a title and lines of text, only the title with a mark while it is folded.
     *
     * @return the bottom of the panel
     */
    private float drawPanel(@NotNull Canvas canvas, @NotNull Theme theme, @NotNull Panel panel, @NotNull String title, @NotNull String body,
                            float x, float y, float right, float top) {
        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(HudThemeUtils.BOX_FONT);
        Font heading = theme.get(HudThemeUtils.BOX_TITLE_FONT);

        float padding = scale.of(PADDING);
        float width = scale.of(PANEL_WIDTH);
        float left = right - width;
        float lineHeight = font.getLineHeight() + scale.of(LINE_GAP);
        float opacity = canvas.getOpacity();

        this.wrap(font, body, width - 2 * padding);

        if (panel.folded) {
            this.wrapped.clear();
        }

        float height = heading.getLineHeight() + (panel.folded ? 0 : scale.of(LINE_GAP) + this.wrapped.size() * lineHeight) + 2 * padding;
        float textTop = top + padding + heading.getLineHeight() + scale.of(LINE_GAP);

        panel.left   = left - x;
        panel.top    = top - y;
        panel.width  = width;
        panel.height = height;

        canvas.setOpacity(opacity * PANEL_OPACITY);
        theme.get(HudThemeUtils.FRAME).draw(canvas, left, top, width, height);
        canvas.setOpacity(opacity);
        DrawUtils.drawShadowed(canvas, heading, title, left + padding, top + padding, scale.of(SHADOW_OFFSET), PaletteUtils.AMBER_BRIGHT);

        if (panel.folded) {
            DrawUtils.drawShadowed(canvas, heading, FOLDED_MARK, right - padding - heading.measure(FOLDED_MARK), top + padding,
                                   scale.of(SHADOW_OFFSET), PaletteUtils.AMBER_BRIGHT);
        }

        for (int index = 0; index < this.wrapped.size(); index++) {
            DrawUtils.drawShadowed(canvas, font, this.wrapped.get(index), left + padding, textTop + index * lineHeight, scale.of(SHADOW_OFFSET),
                                   PaletteUtils.TEXT);
        }

        return top + height;
    }

    /**
     * Describes the rows of a leaderboard, one line per playing side of its players from the highest value down, with the goal if it has one.
     */
    private @NotNull String describeLeaderboard(@NotNull LeaderboardAction leaderboard) {
        List<Seat> sorted = new ArrayList<>(this.seats);
        StringBuilder rows = new StringBuilder();
        TriggerContext context = new ViewerTriggerContext(this.game, this.view.findViewedPlayer());

        sorted.removeIf(seat -> !leaderboard.getPlayer().selects(context, seat.getPlayer()));
        sorted.sort((first, second) -> Integer.compare(leaderboard.getValue(this.game, second.getPlayer()),
                                                       leaderboard.getValue(this.game, first.getPlayer())));

        for (Seat seat : sorted) {
            MapPlayer mapPlayer = this.data.findPlayer(seat.getSlot().getSlotIndex());
            MapText name = mapPlayer != null ? mapPlayer.getName() : null;

            if (!rows.isEmpty()) {
                rows.append('\n');
            }

            rows.append(name != null ? this.filler.fill(name) : seat.getName())
                .append("  ")
                .append(leaderboard.getValue(this.game, seat.getPlayer()));

            if (leaderboard.getGoal() != LeaderboardAction.NO_GOAL) {
                rows.append(" / ").append(leaderboard.getGoal());
            }
        }

        return rows.toString();
    }

    /**
     * Breaks a text into the lines of {@link #wrapped}: at its line breaks, and between words where a line would be wider than the width.
     */
    private void wrap(@NotNull Font font, @NotNull String text, float width) {
        this.wrapped.clear();
        this.wrapped.addAll(TextWrapUtils.wrap(font, text, width));
    }
}
