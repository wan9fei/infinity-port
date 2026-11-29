package net.jhjack.infinity.world.special.g13;

import com.mojang.serialization.MapCodec;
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
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G13} ({@code /warp llama}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G13}): a solid bedrock matrix with one
 * identical "peace room" carved out of every chunk.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * fillFromNoise(..)        : every block of the 0..255 column becomes BEDROCK
 * applyBiomeDecoration(..) : {@code this.llama.placeInWorld(worldgenregion,
 *                             new BlockPos(16 * cx + 8, 64, 16 * cz + 8), .., flags 4)}
 * createStructures(..)     : eager {@code structuremanager.getOrCreate(new ResourceLocation("llama"))}
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li>{@link #buildTerrain} writes the bedrock fill; the room is carved afterwards by the template,
 *       which contributes its air cells (the original relies on {@code setBlockState} for both, with
 *       prototype chunks so flags do not matter);</li>
 *   <li>{@link #applyBiomeDecoration} places the template with the original flags (4 =
 *       {@code UPDATE_INVISIBLE}), the original per-chunk origin and a deterministic
 *       {@code RandomSource}. The template is loaded once from
 *       {@code StructureTemplateManager} in the {@code G13Dimension} factory, because a generator
 *       never sees the server;</li>
 *   <li>the template id is {@code infinity:llama}, i.e. the file this repository already ships at
 *       {@code data/infinity/structure/llama.nbt}; it is reused read-only by all chunks;</li>
 *   <li>{@code super.applyBiomeDecoration} is <b>not</b> called: the original's biome is
 *       {@code the_void}, while the placeholder biome here would grow plains features on the bedrock
 *       ceiling. For the same reason {@link #createState} returns an empty structure state — G13's
 *       only "structure" is the hand-placed template above;</li>
 *   <li>chunks are generated deterministically: room N is always at {@code (16N+8, 64, 16M+6)} with
 *       the same template, no RNG stream is involved.</li>
 * </ul>
 *
 * <p>The codec is not registered in {@code BuiltInRegistries.CHUNK_GENERATOR} — {@code InfinityMod},
 * which owns the registration list, is outside the batch's writable files and runtime-created level
 * stems are never encoded. {@link #codec()} therefore only satisfies {@link ChunkGenerator}.
 */
public final class G13LlamaGenerator extends ChunkGenerator {

    /** {@code infinity:llama}, the shipped template. */
    public static final Identifier TEMPLATE_ID =
            Identifier.fromNamespaceAndPath(G13Rooms.TEMPLATE_NAMESPACE, G13Rooms.TEMPLATE_PATH);

    /** The original pass flags ({@code Block.UPDATE_INVISIBLE}). */
    public static final int PLACE_FLAGS = 4;

    /** Bounded INFO evidence: one line every {@code LOG_EVERY} rooms. */
    private static final int LOG_EVERY = 8;

    private static final AtomicInteger ROOMS = new AtomicInteger();

    private final StructureTemplate template;

    /** @param template the loaded {@code llama} template; {@code null} when it could not be loaded */
    public G13LlamaGenerator(BiomeSource biomeSource, @Nullable StructureTemplate template) {
        super(biomeSource);
        this.template = template;
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return MapCodec.unit(this);
    }

    /** The original {@code fillFromNoise}: solid bedrock from {@code y = 0} to {@code y = 255}. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        ChunkPos chunkPos = chunk.getPos();
        int baseX = chunkPos.getMinBlockX();
        int baseZ = chunkPos.getMinBlockZ();
        for (int y = G13Rooms.MIN_Y; y <= G13Rooms.BEDROCK_MAX_Y; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    chunk.setBlockState(cursor.set(baseX + x, y, baseZ + z), bedrock, 0);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** One peace room per chunk, at the original (x) / chunk-fit (z) origin — see {@link G13Rooms}. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        ChunkPos chunkPos = chunk.getPos();
        BlockPos origin = new BlockPos(G13Rooms.originX(chunkPos.x()), G13Rooms.ROOM_ORIGIN_Y,
                G13Rooms.originZ(chunkPos.z()));
        if (this.template == null) {
            if (ROOMS.getAndIncrement() == 0) {
                InfinityMod.LOGGER.error("[g13] template {} is missing; no peace rooms will be placed",
                        TEMPLATE_ID);
            }
            return;
        }
        boolean placed = this.template.placeInWorld(level, origin, origin,
                new StructurePlaceSettings(), RandomSource.create(roomSeed(chunkPos.x(), chunkPos.z())),
                PLACE_FLAGS);
        int room = ROOMS.incrementAndGet();
        if (room == 1 || room % LOG_EVERY == 0) {
            InfinityMod.LOGGER.info("[g13] peace room #{} at {} (chunk [{}, {}]) placed={} size={}",
                    room, origin, chunkPos.x(), chunkPos.z(), placed, this.template.getSize());
        }
    }

    /** Deterministic per-room RNG seed (the template has no random palettes, but stays reproducible). */
    public static long roomSeed(int chunkX, int chunkZ) {
        return chunkX * 0x9E3779B1L ^ chunkZ * 0x85EBCA77L;
    }

    /** The 1.16 {@code getSpawnHeight()}; the port's actual arrival point is inside a room. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return G13Rooms.SPAWN_HEIGHT;
    }

    /** The original returns 0: the bedrock fill is not heightmapped. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return G13Rooms.MIN_Y;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(G13Rooms.MIN_Y, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public int getGenDepth() {
        return G13Rooms.GEN_DEPTH;
    }

    @Override
    public int getMinY() {
        return G13Rooms.MIN_Y;
    }

    @Override
    public int getSeaLevel() {
        return G13Rooms.MIN_Y;
    }

    /** G13 has no vanilla structures; its only structure is the template placed per chunk. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G13 llama (" + G13Rooms.describe() + ")");
    }

    /** The template this generator places, or {@code null} when it could not be loaded. */
    @Nullable
    public StructureTemplate template() {
        return this.template;
    }

    @Override
    public String toString() {
        return "G13LlamaGenerator[" + G13Rooms.describe() + ", template="
                + (this.template == null ? "missing" : this.template.getSize()) + "]";
    }
}
