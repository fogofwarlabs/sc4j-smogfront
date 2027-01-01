package org.fogofwarlabs.sc4j.smogfront.content;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.property.TypeProperty;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentRegistry;
import org.fogofwarlabs.sc4j.engine.content.registry.ContentSchema;
import org.fogofwarlabs.sc4j.engine.content.type.*;
import org.fogofwarlabs.sc4j.engine.pack.PackContent;
import org.fogofwarlabs.sc4j.engine.pack.PackContentReader;
import org.fogofwarlabs.sc4j.engine.production.Transformation;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.pack.PackAssets;
import org.fogofwarlabs.sc4j.engine.rules.StandardCommands;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrder;
import org.fogofwarlabs.sc4j.engine.rules.StandardOrders;
import org.fogofwarlabs.sc4j.engine.rules.requirement.declarative.DeclarativeRequirements;
import org.fogofwarlabs.sc4j.smogfront.ability.AbilityProperties;
import org.fogofwarlabs.sc4j.smogfront.ability.SmogfrontStatuses;
import org.fogofwarlabs.sc4j.smogfront.air.AirProperties;
import org.fogofwarlabs.sc4j.smogfront.animation.WalkCycles;
import org.fogofwarlabs.sc4j.smogfront.caligo.CaligoProperties;
import org.fogofwarlabs.sc4j.smogfront.cheat.CheatCommandType;
import org.fogofwarlabs.sc4j.smogfront.mode.ModeProperties;
import org.fogofwarlabs.sc4j.smogfront.transport.TransportProperties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Holds the content of the game: its pack, the content types the pack's content file declares, the engine standard orders and commands, and the
 * factions, the resource kind, the capacity kind, the unit tag and the orders the game's code names.
 */
public final class SmogfrontContent implements Closeable {
    /**
     * The jar folder of the game's pack.
     */
    public static final @NotNull String PACK_ROOT = "smogfront/pack";

    /**
     * The name of the Seren faction in the pack's namespace.
     */
    public static final @NotNull String SEREN = "seren";
    /**
     * The name of the Faber faction in the pack's namespace.
     */
    public static final @NotNull String FABER = "faber";
    /**
     * The name of the Caligo faction in the pack's namespace.
     */
    public static final @NotNull String CALIGO = "caligo";

    /**
     * The name of the alloy resource kind in the pack's namespace.
     */
    public static final @NotNull String ALLOY = "alloy";
    /**
     * The name of the condensate resource kind in the pack's namespace.
     */
    public static final @NotNull String CONDENSATE = "condensate";
    /**
     * The name of the supply capacity kind in the pack's namespace.
     */
    public static final @NotNull String SUPPLY = "supply";

    /**
     * The name of the unit tag of the buildings and the building vehicles in the pack's namespace: a player without a unit of the tag has lost.
     */
    public static final @NotNull String BASE = "base";
    /**
     * The name of the unit tag of the wrecks in the pack's namespace.
     */
    public static final @NotNull String WRECK = "wreck";
    /**
     * The name of the unit tag of the people in the pack's namespace: a unit of the tag is not repaired.
     */
    public static final @NotNull String INFANTRY = "infantry";
    /**
     * The name of the unit tag of the marks abilities put down, such as clouds, in the pack's namespace: a unit of the tag is never selected.
     */
    public static final @NotNull String MARKER = "marker";

    /**
     * The name of the idle order of the armed units and buildings that cannot move, in the pack's namespace.
     */
    public static final @NotNull String STAND_GUARD = "stand-guard";
    /**
     * The name of the order of a worker that shuts a device of the map down, in the pack's namespace.
     */
    public static final @NotNull String SHUT_DOWN = "shut-down";
    /**
     * The name of the order of a unit that repairs a unit or helps to build a building, in the pack's namespace.
     */
    public static final @NotNull String REPAIR = "repair";
    /**
     * The name of the order of a unit that makes a building vehicle for a building site, in the pack's namespace.
     */
    public static final @NotNull String BUILD_VEHICLE = "build-vehicle";
    /**
     * The name of the order of a building vehicle that drives to a building site and deploys there, in the pack's namespace.
     */
    public static final @NotNull String DEPLOY_AT = "deploy-at";
    /**
     * The name of the order of a unit that lifts a wreck and brings it to a drop-off, in the pack's namespace.
     */
    public static final @NotNull String LIFT = "lift";

    /**
     * The id of the cheat command type in the game's command stream.
     */
    public static final int CHEAT_COMMAND_ID = StandardCommands.FIRST_MOD_ID;

    private static final char WORD_SEPARATOR = '-';

    /**
     * Opens the game's pack in the resources of a class loader and reads its content file over a schema with the game's properties
     * ({@link SmogfrontUnitProperties#getProperties()}, {@link HudProperties}, {@link CombatProperties}, {@link SoundProperties}).
     *
     * @param loader the class loader of the game's classes and resources
     * @return the created {@link SmogfrontContent} instance, closed by the caller
     * @throws IOException              if the pack or its content cannot be read
     * @throws IllegalArgumentException if the content lacks a type the game names, such as a standard order, a faction or a unit tag
     */
    public static @NotNull SmogfrontContent open(@NotNull ClassLoader loader) throws IOException {
        PackAssets pack = PackAssets.openResources(loader, PACK_ROOT);

        pack.addType(BlockSheetLoader.TYPE, BlockSheetLoader.SECTION, new BlockSheetLoader());

        try {
            ContentRegistry schema = new ContentRegistry();

            addProperties(schema);

            PackContent content = PackContentReader.read(pack, schema);

            content.register(schema);

            return new SmogfrontContent(pack, content, schema, StandardOrders.find(schema, content.getNamespace()));
        } catch (IOException | RuntimeException exception) {
            IgnoreException.execute(
                    pack::close
            );

            throw exception;
        }
    }

    /**
     * Adds the game's properties to a content registry: those of the unit types, the HUD properties of the order types, the techs and the
     * upgrades, those of the upgrades, the weapons and the motion profiles, and the sounds of the weapons, the unit types and the order types.
     * <p>
     * The properties of the unit types include those of the devices and the smog ({@link DeviceProperties}) and those of the wrecks, the
     * repairs and the module swaps ({@link WorkProperties}); the factions get the sight of their units in smog
     * ({@link DeviceProperties#getFactionProperties()}).
     */
    private static void addProperties(@NotNull ContentRegistry registry) {
        for (TypeProperty<?> property : SmogfrontUnitProperties.getProperties()) {
            registry.addProperty(UnitType.KIND, property);
        }

        for (TypeProperty<?> property : DeviceProperties.getProperties()) {
            registry.addProperty(UnitType.KIND, property);
        }

        for (TypeProperty<?> property : DeviceProperties.getFactionProperties()) {
            registry.addProperty(Faction.KIND, property);
        }

        for (TypeProperty<?> property : WorkProperties.getProperties()) {
            registry.addProperty(UnitType.KIND, property);
        }

        for (TypeProperty<?> property : HudProperties.ORDER.getProperties()) {
            registry.addProperty(OrderType.KIND, property);
        }

        for (TypeProperty<?> property : HudProperties.TECH.getProperties()) {
            registry.addProperty(TechType.KIND, property);
        }

        for (TypeProperty<?> property : HudProperties.UPGRADE.getProperties()) {
            registry.addProperty(UpgradeType.KIND, property);
        }

        registry.addProperty(OrderType.KIND, HudProperties.TEXT);
        registry.addProperty(OrderType.KIND, HudProperties.LIGHTS);

        registry.addProperty(UpgradeType.KIND, CombatProperties.ARMOR_BONUS);
        registry.addProperty(UpgradeType.KIND, CombatProperties.DAMAGE_BONUS);
        registry.addProperty(UpgradeType.KIND, CombatProperties.UNITS_ONLY);
        registry.addProperty(WeaponType.KIND, CombatProperties.UPGRADE_DAMAGE);

        registry.addProperty(MotionProfile.KIND, CombatProperties.PICTURE);
        registry.addProperty(MotionProfile.KIND, CombatProperties.IMPACT);
        registry.addProperty(MotionProfile.KIND, CombatProperties.LOB);
        registry.addProperty(WeaponType.KIND, CombatProperties.HIT_EFFECT);
        registry.addProperty(WeaponType.KIND, CombatProperties.MUZZLE_FLASH);
        registry.addProperty(MotionProfile.KIND, WalkCycles.CLIP_SPEED);

        registry.addProperty(WeaponType.KIND, SoundProperties.FIRE_SOUND);
        registry.addProperty(WeaponType.KIND, SoundProperties.IMPACT_SOUND);
        registry.addProperty(UnitType.KIND, SoundProperties.DEATH_SOUND);
        registry.addProperty(UnitType.KIND, SoundProperties.HIT_SOUND);
        registry.addProperty(OrderType.KIND, SoundProperties.ORDER_SOUND);

        for (TypeProperty<?> property : AbilityProperties.getUnitProperties()) {
            registry.addProperty(UnitType.KIND, property);
        }

        for (TypeProperty<?> property : AbilityProperties.getOrderProperties()) {
            registry.addProperty(OrderType.KIND, property);
        }

        for (TypeProperty<?> property : AbilityProperties.getTechProperties()) {
            registry.addProperty(TechType.KIND, property);
        }

        for (TypeProperty<?> property : ModeProperties.getUnitProperties()) {
            registry.addProperty(UnitType.KIND, property);
        }

        for (TypeProperty<?> property : ModeProperties.getOrderProperties()) {
            registry.addProperty(OrderType.KIND, property);
        }

        for (TypeProperty<?> property : AirProperties.getProperties()) {
            registry.addProperty(UnitType.KIND, property);
        }

        for (TypeProperty<?> property : TransportProperties.getUnitProperties()) {
            registry.addProperty(UnitType.KIND, property);
        }

        for (TypeProperty<?> property : CaligoProperties.getUnitProperties()) {
            registry.addProperty(UnitType.KIND, property);
        }

        for (TypeProperty<?> property : CaligoProperties.getWeaponProperties()) {
            registry.addProperty(WeaponType.KIND, property);
        }

        for (TypeProperty<?> property : CaligoProperties.getOrderProperties()) {
            registry.addProperty(OrderType.KIND, property);
        }

        for (TypeProperty<?> property : CaligoProperties.getFactionProperties()) {
            registry.addProperty(Faction.KIND, property);
        }
    }

    /**
     * Collects the order types of the abilities of the unit types ({@link UnitProperties#ABILITIES}), each once, in the order the unit
     * types name them, then the transport orders.
     */
    private static @NotNull List<@NotNull OrderType> collectAbilityOrders(@NotNull PackContent content,
                                                                          @NotNull List<@NotNull OrderType> transportOrders) {
        List<OrderType> orders = new ArrayList<>();

        for (UnitType type : content.getTypes(UnitType.KIND)) {
            List<OrderType> abilities = content.getDefinition(type).get(UnitProperties.ABILITIES);

            for (OrderType ability : abilities != null ? abilities : List.<OrderType>of()) {
                if (!orders.contains(ability)) {
                    orders.add(ability);
                }
            }
        }

        orders.addAll(transportOrders);

        return List.copyOf(orders);
    }

    /**
     * Collects the order types that start a transformation of a unit type ({@link ModeProperties#MODE_ORDER} of its target), each once, in
     * the order the unit types list their transformations.
     */
    private static @NotNull List<@NotNull OrderType> collectModeOrders(@NotNull PackContent content) {
        List<OrderType> orders = new ArrayList<>();

        for (UnitType type : content.getTypes(UnitType.KIND)) {
            List<Transformation> transformations = content.getDefinition(type).get(UnitProperties.TRANSFORMATIONS);

            for (Transformation transformation : transformations != null ? transformations : List.<Transformation>of()) {
                OrderType order = content.getDefinition(transformation.getTarget()).get(ModeProperties.MODE_ORDER);

                if (order != null && !orders.contains(order)) {
                    orders.add(order);
                }
            }
        }

        return List.copyOf(orders);
    }


    private final @NotNull PackAssets pack;

    private final @NotNull PackContent content;
    private final @NotNull ContentSchema schema;
    private final @NotNull StandardOrders orders;
    private final @NotNull CheatCommandType cheatCommand;
    private final @NotNull StandardCommands commands;

    private final @NotNull Faction seren;
    private final @NotNull Faction faber;
    private final @NotNull Faction caligo;

    private final @NotNull ResourceKind alloy;
    private final @NotNull ResourceKind condensate;
    private final @NotNull CapacityKind supply;

    private final @NotNull UnitTag baseTag;
    private final @NotNull UnitTag wreckTag;
    private final @NotNull UnitTag infantryTag;
    private final @NotNull UnitTag markerTag;

    private final @NotNull OrderType standGuardOrder;
    private final @NotNull OrderType shutdownOrder;
    private final @NotNull OrderType repairOrder;
    private final @NotNull OrderType vehicleOrder;
    private final @NotNull OrderType deployAtOrder;
    private final @NotNull OrderType liftOrder;

    private final @NotNull List<@NotNull OrderType> modeOrders;
    private final @NotNull List<@NotNull OrderType> abilityOrders;

    private SmogfrontContent(@NotNull PackAssets pack, @NotNull PackContent content, @NotNull ContentSchema schema, @NotNull StandardOrders orders) {
        this.pack = pack;

        this.content      = content;
        this.schema       = schema;
        this.orders       = orders;
        this.cheatCommand = new CheatCommandType(CHEAT_COMMAND_ID);
        this.commands     = new StandardCommands.Builder().addCommand(this.cheatCommand).build();

        this.seren  = content.require(Faction.KIND, ContentId.of(content.getNamespace(), SEREN));
        this.faber  = content.require(Faction.KIND, ContentId.of(content.getNamespace(), FABER));
        this.caligo = content.require(Faction.KIND, ContentId.of(content.getNamespace(), CALIGO));

        this.alloy      = content.require(ResourceKind.KIND, ContentId.of(content.getNamespace(), ALLOY));
        this.condensate = content.require(ResourceKind.KIND, ContentId.of(content.getNamespace(), CONDENSATE));
        this.supply     = content.require(CapacityKind.KIND, ContentId.of(content.getNamespace(), SUPPLY));

        this.baseTag     = content.require(UnitTag.KIND, ContentId.of(content.getNamespace(), BASE));
        this.wreckTag    = content.require(UnitTag.KIND, ContentId.of(content.getNamespace(), WRECK));
        this.infantryTag = content.require(UnitTag.KIND, ContentId.of(content.getNamespace(), INFANTRY));
        this.markerTag   = content.require(UnitTag.KIND, ContentId.of(content.getNamespace(), MARKER));

        this.standGuardOrder = content.require(OrderType.KIND, ContentId.of(content.getNamespace(), STAND_GUARD));
        this.shutdownOrder   = content.require(OrderType.KIND, ContentId.of(content.getNamespace(), SHUT_DOWN));
        this.repairOrder     = content.require(OrderType.KIND, ContentId.of(content.getNamespace(), REPAIR));
        this.vehicleOrder    = content.require(OrderType.KIND, ContentId.of(content.getNamespace(), BUILD_VEHICLE));
        this.deployAtOrder   = content.require(OrderType.KIND, ContentId.of(content.getNamespace(), DEPLOY_AT));
        this.liftOrder       = content.require(OrderType.KIND, ContentId.of(content.getNamespace(), LIFT));

        this.modeOrders    = collectModeOrders(content);
        this.abilityOrders = collectAbilityOrders(content, List.of(orders.getType(StandardOrder.LOAD), orders.getType(StandardOrder.UNLOAD),
                                                                   this.liftOrder));
    }

    /**
     * @return the game's pack, the provider of its resources
     */
    public @NotNull PackAssets getPack() {
        return this.pack;
    }

    /**
     * @return the schema the content was read over, with the content's types registered
     */
    public @NotNull ContentSchema getSchema() {
        return this.schema;
    }

    /**
     * @return the order types of the engine standard orders in the pack's namespace
     */
    public @NotNull StandardOrders getOrders() {
        return this.orders;
    }

    /**
     * @return the command type of the cheats of a game with one person, part of the game's command stream
     */
    public @NotNull CheatCommandType getCheatCommand() {
        return this.cheatCommand;
    }

    /**
     * @return the engine standard command types of the game's command stream
     */
    public @NotNull StandardCommands getCommands() {
        return this.commands;
    }

    /**
     * @return the declarative requirements of the pack's content
     */
    public @NotNull DeclarativeRequirements getRequirements() {
        return this.content.getRequirements();
    }

    /**
     * @return the Seren faction
     */
    public @NotNull Faction getSeren() {
        return this.seren;
    }

    /**
     * @return the Faber faction
     */
    public @NotNull Faction getFaber() {
        return this.faber;
    }

    /**
     * @return the Caligo faction
     */
    public @NotNull Faction getCaligo() {
        return this.caligo;
    }

    /**
     * @return the alloy resource kind
     */
    public @NotNull ResourceKind getAlloy() {
        return this.alloy;
    }

    /**
     * @return the condensate resource kind
     */
    public @NotNull ResourceKind getCondensate() {
        return this.condensate;
    }

    /**
     * @return the supply, the capacity kind the units of a player use and its buildings provide
     */
    public @NotNull CapacityKind getSupply() {
        return this.supply;
    }

    /**
     * @return the unit tag of the buildings and the building vehicles
     */
    public @NotNull UnitTag getBaseTag() {
        return this.baseTag;
    }

    /**
     * @return the unit tag of the wrecks
     */
    public @NotNull UnitTag getWreckTag() {
        return this.wreckTag;
    }

    /**
     * @return the unit tag of the people, which are not repaired
     */
    public @NotNull UnitTag getInfantryTag() {
        return this.infantryTag;
    }

    /**
     * @return the unit tag of the marks abilities put down, which are never selected
     */
    public @NotNull UnitTag getMarkerTag() {
        return this.markerTag;
    }

    /**
     * @return the idle order of the armed units and buildings that cannot move
     */
    public @NotNull OrderType getStandGuardOrder() {
        return this.standGuardOrder;
    }

    /**
     * @return the order of a worker that shuts a device of the map down
     */
    public @NotNull OrderType getShutdownOrder() {
        return this.shutdownOrder;
    }

    /**
     * @return the order of a unit that repairs a unit or helps to build a building
     */
    public @NotNull OrderType getRepairOrder() {
        return this.repairOrder;
    }

    /**
     * @return the order of a unit that makes a building vehicle for a building site
     */
    public @NotNull OrderType getVehicleOrder() {
        return this.vehicleOrder;
    }

    /**
     * @return the order of a building vehicle that drives to a building site and deploys there
     */
    public @NotNull OrderType getDeployAtOrder() {
        return this.deployAtOrder;
    }

    /**
     * @return the order of a unit that lifts a wreck and brings it to a drop-off
     */
    public @NotNull OrderType getLiftOrder() {
        return this.liftOrder;
    }

    /**
     * @return the order types that start a transformation of a unit type, in the order the unit types list them, unmodifiable
     */
    public @NotNull List<@NotNull OrderType> getModeOrders() {
        return this.modeOrders;
    }

    /**
     * Returns the order types of the abilities of the unit types, in the order the unit types name them, then the transport orders
     * ({@link StandardOrder#LOAD}, {@link StandardOrder#UNLOAD}, {@link #getLiftOrder}).
     *
     * @return the order types, unmodifiable
     */
    public @NotNull List<@NotNull OrderType> getAbilityOrders() {
        return this.abilityOrders;
    }

    /**
     * @return the order types of the pack's content in content order, unmodifiable
     */
    public @NotNull List<@NotNull OrderType> getOrderTypes() {
        return this.content.getTypes(OrderType.KIND);
    }

    /**
     * @return the resource kinds of the pack's content in content order, unmodifiable
     */
    public @NotNull List<@NotNull ResourceKind> getResourceKinds() {
        return this.content.getTypes(ResourceKind.KIND);
    }

    /**
     * @return the unit types of the pack's content in content order, unmodifiable
     */
    public @NotNull List<@NotNull UnitType> getUnitTypes() {
        return this.content.getTypes(UnitType.KIND);
    }

    /**
     * @return the motion profiles of the pack's content in content order, unmodifiable
     */
    public @NotNull List<@NotNull MotionProfile> getMotionProfiles() {
        return this.content.getTypes(MotionProfile.KIND);
    }

    /**
     * @return the weapon types of the pack's content in content order, unmodifiable
     */
    public @NotNull List<@NotNull WeaponType> getWeaponTypes() {
        return this.content.getTypes(WeaponType.KIND);
    }

    /**
     * @return the techs of the pack's content in content order, unmodifiable
     */
    public @NotNull List<@NotNull TechType> getTechs() {
        return this.content.getTypes(TechType.KIND);
    }

    /**
     * @return the upgrades of the pack's content in content order, unmodifiable
     */
    public @NotNull List<@NotNull UpgradeType> getUpgrades() {
        return this.content.getTypes(UpgradeType.KIND);
    }

    /**
     * @return the sound types of the pack's content in content order, unmodifiable
     */
    public @NotNull List<@NotNull SoundType> getSoundTypes() {
        return this.content.getTypes(SoundType.KIND);
    }


    /**
     * Finds the value the content file gives a property of a type.
     *
     * @param <V>      the value type of the property
     * @param type     a type of the pack's content
     * @param property the property
     * @return the value, or {@code null} if the content file gives the type none
     */
    public <V> @Nullable V findValue(@NotNull ContentType type, @NotNull TypeProperty<V> property) {
        return this.content.getDefinition(type).get(property);
    }

    /**
     * Returns the shown name of a content type: its name in the content ({@link HudProperties#getName()}), or else the name of its content id
     * with a capital first letter and spaces between its words.
     *
     * @param type the content type
     * @return the name
     */
    public @NotNull String getName(@NotNull ContentType type) {
        HudProperties properties = this.findHudProperties(type);
        String declared = properties != null ? this.findValue(type, properties.getName()) : null;

        if (declared != null && !declared.isEmpty()) {
            return declared;
        }

        String name = type.getId().getName().replace(WORD_SEPARATOR, ' ');

        return name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
    }

    /**
     * Finds the picture that shows a unit type, an order type, a tech or an upgrade on the HUD ({@link HudProperties#getIcon()}).
     *
     * @param type the content type
     * @return the resource key of the picture, or {@code null} for a type without picture
     */
    public @Nullable ResourceKey findIcon(@NotNull ContentType type) {
        HudProperties properties = this.findHudProperties(type);
        String icon = properties != null ? this.findValue(type, properties.getIcon()) : null;

        return icon != null && !icon.isEmpty() ? ResourceKey.of(icon) : null;
    }

    /**
     * Returns the character of the key of the command button of a unit type, an order type, a tech or an upgrade
     * ({@link HudProperties#getHotkey()}).
     *
     * @param type the content type
     * @return the character as a text of one code point, or an empty text for a button without key
     */
    public @NotNull String getHotkey(@NotNull ContentType type) {
        HudProperties properties = this.findHudProperties(type);
        String hotkey = properties != null ? this.findValue(type, properties.getHotkey()) : null;

        return hotkey != null ? hotkey : "";
    }

    /**
     * Finds the HUD properties of a content type of the pack's content.
     */
    private @Nullable HudProperties findHudProperties(@NotNull ContentType type) {
        return this.content.getNamespace().equals(type.getId().getNamespace()) ? HudProperties.find(type) : null;
    }

    /**
     * Registers the game's properties ({@link SmogfrontUnitProperties#getProperties()}, {@link HudProperties}, {@link CombatProperties},
     * {@link SoundProperties}), the statuses and the content in the content registry of a game definition.
     *
     * @param registry the open content registry
     * @throws IllegalArgumentException if the registry already has a property or a type of the content
     * @throws IllegalStateException    if the registration is closed
     */
    public void register(@NotNull ContentRegistry registry) {
        addProperties(registry);
        SmogfrontStatuses.register(registry);
        this.content.register(registry);
    }

    /**
     * Closes the game's pack.
     *
     * @throws IOException if the pack cannot be closed
     */
    @Override
    public void close() throws IOException {
        this.pack.close();
    }
}
