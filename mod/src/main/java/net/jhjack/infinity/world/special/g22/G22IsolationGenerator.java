package net.jhjack.infinity.world.special.g22;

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
 * The chunk generator of 20w14inf's {@code G22} 鈥?{@code /warp isolation}: a flat dirt plain with
 * Bob's house at the origin ({@link G22HousePlan}).
 *
 * <h2>Original ({@code G22.Generator})</h2>
 * <pre>
 * void fillFromNoise(chunk)   { dirt for y &lt; 64 }
 * void applyBiomeDecoration(region) {
 *     if (region.getCenterX() == 0 &amp;&amp; region.getCenterZ() == 0)
 *         house_of_bob.placeInWorld(region, new BlockPos(0, 60, 0), ...);
 * }
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * The dirt plain is written in {@link #buildTerrain}, the house in {@link #applyBiomeDecoration}. The
 * template is loaded through {@link LegacyStructureLoader}: it contains {@code minecraft:book_box}
 * blocks (the basement's 10 infinite-book boxes) and a {@code minecraft:fine_item} in the item frame,
 * both of which have to be remapped to the port's {@code infinity:*} ids; the loader also applies the
 * vanilla data fixer, which restores the 1.20.5 item stacks ({@code Stabby McStabface}) and the 1.20
 * sign layout ({@code GO AWAY!}, {@code INGEN REKLAM TACK!}).
 *
 * <p>{@code placeInWorld} also restores the six entities of the template (villager Bob, the three
 * wolves, the item frame, the painting) 鈥?no manual spawning is needed.
 */
public final class G22IsolationGenerator extends ChunkGenerator {

    /** {@code data/infinity/structure/house_of_bob.nbt}. */
    public static final Identifier TEMPLATE_ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "house_of_bob");

    /** 1.16 world bottom ({@code minY = 0}). */
    public static final int MIN_Y = 0;
    /** 1.16 world height (0..255). */
    public static final int GEN_DEPTH = 256;
    /** Void-ish world: the original {@code NoneGeneratorSettings} sea level. */
    public static final int SEA_LEVEL = 0;

    /** Block flags of the placement (the original passed 4; 2 = notify clients only). */
    public static final int PLACE_FLAGS = 2;

    /** Codec: biome source only, same shape as G06's generator codec. */
    public static final MapCodec<G22IsolationGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G22IsolationGenerator::new));

    /** Bounded INFO evidence. */
    private static final AtomicInteger PLACEMENTS = new AtomicInteger();

    /** The shared house template, loaded once. */
    @Nullable
    private volatile StructureTemplate house;

    public G22IsolationGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** The dirt plain: 16 脳 16 脳 64 blocks per chunk, exactly the original {@code fillFromNoise}. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        BlockState dirt = Blocks.DIRT.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < G22HousePlan.FILL_HEIGHT; y++) {
                    chunk.setBlockState(cursor.set(x, y, z), dirt, 0);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** Places Bob's house while chunk (0, 0) is decorated. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G22HousePlan.isHouseChunk(chunkPos.x(), chunkPos.z())) {
            return;
        }
        StructureTemplate template = template(level);
        if (template.getSize().getX() <= 0) {
            return;
        }
        BlockPos origin = G22HousePlan.houseOrigin();
        boolean placed = template.placeInWorld(level, origin, origin,
                new StructurePlaceSettings(), level.getRandom(), PLACE_FLAGS);
        int count = PLACEMENTS.incrementAndGet();
        if (count <= 4 && placed) {
            InfinityMod.LOGGER.info("[g22] placed {} at ({},{},{}) size {}x{}x{} "
                            + "(bookBoxes={}, hiddenChests={}, emptyChests={}, villager={}, wolves={})",
                    TEMPLATE_ID, origin.getX(), origin.getY(), origin.getZ(),
                    template.getSize().getX(), template.getSize().getY(), template.getSize().getZ(),
                    G22HousePlan.BOOK_BOXES, G22HousePlan.hiddenChests().size(),
                    G22HousePlan.emptyChests().size(), describe(G22HousePlan.villager()),
                    G22HousePlan.wolves().size());
        } else {
            InfinityMod.LOGGER.debug("[g22] house placement in chunk {} {} (count={})",
                    chunkPos, placed ? "succeeded" : "was rejected", count);
        }
    }

    private StructureTemplate template(WorldGenLevel level) {
        StructureTemplate current = this.house;
        if (current == null) {
            current = LegacyStructureLoader.load(level.getLevel(), TEMPLATE_ID);
            this.house = current;
        }
        return current;
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G22HousePlan.SPAWN_HEIGHT;
    }

    /** The top of the dirt plain (the original returns 0; see {@link G17PerfectionGenerator}). */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return G22HousePlan.baseHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        BlockState dirt = Blocks.DIRT.defaultBlockState();
        BlockState[] column = new BlockState[G22HousePlan.FILL_HEIGHT];
        java.util.Arrays.fill(column, dirt);
        return new NoiseColumn(MIN_Y, column);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G22 isolation: dirt 0.." + G22HousePlan.FILL_TOP + ", Bob's house at "
                + describe(G22HousePlan.houseOrigin()));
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
        return house;
    }

    private static String describe(BlockPos pos) {
        return "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
    }

    @Override
    public String toString() {
        return "G22IsolationGenerator[dirt 0.." + G22HousePlan.FILL_TOP + ", template="
                + TEMPLATE_ID + ", minY=" + MIN_Y + "]";
    }
}
