package net.jhjack.infinity.world.special.g31;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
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
 * The chunk generator of 20w14inf's {@code G31} ({@code /warp spiral}, id
 * {@link SpecialDimensionIds#G31}): a grass floor at y = 50 with a mossy-cobblestone spiral on top
 * ({@link SpiralPlan}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * {@code G31.Generator} is a void generator whose {@code fillFromNoise} writes, for every column of
 * every chunk, either one grass block at y = 50 (odd ring) or three mossy cobblestone blocks at
 * y = 50..52 (even ring). Everything else about the original is empty: {@code getSpawnHeight() = 100},
 * {@code getBaseHeight(..) = 100}, no carvers, no features.
 *
 * <p>The port uses the two blocks and the ring predicate of {@link SpiralPlan} verbatim; the heightmap
 * answers stay at the original's 100 (the dimension's fixed spawn is on the spiral itself, at
 * {@code (0, 53, 0)}), so {@code /infinity goto} does not have to trust a synthetic height.
 */
public final class G31SpiralGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = InfinityMod.id("g31_spiral");

    /** Only the biome source is needed to rebuild the generator. */
    public static final MapCodec<G31SpiralGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G31SpiralGenerator::new));

    /** 1.16 world height of this dimension: {@code minY = 0}, depth 256. */
    public static final int MIN_Y = 0;
    public static final int GEN_DEPTH = 256;
    /** Void world otherwise: the original {@code NoneGeneratorSettings} has no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 100;
    /** Original {@code getBaseHeight(..)}. */
    public static final int BASE_HEIGHT = 100;

    private static final AtomicInteger CHUNKS_LOGGED = new AtomicInteger();

    public G31SpiralGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** Convenience factory: wraps the placeholder {@code minecraft:the_void} biome. */
    public static G31SpiralGenerator withPlaceholderBiome(HolderGetter<Biome> biomeLookup) {
        return new G31SpiralGenerator(new FixedBiomeSource(biomeLookup.getOrThrow(Biomes.THE_VOID)));
    }

    /**
     * Registers the codec, so the level stem can round-trip through {@code ChunkGenerator.CODEC}.
     *
     * <p>Guarded: the same {@code register()} runs in the plain-JVM unit-test bootstrap, where
     * {@code BuiltInRegistries} cannot be initialised; see
     * {@code G03FleetGenerator#isGameBootstrapped()} for the details of the probe.
     */
    public static void register() {
        if (!isGameBootstrapped()) {
            return;
        }
        if (!BuiltInRegistries.CHUNK_GENERATOR.containsKey(ID)) {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})", ID, "G31 spiral");
        }
    }

    /** True when the game bootstrapped its registries (never true in a plain unit-test JVM). */
    private static boolean isGameBootstrapped() {
        try {
            net.minecraft.server.Bootstrap.checkBootstrapCalled(
                    () -> "infinity chunk generator registration");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** {@code G31.Generator#fillFromNoise}: one grass block or a three-high mossy wall per column. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int shift = SpiralPlan.centreShift(chunkPos.x(), chunkPos.z());

        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState mossy = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int mossyColumns = 0;

        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int x = minX + localX;
                int z = minZ + localZ;
                if (SpiralPlan.isMossy(x, z, shift)) {
                    chunk.setBlockState(pos.set(x, SpiralPlan.GROUND_Y, z), mossy, 0);
                    chunk.setBlockState(pos.set(x, SpiralPlan.GROUND_Y + 1, z), mossy, 0);
                    chunk.setBlockState(pos.set(x, SpiralPlan.MOSS_TOP_Y, z), mossy, 0);
                    mossyColumns++;
                } else {
                    chunk.setBlockState(pos.set(x, SpiralPlan.GROUND_Y, z), grass, 0);
                }
            }
        }

        if (CHUNKS_LOGGED.incrementAndGet() <= 12) {
            InfinityMod.LOGGER.info("[g31] chunk [{}, {}] shift={} : {} mossy column(s) at y={}..{}",
                    chunkPos.x(), chunkPos.z(), shift, mossyColumns,
                    SpiralPlan.GROUND_Y, SpiralPlan.MOSS_TOP_Y);
        } else {
            InfinityMod.LOGGER.debug("[g31] chunk [{}, {}] shift={} : {} mossy column(s)",
                    chunkPos.x(), chunkPos.z(), shift, mossyColumns);
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** Original {@code getSpawnHeight()}; the dimension's fixed spawn is on the spiral. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns 100 (the spiral is not part of the heightmap). */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return BASE_HEIGHT;
    }

    /** 26.3's {@code EmptyBlockGetter}: an empty column, every query answers air. */
    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(MIN_Y, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G31 spiral (grass y=" + SpiralPlan.GROUND_Y + ", mossy rings y="
                + SpiralPlan.GROUND_Y + ".." + SpiralPlan.MOSS_TOP_Y + ")");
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

    /** G31 has no structures; flat state with an empty structure stream (as in G06). */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    @Override
    public String toString() {
        return "G31SpiralGenerator[spiral, groundY=" + SpiralPlan.GROUND_Y + ", minY=" + MIN_Y
                + ", depth=" + GEN_DEPTH + "]";
    }
}
