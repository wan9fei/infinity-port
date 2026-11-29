package net.jhjack.infinity.world.special.g31;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * The pure geometry of 20w14inf's {@code G31} ({@code /warp spiral}): a grass floor at y = 50 with a
 * mossy-cobblestone spiral on top of it.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * G31.Generator.fillFromNoise(LevelAccessor level, ChunkAccess chunk) {
 *     ChunkPos chunkpos = chunk.getPos();
 *     int i = chunkpos.getMinBlockX(), j = chunkpos.getMinBlockZ();
 *     int k = chunkpos.x >= 0 ? 0 : (chunkpos.z >= 0 ? -1 : 1);     // the spiral centre shift
 *     for (int i1 = 0; i1 &lt; 16; i1++) {              // local x
 *         for (int j1 = 0; j1 &lt; 16; j1++) {          // local z
 *             int k1 = Math.max(Math.abs(i + i1 - k), Math.abs(j + j1 - 0));
 *             if (k1 % 2 == 0) {                     // even "ring": mossy cobblestone, 3 high
 *                 set(i1, 50, j1, MOSSY_COBBLESTONE); set(+1, 51, ..); set(+1, 52, ..);
 *             } else {                               // odd ring: a single grass block
 *                 set(i1, 50, j1, GRASS_BLOCK);
 *             }
 *         }
 *     }
 * }
 * </pre>
 *
 * <p>The result is the documented coordinate sequence (21-01 §9), which is just the square rings
 * {@code max(|x - k|, |z|) = r} around the centre {@code (k, 0)}: even rings are a one-block-wide
 * mossy wall three blocks tall, odd rings are a one-block grass floor between them. The {@code k}
 * shift is computed <i>per chunk</i> in the original, so the centre is at {@code x = 0} for
 * {@code chunkX >= 0}, {@code x = -1} for {@code chunkX < 0, chunkZ >= 0} and {@code x = 1} for the
 * {@code (-X, -Z)} quadrant — a quirk the port keeps.
 *
 * <h2>Documented sequence</h2>
 * {@code (0,0), (-1,0), (-1,-2), (2,-2), (2,2), (-3,2), (-3,-4), (4,-4), (4,4), ...} — checked by
 * {@code G31SpiralPlanTest} against {@link #isMossy(int, int, int)} of the {@code k = 0} chunk:
 * every one of these coordinates is classified exactly like the original (even ring = mossy).
 */
public final class SpiralPlan {

    /** {@code setBlockState(.., 50, ..)}: the grass floor. */
    public static final int GROUND_Y = 50;
    /** The mossy cobblestone of an even ring is three blocks tall: y = 50, 51, 52. */
    public static final int MOSS_TOP_Y = 52;
    /** First free y above a mossy ring; {@code GROUND_Y + 1} above a grass ring. */
    public static final int MOSS_STAND_Y = MOSS_TOP_Y + 1;

    private SpiralPlan() {}

    /**
     * The original's per-chunk centre shift {@code k}.
     *
     * <pre>
     * if (chunkX &gt;= 0) k = 0; else if (chunkZ &gt;= 0) k = -1; else k = 1;
     * </pre>
     */
    public static int centreShift(int chunkX, int chunkZ) {
        if (chunkX >= 0) {
            return 0;
        }
        if (chunkZ >= 0) {
            return -1;
        }
        return 1;
    }

    /** {@code max(|x - k|, |z|)}: the square ring index of a column. */
    public static int ring(int x, int z, int shift) {
        return Math.max(Math.abs(x - shift), Math.abs(z));
    }

    /** {@code k1 % 2 == 0}: the column is a three-high mossy cobblestone wall. */
    public static boolean isMossy(int x, int z, int shift) {
        return (ring(x, z, shift) & 1) == 0;
    }

    /** The first free y of a column ({@code 53} on a mossy ring, {@code 51} on a grass ring). */
    public static int surfaceY(int x, int z, int shift) {
        return isMossy(x, z, shift) ? MOSS_STAND_Y : GROUND_Y + 1;
    }

    /**
     * The mossy (even-ring) columns of a square region, ring by ring and then clockwise from
     * {@code (-r, -r)} — the "spiral sequence" of the research document.
     */
    public static List<BlockPos> mossySequence(int rings, int shift) {
        List<BlockPos> columns = new ArrayList<>();
        for (int r = 0; r <= rings; r += 2) {
            for (int x = shift - r; x <= shift + r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (ring(x, z, shift) == r && isMossy(x, z, shift)) {
                        columns.add(new BlockPos(x, GROUND_Y, z));
                    }
                }
            }
        }
        return List.copyOf(columns);
    }

    /** The ring index of the documented sequence, for the report and the tests. */
    public static List<Integer> documentedRings() {
        int[][] documented = {{0, 0}, {-1, 0}, {-1, -2}, {2, -2}, {2, 2}, {-3, 2}, {-3, -4}, {4, -4}, {4, 4}};
        List<Integer> rings = new ArrayList<>(documented.length);
        for (int[] column : documented) {
            rings.add(ring(column[0], column[1], 0));
        }
        return List.copyOf(rings);
    }
}
