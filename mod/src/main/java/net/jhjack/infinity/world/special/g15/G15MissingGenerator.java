package net.jhjack.infinity.world.special.g15;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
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
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G15} — {@code /warp missing}: an <b>empty</b> world that
 * contains exactly one structure, the quartz shrine {@code infinity:desire}.
 *
 * <h2>Original ({@code G15.Generator})</h2>
 * <pre>
 * void fillFromNoise(..) { }              // nothing -&gt; void
 * void buildSurfaceAndBedrock(..) { }
 * void applyCarve(..) { }
 * int  getSpawnHeight() { return 30; }
 * void applyBiomeDecoration(region) {
 *     if (region.getCenterX() == -1 &amp;&amp; region.getCenterZ() == -1)
 *         desire.placeInWorld(region, new BlockPos(-6, 64, -26), ...);
 * }
 * </pre>
 * The coordinates and contents are in {@link G15ShrinePlan}.
 *
 * <h2>26.3 mapping</h2>
 * The generator is still a {@link ChunkGenerator} with an empty terrain (a fresh {@code ProtoChunk}
 * is already air, so {@code buildTerrain} is a no-op) and does its placement in
 * {@link #applyBiomeDecoration} — the hook 26.3 still calls from {@code ChunkStatusTasks} and the one
 * G06 uses for its shapes. The template is loaded lazily once and cached. It does <b>not</b> go
 * through {@code StructureTemplateManager#getOrCreate}: the 1.16 template still contains the 20w14
 * ids {@code minecraft:netherite_stairs} and {@code minecraft:footprint}, which
 * {@link LegacyStructureLoader} remaps to {@code infinity:netherite_stairs} / {@code infinity:footprint}
 * (unknown ids are silently turned into air by {@code StructureTemplate#load}).
 *
 * <p>{@code StructureTemplate#placeInWorld} in 26.3 takes the place settings, a {@code RandomSource}
 * and block flags ({@code 2}); the block entities and the two {@code NoAI} iron golems stored in the
 * template are restored by it, so no entity has to be spawned by hand. Vanilla structure sets are
 * kept out with an empty {@link ChunkGeneratorStructureState}.
 *
 * <p>The codec is deliberately <b>not</b> registered in {@code BuiltInRegistries.CHUNK_GENERATOR}: a
 * dynamically created level never serialises its {@code LevelStem}, and registering from
 * {@code ModelDimension#register()} (which tests call more than once) would either throw on the
 * duplicate or touch a frozen built-in registry.
 */
public final class G15MissingGenerator extends ChunkGenerator {

    /** {@code data/infinity/structure/desire.nbt}. */
    public static final Identifier TEMPLATE_ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "desire");

    /** 1.16 world bottom ({@code minY = 0}). */
    public static final int MIN_Y = 0;
    /** 1.16 world height (0..255). */
    public static final int GEN_DEPTH = 256;
    /** Void world: the original {@code NoneGeneratorSettings} sea level. */
    public static final int SEA_LEVEL = 0;

    /** Block flags of the placement; 2 = notify clients, no neighbour updates (the original passed 4). */
    public static final int PLACE_FLAGS = 2;

    /** Codec: biome source only, same shape as G06's generator codec. */
    public static final MapCodec<G15MissingGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G15MissingGenerator::new));

    /** Bounded INFO evidence, like G06/G40. */
    private static final AtomicInteger PLACEMENTS = new AtomicInteger();

    /** The shared template, loaded once from the level's {@code StructureTemplateManager}. */
    @Nullable
    private volatile StructureTemplate shrine;

    public G15MissingGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** Void: the original {@code fillFromNoise} and {@code buildSurfaceAndBedrock} are empty. */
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
     * The decoration hook: place the shrine while chunk {@code (-1, -1)} is decorated.
     *
     * <p>Deliberately does not call {@code super}: the {@code the_void} biome has no features in
     * 26.3 and the vanilla decoration pass would only cost time.
     */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G15ShrinePlan.isShrineChunk(chunkPos.x(), chunkPos.z())) {
            return;
        }
        StructureTemplate template = template(level);
        if (template.getSize().getX() <= 0) {
            // The resource is missing; getOrCreate already logged it. Never place an empty template.
            return;
        }
        BlockPos origin = G15ShrinePlan.shrineOrigin();
        boolean placed = template.placeInWorld(level, origin, origin,
                new StructurePlaceSettings(), level.getRandom(), PLACE_FLAGS);
        int count = PLACEMENTS.incrementAndGet();
        if (count <= 4 && placed) {
            InfinityMod.LOGGER.info("[g15] placed {} at ({},{},{}) size {}x{}x{} "
                            + "(beacons={}, chest={}, sign={}, ironGolems={})",
                    TEMPLATE_ID, origin.getX(), origin.getY(), origin.getZ(),
                    template.getSize().getX(), template.getSize().getY(), template.getSize().getZ(),
                    G15ShrinePlan.beacons().length, describe(G15ShrinePlan.chest()),
                    describe(G15ShrinePlan.sign()), G15ShrinePlan.ironGolems().length);
        } else {
            InfinityMod.LOGGER.debug("[g15] shrine placement in chunk {} {} (count={})",
                    chunkPos, placed ? "succeeded" : "was rejected", count);
        }
    }

    /** Loads (once) and returns the shrine template; an empty template when the resource is missing. */
    private StructureTemplate template(WorldGenLevel level) {
        StructureTemplate current = this.shrine;
        if (current == null) {
            // Not StructureTemplateManager#getOrCreate: the 1.16 template still says
            // minecraft:netherite_stairs / minecraft:footprint, which the loader remaps (see
            // LegacyStructureLoader for why an unknown id would silently become air).
            current = LegacyStructureLoader.load(level.getLevel(), TEMPLATE_ID);
            this.shrine = current;
        }
        return current;
    }

    /** The 1.16 {@code getSpawnHeight()}. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G15ShrinePlan.SPAWN_HEIGHT;
    }

    /** The original returns 0: the world has no terrain to measure. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return MIN_Y;
    }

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
        text.add("Infinity G15 missing: void + quartz shrine " + describe(G15ShrinePlan.shrineOrigin()));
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

    /** No vanilla structures: a flat, empty structure state (same shape G06 uses). */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    /** The template, once loaded (diagnostics / tests). */
    @Nullable
    public StructureTemplate templateIfLoaded() {
        return shrine;
    }

    private static String describe(BlockPos pos) {
        return "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }

    @Override
    public String toString() {
        return "G15MissingGenerator[void, template=" + TEMPLATE_ID + ", minY=" + MIN_Y
                + ", depth=" + GEN_DEPTH + "]";
    }
}
