package org.fogofwarlabs.sc4j.smogfront.editor.trigger;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentSchema;
import org.fogofwarlabs.sc4j.engine.content.type.ContentId;
import org.fogofwarlabs.sc4j.engine.content.type.ContentKind;
import org.fogofwarlabs.sc4j.engine.content.type.ContentType;
import org.fogofwarlabs.sc4j.engine.content.type.DataKey;
import org.fogofwarlabs.sc4j.engine.map.MapDataView;
import org.fogofwarlabs.sc4j.engine.map.format.json.*;
import org.fogofwarlabs.sc4j.smogfront.editor.EditorMap;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;

/**
 * Finds the problems of conditions, actions and triggers while they are edited. A condition or an action is read by the reader of its type as
 * the game reads it, against the declarations and locations of the edited map; a failure becomes a problem of the field the reader names, with
 * a message in the language of the window. A slot after the neutral slot of the map is a problem too.
 */
public final class TriggerChecks {
    private static final @NotNull String NO_LOCATION = "";
    private static final char LOCATION_END = ':';
    private static final char LOCATION_SEPARATOR = '.';

    /**
     * The data of the edited map the reader of a condition or an action asks for: the locations and variables, and the declarations of a custom
     * map.
     */
    private static final class EditedMapData implements MapDataView {
        private final @NotNull EditorMap map;

        private EditedMapData(@NotNull EditorMap map) {
            this.map = map;
        }


        /**
         * @return the map name
         */
        @Override
        public @NotNull String getName() {
            return this.map.getName();
        }


        /**
         * Finds the data of an extension.
         *
         * @param <T> the type of the data
         * @param key the key of the extension
         * @return the data, or {@code null} if the map has none of the key
         */
        @Override
        @SuppressWarnings("unchecked")
        public <T> @Nullable T find(@NotNull DataKey<T> key) {
            CustomMapData customMap = this.map.getCustomMap();

            if (key == CustomMapData.KEY) {
                return (T) customMap;
            }

            if (key == StandardMapData.KEY) {
                return (T) new StandardMapData(this.map.getTilesetName(), this.map.getLegend(), this.map.getLocations(),
                                               customMap != null ? customMap.getVariables() : List.of(), List.of());
            }

            return null;
        }
    }


    private final @NotNull TriggerValues values;
    private final @NotNull TriggerTypeRegistry registry;
    private final @NotNull JsonTriggerTypes types;

    /**
     * Creates a {@link TriggerChecks} instance.
     *
     * @param values   the names of the values, the edited map and the texts of the window
     * @param registry the condition and action types
     */
    public TriggerChecks(@NotNull TriggerValues values, @NotNull TriggerTypeRegistry registry) {
        this.values   = values;
        this.registry = registry;
        this.types    = registry.createJsonTypes();
    }


    /**
     * Finds the problem of a condition or an action.
     *
     * @param action {@code true} for an action, {@code false} for a condition
     * @param part   the part
     * @return the problem, or {@code null} if the game reads the part
     */
    public @Nullable TriggerProblem checkPart(boolean action, @NotNull TriggerPart part) {
        TriggerTexts texts = this.values.getTexts();
        TriggerTypeDescriptor descriptor = action ? this.registry.findAction(part.getType()) : this.registry.findCondition(part.getType());

        if (descriptor == null) {
            return new TriggerProblem(null, texts.format(TriggerText.PROBLEM_TYPE, part.getType()));
        }

        for (TriggerField field : descriptor.getFields()) {
            TriggerProblem slot = this.checkSlot(field, part.findValue(field.getName()));

            if (slot != null) {
                return slot;
            }
        }

        try {
            this.read(action, part);
        } catch (IOException exception) {
            return this.toProblem(descriptor, part, exception);
        }

        return null;
    }

    /**
     * Finds the problem a new value of a field would give a condition or an action.
     *
     * @param action {@code true} for an action, {@code false} for a condition
     * @param part   the part
     * @param field  the name of the field
     * @param value  the new value in map file form, or {@code null} to take it away
     * @return the problem of that field, or {@code null} if it has none
     */
    public @Nullable TriggerProblem checkValue(boolean action, @NotNull TriggerPart part, @NotNull String field, @Nullable Object value) {
        TriggerProblem problem = this.checkPart(action, part.withValue(field, value));

        return problem != null && field.equals(problem.findField()) ? problem : null;
    }

    /**
     * Finds the problem of a trigger as a whole: no actions, or players the map does not have.
     *
     * @param trigger the trigger
     * @return the problem, or {@code null} if it has none
     */
    public @Nullable TriggerProblem checkTrigger(@NotNull EditorTrigger trigger) {
        TriggerTexts texts = this.values.getTexts();
        List<Integer> slots = trigger.getSlots();

        if (slots != null) {
            for (int slot : slots) {
                if (slot < 0 || slot > this.values.getMap().getNeutralSlot()) {
                    return new TriggerProblem(EditorTrigger.PLAYERS_FIELD, texts.format(TriggerText.PROBLEM_PLAYER, slot + 1));
                }
            }
        }

        return trigger.getActions().isEmpty() ? new TriggerProblem(null, texts.get(TriggerText.PROBLEM_NO_ACTIONS)) : null;
    }

    /**
     * Finds the problem of a player slot the reader takes but the map does not have.
     */
    private @Nullable TriggerProblem checkSlot(@NotNull TriggerField field, @Nullable Object value) {
        boolean player = field.getKind() == TriggerField.Kind.PLAYER || field.getKind() == TriggerField.Kind.VARIABLE_PLAYER;

        if (player && value instanceof Number slot && slot.longValue() > this.values.getMap().getNeutralSlot()) {
            return new TriggerProblem(field.getName(), this.values.getTexts().format(TriggerText.PROBLEM_PLAYER, slot.longValue() + 1));
        }

        return null;
    }

    private void read(boolean action, @NotNull TriggerPart part) throws IOException {
        JsonTriggerFieldReader fields = new JsonTriggerFieldReader(JsonObjectReader.of(part.toJson(), NO_LOCATION), this::resolve, this.types,
                                                                   new EditedMapData(this.values.getMap()));

        if (action) {
            JsonActionReader reader = this.types.findAction(part.getType());

            if (reader != null) {
                reader.read(fields);
            }
        } else {
            JsonConditionReader reader = this.types.findCondition(part.getType());

            if (reader != null) {
                reader.read(fields);
            }
        }
    }

    private <T extends ContentType> @NotNull T resolve(@NotNull ContentKind<T> kind, @NotNull String text, @NotNull String location) throws IOException {
        ContentSchema schema = this.values.getContent().getSchema();
        T type = null;

        try {
            type = schema.getTypes(kind).find(ContentId.parse(text));
        } catch (IllegalArgumentException exception) {
            // A text that is no content id names no type.
        }

        if (type == null) {
            throw Exceptions.newIOException("{0}: unknown {1} {2}.", location, kind, text);
        }

        return type;
    }

    /**
     * Turns a failure of the reader into a problem of the field its message starts with, else of the first required field without value, else
     * of the whole part with the reader's message.
     */
    private @NotNull TriggerProblem toProblem(@NotNull TriggerTypeDescriptor descriptor, @NotNull TriggerPart part, @NotNull IOException exception) {
        String message = exception.getMessage() != null ? exception.getMessage() : exception.toString();

        for (TriggerField field : descriptor.getFields()) {
            if (message.startsWith(field.getName() + LOCATION_END) || message.startsWith(field.getName() + LOCATION_SEPARATOR)) {
                return new TriggerProblem(field.getName(), this.describe(field, part.findValue(field.getName())));
            }
        }

        for (TriggerField field : descriptor.getFields()) {
            if (field.isRequired() && part.findValue(field.getName()) == null) {
                return new TriggerProblem(field.getName(), this.values.getTexts().get(TriggerText.PROBLEM_REQUIRED));
            }
        }

        return new TriggerProblem(null, message);
    }

    private @NotNull String describe(@NotNull TriggerField field, @Nullable Object value) {
        TriggerTexts texts = this.values.getTexts();

        if (value == null) {
            return texts.get(TriggerText.PROBLEM_REQUIRED);
        }

        Integer force = TriggerValues.findForceNumber(value);
        String shown = String.valueOf(value);

        return switch (field.getKind()) {
            case LOCATION -> texts.format(TriggerText.PROBLEM_LOCATION, shown);
            case VARIABLE -> texts.format(TriggerText.PROBLEM_VARIABLE, shown);
            case NAMED_UNIT -> texts.format(TriggerText.PROBLEM_NAMED_UNIT, shown);
            case TEXT -> shown.startsWith(MapText.KEY_PREFIX) ? texts.format(TriggerText.PROBLEM_TEXT, shown.substring(MapText.KEY_PREFIX.length()))
                                                              : texts.get(TriggerText.PROBLEM_REQUIRED);
            case PLAYER, VARIABLE_PLAYER -> force != null ? texts.format(TriggerText.PROBLEM_FORCE, force)
                                                          : texts.format(TriggerText.PROBLEM_PLAYER, shown);
            case UNIT_TYPE, UNIT_TAG, RESOURCE_KIND, SOUND, ORDER -> texts.format(TriggerText.PROBLEM_CONTENT, shown);
            case NUMBER -> texts.get(TriggerText.PROBLEM_WHOLE_NUMBER);
            case TIMER -> value instanceof Number ? texts.get(TriggerText.PROBLEM_NEGATIVE) : texts.get(TriggerText.PROBLEM_WHOLE_NUMBER);
            case COMPARISON, CHOICE, BOOLEAN -> texts.format(TriggerText.PROBLEM_CHOICE, shown);
        };
    }
}
