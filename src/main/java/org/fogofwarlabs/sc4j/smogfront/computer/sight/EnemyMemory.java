package org.fogofwarlabs.sc4j.smogfront.computer.sight;

import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.math.IntegerMathUtils;
import org.fogofwarlabs.sc4j.engine.math.MutablePoint;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.visibility.Sighting;
import org.fogofwarlabs.sc4j.engine.visibility.SightingMemory;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Measures the enemy units a player remembers. The {@link SightingMemory} of the player holds the last sight of each enemy unit until the player
 * sees its place without the unit; the sight of a mobile unit counts for {@value #MOBILE_MEMORY} ticks. The sums and the queries hold as of the
 * last {@link #update}.
 */
public final class EnemyMemory {
    /**
     * The number of ticks the sight of a mobile unit counts.
     */
    private static final int MOBILE_MEMORY = 3600;
    /**
     * The value of an armed structure counts this many times in a strength.
     */
    private static final int TOWER_WEIGHT = 2;
    /**
     * The armor from which a mobile army unit counts as armored.
     */
    private static final int ARMORED_ARMOR = 2;
    /**
     * The armor from which a structure counts as fortified.
     */
    private static final int FORTIFIED_ARMOR = 5;
    private static final int PERCENT = 100;
    /**
     * The hashed index of a missing unit or owner.
     */
    private static final int NO_INDEX = -1;

    private final @NotNull UnitCatalog catalog;
    private final @NotNull Game game;
    private final @NotNull Player player;

    private final @NotNull SightingMemory memory;
    private final @NotNull List<@NotNull Sighting> known;
    private final @NotNull List<@NotNull Sighting> visible;

    private int armyStrength;
    private int contactStrength;
    private int armoredStrength;
    private int airStrength;
    private int towerCount;
    private int fortifiedCount;
    private int structureCount;

    /**
     * Creates an {@link EnemyMemory} instance that remembers nothing yet.
     *
     * @param catalog the catalog of the game's unit types
     * @param game    the game
     * @param player  the player
     */
    public EnemyMemory(@NotNull UnitCatalog catalog, @NotNull Game game, @NotNull Player player) {
        this.catalog = catalog;
        this.game    = game;
        this.player  = player;

        this.memory  = new SightingMemory.Builder().setUnitFilter(this::isEnemy).build(game, player);
        this.known   = new ArrayList<>();
        this.visible = new ArrayList<>();

        this.armyStrength    = 0;
        this.contactStrength = 0;
        this.armoredStrength = 0;
        this.airStrength     = 0;
        this.towerCount      = 0;
        this.fortifiedCount  = 0;
        this.structureCount  = 0;
    }

    /**
     * @return the value of the remembered units that fly
     */
    public int getAirStrength() {
        return this.airStrength;
    }

    /**
     * @return the value of the remembered mobile army units
     */
    public int getArmyStrength() {
        return this.armyStrength;
    }

    /**
     * @return the share of the remembered army value that fights in contact, in percent
     */
    public int getContactShare() {
        return this.armyStrength > 0 ? this.contactStrength * PERCENT / this.armyStrength : 0;
    }

    /**
     * @return the share of the remembered army value that is armored, in percent
     */
    public int getArmoredShare() {
        return this.armyStrength > 0 ? this.armoredStrength * PERCENT / this.armyStrength : 0;
    }

    /**
     * @return the number of remembered armed structures
     */
    public int getTowerCount() {
        return this.towerCount;
    }

    /**
     * @return the number of remembered structures with an armor of {@value #FORTIFIED_ARMOR} or more
     */
    public int getFortifiedCount() {
        return this.fortifiedCount;
    }

    /**
     * @return the number of enemy units the player sees
     */
    public int getVisibleCount() {
        return this.visible.size();
    }

    /**
     * Returns an enemy unit the player sees.
     *
     * @param entry the index of the unit among those the player sees, {@code 0} up to {@link #getVisibleCount()} exclusive
     * @return the unit, or {@code null} if it left its pool
     */
    public @Nullable Unit getVisibleUnit(int entry) {
        return this.visible.get(entry).findUnit();
    }


    /**
     * Remembers the enemy units the player sees, forgets those whose place it sees without them and sums up the rest.
     *
     * @param visibility the visibility system of the game
     */
    public void update(@NotNull VisibilitySystem visibility) {
        int time = this.game.getClock().getGameTime();

        this.memory.update(visibility);
        this.known.clear();
        this.visible.clear();

        this.armyStrength    = 0;
        this.contactStrength = 0;
        this.armoredStrength = 0;
        this.airStrength     = 0;
        this.towerCount      = 0;
        this.fortifiedCount  = 0;
        this.structureCount  = 0;

        for (Sighting sighting : this.memory.getSightings()) {
            if (sighting.getSeenTime() == time) {
                this.visible.add(sighting);
            }

            if (this.catalog.isStructure(sighting.getType()) || time - sighting.getSeenTime() <= MOBILE_MEMORY) {
                this.known.add(sighting);
                this.count(sighting.getType());
            }
        }
    }

    /**
     * Sums the strength of the enemy units the player sees around a position: the value of the mobile army units and of the armed structures,
     * which count {@value #TOWER_WEIGHT} times.
     *
     * @param x      the x coordinate of the position
     * @param y      the y coordinate of the position
     * @param radius the radius in world units
     * @return the strength
     */
    public int sumVisibleStrength(int x, int y, int radius) {
        int strength = 0;

        for (Sighting sighting : this.visible) {
            if (IntegerMathUtils.isWithinDistance(sighting.getX(), sighting.getY(), x, y, radius)) {
                strength += this.getStrength(sighting.getType());
            }
        }

        return strength;
    }

    /**
     * Sums the strength of the remembered armed structures around a position, each counted {@value #TOWER_WEIGHT} times.
     *
     * @param x      the x coordinate of the position
     * @param y      the y coordinate of the position
     * @param radius the radius in world units
     * @return the strength
     */
    public int sumTowerStrength(int x, int y, int radius) {
        int strength = 0;

        for (Sighting sighting : this.known) {
            UnitType type = sighting.getType();

            if (this.catalog.isStructure(type) && IntegerMathUtils.isWithinDistance(sighting.getX(), sighting.getY(), x, y, radius)) {
                strength += this.getStrength(type);
            }
        }

        return strength;
    }

    /**
     * Measures the enemy army units the player sees at a set of its units.
     *
     * @param anchors the units
     * @param radius  the distance from one of the units within which an enemy unit counts, in world units
     * @param place   receives the middle of the counted enemy units
     * @return the strength of the counted enemy units, {@code 0} if there are none
     */
    public int measureThreat(@NotNull List<@NotNull Unit> anchors, int radius, @NotNull MutablePoint place) {
        long sumX = 0;
        long sumY = 0;
        int count = 0;
        int strength = 0;

        for (Sighting sighting : this.visible) {
            UnitType type = sighting.getType();

            if (this.catalog.isStructure(type) || !this.catalog.isFighter(type)) {
                continue;
            }

            for (int anchor = 0; anchor < anchors.size(); anchor++) {
                Unit unit = anchors.get(anchor);

                if (IntegerMathUtils.isWithinDistance(sighting.getX(), sighting.getY(), unit.getPositionX(), unit.getPositionY(), radius)) {
                    sumX += sighting.getX();
                    sumY += sighting.getY();
                    strength += this.catalog.getValue(type);

                    count++;

                    break;
                }
            }
        }

        if (count > 0) {
            place.set((int) (sumX / count), (int) (sumY / count));
        }

        return strength;
    }

    /**
     * Finds the enemy unit the player sees nearest to a position.
     *
     * @param x     the x coordinate of the position
     * @param y     the y coordinate of the position
     * @param armed {@code true} to count only mobile army units and armed structures, {@code false} to count every unit
     * @return the seen unit, or {@code null} if the player sees none
     */
    public @Nullable Unit findNearestVisible(int x, int y, boolean armed) {
        Unit nearest = null;
        long nearestDistance = Long.MAX_VALUE;

        for (Sighting sighting : this.visible) {
            long distance = IntegerMathUtils.getSquaredDistance(sighting.getX(), sighting.getY(), x, y);

            if (distance < nearestDistance && (!armed || this.getStrength(sighting.getType()) > 0)) {
                Unit unit = sighting.findUnit();

                if (unit != null) {
                    nearest         = unit;
                    nearestDistance = distance;
                }
            }
        }

        return nearest;
    }

    /**
     * Finds the remembered structure nearest to a position.
     *
     * @param x        the x coordinate of the position
     * @param y        the y coordinate of the position
     * @param minimum  the smallest distance of the structure from the avoided position, in world units
     * @param avoidedX the x coordinate of the avoided position
     * @param avoidedY the y coordinate of the avoided position
     * @param place    receives the place of the structure
     * @return {@code true} if a structure was found and written, {@code false} otherwise
     */
    public boolean findNearestStructure(int x, int y, int minimum, int avoidedX, int avoidedY, @NotNull MutablePoint place) {
        long nearestDistance = Long.MAX_VALUE;

        for (Sighting sighting : this.known) {
            long distance = IntegerMathUtils.getSquaredDistance(sighting.getX(), sighting.getY(), x, y);

            if (distance < nearestDistance && this.catalog.isStructure(sighting.getType()) &&
                (minimum <= 0 || !IntegerMathUtils.isWithinDistance(sighting.getX(), sighting.getY(), avoidedX, avoidedY, minimum))) {
                nearestDistance = distance;

                place.set(sighting.getX(), sighting.getY());
            }
        }

        return nearestDistance != Long.MAX_VALUE;
    }


    /**
     * Mixes the sightings into the hash: the unit, type, owner, place and time of each sight.
     *
     * @param hash the hash being computed
     */
    public void contributeStateHash(@NotNull StateHash hash) {
        for (Sighting sighting : this.memory.getSightings()) {
            Unit unit = sighting.findUnit();
            Player owner = sighting.findOwner();

            hash.mix(unit != null ? unit.getIndex() : NO_INDEX);
            hash.mix(this.catalog.indexOf(sighting.getType()));
            hash.mix(owner != null ? owner.getIndex() : NO_INDEX);
            hash.mix(sighting.getX());
            hash.mix(sighting.getY());
            hash.mix(sighting.getSeenTime());
        }
    }

    /**
     * Writes the sightings with the look of each unit when it was seen.
     *
     * @param writer the writer of the snapshot
     */
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        this.memory.writeLocalSnapshot(writer);
    }

    /**
     * Reads the sightings back. The next update sums them up again.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit
     */
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.memory.readLocalSnapshot(reader);
        this.known.clear();
        this.visible.clear();
    }


    /**
     * Adds a remembered unit of a type to the sums.
     */
    private void count(@NotNull UnitType type) {
        int value = this.catalog.getValue(type);
        int armor = this.catalog.getArmor(type);

        if (this.catalog.isStructure(type)) {
            this.structureCount++;

            this.towerCount += this.catalog.isArmed(type) ? 1 : 0;
            this.fortifiedCount += armor >= FORTIFIED_ARMOR ? 1 : 0;

            return;
        }

        this.airStrength += this.catalog.isAirborne(type) ? value : 0;

        if (this.catalog.isFighter(type)) {
            this.armyStrength += value;
            this.contactStrength += this.catalog.isContactFighter(this.catalog.getMainType(type)) ? value : 0;
            this.armoredStrength += armor >= ARMORED_ARMOR ? value : 0;
        }
    }

    private int getStrength(@NotNull UnitType type) {
        if (this.catalog.isStructure(type)) {
            return this.catalog.isArmed(type) ? this.catalog.getValue(type) * TOWER_WEIGHT : 0;
        }

        return this.catalog.isFighter(type) ? this.catalog.getValue(type) : 0;
    }

    private boolean isEnemy(@NotNull Unit unit) {
        Player owner = unit.findOwner();

        return owner != null && this.game.getRelations().isEnemy(this.player, owner);
    }
}
