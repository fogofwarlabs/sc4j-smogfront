package org.fogofwarlabs.sc4j.smogfront.cheat;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.type.CapacityKind;
import org.fogofwarlabs.sc4j.engine.content.type.Faction;
import org.fogofwarlabs.sc4j.engine.content.type.ResourceKind;
import org.fogofwarlabs.sc4j.engine.content.type.TypeRegistry;
import org.fogofwarlabs.sc4j.engine.economy.EconomySystem;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.ControllerKind;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerOutcome;
import org.fogofwarlabs.sc4j.engine.game.PlayerSlot;
import org.fogofwarlabs.sc4j.engine.game.system.GameSystem;
import org.fogofwarlabs.sc4j.engine.game.system.SystemKey;
import org.fogofwarlabs.sc4j.engine.game.tick.TickPhase;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.production.*;
import org.fogofwarlabs.sc4j.engine.state.StateHash;
import org.fogofwarlabs.sc4j.engine.state.StateHashContributor;
import org.fogofwarlabs.sc4j.engine.state.StateScope;
import org.fogofwarlabs.sc4j.engine.state.snapshot.SnapshotContributor;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotReader;
import org.fogofwarlabs.sc4j.engine.state.snapshot.StateSnapshotWriter;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeKind;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.fogofwarlabs.sc4j.smogfront.mode.ProductionHold;
import org.fogofwarlabs.sc4j.smogfront.trigger.CustomMapUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Applies the cheats of a game with one person ({@link Cheat}) and keeps what they changed: whether a cheat was used in the game, and for
 * each player whether the whole map is shown, whether building, training and research run fast and whether the supply limit is lifted.
 * <p>
 * A cheat is refused in a game with more than one person ({@link #isAllowed}). The cheats that give resources add to the player's stock; the
 * supply cheat also gives the player {@value #FREE_SUPPLY} supply of every faction while it is on. A construction of a fast player that
 * advances ({@link ConstructionAdvancingEvent}) advances by {@value #FAST_FACTOR} ticks more than one, so its hit points grow with it. In
 * its tick phase the system takes {@value #FAST_FACTOR} ticks instead of one from the time every unit of a fast player still needs to raise
 * a camp ({@link ModeKind#RAISE}), to make its front queue entry or to finish its research, unless what the unit makes is held
 * ({@link ProductionHold#isHeld}). Every other transformation takes its normal time.
 * <p>
 * The state is part of the game's state hash and snapshot.
 * <p>
 * Determinism contract: the system draws no random value and visits units in pool order.
 */
public final class CheatSystem implements GameSystem, TickPhase, StateHashContributor, SnapshotContributor {
    /**
     * The key of the cheat system of a game.
     */
    public static final @NotNull SystemKey<CheatSystem> KEY = SystemKey.of("smogfront.cheats", CheatSystem.class);

    /**
     * The number of ticks of building, training and research that pass in one tick for a fast player.
     */
    public static final int FAST_FACTOR = 10;
    /**
     * The supply of every faction a player without supply limit gets.
     */
    public static final int FREE_SUPPLY = 10000;

    private static final int USED = 0;
    private static final int FIRST_PLAYER = 1;

    private static final int REVEALED = 1;
    private static final int FAST = 1 << 1;
    private static final int UNLIMITED = 1 << 2;
    private static final int GROUND_REVEALED = 1 << 3;

    /**
     * Takes the ticks a fast player gains in one tick from a remaining time that still runs, down to its last tick.
     */
    private static int shorten(int remaining) {
        return remaining > 1 ? Math.max(1, remaining - (FAST_FACTOR - 1)) : remaining;
    }

    private static <T> @NotNull T requireAttached(@Nullable T value) {
        if (value == null) {
            throw Exceptions.newIllegalStateException("The cheat system is not attached.");
        }

        return value;
    }


    private final @NotNull ResourceKind alloy;
    private final @NotNull ResourceKind condensate;
    private final @NotNull CapacityKind supply;
    private final int supplyLimit;

    private @Nullable Game game;

    private int @NotNull [] state;
    private long revision;

    /**
     * Creates a {@link CheatSystem} instance.
     *
     * @param alloy       the resource kind of the alloy cheat
     * @param condensate  the resource kind of the condensate cheat
     * @param supply      the capacity kind of the supply cheat
     * @param supplyLimit the supply limit of a player without the supply cheat
     */
    public CheatSystem(@NotNull ResourceKind alloy, @NotNull ResourceKind condensate, @NotNull CapacityKind supply, int supplyLimit) {
        this.alloy       = alloy;
        this.condensate  = condensate;
        this.supply      = supply;
        this.supplyLimit = supplyLimit;

        this.game = null;

        this.state    = new int[FIRST_PLAYER];
        this.revision = 0;
    }

    /**
     * Resolves what this system uses from the game. Called once, after every system exists.
     *
     * @param game the game
     */
    @Override
    public void attach(@NotNull Game game) {
        this.game  = game;
        this.state = new int[FIRST_PLAYER + game.getPlayerCount()];

        game.addStateContributor(KEY.getName(), this, StateScope.SHARED);
        game.getEvents().addListener(ConstructionAdvancingEvent.TYPE, this::onConstructionAdvancing);
    }


    /**
     * Checks whether the game takes cheats: at most one of its players is a person.
     *
     * @return {@code true} if cheats are applied, {@code false} if they are refused
     * @throws IllegalStateException if the system is not attached
     */
    public boolean isAllowed() {
        int persons = 0;

        for (PlayerSlot slot : requireAttached(this.game).getPlayerSlots()) {
            if (slot.getControllerKind() == ControllerKind.HUMAN) {
                persons++;
            }
        }

        return persons <= 1;
    }

    /**
     * @return {@code true} if a cheat was applied in the game, {@code false} otherwise
     */
    public boolean isUsed() {
        return this.state[USED] != 0;
    }

    /**
     * Checks whether the whole map with every unit is shown to a player.
     *
     * @param player the player
     * @return {@code true} if the reveal cheat or a trigger shows it, {@code false} otherwise
     */
    public boolean isRevealed(@NotNull Player player) {
        return this.has(player, REVEALED);
    }

    /**
     * Checks whether every position of the map is shown to a player, with or without the units hidden from the player.
     *
     * @param player the player
     * @return {@code true} if the reveal cheat or a trigger shows it, {@code false} otherwise
     */
    public boolean isGroundRevealed(@NotNull Player player) {
        return this.has(player, REVEALED | GROUND_REVEALED);
    }

    /**
     * Checks whether building, training and research run fast for a player.
     *
     * @param player the player
     * @return {@code true} if the fast cheat is on for the player, {@code false} otherwise
     */
    public boolean isFast(@NotNull Player player) {
        return this.has(player, FAST);
    }

    /**
     * Checks whether the supply limit is lifted for a player.
     *
     * @param player the player
     * @return {@code true} if the supply cheat is on for the player, {@code false} otherwise
     */
    public boolean hasNoSupplyLimit(@NotNull Player player) {
        return this.has(player, UNLIMITED);
    }

    /**
     * Sets what a player is shown of the map without marking the game as one with cheats, as the triggers of a map do.
     *
     * @param player the player
     * @param reveal what the player is shown beyond the sight of the player's units
     */
    public void setReveal(@NotNull Player player, @NotNull MapReveal reveal) {
        this.set(player, REVEALED, reveal == MapReveal.ALL);
        this.set(player, GROUND_REVEALED, reveal == MapReveal.DETECTED);
    }


    /**
     * Applies a cheat for a player, unless the game refuses cheats ({@link #isAllowed}), and marks the game as one with cheats.
     *
     * @param player the player
     * @param cheat  the cheat
     * @param amount the amount of a cheat that gives resources, ignored by the other cheats; a negative amount gives nothing
     * @return {@code true} if the cheat was applied, {@code false} if it was refused
     * @throws IllegalStateException if the system is not attached
     */
    public boolean apply(@NotNull Player player, @NotNull Cheat cheat, int amount) {
        Game attachedGame = requireAttached(this.game);
        EconomySystem economy = attachedGame.getSystem(EconomySystem.KEY);

        if (!this.isAllowed() || FIRST_PLAYER + player.getIndex() >= this.state.length) {
            return false;
        }

        switch (cheat) {
            case ALLOY -> economy.setAmount(player, this.alloy, economy.getAmount(player, this.alloy) + Math.max(0, amount));
            case CONDENSATE -> economy.setAmount(player, this.condensate, economy.getAmount(player, this.condensate) + Math.max(0, amount));
            case REVEAL -> this.toggle(player, REVEALED);
            case FAST -> this.toggle(player, FAST);
            case NO_SUPPLY_LIMIT -> {
                this.toggle(player, UNLIMITED);

                TypeRegistry<Faction> factions = attachedGame.getContentDefinition().getTypes(Faction.KIND);

                for (int index = 0; index < factions.getCount(); index++) {
                    economy.addCapacityProvided(player, this.supply, factions.get(index), this.has(player, UNLIMITED) ? FREE_SUPPLY : -FREE_SUPPLY);
                    economy.setCapacityLimit(player, this.supply, factions.get(index),
                                             this.has(player, UNLIMITED) ? EconomySystem.NO_CAPACITY_LIMIT : this.supplyLimit);
                }
            }
            case WIN -> this.win(attachedGame, player);
            case LOSE -> attachedGame.getOutcome().decide(player, PlayerOutcome.DEFEAT);
        }

        if (cheat == Cheat.WIN || cheat == Cheat.LOSE) {
            CustomMapUtils.settleMapPlayers(attachedGame);
        }

        this.state[USED] = 1;
        this.revision++;

        return true;
    }

    /**
     * Runs this phase of the current tick.
     * <p>
     * Shortens the raises the units of the fast players run, and what they train and research unless it is held.
     *
     * @param game the game
     */
    @Override
    public void run(@NotNull Game game) {
        ProductionHold holds = game.getSystem(ProductionHold.KEY);
        ProductionSystem production = game.getSystem(ProductionSystem.KEY);
        ResearchSystem research = game.getSystem(ResearchSystem.KEY);
        TransformationSystem transformations = game.getSystem(TransformationSystem.KEY);
        EntityPool<Unit> pool = game.getPool(Unit.KIND);
        boolean fast = false;

        for (int index = FIRST_PLAYER; index < this.state.length; index++) {
            fast |= (this.state[index] & FAST) != 0;
        }

        if (!fast) {
            return;
        }

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            Player owner = unit.findOwner();

            if (owner == null || !unit.isInGame() || !this.has(owner, FAST)) {
                continue;
            }

            Transformation running = transformations.findRunningTransformation(unit);

            if (running != null && ModeUtils.getKind(game, running) == ModeKind.RAISE) {
                transformations.setRemainingTime(unit, shorten(transformations.getRemainingTime(unit)));
            }

            if (!holds.isHeld(unit)) {
                production.setQueueRemainingTime(unit, shorten(production.getQueueRemainingTime(unit)));
                research.setResearchRemainingTime(unit, shorten(research.getResearchRemainingTime(unit)));
            }
        }
    }

    /**
     * Mixes this part of the simulation state into the hash: whether a cheat was used and the cheats of each player.
     *
     * @param hash  the hash being computed
     * @param scope the scope of the pass, {@link StateScope#SHARED} for the shared state hash or {@link StateScope#MACHINE} for the full one
     */
    @Override
    public void contributeStateHash(@NotNull StateHash hash, @NotNull StateScope scope) {
        hash.mixInts(this.state, 0, this.state.length);
    }

    /**
     * Tests whether this part can write its state concurrently with the other parts of its game that answer {@code true}.
     *
     * @return {@code true}
     */
    @Override
    public boolean canCaptureConcurrently() {
        return true;
    }

    /**
     * Returns the revision of the values this part writes.
     *
     * @return the number of cheats applied and snapshots read so far
     */
    @Override
    public long getSnapshotRevision() {
        return this.revision;
    }

    /**
     * Writes this part of the simulation state: whether a cheat was used and the cheats of each player.
     *
     * @param writer the writer of the snapshot
     */
    @Override
    public void writeSnapshot(@NotNull StateSnapshotWriter writer) {
        writer.writeInts(this.state);
    }

    /**
     * Reads this part of the simulation state back, replacing the current values.
     *
     * @param reader the reader of the snapshot
     * @throws IOException if the snapshot ends early or does not fit the players of the game
     */
    @Override
    public void readSnapshot(@NotNull StateSnapshotReader reader) throws IOException {
        reader.readInts(this.state);

        this.revision++;
    }

    private boolean has(@NotNull Player player, int flag) {
        int index = FIRST_PLAYER + player.getIndex();

        return index < this.state.length && (this.state[index] & flag) != 0;
    }

    private void set(@NotNull Player player, int flag, boolean value) {
        if (this.has(player, flag) != value && FIRST_PLAYER + player.getIndex() < this.state.length) {
            this.toggle(player, flag);

            this.revision++;
        }
    }

    private void toggle(@NotNull Player player, int flag) {
        this.state[FIRST_PLAYER + player.getIndex()] ^= flag;
    }

    /**
     * Decides the game for a player: every enemy of the player that still plays loses, then the player wins.
     */
    private void win(@NotNull Game attachedGame, @NotNull Player player) {
        for (Player other : attachedGame.getPlayers()) {
            if (other != player && attachedGame.getRelations().isEnemy(player, other) &&
                attachedGame.getOutcome().getParticipants().contains(other)) {
                attachedGame.getOutcome().decide(other, PlayerOutcome.DEFEAT);
            }
        }

        attachedGame.getOutcome().decide(player, PlayerOutcome.VICTORY);
    }

    /**
     * Lets the construction of a building of a fast player advance by {@value #FAST_FACTOR} ticks more than one, unless it is held or does
     * not advance in the tick.
     */
    private void onConstructionAdvancing(@NotNull ConstructionAdvancingEvent event) {
        Player owner = event.getBuilding().findOwner();

        if (!event.isCancelled() && event.getAmount() > 0 && owner != null && this.has(owner, FAST)) {
            event.setAmount(event.getAmount() + FAST_FACTOR - 1);
        }
    }
}
