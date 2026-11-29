package net.jhjack.infinity.world.special.g37;

import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.jhjack.infinity.world.special.SpecialDimensions;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * 20w14inf's {@code G37} — {@code /warp pillars} (id {@link SpecialDimensionIds#G37}).
 *
 * <p>A {@code NormalDimension} with overworld terrain and one obsidian cylinder per ten chunks,
 * spanning the whole build height with a 3-block air ring around it ({@link G37PillarsPass}).
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: the <b>real</b> overworld generator
 *       ({@link SpecialDimensionSettings#overworldGenerator}) — the pillars punch through genuine
 *       overworld terrain.</li>
 *   <li><b>Pass</b>: {@link G37PillarsPass} from {@link #decorate}, the tail of
 *       {@code ChunkGenerator#applyBiomeDecoration} (the original's
 *       {@code super.applyBiomeDecoration(region); ...pillars...}).</li>
 *   <li><b>Biomes</b>: {@link #usesGeneratedBiomes()} is {@code false}; vanilla multi-noise biomes.</li>
 *   <li><b>DimensionType</b>: {@link SpecialDimensionSettings#normalType}.</li>
 * </ul>
 *
 * <h2>Spawn</h2>
 * The 20w14 class does not override {@code getSpawnHeight}, so 1.16 could land the player on top of a
 * pillar occupying the spawn chunk. The port always arrives in the centre column of chunk (0,0), which
 * no pillar core can ever cover: a pillar is a "pixel circle" of squared radius {@code k² + 1 ≤ 101},
 * i.e. at most 10.05 blocks, while the chunk centre is 11.31 blocks from every chunk corner a pillar
 * can stand on. The <i>air ring</i> (up to {@code (k+3)² + 1 = 170}, 13.04 blocks) can reach that
 * column, which is why a 3×3 obsidian pad is laid under the arrival point whenever any of the four
 * chunks around the spawn point carries a pillar ({@link G37Pillars#chunkCentreIsClear}).
 */
public final class G37Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light (the overworld's). */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    /** Block offset of the spawn column inside chunk (0,0): the chunk centre. */
    public static final int SPAWN_OFFSET = 8;

    /** Fallback arrival height when the generator cannot be sampled (tests, broken registry). */
    public static final int FALLBACK_SPAWN_Y = 65;

    private static final G37Dimension INSTANCE = new G37Dimension();

    /** The arrival y of the current level; written once by {@link #createGenerator}. */
    private volatile int spawnY = FALLBACK_SPAWN_Y;

    private G37Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    public static G37Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G37;
    }

    @Override
    public String name() {
        return "pillars";
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        ChunkGenerator generator = SpecialDimensionSettings.overworldGenerator(server);
        // Cached for spawn(): the centre column's surface has to be known before the level exists.
        this.spawnY = estimateSpawnY(server, generator);
        return generator;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public void decorate(WorldGenLevel level, ChunkAccess chunk) {
        G37PillarsPass.apply(level, chunk);
    }

    /** The centre of chunk (0,0), on top of the terrain (or the sea). */
    @Override
    public BlockPos spawn() {
        return new BlockPos(SPAWN_OFFSET, spawnY, SPAWN_OFFSET);
    }

    /**
     * A pad only when a pillar (of this chunk or of one of its three east/south neighbours) may have
     * cleared the spawn column; otherwise the player stands on the terrain like any overworld spawn.
     */
    @Override
    public boolean platformAtSpawn() {
        return !G37Pillars.chunkCentreIsClear(0, 0);
    }

    /** The pillar's own material, so a pad reads as part of the world. */
    @Override
    public BlockState platformBlock() {
        return Blocks.OBSIDIAN.defaultBlockState();
    }

    /** The arrival height cached from the last {@link #createGenerator} call (tests). */
    int spawnY() {
        return spawnY;
    }

    /**
     * The seed the level's {@code ChunkMap} uses for its {@link RandomState}: 26.3's
     * {@code ServerLevel#getSeed()} returns the world generation seed (not the per-dimension
     * {@code spec.generatorSeed()}, which only seeds the level's biome manager).
     */
    static long worldSeed(MinecraftServer server) {
        return server.getWorldGenSettings().options().seed();
    }

    /**
     * The surface y of the spawn column, sampled from the generator the level is built with.
     *
     * <p>Same technique as {@code G25Dimension#estimateSpawnY} (the level's {@code RandomState} seed is
     * the world generation seed, see {@link #worldSeed}). Two cases are handled explicitly: a
     * column cleared by an air ring samples as all-air and falls back to the sea level (the 3×3 pad
     * then provides the floor), and a column buried in a pillar would sample at the build limit, so the
     * arrival y is clamped two blocks below it.
     */
    private static int estimateSpawnY(MinecraftServer server, ChunkGenerator generator) {
        try {
            RegistryAccess access = server.registryAccess();
            Holder<NoiseGeneratorSettings> settings = access.lookupOrThrow(Registries.NOISE_SETTINGS)
                    .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
            RandomState randomState = RandomState.create(access.lookupOrThrow(Registries.NOISE),
                    worldSeed(server), settings.value());
            LevelHeightAccessor heights =
                    LevelHeightAccessor.create(generator.getMinY(), generator.getGenDepth());
            NoiseColumn column = generator.getBaseColumn(SPAWN_OFFSET, SPAWN_OFFSET, heights,
                    randomState);
            for (int y = heights.getMaxY(); y >= heights.getMinY(); y--) {
                BlockState state = column.getBlock(y);
                if (state != null && !state.isAir()) {
                    return Math.min(y + 1, heights.getMaxY() - 2);
                }
            }
            // Air ring (or void): arrive at the sea level, on the pad placed by platformAtSpawn().
            return Math.min(generator.getSeaLevel() + 1, heights.getMaxY() - 2);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g37] could not sample the overworld generator for the arrival "
                    + "height; using y={} ({})", FALLBACK_SPAWN_Y, t.toString());
            return FALLBACK_SPAWN_Y;
        }
    }
}
