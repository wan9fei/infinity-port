package net.jhjack.infinity.world.special.g02;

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
 * The chunk generator of 20w14inf's {@code G02} ({@code /warp basic}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G02}).
 *
 * <h2>Original</h2>
 * <pre>
 * G02.Generator#fillFromNoise: Y 0..15 BLUE_CONCRETE everywhere, then four 8x8 diagonal slashes of
 * LIGHT_BLUE_CONCRETE (otherwise AIR) at Y 16..31, one per chunk quadrant, chosen by
 * new Random(chunkX &lt;&lt; 16 + chunkZ).
 * G02#createRandomLevelGenerator uses Biomes.JUNGLE; getSpawnHeight() = 100; getBaseHeight() = 100;
 * no decoration, no carvers, no structures.
 * </pre>
 *
 * <p>All of that is {@link G02Maze}, a pure function of {@code (x, y, z)}; this class is the 26.3
 * plumbing.
 */
public final class G02Generator extends ChunkGenerator {

    /** Registered name of this generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g02_basic");

    /** Only the biome source is needed to rebuild the generator: the maze is a constant. */
    public static final MapCodec<G02Generator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G02Generator::new));

    /** 1.16 world bottom. */
    public static final int MIN_Y = 0;
    /** 1.16 world height: the maze ends at 31, everything above is air. */
    public static final int GEN_DEPTH = 256;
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
                InfinityMod.LOGGER.info("[g02] registered chunk generator {} (basic)", ID);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g02] could not register the chunk generator codec {}: {}",
                    ID, t.toString());
        }
    }

    /**
     * @param biomeSource the dimension's biome source ({@code minecraft:jungle}); the terrain is a
     *                    constant, but {@code ChunkGenerator} requires one
     */
    public G02Generator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** Writes the floor and the four slashes: 26.3's single terrain pass. */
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

        for (int localX = 0; localX < 16; localX++) {
            int x = x0 + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = z0 + localZ;
                for (int y = G02Maze.FLOOR_MIN_Y; y <= G02Maze.WALL_MAX_Y; y++) {
                    BlockState state = blockAt(x, y, z);
                    if (state.isAir()) {
                        continue;
                    }
                    chunk.setBlockState(pos.set(x, y, z), state, 0);
                    oceanFloor.update(localX, y, localZ, state);
                    worldSurface.update(localX, y, localZ, state);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The 1.16 {@code applyBiomeDecoration}: G02 has no features. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    /** G02 has no structures in the original. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    /** The y above the floor / maze wall at this column (16 or 32), derived from {@link #blockAt}. */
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
        text.add("Infinity G02 basic (blue floor Y0..15, light-blue maze Y"
                + G02Maze.WALL_MIN_Y + ".." + G02Maze.WALL_MAX_Y + ")");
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
    // The terrain
    // ---------------------------------------------------------------------------------------

    /** {@code BLUE_CONCRETE} for the floor, {@code LIGHT_BLUE_CONCRETE} for a wall, air otherwise. */
    public BlockState blockAt(int x, int y, int z) {
        return switch (G02Maze.kindAt(x, y, z)) {
            // 26.3 flattens the sixteen concrete blocks into the CONCRETE ColorCollection.
            case FLOOR -> Blocks.CONCRETE.blue().defaultBlockState();
            case WALL -> Blocks.CONCRETE.lightBlue().defaultBlockState();
            case AIR -> Blocks.AIR.defaultBlockState();
        };
    }

    @Override
    public String toString() {
        return "G02Generator[basic, minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
