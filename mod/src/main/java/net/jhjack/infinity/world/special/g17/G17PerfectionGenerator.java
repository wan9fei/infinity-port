package net.jhjack.infinity.world.special.g17;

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
import net.minecraft.world.level.block.Blocks;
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
 * The chunk generator of 20w14inf's {@code G17} 鈥?{@code /warp perfection}: solid cobblestone up to
 * {@code y = 63} with the {@code 9x9.nbt} room repeated every 10 blocks ({@link G17RoomPlan}).
 *
 * <h2>Original ({@code G17.Generator})</h2>
 * <pre>
 * void fillFromNoise(chunk)   { cobblestone for y &lt; 64 }
 * void applyBiomeDecoration(region) { 9x9 at (x, 64, z) for x % 10 == 0 &amp;&amp; z % 10 == 0 }
 * int  getSpawnHeight()       { return 30; }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * The terrain is written in {@link #buildTerrain} (26.3's {@code NOISE} step equivalent; the original
 * wrote it in {@code fillFromNoise}), the rooms in {@link #applyBiomeDecoration}. {@code 9x9.nbt} only
 * uses vanilla blocks (cobblestone, glass, air, wall torch), so this dimension uses the normal
 * {@code StructureTemplateManager#getOrCreate} 鈥?unlike G15/G16/G18/G22, which need
 * {@code LegacyStructureLoader} for the 20w14 ids. The manager also applies the vanilla
 * {@code STRUCTURE} data fixer, so the 1.16 template loads as-is.
 *
 * <p>Deviation: the original {@code getBaseHeight} returns 0 even though the terrain is solid up to
 * 63. Here it reports {@link G17RoomPlan#baseHeight()} ({@code 64}), because 26.3 uses the base height
 * for ungenerated columns and 0 would make the heightmap disagree with the terrain.
 */
public final class G17PerfectionGenerator extends ChunkGenerator {

    /** {@code data/infinity/structure/9x9.nbt}. */
    public static final Identifier TEMPLATE_ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "9x9");

    /** 1.16 world bottom ({@code minY = 0}). */
    public static final int MIN_Y = 0;
    /** 1.16 world height (0..255). */
    public static final int GEN_DEPTH = 256;
    /** Void-ish world: the original {@code NoneGeneratorSettings} sea level. */
    public static final int SEA_LEVEL = 0;

    /** Block flags of the placement (the original passed 4; 2 = notify clients only). */
    public static final int PLACE_FLAGS = 2;

    /** Codec: biome source only, same shape as G06's generator codec. */
    public static final MapCodec<G17PerfectionGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G17PerfectionGenerator::new));

    /** Bounded INFO evidence. */
    private static final AtomicInteger LOGGED_CHUNKS = new AtomicInteger();

    /** The shared room template (pure vanilla, loaded by the manager). */
    @Nullable
    private volatile StructureTemplate room;

    public G17PerfectionGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * The cobblestone fill: 16 脳 16 脳 64 blocks per chunk, exactly the original {@code fillFromNoise}.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        BlockState cobblestone = Blocks.COBBLESTONE.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < G17RoomPlan.FILL_HEIGHT; y++) {
                    chunk.setBlockState(cursor.set(x, y, z), cobblestone, 0);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** Places the 0..4 rooms whose north-west corner is inside this chunk. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        List<BlockPos> rooms = G17RoomPlan.rooms(chunkPos.x(), chunkPos.z());
        if (rooms.isEmpty()) {
            return;
        }
        StructureTemplate template = template(level);
        if (template.getSize().getX() <= 0) {
            return;
        }
        StructurePlaceSettings settings = new StructurePlaceSettings();
        int placed = 0;
        for (BlockPos origin : rooms) {
            if (template.placeInWorld(level, origin, origin, settings, level.getRandom(), PLACE_FLAGS)) {
                placed++;
            }
        }
        int chunks = LOGGED_CHUNKS.incrementAndGet();
        if (chunks <= 8) {
            InfinityMod.LOGGER.info("[g17] placed {} room(s) in chunk {} (floor y={}, ceiling y={})",
                    placed, chunkPos, G17RoomPlan.FLOOR_Y, G17RoomPlan.CEILING_Y);
        } else {
            InfinityMod.LOGGER.debug("[g17] placed {} room(s) in chunk {}", placed, chunkPos);
        }
    }

    /** Uses the manager directly: {@code 9x9} has no 20w14 ids (see the class comment). */
    private StructureTemplate template(WorldGenLevel level) {
        StructureTemplate current = this.room;
        if (current == null) {
            current = level.getLevel().getStructureTemplateManager().getOrCreate(TEMPLATE_ID);
            this.room = current;
        }
        return current;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G17RoomPlan.SPAWN_HEIGHT;
    }

    /** The top of the cobblestone fill (the original returns 0; see the class comment). */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return G17RoomPlan.baseHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        BlockState cobblestone = Blocks.COBBLESTONE.defaultBlockState();
        BlockState[] column = new BlockState[G17RoomPlan.FILL_HEIGHT];
        java.util.Arrays.fill(column, cobblestone);
        return new NoiseColumn(MIN_Y, column);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G17 perfection: cobblestone to y=" + G17RoomPlan.FLOOR_Y + ", 9x9 rooms / "
                + G17RoomPlan.SPACING);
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
        return room;
    }

    @Override
    public String toString() {
        return "G17PerfectionGenerator[cobblestone 0.." + G17RoomPlan.FLOOR_Y + ", rooms="
                + TEMPLATE_ID + "/" + G17RoomPlan.SPACING + ", minY=" + MIN_Y + "]";
    }
}
