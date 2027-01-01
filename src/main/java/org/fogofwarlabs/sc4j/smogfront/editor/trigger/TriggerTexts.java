package org.fogofwarlabs.sc4j.smogfront.editor.trigger;

import org.fogofwarlabs.sc4j.base.text.TextCatalog;
import org.fogofwarlabs.sc4j.base.text.TextTable;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Reads the texts of the trigger window in the language of a locale from its translation table: the fixed texts ({@link TriggerText}), the
 * names of the condition and action types, their fields and choices, the groups of the types, and the sentences that show a condition or an
 * action ({@link TriggerSentences}).
 * <p>
 * The keys of a type use its map file name with underscores for dashes: {@code type_<type>} for its name and {@code sentence_<type>} for its
 * sentence, or {@code sentence_<type>_<field>_<choice>} for its sentence while a choice field holds that choice. A field's name has the key
 * {@code field_<field in lower case>}; a choice's {@code choice_<field>_<choice>}, else {@code choice_<choice>}; a group's {@code group_<group>}.
 */
public final class TriggerTexts {
    private static final @NotNull TextCatalog CATALOG = new TextCatalog("smogfront.text.triggers", TriggerTexts.class.getClassLoader());

    private static final @NotNull String TYPE_PREFIX = "type_";
    private static final @NotNull String SENTENCE_PREFIX = "sentence_";
    private static final @NotNull String FIELD_PREFIX = "field_";
    private static final @NotNull String CHOICE_PREFIX = "choice_";
    private static final @NotNull String GROUP_PREFIX = "group_";

    private static final char KEY_SEPARATOR = '_';
    private static final char WORD_SEPARATOR = '-';

    /**
     * Creates a {@link TriggerTexts} instance with the texts of the language of a locale, English for a language the game has no texts in.
     *
     * @param locale the locale
     * @return the created {@link TriggerTexts} instance
     */
    public static @NotNull TriggerTexts of(@NotNull Locale locale) {
        return new TriggerTexts(new TextTable<>(CATALOG, TriggerText.class, locale));
    }

    private static @NotNull String toKey(@NotNull String name) {
        return name.replace(WORD_SEPARATOR, KEY_SEPARATOR);
    }

    /**
     * Turns a name of a map file into words: dashes become spaces, an upper case letter inside starts a new lower case word, and the first letter
     * is in upper case.
     */
    private static @NotNull String toWords(@NotNull String name) {
        StringBuilder words = new StringBuilder(name.length() + 4);

        for (int index = 0; index < name.length(); index++) {
            char character = name.charAt(index);

            if (character == WORD_SEPARATOR || character == KEY_SEPARATOR) {
                words.append(' ');
            } else if (index > 0 && Character.isUpperCase(character)) {
                words.append(' ').append(Character.toLowerCase(character));
            } else {
                words.append(index == 0 ? Character.toUpperCase(character) : character);
            }
        }

        return words.toString();
    }


    private final @NotNull TextTable<TriggerText> texts;

    private TriggerTexts(@NotNull TextTable<TriggerText> texts) {
        this.texts = texts;
    }


    /**
     * @return the language of the texts
     */
    public @NotNull GameLanguage getLanguage() {
        return GameLanguage.of(this.texts.getLocale());
    }


    /**
     * Returns a text.
     *
     * @param text the text
     * @return the text in the language
     */
    public @NotNull String get(@NotNull TriggerText text) {
        return this.texts.get(text);
    }

    /**
     * Returns a text with its placeholders filled.
     *
     * @param text   the text
     * @param values the values of the placeholders in order
     * @return the filled text in the language
     */
    public @NotNull String format(@NotNull TriggerText text, @NotNull Object @NotNull ... values) {
        return this.texts.format(text, values);
    }

    /**
     * Returns the name of a condition or action type.
     *
     * @param type the name of the type in map files, such as {@code unit-count}
     * @return the name, or the type name in words if the table has none
     */
    public @NotNull String getTypeName(@NotNull String type) {
        return this.find(TYPE_PREFIX + toKey(type), toWords(type));
    }

    /**
     * Returns the name of a field of a condition or action.
     *
     * @param field the name of the field in map files, such as {@code unitType}
     * @return the name, or the field name in words if the table has none
     */
    public @NotNull String getFieldName(@NotNull String field) {
        return this.find(FIELD_PREFIX + field.toLowerCase(Locale.ROOT), toWords(field));
    }

    /**
     * Returns the name of a choice of a field.
     *
     * @param field  the name of the field in map files
     * @param choice the name of the choice in map files, such as {@code at-least}
     * @return the name of the field's choice, else of the choice, else the choice in words
     */
    public @NotNull String getChoiceName(@NotNull String field, @NotNull String choice) {
        String own = this.findText(CHOICE_PREFIX + field + KEY_SEPARATOR + toKey(choice));

        return own != null ? own : this.find(CHOICE_PREFIX + toKey(choice), toWords(choice));
    }

    /**
     * Returns the name of a group of types.
     *
     * @param group the group
     * @return the name
     */
    public @NotNull String getGroupName(@NotNull TriggerTypeGroup group) {
        return this.find(GROUP_PREFIX + group.name().toLowerCase(Locale.ROOT), toWords(group.name().toLowerCase(Locale.ROOT)));
    }

    /**
     * Returns the sentence template of a type, or of a type while a choice field holds a choice.
     *
     * @param type   the name of the type in map files
     * @param field  the name of the choice field, or {@code null} for the type's own sentence
     * @param choice the choice the field holds, or {@code null} for the type's own sentence
     * @return the template, or {@code null} if the table has none
     */
    public @Nullable String findSentence(@NotNull String type, @Nullable String field, @Nullable String choice) {
        if (field == null || choice == null) {
            return this.findText(SENTENCE_PREFIX + toKey(type));
        }

        return this.findText(SENTENCE_PREFIX + toKey(type) + KEY_SEPARATOR + field + KEY_SEPARATOR + toKey(choice));
    }

    private @NotNull String find(@NotNull String key, @NotNull String fallback) {
        String text = this.findText(key);

        return text != null ? text : fallback;
    }

    private @Nullable String findText(@NotNull String key) {
        return CATALOG.find(key, this.texts.getLocale());
    }
}
