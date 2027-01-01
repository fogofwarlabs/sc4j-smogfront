package org.fogofwarlabs.sc4j.smogfront;

import org.fogofwarlabs.sc4j.base.exception.IgnoreException;
import org.fogofwarlabs.sc4j.engine.mod.*;
import org.fogofwarlabs.sc4j.smogfront.campaign.CampaignLibrary;
import org.fogofwarlabs.sc4j.smogfront.client.TitleScene;
import org.fogofwarlabs.sc4j.smogfront.client.menu.SmogfrontOptions;
import org.fogofwarlabs.sc4j.smogfront.computer.task.ComputerSimulateTask;
import org.fogofwarlabs.sc4j.smogfront.content.SmogfrontContent;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontGames;
import org.fogofwarlabs.sc4j.smogfront.game.SmogfrontModGames;
import org.fogofwarlabs.sc4j.smogfront.map.SmogfrontMaps;
import org.fogofwarlabs.sc4j.smogfront.replay.SmogfrontReplayFormat;
import org.fogofwarlabs.sc4j.smogfront.rules.SmogfrontRules;
import org.fogofwarlabs.sc4j.smogfront.scenario.ScenarioTask;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Represents Smogfront, a real-time strategy game on the engine: its content, pictures and maps come from a pack of the engine standard data
 * pack format and map files of the engine map format in the game's jar, and its games run the engine default ruleset.
 */
public final class SmogfrontMod implements Mod {
    private final @NotNull Deque<IgnoreException.@NotNull Callback> releases;

    /**
     * Creates a {@link SmogfrontMod} instance; the mod host creates it as the manifest's entry class.
     */
    public SmogfrontMod() {
        this.releases = new ArrayDeque<>();
    }

    /**
     * Opens and validates what the mod needs, such as external data and its version, and registers what the mod adds to the engine. The
     * registration is closed when this method returns; the context stays valid for the whole run ({@link ModRun#getContext()}).
     * <p>
     * A mod that refuses the run throws before it registers anything and releases what it opened itself.
     * <p>
     * Opens the data of the game's jar ({@link SmogfrontData}), then registers the rules and content of Smogfront games
     * ({@link SmogfrontRules}), the pack as the resource provider, the games of the engine's default tasks, the replay format
     * ({@link SmogfrontReplayFormat}), the in-game options ({@link SmogfrontOptions#SCHEMA}), the launch options of the client
     * ({@link SmogfrontOptions#LAUNCH_SCHEMA}), the client (the title first) and the tasks {@value ScenarioTask#NAME} and
     * {@value ComputerSimulateTask#NAME}, the second in place of the engine's task of that name.
     *
     * @param context      the manifest, settings, files, logger, translator, locale and arguments of the run
     * @param registration receives the mod's registrations
     * @throws ModException if the pack, the maps or the campaign cannot be read
     */
    @Override
    public void load(@NotNull ModContext context, @NotNull ModRegistration registration) throws ModException {
        SmogfrontData data = SmogfrontData.open(context);

        this.releases.push(data::close);

        SmogfrontContent content = data.getContent();
        SmogfrontMaps maps = data.getMaps();
        CampaignLibrary campaigns = data.getCampaigns();

        new SmogfrontRules(content, maps).define(registration.getGameDefinition());
        registration.registerResourceProvider(content.getPack());
        registration.registerGames(definition -> new SmogfrontModGames(new SmogfrontGames(definition, content, maps), content, maps));
        registration.registerReplayFormat(files -> SmogfrontReplayFormat.create(files.getIdentity(), content, maps.getCatalog()));
        registration.registerOptions(SmogfrontOptions.SCHEMA);
        registration.registerLaunchOptions(SmogfrontOptions.LAUNCH_SCHEMA);
        registration.registerClient(client -> TitleScene.createFirstScene(client, content, maps, campaigns));
        registration.registerTask(new ScenarioTask(content, maps, campaigns));
        registration.registerTask(new ComputerSimulateTask(content, maps));
    }

    /**
     * Releases what {@link #load} opened, in reverse order.
     */
    @Override
    public void close() {
        while (!this.releases.isEmpty()) {
            IgnoreException.execute(
                    this.releases.pop()
            );
        }
    }
}
