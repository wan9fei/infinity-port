package net.jhjack.infinity.world.special;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.shape.ColoredBlocks;
import net.jhjack.infinity.worldgen.shape.ShapeFeature;
import net.jhjack.infinity.worldgen.shape.ShapeMaterial;
import net.jhjack.infinity.worldgen.shape.ShapeMetric;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Block;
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
 * The chunk generator of 20w14inf's {@code G06} ({@code /warp shapes}, id
 * {@link SpecialDimensionIds#G06_SHAPES}): an <b>empty</b> world in which every chunk gets one
 * coloured solid — sphere, octahedron or cube — at a random position.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G06.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void buildSurfaceAndBedrock(..) { }        // nothing
 *     void fillFromNoise(..) { }                 // nothing  -&gt; the world is void
 *     void applyCarvers(..) { }
 *     int  getSpawnHeight() { return 30; }
 *     int  getBaseHeight(..) { return 0; }
 *     BlockGetter getBaseColumn(..) { return EmptyBlockGetter.INSTANCE; }
 * }
 * </pre>
 * and its biome {@code G06.ShapesBiome} registers a single {@code RANDOM_SELECTOR} feature on step
 * {@code SURFACE_STRUCTURES} with decorator {@code CHANCE_RANGE(1.0F, 16, 16, 128)}: once per chunk,
 * x/z uniform inside the chunk, {@code y = 16 + nextInt(112)}, then one of 152 equal-weight shapes.
 *
 * <h2>26.3 mapping</h2>
 * 26.3 has no per-dimension feature lists, but {@link ChunkGenerator#applyBiomeDecoration} is still
 * the decoration hook ({@code ChunkStatusTasks.generateFeatures} calls it), so this generator simply
 * places the shape itself instead of registering 152 {@code PlacedFeature}s into a data pack. That
 * keeps the shape geometries in {@link ShapeFeature} — the same class the random dimensions of M4b
 * use — and keeps the generator free of dynamic registry entries.
 *
 * <p><b>No {@code super.applyBiomeDecoration}:</b> the biome source is a placeholder until M4a
 * registers {@code infinity:shapes} ({@code TODO(M4a)}), and running the plains biome's vanilla
 * features would grow trees on a void world. G06 also has no structures in the original, so
 * {@link #createState} returns an empty structure state.
 *
 * <h2>Determinism</h2>
 * The 152-entry table is a constant ({@link G06ShapePlan#shared()}); the per-chunk RNG is
 * {@code RandomSource.create(chunkSeed)} with the chunk coordinates mixed with {@code 0x12461}, so a
 * chunk always produces the same shape regardless of generation order, session or world seed.
 */
public final class G06ShapesGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g06_shapes");

    /** Only the biome source is needed to rebuild the generator; the shape table is a constant. */
    public static final MapCodec<G06ShapesGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G06ShapesGenerator::new));

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 30;
    /** The 1.16 world height of this dimension: {@code minY = 0}, depth 256. */
    public static final int MIN_Y = 0;
    public static final int GEN_DEPTH = 256;
    /** Void world: the original {@code getSeaLevel} of a {@code NoneGeneratorSettings} chunk generator. */
    public static final int SEA_LEVEL = 0;

    /** {@code CHANCE_RANGE(1.0F, 16, 16, 128)}: {@code y = 16 + nextInt(112)} -&gt; 16..127. */
    public static final int SHAPE_Y_MIN = 16;
    public static final int SHAPE_Y_LIMIT = 128;

    /** Salt of the per-chunk RNG; the original chunk RNG is world seeded, this keeps it per-chunk. */
    public static final long CHUNK_SALT = 0x12461L;

    /** 1.16 {@code WorldgenRandom.setBaseChunkSeed} multipliers, reused so chunk seeds stay familiar. */
    private static final long CHUNK_SEED_X = 341873128712L;
    private static final long CHUNK_SEED_Z = 132897987541L;

    private final G06ShapePlan plan;

    /**
     * @param biomeSource the dimension's biome source; the generator never reads it (the terrain is
     *                    void) but {@code ChunkGenerator} requires one
     */
    public G06ShapesGenerator(BiomeSource biomeSource) {
        super(biomeSource);
        this.plan = G06ShapePlan.shared();
    }

    /**
     * Convenience factory: wraps the placeholder {@code minecraft:plains} biome.
     *
     * <p>{@code TODO(M4a)}: once {@code DimensionManager} can register an {@code infinity:shapes}
     * biome, pass a {@code FixedBiomeSource} of that biome instead; only the biome effects
     * (water/fog colour, {@code ambientMood LEGACY_CAVE}) are wrong until then, the shapes are not.
     *
     * @param biomeLookup the server's biome registry (26.3 has no static {@code BuiltInRegistries.BIOME})
     */
    public static G06ShapesGenerator withPlaceholderBiome(HolderGetter<Biome> biomeLookup) {
        return new G06ShapesGenerator(new FixedBiomeSource(biomeLookup.getOrThrow(Biomes.PLAINS)));
    }

    /** Registers the codec, so the level stem can round-trip through {@code ChunkGenerator.CODEC}. */
    public static void register() {
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
        InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})",
                ID, "G06 shapes");
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * Void terrain: the original {@code fillFromNoise} and {@code buildSurfaceAndBedrock} are empty,
     * and a fresh {@code ProtoChunk} already consists of air, so there is literally nothing to write.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        return CompletableFuture.completedFuture(chunk);
    }

    /**
     * The decoration hook: one shape per chunk.
     *
     * <p>Deliberately does not call {@code super} — see the class comment ({@code TODO(M4a)} biome).
     */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        placeShapes(level, chunk);
    }

    /**
     * Places the chunk's single shape.
     *
     * @return 1 when a shape was placed (the original decorator has {@code chance = 1.0}, so this is
     *         always 1 outside the debug void-terrain switch); kept as an int so callers can log it
     */
    public int placeShapes(WorldGenLevel level, ChunkAccess chunk) {
        ChunkPos chunkPos = chunk.getPos();
        RandomSource random = RandomSource.create(chunkSeed(chunkPos.x(), chunkPos.z()));

        // 1.16 ChanceRangeDecorator.place: the chance roll always passes (chance = 1.0F), but it does
        // consume one nextFloat and is therefore part of the stream.
        if (random.nextFloat() >= 1.0F) {
            return 0;
        }
        int x = chunkPos.getMinBlockX() + random.nextInt(16);
        int z = chunkPos.getMinBlockZ() + random.nextInt(16);
        int y = SHAPE_Y_MIN + random.nextInt(SHAPE_Y_LIMIT - SHAPE_Y_MIN);

        // RANDOM_SELECTOR: 152 equal-weight entries.
        G06ShapePlan.Shape shape = plan.at(random.nextInt(G06ShapePlan.TOTAL));
        ShapeFeature.place(level, random, new BlockPos(x, y, z), materialFor(shape),
                ShapeMetric.values()[shape.metric()], shape.radiusMin(), shape.radiusMax());
        int placements = LOGGED.incrementAndGet();
        if (placements <= 12) {
            InfinityMod.LOGGER.info("[g06] shape #{} family={} rainbow={} metric={} at ({},{},{})",
                    shape.index(), shape.family(), shape.rainbow(), ShapeMetric.values()[shape.metric()],
                    x, y, z);
        } else {
            InfinityMod.LOGGER.debug("[g06] shape #{} family={} rainbow={} metric={} at ({},{},{})",
                    shape.index(), shape.family(), shape.rainbow(), ShapeMetric.values()[shape.metric()],
                    x, y, z);
        }
        return 1;
    }

    /** Bounded INFO diagnostics for the first placements of a session (M5b-style evidence). */
    private static final java.util.concurrent.atomic.AtomicInteger LOGGED =
            new java.util.concurrent.atomic.AtomicInteger();

    /** The 1.16 {@code getSpawnHeight()}. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns 0: there is no terrain to measure. */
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
        text.add("Infinity G06 shapes (void, " + G06ShapePlan.TOTAL + " shapes from Random("
                + G06ShapePlan.SEED + "))");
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

    /** G06 has no structures in the original; flat state with an empty structure stream. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /**
     * The per-chunk RNG seed.
     *
     * <p>1.16 seeds the decoration RNG from the level seed <i>and</i> the chunk position; G06's shape
     * sequence is a world constant, so only the position (mixed with {@link #CHUNK_SALT}) is used. Two
     * chunks never share a stream, and the same chunk always yields the same shape.
     */
    public static long chunkSeed(int chunkX, int chunkZ) {
        return (chunkX * CHUNK_SEED_X + chunkZ * CHUNK_SEED_Z) ^ CHUNK_SALT;
    }

    /** Maps the plan entry onto the M4b block palette. */
    private static ShapeMaterial materialFor(G06ShapePlan.Shape shape) {
        if (shape.rainbow()) {
            return Materials.RAINBOW.get(shape.family());
        }
        List<Block> family = ColoredBlocks.GROUPS.get(shape.family());
        return new ShapeMaterial.Constant(family.get(shape.colour()).defaultBlockState());
    }

    /**
     * Lazily built rainbow materials: one {@code RainbowBlockProvider} per colour family, exactly the
     * eight the original creates in phase 2.
     */
    private static final class Materials {
        private static final List<ShapeMaterial> RAINBOW = buildRainbow();

        private Materials() {}

        private static List<ShapeMaterial> buildRainbow() {
            List<ShapeMaterial> materials = new ArrayList<>(ColoredBlocks.GROUPS.size());
            for (List<Block> family : ColoredBlocks.GROUPS) {
                List<BlockState> states = new ArrayList<>(family.size());
                for (Block block : family) {
                    states.add(block.defaultBlockState());
                }
                materials.add(new ShapeMaterial.Rainbow(states));
            }
            return List.copyOf(materials);
        }
    }

    /** The shape table this generator places from. */
    public G06ShapePlan plan() {
        return plan;
    }

    @Override
    public String toString() {
        return "G06ShapesGenerator[void, shapes=" + plan.size() + ", minY=" + MIN_Y
                + ", depth=" + GEN_DEPTH + "]";
    }
}
