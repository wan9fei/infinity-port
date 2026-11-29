package net.jhjack.infinity.world.special.g33;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.function.Predicate;
import net.jhjack.infinity.worldgen.BlockMapper;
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
 * The ore-vein pass of 20w14inf's {@code G33} ({@code /warp busy}, id {@code 1028465021}): the
 * "Biome For Player With No Time For Nonsense" replaces every ore with the finished block (and the
 * redstone components), in the same cluster shapes vanilla ores use.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * {@code G33.BusyBiome} adds twelve configured {@code Feature.ORE} entries, all with the same
 * decorator {@link #ATTEMPTS_PER_KIND} × {@code COUNT_RANGE(20, 0, 0, 128)}:
 *
 * <table border="1">
 *   <caption>the twelve busy ores</caption>
 *   <tr><th>block</th><th>vein size</th></tr>
 *   <tr><td>{@code coal_block}</td><td>17</td></tr>
 *   <tr><td>{@code iron_block}</td><td>9</td></tr>
 *   <tr><td>{@code gold_block}</td><td>9</td></tr>
 *   <tr><td>{@code redstone_block}</td><td>8</td></tr>
 *   <tr><td>{@code diamond_block}</td><td>8</td></tr>
 *   <tr><td>{@code lapis_block}</td><td>7</td></tr>
 *   <tr><td>{@code piston}</td><td>17</td></tr>
 *   <tr><td>{@code sticky_piston}</td><td>9</td></tr>
 *   <tr><td>{@code dispenser}</td><td>9</td></tr>
 *   <tr><td>{@code dropper}</td><td>8</td></tr>
 *   <tr><td>{@code observer}</td><td>8</td></tr>
 *   <tr><td>{@code hopper}</td><td>7</td></tr>
 * </table>
 *
 * {@code CountRangeDecorator.place} draws {@code x = nextInt(16) + chunkMinX},
 * {@code z = nextInt(16) + chunkMinZ} and {@code y = nextInt(128 - 0) + 0}, i.e. <b>y &lt; 128</b>, and
 * 1.16's lazy decorator stream interleaves position and placement: draw position, place vein, draw the
 * next position. The vein itself is {@code OreFeature}:
 *
 * <pre>
 * float f  = random.nextFloat() * PI;         // random direction of the vein axis
 * float f1 = size / 8.0F;                     // half length
 * int   i  = ceil((size / 16.0F * 2 + 1) / 2); // padding
 * x0 = x + sin(f) * f1;  x1 = x - sin(f) * f1;
 * z0 = z + cos(f) * f1;  z1 = z - cos(f) * f1;
 * y0 = y + nextInt(3) - 2;  y1 = y + nextInt(3) - 2;
 * box = (x - ceil(f1) - i, y - 2 - i, z - ceil(f1) - i, 2*(ceil(f1)+i) square, 2*(2+i) high)
 * then: if the box' lowest y is at or below the OCEAN_FLOOR_WG height somewhere under it, generate
 * `size` ellipsoid nodes along the (x0,y0,z0)-(x1,y1,z1) axis (radius
 * `((sin(PI * t) + 1) * random.nextDouble() * size / 16 + 1) / 2`), drop the nodes that lie inside an
 * earlier node, and write every block centre inside a node whose current state is
 * {@code NATURAL_STONE} (stone / granite / diorite / andesite).
 * </pre>
 *
 * The port keeps that algorithm, including the guard, the node culling, the {@code 0.5} block-centre
 * offsets and the write order. Two 26.3 adaptations only:
 *
 * <ul>
 *   <li>the {@code OCEAN_FLOOR_WG} height is read from the chunk being decorated
 *       ({@code getOrCreateHeightmapUnprimed}) instead of from the generation region, because
 *       {@code WorldGenRegion#getHeight} is only guaranteed for the centre chunk and the vein box may
 *       reach into its neighbours; the coordinate is masked like {@code ChunkAccess#getHeight} does;
 *       </li>
 *   <li>the diagnostic guard is evaluated before any node is sampled, exactly like the original
 *       (the prologue's RNG draws happen first and are therefore part of the stream).</li>
 * </ul>
 *
 * <h2>Determinism</h2>
 * The per-chunk RNG is {@code setBaseChunkSeed} (chunk coordinates only) with the generator seed as an
 * optional salt - the same "derive the RNG from the chunk, never from mutable state" convention the
 * other G-series passes use. The pure parts ({@link Kind},
 * {@link Prologue}, {@link #nodes}, {@link #positions}) are unit tested without a level.
 */
public final class G33OreVeins {

    /** {@code COUNT_RANGE(20, 0, 0, 128)}: 20 attempts per vein type per chunk. */
    public static final int ATTEMPTS_PER_KIND = 20;

    /** The decorator's {@code y = nextInt(128)}: ores exist below y = 128 only. */
    public static final int MAX_Y_EXCLUSIVE = 128;

    /** The decorator's bottom offset. */
    public static final int MIN_Y = 0;

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers. */
    private static final long CHUNK_SEED_X = 341873128712L;
    private static final long CHUNK_SEED_Z = 132897987541L;

    /** {@code level.setBlock(pos, state, 2)} of {@code OreFeature}. */
    private static final int PLACE_FLAGS = 2;

    private G33OreVeins() {}

    // ---------------------------------------------------------------------------------------
    // The busy ore table
    // ---------------------------------------------------------------------------------------

    /**
     * The twelve ore entries of {@code G33.BusyBiome}, in the order the biome adds them.
     *
     * <p>The order is significant: the features share one decoration RNG per chunk, so reading the
     * table in a different order would move every vein. Block names are kept as <b>strings</b> (and
     * resolved lazily through {@code BlockMapper}) so that loading this enum - which the unit tests do -
     * does not touch the block registry.
     */
    public enum Kind {

        /** {@code Blocks.COAL_BLOCK}, size 17. */
        COAL("coal_block", 17),
        /** {@code Blocks.IRON_BLOCK}, size 9. */
        IRON("iron_block", 9),
        /** {@code Blocks.GOLD_BLOCK}, size 9. */
        GOLD("gold_block", 9),
        /** {@code Blocks.REDSTONE_BLOCK}, size 8. */
        REDSTONE("redstone_block", 8),
        /** {@code Blocks.DIAMOND_BLOCK}, size 8. */
        DIAMOND("diamond_block", 8),
        /** {@code Blocks.LAPIS_BLOCK}, size 7. */
        LAPIS("lapis_block", 7),
        /** {@code Blocks.PISTON}, size 17 - the "redstone components instead of ores" joke. */
        PISTON("piston", 17),
        /** {@code Blocks.STICKY_PISTON}, size 9. */
        STICKY_PISTON("sticky_piston", 9),
        /** {@code Blocks.DISPENSER}, size 9. */
        DISPENSER("dispenser", 9),
        /** {@code Blocks.DROPPER}, size 8. */
        DROPPER("dropper", 8),
        /** {@code Blocks.OBSERVER}, size 8. */
        OBSERVER("observer", 8),
        /** {@code Blocks.HOPPER}, size 7 - "the low-end machines choke" (20w14's own comment). */
        HOPPER("hopper", 7);

        private final String block;
        private final int size;
        private BlockState cached;

        Kind(String block, int size) {
            this.block = block;
            this.size = size;
        }

        /** The 1.16 block path of the vein, e.g. {@code coal_block}. */
        public String blockName() {
            return block;
        }

        /** {@code OreConfiguration(size)}. */
        public int size() {
            return size;
        }

        /** The block state written by this kind (resolved on first use). */
        public BlockState state() {
            BlockState state = cached;
            if (state == null) {
                state = BlockMapper.resolve(block);
                cached = state;
            }
            return state;
        }
    }

    /** {@code Kind.values().length * ATTEMPTS_PER_KIND} = 240 vein attempts per chunk. */
    public static int attemptsPerChunk() {
        return Kind.values().length * ATTEMPTS_PER_KIND;
    }

    /** {@code y = random.nextInt(128)}: the decorator's y draw. */
    public static int oreY(RandomSource random) {
        return MIN_Y + random.nextInt(MAX_Y_EXCLUSIVE - MIN_Y);
    }

    /** True when {@code y} is inside the decorator's band ({@code 0 <= y < 128}). */
    public static boolean isOreY(int y) {
        return y >= MIN_Y && y < MAX_Y_EXCLUSIVE;
    }

    /** The 1.16 {@code OreConfiguration.Predicates.NATURAL_STONE}. */
    public static boolean isNaturalStone(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.GRANITE)
                || state.is(Blocks.DIORITE) || state.is(Blocks.ANDESITE);
    }

    /** {@code setBaseChunkSeed}: the veins of a chunk depend on its coordinates (and the salt). */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return chunkX * CHUNK_SEED_X + chunkZ * CHUNK_SEED_Z;
    }

    // ---------------------------------------------------------------------------------------
    // The vein (pure)
    // ---------------------------------------------------------------------------------------

    /**
     * The box and axis of one vein, i.e. everything {@code OreFeature.place} computes <b>before</b> the
     * underground guard (and with the same RNG draws: one float, then two {@code nextInt(3)}).
     *
     * @param kind  the ore kind (its size drives the geometry)
     * @param minX  box minimum x
     * @param minY  box minimum y (also the guard's "lowest y")
     * @param minZ  box minimum z
     * @param spanXZ {@code 2 * (ceil(size / 8.0F) + padding)}, the box width in x and z
     * @param spanY {@code 2 * (2 + padding)}, the box height
     * @param startX axis start x ({@code x + sin(angle) * size / 8})
     * @param startY axis start y ({@code y + nextInt(3) - 2})
     * @param startZ axis start z ({@code z + cos(angle) * size / 8})
     * @param endX  axis end x
     * @param endY  axis end y
     * @param endZ  axis end z
     */
    public record Prologue(Kind kind, int minX, int minY, int minZ, int spanXZ, int spanY,
                           double startX, double startY, double startZ,
                           double endX, double endY, double endZ) {

        /** Highest box x (inclusive). */
        public int maxX() {
            return minX + spanXZ;
        }

        /** Highest box y (inclusive). */
        public int maxY() {
            return minY + spanY;
        }

        /** Highest box z (inclusive). */
        public int maxZ() {
            return minZ + spanXZ;
        }

        /** Number of blocks the box can hold, i.e. the size of the original's dedupe bitset. */
        public int boxVolume() {
            return spanXZ * spanXZ * spanY;
        }
    }

    /**
     * {@code OreFeature.place}'s prologue.
     *
     * @param random the decoration RNG (three draws: {@code nextFloat}, {@code nextInt(3)} twice)
     * @param kind   the vein kind
     * @param origin the decorator's position ({@code y} is already {@code < 128})
     */
    public static Prologue begin(RandomSource random, Kind kind, BlockPos origin) {
        int size = kind.size();
        float angle = random.nextFloat() * (float) Math.PI;
        float halfLength = size / 8.0F;
        int padding = Mth.ceil((size / 16.0F * 2.0F + 1.0F) / 2.0F);
        double startX = origin.getX() + Mth.sin(angle) * halfLength;
        double endX = origin.getX() - Mth.sin(angle) * halfLength;
        double startZ = origin.getZ() + Mth.cos(angle) * halfLength;
        double endZ = origin.getZ() - Mth.cos(angle) * halfLength;
        double startY = origin.getY() + random.nextInt(3) - 2;
        double endY = origin.getY() + random.nextInt(3) - 2;
        int minX = origin.getX() - Mth.ceil(halfLength) - padding;
        int minY = origin.getY() - 2 - padding;
        int minZ = origin.getZ() - Mth.ceil(halfLength) - padding;
        int spanXZ = 2 * (Mth.ceil(halfLength) + padding);
        int spanY = 2 * (2 + padding);
        return new Prologue(kind, minX, minY, minZ, spanXZ, spanY,
                startX, startY, startZ, endX, endY, endZ);
    }

    /**
     * The original's underground guard: {@code if (minY <= level.getHeight(OCEAN_FLOOR_WG, x, z))}
     * anywhere under the box, the vein may generate; otherwise it is above the surface and is skipped.
     *
     * <p>Reads the chunk's {@code OCEAN_FLOOR_WG} heightmap with masked coordinates, so a box that
     * reaches into a neighbouring chunk still works. {@code ChunkAccess#getHeight} primes the heightmap
     * from the chunk's actual block states on first use, which matters since 26.3's
     * {@code NoiseBasedChunkGenerator} only primes the {@code _WG} heightmaps it needs itself — reading
     * the unprimed map directly would report the world bottom and silently disable every vein.
     */
    public static boolean isUnderground(ChunkAccess chunk, Prologue prologue) {
        for (int x = prologue.minX(); x <= prologue.maxX(); x++) {
            for (int z = prologue.minZ(); z <= prologue.maxZ(); z++) {
                if (prologue.minY() <= chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The {@code size} ellipsoid nodes of the vein, with the original's culling of nodes that lie
     * inside an earlier one.
     *
     * @return {@code size * 4} doubles: {@code x, y, z, radius} per node, radius {@code -1} for a culled
     *         node
     */
    public static double[] nodes(RandomSource random, Prologue prologue) {
        int size = prologue.kind().size();
        double[] nodes = new double[size * 4];
        for (int index = 0; index < size; index++) {
            float progress = (float) index / size;
            double x = Mth.lerp(progress, prologue.startX(), prologue.endX());
            double y = Mth.lerp(progress, prologue.startY(), prologue.endY());
            double z = Mth.lerp(progress, prologue.startZ(), prologue.endZ());
            double spread = random.nextDouble() * size / 16.0;
            double radius = ((Mth.sin((float) Math.PI * progress) + 1.0F) * spread + 1.0) / 2.0;
            nodes[index * 4] = x;
            nodes[index * 4 + 1] = y;
            nodes[index * 4 + 2] = z;
            nodes[index * 4 + 3] = radius;
        }
        cullContainedNodes(nodes, size);
        return nodes;
    }

    /**
     * {@code OreFeature.doPlace}'s second loop: a node whose radius does not reach the centre of an
     * earlier node is dropped (the bigger of the two survives).
     */
    private static void cullContainedNodes(double[] nodes, int size) {
        for (int outer = 0; outer < size - 1; outer++) {
            if (nodes[outer * 4 + 3] <= 0.0) {
                continue;
            }
            for (int inner = outer + 1; inner < size; inner++) {
                if (nodes[inner * 4 + 3] <= 0.0) {
                    continue;
                }
                double dx = nodes[outer * 4] - nodes[inner * 4];
                double dy = nodes[outer * 4 + 1] - nodes[inner * 4 + 1];
                double dz = nodes[outer * 4 + 2] - nodes[inner * 4 + 2];
                double dr = nodes[outer * 4 + 3] - nodes[inner * 4 + 3];
                if (dr * dr > dx * dx + dy * dy + dz * dz) {
                    if (dr > 0.0) {
                        nodes[inner * 4 + 3] = -1.0;
                    } else {
                        nodes[outer * 4 + 3] = -1.0;
                    }
                }
            }
        }
    }

    /**
     * Every distinct block position inside one of the surviving ellipsoids, in the original's iteration
     * order (x fastest, then y, then z) and deduplicated with the same bitset.
     */
    public static List<BlockPos> positions(Prologue prologue, double[] nodes) {
        int size = prologue.kind().size();
        BitSet visited = new BitSet(prologue.boxVolume());
        List<BlockPos> positions = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            double radius = nodes[index * 4 + 3];
            if (radius < 0.0) {
                continue;
            }
            double nodeX = nodes[index * 4];
            double nodeY = nodes[index * 4 + 1];
            double nodeZ = nodes[index * 4 + 2];
            int minX = Math.max(Mth.floor(nodeX - radius), prologue.minX());
            int minY = Math.max(Mth.floor(nodeY - radius), prologue.minY());
            int minZ = Math.max(Mth.floor(nodeZ - radius), prologue.minZ());
            int maxX = Math.max(Mth.floor(nodeX + radius), minX);
            int maxY = Math.max(Mth.floor(nodeY + radius), minY);
            int maxZ = Math.max(Mth.floor(nodeZ + radius), minZ);
            for (int x = minX; x <= maxX; x++) {
                double dx = (x + 0.5 - nodeX) / radius;
                if (dx * dx >= 1.0) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    double dy = (y + 0.5 - nodeY) / radius;
                    if (dx * dx + dy * dy >= 1.0) {
                        continue;
                    }
                    for (int z = minZ; z <= maxZ; z++) {
                        double dz = (z + 0.5 - nodeZ) / radius;
                        if (dx * dx + dy * dy + dz * dz >= 1.0) {
                            continue;
                        }
                        int cell = (x - prologue.minX())
                                + (y - prologue.minY()) * prologue.spanXZ()
                                + (z - prologue.minZ()) * prologue.spanXZ() * prologue.spanY();
                        if (visited.get(cell)) {
                            continue;
                        }
                        visited.set(cell);
                        positions.add(new BlockPos(x, y, z));
                    }
                }
            }
        }
        return positions;
    }

    // ---------------------------------------------------------------------------------------
    // Placement
    // ---------------------------------------------------------------------------------------

    /**
     * One vein attempt: the decorator's position draw, then {@code OreFeature.place}.
     *
     * @return the number of blocks replaced
     */
    public static int attempt(WorldGenLevel level, ChunkAccess chunk, RandomSource random, Kind kind) {
        ChunkPos chunkPos = chunk.getPos();
        int x = chunkPos.getMinBlockX() + random.nextInt(16);
        int z = chunkPos.getMinBlockZ() + random.nextInt(16);
        int y = oreY(random);
        return placeVein(level, chunk, random, new BlockPos(x, y, z), kind);
    }

    /**
     * {@code OreFeature.place}: prologue, underground guard, node sampling, writes.
     *
     * @return the number of blocks replaced
     */
    public static int placeVein(WorldGenLevel level, ChunkAccess chunk, RandomSource random,
                                BlockPos origin, Kind kind) {
        Prologue prologue = begin(random, kind, origin);
        if (!isUnderground(chunk, prologue)) {
            return 0;
        }
        double[] nodes = nodes(random, prologue);
        return write(level, prologue, nodes, kind.state(), G33OreVeins::isNaturalStone);
    }

    /**
     * Writes one vein's nodes into the level, replacing only blocks the target predicate accepts.
     *
     * @return the number of blocks replaced
     */
    public static int write(WorldGenLevel level, Prologue prologue, double[] nodes, BlockState state,
                            Predicate<BlockState> target) {
        int placed = 0;
        for (BlockPos pos : positions(prologue, nodes)) {
            if (!target.test(level.getBlockState(pos))) {
                continue;
            }
            level.setBlock(pos, state, PLACE_FLAGS);
            placed++;
        }
        return placed;
    }

    /**
     * All twelve kinds, twenty attempts each, for one chunk.
     *
     * <p>{@code salt} should be the dimension's generator seed (or 0 for the original's
     * "chunk coordinates only" behaviour).
     *
     * @return the number of blocks replaced in this chunk
     */
    public static int placeChunk(WorldGenLevel level, ChunkAccess chunk, long salt) {
        ChunkPos chunkPos = chunk.getPos();
        long base = chunkSeed(chunkPos.x(), chunkPos.z());
        RandomSource random = RandomSource.create(salt == 0L ? base : base ^ salt);
        int placed = 0;
        for (Kind kind : Kind.values()) {
            for (int attempt = 0; attempt < ATTEMPTS_PER_KIND; attempt++) {
                placed += attempt(level, chunk, random, kind);
            }
        }
        return placed;
    }
}
