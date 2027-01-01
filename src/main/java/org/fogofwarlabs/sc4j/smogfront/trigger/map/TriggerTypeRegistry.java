package org.fogofwarlabs.sc4j.smogfront.trigger.map;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.map.format.json.*;
import org.fogofwarlabs.sc4j.engine.trigger.PlayerSelector;
import org.fogofwarlabs.sc4j.smogfront.trigger.ForcePlayerSelector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Holds the condition and action types of custom map files: for each type its descriptor ({@link TriggerTypeDescriptor}), its reader and its
 * writer, in the order an editor lists them.
 */
public final class TriggerTypeRegistry {
    /**
     * The name of the player selector type of a force, and of its field that holds the number of the force.
     */
    public static final @NotNull String FORCE = "force";

    /**
     * Builds {@link TriggerTypeRegistry} instances.
     */
    public static final class Builder {
        private final @NotNull List<@NotNull ConditionType> conditions;
        private final @NotNull List<@NotNull ActionType> actions;

        /**
         * Creates a {@link Builder} instance without types.
         */
        public Builder() {
            this.conditions = new ArrayList<>();
            this.actions    = new ArrayList<>();
        }

        /**
         * Adds a condition type.
         *
         * @param name   the name of the type
         * @param fields the fields of the type in form order
         * @param reader the reader of the type
         * @param writer the writer of the conditions of the type
         * @return this instance for chaining
         * @throws IllegalArgumentException if a condition type of the same name was added
         */
        public @NotNull Builder addCondition(@NotNull String name, @NotNull List<@NotNull TriggerField> fields,
                                             @NotNull CustomConditionReader reader, @NotNull JsonConditionWriter writer) {
            for (ConditionType type : this.conditions) {
                if (type.descriptor.getName().equals(name)) {
                    throw Exceptions.newIllegalArgumentException("The condition type {0} is added twice.", name);
                }
            }

            this.conditions.add(new ConditionType(new TriggerTypeDescriptor(name, TriggerTypeDescriptor.Category.CONDITION, fields), reader, writer));

            return this;
        }

        /**
         * Adds an action type.
         *
         * @param name   the name of the type
         * @param fields the fields of the type in form order
         * @param reader the reader of the type
         * @param writer the writer of the actions of the type
         * @return this instance for chaining
         * @throws IllegalArgumentException if an action type of the same name was added
         */
        public @NotNull Builder addAction(@NotNull String name, @NotNull List<@NotNull TriggerField> fields,
                                          @NotNull CustomActionReader reader, @NotNull JsonActionWriter writer) {
            for (ActionType type : this.actions) {
                if (type.descriptor.getName().equals(name)) {
                    throw Exceptions.newIllegalArgumentException("The action type {0} is added twice.", name);
                }
            }

            this.actions.add(new ActionType(new TriggerTypeDescriptor(name, TriggerTypeDescriptor.Category.ACTION, fields), reader, writer));

            return this;
        }

        /**
         * Builds a {@link TriggerTypeRegistry} instance.
         *
         * @return the created {@link TriggerTypeRegistry} instance
         */
        public @NotNull TriggerTypeRegistry build() {
            return new TriggerTypeRegistry(this);
        }
    }

    private static final class ConditionType {
        private final @NotNull TriggerTypeDescriptor descriptor;
        private final @NotNull CustomConditionReader reader;
        private final @NotNull JsonConditionWriter writer;

        private ConditionType(@NotNull TriggerTypeDescriptor descriptor, @NotNull CustomConditionReader reader, @NotNull JsonConditionWriter writer) {
            this.descriptor = descriptor;
            this.reader     = reader;
            this.writer     = writer;
        }
    }

    private static final class ActionType {
        private final @NotNull TriggerTypeDescriptor descriptor;
        private final @NotNull CustomActionReader reader;
        private final @NotNull JsonActionWriter writer;

        private ActionType(@NotNull TriggerTypeDescriptor descriptor, @NotNull CustomActionReader reader, @NotNull JsonActionWriter writer) {
            this.descriptor = descriptor;
            this.reader     = reader;
            this.writer     = writer;
        }
    }

    private static @NotNull PlayerSelector readForce(@NotNull JsonTriggerFieldReader fields) throws IOException {
        int number = fields.getInt(FORCE, 0);
        CustomMapData data = fields.findMapData(CustomMapData.KEY);

        if (data == null || data.findForce(number) == null) {
            throw Exceptions.newIOException("{0}: unknown force {1}.", fields.getObject().getLocation(FORCE), number);
        }

        return new ForcePlayerSelector(number);
    }

    private static boolean writeForce(@NotNull PlayerSelector player, @NotNull JsonTriggerFieldWriter fields) {
        if (!(player instanceof ForcePlayerSelector force)) {
            return false;
        }

        fields.setInt(FORCE, force.getForceNumber());

        return true;
    }


    private final @NotNull List<@NotNull ConditionType> conditions;
    private final @NotNull List<@NotNull ActionType> actions;

    private TriggerTypeRegistry(@NotNull Builder builder) {
        this.conditions = List.copyOf(builder.conditions);
        this.actions    = List.copyOf(builder.actions);
    }

    /**
     * @return the descriptors of the condition types in the order they were added
     */
    public @NotNull List<@NotNull TriggerTypeDescriptor> getConditions() {
        List<TriggerTypeDescriptor> descriptors = new ArrayList<>(this.conditions.size());

        for (ConditionType type : this.conditions) {
            descriptors.add(type.descriptor);
        }

        return List.copyOf(descriptors);
    }

    /**
     * @return the descriptors of the action types in the order they were added
     */
    public @NotNull List<@NotNull TriggerTypeDescriptor> getActions() {
        List<TriggerTypeDescriptor> descriptors = new ArrayList<>(this.actions.size());

        for (ActionType type : this.actions) {
            descriptors.add(type.descriptor);
        }

        return List.copyOf(descriptors);
    }

    /**
     * Finds the descriptor of a condition type.
     *
     * @param name the name of the type
     * @return the descriptor, or {@code null} if the registry has no condition type of the name
     */
    public @Nullable TriggerTypeDescriptor findCondition(@NotNull String name) {
        for (ConditionType type : this.conditions) {
            if (type.descriptor.getName().equals(name)) {
                return type.descriptor;
            }
        }

        return null;
    }

    /**
     * Finds the descriptor of an action type.
     *
     * @param name the name of the type
     * @return the descriptor, or {@code null} if the registry has no action type of the name
     */
    public @Nullable TriggerTypeDescriptor findAction(@NotNull String name) {
        for (ActionType type : this.actions) {
            if (type.descriptor.getName().equals(name)) {
                return type.descriptor;
            }
        }

        return null;
    }

    /**
     * Creates the engine trigger types of the registry, with the forces of custom maps as a player selector type ({@link ForcePlayerSelector}).
     *
     * @return the trigger types
     */
    public @NotNull JsonTriggerTypes createJsonTypes() {
        JsonTriggerTypes.Builder builder = new JsonTriggerTypes.Builder();

        for (ConditionType type : this.conditions) {
            CustomConditionReader reader = type.reader;

            builder.addCondition(type.descriptor.getName(), fields -> reader.read(new CustomTriggerFields(fields)), type.writer);
        }

        for (ActionType type : this.actions) {
            CustomActionReader reader = type.reader;

            builder.addAction(type.descriptor.getName(), fields -> reader.read(new CustomTriggerFields(fields)), type.writer);
        }

        return builder.addPlayerSelector(FORCE, TriggerTypeRegistry::readForce, TriggerTypeRegistry::writeForce).build();
    }
}
