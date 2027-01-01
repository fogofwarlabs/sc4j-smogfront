package org.fogofwarlabs.sc4j.smogfront.trigger.map;

import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.engine.content.type.DataKey;
import org.fogofwarlabs.sc4j.engine.map.MapModel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Holds the triggers of a map that are switched off ({@link MapModel#find} with {@link #KEY}): a map file keeps them in its trigger list with
 * {@code "off": true} ({@link CustomMapFormat#OFF}), and the game never builds or runs them. Each is kept as the JSON object of the map file with
 * its position in the whole trigger list, so that writing the map puts it back where it stood.
 */
public final class OffTriggers {
    /**
     * The key of the switched off triggers of a map.
     */
    public static final @NotNull DataKey<OffTriggers> KEY = DataKey.of("smogfront:off-triggers", OffTriggers.class);


    private final @NotNull List<@NotNull Integer> positions;
    private final @NotNull List<@NotNull Map<@NotNull String, @Nullable Object>> triggers;

    /**
     * Creates an {@link OffTriggers} instance.
     *
     * @param positions the position of each trigger in the whole trigger list of the map, rising, copied
     * @param triggers  the triggers in the same order, each the JSON object of the map file, copied
     * @throws IllegalArgumentException if the lists differ in length or the positions do not rise
     */
    public OffTriggers(@NotNull List<@NotNull Integer> positions, @NotNull List<@NotNull Map<@NotNull String, @Nullable Object>> triggers) {
        if (positions.size() != triggers.size()) {
            throw Exceptions.newIllegalArgumentException("{0} positions for {1} triggers.", positions.size(), triggers.size());
        }

        for (int index = 1; index < positions.size(); index++) {
            if (positions.get(index) <= positions.get(index - 1)) {
                throw Exceptions.newIllegalArgumentException("The positions {0} do not rise.", positions);
            }
        }

        this.positions = List.copyOf(positions);
        this.triggers  = Collections.unmodifiableList(new ArrayList<>(triggers));
    }

    /**
     * @return the position of each trigger in the whole trigger list of the map, rising
     */
    public @NotNull List<@NotNull Integer> getPositions() {
        return this.positions;
    }

    /**
     * @return the triggers, each the JSON object of the map file with {@code "off": true}
     */
    public @NotNull List<@NotNull Map<@NotNull String, @Nullable Object>> getTriggers() {
        return this.triggers;
    }
}
