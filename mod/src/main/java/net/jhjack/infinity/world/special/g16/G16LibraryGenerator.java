package net.jhjack.infinity.world.special.g16;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.world.special.g15.LegacyStructureLoader;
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
 * The chunk generator of 20w14inf's {@code G16} — {@code /warp library} (Borges' library).
 *
 * <h2>Original ({@code G16.Generator})</h2>
 * <pre>
 * void fillFromNoise(..) { }              // nothing -&gt; void
 * void buildSurfaceAndBedrock(..) { }
 * int  getSpawnHeight() { return 30; }
 * void applyBiomeDecoration(region) {
 *     for (int k = 0; k &lt; 16; k++) {
 *         BlockPos pos = new BlockPos(16 * region.getCenterX(), k * 16, 16 * region.getCenterZ());
 *         library.placeInWorld(region, pos, pos, new StructurePlaceSettings(), 4);
 *     }
 * }
 * </pre>
 * So every chunk is a vertical stack of 16 library segments (see {@link G16LibraryPlan}), which is the
 * "infinite library extending to the height and depth limits" of the wiki.
 *
 * <h2>26.3 mapping</h2>
 * Same shape as G15: empty terrain, placement in {@link #applyBiomeDecoration}, template loaded once
 * through {@link LegacyStructureLoader} (the 1.16 {@code library.nbt} uses {@code minecraft:book_box},
 * which would otherwise load as air — 896 book boxes per segment). All 16 segments are aligned to the
 * chunk column, so no write ever crosses a chunk border.
 *
 * <p>Cost: 16 × 4096 block writes per chunk. The original has exactly the same cost and the dimension
 * is a solid library either way; a single INFO line per chunk is logged only for the first few chunks
 * of a session.
 */
public final class G16LibraryGenerator extends ChunkGenerator {

    /** {@code data/infinity/structure/library.nbt}. */
    public static final Identifier TEMPLATE_ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "library");

    /** 1.16 world bottom ({@code minY = 0}). */
    public static final int MIN_Y = G16LibraryPlan.MIN_Y;
    /** 1.16 world height (0..255). */
    public static final int GEN_DEPTH = G16LibraryPlan.HEIGHT;
    /** Void world: the original {@code NoneGeneratorSettings} sea level. */
    public static final int SEA_LEVEL = 0;

    /** Block flags of the placement (the original passed 4; 2 = notify clients only). */
    public static final int PLACE_FLAGS = 2;

    /** Codec: biome source only, same shape as G06's generator codec. */
    public static final MapCodec<G16LibraryGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G16LibraryGenerator::new));

    /** Bounded INFO evidence (chunks, not segments). */
    private static final AtomicInteger LOGGED_CHUNKS = new AtomicInteger();

    /** The shared template, loaded once. */
    @Nullable
    private volatile StructureTemplate library;

    public G16LibraryGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        return CompletableFuture.completedFuture(chunk);
    }

    /** Stacks the 16 library segments of this chunk. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G16LibraryPlan.placesInChunk(chunkPos.x(), chunkPos.z())) {
            return;
        }
        StructureTemplate template = template(level);
        if (template.getSize().getX() <= 0) {
            return;
        }
        StructurePlaceSettings settings = new StructurePlaceSettings();
        int placed = 0;
        for (int layer = 0; layer < G16LibraryPlan.LAYERS; layer++) {
            BlockPos origin = G16LibraryPlan.origin(chunkPos.x(), chunkPos.z(), layer);
            if (template.placeInWorld(level, origin, origin, settings, level.getRandom(), PLACE_FLAGS)) {
                placed++;
            }
        }
        int chunks = LOGGED_CHUNKS.incrementAndGet();
        if (chunks <= 8) {
            InfinityMod.LOGGER.info("[g16] placed {} library segment(s) in chunk {} (y 0..{})",
                    placed, chunkPos, G16LibraryPlan.HEIGHT - 1);
        } else {
            InfinityMod.LOGGER.debug("[g16] placed {} library segment(s) in chunk {}", placed, chunkPos);
        }
    }

    private StructureTemplate template(WorldGenLevel level) {
        StructureTemplate current = this.library;
        if (current == null) {
            current = LegacyStructureLoader.load(level.getLevel(), TEMPLATE_ID);
            this.library = current;
        }
        return current;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G16LibraryPlan.SPAWN_HEIGHT;
    }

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
        text.add("Infinity G16 library: " + G16LibraryPlan.LAYERS + " x "
                + G16LibraryPlan.SEGMENT_SIZE + " segments per chunk");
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

    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    /** The template, once loaded (diagnostics / tests). */
    @Nullable
    public StructureTemplate templateIfLoaded() {
        return library;
    }

    @Override
    public String toString() {
        return "G16LibraryGenerator[void, template=" + TEMPLATE_ID + ", segments="
                + G16LibraryPlan.LAYERS + ", minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
