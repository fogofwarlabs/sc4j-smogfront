package org.fogofwarlabs.sc4j.smogfront.editor;

import org.fogofwarlabs.sc4j.base.text.TextCatalog;
import org.fogofwarlabs.sc4j.base.text.TextTable;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * Reads the texts of the map editor in the language of a locale from the editor's translation table ({@link EditorText}): the names of the
 * tools and buttons, the messages, and the names of the tilesets, the grounds of each tileset and the decal pictures.
 * <p>
 * A tileset's name has the key {@code tileset_<tileset>}, a ground's {@code ground_<tileset>_<position>} with the position of its code among
 * {@value #GROUND_ORDER}, lowest first, and a decal picture's {@code decal_<name>} with the picture's name without its folder and number, the
 * number shown after it.
 */
public final class EditorTexts {
    /**
     * The ground codes of the tilesets, lowest first.
     */
    public static final @NotNull String GROUND_ORDER = ".prhm~";

    private static final @NotNull TextCatalog CATALOG = new TextCatalog("smogfront.text.editor", EditorTexts.class.getClassLoader());

    private static final @NotNull String TILESET_PREFIX = "tileset_";
    private static final @NotNull String GROUND_PREFIX = "ground_";
    private static final @NotNull String DECAL_PREFIX = "decal_";
    private static final char KEY_SEPARATOR = '_';
    private static final char FOLDER_SEPARATOR = '/';
    private static final char WORD_SEPARATOR = '-';

    /**
     * Creates an {@link EditorTexts} instance with the texts of the language of a locale, English for a language the game has no texts in.
     *
     * @param locale the locale
     * @return the created {@link EditorTexts} instance
     */
    public static @NotNull EditorTexts of(@NotNull Locale locale) {
        return new EditorTexts(new TextTable<>(CATALOG, EditorText.class, locale));
    }

    private final @NotNull TextTable<EditorText> texts;

    private EditorTexts(@NotNull TextTable<EditorText> texts) {
        this.texts = texts;
    }

    /**
     * Returns a text.
     *
     * @param text the text
     * @return the text in the language
     */
    public @NotNull String get(@NotNull EditorText text) {
        return this.texts.get(text);
    }

    /**
     * Returns a text with its placeholders filled.
     *
     * @param text   the text
     * @param values the values of the placeholders in order
     * @return the filled text in the language
     */
    public @NotNull String format(@NotNull EditorText text, @NotNull Object @NotNull ... values) {
        return this.texts.format(text, values);
    }

    /**
     * Returns the name of a tileset.
     *
     * @param tileset the name of the tileset graphics
     * @return the shown name, or the tileset's own name if the table has none
     */
    public @NotNull String getTilesetName(@NotNull String tileset) {
        return this.find(TILESET_PREFIX + tileset, tileset);
    }

    /**
     * Returns the name of a ground of a tileset.
     *
     * @param tileset the name of the tileset graphics
     * @param ground  the ground code
     * @return the shown name, or the code if the table has none
     */
    public @NotNull String getGroundName(@NotNull String tileset, char ground) {
        return this.find(GROUND_PREFIX + tileset + KEY_SEPARATOR + GROUND_ORDER.indexOf(ground), String.valueOf(ground));
    }

    /**
     * Returns the name of a decal picture: the name of its kind and its number, such as {@code Crater 2} for {@code decals/crater-2}.
     *
     * @param picture the key name of the picture
     * @return the shown name, or the picture's name if the table has none
     */
    public @NotNull String getDecalName(@NotNull String picture) {
        String name = picture.substring(picture.lastIndexOf(FOLDER_SEPARATOR) + 1);
        int numberStart = name.lastIndexOf(WORD_SEPARATOR);
        boolean numbered = numberStart > 0 && name.substring(numberStart + 1).chars().allMatch(Character::isDigit);
        String kind = numbered ? name.substring(0, numberStart) : name;
        String shown = this.find(DECAL_PREFIX + kind.replace(WORD_SEPARATOR, KEY_SEPARATOR), name);

        return numbered ? shown + ' ' + name.substring(numberStart + 1) : shown;
    }

    private @NotNull String find(@NotNull String key, @NotNull String fallback) {
        String text = CATALOG.find(key, this.texts.getLocale());

        return text != null ? text : fallback;
    }
}
