package org.fogofwarlabs.sc4j.smogfront;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.mod.ModContext;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignLibrary;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignReader;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;

/**
 * Holds the data of the game's jar: the content with its pack, the maps and the campaign files.
 */
public final class SmogfrontData implements AutoCloseable {
    /**
     * Opens the game's pack and reads its content, its maps and its campaign from the game's class loader. Closes the pack if the maps or the
     * campaign cannot be read.
     *
     * @param context the context of the run, whose map folders hold the maps received in network lobbies
     * @return the created {@link SmogfrontData} instance, closed by the caller
     * @throws ModException if the pack, the maps or the campaign cannot be read
     */
    public static @NotNull SmogfrontData open(@NotNull ModContext context) throws ModException {
        ClassLoader loader = SmogfrontData.class.getClassLoader();
        SmogfrontContent content;
        SmogfrontMaps maps;

        try {
            content = SmogfrontContent.open(loader);
        } catch (IOException | IllegalArgumentException exception) {
            throw ModException.create(exception, "The Smogfront pack cannot be read: {0}", exception.getMessage());
        }

        try {
            maps = SmogfrontMaps.load(loader, content.getSchema(), context.createMapFolders());
        } catch (IOException exception) {
            IgnoreException.execute(
                    content::close
            );

            throw ModException.create(exception, "The Smogfront maps cannot be read: {0}", exception.getMessage());
        }

        CampaignLibrary campaigns = new CampaignLibrary(loader, new CampaignReader(maps.getFormat()::resolveType, maps::loadMission));

        try {
            campaigns.load(CampaignLibrary.CAMPAIGN);
        } catch (IOException exception) {
            IgnoreException.execute(
                    content::close
            );

            throw ModException.create(exception, "The Smogfront campaign cannot be read: {0}", exception.getMessage());
        }

        return new SmogfrontData(content, maps, campaigns);
    }


    private final @NotNull SmogfrontContent content;
    private final @NotNull SmogfrontMaps maps;
    private final @NotNull CampaignLibrary campaigns;

    private SmogfrontData(@NotNull SmogfrontContent content, @NotNull SmogfrontMaps maps, @NotNull CampaignLibrary campaigns) {
        this.content   = content;
        this.maps      = maps;
        this.campaigns = campaigns;
    }

    /**
     * @return the game's content with its pack
     */
    public @NotNull SmogfrontContent getContent() {
        return this.content;
    }

    /**
     * @return the game's maps
     */
    public @NotNull SmogfrontMaps getMaps() {
        return this.maps;
    }

    /**
     * @return the game's campaign files
     */
    public @NotNull CampaignLibrary getCampaigns() {
        return this.campaigns;
    }


    /**
     * Closes the game's pack. A failure to close it is ignored.
     */
    @Override
    public void close() {
        IgnoreException.execute(
                this.content::close
        );
    }
}
