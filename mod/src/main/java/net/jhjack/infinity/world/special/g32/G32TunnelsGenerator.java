package net.jhjack.infinity.world.special.g32;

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
 * The chunk generator of 20w14inf's {@code G32} ({@code /warp tunnels}, id
 * {@link SpecialDimensionIds#G32}): a sea-lantern world whose every 16³ section holds a 6³ chamber and
 * up to six 4 × 4 × 10 tunnels to its neighbours ({@link TunnelMask}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * void fillFromNoise(LevelAccessor level, ChunkAccess chunk) {
 *     for (int i = 0; i &lt; 16; i++) {                    // one iteration per 16³ section
 *         IntPredicate pred = ..six appendSide draws..;   // which neighbours connect
 *         if (pred.test(sectionPosToInt(8, 8, 8))) pred = pred.or(CHAMBER::get);
 *         for (i1, j1, k1 in 0..15)
 *             if (!pred.test(sectionPosToInt(i1, j1, k1)))
 *                 chunk.setBlockState(pos(i1, 16 * i + j1, k1), SEA_LANTERN);
 *     }
 * }
 * </pre>
 *
 * <p>26.3 folded {@code fillFromNoise} into {@link #buildTerrain}; the mask comes from
 * {@link TunnelMask#sectionMask(int, int, int)}, which reproduces the RNG stream exactly, and the
 * block written is still {@code minecraft:sea_lantern}. A section that draws no connection at all
 * stays completely solid (the chamber is only carved when its centre is already open) — that is the
 * original's behaviour too, and {@code TunnelMaskTest} pins it down.
 */
public final class G32TunnelsGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = InfinityMod.id("g32_tunnels");

    /** Only the biome source is needed to rebuild the generator. */
    public static final MapCodec<G32TunnelsGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G32TunnelsGenerator::new));

    /** 1.16 world height of this dimension: {@code minY = 0}, depth 256. */
    public static final int MIN_Y = 0;
    public static final int GEN_DEPTH = 256;
    /** Void world outside the lanterns: the original {@code NoneGeneratorSettings} has no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 100;
    /** Original {@code getBaseHeight(..)}. */
    public static final int BASE_HEIGHT = 100;

    private static final AtomicInteger CHUNKS_LOGGED = new AtomicInteger();

    public G32TunnelsGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** Convenience factory: wraps the placeholder {@code minecraft:the_end} biome. */
    public static G32TunnelsGenerator withPlaceholderBiome(HolderGetter<Biome> biomeLookup) {
        return new G32TunnelsGenerator(new FixedBiomeSource(biomeLookup.getOrThrow(Biomes.THE_END)));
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
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})", ID, "G32 tunnels");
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

    /**
     * The first y of the vertical chamber column of {@code (8, 8)} in the spawn section: the section
     * origin plus the chamber's first layer ({@link TunnelMask#SPAWN_Y}).
     */
    public static int spawnY() {
        return TunnelMask.SPAWN_Y;
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** {@code G32.Generator#fillFromNoise}: 16 sections of sea lanterns minus the open mask. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        ChunkPos chunkPos = chunk.getPos();
        BlockState lantern = Blocks.SEA_LANTERN.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int placed = 0;
        int openSections = 0;

        for (int section = 0; section < TunnelMask.SECTIONS; section++) {
            boolean[] sectionMask = TunnelMask.sectionMask(chunkPos.x(), section, chunkPos.z());
            int lanterns = TunnelMask.lanternCount(sectionMask);
            placed += lanterns;
            if (lanterns < TunnelMask.VOLUME) {
                openSections++;
            }
            for (int localX = 0; localX < TunnelMask.SIZE; localX++) {
                for (int localY = 0; localY < TunnelMask.SIZE; localY++) {
                    for (int localZ = 0; localZ < TunnelMask.SIZE; localZ++) {
                        if (sectionMask[TunnelMask.index(localX, localY, localZ)]) {
                            continue;
                        }
                        chunk.setBlockState(pos.set(chunkPos.getMinBlockX() + localX,
                                section * TunnelMask.SIZE + localY,
                                chunkPos.getMinBlockZ() + localZ), lantern, 0);
                    }
                }
            }
        }

        if (CHUNKS_LOGGED.incrementAndGet() <= 12) {
            InfinityMod.LOGGER.info("[g32] chunk [{}, {}]: {} sea lantern(s), {}/{} section(s) with "
                            + "tunnels", chunkPos.x(), chunkPos.z(), placed, openSections,
                    TunnelMask.SECTIONS);
        } else {
            InfinityMod.LOGGER.debug("[g32] chunk [{}, {}]: {} sea lantern(s)", chunkPos.x(),
                    chunkPos.z(), placed);
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** Original {@code getSpawnHeight()}; the dimension's fixed spawn is inside a chamber. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns 100. */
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
        text.add("Infinity G32 tunnels (sea lanterns, 6^3 chamber + 4x4x10 tunnels per 16^3 section)");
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

    /** G32 has no structures; flat state with an empty structure stream (as in G06). */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    @Override
    public String toString() {
        return "G32TunnelsGenerator[tunnels, minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
