package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.client.view.GameView;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.pool.EntityPool;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.game.PlayerOutcome;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.smogfront.client.hud.ChatPanel;
import org.fogofwarlabs.sc4j.smogfront.client.run.Seat;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.mode.DeploySites;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Tells the person in the message lines what becomes of the other sides and of the person's building vehicles:
 * <ul>
 *     <li>a side other than the person's that is defeated, but none the triggers of a custom map play: the colour of the side as its name, in
 *     that colour, then that it is defeated, with a mark after the name of an ally of the person, such as {@code Red (ally) is defeated.};</li>
 *     <li>a unit of the person that gives up its site or a producer of the person that refuses one ({@link DeploySites#getRefusal}): the
 *     reason, a taken site, a site the structure may not stand on, a site without a way to it or a drop-off site too near the resources.</li>
 * </ul>
 * Without a person every defeated side is told and no refusal.
 */
public final class GameNotices {
    private static final int OPAQUE = 0xFF;

    private final @NotNull Game game;
    private final @NotNull GameView view;
    private final @NotNull ChatPanel messages;
    private final @NotNull GameTexts texts;

    private final @NotNull List<@NotNull Seat> seats;
    private final @Nullable Player person;

    private final boolean @NotNull [] told;
    private final int @NotNull [] refusals;

    /**
     * Creates a {@link GameNotices} instance.
     *
     * @param game     the game
     * @param view     the read-only view of the game, which gives the colours of the sides
     * @param messages the message lines
     * @param texts    the game's texts
     * @param seats    the playing sides of the game
     * @param person   the person's player, or {@code null} for a screen without a person
     */
    public GameNotices(@NotNull Game game, @NotNull GameView view, @NotNull ChatPanel messages, @NotNull GameTexts texts,
                       @NotNull List<@NotNull Seat> seats, @Nullable Player person) {
        this.game     = game;
        this.view     = view;
        this.messages = messages;
        this.texts    = texts;

        this.seats  = List.copyOf(seats);
        this.person = person;

        this.told     = new boolean[seats.size()];
        this.refusals = new int[game.getPool(Unit.KIND).getCapacity() + 1];
    }

    /**
     * Tells what happened since the last update: the sides defeated since then and the new refusals of the person's units.
     */
    public void update() {
        this.tellDefeats();

        if (this.person != null) {
            this.tellRefusals(this.person);
        }
    }

    private void tellDefeats() {
        List<GameText> colors = GameText.COLOR_NAMES;

        for (int index = 0; index < this.seats.size(); index++) {
            Seat seat = this.seats.get(index);
            Player player = seat.getPlayer();
            boolean defeated = this.game.getOutcome().getOutcome(player) == PlayerOutcome.DEFEAT;

            if (this.told[index] || !defeated || player == this.person || seat.isMapControlled()) {
                continue;
            }

            String name = this.texts.get(colors.get(Math.floorMod(seat.getSlot().getColorIndex(), colors.size())));
            boolean ally = this.person != null && this.view.getRelations().isAlly(this.person, player);
            int color = this.view.getPlayerView(player).getColor() << Byte.SIZE | OPAQUE;

            this.told[index] = true;

            this.messages.addSideNotice(ally ? this.texts.format(GameText.NOTICE_ALLY, name) : name, color, this.texts.get(GameText.NOTICE_DEFEATED));
        }
    }

    private void tellRefusals(@NotNull Player owner) {
        EntityPool<Unit> pool = this.game.getPool(Unit.KIND);
        DeploySites sites = this.game.getSystem(DeploySites.KEY);

        for (Unit unit = pool.findFirstUsed(); unit != null; unit = pool.findNextUsed(unit)) {
            int refusal = unit.isInGame() && unit.findOwner() == owner ? sites.getRefusal(unit) : DeploySites.NO_REFUSAL;
            int index = unit.getIndex();

            if (refusal != this.refusals[index] && refusal != DeploySites.NO_REFUSAL) {
                this.messages.addMessage(this.texts.get(switch (refusal) {
                    case DeploySites.SITE_TAKEN -> GameText.NOTICE_SITE_TAKEN;
                    case DeploySites.NO_WAY -> GameText.NOTICE_NO_WAY;
                    case DeploySites.NEAR_RESOURCES -> GameText.NOTICE_NEAR_RESOURCES;
                    default -> GameText.NOTICE_SITE_REFUSED;
                }));
            }

            this.refusals[index] = refusal;
        }
    }
}
