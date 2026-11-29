package net.jhjack.infinity.world.special.g18;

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
 * The chunk generator of 20w14inf's {@code G18} — {@code /warp content}: an empty world with one
 * {@code content.nbt} Skyblock island every 32 chunks ({@link G18IslandPlan}).
 *
 * <h2>Original ({@code G18.Generator})</h2>
 * <pre>
 * void fillFromNoise(..) { }              // nothing -&gt; void
 * int  getSpawnHeight() { return 30; }
 * void applyBiomeDecoration(region) {
 *     if (region.getCenterX() % 32 == 0 &amp;&amp; region.getCenterZ() % 32 == 0)
 *         content.placeInWorld(region, new BlockPos(16 * x + 8, 64, 16 * z + 8), ...);
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * Void {@link #buildTerrain}, island in {@link #applyBiomeDecoration}. The template is loaded through
 * {@link LegacyStructureLoader} because its chest holds {@code minecraft:book_box}, a 20w14 item id
 * that has to become {@code infinity:book_box}; the block palette itself is pure vanilla.
 *
 * <p>The island is 6×7 blocks and always sits inside its own chunk (origin offset 8), so placement
 * never writes across a chunk border.
 */
public final class G18ContentGenerator extends ChunkGenerator {

    /** {@code data/infinity/structure/content.nbt}. */
    public static final Identifier TEMPLATE_ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "content");

    /** 1.16 world bottom ({@code minY = 0}). */
    public static final int MIN_Y = 0;
    /** 1.16 world height (0..255). */
    public static final int GEN_DEPTH = 256;
    /** Void world: the original {@code NoneGeneratorSettings} sea level. */
    public static final int SEA_LEVEL = 0;

    /** Block flags of the placement (the original passed 4; 2 = notify clients only). */
    public static final int PLACE_FLAGS = 2;

    /** Codec: biome source only, same shape as G06's generator codec. */
    public static final MapCodec<G18ContentGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G18ContentGenerator::new));

    /** Bounded INFO evidence (islands are rare; 8 lines is plenty per session). */
    private static final AtomicInteger LOGGED_ISLANDS = new AtomicInteger();

    /** The shared island template, loaded once. */
    @Nullable
    private volatile StructureTemplate island;

    public G18ContentGenerator(BiomeSource biomeSource) {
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

    /** Places the island when this chunk is one of the 32×32 multiples. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G18IslandPlan.isIslandChunk(chunkPos.x(), chunkPos.z())) {
            return;
        }
        StructureTemplate template = template(level);
        if (template.getSize().getX() <= 0) {
            return;
        }
        BlockPos origin = G18IslandPlan.origin(chunkPos.x(), chunkPos.z());
        boolean placed = template.placeInWorld(level, origin, origin,
                new StructurePlaceSettings(), level.getRandom(), PLACE_FLAGS);
        int count = LOGGED_ISLANDS.incrementAndGet();
        if (count <= 8 && placed) {
            InfinityMod.LOGGER.info("[g18] placed {} at ({},{},{}) size {}x{}x{} (chest at {})",
                    TEMPLATE_ID, origin.getX(), origin.getY(), origin.getZ(),
                    template.getSize().getX(), template.getSize().getY(), template.getSize().getZ(),
                    describe(G18IslandPlan.chest()));
        } else {
            InfinityMod.LOGGER.debug("[g18] island placement in chunk {} {} (count={})",
                    chunkPos, placed ? "succeeded" : "was rejected", count);
        }
    }

    private StructureTemplate template(WorldGenLevel level) {
        StructureTemplate current = this.island;
        if (current == null) {
            current = LegacyStructureLoader.load(level.getLevel(), TEMPLATE_ID);
            this.island = current;
        }
        return current;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G18IslandPlan.SPAWN_HEIGHT;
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
        text.add("Infinity G18 content: void + one island every "
                + G18IslandPlan.SPACING_CHUNKS + " chunks at y=" + G18IslandPlan.ISLAND_Y);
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
        return island;
    }

    private static String describe(BlockPos pos) {
        return "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }

    @Override
    public String toString() {
        return "G18ContentGenerator[void, template=" + TEMPLATE_ID + ", spacing="
                + G18IslandPlan.SPACING_CHUNKS + ", minY=" + MIN_Y + "]";
    }
}
