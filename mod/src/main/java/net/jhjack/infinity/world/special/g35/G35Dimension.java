package net.jhjack.infinity.world.special.g35;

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
 * 20w14inf's {@code G35} — {@code /warp rooms} (id {@link SpecialDimensionIds#G35}).
 *
 * <p>A {@code NormalDimension}: the ordinary overworld, with a brick room grid built on top of it by
 * {@link G35RoomsPass} (brick ceiling at the build limit, brick walls on every 64-block chunk line,
 * oak doors + wall torches at the middle of every room edge, one-block ceiling skylight per room).
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: the <b>real</b> overworld generator
 *       ({@link SpecialDimensionSettings#overworldGenerator}) — the rooms are built on genuine
 *       overworld hills, oceans and trees, not on a stone/water approximation.</li>
 *   <li><b>Pass</b>: {@link G35RoomsPass} from {@link #decorate}, the tail of
 *       {@code ChunkGenerator#applyBiomeDecoration} (the original's
 *       {@code super.applyBiomeDecoration(region); ...rooms...}).</li>
 *   <li><b>Biomes</b>: {@link #usesGeneratedBiomes()} is {@code false}; the overworld generator brings
 *       the vanilla multi-noise biomes.</li>
 *   <li><b>DimensionType</b>: {@link SpecialDimensionSettings#normalType}.</li>
 * </ul>
 *
 * <h2>Spawn</h2>
 * The 20w14 class does not override {@code getSpawnHeight}, so 1.16 would put the player on top of the
 * brick ceiling. The port arrives <b>inside the first room</b> instead, at the room's centre column
 * ({@code (32, surface + 1, 32)}, {@link G35Grid#roomCenter}) — the ceiling makes a {@code SpawnFinder}
 * search report the roof as the highest standable block, which would strand the player above it. The
 * surface comes from the generator the level is built with, sampled before the level exists
 * ({@link #estimateSpawnY}); a 3×3 brick pad is laid under the arrival point so a room centre over
 * water or a cave still has a floor.
 */
public final class G35Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light (the overworld's). */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    /** Fallback arrival height when the generator cannot be sampled (tests, broken registry). */
    public static final int FALLBACK_SPAWN_Y = 65;

    private static final G35Dimension INSTANCE = new G35Dimension();

    /** The arrival y of the current level; written once by {@link #createGenerator}. */
    private volatile int spawnY = FALLBACK_SPAWN_Y;

    private G35Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    public static G35Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G35;
    }

    @Override
    public String name() {
        return "rooms";
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        ChunkGenerator generator = SpecialDimensionSettings.overworldGenerator(server);
        // Cached for spawn(): the room centre's surface has to be known before the level exists.
        this.spawnY = estimateSpawnY(server, generator);
        return generator;
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public void decorate(WorldGenLevel level, ChunkAccess chunk) {
        G35RoomsPass.apply(level, chunk);
    }

    /**
     * The centre of the first room, on top of the terrain.
     *
     * <p>Room 0,0 spans blocks 1..63 (the walls are on the 64-block lines 0 and 64), so
     * {@code (32, 32)} is guaranteed to be inside it and at least 32 blocks from any wall.
     */
    @Override
    public BlockPos spawn() {
        BlockPos centre = G35Grid.roomCenter(0, 0);
        return new BlockPos(centre.getX(), spawnY, centre.getZ());
    }

    /**
     * A brick pad under the arrival point.
     *
     * <p>Two reasons: the room centre is in chunk (2,2), not the chunk (0,0) that
     * {@code /infinity goto} force-loads, and {@code DimensionManager} places the pad with
     * {@code setBlockAndUpdate} at level-build time, which generates that chunk before the player can
     * arrive; and bricks are the room's own material, so the pad disappears into the floor.
     */
    @Override
    public boolean platformAtSpawn() {
        return true;
    }

    @Override
    public BlockState platformBlock() {
        return Blocks.BRICKS.defaultBlockState();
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
     * The surface y of the room centre, sampled from the generator the level is built with.
     *
     * <p>Same technique as {@code G25Dimension#estimateSpawnY}: build the {@link RandomState} the
     * level's chunk source will use ({@code RandomState.create(NOISE, level.getSeed(), settings)} with
     * the world generation seed, see {@link #worldSeed}) and ask the generator for the column.
     */
    private static int estimateSpawnY(MinecraftServer server, ChunkGenerator generator) {
        BlockPos centre = G35Grid.roomCenter(0, 0);
        try {
            RegistryAccess access = server.registryAccess();
            Holder<NoiseGeneratorSettings> settings = access.lookupOrThrow(Registries.NOISE_SETTINGS)
                    .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
            RandomState randomState = RandomState.create(access.lookupOrThrow(Registries.NOISE),
                    worldSeed(server), settings.value());
            LevelHeightAccessor heights =
                    LevelHeightAccessor.create(generator.getMinY(), generator.getGenDepth());
            NoiseColumn column = generator.getBaseColumn(centre.getX(), centre.getZ(), heights,
                    randomState);
            for (int y = heights.getMaxY(); y >= heights.getMinY(); y--) {
                BlockState state = column.getBlock(y);
                if (state != null && !state.isAir()) {
                    return Math.min(y + 1, heights.getMaxY() - 2);
                }
            }
            return FALLBACK_SPAWN_Y;
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g35] could not sample the overworld generator for the arrival "
                    + "height; using y={} ({})", FALLBACK_SPAWN_Y, t.toString());
            return FALLBACK_SPAWN_Y;
        }
    }
}
