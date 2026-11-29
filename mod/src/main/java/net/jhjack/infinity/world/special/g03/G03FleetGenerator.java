package net.jhjack.infinity.world.special.g03;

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
import net.minecraft.core.Vec3i;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G03} ({@code /warp fleet}, id
 * {@link SpecialDimensionIds#G03}): an <b>empty</b> world in which three end ships stand at
 * y = 50, 100 and 150 above every even/even chunk (see {@link ShipGrid}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * G03.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void buildSurfaceAndBedrock(..) { }        // nothing  -&gt; void
 *     void fillFromNoise(..) { }                 // nothing  -&gt; void
 *     int  getSpawnHeight() { return 0; }
 *     int  getBaseHeight(..) { return 0; }
 *     BlockGetter getBaseColumn(..) { return EmptyBlockGetter.INSTANCE; }
 * }
 * G03.BetweenBiome adds Feature.SHIP on SURFACE_STRUCTURES.
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * 26.3 has no {@code ship} feature and no structure placement that starts one structure in every
 * even/even chunk, so the generator places the ships itself in {@link #applyBiomeDecoration}: for
 * each ship whose 13 × 29 template reaches into this chunk it runs one {@link ShipPiece} clipped to
 * the chunk (the piece is vanilla's {@code TemplateStructurePiece}, i.e. the exact 1.16 code path:
 * template placement + {@code Chest} data markers). Because every chunk writes its own slice, the
 * union is the original lattice and the result does not depend on chunk generation order.
 *
 * <p><b>No {@code super.applyBiomeDecoration}:</b> the biome is a placeholder until 26.3 knows a
 * {@code between} biome (20w14's biome id 173; the port maps it to {@code minecraft:plains}), and the
 * original {@code Between} biome has no features either — running the plains features would grow
 * trees in a void world. Structures are disabled the same way as in {@code G06}: {@link #createState}
 * returns an empty structure state (the fleet does not use the vanilla structure system).
 */
public final class G03FleetGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = InfinityMod.id("g03_fleet");

    /** Only the biome source is needed to rebuild the generator; the ships are constants. */
    public static final MapCodec<G03FleetGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G03FleetGenerator::new));

    /** 1.16 world height of this dimension: {@code minY = 0}, depth 256. */
    public static final int MIN_Y = 0;
    public static final int GEN_DEPTH = 256;
    /** Void world: the original {@code NoneGeneratorSettings} has no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 0;

    /** Bounded INFO diagnostics for the first placements of a session. */
    private static final AtomicInteger CHUNKS_LOGGED = new AtomicInteger();
    private static final AtomicInteger SHIPS_PLACED = new AtomicInteger();

    /** Set once when the vanilla {@code end_city/ship} template cannot be loaded. */
    private static volatile boolean templateMissingLogged;

    public G03FleetGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /**
     * Convenience factory: wraps the placeholder {@code minecraft:plains} biome.
     *
     * <p>20w14's {@code between} biome (id 173) has the default biome effects ({@code fogColor
     * 12638463}, {@code waterColor 4159204}, {@code waterFogColor 329011} — the same values every
     * vanilla biome starts from) and no surface builder, so plains is the closest 26.3 placeholder;
     * only the sky/fog tint of an actual {@code between} entry is not representable.
     */
    public static G03FleetGenerator withPlaceholderBiome(HolderGetter<Biome> biomeLookup) {
        return new G03FleetGenerator(new FixedBiomeSource(biomeLookup.getOrThrow(Biomes.PLAINS)));
    }

    /**
     * Registers the codec, so the level stem can round-trip through {@code ChunkGenerator.CODEC}.
     *
     * <p><b>Only outside the plain-JVM unit-test bootstrap.</b> {@code SpecialDimensions.bootstrap()}
     * also runs in the unit tests, where nothing called {@code Bootstrap.bootStrap()}; touching
     * {@code BuiltInRegistries}/{@code ChunkGenerator} there throws and leaves those classes in an
     * error state for the rest of the JVM (which would break every later worldgen suite). The game
     * sets {@code Bootstrap}'s flag in its first instruction, so the probe below is exactly "the game
     * has started".
     */
    public static void register() {
        if (!isGameBootstrapped()) {
            return;
        }
        if (!BuiltInRegistries.CHUNK_GENERATOR.containsKey(ID)) {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})", ID, "G03 fleet");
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

    /** Void terrain: the original {@code fillFromNoise} and {@code buildSurfaceAndBedrock} are empty. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        return CompletableFuture.completedFuture(chunk);
    }

    /** The decoration hook: the ships of the lattice that overlap this chunk. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        StructureTemplateManager manager = level.getLevel().getStructureTemplateManager();
        StructureTemplate template = manager.getOrCreate(ShipGrid.TEMPLATE);
        Vec3i size = template.getSize();
        if (size.getX() <= 0 || size.getZ() <= 0) {
            if (!templateMissingLogged) {
                templateMissingLogged = true;
                InfinityMod.LOGGER.warn("[g03] {} is missing or empty; the fleet dimension stays void",
                        ShipGrid.TEMPLATE);
            }
            return;
        }

        ChunkPos chunkPos = chunk.getPos();
        List<BlockPos> ships = ShipGrid.overlappingShips(chunkPos.x(), chunkPos.z(),
                size.getX(), size.getZ());
        if (ships.isEmpty()) {
            return;
        }

        BoundingBox writable = new BoundingBox(chunkPos.getMinBlockX(), level.getMinY(),
                chunkPos.getMinBlockZ(), chunkPos.getMaxBlockX(),
                level.getMinY() + level.getHeight() - 1, chunkPos.getMaxBlockZ());
        RandomSource random = RandomSource.create(ShipGrid.chunkSeed(chunkPos.x(), chunkPos.z()));
        BlockPos pivot = chunkPos.getWorldPosition();

        int pieces = 0;
        for (BlockPos anchor : ships) {
            ShipPiece piece = new ShipPiece(manager, anchor);
            piece.postProcess(level, structureManager, this, random, writable, chunkPos, pivot);
            pieces++;
        }

        int total = SHIPS_PLACED.addAndGet(pieces);
        if (CHUNKS_LOGGED.incrementAndGet() <= 12) {
            InfinityMod.LOGGER.info(
                    "[g03] chunk [{}, {}] placed {} ship slice(s) (anchors {}, template {}x{}x{}); "
                            + "{} slice(s) so far",
                    chunkPos.x(), chunkPos.z(), pieces,
                    ShipGrid.describeAnchor(chunkPos.x(), chunkPos.z()),
                    size.getX(), size.getY(), size.getZ(), total);
        } else {
            InfinityMod.LOGGER.debug("[g03] chunk [{}, {}] placed {} ship slice(s)",
                    chunkPos.x(), chunkPos.z(), pieces);
        }
    }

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
        text.add("Infinity G03 fleet (void, " + ShipGrid.LAYERS.length + " ship layers at y="
                + ShipGrid.LAYERS[0] + "/" + ShipGrid.LAYERS[1] + "/" + ShipGrid.LAYERS[2]
                + ", one start per even/even chunk)");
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

    /** G03 has no vanilla structures (the ships are placed by this generator). */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), java.util.stream.Stream.empty());
    }

    @Override
    public String toString() {
        return "G03FleetGenerator[void, layers=" + java.util.Arrays.toString(ShipGrid.LAYERS)
                + ", minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
