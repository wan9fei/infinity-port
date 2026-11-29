package net.jhjack.infinity.world.special.g24;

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
 * The chunk generator of 20w14inf's {@code G24} ({@code /warp gallery}): a quartz walkway ring at
 * {@code y = 128} and a mirrored spiral of random blocks ("block DNA") through the middle of chunk
 * {@code (0, 0)}.
 *
 * <p>See {@link G24DnaSpiral} for the transcribed original and the geometry constants; this class is
 * the 26.3 plumbing plus the block pool.
 *
 * <h2>Block pool</h2>
 * The original collects every block with {@code !block.isUnstable() && !block.r()}. 1.16's
 * {@code isUnstable()} always returns {@code false}, so the effective filter is "not air, not an
 * implementation detail"; 26.3 has neither predicate, and {@link G24DnaSpiral#isDnaBlock(String)}
 * spells the same rule out as a reviewable name set. A state that cannot be written degrades to stone
 * instead of aborting the chunk.
 *
 * <h2>Note blocks in the spiral</h2>
 * The wiki says a note block of the spiral plays without a supporting block. 20w14 achieved that by
 * patching vanilla {@code NoteBlock} (random tick + a chain to the neighbouring note block); this port
 * does not patch vanilla note blocks, so only G26 {@code notes} auto-plays (see {@code G26Dimension}).
 * A spiral note block still plays when powered or clicked — the vanilla behaviour.
 */
public final class G24GalleryGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g24_gallery");

    /** Only the biome source is needed to rebuild the generator; the pool is the block registry. */
    public static final MapCodec<G24GalleryGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G24GalleryGenerator::new));

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = G24DnaSpiral.SPAWN_HEIGHT;

    /** Original {@code NoneGeneratorSettings} sea level: the museum floats in the void. */
    public static final int SEA_LEVEL = 0;

    /** Guards the {@code CHUNK_GENERATOR} registration (bootstrap may run twice). */
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /** Bounded INFO diagnostics for the first museums of a session. */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    /** The random-block pool of the spiral ({@code Registry.BLOCK.d().filter(..)} of the original). */
    private final List<Block> pool;

    /**
     * @param biomeSource the dimension's biome source (the original fixes it to
     *                    {@code minecraft:the_void}); the terrain does not read it
     */
    public G24GalleryGenerator(BiomeSource biomeSource) {
        super(biomeSource);
        this.pool = snapshotPool();
    }

    /** Every non-technical block, in registry order. */
    private static List<Block> snapshotPool() {
        List<Block> blocks = new java.util.ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            Identifier id = BuiltInRegistries.BLOCK.getKey(block);
            if (G24DnaSpiral.isDnaBlock(id == null ? null : id.toString())
                    && !block.defaultBlockState().isAir()) {
                blocks.add(block);
            }
        }
        return List.copyOf(blocks);
    }

    /** Registers the codec, so {@code ChunkGenerator.CODEC} can resolve the level stem. */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})", ID,
                    G24DnaSpiral.describe());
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
     * {@code fillFromNoise} of the original: the walkway annulus first, then the mirrored spiral.
     *
     * <p>Only chunk {@code (0, 0)} carries a museum, exactly like the original, which decorates
     * nothing outside it.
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
        if (!G24DnaSpiral.isMuseumChunk(chunkX, chunkZ)) {
            return CompletableFuture.completedFuture(chunk);
        }

        int x0 = chunk.getPos().getMinBlockX();
        int z0 = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        RandomSource random = RandomSource.create(chunkSeed(chunkX, chunkZ));

        // The two slant draws come before anything else, exactly like the original: they decide the
        // helix shape, and every later draw depends on their position in the stream.
        double slantX = random.nextFloat() / 10.0;
        double slantZ = random.nextFloat() / 10.0;

        // 1. The walkway.
        int ringBlocks = 0;
        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                if (!G24DnaSpiral.isRing(localX, localZ)) {
                    continue;
                }
                BlockState state = G24DnaSpiral.isSmoothQuartz(localX, localZ)
                        ? Blocks.SMOOTH_QUARTZ.defaultBlockState()
                        : Blocks.CHISELED_QUARTZ_BLOCK.defaultBlockState();
                chunk.setBlockState(cursor.set(x0 + localX, G24DnaSpiral.MID_Y, z0 + localZ), state, 0);
                oceanFloor.update(localX, G24DnaSpiral.MID_Y, localZ, state);
                worldSurface.update(localX, G24DnaSpiral.MID_Y, localZ, state);
                ringBlocks++;
            }
        }

        // 2. The mirrored block DNA.
        int length = G24DnaSpiral.spiralLength(random.nextInt(G24DnaSpiral.SPIRAL_BOUND));
        int spiralBlocks = 0;
        for (int step = -length; step < length; step++) {
            Block block = pickBlock(random);
            BlockState state = pickState(random, block);
            int x = G24DnaSpiral.spiralX(slantX, step);
            int z = G24DnaSpiral.spiralZ(slantZ, step);
            placeInChunk(chunk, cursor, x0, z0, x, G24DnaSpiral.upperY(step), z, state);
            placeInChunk(chunk, cursor, x0, z0, x, G24DnaSpiral.lowerY(step), z, state);
            spiralBlocks += 2;
        }

        int logged = LOGGED.incrementAndGet();
        if (logged <= 4) {
            InfinityMod.LOGGER.info("[g24] museum: {} ring block(s) at y={}, dna length={} ({} block(s), "
                            + "slants={}/{}, candidates={})",
                    ringBlocks, G24DnaSpiral.MID_Y, length, spiralBlocks,
                    String.format(java.util.Locale.ROOT, "%.5f", slantX),
                    String.format(java.util.Locale.ROOT, "%.5f", slantZ), pool.size());
        } else {
            InfinityMod.LOGGER.debug("[g24] museum: {} ring block(s), dna length={}", ringBlocks, length);
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** Writes a block if it falls inside this chunk (the helix is 10 blocks wide in x/z). */
    private static void placeInChunk(ChunkAccess chunk, BlockPos.MutableBlockPos cursor,
                                     int minX, int minZ, int localX, int y, int localZ,
                                     BlockState state) {
        int x = minX + localX;
        int z = minZ + localZ;
        if (x < minX || x >= minX + 16 || z < minZ || z >= minZ + 16) {
            return;
        }
        if (y < chunk.getMinY() || y >= chunk.getMinY() + chunk.getHeight()) {
            return;
        }
        chunk.setBlockState(cursor.set(x, y, z), state, 0);
    }

    /** {@code Util.getRandom(random, blocks)} of the original. */
    private Block pickBlock(RandomSource random) {
        return pool.isEmpty() ? Blocks.STONE : pool.get(random.nextInt(pool.size()));
    }

    /** {@code Util.getRandom(random, block.getStateDefinition().getPossibleStates())}. */
    private static BlockState pickState(RandomSource random, Block block) {
        List<BlockState> states = block.getStateDefinition().getPossibleStates();
        return states.isEmpty() ? block.defaultBlockState() : states.get(random.nextInt(states.size()));
    }

    /** The original's decoration is empty; deliberately no {@code super}. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns a constant 100: only the ring has a height, and it is at 128. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return SPAWN_HEIGHT;
    }

    /** The original returns {@code EmptyBlockGetter}. */
    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(G24DnaSpiral.MID_Y, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G24 " + G24DnaSpiral.describe() + " candidates=" + pool.size());
    }

    @Override
    public int getGenDepth() {
        return 256;
    }

    @Override
    public int getMinY() {
        return 0;
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    /** No structures in the original. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    /** The per-chunk RNG seed; see {@link G24DnaSpiral#chunkSeed(int, int)}. */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return G24DnaSpiral.chunkSeed(chunkX, chunkZ);
    }

    /** Number of candidate blocks of the spiral. */
    public int poolSize() {
        return pool.size();
    }

    @Override
    public String toString() {
        return "G24GalleryGenerator[" + G24DnaSpiral.describe() + ", candidates=" + pool.size() + "]";
    }
}
