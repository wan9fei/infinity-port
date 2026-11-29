package net.jhjack.infinity.world.special.g36;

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
 * The chunk generator of 20w14inf's {@code G36} ({@code /warp origin}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G36}).
 *
 * <h2>Original</h2>
 * <pre>
 * G36.Generator#fillFromNoise: only chunk (0,0) writes anything —
 *     (0,0,0) DIAMOND_BLOCK, then i = 1..4:
 *         (0,i,0) LIME_STAINED_GLASS (+Y), (i,0,0) RED_STAINED_GLASS (+X),
 *         (0,0,i) BLUE_STAINED_GLASS (+Z).
 * G36#createRandomLevelGenerator uses Biomes.PLAINS; getSpawnHeight() = 100; getBaseHeight() = 100;
 * no decoration, no carvers, no structures. Every other chunk is void.
 * </pre>
 *
 * <p>{@link G36Axes} is the pure logic; this class writes the 13 blocks of the cross.
 */
public final class G36Generator extends ChunkGenerator {

    /** Registered name of this generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g36_origin");

    /** Only the biome source is needed to rebuild the generator: the cross is a constant. */
    public static final MapCodec<G36Generator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G36Generator::new));

    /** 1.16 world bottom. */
    public static final int MIN_Y = 0;
    /** 1.16 world height: the cross uses Y 0..4, everything else is void. */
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
                InfinityMod.LOGGER.info("[g36] registered chunk generator {} (origin)", ID);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g36] could not register the chunk generator codec {}: {}",
                    ID, t.toString());
        }
    }

    /**
     * @param biomeSource the dimension's biome source ({@code minecraft:plains}); the terrain is a
     *                    constant, but {@code ChunkGenerator} requires one
     */
    public G36Generator(BiomeSource biomeSource) {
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
     * Writes the cross, and only in chunk (0,0) — the original guards on
     * {@code chunkPos.x == 0 && chunkPos.z == 0}, so every other chunk is generated empty.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G36Axes.isOriginChunk(chunkPos.x(), chunkPos.z())) {
            return CompletableFuture.completedFuture(chunk);
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int x = 0; x <= G36Axes.AXIS_LENGTH; x++) {
            for (int z = 0; z <= G36Axes.AXIS_LENGTH; z++) {
                for (int y = G36Axes.ORIGIN_Y; y <= G36Axes.AXIS_LENGTH; y++) {
                    BlockState state = blockAt(x, y, z);
                    if (state.isAir()) {
                        continue;
                    }
                    chunk.setBlockState(pos.set(x, y, z), state, 0);
                    oceanFloor.update(x, y, z, state);
                    worldSurface.update(x, y, z, state);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The 1.16 {@code applyBiomeDecoration}: G36 has no features. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    /** G36 has no structures in the original. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    /** The y above the cross (5) where it exists, {@code minY} everywhere else. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        int top = Math.min(heightAccessor.getMinY() + heightAccessor.getHeight() - 1,
                G36Axes.AXIS_LENGTH);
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
        text.add("Infinity G36 origin (diamond origin + " + G36Axes.AXIS_LENGTH
                + "-block X/Y/Z axes)");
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
    // The cross
    // ---------------------------------------------------------------------------------------

    /** Diamond at the origin, lime/red/blue stained glass on the +Y/+X/+Z axes, air elsewhere. */
    public BlockState blockAt(int x, int y, int z) {
        return switch (G36Axes.kindAt(x, y, z)) {
            case ORIGIN -> Blocks.DIAMOND_BLOCK.defaultBlockState();
            case AXIS_Y -> Blocks.STAINED_GLASS.lime().defaultBlockState();
            case AXIS_X -> Blocks.STAINED_GLASS.red().defaultBlockState();
            case AXIS_Z -> Blocks.STAINED_GLASS.blue().defaultBlockState();
            case AIR -> Blocks.AIR.defaultBlockState();
        };
    }

    @Override
    public String toString() {
        return "G36Generator[origin, blocks=" + G36Axes.blockCount() + ", minY=" + MIN_Y
                + ", depth=" + GEN_DEPTH + "]";
    }
}
