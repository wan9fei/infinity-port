package net.jhjack.infinity.world.special.g25;

import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * 20w14inf's {@code G25} — {@code /warp wall} (id {@link SpecialDimensionIds#G25}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G25 extends NormalDimension {
 *     // ordinary overworld terrain and DimensionType; the twist is the wall plus a colour filter
 *     Vector3f getExtraTint(BlockState state, BlockPos pos)  { return getHalfColor(pos); }
 *     &lt;T extends LivingEntity&gt; Vector3f getEntityExtraTint(T e) { return getHalfColor(e.blockPosition()); }
 *     static class Generator extends OverworldLevelSource { ... wall at x = 0, door at (0, surface, 0) ... }
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: the <b>real</b> overworld generator
 *       ({@link SpecialDimensionSettings#overworldGenerator}) — the original is a
 *       {@code NormalDimension}, i.e. the level's own overworld generator provider, so the dimension
 *       has real hills, rivers, oceans, trees, villages and overworld water colour. The wall and the
 *       iron door are painted by {@link G25WallPass} from {@link #decorate}, the tail of
 *       {@code ChunkGenerator#applyBiomeDecoration}, exactly like the original's
 *       {@code super.applyBiomeDecoration(region); ...wall...}.</li>
 *   <li><b>DimensionType</b>: {@link SpecialDimensionSettings#normalType} — the original is a
 *       {@code NormalDimension}, i.e. the overworld type (26.3 minY/height, normal fog, ambient 0).</li>
 *   <li><b>Biomes</b>: {@link #usesGeneratedBiomes()} is {@code false} — the multi-noise source of the
 *       overworld generator provides the vanilla biome distribution, not the {@code _generated} ones.</li>
 *   <li><b>Colour halves</b>: client-side per-block/per-entity tints (this batch's own mixins in
 *       {@code net.jhjack.infinity.mixin.batche}, using {@link G25WallPlan#tintFor(int)}). The server
 *       only owns the wall and the door.</li>
 *   <li><b>Spawn</b>: {@code (2, surface + 1, 0)} — two blocks east of the door, on the surface
 *       calculated from the very generator the level will use (see {@link #estimateSpawnY}), because
 *       the {@code x = 0} column is bedrock up to the build limit and the generic {@code SpawnFinder}
 *       would therefore drop the visitor on top of the wall.</li>
 * </ul>
 *
 * <p>Registered by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()} under the
 * fixed class name {@code net.jhjack.infinity.world.special.g25.G25Dimension}.
 */
public final class G25Dimension implements SpecialDimension {

    /** Fallback arrival height when the generator cannot be sampled (tests, broken registry). */
    public static final int FALLBACK_SPAWN_Y = 64;

    private static final G25Dimension INSTANCE = new G25Dimension();

    /** The arrival y of the current level; written once by {@link #createGenerator}. */
    private volatile int spawnY = FALLBACK_SPAWN_Y;

    private G25Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G25Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G25;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G25);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    /**
     * The real overworld generator. The {@code biomeSource} handed over by
     * {@code DimensionManager} is the fixed placeholder of a dimension without generated biomes and is
     * ignored: the overworld generator builds the vanilla multi-noise source itself.
     */
    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        ChunkGenerator generator = SpecialDimensionSettings.overworldGenerator(server);
        // Cached for spawn(): the arrival height has to be known before the level exists.
        this.spawnY = estimateSpawnY(server, generator);
        return generator;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public void decorate(WorldGenLevel level, ChunkAccess chunk) {
        G25WallPass.apply(level, chunk);
    }

    @Override
    public BlockPos spawn() {
        return new BlockPos(G25WallPlan.SPAWN_X, spawnY, G25WallPlan.SPAWN_Z);
    }

    /** The arrival height cached from the last {@link #createGenerator} call (tests). */
    int spawnY() {
        return spawnY;
    }

    /**
     * The arrival y, sampled from the generator the level is built with.
     *
     * <p>There is no level yet at this point, so the height cannot come from a chunk. Instead this
     * builds the same {@link RandomState} the level's chunk source will use — 26.3's
     * {@code ChunkMap} creates it as {@code RandomState.create(NOISE, level.getSeed(), settings)}
     * and the level seed is the world seed (see {@link #worldSeed}) — and asks
     * the generator for the base column of each candidate ({@link G25WallPlan#spawnCandidates()}).
     *
     * <p>The first dry candidate wins; if there is no dry land nearby the first candidate is used as
     * is, so the visitor may arrive swimming, which is still better than arriving on the wall top.
     */
    /**
     * The seed the level's {@code ChunkMap} uses for its {@link RandomState}: 26.3's
     * {@code ServerLevel#getSeed()} returns the world generation seed (not the per-dimension
     * {@code spec.generatorSeed()}, which only seeds the level's biome manager).
     */
    static long worldSeed(MinecraftServer server) {
        return server.getWorldGenSettings().options().seed();
    }

    private static int estimateSpawnY(MinecraftServer server, ChunkGenerator generator) {
        try {
            RegistryAccess access = server.registryAccess();
            Holder<NoiseGeneratorSettings> settings = access.lookupOrThrow(Registries.NOISE_SETTINGS)
                    .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
            RandomState randomState = RandomState.create(access.lookupOrThrow(Registries.NOISE),
                    worldSeed(server), settings.value());
            LevelHeightAccessor heights =
                    LevelHeightAccessor.create(generator.getMinY(), generator.getGenDepth());
            int seaLevel = generator.getSeaLevel();

            int fallback = Integer.MIN_VALUE;
            for (BlockPos column : G25WallPlan.spawnCandidates()) {
                int surface = surfaceY(generator, randomState, heights, column.getX(), column.getZ());
                if (fallback == Integer.MIN_VALUE) {
                    fallback = surface;
                }
                if (G25WallPlan.isDryColumn(surface + 1, seaLevel)) {
                    return G25WallPlan.spawnY(surface);
                }
            }
            if (fallback == Integer.MIN_VALUE || fallback < generator.getMinY()) {
                // Every candidate is air (or there are none): arrive at the sea level and let the
                // terrain decide whether that is water.
                fallback = seaLevel;
            }
            InfinityMod.LOGGER.info("[g25] no dry arrival candidate found (sea level {}); using y={}",
                    seaLevel, fallback + 1);
            return G25WallPlan.spawnY(fallback);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g25] could not sample the overworld generator for the arrival "
                    + "height; using y={} ({})", FALLBACK_SPAWN_Y, t.toString());
            return FALLBACK_SPAWN_Y;
        }
    }

    /** The topmost non-air block y of a column, sampled from the generator without a level. */
    private static int surfaceY(ChunkGenerator generator, RandomState randomState,
                                LevelHeightAccessor heights, int x, int z) {
        NoiseColumn column = generator.getBaseColumn(x, z, heights, randomState);
        for (int y = heights.getMaxY(); y >= heights.getMinY(); y--) {
            BlockState state = column.getBlock(y);
            if (state != null && !state.isAir()) {
                return y;
            }
        }
        return heights.getMinY() - 1;
    }
}
