package org.fogofwarlabs.sc4j.smogfront.tool;

import org.fogofwarlabs.sc4j.engine.mod.ModContext;
import org.fogofwarlabs.sc4j.engine.mod.ModException;
import org.fogofwarlabs.sc4j.engine.mod.ModTool;
import org.fogofwarlabs.sc4j.smogfront.SmogfrontData;
import org.jetbrains.annotations.NotNull;

/**
 * Runs the check of the game's pack, maps and campaign files ({@link PackCheck}), the tool {@code check-pack} of the manifest.
 */
public final class PackCheckTool implements ModTool {
    /**
     * Creates a {@link PackCheckTool} instance; the mod host creates it as the entry class of the tool.
     */
    public PackCheckTool() {
    }


    /**
     * Runs the tool to its end. The tool closes what it opens; the mod host closes the context's work scope afterwards.
     * <p>
     * A required setting may have no value, and changed settings are not saved.
     * <p>
     * Opens the game's data, checks it and closes it.
     *
     * @param context the manifest, settings, files, logger, translator, locale and arguments of the run
     * @return the tool's exit status, {@code 0} for success
     * @throws ModException if the game's data cannot be read or the check finds a problem
     */
    @Override
    public int run(@NotNull ModContext context) throws ModException {
        try (SmogfrontData data = SmogfrontData.open(context)) {
            new PackCheck(data).check();
        }

        return 0;
    }
}
