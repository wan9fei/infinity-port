package net.jhjack.infinity.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.world.special.HolesPass;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.WorldGenRegion;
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
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of one 20w14infinity dimension: a {@link GeneratorSpec} (sea level, ground
 * block, liquid block) plus the dimension's generator <i>type</i>.
 *
 * <h2>The three modes</h2>
 * <table>
 *   <caption>terrain shape per generator type</caption>
 *   <tr><th>type</th><th>1.16 original</th><th>terrain</th><th>liquid</th></tr>
 *   <tr><td>0 {@code SURFACE}</td><td>{@code OverworldGeneratorSettings}</td>
 *       <td>2D height noise around the sea level</td><td>fills {@code height+1..seaLevel}</td></tr>
 *   <tr><td>1 {@code CAVES}</td><td>{@code NetherGeneratorSettings}</td>
 *       <td>solid to y=126 with a bedrock roof, 3D noise carved caves</td>
 *       <td>sea below y=31</td></tr>
 *   <tr><td>2 {@code FLOATING}</td><td>{@code TheEndGeneratorSettings}</td>
 *       <td>3D noise islands</td><td>none</td></tr>
 * </table>
 *
 * <p><b>Not a 1.16 reproduction.</b> The original used {@code PerlinNoise}/{@code OctavePerlinNoise}
 * with the dimension RNG; per the M2a-2 brief (搂6) only the <i>look and feel</i> is reproduced, from
 * {@link InfinityNoise}. Sea level, ground block and liquid block however are the golden values of
 * {@link GeneratorSpec}, so a dimension still looks "like its id".
 *
 * <h2>Heights</h2>
 * {@code getMinY() = -64} and {@code getGenDepth() = 384} match the {@code DimensionType} built by
 * {@code DimensionTypeFactory} (26.3 requires the generator and the type to agree, otherwise
 * {@code ChunkMap} clamps or crashes).
 */
public final class InfinityChunkGenerator extends ChunkGenerator {

    /** Registered name of this generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "infinity");

    public static final MapCodec<InfinityChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.biomeSource),
                    Codec.LONG.fieldOf("seed").forGetter(generator -> generator.seed),
                    Codec.INT.fieldOf("type").forGetter(generator -> generator.type),
                    Codec.INT.fieldOf("sea_level").forGetter(generator -> generator.seaLevel),
                    Codec.STRING.fieldOf("ground").forGetter(generator -> generator.ground117),
                    Codec.STRING.fieldOf("liquid").forGetter(generator -> generator.liquid117),
                    Codec.BOOL.fieldOf("liquid_fluid").forGetter(generator -> generator.liquidIsFluid),
                    Codec.INT.optionalFieldOf("structure_seed", 0)
                            .forGetter(generator -> generator.structureSeed),
                    Codec.BOOL.optionalFieldOf("holes", false)
                            .forGetter(generator -> generator.holes)
            ).apply(instance, InfinityChunkGenerator::new)
    );

    /** 20w14 {@code OverworldGeneratorSettings}. */
    public static final int TYPE_SURFACE = DimensionSpec.GENERATOR_SURFACE;
    /** 20w14 {@code NetherGeneratorSettings}. */
    public static final int TYPE_CAVES = DimensionSpec.GENERATOR_CAVES;
    /** 20w14 {@code TheEndGeneratorSettings}. */
    public static final int TYPE_FLOATING = DimensionSpec.GENERATOR_FLOATING;

    /** World bottom shared with the overworld {@code DimensionType}. */
    public static final int MIN_Y = -64;
    /** World height shared with the overworld {@code DimensionType}. */
    public static final int GEN_DEPTH = 384;
    /** Top of the solid mass of a {@link #TYPE_CAVES} dimension (bedrock roof, nether style). */
    public static final int CAVES_ROOF_Y = 127;
    /** Lava sea top of a {@link #TYPE_CAVES} dimension. */
    public static final int CAVES_LAVA_Y = 31;

    /** 2D continental frequency of the surface height noise. */
    private static final double SURFACE_CONTINENT_FREQUENCY = 0.01;
    /** 2D hill frequency of the surface height noise. */
    private static final double SURFACE_HILL_FREQUENCY = 0.05;
    /** 3D cave frequency of the caves mode. */
    private static final double CAVES_FREQUENCY = 0.05;
    /** 3D island frequency of the floating mode. */
    private static final double FLOATING_FREQUENCY = 0.02;

    /** Cave carving threshold; higher = fewer caves. */
    private static final double CAVES_THRESHOLD = 0.55;
    /** Floating island threshold; higher = fewer islands. */
    private static final double FLOATING_THRESHOLD = 0.6;

    private final long seed;
    private final int type;
    private final int seaLevel;
    private final String ground117;
    private final String liquid117;
    private final boolean liquidIsFluid;
    /** Deterministic seed of this dimension's five-structure-set selection (M4c). */
    private final int structureSeed;

    /**
     * True for 20w14's {@code holes} dimension (G40): after the normal decoration, a per-chunk pass
     * punches 0–3 air shapes through the terrain (including water). See {@code HolesPass}.
     */
    private final boolean holes;

    private final InfinityNoise noise;

    /** Lazily resolved block states; resolving touches the registry, so not in the constructor. */
    private volatile BlockState groundState;
    private volatile BlockState liquidState;

    /**
     * @param biomeSource    the dimension's biome source (already bound to a registry)
     * @param seed           the spec's {@code generatorSeed}
     * @param type           0 surface / 1 caves / 2 floating
     * @param seaLevel       0..127 for surface, 63 otherwise (26.3 default for caves/floating)
     * @param ground117      1.16 ground block name ({@code warped_hyphae}, ...)
     * @param liquid117      1.16 "liquid" name; may be a <b>solid</b> block (1/5 branch)
     * @param liquidIsFluid  true only for {@code water}/{@code lava}
     */
    public InfinityChunkGenerator(BiomeSource biomeSource, long seed, int type, int seaLevel,
                                  String ground117, String liquid117, boolean liquidIsFluid) {
        this(biomeSource, seed, type, seaLevel, ground117, liquid117, liquidIsFluid, (int) seed);
    }

    /**
     * @param structureSeed seed of the {@link InfinityStructureSelection} draw; 20w14 uses the
     *                      biome-settings seed of the dimension spec
     */
    public InfinityChunkGenerator(BiomeSource biomeSource, long seed, int type, int seaLevel,
                                  String ground117, String liquid117, boolean liquidIsFluid,
                                  int structureSeed) {
        this(biomeSource, seed, type, seaLevel, ground117, liquid117, liquidIsFluid, structureSeed, false);
    }

    /**
     * @param holes 20w14 G40's post-decoration hole pass ({@code HolesPass}); {@code false} for every
     *              ordinary dimension
     */
    public InfinityChunkGenerator(BiomeSource biomeSource, long seed, int type, int seaLevel,
                                  String ground117, String liquid117, boolean liquidIsFluid,
                                  int structureSeed, boolean holes) {
        super(biomeSource, settingsGetter(biomeSource));
        this.seed = seed;
        this.structureSeed = structureSeed;
        this.holes = holes;
        this.type = type;
        this.seaLevel = seaLevel;
        this.ground117 = ground117;
        this.liquid117 = liquid117;
        this.liquidIsFluid = liquidIsFluid;
        this.noise = new InfinityNoise(seed);
    }

    /** Convenience constructor from the two pure-Java specs (the path used by DimensionManager). */
    public InfinityChunkGenerator(BiomeSource biomeSource, long seed, int type, GeneratorSpec spec) {
        this(biomeSource, seed, type, spec.seaLevel(), spec.groundBlock(), spec.liquidBlock(),
                spec.liquidIsFluid());
    }

    /** Convenience constructor that also carries the per-dimension structure-selection seed (M4c). */
    public InfinityChunkGenerator(BiomeSource biomeSource, long seed, int type, GeneratorSpec spec,
                                  int structureSeed) {
        this(biomeSource, seed, type, spec.seaLevel(), spec.groundBlock(), spec.liquidBlock(),
                spec.liquidIsFluid(), structureSeed);
    }

    /** Convenience constructor for the G40 {@code holes} dimension (ADR-014 / 20w14 G40). */
    public InfinityChunkGenerator(BiomeSource biomeSource, long seed, int type, GeneratorSpec spec,
                                  int structureSeed, boolean holes) {
        this(biomeSource, seed, type, spec.seaLevel(), spec.groundBlock(), spec.liquidBlock(),
                spec.liquidIsFluid(), structureSeed, holes);
    }

    /** Registers the codec so {@code ChunkGenerator.CODEC#byNameCodec} can resolve the level stem. */
    public static void register() {
        Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
        InfinityMod.LOGGER.info("[worldgen] registered chunk generator {}", ID);
    }

    /**
     * The per-biome generation settings getter handed to {@code ChunkGenerator}.
     *
     * <p>For an {@link InfinityBiomeSource} this returns the vanilla biome settings plus the
     * deterministic 20w14 random features of the biome id (including {@code SHAPE}s); any other
     * source keeps the vanilla behaviour.
     */
    private static java.util.function.Function<Holder<Biome>,
            net.minecraft.world.level.biome.BiomeGenerationSettings> settingsGetter(BiomeSource source) {
        if (source instanceof InfinityBiomeSource infinity) {
            return infinity::generationSettings;
        }
        return holder -> holder.value().getGenerationSettings();
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    /**
     * M4c: hand the <b>complete</b> {@code STRUCTURE_SET} registry to vanilla.
     *
     * <p>20w14 gives every generated biome its own 0–4 structure types, and M4a registers one
     * {@code Structure} per (biome × type) whose {@code biomes()} contains only that biome. 26.3's
     * {@code ChunkGeneratorStructureState#createForNormal} already filters the registry by "has any of
     * the dimension's biomes", and {@code ChunkGenerator#tryGenerateStructure} gates each chunk on
     * {@code structure.biomes()}, so no per-dimension filtering is needed — the biome gate does all of
     * the work and the vanilla sets stay available to vanilla biomes of the dimension.
     *
     * <p>{@code -Dinfinity.structures.legacy=true} restores the M4b stopgap
     * ({@link InfinityStructureSelection}), which filtered whole structure <i>sets</i> per dimension
     * and is only useful for A/B comparisons now.
     */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        if (InfinityStructureSelection.legacyEnabled()
                && structureSets instanceof HolderLookup.RegistryLookup<?>) {
            @SuppressWarnings("unchecked")
            HolderLookup.RegistryLookup<StructureSet> lookup =
                    (HolderLookup.RegistryLookup<StructureSet>) structureSets;
            HolderLookup<StructureSet> selected = InfinityStructureSelection.select(
                    lookup, getBiomeSource().possibleBiomes(), structureSeed);
            return super.createState(selected, randomState, legacyLevelSeed);
        }
        return super.createState(structureSets, randomState, legacyLevelSeed);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * G40's hole pass, applied <b>after</b> the normal decoration.
     *
     * <p>20w14's {@code G40.Generator.applyBiomeDecoration} calls {@code super} first and then places
     * 0–3 air shapes per chunk, which is why holes can cut through trees/structures and water. The
     * 26.3 port keeps the same order; the pass writes air directly through {@code HolesPass} (which
     * mirrors {@code ShapeFeature}'s geometry and material semantics).
     */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        super.applyBiomeDecoration(level, chunk, structureManager);
        if (this.holes) {
            int carved = HolesPass.carve(level, chunk, 0L);
            if (carved > 0) {
                if (HOLES_LOGGED.incrementAndGet() <= 12) {
                    InfinityMod.LOGGER.info("[g40] carved {} block(s) in chunk {}", carved, chunk.getPos());
                } else {
                    InfinityMod.LOGGER.debug("[g40] carved {} block(s) in chunk {}", carved, chunk.getPos());
                }
            }
        }
    }

    /** Bounded INFO diagnostics for G40's hole pass. */
    private static final java.util.concurrent.atomic.AtomicInteger HOLES_LOGGED =
            new java.util.concurrent.atomic.AtomicInteger();

    /** True for the G40 {@code holes} dimension. */
    public boolean holes() {
        return holes;
    }

    /**
     * Writes the whole column of every block of the chunk.
     *
     * <p>26.3 folded carving and surface building into this single pass (see the class comment of
     * {@code FlatLevelSource}), so there is no {@code fillFromNoise}/{@code buildSurface} pair any
     * more. Only non-air states are written: a fresh {@code ProtoChunk} is already air, and skipping
     * the air halves the {@code setBlockState} calls of the floating mode.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX();
        int z0 = chunk.getPos().getMinBlockZ();
        int minY = getMinY();

        // Same two heightmaps FlatLevelSource primes; feature placement and /infinity goto read them.
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int x = x0 + localX;
                int z = z0 + localZ;
                for (int y = minY; y < minY + getGenDepth(); y++) {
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

        // 20w14's overworld style carves caves (ADR-014). The noise caves are already part of
        // blockAt(); the carver-style tunnels are a per-chunk pass because they need a path, not a
        // field, and staying inside one chunk keeps generation order independent.
        if (type == TYPE_SURFACE) {
            int carved = SurfaceCaves.carveTunnels(chunk, seed, chunk.getPos().x(), chunk.getPos().z(),
                    minY, minY + getGenDepth(), this::surfaceHeight);
            if (carved > 0 && TUNNELS_LOGGED.incrementAndGet() <= 12) {
                InfinityMod.LOGGER.info("[caves] carved {} block(s) in chunk [{}, {}]",
                        carved, chunk.getPos().x(), chunk.getPos().z());
            }
        }

        return CompletableFuture.completedFuture(chunk);
    }

    /** Diagnostics cap for the carver-tunnel log line. */
    private static final java.util.concurrent.atomic.AtomicInteger TUNNELS_LOGGED =
            new java.util.concurrent.atomic.AtomicInteger();

    /**
     * The y of the first opaque block above the column, i.e. what the heightmaps ask for.
     *
     * <p>Scanned top-down with the same {@link #blockAt} the terrain uses, so the heightmap can never
     * disagree with the generated blocks (important for {@code /infinity goto} and for feature
     * placement above the surface).
     */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        int top = heightAccessor.getMinY() + heightAccessor.getHeight() - 1;
        for (int y = top; y >= heightAccessor.getMinY(); y--) {
            BlockState state = blockAt(x, y, z);
            if (type.isOpaque().test(state)) {
                return y + 1;
            }
        }
        return heightAccessor.getMinY();
    }

    /** The full column, for {@code ChunkGenerator#getBaseColumn} (structure placement / debug). */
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

    /** No vanilla mob spawning: 20w14 dimensions are empty until the player (and M4) puts life in. */
    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity " + typeName() + " seed=" + seed + " sea=" + seaLevel
                + " ground=" + BlockMapper.resolvedId(ground117)
                + (liquidIsFluid ? "" : " liquid=solid"));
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
        return seaLevel;
    }

    /**
     * Hint used before the first chunk exists (vanilla default is 64).
     *
     * <p>Clamped into the world so a surface dimension with {@code seaLevel = 0} still gets a valid
     * fallback y for {@link SpawnFinder}.
     */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        int wanted = seaLevel + 2;
        int min = heightAccessor.getMinY() + 1;
        int max = heightAccessor.getMinY() + heightAccessor.getHeight() - 2;
        return Math.max(min, Math.min(max, wanted));
    }

    // ---------------------------------------------------------------------------------------
    // Terrain
    // ---------------------------------------------------------------------------------------

    /**
     * The block at a world position, in all three modes.
     *
     * <p>Never returns {@code null}: "nothing here" is {@link Blocks#AIR}. This keeps
     * {@link #buildTerrain} and {@link #getBaseColumn} trivial and makes the column functions total.
     */
    public BlockState blockAt(int x, int y, int z) {
        return switch (type) {
            case TYPE_SURFACE -> surfaceBlock(x, y, z);
            case TYPE_CAVES -> cavesBlock(x, y, z);
            case TYPE_FLOATING -> floatingBlock(x, y, z);
            // Unknown type: behave like a surface dimension rather than crashing a saved world.
            default -> surfaceBlock(x, y, z);
        };
    }

    /**
     * {@code SURFACE}: {@code height = seaLevel + noise2(x*0.01, z*0.01)*24 + noise2(x*0.05,
     * z*0.05)*6}; ground up to that height, liquid from there to the sea level.
     */
    private BlockState surfaceBlock(int x, int y, int z) {
        int height = surfaceHeight(x, z);
        if (y == MIN_Y) {
            // Bedrock floor, so mining down cannot drop the player out of the world.
            return Blocks.BEDROCK.defaultBlockState();
        }
        if (y <= height) {
            if (SurfaceCaves.isNoiseCave(noise, x, y, z, height, MIN_Y)) {
                return Blocks.AIR.defaultBlockState();
            }
            return ground();
        }
        if (y <= seaLevel) {
            return liquid();
        }
        return Blocks.AIR.defaultBlockState();
    }

    /**
     * {@code CAVES}: solid to the bedrock roof at {@link #CAVES_ROOF_Y}, caves carved by
     * {@code noise3(x*0.05, y*0.05, z*0.05) > 0.55}, lava (or the dimension's "liquid") below
     * {@link #CAVES_LAVA_Y}.
     */
    private BlockState cavesBlock(int x, int y, int z) {
        if (y == MIN_Y) {
            return Blocks.BEDROCK.defaultBlockState();
        }
        if (y <= CAVES_LAVA_Y) {
            return liquid();
        }
        if (y == CAVES_ROOF_Y) {
            // Nether style bedrock roof: keeps the caves enclosed and the sky empty.
            return Blocks.BEDROCK.defaultBlockState();
        }
        if (y > CAVES_ROOF_Y) {
            return Blocks.AIR.defaultBlockState();
        }
        double carve = noise.noise3(x * CAVES_FREQUENCY, y * CAVES_FREQUENCY, z * CAVES_FREQUENCY);
        return carve > CAVES_THRESHOLD ? Blocks.AIR.defaultBlockState() : ground();
    }

    /** {@code FLOATING}: {@code noise3(x*0.02, y*0.02, z*0.02) > 0.6} is an island, everything else air. */
    private BlockState floatingBlock(int x, int y, int z) {
        double density = noise.noise3(x * FLOATING_FREQUENCY, y * FLOATING_FREQUENCY,
                z * FLOATING_FREQUENCY);
        return density > FLOATING_THRESHOLD ? ground() : Blocks.AIR.defaultBlockState();
    }

    /** The surface y of a {@code SURFACE} column (0 in the other modes, where it is meaningless). */
    public int surfaceHeight(int x, int z) {
        double continent = noise.noise2(x * SURFACE_CONTINENT_FREQUENCY, z * SURFACE_CONTINENT_FREQUENCY) * 24.0;
        double hills = noise.noise2(x * SURFACE_HILL_FREQUENCY, z * SURFACE_HILL_FREQUENCY) * 6.0;
        return (int) Math.floor(seaLevel + continent + hills);
    }

    // ---------------------------------------------------------------------------------------
    // Blocks
    // ---------------------------------------------------------------------------------------

    /** The dimension's ground block, resolved once. */
    public BlockState ground() {
        BlockState cached = groundState;
        if (cached == null) {
            cached = BlockMapper.resolve(ground117);
            groundState = cached;
        }
        return cached;
    }

    /**
     * The dimension's "liquid" block, resolved once.
     *
     * <p>May be a <b>solid</b> block ({@code liquidIsFluid == false}): 20w14's
     * {@code randomLiquidBlock} has a 1/5 solid branch, and the brief keeps it as "fill the sea with
     * that solid block" for M2a-2 rather than dropping the feature.
     */
    public BlockState liquid() {
        BlockState cached = liquidState;
        if (cached == null) {
            cached = BlockMapper.resolve(liquid117);
            liquidState = cached;
        }
        return cached;
    }

    // ---------------------------------------------------------------------------------------
    // Accessors (debug screen, /infinity info, SpawnFinder, tests)
    // ---------------------------------------------------------------------------------------

    public long seed() {
        return seed;
    }

    public int type() {
        return type;
    }

    public String typeName() {
        return switch (type) {
            case TYPE_SURFACE -> "SURFACE";
            case TYPE_CAVES -> "CAVES";
            case TYPE_FLOATING -> "FLOATING";
            default -> "UNKNOWN(" + type + ")";
        };
    }

    public String ground117() {
        return ground117;
    }

    public String liquid117() {
        return liquid117;
    }

    public boolean liquidIsFluid() {
        return liquidIsFluid;
    }

    /** True when this dimension's sea is made of a solid block (the 1/5 branch). */
    public boolean solidLiquid() {
        return !liquidIsFluid;
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT,
                "InfinityChunkGenerator[type=%s seed=%d sea=%d ground=%s liquid=%s(%s)]",
                typeName(), seed, seaLevel, ground117, liquid117, liquidIsFluid ? "fluid" : "solid");
    }
}
