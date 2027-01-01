package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.app.SceneClient;
import org.fogofwarlabs.sc4j.engine.client.cursor.CursorContext;
import org.fogofwarlabs.sc4j.engine.client.cursor.CursorController;
import org.fogofwarlabs.sc4j.engine.client.cursor.CursorSet;
import org.fogofwarlabs.sc4j.engine.client.display.DetailSet;
import org.fogofwarlabs.sc4j.engine.client.hud.HudIcons;
import org.fogofwarlabs.sc4j.engine.client.hud.HudStyles;
import org.fogofwarlabs.sc4j.engine.client.render.PictureRenderer;
import org.fogofwarlabs.sc4j.engine.client.render.TextureSampling;
import org.fogofwarlabs.sc4j.engine.client.render.residency.ResidencyPool;
import org.fogofwarlabs.sc4j.engine.client.ui.Button;
import org.fogofwarlabs.sc4j.engine.client.ui.Tooltip;
import org.fogofwarlabs.sc4j.engine.client.ui.Widget;
import org.fogofwarlabs.sc4j.engine.client.ui.theme.*;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.graphics.Picture;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.smogfront.client.hud.*;
import org.fogofwarlabs.sc4j.smogfront.client.menu.MenuSkin;
import org.fogofwarlabs.sc4j.smogfront.client.ui.*;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Holds the look of the game's HUD made of the pictures of its pack, in the visual system of the menus ({@link MenuSkin}): the HUD themes of
 * each interface scale and faction, the HUD's fonts and the cursors.
 * <p>
 * A theme draws the console as the plate {@code interface/hud/console}, the resources on the plate {@code interface/hud/resources}, the
 * wells of the minimap and of the selection with the queue as the flat well {@code interface/hud/well}, the portrait of a single unit and
 * the slots of the selected units as dark glass in a thin gold rim {@code interface/hud/glass}, the boxes over the game's view in the
 * frame {@code interface/hud/frame}, whose edges and surface repeat, the HUD buttons as the square buttons
 * {@code interface/hud/button-<state>} and the tooltips as dark boxes with the faction's accent along their left side; each nine-slice
 * border is drawn at the theme's scale from the detail picture of the drawn size. Its texts take the HUD's fonts ({@link #getBodyFont},
 * {@link #getHeadingFont}), which draw at the scale last set ({@link #setScale}), in the colours of the menus ({@link PaletteUtils}).
 * <p>
 * The icons: the order, cancel, rally and page buttons ({@code icons/command/<name>}; back shows the cancel picture), the resource kinds
 * ({@code icons/resource/<resource kind>}), the supply ({@code icons/resource/supply-<faction>}) and the unit types, mode switch orders,
 * abilities, techs and upgrades ({@link SmogfrontContent#findIcon}). A unit type's picture shows in the owner's team colour as the portrait of a
 * selected unit, and with a neutral colour in its place ({@link NeutralPictures}) on the command buttons and queue slots, which draw no
 * team colour.
 * <p>
 * The cursors: the pointer, the select cursor over a unit of the person or of a neutral player, the attack cursor over an enemy unit and while
 * an attack waits for its target, the move cursor while a move or a patrol waits, the rally cursor while a rally point waits
 * ({@link #RALLY}), the target cursor while any other action waits, the forbidden cursor over a site that cannot be built on, and the scroll
 * cursor at the edges of the screen.
 */
public final class SmogfrontSkin implements AutoCloseable {
    /**
     * The cursor context of the pointer while a rally point waits for its target.
     */
    public static final @NotNull CursorContext RALLY = CursorContext.of("rally", CursorContext.TARGET);

    private static final @NotNull ResourceKey CONSOLE = ResourceKey.of("interface/hud/console");
    private static final @NotNull ResourceKey RESOURCES = ResourceKey.of("interface/hud/resources");
    private static final @NotNull ResourceKey WELL = ResourceKey.of("interface/hud/well");
    private static final @NotNull ResourceKey GLASS = ResourceKey.of("interface/hud/glass");
    private static final @NotNull ResourceKey FRAME = ResourceKey.of("interface/hud/frame");
    private static final @NotNull ResourceKey PANEL = ResourceKey.of("ui/panel");
    private static final @NotNull ResourceKey NORMAL_BUTTON = ResourceKey.of("interface/hud/button-normal");
    private static final @NotNull ResourceKey HOVERED_BUTTON = ResourceKey.of("interface/hud/button-hover");
    private static final @NotNull ResourceKey PRESSED_BUTTON = ResourceKey.of("interface/hud/button-pressed");
    private static final @NotNull ResourceKey DISABLED_BUTTON = ResourceKey.of("interface/hud/button-disabled");

    private static final @NotNull String RESOURCE_FOLDER = "icons/resource/";
    private static final @NotNull String SUPPLY = "supply";
    private static final char SEPARATOR = '-';

    private static final @NotNull ResourceKey MOVE_ICON = ResourceKey.of("icons/command/move");
    private static final @NotNull ResourceKey STOP_ICON = ResourceKey.of("icons/command/stop");
    private static final @NotNull ResourceKey ATTACK_ICON = ResourceKey.of("icons/command/attack");
    private static final @NotNull ResourceKey PATROL_ICON = ResourceKey.of("icons/command/patrol");
    private static final @NotNull ResourceKey HOLD_ICON = ResourceKey.of("icons/command/hold");
    private static final @NotNull ResourceKey GATHER_ICON = ResourceKey.of("icons/command/gather");

    private static final @NotNull ResourceKey CANCEL_ICON = ResourceKey.of("icons/command/cancel");
    private static final @NotNull ResourceKey RALLY_ICON = ResourceKey.of("icons/command/rally");
    private static final @NotNull ResourceKey BUILD_ICON = ResourceKey.of("icons/command/build");
    private static final @NotNull ResourceKey ADVANCED_ICON = ResourceKey.of("icons/ability/advanced-build");

    private static final @NotNull ResourceKey SLOW_ICON = ResourceKey.of("icons/ability/tether");
    private static final @NotNull ResourceKey HASTE_ICON = ResourceKey.of("icons/ability/overcharge");
    private static final @NotNull ResourceKey CONTROL_ICON = ResourceKey.of("icons/ability/rouse-machine");
    private static final @NotNull ResourceKey DAMAGE_ICON = ResourceKey.of("icons/ability/choke");

    private static final @NotNull ResourceKey POINTER_CURSOR = ResourceKey.of("cursors/pointer");
    private static final @NotNull ResourceKey SELECT_CURSOR = ResourceKey.of("cursors/select");
    private static final @NotNull ResourceKey MOVE_CURSOR = ResourceKey.of("cursors/move");
    private static final @NotNull ResourceKey ATTACK_CURSOR = ResourceKey.of("cursors/attack");
    private static final @NotNull ResourceKey TARGET_CURSOR = ResourceKey.of("cursors/target");
    private static final @NotNull ResourceKey RALLY_CURSOR = ResourceKey.of("cursors/rally");
    private static final @NotNull ResourceKey FORBIDDEN_CURSOR = ResourceKey.of("cursors/forbidden");
    private static final @NotNull ResourceKey SCROLL_CURSOR = ResourceKey.of("cursors/scroll");

    private static final float SLOT_SIZE = 96;
    private static final float QUEUE_WIDTH = 236;
    private static final float BUTTON_BORDER_SHARE = 0.7f;
    private static final float ICON_INSET = 5;
    private static final float TOOLTIP_PADDING = 8;
    private static final float DIALOG_PADDING = 16;
    private static final float BOX_TITLE_SHARE = 0.68f;
    private static final float COUNTDOWN_SHARE = 0.8f;
    private static final float BOX_TEXT_SHARE = 0.9f;

    private static final int TOOLTIP_FILL = 0x0E0C0AF0;
    private static final int TOOLTIP_LIGHT = 0xFFFFFF12;

    /**
     * Opens the skin: loads the pictures of the pack through a picture renderer on the client's canvas, the icons of each faction and the
     * cursors. The HUD themes are built at their first use.
     *
     * @param client  the client
     * @param content the game's content with its pack
     * @param menu    the look of the menus, whose fonts, accents and soft textures the HUD shares
     * @param pool    the pool the textures of the pictures are kept in
     * @return the created {@link SmogfrontSkin} instance, closed by the caller
     * @throws IOException if a picture of the skin cannot be read
     */
    public static @NotNull SmogfrontSkin open(@NotNull SceneClient client, @NotNull SmogfrontContent content,
                                              @NotNull MenuSkin menu, @NotNull ResidencyPool pool) throws IOException {
        PictureRenderer pictures = new PictureRenderer(client.getCanvas(), new NeutralPictures(content.getPack()), pool, TextureSampling.LINEAR);

        try {
            IconCatalog serenIcons = createIcons(pictures, content, content.getSeren());
            IconCatalog faberIcons = createIcons(pictures, content, content.getFaber());
            IconCatalog caligoIcons = createIcons(pictures, content, content.getCaligo());
            CursorController cursor = new CursorController(client.getCursor());

            cursor.setCursors(createCursors(pictures, content.getOrders()));

            return new SmogfrontSkin(pictures, menu, content, serenIcons, faberIcons, caligoIcons, cursor);
        } catch (IOException | RuntimeException exception) {
            IgnoreException.execute(
                    pictures::close
            );

            throw exception;
        }
    }

    /**
     * Creates the icon catalog of a faction's theme: the icons of the order, cancel and rally buttons, of the statuses of a unit, of the mode
     * switch orders, the abilities and the shutdown order, the techs and the upgrades, of the resource kinds and of the supply of the faction,
     * and each unit type's picture as its portrait and, with the neutral colour, as its icon.
     *
     * @param pictures the picture renderer of the skin
     * @param content  the game's content
     * @param faction  the faction
     * @return the created {@link IconCatalog} instance
     * @throws IOException if a picture of the catalog cannot be read
     */
    private static @NotNull IconCatalog createIcons(@NotNull PictureRenderer pictures, @NotNull SmogfrontContent content, @NotNull Faction faction) throws IOException {
        IconCatalog icons = new IconCatalog(pictures);
        StandardOrders orders = content.getOrders();
        ResourceKey supply = ResourceKey.of(RESOURCE_FOLDER + SUPPLY + SEPARATOR + faction.getId().getName());

        icons.put(HudIcons.ORDER, orders.getType(StandardOrder.MOVE), pictures.getPicture(MOVE_ICON));
        icons.put(HudIcons.ORDER, orders.getType(StandardOrder.STOP), pictures.getPicture(STOP_ICON));
        icons.put(HudIcons.ORDER, orders.getType(StandardOrder.ATTACK), pictures.getPicture(ATTACK_ICON));
        icons.put(HudIcons.ORDER, orders.getType(StandardOrder.PATROL), pictures.getPicture(PATROL_ICON));
        icons.put(HudIcons.ORDER, orders.getType(StandardOrder.HOLD_POSITION), pictures.getPicture(HOLD_ICON));
        icons.put(HudIcons.ORDER, orders.getType(StandardOrder.GATHER), pictures.getPicture(GATHER_ICON));

        icons.put(HudIcons.COMMAND, HudIcons.CANCEL_COMMAND, pictures.getPicture(CANCEL_ICON));
        icons.put(HudIcons.COMMAND, HudIcons.RALLY_COMMAND, pictures.getPicture(RALLY_ICON));
        icons.put(HudIcons.COMMAND, SlotCardSource.BUILD_COMMAND, pictures.getPicture(BUILD_ICON));
        icons.put(HudIcons.COMMAND, SlotCardSource.ADVANCED_COMMAND, pictures.getPicture(ADVANCED_ICON));
        icons.put(HudIcons.COMMAND, SlotCardSource.BACK_COMMAND, pictures.getPicture(CANCEL_ICON));

        icons.put(HudIcons.COMMAND, UnitStatusLine.SLOW, pictures.getPicture(SLOW_ICON));
        icons.put(HudIcons.COMMAND, UnitStatusLine.HASTE, pictures.getPicture(HASTE_ICON));
        icons.put(HudIcons.COMMAND, UnitStatusLine.CONTROL, pictures.getPicture(CONTROL_ICON));
        icons.put(HudIcons.COMMAND, UnitStatusLine.DAMAGE, pictures.getPicture(DAMAGE_ICON));

        icons.put(HudIcons.CAPACITY, content.getSupply(), pictures.getPicture(supply));

        for (ResourceKind kind : content.getResourceKinds()) {
            icons.put(HudIcons.RESOURCE, kind, pictures.getPicture(ResourceKey.of(RESOURCE_FOLDER + kind.getId().getName())));
        }

        for (UnitType type : content.getUnitTypes()) {
            ResourceKey icon = content.findIcon(type);

            if (icon != null) {
                icons.put(HudIcons.PORTRAIT, type, pictures.getPicture(icon));
                icons.put(HudIcons.UNIT, type, pictures.getPicture(NeutralPictures.toNeutralKey(icon)));
            }
        }

        for (OrderType order : content.getModeOrders()) {
            ResourceKey icon = content.findIcon(order);

            if (icon != null) {
                icons.put(HudIcons.ORDER, order, pictures.getPicture(icon));
            }
        }

        for (OrderType order : content.getAbilityOrders()) {
            ResourceKey icon = content.findIcon(order);

            if (icon != null) {
                icons.put(HudIcons.ORDER, order, pictures.getPicture(icon));
            }
        }

        ResourceKey shutdownIcon = content.findIcon(content.getShutdownOrder());

        if (shutdownIcon != null) {
            icons.put(HudIcons.ORDER, content.getShutdownOrder(), pictures.getPicture(shutdownIcon));
        }

        ResourceKey repairIcon = content.findIcon(content.getRepairOrder());

        if (repairIcon != null) {
            icons.put(HudIcons.ORDER, content.getRepairOrder(), pictures.getPicture(repairIcon));
        }

        ResourceKey deployIcon = content.findIcon(content.getDeployAtOrder());

        if (deployIcon != null) {
            icons.put(HudIcons.ORDER, content.getDeployAtOrder(), pictures.getPicture(deployIcon));
        }

        for (TechType tech : content.getTechs()) {
            ResourceKey icon = content.findIcon(tech);

            if (icon != null) {
                icons.put(HudIcons.TECH, tech, pictures.getPicture(icon));
            }
        }

        for (UpgradeType upgrade : content.getUpgrades()) {
            ResourceKey icon = content.findIcon(upgrade);

            if (icon != null) {
                icons.put(HudIcons.UPGRADE, upgrade, pictures.getPicture(icon));
            }
        }

        return icons;
    }

    /**
     * Creates the cursors of the engine cursor contexts, of the orders that wait for a target and of {@link #RALLY}.
     *
     * @param pictures the picture renderer of the skin
     * @param orders   the game's order types
     * @return the created {@link CursorSet} instance
     * @throws IOException if a cursor picture cannot be read
     */
    private static @NotNull CursorSet createCursors(@NotNull PictureRenderer pictures, @NotNull StandardOrders orders) throws IOException {
        CursorSet cursors = new CursorSet();
        DetailSet<Picture> select = pictures.getDetails(SELECT_CURSOR);
        DetailSet<Picture> move = pictures.getDetails(MOVE_CURSOR);
        DetailSet<Picture> attack = pictures.getDetails(ATTACK_CURSOR);
        DetailSet<Picture> scroll = pictures.getDetails(SCROLL_CURSOR);

        cursors.setCursor(CursorContext.NORMAL, pictures.getDetails(POINTER_CURSOR));
        cursors.setCursor(CursorContext.HOVER_FRIEND, select);
        cursors.setCursor(CursorContext.HOVER_NEUTRAL, select);
        cursors.setCursor(CursorContext.HOVER_ENEMY, attack);
        cursors.setCursor(CursorContext.TARGET, pictures.getDetails(TARGET_CURSOR));
        cursors.setCursor(RALLY, pictures.getDetails(RALLY_CURSOR));
        cursors.setCursor(CursorContext.PLACE_INVALID, pictures.getDetails(FORBIDDEN_CURSOR));
        cursors.setCursor(CursorContext.SCROLL_UP, scroll);
        cursors.setCursor(CursorContext.SCROLL_DOWN, scroll);
        cursors.setCursor(CursorContext.SCROLL_LEFT, scroll);
        cursors.setCursor(CursorContext.SCROLL_RIGHT, scroll);

        cursors.setOrderCursor(orders.getType(StandardOrder.MOVE), move);
        cursors.setOrderCursor(orders.getType(StandardOrder.PATROL), move);
        cursors.setOrderCursor(orders.getType(StandardOrder.ATTACK), attack);
        cursors.setOrderCursor(orders.getType(StandardOrder.ATTACK_MOVE), attack);

        return cursors;
    }


    private final @NotNull PictureRenderer pictures;
    private final @NotNull MenuSkin menu;
    private final @NotNull SmogfrontContent content;

    private final @NotNull IconCatalog serenIcons;
    private final @NotNull IconCatalog faberIcons;
    private final @NotNull IconCatalog caligoIcons;
    private final @NotNull CursorController cursor;

    private final @NotNull HudFont bodyFont;
    private final @NotNull HudFont headingFont;

    private final @NotNull DetailSet<Picture> console;
    private final @NotNull DetailSet<Picture> resources;
    private final @NotNull DetailSet<Picture> well;
    private final @NotNull DetailSet<Picture> glass;
    private final @NotNull DetailSet<Picture> frame;
    private final @NotNull DetailSet<Picture> panel;
    private final @NotNull DetailSet<Picture> normalButton;
    private final @NotNull DetailSet<Picture> hoveredButton;
    private final @NotNull DetailSet<Picture> pressedButton;
    private final @NotNull DetailSet<Picture> disabledButton;

    private final @NotNull Map<@NotNull InterfaceScale, @NotNull ThemeTable> hudThemes;

    private SmogfrontSkin(@NotNull PictureRenderer pictures, @NotNull MenuSkin menu, @NotNull SmogfrontContent content,
                          @NotNull IconCatalog serenIcons, @NotNull IconCatalog faberIcons, @NotNull IconCatalog caligoIcons,
                          @NotNull CursorController cursor) throws IOException {
        this.pictures = pictures;
        this.menu     = menu;
        this.content  = content;

        this.serenIcons  = serenIcons;
        this.faberIcons  = faberIcons;
        this.caligoIcons = caligoIcons;
        this.cursor      = cursor;

        this.bodyFont    = new HudFont(menu.getBodyFont(InterfaceScale.ONE));
        this.headingFont = new HudFont(menu.getHeadingFont(InterfaceScale.ONE));

        this.console        = pictures.getDetails(CONSOLE);
        this.resources      = pictures.getDetails(RESOURCES);
        this.well           = pictures.getDetails(WELL);
        this.glass          = pictures.getDetails(GLASS);
        this.frame          = pictures.getDetails(FRAME);
        this.panel          = pictures.getDetails(PANEL);
        this.normalButton   = pictures.getDetails(NORMAL_BUTTON);
        this.hoveredButton  = pictures.getDetails(HOVERED_BUTTON);
        this.pressedButton  = pictures.getDetails(PRESSED_BUTTON);
        this.disabledButton = pictures.getDetails(DISABLED_BUTTON);

        this.hudThemes = new HashMap<>();
    }

    /**
     * @return the controller of the window's pointer with the game's cursors
     */
    public @NotNull CursorController getCursor() {
        return this.cursor;
    }

    /**
     * @return the body font of the HUD, at the scale last set
     */
    public @NotNull HudFont getBodyFont() {
        return this.bodyFont;
    }

    /**
     * @return the heading font of the HUD, at the scale last set
     */
    public @NotNull HudFont getHeadingFont() {
        return this.headingFont;
    }

    /**
     * Sets the interface scale the HUD's fonts draw at.
     *
     * @param scale the interface scale
     */
    public void setScale(@NotNull InterfaceScale scale) {
        this.bodyFont.setScale(scale.getValue());
        this.headingFont.setScale(scale.getValue());
    }


    /**
     * Returns the HUD themes of an interface scale by the faction of the person at this machine, built at the first call. The Seren theme is
     * also the theme of a player without faction.
     *
     * @param scale the interface scale
     * @return the theme table
     */
    public @NotNull ThemeTable getHudThemes(@NotNull InterfaceScale scale) {
        ThemeTable themes = this.hudThemes.get(scale);

        if (themes == null) {
            themes = new ThemeTable(this.createHudTheme(scale, this.content.getSeren(), this.serenIcons));

            themes.setFactionTheme(this.content.getFaber(), this.createHudTheme(scale, this.content.getFaber(), this.faberIcons));
            themes.setFactionTheme(this.content.getCaligo(), this.createHudTheme(scale, this.content.getCaligo(), this.caligoIcons));

            this.hudThemes.put(scale, themes);
        }

        return themes;
    }

    /**
     * Creates the HUD theme of a faction at an interface scale.
     *
     * @param scale   the interface scale
     * @param faction the faction
     * @param icons   the faction's icons
     * @return the created {@link Theme} instance
     */
    private @NotNull Theme createHudTheme(@NotNull InterfaceScale scale, @NotNull Faction faction, @NotNull IconCatalog icons) {
        float value = scale.getValue();
        float thickness = Math.max(1, scale.round(1));
        int accent = this.menu.getAccent(faction);
        BoxStyle well = this.createBox(this.well, value);
        BoxStyle glass = this.createBox(this.glass, value);
        float buttonScale = value * BUTTON_BORDER_SHARE;
        ButtonStyle button = new ButtonStyle(this.createBox(this.normalButton, buttonScale), this.createBox(this.hoveredButton, buttonScale),
                                             this.createBox(this.pressedButton, buttonScale), this.createBox(this.disabledButton, buttonScale));
        BoxStyle tooltip = new FlatBox(this.menu.getTextures(), TOOLTIP_FILL, PaletteUtils.EDGE, TOOLTIP_LIGHT, FlatBox.Accent.LEFT, accent,
                                       thickness);

        return new Theme.Builder()
                .set(Widget.FONT, this.bodyFont)
                .set(Widget.TEXT_COLOR, PaletteUtils.TEXT)
                .set(Widget.DISABLED_TEXT_COLOR, PaletteUtils.TEXT_MUTED)
                .set(InterfaceThemeUtils.HEADING_FONT, this.headingFont)
                .set(InterfaceThemeUtils.SCALE, value)
                .set(HudThemeUtils.ACCENT, accent)
                .set(HudThemeUtils.TEXTURES, this.menu.getTextures())
                .set(HudThemeUtils.PORTRAIT, glass)
                .set(HudThemeUtils.WELL, well)
                .set(HudThemeUtils.FRAME, new SlicedBox(this.pictures, this.frame, SliceFill.REPEAT, value, PictureRenderer.OPAQUE_WHITE))
                .set(HudThemeUtils.BOX_TITLE_FONT, new ScaledFont(this.menu.getHeadingFont(scale), BOX_TITLE_SHARE))
                .set(HudThemeUtils.COUNTDOWN_FONT, new ScaledFont(this.menu.getHeadingFont(scale), COUNTDOWN_SHARE))
                .set(HudThemeUtils.BOX_FONT, new ScaledFont(this.menu.getBodyFont(scale), BOX_TEXT_SHARE))
                .set(HudStyles.CONSOLE, this.createBox(this.console, value))
                .set(HudStyles.RESOURCE_BAR, this.createBox(this.resources, value))
                .set(HudStyles.SELECTION_PANEL, ColorBoxStyle.NONE)
                .set(HudStyles.SELECTION_SLOT, glass)
                .set(HudStyles.SLOT_SIZE, scale.of(SLOT_SIZE))
                .set(HudStyles.QUEUE_PANEL, ColorBoxStyle.NONE)
                .set(HudStyles.QUEUE_PANEL_WIDTH, scale.of(QUEUE_WIDTH))
                .set(HudStyles.COMMAND_CARD, ColorBoxStyle.NONE)
                .set(HudStyles.MINIMAP_BACKGROUND, new ColorBoxStyle(PaletteUtils.INK))
                .set(HudStyles.MINIMAP_BORDER, ColorBoxStyle.NONE)
                .set(HudStyles.MINIMAP, new SmogfrontMinimapStyle())
                .set(HudStyles.BUTTON, button)
                .set(Button.ICON_INSET, scale.of(ICON_INSET))
                .set(Tooltip.STYLE, tooltip)
                .set(Tooltip.PADDING, scale.of(TOOLTIP_PADDING))
                .set(HudStyles.DIALOG, this.createBox(this.panel, value))
                .set(HudStyles.DIALOG_PADDING, scale.of(DIALOG_PADDING))
                .set(HudStyles.ICONS, icons)
                .set(HudStyles.TEXT_COLOR, PaletteUtils.TEXT)
                .set(HudStyles.NAME_COLOR, PaletteUtils.TEXT)
                .set(HudStyles.COST_COLOR, PaletteUtils.AMBER_BRIGHT)
                .set(HudStyles.STAT_COLOR, PaletteUtils.TEXT_SECONDARY)
                .set(HudStyles.ACTIVITY_COLOR, PaletteUtils.AMBER_BRIGHT)
                .set(HudStyles.REFUSAL_COLOR, PaletteUtils.DANGER)
                .set(HudStyles.WARNING_COLOR, PaletteUtils.AMBER)
                .set(HudStyles.PROGRESS_COLOR, PaletteUtils.AMBER)
                .set(HudStyles.MESSAGE_COLOR, PaletteUtils.TEXT)
                .set(HudStyles.STATUS_COLOR, PaletteUtils.TEXT_SECONDARY)
                .build();
    }

    private @NotNull BoxStyle createBox(@NotNull DetailSet<Picture> picture, float scale) {
        return new SlicedBox(this.pictures, picture, scale, PictureRenderer.OPAQUE_WHITE);
    }


    /**
     * Disposes resources: releases the uploaded pictures.
     */
    @Override
    public void close() {
        this.pictures.close();
    }
}
