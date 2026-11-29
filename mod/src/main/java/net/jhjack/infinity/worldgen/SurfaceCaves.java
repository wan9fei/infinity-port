package net.jhjack.infinity.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * Caves of a {@code SURFACE} (overworld-style) 20w14 dimension.
 *
 * <h2>Why caves at all</h2>
 * The Chinese wiki claims the overworld style "does not generate caves". The 20w14 sources say the
 * opposite: {@code ChunkGeneratorType.SURFACE} is a plain {@code OverworldLevelSource}, its
 * {@code applyCarvers} is inherited, and {@code GeneratedBiome} adds 0鈥? <b>random carvers</b>
 * ({@code randomObjectStream(random, 4, Registry.CARVER)}) 鈥?so random dimensions carve tunnels and
 * canyons exactly like the overworld does, and vanilla-biome dimensions carve with the vanilla
 * cave/canyon carvers. 1.16 has no 1.18+ noise caves, so "caves" there means carver caves only.
 *
 * <p>Decision (ADR-014): this port generates <b>both</b> kinds, always on, no config:
 *
 * <ul>
 *   <li><b>noise caves</b> 鈥?1.18-style cheese caverns, spaghetti tunnels and narrow noodles, so a
 *       modern 26.3 player sees the cave variety they expect;</li>
 *   <li><b>carver-style tunnels</b> 鈥?a deterministic per-chunk winding tunnel/room pass, the visual
 *       equivalent of {@code CaveWorldCarver}/{@code CanyonWorldCarver} without reimplementing the
 *       1.16 carver state machine.</li>
 * </ul>
 *
 * <h2>Determinism</h2>
 * Noise caves are a pure function of {@code (x, y, z)} and the dimension's noise seed. Carver
 * tunnels are seeded by {@code (seed, chunkX, chunkZ)} and stay inside their own chunk (no
 * cross-chunk tunnels), which keeps chunk generation order independent.
 */
public final class SurfaceCaves {

    /** Cheese caverns: large rooms, low frequency. */
    private static final double CHEESE_FREQ_XZ = 0.012;
    private static final double CHEESE_FREQ_Y = 0.020;
    private static final double CHEESE_THRESHOLD = 0.66;

    /** Spaghetti: thin winding tunnels. */
    private static final double SPAGHETTI_FREQ_XZ = 0.025;
    private static final double SPAGHETTI_FREQ_Y = 0.035;
    private static final double SPAGHETTI_THRESHOLD = 0.035;

    /** Noodles: rarer, even thinner tunnels. */
    private static final double NOODLE_FREQ_XZ = 0.050;
    private static final double NOODLE_FREQ_Y = 0.060;
    private static final double NOODLE_THRESHOLD = 0.012;

    /** Never carve the top few blocks of a column: keeps the surface walkable. */
    private static final int SURFACE_MARGIN = 4;

    private SurfaceCaves() {}

    // ---------------------------------------------------------------------------------------
    // Noise caves
    // ---------------------------------------------------------------------------------------

    /**
     * True when the noise caves want air at this position.
     *
     * @param noise    the dimension's noise (same instance the terrain uses)
     * @param surfaceY the terrain height of this column
     * @param minY     the dimension's bottom
     */
    public static boolean isNoiseCave(InfinityNoise noise, int x, int y, int z, int surfaceY, int minY) {
        if (y <= minY + 1 || y > surfaceY - SURFACE_MARGIN) {
            return false;
        }
        if (noise.noise3(x * CHEESE_FREQ_XZ, y * CHEESE_FREQ_Y, z * CHEESE_FREQ_XZ) > CHEESE_THRESHOLD) {
            return true;
        }
        if (Math.abs(noise.noise3(x * SPAGHETTI_FREQ_XZ, y * SPAGHETTI_FREQ_Y, z * SPAGHETTI_FREQ_XZ))
                < SPAGHETTI_THRESHOLD) {
            return true;
        }
        return Math.abs(noise.noise3(
                x * NOODLE_FREQ_XZ + 31.7, y * NOODLE_FREQ_Y, z * NOODLE_FREQ_XZ - 11.3)) < NOODLE_THRESHOLD;
    }

    // ---------------------------------------------------------------------------------------
    // Carver-style tunnels
    // ---------------------------------------------------------------------------------------

    /** Height of a column; supplied by the generator so the tunnel follows the terrain. */
    public interface SurfaceHeight {
        int at(int x, int z);
    }

    /**
     * Carves 0鈥? winding tunnels into {@code chunk}.
     *
     * <p>Each tunnel starts a few blocks under the surface, walks in a jittered direction and removes
     * a sphere of blocks per step. Tunnels are clamped to the chunk so two chunks never disagree
     * about the same block.
     *
     * @return the number of blocks removed (0 when the chunk rolled no tunnel)
     */
    public static int carveTunnels(ChunkAccess chunk, long seed, int chunkX, int chunkZ,
                                   int minY, int maxY, SurfaceHeight heights) {
        RandomSource random = RandomSource.create(mix(seed, chunkX, chunkZ));
        int count = random.nextInt(3);                 // 0..2, like a sparse carver pass
        if (count == 0) {
            return 0;
        }
        int x0 = chunkX << 4;
        int z0 = chunkZ << 4;
        int carved = 0;
        for (int i = 0; i < count; i++) {
            carved += carveOne(chunk, random, x0, z0, minY, maxY, heights);
        }
        return carved;
    }

    private static int carveOne(ChunkAccess chunk, RandomSource random, int x0, int z0,
                                int minY, int maxY, SurfaceHeight heights) {
        double x = x0 + 3 + random.nextInt(10);
        double z = z0 + 3 + random.nextInt(10);
        int surface = heights.at((int) Math.floor(x), (int) Math.floor(z));
        double y = surface - 6 - random.nextInt(18);
        if (y < minY + 6 || y > maxY - 4) {
            return 0;
        }
        double yaw = random.nextDouble() * Math.PI * 2.0;
        double pitch = (random.nextDouble() - 0.5) * 0.35;
        int length = 14 + random.nextInt(22);
        double radius = 1.4 + random.nextDouble() * 1.4;

        int carved = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int step = 0; step < length; step++) {
            if (x < x0 || x >= x0 + 16 || z < z0 || z >= z0 + 16) {
                break;                                  // keep the tunnel inside its chunk
            }
            carved += carveSphere(chunk, pos, (int) Math.floor(x), (int) Math.floor(y),
                    (int) Math.floor(z), radius + random.nextDouble() * 0.5, minY, maxY);
            x += Math.cos(yaw) * Math.cos(pitch);
            z += Math.sin(yaw) * Math.cos(pitch);
            y += Math.sin(pitch);
            yaw += random.nextGaussian() * 0.11;
            pitch += random.nextGaussian() * 0.05;
            pitch = Math.max(-0.6, Math.min(0.3, pitch));
            if (y < minY + 3 || y > maxY - 2) {
                break;
            }
            if (random.nextFloat() < 0.04F) {
                // occasional side room
                carved += carveSphere(chunk, pos, (int) Math.floor(x), (int) Math.floor(y),
                        (int) Math.floor(z), 2.2 + random.nextDouble() * 1.4, minY, maxY);
            }
        }
        return carved;
    }

    private static int carveSphere(ChunkAccess chunk, BlockPos.MutableBlockPos pos,
                                   int cx, int cy, int cz, double radius, int minY, int maxY) {
        int r = (int) Math.ceil(radius);
        int carved = 0;
        double r2 = radius * radius;
        int chunkX = chunk.getPos().x();
        int chunkZ = chunk.getPos().z();
        for (int dy = -r; dy <= r; dy++) {
            int y = cy + dy;
            if (y < minY + 1 || y >= maxY) {
                continue;
            }
            for (int dz = -r; dz <= r; dz++) {
                int z = cz + dz;
                if ((z >> 4) != chunkZ) {
                    continue;
                }
                for (int dx = -r; dx <= r; dx++) {
                    if (dx * dx + dy * dy + dz * dz > r2) {
                        continue;
                    }
                    int x = cx + dx;
                    if ((x >> 4) != chunkX) {
                        continue;
                    }
                    pos.set(x, y, z);
                    BlockState state = chunk.getBlockState(pos);
                    if (state.isAir() || state.is(Blocks.BEDROCK)) {
                        continue;
                    }
                    chunk.setBlockState(pos, Blocks.AIR.defaultBlockState(), 0);
                    carved++;
                }
            }
        }
        return carved;
    }

    /** Stable per-chunk seed; avoids relying on the chunk's mutable RNG state. */
    private static long mix(long seed, int chunkX, int chunkZ) {
        long h = seed;
        h ^= (long) chunkX * 0x9E3779B97F4A7C15L;
        h ^= (long) chunkZ * 0xC2B2AE3D27D4EB4FL;
        h ^= 0x5CA7E5L;
        return h;
    }
}
