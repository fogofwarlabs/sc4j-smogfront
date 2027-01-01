package org.fogofwarlabs.sc4j.smogfront.content;

import org.fogofwarlabs.sc4j.base.binary.LittleEndianUtils;
import org.fogofwarlabs.sc4j.base.exception.Exceptions;
import org.fogofwarlabs.sc4j.base.json.JsonObjectReader;
import org.fogofwarlabs.sc4j.engine.resource.ResourceFiles;
import org.fogofwarlabs.sc4j.engine.resource.ResourceInput;
import org.fogofwarlabs.sc4j.engine.resource.ResourceLoader;
import org.fogofwarlabs.sc4j.engine.resource.ResourceType;
import org.fogofwarlabs.sc4j.engine.resource.graphics.*;
import org.fogofwarlabs.sc4j.engine.resource.pack.PackSource;
import org.fogofwarlabs.sc4j.engine.resource.texel.ByteContent;
import org.fogofwarlabs.sc4j.engine.resource.texel.TexelFormat;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Reads a sprite sheet of the game's pack whose pictures are stored as texture blocks, listed in the {@value #SECTION} section of
 * {@code pack.json}, as a {@link SpriteSheet}. The blocks stay in the pack until they are uploaded.
 * <p>
 * The sheet's JSON gives how its frames lie: the cell size ({@code frameWidth}, {@code frameHeight}), the frames of the clip ({@code columns}),
 * the facings ({@code rows}), the {@code anchor} ({@code x}, {@code y}), the texels along one unit of the world's projection
 * ({@code texelsPerUnit}, {@code 1} if absent) and, for a unit that shoots, the muzzles of the frames ({@link FrameMuzzle#PROPERTY}):
 * {@code muzzles}, a list for each frame with the {@value FrameMuzzle#VALUE_COUNT} numbers of each muzzle in turn, and, in a sheet that shows a
 * shot, {@code muzzleDelays}, the ticks from the shot until each muzzle fires. {@code blocks} names the file of the blocks beside it.
 * <p>
 * The file of the blocks starts with the four bytes {@code SFBS} and the length of a JSON header as a 32 bit little-endian number. The header
 * gives the texture size ({@code width}, {@code height}), the cell size and the frame count ({@code frames}), which are those of the sheet's
 * JSON, the cells per texture row ({@code atlasColumns}; frame {@code k} lies in cell {@code k % atlasColumns} of row {@code k / atlasColumns})
 * and the layers ({@code layers}: {@code name}, {@code format} and byte {@code size} of each, and {@code file} for a layer whose blocks are the
 * whole of another file beside it). The blocks of the layers without a file follow the header in that order, block rows from the top. The layers
 * are {@value #COLOR_LAYER}, the picture with its shadow, and {@value #TEAM_LAYER}, the team colour mask in alpha.
 */
public final class BlockSheetLoader implements ResourceLoader<SpriteSheet> {
    /**
     * The resource type of the block sheets.
     */
    public static final @NotNull ResourceType<SpriteSheet> TYPE = new ResourceType<>("block sheet", SpriteSheet.class);
    /**
     * The section of {@code pack.json} that lists the block sheets.
     */
    public static final @NotNull String SECTION = "textureSheets";
    /**
     * The layer of the picture with its team colour paint in black and its shadow under it as black.
     */
    public static final @NotNull String COLOR_LAYER = "colour";
    /**
     * The layer of the team colour mask: white, with the mask weighted by the picture's coverage in alpha.
     */
    public static final @NotNull String TEAM_LAYER = "team";

    /**
     * The reading of the team layer, whose mask is in alpha.
     */
    private static final @NotNull Swizzle TEAM_SWIZZLE = Swizzle.broadcast(Channel.ALPHA);

    private static final byte @NotNull [] MAGIC = {'S', 'F', 'B', 'S'};
    private static final int PREFIX_LENGTH = MAGIC.length + Integer.BYTES;

    private static final @NotNull String FRAME_WIDTH_FIELD = "frameWidth";
    private static final @NotNull String FRAME_HEIGHT_FIELD = "frameHeight";

    private static final @NotNull String BLOCKS_FIELD = "blocks";
    private static final @NotNull String COLUMNS_FIELD = "columns";
    private static final @NotNull String ROWS_FIELD = "rows";
    private static final @NotNull String ANCHOR_FIELD = "anchor";
    private static final @NotNull String X_FIELD = "x";
    private static final @NotNull String Y_FIELD = "y";
    private static final @NotNull String TEXELS_PER_UNIT_FIELD = "texelsPerUnit";
    private static final @NotNull String MUZZLES_FIELD = "muzzles";
    private static final @NotNull String MUZZLE_DELAYS_FIELD = "muzzleDelays";

    private static final @NotNull String WIDTH_FIELD = "width";
    private static final @NotNull String HEIGHT_FIELD = "height";
    private static final @NotNull String FRAMES_FIELD = "frames";
    private static final @NotNull String ATLAS_COLUMNS_FIELD = "atlasColumns";
    private static final @NotNull String LAYERS_FIELD = "layers";
    private static final @NotNull String NAME_FIELD = "name";
    private static final @NotNull String FORMAT_FIELD = "format";
    private static final @NotNull String SIZE_FIELD = "size";
    private static final @NotNull String FILE_FIELD = "file";

    /**
     * Reads the header at the start of a file of blocks.
     */
    private static byte @NotNull [] readHeader(@NotNull ResourceInput file, @NotNull String location) throws IOException {
        try (InputStream input = Channels.newInputStream(file.openChannel(0))) {
            byte[] prefix = input.readNBytes(PREFIX_LENGTH);

            if (prefix.length < PREFIX_LENGTH || !Arrays.equals(prefix, 0, MAGIC.length, MAGIC, 0, MAGIC.length)) {
                throw Exceptions.newIOException("{0}: no block sheet.", location);
            }

            int length = LittleEndianUtils.readInt32(prefix, MAGIC.length);
            byte[] header = length > 0 ? input.readNBytes(length) : new byte[0];

            if (length <= 0 || header.length < length) {
                throw Exceptions.newIOException("{0}: the header length {1} does not fit the file.", location, length);
            }

            return header;
        }
    }

    /**
     * Reads the frames of a sheet: their cells, the anchor and the scale, and the muzzles.
     */
    private static @NotNull SpriteLayout readLayout(@NotNull JsonObjectReader sheet, @NotNull JsonObjectReader header) throws IOException {
        int frameWidth = sheet.getInt(FRAME_WIDTH_FIELD);
        int frameHeight = sheet.getInt(FRAME_HEIGHT_FIELD);
        int frameCount = sheet.getInt(COLUMNS_FIELD) * sheet.getInt(ROWS_FIELD);
        int atlasColumns = header.getInt(ATLAS_COLUMNS_FIELD);

        if (header.getInt(FRAMES_FIELD) != frameCount || header.getInt(FRAME_WIDTH_FIELD) != frameWidth ||
            header.getInt(FRAME_HEIGHT_FIELD) != frameHeight || atlasColumns < 1) {
            throw Exceptions.newIOException("{0}: the blocks are not those of {1} frames of {2}x{3}.", header.getLocation(), frameCount,
                                            frameWidth, frameHeight);
        }

        JsonObjectReader anchor = sheet.getObject(ANCHOR_FIELD);
        SpriteLayout.Builder layout = new SpriteLayout.Builder(frameWidth, frameHeight, header.getInt(WIDTH_FIELD), header.getInt(HEIGHT_FIELD))
                .setAnchor(anchor.getInt(X_FIELD), anchor.getInt(Y_FIELD))
                .setUnitsPerPixel(sheet.getInt(TEXELS_PER_UNIT_FIELD, 1));

        for (int frame = 0; frame < frameCount; frame++) {
            layout.addFrame(new SpriteFrame(0, 0, frameWidth, frameHeight, frame % atlasColumns * frameWidth, frame / atlasColumns * frameHeight));
        }

        List<?> muzzles = Objects.requireNonNullElse(sheet.findArray(MUZZLES_FIELD), List.of());
        int[] delays = readNumbers(Objects.requireNonNullElse(sheet.findArray(MUZZLE_DELAYS_FIELD), List.of()),
                                   sheet.getLocation(MUZZLE_DELAYS_FIELD));

        if (!muzzles.isEmpty() && muzzles.size() != frameCount) {
            throw Exceptions.newIOException("{0}: the muzzles of {1} frames do not fit {2} frames.", sheet.getLocation(), muzzles.size(), frameCount);
        }

        for (int frame = 0; frame < muzzles.size(); frame++) {
            String location = JsonObjectReader.getElementLocation(sheet.getLocation(MUZZLES_FIELD), frame);
            int[] values = readNumbers(JsonObjectReader.toArray(muzzles.get(frame), location), location);

            if (values.length % FrameMuzzle.VALUE_COUNT != 0) {
                throw Exceptions.newIOException("{0}: {1} numbers are no muzzles of {2} numbers each.", location, values.length,
                                                FrameMuzzle.VALUE_COUNT);
            }

            layout.setValue(FrameMuzzle.PROPERTY, frame, new FrameMuzzle(values, delays));
        }

        return layout.build();
    }

    /**
     * Reads numbers of a JSON list.
     */
    private static int @NotNull [] readNumbers(@NotNull List<?> values, @NotNull String location) throws IOException {
        int[] numbers = new int[values.size()];

        for (int index = 0; index < numbers.length; index++) {
            numbers[index] = JsonObjectReader.toInt(values.get(index), JsonObjectReader.getElementLocation(location, index));
        }

        return numbers;
    }

    /**
     * Reads the layers a file of blocks lists, each with the range of that file or the file of its own its blocks lie in.
     */
    private static @NotNull List<@NotNull SheetLayer> readLayers(@NotNull ResourceFiles files, @NotNull String path,
                                                                 @NotNull JsonObjectReader header, long offset, long fileSize) throws IOException {
        List<?> listed = header.getArray(LAYERS_FIELD);
        List<SheetLayer> layers = new ArrayList<>(listed.size());
        long start = offset;

        for (int index = 0; index < listed.size(); index++) {
            String location = JsonObjectReader.getElementLocation(header.getLocation(LAYERS_FIELD), index);
            JsonObjectReader layer = JsonObjectReader.of(listed.get(index), location);
            LayerRole role = findRole(layer);
            int size = layer.getInt(SIZE_FIELD);
            String file = layer.findText(FILE_FIELD);
            ByteContent blocks = file == null ? ByteContent.ofResource(files, path, start, size) : openLayer(files, path, layer, file, size);
            BlockStorage storage = BlockStorage.of(TexelFormat.valueOf(layer.getText(FORMAT_FIELD)),
                                                   header.getInt(WIDTH_FIELD), header.getInt(HEIGHT_FIELD), List.of(blocks));

            layers.add(new SheetLayer(role, storage, role == LayerRoles.TEAM_MASK ? TEAM_SWIZZLE : Swizzle.IDENTITY));

            if (file == null) {
                start += size;
            }
        }

        if (start > fileSize) {
            throw Exceptions.newIOException("{0}: the layers of {1} bytes do not fit the file.", header.getLocation(), start - offset);
        }

        return layers;
    }

    /**
     * Opens the blocks of a layer that has a file of its own beside the file that lists it.
     */
    private static @NotNull ByteContent openLayer(@NotNull ResourceFiles files, @NotNull String path,
                                                  @NotNull JsonObjectReader layer, @NotNull String file, int size) throws IOException {
        String layerPath = PackSource.resolveSibling(path, file);
        long fileSize = files.open(layerPath).getSize();

        if (fileSize != size) {
            throw Exceptions.newIOException("{0}: the file {1} has {2} bytes, not {3}.", layer.getLocation(), file, fileSize, size);
        }

        return ByteContent.ofResource(files, layerPath, 0, size);
    }

    /**
     * Finds the role of a layer of a file of blocks.
     */
    private static @NotNull LayerRole findRole(@NotNull JsonObjectReader layer) throws IOException {
        String name = layer.getText(NAME_FIELD);

        return switch (name) {
            case COLOR_LAYER -> LayerRoles.COLOR;
            case TEAM_LAYER -> LayerRoles.TEAM_MASK;
            default -> throw Exceptions.newIOException("{0}: unknown layer {1}.", layer.getLocation(NAME_FIELD), name);
        };
    }


    /**
     * Reads one resource.
     * <p>
     * Reads a block sheet from its JSON and the header of its blocks; the blocks are read from the pack files when they are uploaded. Refuses a
     * sheet with a missing or malformed field, with blocks that are not those of its frames or without a colour layer.
     *
     * @param files the files of the provider
     * @param path  the path of the resource's file
     * @return the sprite sheet with the sheet's frames and layers
     * @throws IOException if a file cannot be read or is not a block sheet of the format
     */
    @Override
    public @NotNull SpriteSheet load(@NotNull ResourceFiles files, @NotNull String path) throws IOException {
        JsonObjectReader sheet = JsonObjectReader.parse(files.read(path), files.getLocation() + "!" + path);
        String blocksPath = PackSource.resolveSibling(path, sheet.getText(BLOCKS_FIELD));
        String blocksLocation = files.getLocation() + "!" + blocksPath;
        ResourceInput file = files.open(blocksPath);
        byte[] header = readHeader(file, blocksLocation);
        JsonObjectReader blocks = JsonObjectReader.parse(header, blocksLocation);

        try {
            List<SheetLayer> layers = readLayers(files, blocksPath, blocks, PREFIX_LENGTH + header.length, file.getSize());
            SpriteSheet read = new SpriteSheet(readLayout(sheet, blocks), layers);

            if (!read.hasLayer(LayerRoles.COLOR)) {
                throw Exceptions.newIOException("{0}: no layer {1}.", blocksLocation, COLOR_LAYER);
            }

            return read;
        } catch (IllegalArgumentException exception) {
            throw Exceptions.newIOException(exception, "{0}: {1}", blocksLocation, exception.getMessage());
        }
    }
}
