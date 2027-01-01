package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.client.console.Console;
import org.fogofwarlabs.sc4j.engine.client.console.ConsoleCommandRegistry;
import org.fogofwarlabs.sc4j.engine.client.console.MessageLog;
import org.fogofwarlabs.sc4j.engine.client.hud.HudStyles;
import org.fogofwarlabs.sc4j.engine.client.hud.MessageDisplay;
import org.fogofwarlabs.sc4j.engine.client.input.InputEvent;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.text.Font;
import org.fogofwarlabs.sc4j.engine.client.text.StyledText;
import org.fogofwarlabs.sc4j.engine.client.ui.FieldSkinUtils;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.model.TextClipboard;
import org.fogofwarlabs.sc4j.engine.client.ui.model.TextEditModel;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.smogfront.client.ui.DrawUtils;
import org.fogofwarlabs.sc4j.smogfront.client.ui.InterfaceScale;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;

/**
 * Shows the message lines and the typed line of an engine {@link Console} over the map, the game's {@link MessageDisplay}.
 * <p>
 * The panel draws in the theme's font at the interface scale of the theme ({@link InterfaceScale}). The typed line stands at the bottom of
 * the panel in a dark field with a line of the faction's accent ({@link HudThemeUtils#ACCENT}) while it is open; the message lines stand
 * above its row, the newest at the bottom, each with a soft shadow on a translucent dark backing as wide as its text. A message line shows
 * fully for the shown time, then fades out over the fade time ({@link #setLineTimes}); while the typed line is open every kept line shows
 * fully. A chat line starts with the name of its sender in the sender's colour ({@link #addChatLine}). The status line stands at the top
 * right. The panel takes no press.
 * <p>
 * An open line takes every typed character and key press ({@link #handleInput}); the console edits it, Enter sends the line and closes it,
 * Escape closes it. A sent line that starts with {@code /} runs as a command of the registry and its reply joins the message lines; any other
 * line goes to the chat receiver.
 */
public final class ChatPanel extends Widget implements MessageDisplay {
    /**
     * The text between the name of a sender and the text of a chat line.
     */
    public static final @NotNull String NAME_SEPARATOR = ": ";

    private static final @NotNull String CARET = "_";

    private static final int ALPHA_MASK = 0xFF;
    private static final int BACKING_COLOR = 0x0E0C0A00;
    private static final int BACKING_ALPHA = 0x80;
    private static final int FIELD_COLOR = 0x0E0C0AE0;

    private static final float BACKING_PADDING = 4;
    private static final float LINE_GAP = 2;
    private static final float FIELD_WIDTH = 460;
    private static final float FIELD_PADDING = 6;
    private static final float FIELD_GAP = 6;
    private static final float ACCENT_THICKNESS = 2;
    private static final float SHADOW_OFFSET = 1;
    private static final float HALF = 2;

    /**
     * Draws a message line on its backing: its spans, such as the name of a sender, in their own colours and the rest in the colour of the
     * messages, all at the alpha of that colour.
     */
    private static void drawLine(@NotNull Canvas canvas, @NotNull Font font, @NotNull InterfaceScale scale, @NotNull StyledText line,
                                 float x, float y, int color) {
        float padding = scale.of(BACKING_PADDING);

        canvas.fillRectangle(x - padding, y - scale.of(LINE_GAP) / HALF,
                             line.measure(font) + 2 * padding, font.getLineHeight() + scale.of(LINE_GAP),
                             BACKING_COLOR | (color & ALPHA_MASK) * BACKING_ALPHA / ALPHA_MASK);
        DrawUtils.drawShadow(canvas, font, line.getText(), x, y, scale.of(SHADOW_OFFSET), color);
        line.draw(canvas, font, x, y, color);
    }


    private final @NotNull Console console;

    private long shownMilliseconds;
    private long fadeMilliseconds;

    private @NotNull String status;

    /**
     * Creates a {@link ChatPanel} instance without lines, with a closed typed line and message lines that stay shown.
     *
     * @param registry     the commands a sent line may run
     * @param chat         the receiver of a sent line that is no command
     * @param maximumLines the most message lines the panel keeps; older lines drop out
     * @param clipboard    the clipboard the typed line cuts to, copies to and pastes from
     * @throws IllegalArgumentException if the panel keeps no line
     */
    public ChatPanel(@NotNull ConsoleCommandRegistry registry, @NotNull Consumer<@NotNull String> chat, int maximumLines,
                     @NotNull TextClipboard clipboard) {
        this.console = new Console(registry, chat, maximumLines, clipboard);

        this.shownMilliseconds = 0;
        this.fadeMilliseconds  = 0;

        this.status = "";
    }

    /**
     * @return the widget that shows the part in the HUD layer, the same widget for the whole life of the part: the panel itself
     */
    @Override
    public @NotNull Widget getWidget() {
        return this;
    }

    /**
     * @return {@code true} if the typed line is open, {@code false} otherwise
     */
    public boolean isOpen() {
        return this.console.isOpen();
    }

    /**
     * Sets how long a message line shows: fully for a time after it was added, then fading out over another; a shown time of {@code 0} keeps
     * the lines shown.
     *
     * @param shownMilliseconds the time a line shows fully in milliseconds, {@code 0} for always
     * @param fadeMilliseconds  the time a line then fades out over in milliseconds
     * @throws IllegalArgumentException if a time is negative
     */
    public void setLineTimes(long shownMilliseconds, long fadeMilliseconds) {
        if (shownMilliseconds < 0 || fadeMilliseconds < 0) {
            throw Exceptions.newIllegalArgumentException("Invalid message line times {0} and {1}", shownMilliseconds, fadeMilliseconds);
        }

        this.shownMilliseconds = shownMilliseconds;
        this.fadeMilliseconds  = fadeMilliseconds;
    }

    /**
     * Sets the status line.
     *
     * @param status the status line, empty for none
     */
    @Override
    public void setStatus(@NotNull String status) {
        this.status = status;
    }


    /**
     * Opens the typed line, empty.
     */
    public void open() {
        this.console.open();
    }

    /**
     * Closes the typed line and drops what was typed.
     */
    public void close() {
        this.console.close();
    }


    /**
     * Shows a message line whose spans show in colours of their own, for example the name of a chat line's writer. The oldest line is removed when
     * the display is full.
     *
     * @param message the message
     */
    @Override
    public void addMessage(@NotNull StyledText message) {
        this.console.addLine(message);
    }

    /**
     * Shows a chat line of a sender, the oldest line making room: the name of the sender in a colour of its own, then the text.
     *
     * @param name  the name of the sender
     * @param color the colour of the name, packed {@code 0xRRGGBBAA}
     * @param text  the text of the line
     */
    public void addChatLine(@NotNull String name, int color, @NotNull String text) {
        this.addMessage(new StyledText.Builder().append(name, color).append(NAME_SEPARATOR).append(text).build());
    }

    /**
     * Shows a notice about a side, the oldest line making room: the name of the side in a colour of its own, then the text after a space.
     *
     * @param name  the name of the side
     * @param color the colour of the name, packed {@code 0xRRGGBBAA}
     * @param text  the text of the notice
     */
    public void addSideNotice(@NotNull String name, int color, @NotNull String text) {
        this.addMessage(new StyledText.Builder().append(name, color).append(" ").append(text).build());
    }

    /**
     * Lets time pass for the lines, for example their fading.
     *
     * @param milliseconds the time since the last frame
     */
    @Override
    public void update(long milliseconds) {
        this.console.update(milliseconds);
    }


    /**
     * Handles an input event while the typed line is open: the console edits the line, sends it on Enter if it is not blank and closes it on
     * Enter and Escape ({@link Console#handleInput}). The open line takes every key that goes down.
     *
     * @param event the event
     * @return {@code true} if the line is open and takes the event, {@code false} otherwise
     */
    public boolean handleInput(@NotNull InputEvent event) {
        return this.console.isOpen() && (this.console.handleInput(event) || event.isKeyDown());
    }


    /**
     * Draws the widget itself, without its children: the status line at the top right, the typed line in its field at the bottom while it
     * is open, and above its row the message lines that still show, the newest lowest, a fading line in less alpha.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        MessageLog messages = this.console.getMessages();
        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(Widget.FONT);
        int color = theme.getColor(HudStyles.MESSAGE_COLOR);
        float lineHeight = font.getLineHeight() + scale.of(LINE_GAP);
        float lineY = y + this.getHeight() - font.getLineHeight();

        DrawUtils.drawRight(canvas, font, this.status, x + this.getWidth(), y, scale.of(SHADOW_OFFSET), theme.getColor(HudStyles.STATUS_COLOR));

        if (this.console.isOpen()) {
            this.drawTypedLine(canvas, theme, x, lineY);

            lineY -= scale.of(FIELD_PADDING) + scale.of(FIELD_GAP);
        }

        for (int index = messages.getLineCount() - 1; index >= 0; index--) {
            int alpha = this.findAlpha(messages.getAge(index), color & ALPHA_MASK);

            if (alpha > 0) {
                lineY -= lineHeight;

                drawLine(canvas, font, scale, messages.getLine(index), x, lineY, color & ~ALPHA_MASK | alpha);
            }
        }
    }

    /**
     * Draws the typed line in its field: the prompt, the edited text with its selection and composition, and the caret.
     */
    private void drawTypedLine(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        TextEditModel editor = this.console.getCommandLine().getEditor();
        InterfaceScale scale = InterfaceScale.of(theme);
        Font font = theme.get(Widget.FONT);
        int color = theme.getColor(HudStyles.MESSAGE_COLOR);
        float shadow = scale.of(SHADOW_OFFSET);
        float padding = scale.of(FIELD_PADDING);
        float fieldWidth = Math.min(scale.of(FIELD_WIDTH), this.getWidth());
        float fieldTop = y - padding;
        float fieldHeight = font.getLineHeight() + 2 * padding;
        float thickness = scale.of(ACCENT_THICKNESS);

        canvas.fillRectangle(x, fieldTop, fieldWidth, fieldHeight, FIELD_COLOR);
        canvas.fillRectangle(x, fieldTop + fieldHeight - thickness, fieldWidth, thickness, theme.getColor(HudThemeUtils.ACCENT));
        canvas.setClip(Math.round(x), Math.round(fieldTop), Math.round(fieldWidth - padding), Math.round(fieldHeight));

        float textLeft = DrawUtils.drawShadowed(canvas, font, Console.PROMPT, x + padding, y, shadow, color);

        DrawUtils.drawShadow(canvas, font, editor.getShownText(), textLeft, y, shadow, color);

        float caretLeft = FieldSkinUtils.drawEditedText(canvas, font, editor, 0, textLeft, y, color, theme.getColor(Widget.SELECTION_COLOR));

        DrawUtils.drawShadowed(canvas, font, CARET, caretLeft, y, shadow, color);
        canvas.setClip(0, 0, -1, -1);
    }

    /**
     * Finds the alpha of a line of an age: the full alpha while the typed line is open, without line times or within the shown time, then
     * falling to {@code 0} over the fade time.
     */
    private int findAlpha(long age, int fullAlpha) {
        if (this.console.isOpen() || this.shownMilliseconds == 0 || age < this.shownMilliseconds) {
            return fullAlpha;
        }

        long faded = age - this.shownMilliseconds;

        return faded >= this.fadeMilliseconds ? 0 : (int) (fullAlpha * (this.fadeMilliseconds - faded) / this.fadeMilliseconds);
    }
}
