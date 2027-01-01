package org.fogofwarlabs.sc4j.smogfront.client.text;

import org.fogofwarlabs.sc4j.base.text.TextCatalog;
import org.fogofwarlabs.sc4j.base.text.TextTable;
import org.fogofwarlabs.sc4j.engine.content.type.ContentType;
import org.fogofwarlabs.sc4j.engine.content.type.OrderType;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.mod.ModContext;
import org.fogofwarlabs.sc4j.manifest.text.LocalizedText;
import org.fogofwarlabs.sc4j.smogfront.content.HudProperties;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gives every text the player sees in the current language of the run, the game's one translation table: the texts of the screens
 * ({@link GameText}), the shown names and lines of the content and the names of the maps.
 * <p>
 * The table is the properties files {@code smogfront/text/texts.properties} (English) and {@code texts_<tag>.properties} of every other
 * language, UTF-8; a text a language does not have is taken from the English file. The texts of the content (the name, the tip, the text of a
 * running order and the help line of a type) are written in English in the content file, and in another language under the key
 * {@code content.<kind>.<id>.<field>}, such as {@code content.units.tender.name}. A translated line writes the numbers of the English line as
 * {@code {#0}}, {@code {#1}}, ... in their English order, so that the numbers stay those of the content; a line whose English numbers do not
 * match its marks shows in English. A map's name is written in its map file, and in another
 * language under {@code map.<name>}, the English name in lowercase with dashes for spaces.
 * <p>
 * The language is that of the current locale of the run's context ({@link ModContext#getLocale}) and changes with it; a screen reads its
 * texts again when it is built.
 */
public final class GameTexts {
    private static final @NotNull TextCatalog CATALOG = new TextCatalog("smogfront.text.texts", GameTexts.class.getClassLoader());

    private static final @NotNull String CONTENT_PREFIX = "content.";
    private static final @NotNull String MAP_PREFIX = "map.";
    private static final char KEY_SEPARATOR = '.';
    private static final char WORD_SEPARATOR = '-';

    private static final @NotNull String NAME_FIELD = "name";
    private static final @NotNull String TIP_FIELD = "tip";
    private static final @NotNull String TEXT_FIELD = "text";
    private static final @NotNull String HELP_FIELD = "help";

    private static final @NotNull Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final @NotNull Pattern NUMBER_MARK = Pattern.compile("\\{#(\\d+)}");

    /**
     * Creates the text of a setting in every language of the game, for a settings schema.
     *
     * @param text the text
     * @return the created {@link LocalizedText} instance
     */
    public static @NotNull LocalizedText localize(@NotNull GameText text) {
        Map<String, String> texts = new LinkedHashMap<>();

        for (GameLanguage language : GameLanguage.values()) {
            texts.put(language.getTag(), CATALOG.get(text, language.getLocale()));
        }

        return LocalizedText.of(texts);
    }

    private static @NotNull String fillNumbers(@NotNull String translated, @NotNull String english) {
        List<String> numbers = NUMBER.matcher(english).results().map(MatchResult::group).toList();
        Matcher marks = NUMBER_MARK.matcher(translated);
        StringBuilder filled = new StringBuilder();
        int markCount = 0;

        while (marks.find()) {
            int index = Integer.parseInt(marks.group(1));

            if (index >= numbers.size()) {
                return english;
            }

            marks.appendReplacement(filled, Matcher.quoteReplacement(numbers.get(index)));
            markCount++;
        }

        marks.appendTail(filled);

        return markCount == numbers.size() ? filled.toString() : english;
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull TextTable<GameText> texts;

    /**
     * Creates a {@link GameTexts} instance that follows the current locale of a run's context.
     *
     * @param content the game's content, which holds the English texts of the content
     * @param context the context of the run
     * @throws MissingResourceException if the table lacks a text of {@link GameText}
     */
    public GameTexts(@NotNull SmogfrontContent content, @NotNull ModContext context) {
        this.content = content;
        this.texts   = new TextTable<>(CATALOG, GameText.class, context::getLocale);
    }

    /**
     * @return the language of the texts
     */
    public @NotNull GameLanguage getLanguage() {
        return GameLanguage.of(this.texts.getLocale());
    }

    /**
     * Returns a text of the screens.
     *
     * @param text the text
     * @return the text in the language
     */
    public @NotNull String get(@NotNull GameText text) {
        return this.texts.get(text);
    }

    /**
     * Returns texts of the screens.
     *
     * @param texts the texts
     * @return the texts in the language, in the same order
     */
    public @NotNull List<@NotNull String> getAll(@NotNull List<@NotNull GameText> texts) {
        return this.texts.getAll(texts);
    }

    /**
     * Returns a text of the screens with its {@code {0}}, {@code {1}}, ... placeholders replaced by values in order.
     *
     * @param text   the text
     * @param values the values
     * @return the text in the language
     */
    public @NotNull String format(@NotNull GameText text, @NotNull Object @NotNull ... values) {
        return this.texts.format(text, values);
    }

    /**
     * Returns the shown name of a content type: its name in the table, else its name in the content ({@link SmogfrontContent#getName}).
     *
     * @param type the content type
     * @return the name
     */
    public @NotNull String getName(@NotNull ContentType type) {
        String translated = this.findContentText(type, NAME_FIELD);

        return translated != null ? translated : this.content.getName(type);
    }

    /**
     * Returns the line the tooltip of the command button of a unit type, an order type, a tech or an upgrade shows
     * ({@link HudProperties#getTip()}).
     *
     * @param type the content type
     * @return the line, empty for a type without line
     */
    public @NotNull String getTip(@NotNull ContentType type) {
        HudProperties properties = HudProperties.find(type);
        String tip = properties != null ? this.content.findValue(type, properties.getTip()) : null;

        return tip != null ? this.translateContentText(type, TIP_FIELD, tip) : "";
    }

    /**
     * Finds the text of a running order ({@link HudProperties#TEXT}).
     *
     * @param order the order type
     * @return the text, or {@code null} for an order without text
     */
    public @Nullable String findRunningText(@NotNull OrderType order) {
        String text = this.content.findValue(order, HudProperties.TEXT);

        return text != null ? this.translateContentText(order, TEXT_FIELD, text) : null;
    }

    /**
     * Finds the help line of a unit type ({@link HudProperties#HELP}).
     *
     * @param type the unit type
     * @return the line, or {@code null} for a type without line
     */
    public @Nullable String findHelp(@NotNull UnitType type) {
        String help = this.content.findValue(type, HudProperties.HELP);

        return help != null ? this.translateContentText(type, HELP_FIELD, help) : null;
    }

    /**
     * Returns the shown name of a unit tag.
     *
     * @param name the name of the tag's content id
     * @return the name in the table, else the name of the content id with a capital first letter
     */
    public @NotNull String getTagName(@NotNull String name) {
        String key = CONTENT_PREFIX + UnitTag.KIND.getName() + KEY_SEPARATOR + name + KEY_SEPARATOR + NAME_FIELD;
        String translated = this.findText(key);

        if (translated != null) {
            return translated;
        }

        return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
    }

    /**
     * Returns the shown name of a map.
     *
     * @param name the name of the map in its map file
     * @return the name in the table, else the name of the map file
     */
    public @NotNull String getMapName(@NotNull String name) {
        String key = MAP_PREFIX + name.strip().toLowerCase(Locale.ROOT).replace(' ', WORD_SEPARATOR);
        String translated = this.findText(key);

        return translated != null ? translated : name;
    }

    private @NotNull String translateContentText(@NotNull ContentType type, @NotNull String field, @NotNull String english) {
        String translated = english.isEmpty() ? null : this.findContentText(type, field);

        return translated != null ? fillNumbers(translated, english) : english;
    }

    private @Nullable String findContentText(@NotNull ContentType type, @NotNull String field) {
        return this.findText(CONTENT_PREFIX + type.getKind().getName() + KEY_SEPARATOR + type.getId().getName() + KEY_SEPARATOR + field);
    }

    private @Nullable String findText(@NotNull String key) {
        return CATALOG.find(key, this.texts.getLocale());
    }
}
