package org.fogofwarlabs.sc4j.smogfront.campaign;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.file.LocalFile;
import org.fogofwarlabs.sc4j.base.file.LocalFolder;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.base.json.JsonWriterUtils;
import org.fogofwarlabs.sc4j.base.log.Logger;
import org.fogofwarlabs.sc4j.smogfront.computer.ComputerLevel;
import org.fogofwarlabs.sc4j.smogfront.trigger.CarriedValues;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the progress of campaigns in JSON files of a folder, one file {@code <campaign id>.json} for each campaign:
 * <ul>
 *     <li>{@code version}: {@value #VERSION};</li>
 *     <li>{@code lastMission}: the id of the mission played last, missing for none, and {@code difficulty}: the name of its difficulty;</li>
 *     <li>{@code missions}: an array of the missions that are done: {@code id}, {@code difficulty}, {@code next} (the id of the mission the
 *     triggers chose, missing for none) and {@code values} (an object of the carried values by name, missing for none).</li>
 * </ul>
 * A file is written beside its place and moved over the old one. A file that cannot be read gives an empty progress and a line of the log, and is
 * kept as {@code <campaign id>.json.broken}.
 */
public final class FileCampaignProgressStore implements CampaignProgressStore {
    /**
     * The version of the files.
     */
    public static final int VERSION = 1;

    private static final @NotNull Logger LOGGER = Logger.of(FileCampaignProgressStore.class);

    private static final @NotNull String FILE_EXTENSION = ".json";
    private static final @NotNull String BROKEN_EXTENSION = ".broken";

    private static final @NotNull String VERSION_FIELD = "version";
    private static final @NotNull String LAST_MISSION = "lastMission";
    private static final @NotNull String DIFFICULTY = "difficulty";
    private static final @NotNull String MISSIONS = "missions";
    private static final @NotNull String ID = "id";
    private static final @NotNull String NEXT = "next";
    private static final @NotNull String VALUES = "values";

    private static @NotNull CampaignProgress read(@NotNull JsonObjectReader root) throws IOException {
        Map<String, MissionResult> results = new LinkedHashMap<>();
        List<?> missions = root.getArray(MISSIONS);

        if (root.getInt(VERSION_FIELD) != VERSION) {
            throw Exceptions.newIOException("{0}: unknown version {1}.", root.getLocation(VERSION_FIELD), root.getInt(VERSION_FIELD));
        }

        for (int index = 0; index < missions.size(); index++) {
            String location = JsonObjectReader.getElementLocation(root.getLocation(MISSIONS), index);
            JsonObjectReader mission = JsonObjectReader.of(missions.get(index), location);
            JsonObjectReader values = mission.findObject(VALUES);
            String missionId = mission.getText(ID);
            ComputerLevel difficulty = readDifficulty(mission);
            CarriedValues carriedValues = values != null ? CarriedValues.read(values) : CarriedValues.EMPTY;

            results.put(missionId, new MissionResult(difficulty, carriedValues, mission.findText(NEXT)));
        }

        return new CampaignProgress(results, root.findText(LAST_MISSION), readDifficulty(root));
    }

    private static @NotNull ComputerLevel readDifficulty(@NotNull JsonObjectReader object) throws IOException {
        String name = object.getText(DIFFICULTY);
        ComputerLevel difficulty = ComputerLevel.find(name);

        if (difficulty == null) {
            throw Exceptions.newIOException("{0}: unknown difficulty {1}.", object.getLocation(DIFFICULTY), name);
        }

        return difficulty;
    }

    private static @NotNull Map<@NotNull String, @NotNull Object> write(@NotNull CampaignProgress progress) {
        Map<String, Object> root = new LinkedHashMap<>();
        List<Object> missions = new ArrayList<>();

        root.put(VERSION_FIELD, VERSION);

        if (progress.getLastMission() != null) {
            root.put(LAST_MISSION, progress.getLastMission());
        }

        root.put(DIFFICULTY, progress.getDifficulty().getName());

        for (Map.Entry<String, MissionResult> entry : progress.getResults().entrySet()) {
            MissionResult result = entry.getValue();
            Map<String, Object> mission = new LinkedHashMap<>();

            mission.put(ID, entry.getKey());
            mission.put(DIFFICULTY, result.getDifficulty().getName());

            if (result.getNextMission() != null) {
                mission.put(NEXT, result.getNextMission());
            }

            if (!result.getValues().isEmpty()) {
                mission.put(VALUES, result.getValues().getValues());
            }

            missions.add(mission);
        }

        root.put(MISSIONS, missions);

        return root;
    }


    private final @NotNull LocalFolder folder;

    /**
     * Creates a {@link FileCampaignProgressStore} instance.
     *
     * @param folder the folder of the files, created with the first file
     */
    public FileCampaignProgressStore(@NotNull LocalFolder folder) {
        this.folder = folder;
    }

    private @NotNull LocalFile getFile(@NotNull String campaignId) {
        return this.folder.getFile(campaignId + FILE_EXTENSION);
    }


    /**
     * Reads the progress of a campaign.
     * <p>
     * A file that cannot be read is moved aside, where the next progress does not overwrite it.
     *
     * @param campaignId the id of the campaign
     * @return the progress, {@link CampaignProgress#EMPTY} if none is kept or it cannot be read
     */
    @Override
    public @NotNull CampaignProgress load(@NotNull String campaignId) {
        LocalFile file = this.getFile(campaignId);

        if (!file.exists()) {
            return CampaignProgress.EMPTY;
        }

        try {
            return read(JsonObjectReader.parse(file.readAllBytes(), file.getName()));
        } catch (IOException | RuntimeException exception) {
            LOGGER.warning("CAMPAIGN PROGRESS NOT READ: {0}", exception.getMessage());

            this.keepBroken(file);

            return CampaignProgress.EMPTY;
        }
    }

    private void keepBroken(@NotNull LocalFile file) {
        try {
            file.moveTo(this.folder.getFile(file.getName() + BROKEN_EXTENSION));
        } catch (IOException exception) {
            LOGGER.warning("BROKEN CAMPAIGN PROGRESS NOT KEPT: {0}", exception.getMessage());
        }
    }

    /**
     * Keeps the progress of a campaign in place of the one kept before.
     *
     * @param campaignId the id of the campaign
     * @param progress   the progress
     * @throws IOException if the progress cannot be kept; the one kept before stays
     */
    @Override
    public void save(@NotNull String campaignId, @NotNull CampaignProgress progress) throws IOException {
        this.getFile(campaignId).writeText(JsonWriterUtils.write(write(progress)));
    }
}
