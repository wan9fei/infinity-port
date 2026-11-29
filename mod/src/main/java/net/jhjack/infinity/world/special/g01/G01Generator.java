package net.jhjack.infinity.world.special.g01;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.shape.ColoredBlocks;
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
 * The chunk generator of 20w14inf's {@code G01} ({@code /warp checkerboard}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G01}): a solid Y 0..127 block of
 * dyed blocks whose 16³ tiles form one 128³ pattern.
 *
 * <h2>Original</h2>
 * <pre>
 * G01.Generator#fillFromNoise(LevelAccessor, ChunkAccess):
 *     8 layers of 16³, layer = Y/16, family = clearSign(chunkX) ^ layer ^ clearSign(chunkZ) mod 8,
 *     colour = (x ^ y ^ z) mod 16, family from ColoredBlocks.COLORED_BLOCKS
 *     (wool, carpet, stained glass, pane, terracotta, glazed terracotta, concrete, powder).
 * G01#getTimeOfDay(long, float) = 12000; G01#createRandomLevelGenerator uses Biomes.DESERT;
 * G01.Generator#getSpawnHeight() = 100; getBaseHeight() = 100; no decoration, no carvers.
 * </pre>
 *
 * <p>Since 20w14's fixed time cannot be expressed in 26.3 (the fixed time <i>value</i> was replaced
 * by a {@code WorldClock} holder; {@code hasFixedTime} only feeds
 * {@code Level#isBrightOutside}/{@code #isDarkOutside}), the sky keeps the vanilla day cycle — the
 * blocks, the biome and the pattern are exact. See {@code BATCH-A-REPORT.md}.
 *
 * <h2>26.3 mapping</h2>
 * The whole terrain is a pure function of {@code (x, y, z)} ({@link #blockAt}), so
 * {@link #buildTerrain} is the 1.16 {@code fillFromNoise}, {@link #getBaseColumn} is the 1.16
 * {@code getBaseColumn} and the heightmap query scans the same function. The colour palette is
 * {@link ColoredBlocks#GROUPS} — the very array the original indexes.
 */
public final class G01Generator extends ChunkGenerator {

    /** Registered name of this generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g01_checkerboard");

    /** Only the biome source is needed to rebuild the generator: the pattern is a constant. */
    public static final MapCodec<G01Generator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G01Generator::new));

    /** 1.16 world bottom ({@code LevelStem} of the original is 0..255). */
    public static final int MIN_Y = 0;
    /** 1.16 world height: the pattern fills 0..127, the upper half stays air. */
    public static final int GEN_DEPTH = 256;
    /** {@code NoneGeneratorSettings}: no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()} / {@code getBaseHeight()}. */
    public static final int ORIGINAL_SPAWN_HEIGHT = 100;

    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /**
     * Registers the codec so a serialised level stem can resolve the generator by name.
     *
     * <p>Called from {@link G01Dimension#register()}, i.e. from {@code SpecialDimensions.bootstrap()}
     * inside {@code InfinityMod#onInitialize} — the same place G06's generator is registered. Guarded
     * because the bootstrap is also driven from unit tests, where the vanilla registries may not be
     * initialised.
     */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            if (!BuiltInRegistries.CHUNK_GENERATOR.containsKey(ID)) {
                Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
                InfinityMod.LOGGER.info("[g01] registered chunk generator {} (checkerboard)", ID);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g01] could not register the chunk generator codec {}: {}",
                    ID, t.toString());
        }
    }

    /**
     * @param biomeSource the dimension's biome source; the terrain is a constant, but
     *                    {@code ChunkGenerator} requires one (G01 uses {@code minecraft:desert})
     */
    public G01Generator(BiomeSource biomeSource) {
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
     * Writes the pattern: Y 0..127 of every 16×16 column, exactly the original {@code fillFromNoise}
     * (26.3 folded {@code buildSurface}/{@code buildSurfaceAndBedrock} into this pass).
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

        for (int localX = 0; localX < 16; localX++) {
            int x = x0 + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = z0 + localZ;
                for (int y = MIN_Y; y < G01Checkerboard.PATTERN_HEIGHT; y++) {
                    BlockState state = blockAt(x, y, z);
                    chunk.setBlockState(pos.set(x, y, z), state, 0);
                    oceanFloor.update(localX, y, localZ, state);
                    worldSurface.update(localX, y, localZ, state);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The 1.16 {@code applyBiomeDecoration}: G01 has no features (its biome is a plain desert). */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    /** G01 has no structures in the original; a flat structure state keeps vanilla's search empty. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    /**
     * The y of the first free block above the pattern (128), derived from {@link #blockAt} so the
     * heightmap can never disagree with the generated blocks.
     *
     * <p>The original returned the constant 100; that number was a spawn hint, not a measurement.
     */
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

    /** The full column (26.3's replacement for {@code EmptyBlockGetter}). */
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
        text.add("Infinity G01 checkerboard (8 families x 16 colours, Y "
                + MIN_Y + ".." + (G01Checkerboard.PATTERN_HEIGHT - 1) + ")");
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

    /** The 1.16 {@code getSpawnHeight()}, clamped into the world (26.3 asks before chunks exist). */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        int min = heightAccessor.getMinY() + 1;
        int max = heightAccessor.getMinY() + heightAccessor.getHeight() - 2;
        return Math.max(min, Math.min(max, ORIGINAL_SPAWN_HEIGHT));
    }

    // ---------------------------------------------------------------------------------------
    // The pattern
    // ---------------------------------------------------------------------------------------

    /**
     * The block at a world position: {@link G01Checkerboard}'s family/colour indices into
     * {@link ColoredBlocks#GROUPS}, air above Y=127 and below Y=0.
     */
    public BlockState blockAt(int x, int y, int z) {
        if (!G01Checkerboard.inside(y)) {
            return Blocks.AIR.defaultBlockState();
        }
        int family = G01Checkerboard.familyIndex(x >> 4, y, z >> 4);
        int colour = G01Checkerboard.colourIndex(x, y, z);
        return Palette.state(family, colour);
    }

    /**
     * The 8×16 palette, resolved on first use.
     *
     * <p>Lazy on purpose: {@link ColoredBlocks} touches the block registry, and the pure-logic unit
     * test must be able to load {@link G01Checkerboard} without a Minecraft bootstrap.
     */
    private static final class Palette {

        private static final BlockState[][] STATES = build();

        private Palette() {}

        static BlockState state(int family, int colour) {
            return STATES[family][colour];
        }

        private static BlockState[][] build() {
            BlockState[][] states = new BlockState[G01Checkerboard.FAMILY_COUNT][];
            for (int family = 0; family < G01Checkerboard.FAMILY_COUNT; family++) {
                List<Block> blocks = ColoredBlocks.GROUPS.get(family);
                BlockState[] familyStates = new BlockState[ColoredBlocks.GROUPS.get(family).size()];
                for (int colour = 0; colour < familyStates.length; colour++) {
                    familyStates[colour] = blocks.get(colour).defaultBlockState();
                }
                states[family] = familyStates;
            }
            return states;
        }
    }

    @Override
    public String toString() {
        return "G01Generator[checkerboard, minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
