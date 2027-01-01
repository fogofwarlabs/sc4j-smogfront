package org.fogofwarlabs.sc4j.smogfront.trigger.map;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.type.DataKey;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariable;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerVariableScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds what a custom map declares beside the engine fields ({@link MapModel#find} with {@link #KEY}): its info, its player slots and
 * forces, its event counters, the variables a campaign carries on, its named units, its texts and its briefing.
 * <p>
 * The variables are those of the engine fields ({@link StandardMapData#getVariables()}).
 * <p>
 * A map without the info section holds none of it and is a melee map.
 */
public final class CustomMapData {
    /**
     * The key of the data in a map.
     */
    public static final @NotNull DataKey<CustomMapData> KEY = DataKey.of("smogfront:custom-map", CustomMapData.class);

    /**
     * Builds {@link CustomMapData} instances, and finds what is declared so far while the triggers of a map file are read.
     */
    public static final class Builder {
        private @NotNull MapInfo info;

        private final @NotNull List<@NotNull MapPlayer> players;
        private final @NotNull List<@NotNull MapForce> forces;

        private final @NotNull List<@NotNull TriggerVariable> variables;
        private final @NotNull List<@NotNull TriggerVariable> carriedVariables;
        private final @NotNull List<@NotNull EventCounter> counters;

        private final @NotNull List<@NotNull NamedUnit> namedUnits;
        private final @NotNull List<@NotNull MapText> texts;

        private @NotNull MapBriefing briefing;

        /**
         * Creates a {@link Builder} instance of a custom map without declarations.
         */
        public Builder() {
            this.info = new MapInfo(MapMode.CUSTOM, null, "", true);

            this.players = new ArrayList<>();
            this.forces  = new ArrayList<>();

            this.variables        = new ArrayList<>();
            this.carriedVariables = new ArrayList<>();
            this.counters         = new ArrayList<>();

            this.namedUnits = new ArrayList<>();
            this.texts      = new ArrayList<>();

            this.briefing = MapBriefing.EMPTY;
        }

        /**
         * Sets the info of the map.
         *
         * @param info the info
         * @return this instance for chaining
         */
        public @NotNull Builder setInfo(@NotNull MapInfo info) {
            this.info = info;

            return this;
        }

        /**
         * Adds a player slot.
         *
         * @param player the player slot
         * @return this instance for chaining
         * @throws IllegalArgumentException if a slot of the same index was added
         */
        public @NotNull Builder addPlayer(@NotNull MapPlayer player) {
            if (CustomMapData.findPlayer(this.players, player.getSlotIndex()) != null) {
                throw Exceptions.newIllegalArgumentException("The slot {0} is declared twice.", player.getSlotIndex());
            }

            this.players.add(player);

            return this;
        }

        /**
         * Adds a force, numbered from {@code 1} in the order they are added.
         *
         * @param force the force
         * @return this instance for chaining
         * @throws IllegalArgumentException if the number of the force is not the next number
         */
        public @NotNull Builder addForce(@NotNull MapForce force) {
            if (force.getNumber() != this.forces.size() + 1) {
                throw Exceptions.newIllegalArgumentException("The force {0} is not force {1}.", force.getNumber(), this.forces.size() + 1);
            }

            this.forces.add(force);

            return this;
        }

        /**
         * Adds a variable.
         *
         * @param variable the variable
         * @return this instance for chaining
         * @throws IllegalArgumentException if a variable of the same name was added
         */
        public @NotNull Builder addVariable(@NotNull TriggerVariable variable) {
            if (this.findVariable(variable.getName()) != null) {
                throw Exceptions.newIllegalArgumentException("The variable {0} is declared twice.", variable.getName());
            }

            this.variables.add(variable);

            return this;
        }

        /**
         * Marks a variable as carried: the next mission of a campaign that carries a variable of the name starts with its value.
         *
         * @param variable the variable, added before
         * @return this instance for chaining
         * @throws IllegalArgumentException if the variable was not added, is held for each player or is marked already
         */
        public @NotNull Builder addCarriedVariable(@NotNull TriggerVariable variable) {
            if (!this.variables.contains(variable) || variable.getScope() == TriggerVariableScope.PLAYER ||
                this.carriedVariables.contains(variable)) {
                throw Exceptions.newIllegalArgumentException("The variable {0} cannot be carried.", variable.getName());
            }

            this.carriedVariables.add(variable);

            return this;
        }

        /**
         * Adds an event counter.
         *
         * @param counter the counter
         * @return this instance for chaining
         */
        public @NotNull Builder addCounter(@NotNull EventCounter counter) {
            this.counters.add(counter);

            return this;
        }

        /**
         * Adds a named unit.
         *
         * @param unit the named unit
         * @return this instance for chaining
         * @throws IllegalArgumentException if a unit of the same name was added
         */
        public @NotNull Builder addNamedUnit(@NotNull NamedUnit unit) {
            if (this.findNamedUnit(unit.getName()) != null) {
                throw Exceptions.newIllegalArgumentException("The unit name {0} is declared twice.", unit.getName());
            }

            this.namedUnits.add(unit);

            return this;
        }

        /**
         * Adds a declared text.
         *
         * @param text the text, with its key
         * @return this instance for chaining
         * @throws IllegalArgumentException if the text has no key or a text of the same key was added
         */
        public @NotNull Builder addText(@NotNull MapText text) {
            String key = text.getKey();

            if (key == null || this.findText(key) != null) {
                throw Exceptions.newIllegalArgumentException("The text {0} has no key or is declared twice.", text);
            }

            this.texts.add(text);

            return this;
        }

        /**
         * Sets the briefing of the map.
         *
         * @param briefing the briefing
         * @return this instance for chaining
         */
        public @NotNull Builder setBriefing(@NotNull MapBriefing briefing) {
            this.briefing = briefing;

            return this;
        }

        /**
         * Finds a player slot added so far.
         *
         * @param slotIndex the slot index
         * @return the player slot, or {@code null} if none was added
         */
        public @Nullable MapPlayer findPlayer(int slotIndex) {
            return CustomMapData.findPlayer(this.players, slotIndex);
        }

        /**
         * Finds a force added so far.
         *
         * @param number the number of the force, from {@code 1}
         * @return the force, or {@code null} if none was added
         */
        public @Nullable MapForce findForce(int number) {
            return number >= 1 && number <= this.forces.size() ? this.forces.get(number - 1) : null;
        }

        /**
         * Finds a variable added so far.
         *
         * @param name the name of the variable
         * @return the variable, or {@code null} if none was added
         */
        public @Nullable TriggerVariable findVariable(@NotNull String name) {
            return CustomMapData.findVariable(this.variables, name);
        }

        /**
         * Finds a named unit added so far.
         *
         * @param name the name of the unit
         * @return the named unit, or {@code null} if none was added
         */
        public @Nullable NamedUnit findNamedUnit(@NotNull String name) {
            return CustomMapData.findNamedUnit(this.namedUnits, name);
        }

        /**
         * Finds a declared text added so far.
         *
         * @param key the key of the text
         * @return the text, or {@code null} if none was added
         */
        public @Nullable MapText findText(@NotNull String key) {
            for (MapText text : this.texts) {
                if (key.equals(text.getKey())) {
                    return text;
                }
            }

            return null;
        }

        /**
         * Builds a {@link CustomMapData} instance.
         *
         * @return the created {@link CustomMapData} instance
         */
        public @NotNull CustomMapData build() {
            return new CustomMapData(this);
        }
    }

    private static @Nullable MapPlayer findPlayer(@NotNull List<@NotNull MapPlayer> players, int slotIndex) {
        for (MapPlayer player : players) {
            if (player.getSlotIndex() == slotIndex) {
                return player;
            }
        }

        return null;
    }

    private static @Nullable TriggerVariable findVariable(@NotNull List<@NotNull TriggerVariable> variables, @NotNull String name) {
        for (TriggerVariable variable : variables) {
            if (variable.getName().equals(name)) {
                return variable;
            }
        }

        return null;
    }

    private static @Nullable NamedUnit findNamedUnit(@NotNull List<@NotNull NamedUnit> units, @NotNull String name) {
        for (NamedUnit unit : units) {
            if (unit.getName().equals(name)) {
                return unit;
            }
        }

        return null;
    }


    private final @NotNull MapInfo info;

    private final @NotNull List<@NotNull MapPlayer> players;
    private final @NotNull List<@NotNull MapForce> forces;

    private final @NotNull List<@NotNull TriggerVariable> variables;
    private final @NotNull List<@NotNull TriggerVariable> carriedVariables;
    private final @NotNull List<@NotNull EventCounter> counters;

    private final @NotNull List<@NotNull NamedUnit> namedUnits;
    private final @NotNull List<@NotNull MapText> texts;

    private final @NotNull MapBriefing briefing;

    private CustomMapData(@NotNull Builder builder) {
        this.info = builder.info;

        this.players = List.copyOf(builder.players);
        this.forces  = List.copyOf(builder.forces);

        this.variables        = List.copyOf(builder.variables);
        this.carriedVariables = List.copyOf(builder.carriedVariables);
        this.counters         = List.copyOf(builder.counters);

        this.namedUnits = List.copyOf(builder.namedUnits);
        this.texts      = List.copyOf(builder.texts);

        this.briefing = builder.briefing;
    }

    /**
     * @return the info of the map
     */
    public @NotNull MapInfo getInfo() {
        return this.info;
    }

    /**
     * @return {@code true} if only the map's own triggers decide the game ({@link MapMode#CUSTOM}), {@code false} otherwise
     */
    public boolean isCustom() {
        return this.info.getMode() == MapMode.CUSTOM;
    }

    /**
     * @return the declared player slots in the order of the map file
     */
    public @NotNull List<@NotNull MapPlayer> getPlayers() {
        return this.players;
    }

    /**
     * Finds a declared player slot.
     *
     * @param slotIndex the slot index
     * @return the player slot, or {@code null} if the map does not declare it
     */
    public @Nullable MapPlayer findPlayer(int slotIndex) {
        return findPlayer(this.players, slotIndex);
    }

    /**
     * @return the forces in the order of their numbers
     */
    public @NotNull List<@NotNull MapForce> getForces() {
        return this.forces;
    }

    /**
     * Finds a force.
     *
     * @param number the number of the force, from {@code 1}
     * @return the force, or {@code null} if the map has no force of the number
     */
    public @Nullable MapForce findForce(int number) {
        return number >= 1 && number <= this.forces.size() ? this.forces.get(number - 1) : null;
    }

    /**
     * @return the variables in the order of the map file
     */
    public @NotNull List<@NotNull TriggerVariable> getVariables() {
        return this.variables;
    }

    /**
     * Finds a variable.
     *
     * @param name the name of the variable
     * @return the variable, or {@code null} if the map does not declare it
     */
    public @Nullable TriggerVariable findVariable(@NotNull String name) {
        return findVariable(this.variables, name);
    }

    /**
     * @return the variables of the game whose values go on to the next mission of a campaign
     */
    public @NotNull List<@NotNull TriggerVariable> getCarriedVariables() {
        return this.carriedVariables;
    }

    /**
     * Tests whether the value of a variable goes on to the next mission of a campaign.
     *
     * @param variable the variable
     * @return {@code true} if the value goes on, {@code false} otherwise
     */
    public boolean isCarried(@NotNull TriggerVariable variable) {
        return this.carriedVariables.contains(variable);
    }

    /**
     * @return the event counters in the order of the map file
     */
    public @NotNull List<@NotNull EventCounter> getCounters() {
        return this.counters;
    }

    /**
     * @return the named units in the order of the map file
     */
    public @NotNull List<@NotNull NamedUnit> getNamedUnits() {
        return this.namedUnits;
    }

    /**
     * Finds a named unit.
     *
     * @param name the name of the unit
     * @return the named unit, or {@code null} if the map does not declare it
     */
    public @Nullable NamedUnit findNamedUnit(@NotNull String name) {
        return findNamedUnit(this.namedUnits, name);
    }

    /**
     * Returns the position of a named unit among the named units of the map.
     *
     * @param unit the named unit
     * @return the index of the unit, or {@code -1} if it is not a named unit of the map
     */
    public int indexOf(@NotNull NamedUnit unit) {
        for (int index = 0; index < this.namedUnits.size(); index++) {
            if (this.namedUnits.get(index) == unit) {
                return index;
            }
        }

        return -1;
    }

    /**
     * @return the declared texts in the order of the map file
     */
    public @NotNull List<@NotNull MapText> getTexts() {
        return this.texts;
    }

    /**
     * Finds a declared text.
     *
     * @param key the key of the text
     * @return the text, or {@code null} if the map does not declare it
     */
    public @Nullable MapText findText(@NotNull String key) {
        for (MapText text : this.texts) {
            if (key.equals(text.getKey())) {
                return text;
            }
        }

        return null;
    }

    /**
     * @return the briefing of the map, without steps if the map has none
     */
    public @NotNull MapBriefing getBriefing() {
        return this.briefing;
    }
}
