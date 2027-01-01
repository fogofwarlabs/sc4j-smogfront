package org.fogofwarlabs.sc4j.smogfront.editor.trigger;

import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.render.CanvasState;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.EditorSkin;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.EditorWidget;
import org.fogofwarlabs.sc4j.smogfront.editor.ui.VerticalScroll;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.TriggerField;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows one trigger as lines that read as sentences ({@link TriggerSentence}): headings, the sentences of its run, conditions and actions,
 * notes, problems under the line they belong to, and links that add a condition or an action. Each value in a sentence is a link; a click on it
 * reports the field and where the link stands, so that a small editor opens there. A condition or an action line shows buttons to move,
 * copy and remove it while the pointer is on it. Long lines wrap, and words joined without a space, such as a value and its particle, wrap
 * together. The wheel scrolls.
 */
final class SentenceView extends EditorWidget {
    private static final float HEADING_GAP = 8;
    private static final float LINE_GAP = 2;
    private static final float INDENT = 14;

    private static final float ICON_SHARE = 0.8f;
    private static final float ICON_SPACE = 2;
    private static final float TEXT_SPACE = 2;
    private static final float HOVER_REACH = 1;
    private static final float HOVER_EXTRA_HEIGHT = 2;

    private static final float WHEEL_ROWS = 3;
    private static final float LINK_REACH = 3;

    /**
     * Tells what a line shows.
     */
    enum Kind {
        /**
         * A heading, such as {@code Conditions}.
         */
        HEADING,
        /**
         * A sentence with links.
         */
        SENTENCE,
        /**
         * A note in muted text.
         */
        NOTE,
        /**
         * A problem of the line before it.
         */
        PROBLEM,
        /**
         * A link that adds a condition or an action.
         */
        ADD
    }

    /**
     * Names what a button of a condition or action line does.
     */
    enum Command {
        /**
         * Moves the part up.
         */
        UP("up"),
        /**
         * Moves the part down.
         */
        DOWN("down"),
        /**
         * Adds a copy of the part after it.
         */
        DUPLICATE("duplicate"),
        /**
         * Removes the part.
         */
        REMOVE("remove");

        private final @NotNull String icon;

        Command(@NotNull String icon) {
            this.icon = icon;
        }
    }

    /**
     * Holds one line: what it shows and what it belongs to.
     */
    static final class Line {
        /**
         * Creates a {@link Line} instance of plain text: a heading, a note or a problem.
         *
         * @param kind the kind
         * @param text the text
         * @return the created {@link Line} instance
         */
        static @NotNull Line of(@NotNull Kind kind, @NotNull String text) {
            return new Line(kind, text, null, null, -1);
        }

        /**
         * Creates a {@link Line} instance of a sentence.
         *
         * @param sentence the sentence
         * @param actions  {@code true} for an action, {@code false} for a condition, {@code null} for a line of the whole trigger
         * @param index    the position of the part, or for a line of the whole trigger a number the window chooses
         * @return the created {@link Line} instance
         */
        static @NotNull Line ofSentence(@NotNull TriggerSentence sentence, @Nullable Boolean actions, int index) {
            return new Line(Kind.SENTENCE, sentence.getText(), sentence, actions, index);
        }

        /**
         * Creates a {@link Line} instance of a link that adds a condition or an action.
         *
         * @param text    the text of the link
         * @param actions {@code true} to add an action, {@code false} a condition
         * @return the created {@link Line} instance
         */
        static @NotNull Line ofAdd(@NotNull String text, boolean actions) {
            return new Line(Kind.ADD, text, null, actions, -1);
        }


        private final @NotNull Kind kind;
        private final @NotNull String text;
        private final @Nullable TriggerSentence sentence;
        private final @Nullable Boolean actions;
        private final int index;

        private Line(@NotNull Kind kind, @NotNull String text, @Nullable TriggerSentence sentence, @Nullable Boolean actions, int index) {
            this.kind     = kind;
            this.text     = text;
            this.sentence = sentence;
            this.actions  = actions;
            this.index    = index;
        }


        /**
         * @return the position of the part, or the number of a line of the whole trigger
         */
        int getIndex() {
            return this.index;
        }


        /**
         * @return {@code true} for an action, {@code false} for a condition, {@code null} for a line of the whole trigger
         */
        @Nullable Boolean findActions() {
            return this.actions;
        }

        private boolean isPart() {
            return this.kind == Kind.SENTENCE && this.actions != null;
        }
    }

    /**
     * Takes what the person does in the view.
     */
    interface Listener {
        /**
         * Reports a click on a value link.
         *
         * @param line   the line of the link
         * @param field  the field of the link
         * @param left   the left edge of the link on the surface
         * @param bottom the bottom edge of the link on the surface
         */
        void onLink(@NotNull Line line, @NotNull TriggerField field, float left, float bottom);

        /**
         * Reports a click on a link that adds a condition or an action.
         *
         * @param actions {@code true} to add an action, {@code false} a condition
         * @param left    the left edge of the link on the surface
         * @param bottom  the bottom edge of the link on the surface
         */
        void onAdd(boolean actions, float left, float bottom);

        /**
         * Reports a click on a button of a condition or action line.
         *
         * @param actions {@code true} for an action, {@code false} for a condition
         * @param index   the position of the part
         * @param command what the button does
         */
        void onCommand(boolean actions, int index, @NotNull Command command);
    }

    /**
     * Holds a word or a link of a line before it is placed.
     */
    private static final class Atom {
        private final @NotNull String text;
        private final @Nullable TriggerField field;
        private final boolean extra;
        private final boolean spaceBefore;

        private boolean endsWithSpace;

        private Atom(@NotNull String text, @Nullable TriggerField field, boolean extra, boolean spaceBefore) {
            this.text        = text;
            this.field       = field;
            this.extra       = extra;
            this.spaceBefore = spaceBefore;

            this.endsWithSpace = false;
        }
    }

    /**
     * Holds a placed word or link, in the coordinates of the content.
     */
    private static final class Placed {
        private final @NotNull Line line;
        private final @NotNull String text;
        private final @Nullable TriggerField field;
        private final boolean extra;
        private final float x;
        private final float y;
        private final float width;
        private final float height;

        private Placed(@NotNull Line line, @NotNull Atom atom, float x, float y, float width, float height) {
            this.line   = line;
            this.text   = atom.text;
            this.field  = atom.field;
            this.extra  = atom.extra;
            this.x      = x;
            this.y      = y;
            this.width  = width;
            this.height = height;
        }


        private boolean contains(float pointX, float pointY, float reach) {
            return (this.field != null || this.line.kind == Kind.ADD) && pointX >= this.x - reach && pointX < this.x + this.width + reach &&
                   pointY >= this.y && pointY < this.y + this.height;
        }
    }

    /**
     * Holds where a line stands, in the coordinates of the content.
     */
    private static final class PlacedLine {
        private final @NotNull Line line;
        private final float top;
        private final float height;

        private PlacedLine(@NotNull Line line, float top, float height) {
            this.line   = line;
            this.top    = top;
            this.height = height;
        }
    }

    /**
     * Splits a line into atoms: each link, and each word of its plain text; then joins atoms without a space between them into groups.
     */
    private static @NotNull List<@NotNull List<@NotNull Atom>> toGroups(@NotNull Line line) {
        List<Atom> atoms = new ArrayList<>();
        TriggerSentence sentence = line.sentence;

        if (sentence == null) {
            addWords(atoms, line.kind == Kind.ADD ? "+ " + line.text : line.text);
        } else {
            for (TriggerSentence.Piece piece : sentence.getPieces()) {
                if (piece.isExtra()) {
                    atoms.add(new Atom("+" + piece.getText(), piece.findField(), true, true));
                } else if (piece.isLink()) {
                    addLinkWords(atoms, piece.getText(), piece.findField());
                } else {
                    addWords(atoms, piece.getText());
                }
            }
        }

        List<List<Atom>> groups = new ArrayList<>();

        for (Atom atom : atoms) {
            if (atom.text.isEmpty()) {
                continue;
            }

            if (groups.isEmpty() || atom.spaceBefore) {
                groups.add(new ArrayList<>());
            }

            groups.getLast().add(atom);
        }

        return groups;
    }

    /**
     * Adds the words of a link, each a link to the same field, so that a long value wraps; the first word follows the text before it as it
     * stands.
     */
    private static void addLinkWords(@NotNull List<@NotNull Atom> atoms, @NotNull String text, @Nullable TriggerField field) {
        String[] words = text.split(" ", -1);
        boolean spaceBefore = atoms.isEmpty() || atoms.getLast().endsWithSpace;

        for (int index = 0; index < words.length; index++) {
            Atom atom = new Atom(index < words.length - 1 ? words[index] + " " : words[index], field, false, spaceBefore);

            atoms.add(atom);
            spaceBefore = index < words.length - 1;
        }
    }

    private static void addWords(@NotNull List<@NotNull Atom> atoms, @NotNull String text) {
        int start = 0;
        boolean spaceBefore = atoms.isEmpty() || atoms.getLast().endsWithSpace;

        while (start < text.length()) {
            if (text.charAt(start) == ' ') {
                spaceBefore = true;
                start++;

                if (!atoms.isEmpty()) {
                    atoms.getLast().endsWithSpace = true;
                }

                continue;
            }

            int end = text.indexOf(' ', start);
            String word = end < 0 ? text.substring(start) : text.substring(start, end);
            Atom atom = new Atom(word, null, false, spaceBefore);

            atom.endsWithSpace = end >= 0;
            atoms.add(atom);

            spaceBefore = false;
            start       = end < 0 ? text.length() : end;
        }
    }


    private final @NotNull Listener listener;
    private final @NotNull VerticalScroll scroll;
    private final @NotNull List<@NotNull Placed> placed;
    private final @NotNull List<@NotNull PlacedLine> placedLines;

    private @NotNull List<@NotNull Line> lines;
    private @NotNull String emptyText;

    private float laidWidth;

    private float pointerX;
    private float pointerY;

    /**
     * Creates an empty {@link SentenceView} instance.
     *
     * @param skin     the skin
     * @param listener takes what the person does
     */
    SentenceView(@NotNull EditorSkin skin, @NotNull Listener listener) {
        super(skin);

        this.listener    = listener;
        this.scroll      = new VerticalScroll();
        this.placed      = new ArrayList<>();
        this.placedLines = new ArrayList<>();

        this.lines     = List.of();
        this.emptyText = "";

        this.laidWidth = -1;

        this.pointerX = -1;
        this.pointerY = -1;
    }


    /**
     * Sets the lines, keeping the scroll position when the count of lines stays.
     *
     * @param lines the lines
     */
    void setLines(@NotNull List<@NotNull Line> lines) {
        boolean same = lines.size() == this.lines.size();

        this.lines     = List.copyOf(lines);
        this.laidWidth = -1;

        if (!same) {
            this.scroll.setSizes(0, 0);
        }
    }

    /**
     * Sets the text shown while there are no lines.
     *
     * @param emptyText the text
     */
    void setEmptyText(@NotNull String emptyText) {
        this.emptyText = emptyText;
    }

    /**
     * @return {@code true} always: the view takes presses on its links and buttons
     */
    @Override
    public boolean isPressable() {
        return true;
    }


    /**
     * Called after the bounds changed: the lines are laid out again before their next use.
     */
    @Override
    protected void onBoundsChanged() {
        this.laidWidth = -1;
    }

    /**
     * Called when the pointer moves over the widget while it is hovered and holds no press.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     */
    @Override
    protected void onPointerMoved(float x, float y) {
        this.pointerX = x;
        this.pointerY = y;
    }

    /**
     * Takes wheel steps while the widget is hovered or focused: scrolls the lines.
     *
     * @param steps the steps, positive toward the end
     * @return {@code true} always: the view uses every step
     */
    @Override
    public boolean handleWheel(int steps) {
        this.layOut();
        this.scroll.scrollBy(steps * WHEEL_ROWS * this.getSkin().getRowHeight());

        return true;
    }

    /**
     * Called when a left press goes to the widget: reports the button or the link under it to the listener.
     *
     * @param x the x relative to the widget
     * @param y the y relative to the widget
     * @return {@code false} always: the layer reports nothing
     */
    @Override
    protected boolean onPressed(float x, float y) {
        this.layOut();

        float contentY = y + this.scroll.getOffset();
        UiLayer layer = this.findLayer();
        float originX = (layer != null ? layer.getX() : 0) + this.getLeft();
        float originY = (layer != null ? layer.getY() : 0) + this.getTop() - this.scroll.getOffset();

        for (PlacedLine line : this.placedLines) {
            if (line.line.isPart() && contentY >= line.top && contentY < line.top + line.height) {
                Command command = this.findCommand(line, x, contentY);

                if (command != null) {
                    this.listener.onCommand(Boolean.TRUE.equals(line.line.findActions()), line.line.getIndex(), command);

                    return false;
                }
            }
        }

        for (Placed atom : this.placed) {
            if (atom.contains(x, contentY, this.getSkin().of(LINK_REACH))) {
                if (atom.line.kind == Kind.ADD) {
                    this.listener.onAdd(Boolean.TRUE.equals(atom.line.findActions()), originX + atom.x, originY + atom.y + atom.height);
                } else if (atom.field != null) {
                    this.listener.onLink(atom.line, atom.field, originX + atom.x, originY + atom.y + atom.height);
                }

                return false;
            }
        }

        return false;
    }

    /**
     * Called when the press of the widget is released, on the widget or elsewhere. The widget no longer holds the press ({@link #isPressed}).
     *
     * @param x      the x relative to the widget
     * @param y      the y relative to the widget
     * @param inside {@code true} if the release lies on the widget (a press there would go to it), {@code false} if it lies elsewhere
     * @return {@code true} if a release on the widget activates it (the layer reports it), {@code false} otherwise
     */
    @Override
    protected boolean onReleased(float x, float y, boolean inside) {
        return false;
    }

    private @Nullable Command findCommand(@NotNull PlacedLine line, float x, float contentY) {
        EditorSkin skin = this.getSkin();
        float size = skin.getRowHeight();
        float right = this.getTextRight() + skin.getGap();
        float top = line.top;

        if (contentY >= top + size) {
            return null;
        }

        for (int index = 0; index < Command.values().length; index++) {
            float left = right + index * size;

            if (x >= left && x < left + size) {
                return Command.values()[index];
            }
        }

        return null;
    }

    private float getTextRight() {
        EditorSkin skin = this.getSkin();

        return this.getWidth() - skin.getPadding() - skin.getScrollBar() - Command.values().length * skin.getRowHeight() - skin.getGap();
    }

    /**
     * Places the words and links of every line in rows that fit the width.
     */
    private void layOut() {
        if (this.laidWidth == this.getWidth()) {
            return;
        }

        EditorSkin skin = this.getSkin();
        float rowHeight = skin.getRowHeight();
        float padding = skin.getPadding();
        float top = padding;

        this.placed.clear();
        this.placedLines.clear();

        for (Line line : this.lines) {
            if (line.kind == Kind.HEADING && !this.placedLines.isEmpty()) {
                top += skin.of(HEADING_GAP);
            }

            float left = padding + (line.kind == Kind.HEADING ? 0 : skin.of(INDENT)) + (line.kind == Kind.PROBLEM ? skin.of(INDENT) : 0);
            float right = line.kind == Kind.HEADING ? this.getWidth() - padding - skin.getScrollBar() : this.getTextRight();
            int rows = this.placeLine(line, left, right, top, rowHeight);
            float height = rows * rowHeight;

            this.placedLines.add(new PlacedLine(line, top, height));
            top += height + skin.of(LINE_GAP);
        }

        this.laidWidth = this.getWidth();
        this.scroll.setSizes(top + padding, this.getHeight());
    }

    /**
     * Places the atoms of a line, each group of atoms without a space between them in one row.
     *
     * @return the rows the line takes
     */
    private int placeLine(@NotNull Line line, float left, float right, float top, float rowHeight) {
        EditorSkin skin = this.getSkin();
        List<List<Atom>> groups = toGroups(line);
        float space = skin.measure(" ");
        float x = left;
        int row = 0;
        boolean spaced = false;

        for (List<Atom> group : groups) {
            float width = 0;

            for (Atom atom : group) {
                width += skin.measure(atom.text);
            }

            float before = x > left && group.getFirst().spaceBefore && !spaced ? space : 0;

            if (x > left && x + before + width > right) {
                row++;
                x      = left;
                before = 0;
            }

            x += before;

            for (Atom atom : group) {
                float atomWidth = Math.min(skin.measure(atom.text), Math.max(0, right - x));

                this.placed.add(new Placed(line, atom, x, top + row * rowHeight, atomWidth, rowHeight));
                x += atomWidth;
                spaced = atom.text.endsWith(" ");
            }
        }

        return row + 1;
    }

    /**
     * Draws the widget itself, without its children: the lines, or the empty text without lines.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        EditorSkin skin = this.getSkin();
        float width = this.getWidth();
        float height = this.getHeight();

        this.layOut();
        canvas.fillRectangle(x, y, width, height, EditorSkin.PANEL);

        if (this.lines.isEmpty()) {
            skin.drawCenteredText(canvas, this.emptyText, x, y, width, height, EditorSkin.TEXT_MUTED);

            return;
        }

        float offset = this.scroll.getOffset();
        boolean hovered = this.isHovered();
        float pointerContentY = this.pointerY + offset;

        try (CanvasState ignored = canvas.save()) {
            canvas.setClip(Math.round(x), Math.round(y), Math.round(width), Math.round(height));

            for (PlacedLine line : this.placedLines) {
                this.drawLineBack(canvas, line, x, y - offset, hovered && pointerContentY >= line.top && pointerContentY < line.top + line.height);
            }

            for (Placed atom : this.placed) {
                boolean over = hovered && atom.contains(this.pointerX, pointerContentY, skin.of(LINK_REACH));

                this.drawAtom(canvas, atom, x, y - offset, over);
            }
        }

        this.scroll.draw(canvas, skin, x + width, y);
    }

    private void drawLineBack(@NotNull Canvas canvas, @NotNull PlacedLine line, float x, float y, boolean hovered) {
        EditorSkin skin = this.getSkin();
        float top = y + line.top;

        if (line.line.kind == Kind.HEADING) {
            skin.drawLineAcross(canvas, x + skin.getPadding(), top + line.height - skin.getLine(), this.getWidth() - 2 * skin.getPadding());

            return;
        }

        if (line.line.kind == Kind.PROBLEM) {
            float size = Math.min(skin.getIconSize(), skin.getRowHeight()) * ICON_SHARE;
            float left = x + skin.getPadding() + skin.of(INDENT);

            skin.drawIcon(canvas, "warning", left, top + (skin.getRowHeight() - size) / 2, size, EditorSkin.DANGER);

            return;
        }

        if (!line.line.isPart() || !hovered) {
            return;
        }

        canvas.fillRectangle(x + skin.getLine(), top - skin.of(HOVER_REACH), this.getWidth() - 2 * skin.getLine(),
                             line.height + skin.of(HOVER_EXTRA_HEIGHT), EditorSkin.HOVER);

        float size = skin.getRowHeight();
        float icon = Math.min(skin.getIconSize(), size - ICON_SPACE) * ICON_SHARE;
        float left = x + this.getTextRight() + skin.getGap();

        for (Command command : Command.values()) {
            boolean over = this.pointerX >= left - x && this.pointerX < left - x + size && this.pointerY + this.scroll.getOffset() < line.top + size;
            int color = over ? EditorSkin.ACCENT : EditorSkin.TEXT_SECONDARY;

            skin.drawIcon(canvas, command.icon, left + (size - icon) / 2, top + (size - icon) / 2, icon, color);
            left += size;
        }
    }

    private void drawAtom(@NotNull Canvas canvas, @NotNull Placed atom, float x, float y, boolean over) {
        EditorSkin skin = this.getSkin();
        Kind kind = atom.line.kind;
        int color = switch (kind) {
            case HEADING -> EditorSkin.TEXT_SECONDARY;
            case NOTE -> EditorSkin.TEXT_MUTED;
            case PROBLEM -> EditorSkin.DANGER;
            case ADD -> over ? EditorSkin.ACCENT : EditorSkin.TEXT_SECONDARY;
            case SENTENCE -> atom.field == null ? EditorSkin.TEXT : atom.extra ? over ? EditorSkin.ACCENT : EditorSkin.TEXT_MUTED : EditorSkin.ACCENT;
        };
        float left = x + atom.x;
        float top = y + atom.y;

        if (kind == Kind.PROBLEM) {
            left += Math.min(skin.getIconSize(), skin.getRowHeight()) * ICON_SHARE + skin.getGap();
        }

        skin.drawText(canvas, atom.text, left, top, atom.width + skin.of(TEXT_SPACE), atom.height, color);

        if (atom.field != null && !atom.extra || kind == Kind.ADD && over) {
            int underline = over ? EditorSkin.ACCENT : EditorSkin.ACCENT_FILL;
            float baseline = top + (atom.height + skin.getFont().getLineHeight()) / 2;

            canvas.fillRectangle(left, Math.round(baseline), atom.width, skin.getLine(), underline);
        }
    }
}
