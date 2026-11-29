package net.jhjack.infinity.world.special;

import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.jhjack.infinity.worldgen.shape.ShapeMetric;
import net.jhjack.infinity.worldgen.shape.ShapeRadii;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The per-chunk hole pass of 20w14inf's {@code G40} ({@code /warp holes}, id
 * {@link SpecialDimensionIds#G40_HOLES}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G40.Generator extends OverworldLevelSource {
 *     static final SimpleStateProvider STATE_PROVIDER = new SimpleStateProvider(Blocks.AIR...);
 *     void applyBiomeDecoration(WorldGenRegion region) {
 *         super.applyBiomeDecoration(region);                 // normal overworld decoration
 *         WorldgenRandom random = new WorldgenRandom();
 *         random.setBaseChunkSeed(region.getCenterX(), region.getCenterZ());
 *         int k = random.nextInt(4);                          // 0..3 holes
 *         for (int l = 0; l &lt; k; l++) {
 *             int x = 16 * centerX + random.nextInt(16);
 *             int z = 16 * centerZ + random.nextInt(16);
 *             int h = region.getHeight(MOTION_BLOCKING_NO_LEAVES, x, z);
 *             int y = Mth.ceil(h * (1.0 + random.nextGaussian() / 2.0));
 *             Metric metric = Util.randomObject(random, Metric.values());   // nextInt(3)
 *             float f  = 2.0F + random.nextFloat() * 5.0F;
 *             float f1 = Math.min(f + random.nextFloat() * 10.0F, 15.0F);
 *             Feature.SHAPE.place(region, this, random, new BlockPos(x, y, z),
 *                                 new ShapeConfiguration(STATE_PROVIDER, metric, f, f1));
 *         }
 *     }
 * }
 * </pre>
 *
 * <p>So a hole is <b>an air shape</b>: the same sphere/octahedron/cube geometry G06 places in colour,
 * placed with air as its material. Because the material writes air over anything that is not already
 * air, holes can cut through water, leaves and terrain (the wiki calls out "holes can form in water").
 *
 * <h2>26.3 mapping</h2>
 * The generator of a 20w14 {@code SURFACE} dimension already overrides
 * {@code ChunkGenerator#applyBiomeDecoration} (it has to, to attach M4b's random features and M4c's
 * structures), so G40 needs no generator of its own: {@code InfinityChunkGenerator} calls
 * {@link #carve(WorldGenLevel, ChunkAccess, long)} after its normal decoration. That is exactly the
 * original's {@code super.applyBiomeDecoration(...); ...holes...} order.
 *
 * <h2>Determinism and the {@code seed} parameter</h2>
 * 1.16's {@code setBaseChunkSeed} uses only the chunk coordinates, so every G40 world has the same
 * holes. Passing {@code seed == 0} keeps that behaviour exactly; a non-zero {@code seed} is XORed in
 * so a server that wants per-world variety can pass its generator seed instead.
 */
public final class HolesPass {

    /** {@code nextInt(4)}: 0..3 holes per chunk. */
    public static final int MAX_HOLES = 3;

    /** {@code f = 2.0F + nextFloat() * 5.0F}. */
    public static final float RADIUS_BASE = 2.0F;
    /** {@code nextFloat() * 5.0F} of the minimum roll. */
    public static final float RADIUS_MIN_SPAN = 5.0F;
    /** {@code nextFloat() * 10.0F} of the maximum roll. */
    public static final float RADIUS_MAX_SPAN = 10.0F;
    /** {@code Math.min(..., 15.0F)}. */
    public static final float RADIUS_CAP = 15.0F;

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers. */
    private static final long CHUNK_SEED_X = 341873128712L;
    private static final long CHUNK_SEED_Z = 132897987541L;

    private HolesPass() {}

    // ---------------------------------------------------------------------------------------
    // Pure formulas (unit tested without a level)
    // ---------------------------------------------------------------------------------------

    /** {@code setBaseChunkSeed}: the RNG of a G40 chunk depends on its coordinates only. */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return chunkX * CHUNK_SEED_X + chunkZ * CHUNK_SEED_Z;
    }

    /** {@code nextInt(4)}: how many holes this chunk gets (0..3). */
    public static int holeCount(RandomSource random) {
        return random.nextInt(MAX_HOLES + 1);
    }

    /**
     * {@code y = ceil(height * (1 + gaussian / 2))}.
     *
     * <p>A negative gaussian puts the hole above the surface, a positive one below it (the original
     * comment-free formula means "around the surface, sometimes in the sky, sometimes underground").
     */
    public static int holeY(int surfaceHeight, double gaussian) {
        return (int) Math.ceil(surfaceHeight * (1.0 + gaussian / 2.0));
    }

    /** The radius lottery of a hole, from the two raw rolls ({@code f}, then {@code f1}). */
    public static ShapeRadii holeRadii(float minRoll, float maxRoll) {
        float radiusMin = RADIUS_BASE + minRoll * RADIUS_MIN_SPAN;
        float radiusMax = Math.min(radiusMin + maxRoll * RADIUS_MAX_SPAN, RADIUS_CAP);
        return new ShapeRadii(radiusMin, radiusMax);
    }

    /** Same lottery, drawing the two floats in the original order. */
    public static ShapeRadii holeRadii(RandomSource random) {
        return holeRadii(random.nextFloat(), random.nextFloat());
    }

    /** {@code Util.randomObject(random, Metric.values())}. */
    public static ShapeMetric randomMetric(RandomSource random) {
        return ShapeMetric.values()[random.nextInt(ShapeMetric.values().length)];
    }

    // ---------------------------------------------------------------------------------------
    // Carving
    // ---------------------------------------------------------------------------------------

    /**
     * Carves the chunk's holes.
     *
     * <p>Must be called <b>after</b> the generator's normal decoration, matching the original's
     * {@code super.applyBiomeDecoration(...)} followed by the hole loop.
     *
     * @param level the {@code WorldGenRegion} of the decoration pass
     * @param chunk the chunk being decorated (its position seeds the RNG)
     * @param seed  {@code 0} for the original "chunk coordinates only" behaviour, or a world-specific
     *              salt
     * @return the number of blocks that were turned into air
     */
    public static int carve(WorldGenLevel level, ChunkAccess chunk, long seed) {
        ChunkPos chunkPos = chunk.getPos();
        long base = chunkSeed(chunkPos.x(), chunkPos.z());
        RandomSource random = RandomSource.create(seed == 0L ? base : base ^ seed);

        int holes = holeCount(random);
        if (holes == 0) {
            return 0;
        }

        ShapeMaterial air = new ShapeMaterial.Constant(Blocks.AIR.defaultBlockState());
        int carved = 0;
        for (int hole = 0; hole < holes; hole++) {
            int x = chunkPos.getMinBlockX() + random.nextInt(16);
            int z = chunkPos.getMinBlockZ() + random.nextInt(16);
            int height = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            int y = holeY(height, random.nextGaussian());
            ShapeMetric metric = randomMetric(random);
            ShapeRadii radii = holeRadii(random);
            carved += carveShape(level, random, new BlockPos(x, y, z), air, metric, radii);
        }
        return carved;
    }

    /**
     * The body of {@code ShapeFeature.place} specialised for air, with a change counter.
     *
     * <p>The geometry ({@link ShapeMetric#distance}), the radius lottery ({@link ShapeRadii#lerp}) and
     * the "skip blocks that are already air" rule are the same as
     * {@code ShapeFeature.place(...)}; the loop is repeated here only because {@code place} returns
     * {@code void} and this pass has to report how much it carved. The material still goes through
     * {@link ShapeMaterial} so an air provider is what decides the block state, exactly like G40's
     * {@code STATE_PROVIDER}.
     */
    private static int carveShape(WorldGenLevel level, RandomSource random, BlockPos origin,
                                  ShapeMaterial material, ShapeMetric metric, ShapeRadii radii) {
        float radius = radii.lerp(random.nextFloat());
        int extent = Mth.ceil(radius);
        int minY = level.getMinY();
        int maxY = minY + level.getHeight();
        int carved = 0;

        // Same iteration order as ShapeFeature (x fastest, then y, then z); not observable here because
        // the air material consumes no RNG, but kept consistent on purpose.
        for (int dz = -extent; dz <= extent; dz++) {
            for (int dy = -extent; dy <= extent; dy++) {
                for (int dx = -extent; dx <= extent; dx++) {
                    if (metric.distance(dx, dy, dz) >= radius) {
                        continue;
                    }
                    int y = origin.getY() + dy;
                    // Never punch through the bottom bedrock layer (a hole under the world would drop
                    // the player into the void); the original had no such guard, see the report.
                    if (y <= minY || y >= maxY) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(origin.getX() + dx, y, origin.getZ() + dz);
                    BlockState state = material.stateAt(random, pos);
                    if (!state.isAir() || level.getBlockState(pos).isAir()) {
                        continue;
                    }
                    level.setBlock(pos, state, 3);
                    carved++;
                }
            }
        }
        return carved;
    }
}
