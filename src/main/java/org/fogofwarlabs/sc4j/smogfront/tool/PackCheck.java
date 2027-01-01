package org.fogofwarlabs.sc4j.smogfront.tool;

import org.fogofwarlabs.sc4j.engine.animation.AnimationSet;
import org.fogofwarlabs.sc4j.engine.content.definition.UnitProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.VisualProperties;
import org.fogofwarlabs.sc4j.engine.content.definition.WeaponProperties;
import org.fogofwarlabs.sc4j.engine.content.type.UnitType;
import org.fogofwarlabs.sc4j.engine.content.type.VisualType;
import org.fogofwarlabs.sc4j.engine.content.type.WeaponType;
import org.fogofwarlabs.sc4j.engine.game.MapReference;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.resource.ResourceKey;
import org.fogofwarlabs.sc4j.engine.resource.ResourceType;
import org.fogofwarlabs.sc4j.engine.resource.ResourceTypes;
import org.fogofwarlabs.sc4j.engine.resource.graphics.FrameValues;
import org.fogofwarlabs.sc4j.engine.resource.pack.PackAssets;
import org.fogofwarlabs.sc4j.engine.rules.combat.WeaponMount;
import org.fogofwarlabs.sc4j.smogfront.SmogfrontData;
import org.fogofwarlabs.sc4j.smogfront.campaign.Campaign;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignLibrary;
import org.fogofwarlabs.sc4j.smogfront.content.*;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reads every block sheet, sprite sheet, tileset and picture of the game's pack once and prints how many of each kind it read. A sprite sheet
 * with a block sheet is read as such and not as a picture sheet. Then it checks that the sheets of every unit type that shoots hold its muzzles
 * ({@link FrameMuzzle}), and checks the briefings of the maps and the campaign files with their maps ({@link CampaignCheck}) and prints how many
 * missions each campaign has.
 */
public final class PackCheck {
    private static final @NotNull List<@NotNull ResourceType<?>> TYPES = List.of(BlockSheetLoader.TYPE, ResourceTypes.SPRITE_SHEET,
                                                                                 ResourceTypes.TILE_GRAPHICS, ResourceTypes.TILESET_LEGEND,
                                                                                 ResourceTypes.PICTURE);

    private final @NotNull SmogfrontContent content;
    private final @NotNull PackAssets pack;
    private final @NotNull SmogfrontMaps maps;
    private final @NotNull CampaignLibrary campaigns;

    /**
     * Creates a {@link PackCheck} instance.
     *
     * @param data the game's data, which stays open during the check
     */
    public PackCheck(@NotNull SmogfrontData data) {
        this.content   = data.getContent();
        this.pack      = this.content.getPack();
        this.maps      = data.getMaps();
        this.campaigns = data.getCampaigns();
    }


    /**
     * Checks the pack, the maps and the campaign files.
     * <p>
     * Reads the resources of the pack kind by kind and prints one line per kind with the number read, then checks the muzzles, the briefings and the
     * campaign files.
     *
     * @throws ModException if a resource or a campaign file cannot be read, a muzzle is missing, or a briefing or a campaign has a problem
     */
    public void check() throws ModException {
        for (ResourceType<?> type : TYPES) {
            int count = 0;

            for (ResourceKey key : this.pack.getKeys(type)) {
                if (type == ResourceTypes.SPRITE_SHEET && this.pack.contains(BlockSheetLoader.TYPE, key)) {
                    continue;
                }

                try {
                    this.pack.load(type, key);
                } catch (IOException | RuntimeException exception) {
                    throw ModException.create(exception, "The {0} {1} cannot be read: {2}", type.getName(), key.getName(), exception.getMessage());
                }

                count++;
            }

            System.out.println(type.getName() + ": " + count);
        }

        this.checkMuzzles();
        this.checkCampaigns();
    }

    /**
     * Checks that every unit type with a weapon that fires a projectile or flashes shoots from a marked muzzle: every frame of the standing sheet
     * of its gun, its module or else its visual, and of a sheet that shows a shot has one.
     */
    private void checkMuzzles() throws ModException {
        List<String> missing = new ArrayList<>();
        int count = 0;

        for (UnitType type : this.content.getUnitTypes()) {
            if (!this.canShoot(type)) {
                continue;
            }

            VisualType module = this.content.findValue(type, SmogfrontUnitProperties.MODULE);
            VisualType gun = module != null ? module : this.content.findValue(type, UnitProperties.VISUAL);

            count++;

            if (gun == null || !this.hasMuzzles(gun)) {
                missing.add(this.content.getName(type));
            }
        }

        System.out.println("units with muzzles: " + (count - missing.size()));

        if (!missing.isEmpty()) {
            throw ModException.create("The sheets of units that shoot have no muzzles: {0}", String.join(", ", missing));
        }
    }

    private boolean canShoot(@NotNull UnitType type) {
        for (WeaponMount mount : Objects.requireNonNullElse(this.content.findValue(type, UnitProperties.WEAPONS), List.<WeaponMount>of())) {
            WeaponType weapon = mount.getWeapon();

            if (this.content.findValue(weapon, WeaponProperties.PROJECTILE) != null ||
                Boolean.TRUE.equals(this.content.findValue(weapon, CombatProperties.MUZZLE_FLASH))) {
                return true;
            }
        }

        return false;
    }

    private boolean hasMuzzles(@NotNull VisualType gun) throws ModException {
        AnimationSet set = this.content.findValue(gun, VisualProperties.ANIMATION_SET);
        String name = Objects.requireNonNullElse(this.content.findValue(gun, VisualProperties.SPRITE_SHEET), "");
        ResourceKey standing = VisualProperties.getSpriteSheetKey(gun, name);
        boolean shot = this.hasMuzzles(standing, true);

        for (int index = 0; set != null && !shot && index < set.getAnimationCount(); index++) {
            ResourceKey sheet = set.getClip(index).findSheet();

            shot = sheet != null && this.hasMuzzles(sheet, true);
        }

        return shot && this.hasMuzzles(standing, false);
    }

    /**
     * Checks whether every frame of a sheet has a muzzle, and shows a shot if that is asked for.
     */
    private boolean hasMuzzles(@NotNull ResourceKey sheet, boolean shot) throws ModException {
        try {
            FrameValues<FrameMuzzle> muzzles = this.pack.load(BlockSheetLoader.TYPE, sheet).getLayout().getValues(FrameMuzzle.PROPERTY);

            for (int frame = 0; frame < muzzles.getFrameCount(); frame++) {
                FrameMuzzle muzzle = muzzles.get(frame);

                if (muzzle.getCount() == 0 || shot && !muzzle.isShot()) {
                    return false;
                }
            }
        } catch (IOException exception) {
            throw ModException.create(exception, "The sheet {0} cannot be read: {1}", sheet.getName(), exception.getMessage());
        }

        return true;
    }

    private void checkCampaigns() throws ModException {
        CampaignCheck check = new CampaignCheck(this.maps, this.pack);
        List<String> problems = new ArrayList<>();

        for (MapReference map : this.maps.getReferences()) {
            problems.addAll(check.checkBriefing(map));
        }

        for (String name : CampaignLibrary.NAMES) {
            Campaign campaign;

            try {
                campaign = this.campaigns.load(name);
            } catch (IOException exception) {
                throw ModException.create(exception, "The campaign {0} cannot be read: {1}", name, exception.getMessage());
            }

            for (String problem : check.check(campaign)) {
                problems.add("campaign " + name + ", " + problem);
            }

            System.out.println("campaign " + name + ": " + campaign.getMissions().size() + " missions");
        }

        if (!problems.isEmpty()) {
            throw ModException.create("The campaigns have problems: {0}", String.join("; ", problems));
        }
    }
}
