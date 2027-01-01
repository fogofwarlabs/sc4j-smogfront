package org.fogofwarlabs.sc4j.smogfront.computer;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.computer.ComputerController;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.StateHashContributor;
import org.fogofwarlabs.sc4j.engine.state.StateScope;
import org.fogofwarlabs.sc4j.engine.state.snapshot.SnapshotContributor;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.engine.visibility.VisibilitySystem;
import org.fogofwarlabs.sc4j.smogfront.computer.ability.*;
import org.fogofwarlabs.sc4j.smogfront.computer.army.*;
import org.fogofwarlabs.sc4j.smogfront.computer.economy.*;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.FactionKit;
import org.fogofwarlabs.sc4j.smogfront.computer.kit.UnitCatalog;
import org.fogofwarlabs.sc4j.smogfront.computer.sight.MapKnowledge;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.List;

/**
 * Plays one computer slot of a game: the computer controller of the game for either faction. The controller decides every few ticks, as its
 * level sets ({@link ComputerLevel#getDecisionInterval()}): it refreshes the world of its player, enters the enemy units the player sees
 * into its memory and runs its parts in a fixed order. Each part has one job:
 * <ul>
 *     <li>{@link DefencePart} measures the threat at the bases;</li>
 *     <li>{@link EconomyPart} keeps the workers, {@link SupplyPart} the supply;</li>
 *     <li>{@link BuildPart} chooses the next structure, {@link SitePlanner} its site, {@link RelocatePart} moves packed structures,
 *     {@link CampPart} keeps and raises the camps of a faction whose army comes in bands;</li>
 *     <li>{@link ResearchPart} researches, {@link ProductionPart} trains the army, {@link AbilityPart} uses the abilities of its units;</li>
 *     <li>{@link ScoutPart} scouts, {@link ArmyPart} leads the army, {@link SmudgePart} puts smog makers ahead of it, {@link FocusPart}
 *     focuses its fire, {@link HarassPart} raids;</li>
 *     <li>{@link FortifyPart}, {@link StancePart}, {@link DevicePart} and {@link ModulePart} use the other abilities of the faction;</li>
 *     <li>{@link RepairPart} repairs, {@link SalvagePart} takes the wrecks and {@link LiftPart} lifts them home.</li>
 * </ul>
 * The parts that spend resources run from the most to the least urgent, and a part that saves for a plan keeps the later ones from spending
 * its cost ({@link ComputerWorld#reserve}).
 * <p>
 * Determinism contract: the controller gives its commands as its player's own requests, reads only what its player sees and draws only from the
 * game's random source. What it keeps between decisions is in the state hash and in the snapshot.
 */
public final class SmogfrontComputerController implements ComputerController, StateHashContributor, SnapshotContributor {
    /**
     * The index of the opening before the controller has drawn one.
     */
    private static final int NO_OPENING = -1;

    private final @NotNull Player player;
    private final @NotNull ComputerLevel level;
    private final @NotNull ComputerWorld world;
    private final @NotNull SiteOrders orders;

    private final @NotNull List<@NotNull ComputerPart> parts;

    private int nextDecisionTick;
    private int openingIndex;

    /**
     * Creates a {@link SmogfrontComputerController} instance for a player of a game, with the level the game's setup gives the player's slot
     * ({@link ComputerLevelUtils}) and an opening it draws from the game's random source at its first decision.
     *
     * @param content the content of the mod
     * @param game    the game
     * @param player  the player
     * @throws IllegalArgumentException if the player has no slot with a faction
     */
    public SmogfrontComputerController(@NotNull SmogfrontContent content, @NotNull Game game, @NotNull Player player) {
        PlayerSlot slot = game.findSlot(player);
        Faction faction = slot != null ? slot.findFaction() : null;

        if (slot == null || faction == null) {
            throw Exceptions.newIllegalArgumentException("The computer player {0} has no slot with a faction.", player);
        }

        UnitCatalog catalog = new UnitCatalog(content, game);
        MapKnowledge map = new MapKnowledge(catalog, game);
        FieldCensus census = new FieldCensus(map);

        this.player = player;
        this.level  = ComputerLevelUtils.getLevel(game.getSetup().getOptions(), slot.getSlotIndex());
        this.world  = new ComputerWorld(game, content, player, this.level, new FactionKit(catalog, content, game, faction), map);
        this.orders = new SiteOrders();

        this.parts = List.of(new DefencePart(), new EconomyPart(census), new SupplyPart(this.orders), new RelocatePart(this.orders, census),
                             new BuildPart(this.orders, census), new CampPart(this.orders), new ResearchPart(), new ProductionPart(),
                             new AbilityPart(), new ScoutPart(this.level), new ArmyPart(), new SmudgePart(this.orders),
                             new FocusPart(), new HarassPart(), new FortifyPart(), new StancePart(), new DevicePart(), new RepairPart(),
                             new SalvagePart(), new LiftPart(), new ModulePart());

        this.nextDecisionTick = 0;
        this.openingIndex     = NO_OPENING;
    }

    /**
     * @return the player this controller plays
     */
    @Override
    public @NotNull Player getPlayer() {
        return this.player;
    }

    /**
     * @return the level of the player
     */
    public @NotNull ComputerLevel getLevel() {
        return this.level;
    }

    /**
     * @return the world of the player, with the counts of what the player did
     */
    public @NotNull ComputerWorld getWorld() {
        return this.world;
    }


    /**
     * Runs the decisions of this computer player in its system's tick phase.
     * <p>
     * Decides at the ticks the player's level sets and does nothing in between.
     *
     * @param game the game
     */
    @Override
    public void update(@NotNull Game game) {
        if (game.getTick() < this.nextDecisionTick) {
            return;
        }

        this.nextDecisionTick = game.getTick() + this.level.getDecisionInterval();

        if (this.openingIndex == NO_OPENING) {
            this.openingIndex = game.getRandom().nextRange(0, Opening.OPENINGS.size() - 1);

            this.world.setOpening(Opening.OPENINGS.get(this.openingIndex));
        }

        this.world.getMap().bind(game);
        this.world.refresh();

        if (this.world.getUnits().isEmpty()) {
            return;
        }

        this.world.getMemory().update(game.getSystem(VisibilitySystem.KEY));

        for (int index = 0; index < this.parts.size(); index++) {
            this.parts.get(index).update(this.world);
        }
    }


    /**
     * Mixes this part of the simulation state into the hash, as the pass of a scope holds it.
     * <p>
     * Mixes the tick of the next decision, the memory, marks, army status and counts of the player and the state of the parts.
     *
     * @param hash  the hash being computed
     * @param scope the scope of the pass, {@link StateScope#SHARED} for the shared state hash or {@link StateScope#MACHINE} for the full one
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash, @NotNull StateScope scope) {
        hash.mix(this.nextDecisionTick).mix(this.openingIndex);

        this.world.getMemory().contributeStateHash(hash);
        this.world.getMarks().contributeStateHash(hash);
        this.world.getArmy().contributeStateHash(hash);
        this.world.getTally().contributeStateHash(hash);
        this.orders.contributeStateHash(hash);

        for (int index = 0; index < this.parts.size(); index++) {
            this.parts.get(index).contributeStateHash(hash);
        }
    }

    /**
     * Writes this part of the simulation state.
     * <p>
     * Writes the tick of the next decision, the opening, the memory with the look of each sighting, the marks, army status and counts of the
     * player, the orders and the state of the parts.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInt(this.nextDecisionTick);
        writer.writeInt(this.openingIndex);

        this.world.getMemory().writeSnapshot(writer);
        this.world.getMarks().writeSnapshot(writer);
        this.world.getArmy().writeSnapshot(writer);
        this.world.getTally().writeSnapshot(writer);
        this.orders.writeSnapshot(writer);

        for (int index = 0; index < this.parts.size(); index++) {
            this.parts.get(index).writeSnapshot(writer);
        }
    }

    /**
     * Reads this part of the simulation state back, replacing the current values.
     * <p>
     * Reads what {@link #writeSnapshot} wrote.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or its values do not fit this part
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        this.nextDecisionTick = reader.readInt();
        this.openingIndex     = reader.readInt();

        if (this.openingIndex >= Opening.OPENINGS.size()) {
            throw Exceptions.newIOException("The state snapshot names the opening {0} of {1}.", this.openingIndex, Opening.OPENINGS.size());
        }

        this.world.setOpening(Opening.OPENINGS.get(Math.max(0, this.openingIndex)));

        this.world.getMemory().readSnapshot(reader);
        this.world.getMarks().readSnapshot(reader);
        this.world.getArmy().readSnapshot(reader);
        this.world.getTally().readSnapshot(reader);
        this.orders.readSnapshot(reader);

        for (int index = 0; index < this.parts.size(); index++) {
            this.parts.get(index).readSnapshot(reader);
        }
    }
}
