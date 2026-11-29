package net.jhjack.infinity.world.special.g16;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * Layout of 20w14inf's {@code G16} — {@code /warp library} (the Babel library).
 *
 * <h2>Original ({@code G16.Generator})</h2>
 * <pre>
 * void applyBiomeDecoration(region) {
 *     for (int k = 0; k &lt; 16; k++) {
 *         BlockPos pos = new BlockPos(16 * chunkX, k * 16, 16 * chunkZ);
 *         library.placeInWorld(region, pos, pos, new StructurePlaceSettings(), 4);
 *     }
 * }
 * </pre>
 * i.e. in <b>every</b> chunk, 16 copies of {@code library.nbt} are stacked from {@code y = 0} to
 * {@code y = 240}, filling the whole 0..255 column. That is the "infinite library reaching the height
 * and depth limits" of the wiki: the structure repeats in all three axes without any spacing, so the
 * world is one solid stack of book-box corridors.
 *
 * <p>{@code library.nbt} is 16×16×16 with 896 book boxes (56 per layer), oak plank floors, ladders and
 * glowstone. Because the template is exactly one chunk wide, the placement is aligned to the chunk
 * grid and never crosses a chunk border.
 *
 * <p>This class holds no Minecraft registry state; {@code G16LibraryPlanTest} checks the layer count,
 * the y positions and the alignment.
 */
public final class G16LibraryPlan {

    /** The structure's size on every axis: 16×16×16, exactly one chunk. */
    public static final int SEGMENT_SIZE = 16;

    /** {@code for (int k = 0; k < 16; k++)}: 16 segments, y = 0, 16, …, 240. */
    public static final int LAYERS = 16;

    /** 1.16 world bottom: the first segment sits on it. */
    public static final int MIN_Y = 0;

    /** 1.16 world height: the last segment ends at {@code 240 + 15 = 255}. */
    public static final int HEIGHT = 256;

    /** {@code G16.Generator#getSpawnHeight()} of the original. */
    public static final int SPAWN_HEIGHT = 30;

    private G16LibraryPlan() {}

    /** The y of segment {@code layer} ({@code layer * 16}); throws outside {@code 0..15}. */
    public static int layerY(int layer) {
        if (layer < 0 || layer >= LAYERS) {
            throw new IllegalArgumentException("layer out of range 0.." + (LAYERS - 1) + ": " + layer);
        }
        return layer * SEGMENT_SIZE;
    }

    /** True when {@code y} is the base of a segment ({@code 0, 16, …, 240}). */
    public static boolean isLayerBase(int y) {
        return y >= MIN_Y && y < HEIGHT && y % SEGMENT_SIZE == 0;
    }

    /** The segment base of a {@code y} inside the stack ({@code y & 15 == 0} for a base). */
    public static int layerOf(int y) {
        return Math.floorDiv(y, SEGMENT_SIZE);
    }

    /**
     * The 16 placement positions of one chunk, in placement order.
     *
     * @param chunkX chunk x (the placement is always {@code 16 * chunkX})
     * @param chunkZ chunk z
     */
    public static List<BlockPos> origins(int chunkX, int chunkZ) {
        List<BlockPos> positions = new ArrayList<>(LAYERS);
        for (int layer = 0; layer < LAYERS; layer++) {
            positions.add(origin(chunkX, chunkZ, layer));
        }
        return List.copyOf(positions);
    }

    /** The placement position of one segment of a chunk. */
    public static BlockPos origin(int chunkX, int chunkZ, int layer) {
        return new BlockPos(chunkX * SEGMENT_SIZE, layerY(layer), chunkZ * SEGMENT_SIZE);
    }

    /** Every chunk places a stack: there is no spacing and no chunk condition in the original. */
    public static boolean placesInChunk(int chunkX, int chunkZ) {
        return true;
    }

    /** The number of structure blocks placed per chunk ({@code 16 * 16 * 16 * 16}). */
    public static int blocksPerChunk() {
        return LAYERS * SEGMENT_SIZE * SEGMENT_SIZE * SEGMENT_SIZE;
    }

    @Override
    public String toString() {
        return "G16LibraryPlan[segments=" + LAYERS + "x" + SEGMENT_SIZE + "^3, y=0.."
                + (HEIGHT - 1) + "]";
    }
}
