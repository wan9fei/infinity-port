package net.jhjack.infinity.world.special.g19;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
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
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G19} ({@code /warp bridges}, id
 * {@link SpecialDimensionIds#G19}): a random end-stone bridge above every chunk, deck at y = 130.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * {@code G19.Generator} is a void generator whose {@code applyBiomeDecoration} places, <b>per
 * chunk</b>: 32 {@code b_legs} pieces stacked from y = 0 upwards by 4, one {@code b_center} at
 * y = 128, and up to four {@code b_side} arms chosen by {@code WorldgenRandom.setBaseChunkSeed}
 * booleans. See {@link BridgePlan} for the exact coordinates and RNG.
 *
 * <h2>26.3 mapping</h2>
 * The three templates live in this mod ({@code data/infinity/structure/b_{legs,center,side}.nbt},
 * 1.20 data-fixed to 26.3 on load by the {@code StructureTemplateManager}), so the placement code is
 * a direct port: {@code StructureTemplate#placeInWorld} with the original's settings and rotations.
 * The 1.16 {@code flags = 20} argument (no neighbour updates, no shape updates) maps to 26.3's
 * {@code 2} ({@code UPDATE_CLIENTS}), i.e. "write the block, tell the client, do not cascade", which
 * is what vanilla structure placement uses as well.
 *
 * <p>No {@code super.applyBiomeDecoration}: the placeholder {@code the_void} biome must not run its
 * (empty) feature list, and the original override is a pure structure placement pass. Structures are
 * disabled through {@link #createState}, exactly like {@code G06}/{@code G03}.
 */
public final class G19BridgesGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = InfinityMod.id("g19_bridges");

    /** Only the biome source is needed to rebuild the generator. */
    public static final MapCodec<G19BridgesGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G19BridgesGenerator::new));

    /** 1.16 world height of this dimension: {@code minY = 0}, depth 256. */
    public static final int MIN_Y = 0;
    public static final int GEN_DEPTH = 256;
    /** Void world otherwise: the original {@code NoneGeneratorSettings} has no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 30;
    /** Original {@code getBaseHeight(..)} (the deck is not a heightmap surface either). */
    public static final int BASE_HEIGHT = 100;

    /** {@code placeInWorld(.., 2)}: the 26.3 form of the original's {@code 20} flag word. */
    private static final int PLACE_FLAGS = 2;

    private static final AtomicInteger CHUNKS_LOGGED = new AtomicInteger();
    private static final AtomicBoolean MISSING_LOGGED = new AtomicBoolean();

    public G19BridgesGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** Convenience factory: wraps the placeholder {@code minecraft:the_void} biome. */
    public static G19BridgesGenerator withPlaceholderBiome(HolderGetter<Biome> biomeLookup) {
        return new G19BridgesGenerator(new FixedBiomeSource(biomeLookup.getOrThrow(Biomes.THE_VOID)));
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
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})", ID, "G19 bridges");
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

    /** {@code G19.Generator#applyBiomeDecoration}: legs, centre and the random arms of this chunk. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        StructureTemplateManager manager = level.getLevel().getStructureTemplateManager();
        StructureTemplate legs = manager.getOrCreate(BridgePlan.LEGS_TEMPLATE);
        StructureTemplate centre = manager.getOrCreate(BridgePlan.CENTRE_TEMPLATE);
        StructureTemplate side = manager.getOrCreate(BridgePlan.SIDE_TEMPLATE);
        if (isEmpty(legs) || isEmpty(centre) || isEmpty(side)) {
            if (!MISSING_LOGGED.getAndSet(true)) {
                InfinityMod.LOGGER.warn("[g19] bridge templates are missing (legs={}x{}x{}, "
                                + "centre={}x{}x{}, side={}x{}x{}); the dimension stays void",
                        legs.getSize().getX(), legs.getSize().getY(), legs.getSize().getZ(),
                        centre.getSize().getX(), centre.getSize().getY(), centre.getSize().getZ(),
                        side.getSize().getX(), side.getSize().getY(), side.getSize().getZ());
            }
            return;
        }

        ChunkPos chunkPos = chunk.getPos();
        int i = chunkPos.x();
        int j = chunkPos.z();
        BlockPos.MutableBlockPos pos =
                new BlockPos.MutableBlockPos(BridgePlan.ANCHOR_OFFSET + 16 * i, 0,
                        BridgePlan.ANCHOR_OFFSET + 16 * j);
        // One deterministic RNG per chunk: the original's template placement is deterministic too
        // (no random palettes in b_*), and this keeps the pass free of level-seed dependence.
        RandomSource random = RandomSource.create(BridgePlan.baseSeed(2 * i, 2 * j));

        for (int leg = 0; leg < BridgePlan.LEGS; leg++) {
            legs.placeInWorld(level, pos, pos, new StructurePlaceSettings(), random, PLACE_FLAGS);
            pos.move(0, BridgePlan.LEG_STEP_Y, 0);
        }
        centre.placeInWorld(level, pos, pos, new StructurePlaceSettings(), random, PLACE_FLAGS);

        Set<BridgePlan.Arm> arms = BridgePlan.arms(i, j);
        for (BridgePlan.Arm arm : arms) {
            BlockPos armPos = new BlockPos(arm.blockX(i), BridgePlan.CENTRE_Y, arm.blockZ(j));
            side.placeInWorld(level, armPos, armPos,
                    new StructurePlaceSettings().setRotation(arm.rotation()), random, PLACE_FLAGS);
        }

        if (CHUNKS_LOGGED.incrementAndGet() <= 12) {
            InfinityMod.LOGGER.info(
                    "[g19] bridge [{}, {}]: {} leg(s) up to y={}, b_center at y={} (deck y={}), "
                            + "{} arm(s) {}",
                    i, j, BridgePlan.LEGS, BridgePlan.CENTRE_Y - BridgePlan.LEG_STEP_Y,
                    BridgePlan.CENTRE_Y, BridgePlan.DECK_Y, arms.size(), arms);
        } else {
            InfinityMod.LOGGER.debug("[g19] bridge [{}, {}] placed ({} arm(s))", i, j, arms.size());
        }
    }

    private static boolean isEmpty(StructureTemplate template) {
        Vec3i size = template.getSize();
        return size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0;
    }

    /** Original {@code getSpawnHeight()} (the dimension overrides the spawn with the deck instead). */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns 100; the bridge deck is not part of the heightmap. */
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
        text.add("Infinity G19 bridges (void, 32 b_legs from y=0, b_center at y="
                + BridgePlan.CENTRE_Y + ", deck y=" + BridgePlan.DECK_Y + ")");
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

    /** G19 has no vanilla structures; flat state with an empty structure stream (as in G06). */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    @Override
    public String toString() {
        return "G19BridgesGenerator[void, centreY=" + BridgePlan.CENTRE_Y + ", deckY="
                + BridgePlan.DECK_Y + ", minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
