package org.fogofwarlabs.sc4j.smogfront.trigger;

import org.fogofwarlabs.sc4j.engine.content.type.TypeRegistry;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.lifecycle.UnitRemovedEvent;
import org.fogofwarlabs.sc4j.engine.map.RectangleRegion;
import org.fogofwarlabs.sc4j.engine.map.WorldRegion;
import org.fogofwarlabs.sc4j.engine.map.format.json.StandardMapData;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.ConstructionCompletedEvent;
import org.fogofwarlabs.sc4j.engine.production.ResearchCompletedEvent;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.StateHashContributor;
import org.fogofwarlabs.sc4j.engine.state.StateScope;
import org.fogofwarlabs.sc4j.engine.state.snapshot.SnapshotContributor;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.trigger.StandardTriggerSystem;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerRegions;
import org.fogofwarlabs.sc4j.engine.trigger.TriggerSystem;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.CustomMapData;
import org.fogofwarlabs.sc4j.smogfront.trigger.map.EventCounter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Counts kills and deaths of each player by unit type as units die ({@link UnitRemovedEvent} with a death cause), and runs the event counters
 * of a custom map: deaths and kills as units die, constructions and research as they complete, and entries in its tick phase.
 * <p>
 * A unit enters a location in a run of the phase that finds it in the game inside the location when the run before did not, or when there was
 * no run before; a removed unit leaves every location. The location is the trigger system's current form of the map location
 * ({@link TriggerRegions#resolve}), so a moved location counts where it is.
 * <p>
 * In a game whose map is not a custom map the system listens to no event, counts nothing and adds nothing to the state hash or snapshot. The
 * tallies and the units inside each location are part of the game's state hash and snapshot.
 * <p>
 * Determinism contract: the system draws no random value and visits units in pool order.
 */
public final class StandardTriggerEventCounters implements TriggerEventCounters, TickPhase, StateHashContributor, SnapshotContributor {
    private static final int WORD_BITS = Integer.SIZE;

    private @Nullable Game game;
    private @Nullable TypeRegistry<UnitType> unitTypes;
    private @NotNull List<@NotNull EventCounter> counters;

    private int @NotNull [] kills;
    private int @NotNull [] deaths;

    private @Nullable RectangleRegion @NotNull [] regions;
    private int @NotNull [] @NotNull [] inside;
    private long revision;

    /**
     * Creates a {@link StandardTriggerEventCounters} instance without counters until it is attached.
     */
    public StandardTriggerEventCounters() {
        this.game      = null;
        this.unitTypes = null;
        this.counters  = List.of();

        this.kills  = new int[0];
        this.deaths = new int[0];

        this.regions  = new RectangleRegion[0];
        this.inside   = new int[0][];
        this.revision = 0;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     * <p>
     * In a game of a custom map, resolves the locations of the entry counters and listens to deaths, completed constructions and completed
     * research.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        CustomMapData data = CustomMapUtils.findData(game);

        if (data == null) {
            return;
        }

        StandardMapData mapData = game.getMap().find(StandardMapData.KEY);
        TypeRegistry<UnitType> types = game.getContentDefinition().getTypes(UnitType.KIND);
        List<EventCounter> mapCounters = data.getCounters();
        RectangleRegion[] counterRegions = new RectangleRegion[mapCounters.size()];

        for (int index = 0; index < mapCounters.size(); index++) {
            String location = mapCounters.get(index).getLocation();

            if (mapCounters.get(index).getEvent() == EventCounter.Event.ENTRIES && location != null && mapData != null) {
                counterRegions[index] = mapData.findLocation(location);
            }
        }

        this.game      = game;
        this.unitTypes = types;
        this.counters  = mapCounters;

        this.kills  = new int[game.getPlayerCount() * types.getCount()];
        this.deaths = new int[game.getPlayerCount() * types.getCount()];

        this.regions = counterRegions;
        this.inside  = new int[mapCounters.size()][0];

        game.getEvents().addListener(UnitRemovedEvent.TYPE, this::onRemoved);
        game.getEvents().addListener(ConstructionCompletedEvent.TYPE, this::onConstructionCompleted);
        game.getEvents().addListener(ResearchCompletedEvent.TYPE, this::onResearchCompleted);
        game.addStateContributor(KEY.getName(), this, StateScope.SHARED);
    }


    /**
     * Returns the number of units a player is credited with killing.
     *
     * @param player   the player
     * @param unitType the type of the killed units, or {@code null} for every type
     * @return the number of kills
     */
    @Override
    public int getKills(@NotNull Player player, @Nullable UnitType unitType) {
        return this.sum(this.kills, player, unitType);
    }

    /**
     * Returns the number of units of a player that died.
     *
     * @param player   the player
     * @param unitType the type of the units, or {@code null} for every type
     * @return the number of deaths
     */
    @Override
    public int getDeaths(@NotNull Player player, @Nullable UnitType unitType) {
        return this.sum(this.deaths, player, unitType);
    }

    /**
     * Runs this phase of the current tick.
     * <p>
     * Counts the units that entered the locations of the entry counters.
     *
     * @param game the game
     */
    @Override
    public void run(@NotNull Game game) {
        if (this.game == null) {
            return;
        }

        TriggerSystem triggers = game.getSystem(TriggerSystem.KEY);
        EntityPool<Unit> pool = game.getPool(Unit.KIND);

        for (int index = 0; index < this.regions.length; index++) {
            RectangleRegion location = this.regions[index];

            if (location == null) {
                continue;
            }

            WorldRegion region = triggers instanceof StandardTriggerSystem standard ? standard.getRegions().resolve(location) : location;
            EventCounter counter = this.counters.get(index);

            for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
                Player owner = unit.findOwner();
                boolean in = owner != null && unit.isInGame() && this.passes(counter, owner, unit.findType()) &&
                             region.contains(unit.getPositionX(), unit.getPositionY());

                if (in != this.isInside(index, unit.getIndex())) {
                    this.setInside(index, unit.getIndex(), in);

                    if (in && owner != null) {
                        this.count(game, counter, owner);
                    }
                }
            }
        }
    }

    /**
     * Mixes this part of the simulation state into the hash: the tallies and the units inside each location.
     *
     * @param hash  the hash being computed
     * @param scope the scope of the pass, {@link StateScope#SHARED} for the shared state hash or {@link StateScope#MACHINE} for the full one
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash, @NotNull StateScope scope) {
        hash.mixArray(this.kills);
        hash.mixArray(this.deaths);

        for (int[] words : this.inside) {
            hash.mixArray(words);
        }
    }

    /**
     * Tests whether this part can write its state concurrently with the other parts of its game that answer {@code true}.
     *
     * @return {@code true} always: writing the state only reads it
     */
    @Override
    public boolean canCaptureConcurrently() {
        return true;
    }

    /**
     * Returns the revision of the values this part writes.
     *
     * @return the number of counted changes and snapshots read so far
     */
    @Override
    public long getSnapshotRevision() {
        return this.revision;
    }

    /**
     * Writes this part of the simulation state: the tallies and the units inside each location.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInts(this.kills);
        writer.writeInts(this.deaths);

        for (int[] words : this.inside) {
            writer.writeInt(words.length);
            writer.writeInts(words);
        }
    }

    /**
     * Reads this part of the simulation state back, replacing the current values.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or does not fit the counters of the map
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        reader.readInts(this.kills);
        reader.readInts(this.deaths);

        for (int index = 0; index < this.inside.length; index++) {
            int[] words = new int[Math.max(0, reader.readInt())];

            reader.readInts(words);
            this.inside[index] = words;
        }

        this.revision++;
    }

    private int sum(int @NotNull [] tallies, @NotNull Player player, @Nullable UnitType unitType) {
        TypeRegistry<UnitType> types = this.unitTypes;

        if (types == null || player.getIndex() * types.getCount() >= tallies.length) {
            return 0;
        }

        int offset = player.getIndex() * types.getCount();

        if (unitType != null) {
            int typeIndex = types.indexOf(unitType);

            return typeIndex >= 0 ? tallies[offset + typeIndex] : 0;
        }

        int total = 0;

        for (int index = 0; index < types.getCount(); index++) {
            total += tallies[offset + index];
        }

        return total;
    }

    private boolean passes(@NotNull EventCounter counter, @NotNull Player player, @Nullable UnitType unitType) {
        return (counter.getSlotIndex() == EventCounter.ANY_SLOT || counter.getSlotIndex() == player.getIndex()) &&
               (counter.getUnitType() == null || counter.getUnitType() == unitType);
    }

    private void count(@NotNull Game attachedGame, @NotNull EventCounter counter, @NotNull Player player) {
        TriggerVariableUtils.add(attachedGame, counter.getVariable(), player, 1);

        this.revision++;
    }

    private void countEvents(@NotNull EventCounter.Event event, @NotNull Player player, @Nullable UnitType unitType) {
        Game attachedGame = this.game;

        if (attachedGame == null) {
            return;
        }

        for (EventCounter counter : this.counters) {
            if (counter.getEvent() == event && this.passes(counter, player, unitType)) {
                this.count(attachedGame, counter, player);
            }
        }
    }

    private boolean isInside(int counter, int unitIndex) {
        int[] words = this.inside[counter];
        int word = unitIndex / WORD_BITS;

        return word < words.length && (words[word] & (1 << (unitIndex % WORD_BITS))) != 0;
    }

    private void setInside(int counter, int unitIndex, boolean in) {
        int[] words = this.inside[counter];
        int word = unitIndex / WORD_BITS;

        if (word >= words.length) {
            if (!in) {
                return;
            }

            words                = Arrays.copyOf(words, word + 1);
            this.inside[counter] = words;
        }

        words[word] = in ? words[word] | (1 << (unitIndex % WORD_BITS)) : words[word] & ~(1 << (unitIndex % WORD_BITS));
        this.revision++;
    }

    private void onRemoved(@NotNull UnitRemovedEvent event) {
        Unit unit = event.getUnit();
        TypeRegistry<UnitType> types = this.unitTypes;

        for (int index = 0; index < this.inside.length; index++) {
            this.setInside(index, unit.getIndex(), false);
        }

        if (!event.getCause().isDeath() || types == null) {
            return;
        }

        Player owner = unit.findOwner();
        Player killer = event.getCredit().findAttackerPlayer();
        int typeIndex = types.indexOf(unit.findType());

        if (owner != null && typeIndex >= 0) {
            this.deaths[owner.getIndex() * types.getCount() + typeIndex]++;
            this.countEvents(EventCounter.Event.DEATHS, owner, unit.findType());
        }

        if (killer != null && typeIndex >= 0) {
            this.kills[killer.getIndex() * types.getCount() + typeIndex]++;
            this.countEvents(EventCounter.Event.KILLS, killer, unit.findType());
        }

        this.revision++;
    }

    private void onConstructionCompleted(@NotNull ConstructionCompletedEvent event) {
        Unit building = event.getBuilding();
        Player owner = building.findOwner();

        if (owner != null) {
            this.countEvents(EventCounter.Event.CONSTRUCTIONS, owner, building.findType());
        }
    }

    private void onResearchCompleted(@NotNull ResearchCompletedEvent event) {
        this.countEvents(EventCounter.Event.RESEARCH, event.getPlayer(), null);
    }
}
