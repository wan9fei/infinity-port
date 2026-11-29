package net.jhjack.infinity.world.special.g05;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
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
 * The chunk generator of 20w14inf's {@code G05} ({@code /warp sponge}, id
 * {@link SpecialDimensionIds#G05}): a Menger sponge of {@code minecraft:sponge} blocks.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * void fillFromNoise(LevelAccessor level, ChunkAccess chunk) {
 *     ChunkPos chunkpos = chunk.getPos();
 *     if (chunkpos.x &gt;= 0 &amp;&amp; chunkpos.z &gt;= 0) {
 *         for (int i = 0; i &lt; 16; i++)         // local x
 *             for (int j = 0; j &lt; 256; j++)    // y
 *                 for (int k = 0; k &lt; 16; k++) // local z
 *                     if (isInSponge(chunkpos.getMinBlockX() + i, j, chunkpos.getMinBlockZ() + k))
 *                         chunk.setBlockState(.., Blocks.SPONGE.defaultBlockState(), false);
 *     }
 * }
 * </pre>
 *
 * <p>26.3 folded {@code fillFromNoise} and {@code buildSurfaceAndBedrock} into
 * {@link #buildTerrain}, which is where the same loop runs now. Everything else (0..255 world,
 * spawn height 30, empty heightmap answers) is the original.
 */
public final class G05SpongeGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = InfinityMod.id("g05_sponge");

    /** Only the biome source is needed to rebuild the generator. */
    public static final MapCodec<G05SpongeGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G05SpongeGenerator::new));

    /** 1.16 world height of this dimension: {@code minY = 0}, depth 256. */
    public static final int MIN_Y = 0;
    public static final int GEN_DEPTH = 256;
    /** Void world otherwise: the original {@code NoneGeneratorSettings} has no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 30;

    private static final AtomicInteger CHUNKS_LOGGED = new AtomicInteger();

    public G05SpongeGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** Convenience factory: wraps the placeholder {@code minecraft:the_void} biome. */
    public static G05SpongeGenerator withPlaceholderBiome(HolderGetter<Biome> biomeLookup) {
        return new G05SpongeGenerator(new FixedBiomeSource(biomeLookup.getOrThrow(Biomes.THE_VOID)));
    }

    /**
     * Registers the codec, so the level stem can round-trip through {@code ChunkGenerator.CODEC}.
     *
     * <p>Guarded: the same {@code register()} runs in the plain-JVM unit-test bootstrap, where
     * {@code BuiltInRegistries} cannot be initialised; see
     * {@link G03FleetGenerator#isGameBootstrapped()} for the details of the probe.
     */
    public static void register() {
        if (!isGameBootstrapped()) {
            return;
        }
        if (!BuiltInRegistries.CHUNK_GENERATOR.containsKey(ID)) {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})", ID, "G05 sponge");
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

    /** {@code G05.Generator#fillFromNoise}: the Menger sponge, only in the +X/+Z quadrant. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        ChunkPos chunkPos = chunk.getPos();
        if (!MengerSponge.isGeneratedChunk(chunkPos.x(), chunkPos.z())) {
            return CompletableFuture.completedFuture(chunk);
        }

        BlockState sponge = Blocks.SPONGE.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        int placed = 0;

        for (int localX = 0; localX < 16; localX++) {
            for (int y = 0; y < MengerSponge.Y_LIMIT; y++) {
                for (int localZ = 0; localZ < 16; localZ++) {
                    if (!MengerSponge.isSponge(minX + localX, y, minZ + localZ)) {
                        continue;
                    }
                    chunk.setBlockState(pos.set(minX + localX, y, minZ + localZ), sponge, 0);
                    placed++;
                }
            }
        }

        if (CHUNKS_LOGGED.incrementAndGet() <= 12) {
            InfinityMod.LOGGER.info("[g05] placed {} sponge block(s) in chunk [{}, {}]",
                    placed, chunkPos.x(), chunkPos.z());
        } else {
            InfinityMod.LOGGER.debug("[g05] placed {} sponge block(s) in chunk [{}, {}]",
                    placed, chunkPos.x(), chunkPos.z());
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** Original {@code getSpawnHeight()}; the fixed spawn of the dimension is used instead. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns 0: the sponge is not a heightmap surface. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return MIN_Y;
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
        text.add("Infinity G05 sponge (Menger sponge, +X/+Z quadrant only, y<"
                + MengerSponge.Y_LIMIT + ")");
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

    /** G05 has no structures; flat state with an empty structure stream (as in G06). */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(),
                java.util.stream.Stream.empty());
    }

    @Override
    public String toString() {
        return "G05SpongeGenerator[menger, minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
