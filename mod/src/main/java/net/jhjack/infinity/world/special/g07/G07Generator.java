package net.jhjack.infinity.world.special.g07;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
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
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G07} ({@code /warp credits}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G07}): the game's credits, printed
 * flat in netherite at {@code y = 20}.
 *
 * <h2>Original</h2>
 * <pre>
 * G07.Generator#fillFromNoise: for the four 8x8 sub-cells of the chunk
 *     tryPrintChar(chunk, chunkZ*2, chunkX*2, k, l) with (k, l) in {(0,0), (1,0), (0,1), (1,1)}
 *     CharFeature.place(new BlockPos(8*k, 20, 8*l), CharConfiguration(SPONGE_PROVIDER, char, ROT_90_X_NEG))
 *     the consumer writes Blocks.NETHERITE_BLOCK (the sponge provider is never used).
 * G07#createRandomLevelGenerator uses Biomes.THE_VOID; G07.Generator#getSpawnHeight() = 30;
 * getBaseHeight() = 0; no decoration, no carvers, no structures.
 * </pre>
 *
 * <p>The geometry (which cell holds which character, and which pixels of its 8x8 glyph are lit) lives
 * in {@link G07Credits}; this class only turns it into blocks. Everything is a pure function of
 * {@code (x, z)}, so the world is identical for every seed and every session.
 */
public final class G07Generator extends ChunkGenerator {

    /** Registered name of this generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g07_credits");

    /** Only the biome source is needed to rebuild the generator: the text is a constant. */
    public static final MapCodec<G07Generator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G07Generator::new));

    /** 1.16 world bottom. */
    public static final int MIN_Y = 0;
    /** 1.16 world height: the text sits at {@code y = 20}, everything else is void. */
    public static final int GEN_DEPTH = 256;
    /** {@code NoneGeneratorSettings}: no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int ORIGINAL_SPAWN_HEIGHT = 30;

    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /** Registers the codec (see {@code G01Generator#register()} for why this is guarded). */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            if (!BuiltInRegistries.CHUNK_GENERATOR.containsKey(ID)) {
                Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
                InfinityMod.LOGGER.info("[g07] registered chunk generator {} (credits)", ID);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g07] could not register the chunk generator codec {}: {}",
                    ID, t.toString());
        }
    }

    /**
     * @param biomeSource the dimension's biome source ({@code minecraft:the_void}); the terrain is a
     *                    constant, but {@code ChunkGenerator} requires one
     */
    public G07Generator(BiomeSource biomeSource) {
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
     * Writes the single netherite layer.
     *
     * <p>Only {@code y = 20} can contain a block, so the column loop the 1.16 {@code fillFromNoise}
     * wrote block by block collapses into one layer per column: 256 {@code blockAt} calls per chunk
     * instead of 65536, which matters because the text spans 124×214 chunks.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        ChunkPos chunkPos = chunk.getPos();
        int x0 = chunkPos.getMinBlockX();
        int z0 = chunkPos.getMinBlockZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int localX = 0; localX < 16; localX++) {
            int x = x0 + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = z0 + localZ;
                if (!G07Credits.isBlock(x, G07Credits.LAYER_Y, z)) {
                    continue;
                }
                BlockState state = Blocks.NETHERITE_BLOCK.defaultBlockState();
                chunk.setBlockState(pos.set(x, G07Credits.LAYER_Y, z), state, 0);
                worldSurface.update(localX, G07Credits.LAYER_Y, localZ, state);
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The 1.16 {@code applyBiomeDecoration}: G07 has no features. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    /** G07 has no structures in the original. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    /** The y above the text at this column, or {@code minY} when there is none (original: 0). */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        int top = heightAccessor.getMinY() + heightAccessor.getHeight() - 1;
        for (int y = top; y >= heightAccessor.getMinY(); y--) {
            if (type.isOpaque().test(blockAt(x, y, z))) {
                return y + 1;
            }
        }
        return heightAccessor.getMinY();
    }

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

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G07 credits (" + G07Credits.lineCount() + " lines, y="
                + G07Credits.LAYER_Y + ", " + G07Font.size() + " glyphs)");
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

    /** The 1.16 {@code getSpawnHeight()}, clamped into the world. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        int min = heightAccessor.getMinY() + 1;
        int max = heightAccessor.getMinY() + heightAccessor.getHeight() - 2;
        return Math.max(min, Math.min(max, ORIGINAL_SPAWN_HEIGHT));
    }

    // ---------------------------------------------------------------------------------------
    // The text
    // ---------------------------------------------------------------------------------------

    /** {@code minecraft:netherite_block} on the credits layer, air everywhere else. */
    public BlockState blockAt(int x, int y, int z) {
        if (y == G07Credits.LAYER_Y && G07Credits.isBlock(x, y, z)) {
            return Blocks.NETHERITE_BLOCK.defaultBlockState();
        }
        return Blocks.AIR.defaultBlockState();
    }

    @Override
    public String toString() {
        return "G07Generator[credits, lines=" + G07Credits.lineCount() + ", y="
                + G07Credits.LAYER_Y + ", minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
