package org.fogofwarlabs.sc4j.smogfront.client.hud;

import org.fogofwarlabs.sc4j.engine.action.ActionVerdict;
import org.fogofwarlabs.sc4j.engine.action.PlayerActions;
import org.fogofwarlabs.sc4j.engine.client.command.*;
import org.fogofwarlabs.sc4j.engine.client.game.ScreenNotices;
import org.fogofwarlabs.sc4j.engine.client.hud.*;
import org.fogofwarlabs.sc4j.engine.client.input.Hotkey;
import org.fogofwarlabs.sc4j.engine.client.input.Key;
import org.fogofwarlabs.sc4j.engine.client.text.StyledText;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.table.TypeTable;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.entity.Unit;
import org.fogofwarlabs.sc4j.engine.entity.UnitLifecycleState;
import org.fogofwarlabs.sc4j.engine.game.Game;
import org.fogofwarlabs.sc4j.engine.player.Player;
import org.fogofwarlabs.sc4j.engine.rules.StandardCommands;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.visibility.SightingMemory;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontAbilitySystem;
import org.fogofwarlabs.sc4j.smogfront.client.*;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameText;
import org.fogofwarlabs.sc4j.smogfront.client.text.GameTexts;
import org.fogofwarlabs.sc4j.smogfront.content.HudProperties;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Supplier;

/**
 * Creates the buttons of the game's command card, each in the slot of its meaning: the slots {@code 1} to {@code 9} count row by row from
 * the top left of the three by three card. A button whose action is refused keeps its slot; the card greys it.
 * <p>
 * Units: the orders of the content with a slot ({@link HudProperties#getSlot}), which are move, stop, attack (attack-move on the ground),
 * patrol and hold in the slots 1 to 5 for every selection with a unit that is no structure, and gather in the slot 6 while every such unit
 * is a worker. The slot {@value #UNIT_ABILITY_SLOT} holds the button that opens the page of what a worker builds, or else the mode switch
 * of the selected units if each of them has one; a unit that turns into a structure on a site is asked for the site
 * ({@link SiteDeployAction}). The repair order and the shutdown order have their slots from the content and show while every selected
 * unit offers them. A mode switch whose order has a slot in the content, such as a module swap, shows in that slot while a selected unit
 * offers it, beside the other buttons; so do the abilities ({@link AbilityAction}) and the transport orders ({@link CargoAction}).
 * <p>
 * Structures: a selection of structures of one type shows what the structure trains and researches, each in the slot of the content, and
 * the button that opens the page of the products that stand on a page ({@link HudProperties#PAGE}) in the page slot of the structure's type
 * ({@link HudProperties#PAGE_SLOT}). Every selection of structures shows the rally point in the slot {@value #RALLY_SLOT} while one of them
 * trains, the mode switch one of them offers in the slot {@value #STRUCTURE_MODE_SLOT}, and cancel in the slot {@value #LAST_SLOT} while one
 * of them makes something or has something left in its queue, greyed while there is nothing to cancel. A structure under construction
 * shows cancel alone.
 * <p>
 * A page ({@link CommandPage}) shows its entries in the slots of the content and the back button in the slot {@value #LAST_SLOT}. A worker that
 * builds advanced buildings ({@link HudProperties#ADVANCED}) shows them on a second page, which the button in the slot {@value #LAST_SLOT} of
 * its first page opens, with the key V, in place of the back button. The entry of a unit that turns into a structure on a site asks for the
 * site ({@link SiteVehicleAction}).
 * <p>
 * The key of each button is the one of the content ({@link HudProperties#getHotkey}); rally has R, the page button B, cancel and back
 * Escape. A button whose slot is taken or missing takes the next free slot, one whose key is taken has none. The tooltip line of a button is its
 * description ({@link CommandButton#findDescription}).
 */
public final class SlotCardSource implements CommandCardSource {
    /**
     * The subject of the picture of the button that opens a page ({@link HudIcons#COMMAND}).
     */
    public static final @NotNull String BUILD_COMMAND = "build";
    /**
     * The subject of the picture of the button that opens the advanced page of what a worker builds ({@link HudIcons#COMMAND}).
     */
    public static final @NotNull String ADVANCED_COMMAND = "advanced-build";
    /**
     * The subject of the picture of the button that closes a page ({@link HudIcons#COMMAND}).
     */
    public static final @NotNull String BACK_COMMAND = "back";

    /**
     * The slot of the page button of a unit and of the mode switch of a unit.
     */
    public static final int UNIT_ABILITY_SLOT = 7;
    /**
     * The slot of the rally point of a structure.
     */
    public static final int RALLY_SLOT = 7;
    /**
     * The slot of the mode switch of a structure.
     */
    public static final int STRUCTURE_MODE_SLOT = 8;
    /**
     * The slot of cancel and of back.
     */
    public static final int LAST_SLOT = HudProperties.LAST_SLOT;

    private static final int COLUMNS = GameHudLayout.COMMAND_COLUMNS;

    private static final int NO_MODIFIERS = 0;
    private static final int BUILD_KEY = 'b';
    private static final int ADVANCED_KEY = 'v';
    private static final int RALLY_KEY = 'r';

    /**
     * Cancels what the selected units make and is refused while they make nothing.
     */
    private final class GuardedCancelAction implements CommandAction {
        /**
         * @return {@code false} always: the action runs at once
         */
        @Override
        public boolean isTargeted() {
            return false;
        }

        /**
         * Submits the action's commands. A targeted action stays the pending action of the issuer's targeting mode while it is issued; if it
         * refuses the target, it keeps waiting for another.
         * <p>
         * Submits the commands of the engine's cancel action.
         *
         * @param issuer the issuer with the local player, the selection and the command sink
         * @param target the target the player pointed at, or {@code null} for an action without a target
         * @param queued whether the commands queue after the units' current orders
         * @return {@code true} if the action took the target or ran without one, {@code false} if it refused the target
         */
        @Override
        public boolean issue(@NotNull CommandIssuer issuer, @Nullable CommandTarget target, boolean queued) {
            return SlotCardSource.this.cancel.issue(issuer, target, queued);
        }

        /**
         * Finds why the action cannot run for the issuer's player and selection. The default returns {@code null}.
         * <p>
         * The action is refused while no selected unit of the issuer's player makes something that can be cancelled.
         *
         * @param issuer the issuer with the local player and the selection
         * @return the refused verdict {@link ActionVerdict#UNSUPPORTED}, or {@code null} if the action may run
         */
        @Override
        public @Nullable ActionVerdict findRefusal(@NotNull CommandIssuer issuer) {
            Player player = issuer.findPlayer();

            for (Unit unit : issuer.getSelection().getUnits()) {
                if (player != null && SlotCardSource.this.cancel.canCancel(player, unit)) {
                    return null;
                }
            }

            return ActionVerdict.UNSUPPORTED;
        }
    }

    /**
     * Collects the buttons of one card: each button in the cell of its slot while the slot is free, else without cell, and with its key while
     * no earlier button has it.
     */
    private static final class Card {
        private final int capacity;

        private final @NotNull List<@NotNull CommandButton> buttons;
        private final @NotNull Set<@NotNull Integer> slots;
        private final @NotNull Set<@NotNull Hotkey> keys;

        private Card(int capacity) {
            this.capacity = capacity;

            this.buttons = new ArrayList<>();
            this.slots   = new HashSet<>();
            this.keys    = new HashSet<>();
        }

        private void add(@NotNull String label, @NotNull String tip, @Nullable Hotkey hotkey, int slot, @NotNull CommandAction action,
                         CommandButton.@NotNull IconLookup icon) {
            if (this.buttons.size() >= this.capacity) {
                return;
            }

            CommandButton.Builder builder = new CommandButton.Builder(label, action).setIcon(icon);

            if (!tip.isEmpty()) {
                builder.setDescription(StyledText.of(tip));
            }

            if (hotkey != null && this.keys.add(hotkey)) {
                builder.setHotkey(hotkey);
            }

            if (slot >= HudProperties.FIRST_SLOT && slot <= this.capacity && this.slots.add(slot)) {
                builder.setCell((slot - 1) % COLUMNS, (slot - 1) / COLUMNS);
            }

            this.buttons.add(builder.build());
        }
    }


    private final @NotNull Game game;
    private final @NotNull SmogfrontContent content;
    private final @NotNull GameTexts texts;

    private final @NotNull TypeTable<UnitType> unitTypes;
    private final @NotNull PlayerActions offers;

    private final @NotNull List<@NotNull OrderType> orders;
    private final @NotNull List<@NotNull OrderAction> orderActions;
    private final @NotNull OrderType gather;
    private final @NotNull OrderType build;

    private final @NotNull List<@NotNull ModeSwitchAction> modeActions;
    private final @NotNull ShutdownAction shutdown;
    private final @NotNull RepairAction repair;
    private final @NotNull List<@NotNull AbilityAction> abilityActions;
    private final @NotNull List<@NotNull CargoAction> cargoActions;

    private final @NotNull RallyAction rally;
    private final @NotNull CancelAction cancel;
    private final @NotNull CommandAction guardedCancel;

    private final @NotNull Map<@NotNull UnitType, @NotNull TrainAction> trainActions;
    private final @NotNull Map<@NotNull UnitType, @NotNull SiteVehicleAction> siteActions;
    private final @NotNull Map<@NotNull UnitType, @NotNull SiteDeployAction> deployActions;
    private final @NotNull Map<@NotNull UnitType, @NotNull CommandAction> constructActions;
    private final @NotNull Map<@NotNull ContentType, @NotNull CommandAction> researchActions;

    private final @NotNull SiteQueue sites;
    private final @NotNull ScreenNotices notices;

    private final @NotNull CommandPage advancedPage;
    private final @NotNull CommandAction openPage;
    private final @NotNull CommandAction openAdvancedPage;
    private final @NotNull CommandAction closePage;

    /**
     * Creates a {@link SlotCardSource} instance.
     *
     * @param game       the game
     * @param content    the game's content, which gives the keys and slots
     * @param texts      the game's texts, which give the labels and tooltip lines
     * @param display    the command display that shows the buttons and keeps the open page
     * @param remembered gives the memory of what the person saw, which the shutdown action may point at
     * @param sites      the sites the person gave workers, which the construction actions queue
     * @param notices    the notices of the screen, which report the targets the actions refuse
     */
    public SlotCardSource(@NotNull Game game, @NotNull SmogfrontContent content, @NotNull GameTexts texts, @NotNull CommandDisplay display,
                          @NotNull Supplier<@Nullable SightingMemory> remembered, @NotNull SiteQueue sites, @NotNull ScreenNotices notices) {
        StandardOrders standard = content.getOrders();
        StandardCommands commands = content.getCommands();

        this.game    = game;
        this.content = content;
        this.texts   = texts;

        this.unitTypes = game.getContent().getTable(UnitType.KIND);
        this.offers    = game.getPlayerActions();

        this.orders       = List.of(standard.getType(StandardOrder.MOVE), standard.getType(StandardOrder.STOP),
                                    standard.getType(StandardOrder.ATTACK), standard.getType(StandardOrder.PATROL),
                                    standard.getType(StandardOrder.HOLD_POSITION), standard.getType(StandardOrder.GATHER));
        this.orderActions = List.of(
                new OrderAction(game, commands.getOrderCommand(), standard.getType(StandardOrder.MOVE), null, true),
                new OrderAction(game, commands.getOrderCommand(), standard.getType(StandardOrder.STOP), null, false),
                new OrderAction(game, commands.getOrderCommand(), standard.getType(StandardOrder.ATTACK), standard.getType(StandardOrder.ATTACK_MOVE),
                                true),
                new OrderAction(game, commands.getOrderCommand(), standard.getType(StandardOrder.PATROL), null, true),
                new OrderAction(game, commands.getOrderCommand(), standard.getType(StandardOrder.HOLD_POSITION), null, false),
                new OrderAction(game, commands.getOrderCommand(), standard.getType(StandardOrder.GATHER), null, true)
        );
        this.gather       = standard.getType(StandardOrder.GATHER);
        this.build        = standard.getType(StandardOrder.BUILD);

        this.modeActions    = new ArrayList<>();
        this.shutdown       = new ShutdownAction(game, commands.getOrderCommand(), remembered, notices);
        this.repair         = new RepairAction(game, commands.getOrderCommand(), notices);
        this.abilityActions = new ArrayList<>();
        this.cargoActions   = new ArrayList<>();

        this.rally         = new RallyAction(game, commands.getRallyCommand());
        this.cancel        = new CancelAction(game, commands.getCancelCommand(), commands.getCancelResearchCommand());
        this.guardedCancel = new GuardedCancelAction();

        this.trainActions     = new HashMap<>();
        this.siteActions      = new HashMap<>();
        this.deployActions    = new HashMap<>();
        this.constructActions = new HashMap<>();
        this.researchActions  = new HashMap<>();

        this.sites   = sites;
        this.notices = notices;

        this.advancedPage     = new CommandPage();
        this.openPage         = new OpenPageAction(display, new CommandPage());
        this.openAdvancedPage = new OpenPageAction(display, this.advancedPage);
        this.closePage        = new OpenPageAction(display, CommandPage.ROOT);

        for (OrderType order : content.getModeOrders()) {
            this.modeActions.add(new ModeSwitchAction(game, commands.getOrderCommand(), order));
        }

        this.createAbilityActions(game, commands);
    }

    /**
     * Creates the actions of the ability orders and of the transport orders of the content, in the order of the content.
     */
    private void createAbilityActions(@NotNull Game game, @NotNull StandardCommands commands) {
        StandardOrders standard = this.content.getOrders();

        for (OrderType order : this.content.getOrderTypes()) {
            if (SmogfrontAbilitySystem.isAbility(game, order)) {
                this.abilityActions.add(new AbilityAction(game, commands.getOrderCommand(), order, this.notices));
            }
        }

        for (OrderType order : List.of(standard.getType(StandardOrder.LOAD), standard.getType(StandardOrder.UNLOAD), this.content.getLiftOrder())) {
            this.cargoActions.add(new CargoAction(game, commands.getOrderCommand(), order, this.notices));
        }
    }

    /**
     * @return the action that sets the rally point of the selected structures
     */
    public @NotNull RallyAction getRallyAction() {
        return this.rally;
    }

    /**
     * @return the engine's action that cancels what the selected units make, which a production queue shares
     */
    public @NotNull CancelAction getCancelAction() {
        return this.cancel;
    }

    /**
     * Finds the order a button stands for on the card: the order its action issues, and the build order for the button that opens the page
     * of what a worker builds.
     *
     * @param button the button
     * @return the order, or {@code null} for a button that stands for none
     */
    public @Nullable OrderType findOrder(@NotNull CommandButton button) {
        CommandAction action = button.getAction();

        return action == this.openPage ? this.build : action.findOrderType();
    }

    private boolean isStructure(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null && this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.STRUCTURE);
    }

    private boolean isWorker(@NotNull Unit unit) {
        UnitType type = unit.findType();

        return type != null && this.unitTypes.has(UnitProperties.TAGS, type, UnitTag.WORKER);
    }

    private int findSlot(@NotNull ContentType type) {
        HudProperties properties = HudProperties.find(type);
        Integer slot = properties != null ? this.content.findValue(type, properties.getSlot()) : null;

        return slot != null ? slot : HudProperties.NO_SLOT;
    }

    private @Nullable Hotkey findHotkey(@NotNull ContentType type) {
        String key = this.content.getHotkey(type);

        return key.isEmpty() ? null : Hotkey.ofCharacter(key.codePointAt(0), NO_MODIFIERS);
    }

    /**
     * Checks whether the button that makes a unit type stands on the page of what makes it: what a worker builds, and a trained type with
     * the page property.
     */
    private boolean isPaged(@NotNull Unit maker, @NotNull UnitType made) {
        return this.offers.getConstructionOffers(maker).contains(made) || Boolean.TRUE.equals(this.content.findValue(made, HudProperties.PAGE));
    }

    private boolean hasPage(@NotNull Unit maker) {
        if (!this.offers.getConstructionOffers(maker).isEmpty()) {
            return true;
        }

        for (UnitType made : this.offers.getTrainingOffers(maker)) {
            if (this.isPaged(maker, made)) {
                return true;
            }
        }

        return false;
    }


    /**
     * Creates the buttons for a selection with the page closed ({@link CommandPage#ROOT}).
     *
     * @param player    the local player
     * @param selection the selected units in selection order, not empty
     * @param capacity  the number of cells of the command card, the maximum button count
     * @return the buttons, each in the cell of its slot; none for a selection without a unit of the player
     */
    @Override
    public @NotNull List<@NotNull CommandButton> createButtons(@NotNull Player player, @NotNull List<@NotNull Unit> selection, int capacity) {
        return this.createButtons(player, selection, capacity, CommandPage.ROOT);
    }

    /**
     * Creates the buttons for a selection and the open page. The page shows what the unit that leads the selection makes.
     *
     * @param player    the local player
     * @param selection the selected units in selection order, not empty
     * @param capacity  the number of cells of the command card, the maximum button count
     * @param page      the open page, {@link CommandPage#ROOT} while no other page is open
     * @return the buttons, each in the cell of its slot; none for a selection without a unit of the player
     */
    @Override
    public @NotNull List<@NotNull CommandButton> createButtons(@NotNull Player player, @NotNull List<@NotNull Unit> selection, int capacity,
                                                               @NotNull CommandPage page) {
        Card card = new Card(capacity);
        Unit mover = this.findLead(player, selection, false);
        Unit lead = mover != null ? mover : this.findLead(player, selection, true);

        if (lead == null) {
            return card.buttons;
        }

        if (lead.getLifecycleState() == UnitLifecycleState.UNDER_CONSTRUCTION) {
            this.addCancel(card);
        } else if (page != CommandPage.ROOT) {
            this.addPage(card, lead, page == this.advancedPage);
        } else if (mover != null) {
            this.addUnitButtons(card, player, selection, mover);
        } else {
            this.addStructureButtons(card, player, selection, lead);
        }

        return card.buttons;
    }

    /**
     * Checks whether a unit counts for a card of a player: a unit of the player with a type, which is a structure or is none as asked.
     */
    private boolean counts(@NotNull Player player, @NotNull Unit unit, boolean structure) {
        return unit.findOwner() == player && unit.findType() != null && this.isStructure(unit) == structure;
    }

    /**
     * Finds the unit that leads a selection for the card: the first selected unit that counts.
     *
     * @return the unit, or {@code null} if no selected unit counts
     */
    private @Nullable Unit findLead(@NotNull Player player, @NotNull List<@NotNull Unit> selection, boolean structure) {
        for (Unit unit : selection) {
            if (this.counts(player, unit, structure)) {
                return unit;
            }
        }

        return null;
    }

    private boolean isUniform(@NotNull Player player, @NotNull List<@NotNull Unit> selection, @NotNull Unit lead, boolean structure) {
        for (Unit unit : selection) {
            if (this.counts(player, unit, structure) && unit.findType() != lead.findType()) {
                return false;
            }
        }

        return true;
    }

    private void addUnitButtons(@NotNull Card card, @NotNull Player player, @NotNull List<@NotNull Unit> selection, @NotNull Unit lead) {
        boolean workers = true;

        for (Unit unit : selection) {
            workers &= !this.counts(player, unit, false) || this.isWorker(unit);
        }

        for (int index = 0; index < this.orders.size(); index++) {
            OrderType order = this.orders.get(index);

            if (order != this.gather || workers) {
                this.addOrder(card, order, this.orderActions.get(index), this.findSlot(order));
            }
        }

        if (this.isUniform(player, selection, lead, false) && this.hasPage(lead)) {
            this.addPageButton(card, UNIT_ABILITY_SLOT);
        } else {
            this.addUnitSwitch(card, player, selection);
        }

        boolean stopping = true;
        boolean repairing = true;

        for (Unit unit : selection) {
            stopping &= !this.counts(player, unit, false) || this.shutdown.isOffered(player, unit);
            repairing &= !this.counts(player, unit, false) || this.repair.isOffered(player, unit);
        }

        if (repairing) {
            this.addOrder(card, this.content.getRepairOrder(), this.repair, this.findSlot(this.content.getRepairOrder()));
        }

        this.addSlottedSwitches(card, player, selection);

        if (stopping) {
            this.addOrder(card, this.content.getShutdownOrder(), this.shutdown, this.findSlot(this.content.getShutdownOrder()));
        }

        this.addAbilities(card, player, selection);
    }

    /**
     * Adds every ability and transport order a selected unit that is no structure offers, in the slot of the content.
     */
    private void addAbilities(@NotNull Card card, @NotNull Player player, @NotNull List<@NotNull Unit> selection) {
        for (AbilityAction action : this.abilityActions) {
            for (Unit unit : selection) {
                if (this.counts(player, unit, false) && action.isOffered(player, unit)) {
                    this.addOrder(card, action.findOrderType(), action, this.findSlot(action.findOrderType()));

                    break;
                }
            }
        }

        for (CargoAction action : this.cargoActions) {
            for (Unit unit : selection) {
                if (this.counts(player, unit, false) && action.isOffered(player, unit)) {
                    this.addOrder(card, action.findOrderType(), action, this.findSlot(action.findOrderType()));

                    break;
                }
            }
        }
    }

    /**
     * Adds every mode switch a selected unit that is no structure offers and whose order has a slot in the content, in that slot.
     */
    private void addSlottedSwitches(@NotNull Card card, @NotNull Player player, @NotNull List<@NotNull Unit> selection) {
        for (ModeSwitchAction action : this.modeActions) {
            int slot = this.findSlot(action.findOrderType());

            if (slot == HudProperties.NO_SLOT) {
                continue;
            }

            for (Unit unit : selection) {
                if (this.counts(player, unit, false) && action.isOffered(player, unit)) {
                    this.addOrder(card, action.findOrderType(), action, slot);

                    break;
                }
            }
        }
    }

    /**
     * Adds the mode switch of the selected units, if each of them has one: the order that asks for the site of a unit that turns into a
     * structure there ({@link SiteDeployAction}), for the first selected unit of such a type, else the first mode switch a unit offers.
     */
    private void addUnitSwitch(@NotNull Card card, @NotNull Player player, @NotNull List<@NotNull Unit> selection) {
        UnitType sited = null;
        UnitType structure = null;

        for (Unit unit : selection) {
            UnitType type = unit.findType();

            if (!this.counts(player, unit, false) || type == null) {
                continue;
            }

            UnitType found = ModeUtils.findSiteStructure(this.game, type);

            if (found == null && !this.hasModeSwitch(player, unit)) {
                return;
            }

            if (found != null && sited == null) {
                sited     = type;
                structure = found;
            }
        }

        if (sited == null || structure == null) {
            this.addModeSwitch(card, player, selection, false, UNIT_ABILITY_SLOT);

            return;
        }

        SiteDeployAction action = this.deployActions.get(sited);

        if (action == null) {
            action = new SiteDeployAction(this.game, this.content.getCommands().getOrderCommand(), this.content.getDeployAtOrder(), sited, structure);

            this.deployActions.put(sited, action);
        }

        this.addOrder(card, this.content.getDeployAtOrder(), action, UNIT_ABILITY_SLOT);
    }

    /**
     * Checks whether a unit offers a mode switch whose order has no slot of its own in the content.
     */
    private boolean hasModeSwitch(@NotNull Player player, @NotNull Unit unit) {
        for (ModeSwitchAction action : this.modeActions) {
            if (this.findSlot(action.findOrderType()) == HudProperties.NO_SLOT && action.isOffered(player, unit)) {
                return true;
            }
        }

        return false;
    }

    private void addStructureButtons(@NotNull Card card, @NotNull Player player, @NotNull List<@NotNull Unit> selection, @NotNull Unit lead) {
        boolean uniform = this.isUniform(player, selection, lead, true);
        boolean training = false;
        boolean making = false;

        for (Unit unit : selection) {
            if (this.counts(player, unit, true)) {
                training |= this.rally.isProducer(unit);
                making |= !this.offers.getTrainingOffers(unit).isEmpty() || !this.offers.getResearchOffers(unit).isEmpty() ||
                          !this.offers.getUpgradeOffers(unit).isEmpty() || this.cancel.canCancel(player, unit);
            }
        }

        if (uniform) {
            this.addProducts(card, player, lead);
        }

        if (training) {
            this.addCommand(card, GameText.CARD_RALLY, GameText.CARD_RALLY_TIP, Hotkey.ofCharacter(RALLY_KEY, NO_MODIFIERS), RALLY_SLOT, this.rally,
                            icons -> icons.find(HudIcons.COMMAND, HudIcons.RALLY_COMMAND));
        }

        this.addModeSwitch(card, player, selection, true, STRUCTURE_MODE_SLOT);

        if (making) {
            this.addCancel(card);
        }
    }

    /**
     * Adds what a structure trains and researches, and the button of its page.
     */
    private void addProducts(@NotNull Card card, @NotNull Player player, @NotNull Unit maker) {
        UnitType makerType = maker.findType();
        Integer pageSlot = makerType != null ? this.content.findValue(makerType, HudProperties.PAGE_SLOT) : null;

        for (UnitType made : this.offers.getTrainingOffers(maker)) {
            if (!this.isPaged(maker, made)) {
                this.addType(card, made, this.findTrainAction(made), icons -> icons.find(HudIcons.UNIT, made));
            }
        }

        for (TechType tech : this.offers.getResearchOffers(maker)) {
            CommandAction action = this.researchActions.computeIfAbsent(tech, researched -> ResearchAction.ofTech(
                    this.game, this.content.getCommands().getResearchTechCommand(), tech
            ));

            this.addType(card, tech, action, icons -> icons.find(HudIcons.TECH, tech));
        }

        for (UpgradeType upgrade : this.offers.getUpgradeOffers(maker)) {
            CommandAction action = this.researchActions.computeIfAbsent(upgrade, researched -> ResearchAction.ofUpgrade(
                    this.game, this.content.getCommands().getResearchUpgradeCommand(), upgrade, player
            ));

            this.addType(card, upgrade, action, icons -> icons.find(HudIcons.UPGRADE, upgrade));
        }

        if (this.hasPage(maker)) {
            this.addPageButton(card, pageSlot != null && pageSlot != HudProperties.NO_SLOT ? pageSlot : UNIT_ABILITY_SLOT);
        }
    }

    /**
     * Adds the entries of a page of a unit, with the button of the advanced page on the first page of a unit that has one, else the back button.
     */
    private void addPage(@NotNull Card card, @NotNull Unit maker, boolean advancedPage) {
        boolean advancedOffers = false;

        for (UnitType made : this.offers.getConstructionOffers(maker)) {
            boolean advanced = Boolean.TRUE.equals(this.content.findValue(made, HudProperties.ADVANCED));

            advancedOffers |= advanced;

            if (advanced == advancedPage) {
                this.addType(card, made, this.constructActions.computeIfAbsent(made, this::createConstructAction),
                             icons -> icons.find(HudIcons.UNIT, made));
            }
        }

        if (advancedOffers && !advancedPage) {
            this.addCommand(card, GameText.CARD_ADVANCED, GameText.CARD_ADVANCED_TIP, Hotkey.ofCharacter(ADVANCED_KEY, NO_MODIFIERS), LAST_SLOT,
                            this.openAdvancedPage, icons -> icons.find(HudIcons.COMMAND, ADVANCED_COMMAND));

            return;
        }

        for (UnitType made : this.offers.getTrainingOffers(maker)) {
            if (this.isPaged(maker, made)) {
                this.addType(card, made, this.findPageAction(made), icons -> icons.find(HudIcons.UNIT, made));
            }
        }

        this.addCommand(card, GameText.CARD_BACK, GameText.CARD_BACK_TIP, Hotkey.of(Key.ESCAPE), LAST_SLOT, this.closePage,
                        icons -> icons.find(HudIcons.COMMAND, BACK_COMMAND));
    }

    /**
     * Creates the action that constructs a building type and queues its sites with the queue modifier.
     */
    private @NotNull CommandAction createConstructAction(@NotNull UnitType built) {
        StandardCommands commands = this.content.getCommands();
        ConstructAction construct = new ConstructAction(this.game, commands.getConstructCommand(), built);

        return new QueuedConstructAction(construct, this.sites, this.game, commands.getOrderCommand(),
                                         this.content.getOrders().getType(StandardOrder.BUILD), this.notices);
    }

    private @NotNull TrainAction findTrainAction(@NotNull UnitType made) {
        return this.trainActions.computeIfAbsent(made, trained -> new TrainAction(this.game, this.content.getCommands().getTrainCommand(), trained));
    }

    /**
     * Finds the action of a page entry that a structure trains: the action that asks for the site of a unit type that turns into a
     * structure there ({@link SiteVehicleAction}), else the action that trains the unit type.
     */
    private @NotNull CommandAction findPageAction(@NotNull UnitType made) {
        UnitType structure = ModeUtils.findSiteStructure(this.game, made);

        if (structure == null) {
            return this.findTrainAction(made);
        }

        return this.siteActions.computeIfAbsent(made, sited -> new SiteVehicleAction(
                this.game, this.content.getCommands().getOrderCommand(), this.content.getVehicleOrder(), sited, structure
        ));
    }

    private void addType(@NotNull Card card, @NotNull ContentType type, @NotNull CommandAction action, CommandButton.@NotNull IconLookup icon) {
        card.add(this.texts.getName(type), this.texts.getTip(type), this.findHotkey(type), this.findSlot(type), action, icon);
    }

    private void addOrder(@NotNull Card card, @NotNull OrderType order, @NotNull CommandAction action, int slot) {
        card.add(this.texts.getName(order), this.texts.getTip(order), this.findHotkey(order), slot, action,
                 icons -> icons.find(HudIcons.ORDER, order));
    }

    /**
     * Adds the first mode switch a selected unit that counts offers, in the order of the content's mode orders, of those whose order has
     * no slot of its own in the content.
     */
    private void addModeSwitch(@NotNull Card card, @NotNull Player player, @NotNull List<@NotNull Unit> selection, boolean structure, int slot) {
        for (ModeSwitchAction action : this.modeActions) {
            if (this.findSlot(action.findOrderType()) != HudProperties.NO_SLOT) {
                continue;
            }

            for (Unit unit : selection) {
                if (this.counts(player, unit, structure) && action.isOffered(player, unit)) {
                    this.addOrder(card, action.findOrderType(), action, slot);

                    return;
                }
            }
        }
    }

    private void addPageButton(@NotNull Card card, int slot) {
        this.addCommand(card, GameText.CARD_BUILD, GameText.CARD_BUILD_TIP, Hotkey.ofCharacter(BUILD_KEY, NO_MODIFIERS), slot, this.openPage,
                        icons -> icons.find(HudIcons.COMMAND, BUILD_COMMAND));
    }

    private void addCancel(@NotNull Card card) {
        this.addCommand(card, GameText.CARD_CANCEL, GameText.CARD_CANCEL_TIP, Hotkey.of(Key.ESCAPE), LAST_SLOT, this.guardedCancel,
                        icons -> icons.find(HudIcons.COMMAND, HudIcons.CANCEL_COMMAND));
    }

    /**
     * Adds a button of the card itself with its tooltip line.
     */
    private void addCommand(@NotNull Card card, @NotNull GameText label, @NotNull GameText tip, @NotNull Hotkey hotkey,
                            int slot, @NotNull CommandAction action, CommandButton.@NotNull IconLookup icon) {
        card.add(this.texts.get(label), this.texts.get(tip), hotkey, slot, action, icon);
    }
}
