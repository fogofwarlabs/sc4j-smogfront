package org.fogofwarlabs.sc4j.smogfront.editor.ui;

import org.fogofwarlabs.sc4j.engine.client.input.Key;
import org.fogofwarlabs.sc4j.engine.client.input.KeyModifier;
import org.fogofwarlabs.sc4j.engine.client.render.Canvas;
import org.fogofwarlabs.sc4j.engine.client.ui.TextInput;
import org.fogofwarlabs.sc4j.engine.client.ui.UiKey;
import org.fogofwarlabs.sc4j.engine.client.ui.UiLayer;
import org.fogofwarlabs.sc4j.engine.client.ui.model.TextEditOperation;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.Theme;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Shows a one-line text field in the editor's look, with a hint while it is empty. Each edit is reported at once ({@link #setOnEdited}); Enter
 * or leaving the field commits the text ({@link #setOnCommitted}), Enter also runs the field's action ({@link #setOnEntered}), and Escape puts
 * back the text it had when it was last set and leaves it.
 */
public final class EditorTextField extends TextInput {
    private static final float HINT_INSET = 6;
    private static final float HINT_ICON_SHARE = 0.8f;

    private final @NotNull EditorSkin skin;

    private @NotNull String hint;
    private @Nullable String icon;

    private @NotNull String committed;

    private @Nullable Consumer<@NotNull String> edited;
    private @Nullable Consumer<@NotNull String> commit;
    private @Nullable Runnable entered;

    /**
     * Creates an empty {@link EditorTextField} instance.
     *
     * @param skin          the skin
     * @param maximumLength the most characters the field takes
     */
    public EditorTextField(@NotNull EditorSkin skin, int maximumLength) {
        super(maximumLength);

        this.skin = skin;

        this.hint = "";
        this.icon = null;

        this.committed = "";

        this.edited  = null;
        this.commit  = null;
        this.entered = null;
    }


    /**
     * Sets the text the field shows while it is empty.
     *
     * @param hint the hint
     */
    public void setHint(@NotNull String hint) {
        this.hint = hint;
    }

    /**
     * Sets an icon drawn with the hint, such as {@code search}.
     *
     * @param icon the name of the icon, or {@code null} for none
     */
    public void setIcon(@Nullable String icon) {
        this.icon = icon;
    }

    /**
     * Sets what takes the text after each edit.
     *
     * @param edited takes the text
     */
    public void setOnEdited(@Nullable Consumer<@NotNull String> edited) {
        this.edited = edited;
    }

    /**
     * Sets what takes the text when it is committed.
     *
     * @param commit takes the text
     */
    public void setOnCommitted(@Nullable Consumer<@NotNull String> commit) {
        this.commit = commit;
    }

    /**
     * Sets what runs when Enter is pressed in the field, after the text is committed, such as the default button of a dialog.
     *
     * @param entered runs on Enter
     */
    public void setOnEntered(@Nullable Runnable entered) {
        this.entered = entered;
    }

    /**
     * Sets the text, moves the cursor after it and drops the selection, the composition and the undo history. Escape puts this text back.
     *
     * @param text the text
     */
    @Override
    public void setText(@NotNull String text) {
        super.setText(text);

        this.committed = text;
    }


    private void reportEdited() {
        Consumer<String> current = this.edited;

        if (current != null) {
            current.accept(this.getText());
        }
    }

    private void commitText() {
        Consumer<String> current = this.commit;
        String text = this.getText();

        if (!text.equals(this.committed)) {
            this.committed = text;

            if (current != null) {
                current.accept(text);
            }
        }
    }

    /**
     * Takes the press of a key while the widget has the focus, before the layer takes it as a {@link UiKey} ({@link #handleKey}): the keys of the
     * edit operations ({@link TextEditOperation#ofKey}).
     *
     * @param key       the pressed key
     * @param modifiers the held modifiers, a mask of {@link KeyModifier} bits
     * @return {@code true} if the widget used the press, {@code false} to let the layer handle it
     */
    @Override
    public boolean handleKeyPressed(@NotNull Key key, int modifiers) {
        boolean used = super.handleKeyPressed(key, modifiers);

        if (used) {
            this.reportEdited();
        }

        return used;
    }

    /**
     * Takes a key while the widget has the focus: Enter commits the text and runs the action of the field, Escape puts back the last set text and
     * leaves the field, and another key edits the text.
     *
     * @param key the key
     * @return {@code true} if the widget used the key, {@code false} to let the layer handle it
     */
    @Override
    public boolean handleKey(@NotNull UiKey key) {
        if (key == UiKey.ENTER) {
            Runnable current = this.entered;

            this.commitText();

            if (current != null) {
                current.run();
            }

            return true;
        }

        if (key == UiKey.ESCAPE) {
            UiLayer layer = this.findLayer();

            super.setText(this.committed);
            this.reportEdited();

            if (layer != null) {
                layer.setFocused(null);
            }

            return true;
        }

        boolean used = super.handleKey(key);

        if (used) {
            this.reportEdited();
        }

        return used;
    }

    /**
     * Takes a typed character while the widget has the focus: a printable character replaces the selection or inserts at the cursor while the
     * text has fewer code points than its limit.
     *
     * @param codePoint the character
     * @return {@code true} if the widget used the character, {@code false} to let the layer handle it
     */
    @Override
    public boolean handleCharacter(int codePoint) {
        boolean used = super.handleCharacter(codePoint);

        if (used) {
            this.reportEdited();
        }

        return used;
    }

    /**
     * Takes final composed text while the widget has the focus, as typed text in place of its composition.
     *
     * @param text the final text, possibly empty
     * @return {@code true} always: the widget took the text, as far as the rules of typing let it
     */
    @Override
    public boolean handleCompositionCommitted(@NotNull String text) {
        boolean used = super.handleCompositionCommitted(text);

        if (used) {
            this.reportEdited();
        }

        return used;
    }

    /**
     * Called when the widget loses the focus: cancels the composition it shows and commits the text.
     */
    @Override
    protected void onFocusLost() {
        super.onFocusLost();
        this.commitText();
    }

    /**
     * Draws the widget itself through the theme's {@link #SKIN}, the frame on whole pixels, and the hint with its icon while the field is empty, also
     * while it has the focus.
     *
     * @param canvas the canvas that draws
     * @param theme  the theme
     * @param x      the widget's left edge on the canvas
     * @param y      the widget's top edge on the canvas
     */
    @Override
    protected void drawWidget(@NotNull Canvas canvas, @NotNull Theme theme, float x, float y) {
        super.drawWidget(canvas, theme, x, y);
        this.skin.drawFrame(canvas, x, y, this.getWidth(), this.getHeight(), this.skin.getLine(),
                            this.isFocused() ? EditorSkin.ACCENT : EditorSkin.LINE);

        if (!this.getText().isEmpty() || this.hint.isEmpty() && this.icon == null) {
            return;
        }

        float left = x + this.skin.of(HINT_INSET);
        String current = this.icon;

        if (current != null) {
            float size = Math.min(this.skin.getIconSize(), this.getHeight() - 2) * HINT_ICON_SHARE;

            this.skin.drawIcon(canvas, current, left, y + (this.getHeight() - size) / 2, size, EditorSkin.TEXT_MUTED);
            left += size + this.skin.getGap();
        }

        this.skin.drawText(canvas, this.hint, left, y, x + this.getWidth() - left, this.getHeight(), EditorSkin.TEXT_MUTED);
    }
}
