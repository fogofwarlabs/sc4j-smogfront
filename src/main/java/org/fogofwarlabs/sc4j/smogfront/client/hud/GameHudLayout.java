package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.client.hud.*;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.jetbrains.annotations.NotNull;

/**
 * Places the parts of the game's HUD at the interface scale of the HUD's theme ({@link InterfaceScale}); the sizes below hold at the scale
 * {@code 1}, each rounded to whole pixels at other scales.
 * <p>
 * The console ({@link ConsoleFrame}) spans the bottom of the screen and the map shows above it. Under the console's rim stand three wells of
 * one height, {@value #EDGE_GAP} from the screen's left, right and bottom edges and {@value #SECTION_GAP} apart: the square well of the
 * minimap at the left, the square well of the command card at the right and the well of the selection panel with the queue region between
 * them. The wells are as high as a card of {@value #COMMAND_COLUMNS} columns and {@value #COMMAND_ROWS} rows of square buttons of the side
 * {@value #HEIGHT_BUTTON_SIZE} with the inset {@value #WELL_INSET}. The minimap and the selection keep their contents {@value #WELL_INSET}
 * inside their wells' edges; the command card fills its well {@value #CARD_INSET} inside its edges with buttons as large as whole pixels
 * allow, centred. Without a command card the selection well reaches the right edge. The resources hang from the top right corner
 * of the screen, the idle worker button stands above the console at the left and the messages fill the map area right of it.
 */
public final class GameHudLayout implements HudLayout {
    /**
     * The number of button columns of the command card.
     */
    public static final int COMMAND_COLUMNS = 3;
    /**
     * The number of button rows of the command card.
     */
    public static final int COMMAND_ROWS = 3;
    /**
     * The side of the buttons of a card that, with the inset of the wells, sets the height of the wells and of the console.
     */
    public static final float HEIGHT_BUTTON_SIZE = 40;
    /**
     * The distance of the minimap and the selection from the edges of their wells: the well's frame and its padding.
     */
    public static final float WELL_INSET = 13;
    /**
     * The distance of the command card's buttons from the edges of its well: the well's rim and a narrow padding.
     */
    public static final float CARD_INSET = 7;
    /**
     * The side of the idle worker button.
     */
    public static final float WORKER_BUTTON_SIZE = 44;
    /**
     * The height of the strip the resources hang in at the top of the screen.
     */
    public static final float RESOURCE_HEIGHT = 30;

    private static final float CONSOLE_RIM = 16;
    private static final float EDGE_GAP = 6;
    private static final float SECTION_GAP = 8;
    private static final float MESSAGE_MARGIN = 8;
    private static final float HALF = 2;

    private final @NotNull ConsoleFrame console;
    private final @NotNull Widget workerButton;

    /**
     * Creates a {@link GameHudLayout} instance.
     *
     * @param console      the console, the HUD's console plate
     * @param workerButton the idle worker button, a widget of the HUD layer
     */
    public GameHudLayout(@NotNull ConsoleFrame console, @NotNull Widget workerButton) {
        this.console      = console;
        this.workerButton = workerButton;
    }

    /**
     * @return the number of button columns of the command display, positive
     */
    @Override
    public int getCommandColumns() {
        return COMMAND_COLUMNS;
    }

    /**
     * @return the number of button rows of the command display, positive
     */
    @Override
    public int getCommandRows() {
        return COMMAND_ROWS;
    }


    /**
     * Lays the HUD out on a screen.
     *
     * @param hud    the HUD layer, already as large as the screen
     * @param width  the logical width of the screen
     * @param height the logical height of the screen
     */
    @Override
    public void layOut(@NotNull HudLayer hud, float width, float height) {
        InterfaceScale scale = InterfaceScale.of(hud.getTheme());
        boolean commanding = hud.isCommanding();

        int edge = scale.round(EDGE_GAP);
        int gap = scale.round(SECTION_GAP);
        int inset = scale.round(WELL_INSET);
        int buttonGap = CommandGrid.getGap(scale);

        int heightCard = COMMAND_COLUMNS * scale.round(HEIGHT_BUTTON_SIZE) + (COMMAND_COLUMNS - 1) * buttonGap;
        float wellSide = Math.min(heightCard + 2 * inset, Math.max(height - scale.round(CONSOLE_RIM) - edge, 0));
        float wellTop = height - edge - wellSide;
        float innerSide = Math.max(wellSide - 2 * inset, 0);
        float consoleHeight = Math.min(wellSide + scale.round(CONSOLE_RIM) + edge, height);
        float consoleTop = height - consoleHeight;

        float buttonSize = (float) Math.floor(Math.max(wellSide - 2 * scale.round(CARD_INSET) - (COMMAND_COLUMNS - 1) * buttonGap, 0) /
                                              COMMAND_COLUMNS);
        float cardSide = COMMAND_COLUMNS * buttonSize + (COMMAND_COLUMNS - 1) * buttonGap;
        float cardInset = (float) Math.floor((wellSide - cardSide) / HALF);
        float cardLeft = width - edge - wellSide;

        float selectionLeft = edge + wellSide + gap;
        float selectionRight = commanding ? cardLeft - gap : width - edge;
        float selectionWidth = Math.max(selectionRight - selectionLeft, 0);
        float workerSize = scale.round(WORKER_BUTTON_SIZE);

        ResourceDisplay resources = hud.findResourceDisplay();
        MinimapDisplay minimap = hud.findMinimapDisplay();
        CommandDisplay commands = hud.findCommandDisplay();
        MessageDisplay messages = hud.findMessageDisplay();

        hud.setViewInsets(0, 0, 0, consoleHeight);

        this.console.setBounds(0, consoleTop, width, consoleHeight);
        this.console.setMinimapWell(edge, wellTop, wellSide);
        this.console.setSelectionWell(selectionLeft, wellTop, selectionWidth, wellSide);
        this.console.setCardWell(cardLeft, wellTop, commanding ? wellSide : 0);
        this.workerButton.setBounds(edge, consoleTop - edge - workerSize, workerSize, workerSize);

        if (resources != null) {
            resources.getWidget().setBounds(0, 0, width, scale.of(RESOURCE_HEIGHT));
        }

        if (minimap != null) {
            minimap.getWidget().setBounds(edge + inset, wellTop + inset, innerSide, innerSide);
        }

        if (commands != null) {
            float shownSide = commanding ? cardSide : 0;

            commands.getWidget().setBounds(cardLeft + cardInset, wellTop + cardInset, shownSide, shownSide);
        }

        if (messages != null) {
            float margin = scale.of(MESSAGE_MARGIN);
            float messagesLeft = edge + workerSize + margin;
            float messagesTop = scale.of(RESOURCE_HEIGHT) + margin;

            messages.getWidget().setBounds(messagesLeft, messagesTop, Math.max(width - messagesLeft - margin, 0),
                                           Math.max(consoleTop - margin - messagesTop, 0));
        }

        this.placeSelection(hud, gap, selectionLeft + inset, wellTop + inset, Math.max(selectionWidth - 2 * inset, 0), innerSide);
    }

    /**
     * Places the selection panel and the queue region inside the selection well: the queue region at the right with the theme's queue panel
     * width, at most half the room, while its part shows; else the selection panel alone.
     */
    private void placeSelection(@NotNull HudLayer hud, float gap, float left, float top, float room, float height) {
        SelectionDisplay selection = hud.findSelectionDisplay();
        ReplayControls replay = hud.findReplayControls();
        HudPart regionPart = replay != null ? replay : hud.findQueueDisplay();
        Widget region = hud.getQueueRegion();
        Widget panel = regionPart != null ? regionPart.getWidget() : null;

        boolean queued = panel != null && panel.isVisible();
        float queueWidth = queued ? Math.round(Math.min(hud.getTheme().getSize(HudStyles.QUEUE_PANEL_WIDTH), Math.max(room - gap, 0) / HALF)) : 0;
        float selectionWidth = queued ? Math.max(room - gap - queueWidth, 0) : room;

        region.setBounds(left + room - queueWidth, top, queueWidth, height);
        region.setVisible(queued);

        if (panel != null) {
            panel.setBounds(0, 0, queueWidth, height);
        }

        if (selection != null) {
            selection.getWidget().setBounds(left, top, selectionWidth, height);
        }
    }
}
