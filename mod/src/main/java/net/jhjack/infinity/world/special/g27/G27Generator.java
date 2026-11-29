package net.jhjack.infinity.world.special.g27;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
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
 * The chunk generator of 20w14inf's {@code G27} ({@code /warp patterns}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G27}).
 *
 * <h2>Original</h2>
 * <pre>
 * G27.Generator#fillFromNoise: four 8x8 cells per chunk, each filled for the full world height
 *     (Y 0..255) with a 7x7 black/white concrete bitmap of the binary counter
 *     (cellX &amp; 0x7FFFFF) &lt;&lt; 31 | (cellZ &amp; 0x7FFFFF) &lt;&lt; 8 | y, LSB first.
 * G27#createRandomLevelGenerator uses Biomes.THE_VOID; getSpawnHeight() = 100;
 * getBaseHeight() = 100; no decoration, no carvers, no structures.
 * </pre>
 *
 * <p>{@link G27Patterns} holds the arithmetic; this class writes the 256-block columns. The world is
 * a solid block of concrete with a one-block air grid (the unwritten 8th row and column of every
 * cell), so the only place a player can stand at {@code y = 100} is inside that grid — which is what
 * the dimension's fixed spawn does (see {@code G27Dimension#SPAWN}).
 */
public final class G27Generator extends ChunkGenerator {

    /** Registered name of this generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g27_patterns");

    /** Only the biome source is needed to rebuild the generator: the patterns are a constant. */
    public static final MapCodec<G27Generator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G27Generator::new));

    /** 1.16 world bottom. */
    public static final int MIN_Y = 0;
    /** 1.16 world height: every layer 0..255 is a pattern. */
    public static final int GEN_DEPTH = G27Patterns.Y_LAYERS;
    /** {@code NoneGeneratorSettings}: no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()} / {@code getBaseHeight()}. */
    public static final int ORIGINAL_SPAWN_HEIGHT = 100;

    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /** Registers the codec (see {@code G01Generator#register()} for why this is guarded). */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            if (!BuiltInRegistries.CHUNK_GENERATOR.containsKey(ID)) {
                Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
                InfinityMod.LOGGER.info("[g27] registered chunk generator {} (patterns)", ID);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g27] could not register the chunk generator codec {}: {}",
                    ID, t.toString());
        }
    }

    /**
     * @param biomeSource the dimension's biome source ({@code minecraft:the_void}); the terrain is a
     *                    constant, but {@code ChunkGenerator} requires one
     */
    public G27Generator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * Fills all 256 layers of the four cells (7×7 of every 8×8), exactly the original
     * {@code fillPattern}. 65 536 blocks per chunk minus the air grid.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        ChunkPos chunkPos = chunk.getPos();
        int x0 = chunkPos.getMinBlockX();
        int z0 = chunkPos.getMinBlockZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        BlockState white = Blocks.CONCRETE.white().defaultBlockState();
        BlockState black = Blocks.CONCRETE.black().defaultBlockState();

        for (int localX = 0; localX < 16; localX++) {
            int x = x0 + localX;
            int k = x & (G27Patterns.CELL_BLOCKS - 1);
            int cellX = x >> 3;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = z0 + localZ;
                int l = z & (G27Patterns.CELL_BLOCKS - 1);
                if (G27Patterns.isGap(k, l)) {
                    // The unwritten 8th row/column: the one-block air grid between the cells.
                    continue;
                }
                int cellZ = z >> 3;
                for (int y = MIN_Y; y < GEN_DEPTH; y++) {
                    BlockState state = G27Patterns.isWhite(cellX, cellZ, y, k, l) ? white : black;
                    chunk.setBlockState(pos.set(x, y, z), state, 0);
                    oceanFloor.update(localX, y, localZ, state);
                    worldSurface.update(localX, y, localZ, state);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The 1.16 {@code applyBiomeDecoration}: G27 has no features. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    /** G27 has no structures in the original. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        int top = heightAccessor.getMinY() + heightAccessor.getHeight() - 1;
        for (int y = top; y >= heightAccessor.getMinY(); y--) {
            if (type.isOpaque().test(blockAt(x, y, z))) {
                return y + 1;
            }
        }
        return heightAccessor.getMinY();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        int minY = heightAccessor.getMinY();
        int height = heightAccessor.getHeight();
        BlockState[] column = new BlockState[height];
        for (int index = 0; index < height; index++) {
            column[index] = blockAt(x, minY + index, z);
        }
        return new NoiseColumn(minY, column);
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G27 patterns (7x7 binary counters, X period " + G27Patterns.X_BLOCK_PERIOD
                + ", Z period " + G27Patterns.Z_BLOCK_PERIOD + ")");
    }

    @Override
    public int getGenDepth() {
        return GEN_DEPTH;
    }

    @Override
    public int getMinY() {
        return MIN_Y;
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    /** The 1.16 {@code getSpawnHeight()}, clamped into the world. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        int min = heightAccessor.getMinY() + 1;
        int max = heightAccessor.getMinY() + heightAccessor.getHeight() - 2;
        return Math.max(min, Math.min(max, ORIGINAL_SPAWN_HEIGHT));
    }

    // ---------------------------------------------------------------------------------------
    // The patterns
    // ---------------------------------------------------------------------------------------

    /** White/black concrete inside the 7×7 of a cell, air in the one-block grid. */
    public BlockState blockAt(int x, int y, int z) {
        if (y < MIN_Y || y >= GEN_DEPTH) {
            return Blocks.AIR.defaultBlockState();
        }
        int k = Math.floorMod(x, G27Patterns.CELL_BLOCKS);
        int l = Math.floorMod(z, G27Patterns.CELL_BLOCKS);
        if (G27Patterns.isGap(k, l)) {
            return Blocks.AIR.defaultBlockState();
        }
        return G27Patterns.isWhite(x >> 3, z >> 3, y, k, l)
                ? Blocks.CONCRETE.white().defaultBlockState()
                : Blocks.CONCRETE.black().defaultBlockState();
    }

    @Override
    public String toString() {
        return "G27Generator[patterns, minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
