package org.fogofwarlabs.sc4j.smogfront.trigger.map;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.engine.map.format.json.JsonTriggerFieldReader;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerUnitFilter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Reads the fields of one condition or action object of a custom map file: the engine fields ({@link #getEngineFields()}) and the fields
 * of custom maps: named units, texts, pictures, choices, flags and timers.
 */
public final class CustomTriggerFields {
    private final @NotNull JsonTriggerFieldReader fields;
    private final @Nullable CustomMapData data;

    /**
     * Creates a {@link CustomTriggerFields} instance.
     *
     * @param fields the engine fields of the object, with the declarations of the map ({@link CustomMapData})
     */
    public CustomTriggerFields(@NotNull JsonTriggerFieldReader fields) {
        this.fields = fields;
        this.data   = fields.findMapData(CustomMapData.KEY);
    }

    /**
     * @return the engine fields of the object: players, content types, locations, variables, comparisons, operations, numbers, texts and unit filters
     */
    public @NotNull JsonTriggerFieldReader getEngineFields() {
        return this.fields;
    }

    /**
     * @return the condition or action object
     */
    public @NotNull JsonObjectReader getObject() {
        return this.fields.getObject();
    }

    /**
     * Reads a player operand whose missing field does not name the player whose triggers run.
     *
     * @param field         the field
     * @param defaultPlayer the players of a missing field
     * @return the players
     * @throws IOException if the field names no players
     */
    public @NotNull PlayerSelector getPlayer(@NotNull String field, @NotNull PlayerSelector defaultPlayer) throws IOException {
        return this.getObject().has(field) ? this.fields.getPlayer(field) : defaultPlayer;
    }

    /**
     * Reads the unit filter of a condition whose missing player field does not name the player whose triggers run.
     *
     * @param defaultPlayer the players of a missing player field
     * @return the unit filter
     * @throws IOException if a field of the filter is invalid
     */
    public @NotNull TriggerUnitFilter getUnitFilter(@NotNull PlayerSelector defaultPlayer) throws IOException {
        TriggerUnitFilter filter = this.fields.getUnitFilter();

        return new TriggerUnitFilter(this.getPlayer("player", defaultPlayer), filter.findUnitType(), filter.findUnitTag(), filter.findRegion());
    }

    /**
     * Reads the name of a named unit the map declares.
     *
     * @param field the field
     * @return the named unit
     * @throws IOException if the field is missing or names no named unit of the map
     */
    public @NotNull NamedUnit requireNamedUnit(@NotNull String field) throws IOException {
        NamedUnit unit = this.findNamedUnit(field);

        if (unit == null) {
            throw Exceptions.newIOException("{0}: missing unit name.", this.getObject().getLocation(field));
        }

        return unit;
    }

    /**
     * Reads the name of a named unit the map declares, if the field is present.
     *
     * @param field the field
     * @return the named unit, or {@code null} if the field is missing
     * @throws IOException if the field names no named unit of the map
     */
    public @Nullable NamedUnit findNamedUnit(@NotNull String field) throws IOException {
        String name = this.getObject().findText(field);

        if (name == null) {
            return null;
        }

        NamedUnit unit = this.data != null ? this.data.findNamedUnit(name) : null;

        if (unit == null) {
            throw Exceptions.newIOException("{0}: unknown unit name {1}.", this.getObject().getLocation(field), name);
        }

        return unit;
    }

    /**
     * Reads a text.
     *
     * @param field the field
     * @return the text
     * @throws IOException if the field is missing, holds no text or names a text the map does not declare
     */
    public @NotNull MapText requireText(@NotNull String field) throws IOException {
        MapText text = this.findText(field);

        if (text == null) {
            throw Exceptions.newIOException("{0}: missing text.", this.getObject().getLocation(field));
        }

        return text;
    }

    /**
     * Reads a text, if the field is present.
     *
     * @param field the field
     * @return the text, or {@code null} if the field is missing
     * @throws IOException if the field holds no text or names a text the map does not declare
     */
    public @Nullable MapText findText(@NotNull String field) throws IOException {
        Object value = this.getObject().get(field);

        return value != null ? MapTextUtils.read(value, this.getObject().getLocation(field), this::findDeclaredText) : null;
    }

    private @Nullable MapText findDeclaredText(@NotNull String key) {
        return this.data != null ? this.data.findText(key) : null;
    }

    /**
     * Reads the resource key of a picture of the pack, if the field is present.
     *
     * @param field the field
     * @return the key, or {@code null} if the field is missing
     * @throws IOException if the field holds no key
     */
    public @Nullable ResourceKey findPicture(@NotNull String field) throws IOException {
        return CustomMapFormat.readPicture(this.getObject().has(field) ? this.getObject().getText(field) : null, this.getObject().getLocation(field));
    }

    /**
     * Reads one of the names of a choice field.
     *
     * @param field   the field
     * @param choices the names the field takes, the first one for a missing field
     * @return the position of the name among the choices
     * @throws IOException if the field holds another name
     */
    public int getChoice(@NotNull String field, @NotNull String @NotNull ... choices) throws IOException {
        String name = this.getObject().findText(field);

        if (name == null) {
            return 0;
        }

        for (int index = 0; index < choices.length; index++) {
            if (choices[index].equals(name)) {
                return index;
            }
        }

        throw Exceptions.newIOException("{0}: unknown {1} {2}.", this.getObject().getLocation(field), field, name);
    }

    /**
     * Reads a flag.
     *
     * @param field        the field
     * @param defaultValue the value of a missing field
     * @return {@code true} if the flag is set, {@code false} otherwise
     * @throws IOException if the field holds no flag
     */
    public boolean getBoolean(@NotNull String field, boolean defaultValue) throws IOException {
        return this.getObject().getBoolean(field, defaultValue);
    }

    /**
     * Reads a trigger timer index.
     *
     * @param field the field
     * @return the timer index, {@code 0} for a missing field
     * @throws IOException if the field holds a negative index
     */
    public int getTimer(@NotNull String field) throws IOException {
        int timer = this.fields.getInt(field, 0);

        if (timer < 0) {
            throw Exceptions.newIOException("{0}: no timer {1}.", this.getObject().getLocation(field), timer);
        }

        return timer;
    }
}
