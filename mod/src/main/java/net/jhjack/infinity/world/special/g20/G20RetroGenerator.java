package net.jhjack.infinity.world.special.g20;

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
 * The chunk generator of 20w14inf's {@code G20} ({@code /warp retro}): a black concrete world whose
 * chunk sections are outlined in lime concrete, i.e. the "vaporwave" grid of the original.
 *
 * <p>See {@link G20RetroTerrain} for the transcribed original generator body; this class only adds
 * the 26.3 plumbing (chunk writes, heightmaps, codec) and the blocks.
 *
 * <h2>Noise: 26.3 dropped {@code PerlinSimplexNoise}</h2>
 * 1.16 built the height field from {@code new PerlinSimplexNoise(new WorldgenRandom(1234L),
 * rangeClosed(-5, 0))}. 26.3 has no {@code PerlinSimplexNoise}; {@code SimplexNoise} and
 * {@code PerlinNoise} are single-octave and the octave stacks moved into {@code NoiseStack} (density
 * functions, not a plain {@code getValue(x, z)}). This generator therefore builds the same six-octave
 * stack by hand — one {@link SimplexNoise} per octave, seeded from a single
 * {@link LegacyRandomSource}(1234) in the original's draw order — and sums them as a normalised fBm
 * (amplitude halved, frequency doubled per octave, total divided by the amplitude sum). The result is
 * a smooth field in {@code [-1, 1]} instead of 1.16's {@code PerlinSimplexNoise} values, so the exact
 * heights differ from the snapshot, but the original 64–104 band and the per-chunk sampling
 * ({@link G20RetroTerrain#sampleX(int)}) are preserved.
 *
 * <h2>Decoration</h2>
 * The original's {@code applyBiomeDecoration} is empty (no features, no structures). This generator
 * keeps that and never calls {@code super}: the dimension's fixed {@code minecraft:jungle} biome
 * would otherwise grow a jungle on top of the grid.
 */
public final class G20RetroGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g20_retro");

    /** Only the biome source is needed to rebuild the generator; the noise seed is a constant. */
    public static final MapCodec<G20RetroGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G20RetroGenerator::new));

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 100;

    /** Original {@code NoneGeneratorSettings} sea level: the world has no sea at all. */
    public static final int SEA_LEVEL = 0;

    /** {@code new WorldgenRandom(1234L)} of the original; the field itself is {@link G20HeightField}. */
    public static final long NOISE_SEED = G20HeightField.SEED;

    /** {@code IntStream.rangeClosed(-5, 0)}: six octaves. */
    public static final int OCTAVES = G20HeightField.OCTAVES;

    /** Guards the {@code CHUNK_GENERATOR} registration (bootstrap may run twice). */
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /**
     * @param biomeSource the dimension's biome source; the terrain ignores it (the original biome is
     *                    a fixed {@code minecraft:jungle}) but {@code ChunkGenerator} requires one
     */
    public G20RetroGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** Registers the codec, so {@code ChunkGenerator.CODEC} can resolve the level stem. */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} (G20 retro)", ID);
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
     * {@code fillFromNoise} of the original: every column is black concrete up to its noise height,
     * with lime concrete on the three section planes.
     *
     * <p>Heightmaps are primed for the top block of each column, exactly like
     * {@code InfinityChunkGenerator} does, so features, {@code /infinity goto} and the spawn search
     * agree with the generated blocks.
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
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int localX = 0; localX < G20RetroTerrain.GRID; localX++) {
            for (int localZ = 0; localZ < G20RetroTerrain.GRID; localZ++) {
                int x = x0 + localX;
                int z = z0 + localZ;
                int top = topSolidY(x, z);
                for (int y = G20RetroTerrain.MIN_Y; y <= top; y++) {
                    chunk.setBlockState(cursor.set(x, y, z), stateAt(x, y, z), 0);
                }
                BlockState topState = stateAt(x, top, z);
                oceanFloor.update(localX, top, localZ, topState);
                worldSurface.update(localX, top, localZ, topState);
            }
        }
        return CompletableFuture.completedFuture(chunk);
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

    /** The first air block above the column's grid slab. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return topSolidY(x, z) + 1;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        BlockState[] column = new BlockState[heightAccessor.getHeight()];
        int minY = heightAccessor.getMinY();
        for (int index = 0; index < column.length; index++) {
            column[index] = blockAt(x, minY + index, z);
        }
        return new NoiseColumn(minY, column);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G20 " + G20RetroTerrain.describe());
    }

    @Override
    public int getGenDepth() {
        return G20RetroTerrain.GEN_DEPTH;
    }

    @Override
    public int getMinY() {
        return G20RetroTerrain.MIN_Y;
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    /** No structures in the original: a flat state with an empty structure stream. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    // ---------------------------------------------------------------------------------------
    // Terrain
    // ---------------------------------------------------------------------------------------

    /** The block at a world position, without touching a chunk (used by the column/debug paths). */
    public BlockState blockAt(int x, int y, int z) {
        if (y < G20RetroTerrain.MIN_Y || y > G20RetroTerrain.MAX_Y || y > topSolidY(x, z)) {
            return Blocks.AIR.defaultBlockState();
        }
        return stateAt(x, y, z);
    }

    /** The highest solid y of a world column. */
    public int topSolidY(int x, int z) {
        return G20HeightField.topSolidY(x, z);
    }

    /** {@code noise.getValue(chunkX + i/16, chunkZ + j/16, false)} of the original. */
    public double noiseAt(int blockX, int blockZ) {
        return G20HeightField.noiseAt(blockX, blockZ);
    }

    /**
     * The normalised six-octave fBm that replaces 1.16's {@code PerlinSimplexNoise#getValue}.
     *
     * @return a smooth value in {@code [-1, 1]}
     */
    public double noise(double x, double z) {
        return G20HeightField.noise(x, z);
    }

    /**
     * Lime on the section planes, black everywhere else (see {@link G20RetroTerrain#isGridLine}).
     *
     * <p>26.3 groups the sixteen concrete blocks in {@link Blocks#CONCRETE}; the 1.16 names
     * {@code black_concrete} / {@code lime_concrete} are {@code CONCRETE.black()} /
     * {@code CONCRETE.lime()}.
     */
    private static BlockState stateAt(int x, int y, int z) {
        return G20RetroTerrain.isGridLine(x, y, z)
                ? Blocks.CONCRETE.lime().defaultBlockState()
                : Blocks.CONCRETE.black().defaultBlockState();
    }

    @Override
    public String toString() {
        return "G20RetroGenerator[black+lime grid, height=" + G20RetroTerrain.BASE_HEIGHT + ".."
                + (int) G20RetroTerrain.MAX_COLUMN_HEIGHT + ", minY=" + G20RetroTerrain.MIN_Y
                + ", depth=" + G20RetroTerrain.GEN_DEPTH + "]";
    }
}
