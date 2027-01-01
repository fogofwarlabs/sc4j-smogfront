package org.fogofwarlabs.sc4j.smogfront.client;

import org.fogofwarlabs.sc4j.engine.resource.*;
import org.fogofwarlabs.sc4j.engine.resource.graphics.Picture;
import org.fogofwarlabs.sc4j.engine.resource.graphics.PixelStorage;
import org.fogofwarlabs.sc4j.engine.resource.graphics.TeamColorComposer;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;

/**
 * Provides the resources of another provider and, under the keys of {@link #toNeutralKey}, its pictures a second time with a neutral colour in
 * place of the team colour: a widget that draws no team colour shows such a picture as the unit of no player.
 */
public final class NeutralPictures implements ResourceProvider {
    /**
     * The colour in place of the team colour, packed {@code 0xRRGGBBAA}.
     */
    public static final int NEUTRAL_COLOR = 0xC8C8C0FF;

    private static final @NotNull String NEUTRAL_PREFIX = "neutral" + ResourceKey.SEGMENT_SEPARATOR;

    /**
     * Returns the key of a picture with the neutral colour in place of the team colour.
     *
     * @param key the key of the picture in the other provider
     * @return the key of the neutral picture in a {@link NeutralPictures} instance
     */
    public static @NotNull ResourceKey toNeutralKey(@NotNull ResourceKey key) {
        return ResourceKey.of(NEUTRAL_PREFIX + key.getName());
    }

    /**
     * Returns the key in the other provider of a resource of this provider.
     *
     * @param type the resource type
     * @param key  the key of the resource
     * @return the key without the prefix of {@link #toNeutralKey} for a picture that has it, else the key
     */
    private static @NotNull ResourceKey toSourceKey(@NotNull ResourceType<?> type, @NotNull ResourceKey key) {
        boolean neutral = type == ResourceTypes.PICTURE && key.getName().startsWith(NEUTRAL_PREFIX);

        return neutral ? ResourceKey.of(key.getName().substring(NEUTRAL_PREFIX.length())) : key;
    }


    private final @NotNull ResourceProvider resources;

    /**
     * Creates a {@link NeutralPictures} instance.
     *
     * @param resources the other provider
     */
    public NeutralPictures(@NotNull ResourceProvider resources) {
        this.resources = resources;
    }

    /**
     * Loads a resource.
     * <p>
     * Loads the resource of the other provider; a picture under a key of {@link #toNeutralKey} is the other provider's picture with the same
     * size, anchor and borders, {@link #NEUTRAL_COLOR} mixed into its colours by its team colour mask, and no mask.
     *
     * @param <T>  the model type
     * @param type the resource type
     * @param key  the key of the resource
     * @return the resource
     * @throws ResourceNotFoundException if the provider has no resource of the type under the key, or does not offer the type
     * @throws IOException               if the resource cannot be read
     */
    @Override
    public <T> @NotNull T load(@NotNull ResourceType<T> type, @NotNull ResourceKey key) throws IOException {
        ResourceKey sourceKey = toSourceKey(type, key);
        T resource = this.resources.load(type, sourceKey);

        if (sourceKey.equals(key) || !(resource instanceof Picture picture) || picture.findTeamMask() == null) {
            return resource;
        }

        int width = picture.getWidth();
        int height = picture.getHeight();
        int[] pixels = new int[width * height];

        TeamColorComposer.composeArgb(picture.getSheet(), 0, NEUTRAL_COLOR, pixels, 0);

        return type.cast(new Picture(PixelStorage.ofRgba(width, height, pixels), null,
                                     picture.getAnchorX(), picture.getAnchorY(),
                                     picture.getBorderLeft(), picture.getBorderTop(), picture.getBorderRight(), picture.getBorderBottom()));
    }

    /**
     * Tells whether the provider has a resource, for a reader whose resource is optional.
     * <p>
     * Asks the other provider, for a picture under a key of {@link #toNeutralKey} with the picture's key there.
     *
     * @param type the resource type
     * @param key  the key of the resource
     * @return {@code true} if the provider has a resource of the type under the key, {@code false} if it has none or does not offer the type
     * @throws IOException if the resource exists but cannot be read
     */
    @Override
    public boolean contains(@NotNull ResourceType<?> type, @NotNull ResourceKey key) throws IOException {
        return this.resources.contains(type, toSourceKey(type, key));
    }
}
