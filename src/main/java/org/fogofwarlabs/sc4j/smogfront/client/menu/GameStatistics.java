package org.fogofwarlabs.sc4j.smogfront.client.menu;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.UnitTag;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.economy.ResourceAmountChangedEvent;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.event.Delivery;
import org.fogofwarlabs.sc4j.engine.event.PresentationEventBus;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitCompletedEvent;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitRemovedEvent;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.simulation.TickEffects;
import org.fogofwarlabs.sc4j.engine.simulation.TickListener;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Counts what each player of a game did, for the outcome screen:
 * <ul>
 *     <li>the units and the structures made: one that is complete ({@link UnitCompletedEvent}); one that changes its type, such as one that
 *     ends a mode switch, is not made again;</li>
 *     <li>the units and the structures lost: one that dies ({@link UnitRemovedEvent});</li>
 *     <li>the resources gathered and spent, per kind: every rise and every fall of the player's amount
 *     ({@link ResourceAmountChangedEvent});</li>
 *     <li>a timeline: every {@value #SAMPLE_TICKS} ticks, the units and the structures the player has and the resources gathered so far.</li>
 * </ul>
 * A structure is a unit of the engine's structure tag; the marks abilities put down are no units here. The counts live in the client and are no
 * part of the game's state: a restore keeps them and drops the samples from the restored tick on. A tick that runs without being presented
 * ({@link TickEffects#isPresenting()}) counts nothing and leaves no sample.
 */
public final class GameStatistics implements TickListener {
    /**
     * The ticks between two samples of the timeline.
     */
    public static final int SAMPLE_TICKS = 160;

    /**
     * The counts of one player.
     */
    public static final class PlayerCounts {
        private int unitsMade;
        private int unitsLost;
        private int structuresMade;
        private int structuresLost;

        private final int @NotNull [] gathered;
        private final int @NotNull [] spent;

        private final @NotNull List<int @NotNull []> samples;

        private PlayerCounts(int resourceKinds) {
            this.unitsMade      = 0;
            this.unitsLost      = 0;
            this.structuresMade = 0;
            this.structuresLost = 0;

            this.gathered = new int[resourceKinds];
            this.spent    = new int[resourceKinds];

            this.samples = new ArrayList<>();
        }

        /**
         * @return the units the player made
         */
        public int getUnitsMade() {
            return this.unitsMade;
        }

        /**
         * @return the units the player lost
         */
        public int getUnitsLost() {
            return this.unitsLost;
        }

        /**
         * @return the structures the player made
         */
        public int getStructuresMade() {
            return this.structuresMade;
        }

        /**
         * @return the structures the player lost
         */
        public int getStructuresLost() {
            return this.structuresLost;
        }

        /**
         * Returns the amount of a resource kind the player gathered.
         *
         * @param index the index of the resource kind in the counted kinds
         * @return the amount
         */
        public int getGathered(int index) {
            return this.gathered[index];
        }

        /**
         * Returns the amount of a resource kind the player spent.
         *
         * @param index the index of the resource kind in the counted kinds
         * @return the amount
         */
        public int getSpent(int index) {
            return this.spent[index];
        }

        /**
         * @return the number of samples of the timeline
         */
        public int getSampleCount() {
            return this.samples.size();
        }

        /**
         * Returns one value of a sample of the timeline.
         *
         * @param index the index of the sample, in the order of the ticks
         * @param value the value: {@link Sample#TICK}, {@link Sample#UNITS}, {@link Sample#STRUCTURES} or {@link Sample#GATHERED}
         * @return the value
         */
        public int getSample(int index, int value) {
            return this.samples.get(index)[value];
        }
    }

    /**
     * The values of one sample of the timeline.
     */
    public static final class Sample {
        /**
         * The tick of the sample.
         */
        public static final int TICK = 0;
        /**
         * The units the player had, structures not included.
         */
        public static final int UNITS = 1;
        /**
         * The structures the player had.
         */
        public static final int STRUCTURES = 2;
        /**
         * The resources of all kinds the player had gathered so far.
         */
        public static final int GATHERED = 3;

        private static final int VALUES = 4;

        private Sample() {
        }
    }


    private final @NotNull GameView view;
    private final @NotNull TypeTable<UnitType> unitTypes;
    private final @NotNull UnitTag marker;
    private final @NotNull List<@NotNull ResourceKind> resourceKinds;

    private final @NotNull TickEffects effects;

    private final @NotNull Map<@NotNull Player, @NotNull PlayerCounts> counts;

    /**
     * Creates a {@link GameStatistics} instance with no counts, which counts once it is subscribed ({@link #subscribe}).
     *
     * @param content the game's content, whose resource kinds are counted
     * @param game    the game
     * @param view    the view of the game
     * @param effects the tick effect journal of the game's simulation
     */
    public GameStatistics(@NotNull SmogfrontContent content, @NotNull Game game, @NotNull GameView view, @NotNull TickEffects effects) {
        this.view          = view;
        this.unitTypes     = game.getContent().getTable(UnitType.KIND);
        this.marker        = content.getMarkerTag();
        this.resourceKinds = content.getResourceKinds();

        this.effects = effects;

        this.counts = new IdentityHashMap<>();

        for (Player player : view.getPlayers()) {
            this.counts.put(player, new PlayerCounts(this.resourceKinds.size()));
        }
    }

    /**
     * @return the counted resource kinds, in the order the counts are read by
     */
    public @NotNull List<@NotNull ResourceKind> getResourceKinds() {
        return this.resourceKinds;
    }

    /**
     * Returns the counts of a player.
     *
     * @param player the player
     * @return the counts
     * @throws IllegalArgumentException if the player is not of the counted game
     */
    public @NotNull PlayerCounts getCounts(@NotNull Player player) {
        PlayerCounts found = this.counts.get(player);

        if (found == null) {
            throw Exceptions.newIllegalArgumentException("The player {0} is not of the counted game.", player);
        }

        return found;
    }


    /**
     * Subscribes the counts to the presentation events of the game.
     *
     * @param events the presentation events of the game
     */
    public void subscribe(@NotNull PresentationEventBus events) {
        events.addListener(UnitCompletedEvent.TYPE, this::countMade, Delivery.CONFIRMED);
        events.addListener(UnitRemovedEvent.TYPE, this::countLost, Delivery.CONFIRMED);
        events.addListener(ResourceAmountChangedEvent.TYPE, this::countResources, Delivery.CONFIRMED);
    }

    /**
     * Called after a tick ran, for the first time or again after a restore.
     * <p>
     * Takes a sample of the timeline every {@value #SAMPLE_TICKS} ticks and adds it once the tick is confirmed and its events are counted. The
     * sample is the kind of its effect, so a tick that runs again replaces the sample of its run before.
     *
     * @param game the game in its state after the tick
     * @param tick the tick, {@code 0} for the first
     */
    @Override
    public void onTick(@NotNull Game game, int tick) {
        if (tick % SAMPLE_TICKS != 0) {
            return;
        }

        Map<Player, int[]> samples = this.createSamples(tick);

        this.effects.submitConfirmed(tick, this, samples, () -> this.addSamples(samples));
    }

    /**
     * Called after the game is restored to its state before a tick, which runs next. The systems have rebuilt their local state.
     * <p>
     * Drops the added samples of the restored tick and of later ones.
     *
     * @param game the game in its restored state
     * @param tick the tick that runs next
     */
    @Override
    public void onRestore(@NotNull Game game, int tick) {
        for (PlayerCounts player : this.counts.values()) {
            player.samples.removeIf(sample -> sample[Sample.TICK] >= tick);
        }
    }

    private boolean isStructure(@NotNull UnitType type) {
        return this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE);
    }

    /**
     * Finds the counts a unit goes to.
     *
     * @return the counts of the unit's owner, or {@code null} for a unit without owner or type and for a mark of an ability
     */
    private @Nullable PlayerCounts findCounts(@NotNull Unit unit) {
        UnitType type = unit.findType();
        Player owner = unit.findOwner();

        return type == null || owner == null || this.unitTypes.has(UnitProperties.TAGS, type, this.marker) ? null : this.counts.get(owner);
    }

    private void countMade(@NotNull UnitCompletedEvent event) {
        UnitType type = event.getUnit().findType();
        PlayerCounts owner = this.findCounts(event.getUnit());

        if (type == null || owner == null) {
            return;
        }

        if (this.isStructure(type)) {
            owner.structuresMade++;
        } else {
            owner.unitsMade++;
        }
    }

    private void countLost(@NotNull UnitRemovedEvent event) {
        UnitType type = event.getUnit().findType();
        PlayerCounts owner = this.findCounts(event.getUnit());

        if (type == null || owner == null || !event.getCause().isDeath()) {
            return;
        }

        if (this.isStructure(type)) {
            owner.structuresLost++;
        } else {
            owner.unitsLost++;
        }
    }

    private void countResources(@NotNull ResourceAmountChangedEvent event) {
        PlayerCounts player = this.counts.get(event.getPlayer());
        int index = this.resourceKinds.indexOf(event.getResourceKind());
        int change = event.getAmount() - event.getPreviousAmount();

        if (player == null || index < 0) {
            return;
        }

        if (change > 0) {
            player.gathered[index] += change;
        } else {
            player.spent[index] -= change;
        }
    }

    /**
     * Creates a sample of every player with the complete units and structures it has, the gathered resources still {@code 0}.
     */
    private @NotNull Map<@NotNull Player, int @NotNull []> createSamples(int tick) {
        Map<Player, int[]> samples = new IdentityHashMap<>();

        for (Player player : this.counts.keySet()) {
            int[] values = new int[Sample.VALUES];

            values[Sample.TICK] = tick;

            samples.put(player, values);
        }

        for (Unit unit : this.view.getUnits()) {
            UnitType type = unit.findType();

            if (type != null && unit.isComplete() && this.findCounts(unit) != null) {
                samples.get(unit.findOwner())[this.isStructure(type) ? Sample.STRUCTURES : Sample.UNITS]++;
            }
        }

        return samples;
    }

    /**
     * Adds a sample to the timeline of every player with the resources gathered so far.
     */
    private void addSamples(@NotNull Map<@NotNull Player, int @NotNull []> samples) {
        for (Map.Entry<Player, PlayerCounts> entry : this.counts.entrySet()) {
            PlayerCounts player = entry.getValue();
            int[] values = samples.get(entry.getKey());

            for (int amount : player.gathered) {
                values[Sample.GATHERED] += amount;
            }

            player.samples.add(values);
        }
    }
}
