package net.jhjack.infinity.world.special.g23;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G23} ({@code /warp skygrid}): a SethBling SkyGrid of one
 * random block every four blocks, in a 256-block-tall void world.
 *
 * <p>See {@link G23SkyGridPlan} for the transcribed original. This class adds the 26.3 plumbing:
 *
 * <ul>
 *   <li><b>Block pool</b>: {@code Registry.BLOCK.getRandom(random)} of 1.16 is "a uniform entry of the
 *       whole block registry". 26.3's {@code Registry#getRandom} answers a {@code Holder.Reference},
 *       which cannot be drawn for the int-id holes of a frozen registry, so the port snapshots
 *       {@code BuiltInRegistries.BLOCK.stream()} once per generator and indexes it. Same semantics:
 *       every registered block, air and creative-only blocks included.</li>
 *   <li><b>Block state</b>: {@code Util.randomObject(random, getPossibleStates())} is
 *       {@code Util.getRandom(List, RandomSource)} in 26.3. A state that cannot be written (a block
 *       whose default state is unusable in a bare chunk) degrades to stone instead of aborting the
 *       chunk.</li>
 *   <li><b>RNG</b>: 1.16 seeded a {@code WorldgenRandom} with the chunk position. 26.3 has no
 *       {@code setBaseChunkSeed}, so {@link #chunkSeed(int, int)} uses the same 1.16 multipliers G06
 *       already uses plus a G23-specific salt. The grid of a chunk is therefore a pure function of
 *       that chunk's coordinates.</li>
 * </ul>
 *
 * <p>No {@code super.applyBiomeDecoration}: the original decoration is empty, and the dimension keeps
 * the normal biome distribution (ocean, …) only for biome colours and mob rules — running the biome's
 * vanilla features would grow trees in the grid.
 */
public final class G23SkyGridGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g23_skygrid");

    /** Only the biome source is needed to rebuild the generator; the pool is the block registry. */
    public static final MapCodec<G23SkyGridGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G23SkyGridGenerator::new));

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = G23SkyGridPlan.SPAWN_HEIGHT;

    /** Original {@code NoneGeneratorSettings} sea level: there is no sea. */
    public static final int SEA_LEVEL = 0;

    /** Guards the {@code CHUNK_GENERATOR} registration (bootstrap may run twice). */
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /** Bounded INFO diagnostics for the first grids of a session. */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    /** Every block of the 26.3 registry, in registry order (the 1.16 {@code Registry.BLOCK} pool). */
    private final List<Block> pool;

    /**
     * @param biomeSource the dimension's biome source (the original keeps the normal biome
     *                    distribution of the id); the grid itself ignores biomes
     */
    public G23SkyGridGenerator(BiomeSource biomeSource) {
        super(biomeSource);
        this.pool = snapshotPool();
    }

    /** The block registry as an indexable list; see the class comment. */
    private static List<Block> snapshotPool() {
        return BuiltInRegistries.BLOCK.stream().toList();
    }

    /** Registers the codec, so {@code ChunkGenerator.CODEC} can resolve the level stem. */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})", ID,
                    G23SkyGridPlan.describe());
        } catch (Throwable t) {
            REGISTERED.set(false);
            InfinityMod.LOGGER.warn("[worldgen] could not register {}: {}", ID, t.toString());
        }
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * {@code fillFromNoise} of the original: {@code 4 × 64 × 4 = 1024} grid cells per chunk, each one
     * a random block in a random state.
     *
     * <p>Only the first and the last layer touch the heightmaps; the grid is not a surface and the
     * original reports a constant {@code getBaseHeight} (see {@link #getBaseHeight}).
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        int chunkX = chunk.getPos().x();
        int chunkZ = chunk.getPos().z();
        RandomSource random = RandomSource.create(chunkSeed(chunkX, chunkZ));
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX();
        int z0 = chunk.getPos().getMinBlockZ();
        int placed = 0;

        for (int offsetX = 0; offsetX < 16; offsetX += G23SkyGridPlan.SPACING) {
            for (int offsetZ = 0; offsetZ < 16; offsetZ += G23SkyGridPlan.SPACING) {
                for (int y = 0; y < G23SkyGridPlan.GEN_DEPTH; y += G23SkyGridPlan.SPACING) {
                    if (!G23SkyGridPlan.isGridPoint(x0 + offsetX, y, z0 + offsetZ)) {
                        continue;
                    }
                    BlockState state = randomState(random);
                    chunk.setBlockState(cursor.set(x0 + offsetX, y, z0 + offsetZ), state, 0);
                    placed++;
                }
            }
        }

        int logged = LOGGED.incrementAndGet();
        if (logged <= 8) {
            InfinityMod.LOGGER.info("[g23] chunk [{}, {}] placed {}/{} grid block(s) from {} candidates",
                    chunkX, chunkZ, placed, G23SkyGridPlan.BLOCKS_PER_CHUNK, pool.size());
        } else {
            InfinityMod.LOGGER.debug("[g23] chunk [{}, {}] placed {}/{} grid block(s)",
                    chunkX, chunkZ, placed, G23SkyGridPlan.BLOCKS_PER_CHUNK);
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /**
     * One grid cell: a uniform block from the pool, then a uniform state of that block.
     *
     * <p>Both draws are consumed in the original's order (block first, then state), which is what
     * makes the grid reproducible.
     */
    private BlockState randomState(RandomSource random) {
        if (pool.isEmpty()) {
            return Blocks.STONE.defaultBlockState();
        }
        Block block = pool.get(random.nextInt(pool.size()));
        List<BlockState> states = block.getStateDefinition().getPossibleStates();
        return states.isEmpty() ? block.defaultBlockState() : states.get(random.nextInt(states.size()));
    }

    /** The original's decoration is empty; deliberately no {@code super} (see the class comment). */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns a constant 100: the grid has no meaningful height map. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return G23SkyGridPlan.BASE_HEIGHT;
    }

    /** The original returns {@code EmptyBlockGetter}: the base column is not part of the grid. */
    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(G23SkyGridPlan.MIN_Y, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G23 " + G23SkyGridPlan.describe() + " candidates=" + pool.size());
    }

    @Override
    public int getGenDepth() {
        return G23SkyGridPlan.GEN_DEPTH;
    }

    @Override
    public int getMinY() {
        return G23SkyGridPlan.MIN_Y;
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    /** The original has no structures; a flat state with an empty structure stream. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /** The per-chunk RNG seed; see {@link G23SkyGridPlan#chunkSeed(int, int)}. */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return G23SkyGridPlan.chunkSeed(chunkX, chunkZ);
    }

    /** Number of candidate blocks (the size of the 26.3 block registry). */
    public int poolSize() {
        return pool.size();
    }

    @Override
    public String toString() {
        return "G23SkyGridGenerator[" + G23SkyGridPlan.describe() + ", candidates=" + pool.size() + "]";
    }
}
