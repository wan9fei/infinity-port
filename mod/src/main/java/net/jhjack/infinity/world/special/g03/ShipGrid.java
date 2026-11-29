package net.jhjack.infinity.world.special.g03;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

/**
 * The pure layout maths of 20w14inf's {@code G03} ({@code /warp fleet}): a lattice of end ships.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * G03.ShipFeature.isFeatureChunk(.., int i, int j, ..) { return (i &amp; 1) == 0 &amp;&amp; (j &amp; 1) == 0; }
 * G03.ShipStart.generatePieces(.., int i, int j, ..) {
 *     pieces.add(new ShipPiece(.., new BlockPos(i * 16 + 9,  50, j * 16 + 9)));
 *     pieces.add(new ShipPiece(.., new BlockPos(i * 16 + 9, 100, j * 16 + 9)));
 *     pieces.add(new ShipPiece(.., new BlockPos(i * 16 + 9, 150, j * 16 + 9)));
 * }
 * </pre>
 *
 * <p>So a ship starts in <b>every chunk with even chunk coordinates</b> (both axes), i.e. one
 * structure chunk per 2×2 chunk region, and that one start places <b>three</b> {@code
 * minecraft:end_city/ship} templates at the <i>same</i> x/z but at y = 50, 100 and 150. The
 * resulting lattice is 32 blocks apart on both axes ({@code 2 * 16}); the anchor sits 9 blocks into
 * the structure chunk ({@code x = 32a + 9}, {@code z = 32b + 9}).
 *
 * <p>Everything in this class is MC-type-only in signature but free of registries, worlds and RNG,
 * which is what {@code G03FleetLayoutTest} pins down.
 */
public final class ShipGrid {

    /** {@code minecraft:end_city/ship} — the vanilla 26.3 template (13 × 24 × 29). */
    public static final Identifier TEMPLATE = Identifier.withDefaultNamespace("end_city/ship");

    /** The three ship layers of {@code G03.ShipStart#generatePieces}. */
    public static final int[] LAYERS = {50, 100, 150};

    /** {@code i * 16 + 9}: 9 blocks into the structure chunk. */
    public static final int ANCHOR_OFFSET = 9;

    /** Chunk size, kept explicit because the anchor formula is a 1.16 constant. */
    public static final int CHUNK_SIZE = 16;

    /** The template size of {@code minecraft:end_city/ship} in 26.3, for the overlap maths. */
    public static final int TEMPLATE_SIZE_X = 13;
    public static final int TEMPLATE_SIZE_Z = 29;

    /**
     * 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers, reused for the per-chunk RNG that
     * picks the fleet-orders slot/page (the original got its randomness from the level seed).
     */
    private static final long CHUNK_SEED_X = 341873128712L;
    private static final long CHUNK_SEED_Z = 132897987541L;

    /** The two chest data markers of {@code ship.nbt}, as template-local positions. */
    private static final List<BlockPos> CHEST_OFFSETS =
            List.of(new BlockPos(5, 4, 7), new BlockPos(7, 4, 7));

    private ShipGrid() {}

    /** {@code G03.ShipFeature#isFeatureChunk}: both chunk coordinates even. */
    public static boolean isStructureChunk(int chunkX, int chunkZ) {
        return (chunkX & 1) == 0 && (chunkZ & 1) == 0;
    }

    /** {@code i * 16 + 9}. */
    public static int anchorX(int chunkX) {
        return chunkX * CHUNK_SIZE + ANCHOR_OFFSET;
    }

    /** {@code j * 16 + 9}. */
    public static int anchorZ(int chunkZ) {
        return chunkZ * CHUNK_SIZE + ANCHOR_OFFSET;
    }

    /**
     * The three ship anchors of one structure chunk, in the order the original adds the pieces
     * (y = 50, 100, 150).
     *
     * @return an empty list for a chunk that is not a structure chunk
     */
    public static List<BlockPos> shipsIn(int chunkX, int chunkZ) {
        if (!isStructureChunk(chunkX, chunkZ)) {
            return List.of();
        }
        int x = anchorX(chunkX);
        int z = anchorZ(chunkZ);
        List<BlockPos> ships = new ArrayList<>(LAYERS.length);
        for (int y : LAYERS) {
            ships.add(new BlockPos(x, y, z));
        }
        return List.copyOf(ships);
    }

    /**
     * Every ship anchor whose template bounding box overlaps the given chunk.
     *
     * <p>{@code G03.ShipStart} places whole ships from the structure chunk, but 26.3's {@code
     * WorldGenRegion} only lets a chunk write into itself (radius 1 around the <i>centre</i> chunk,
     * and a ship is up to 29 blocks long). The port therefore places each ship <b>slice by slice</b>:
     * every chunk asks which ships reach into it and writes the part that falls inside it. The union
     * over all chunks is the same lattice the original produced, and it is independent of the order
     * chunks are generated in.
     *
     * @param sizeX the template's x extent (ships are never rotated in G03)
     * @param sizeZ the template's z extent
     */
    public static List<BlockPos> overlappingShips(int chunkX, int chunkZ, int sizeX, int sizeZ) {
        int minX = chunkX * CHUNK_SIZE;
        int maxX = minX + CHUNK_SIZE - 1;
        int minZ = chunkZ * CHUNK_SIZE;
        int maxZ = minZ + CHUNK_SIZE - 1;

        // anchor <= chunk max  ->  i <= (max - 9) / 16
        int maxI = Math.floorDiv(maxX - ANCHOR_OFFSET, CHUNK_SIZE);
        // anchor + size - 1 >= chunk min  ->  i >= (min - size + 1 - 9) / 16
        int minI = ceilDiv(minX - sizeX + 1 - ANCHOR_OFFSET, CHUNK_SIZE);
        int maxJ = Math.floorDiv(maxZ - ANCHOR_OFFSET, CHUNK_SIZE);
        int minJ = ceilDiv(minZ - sizeZ + 1 - ANCHOR_OFFSET, CHUNK_SIZE);

        List<BlockPos> ships = new ArrayList<>(12);
        for (int i = minI; i <= maxI; i++) {
            if (!isStructureChunk(i, 0)) {
                continue;
            }
            for (int j = minJ; j <= maxJ; j++) {
                if (!isStructureChunk(0, j)) {
                    continue;
                }
                ships.addAll(shipsIn(i, j));
            }
        }
        return List.copyOf(ships);
    }

    /** The two {@code Chest} data-marker offsets inside {@code ship.nbt}. */
    public static List<BlockPos> chestOffsets() {
        return CHEST_OFFSETS;
    }

    /** The deterministic per-chunk RNG seed of the fleet-orders book (1.16 {@code setBaseChunkSeed}). */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return (long) chunkX * CHUNK_SEED_X + (long) chunkZ * CHUNK_SEED_Z;
    }

    /** {@code x = 32a + 9} — for logs and tests. */
    public static String describeAnchor(int chunkX, int chunkZ) {
        return "(" + anchorX(chunkX) + ", " + anchorZ(chunkZ) + ")";
    }

    private static int ceilDiv(int value, int divisor) {
        return -Math.floorDiv(-value, divisor);
    }
}
