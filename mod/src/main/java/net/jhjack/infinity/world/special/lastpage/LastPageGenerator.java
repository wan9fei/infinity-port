package net.jhjack.infinity.world.special.lastpage;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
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
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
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
 * The chunk generator of 20w14's {@code LastPage} dimension (id 1791460938): a void world whose only
 * content is the hidden message, printed in grass blocks on the y=20 floor.
 *
 * <h2>Original (1.16, deobfuscated {@code LastPage.Generator})</h2>
 * <pre>
 * void buildSurfaceAndBedrock(..) { }          // void
 * void fillFromNoise(..) {
 *     int i = chunkpos.x * 2;                   // first character column of this chunk
 *     int j = chunkpos.z * 2;                   // first text line of this chunk
 *     tryPrintChar(chunk, j, i, 0, 0);          // (line, column, +column, +line)
 *     tryPrintChar(chunk, j, i, 1, 0);
 *     tryPrintChar(chunk, j, i, 0, 1);
 *     tryPrintChar(chunk, j, i, 1, 1);
 * }
 * // tryPrintChar: line = lineBase + cellLine, column = columnBase + cellColumn; if both are inside the
 * // message, CharFeature.place(new BlockPos(8 * cellColumn, 20, 8 * cellLine), GRASS_BLOCK,
 * //                           OctahedralGroup.ROT_90_X_NEG)
 * int getSpawnHeight() { return 30; }
 * int getBaseHeight(..) { return 0; }
 * BlockGetter getBaseColumn(..) { return EmptyBlockGetter.INSTANCE; }
 * </pre>
 *
 * <p>So each chunk shows a 2×2 block of characters (chars {@code 2·chunkX .. 2·chunkX+1} of lines
 * {@code 2·chunkZ .. 2·chunkZ+1}), each character being an 8×8 grass-block bitmap at y=20 with the
 * glyph's rows running +z and its columns +x ({@code ROT_90_X_NEG} rotates EAST→EAST, DOWN→SOUTH). The
 * message therefore lies flat on the floor, reading east along a line and south across lines.
 *
 * <p>26.3 prints the glyphs in {@link #buildTerrain} (the port's equivalent of {@code fillFromNoise};
 * a void chunk needs no terrain pass) and keeps the decoration/spawn hooks empty like the original.
 */
public final class LastPageGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "lastpage");

    public static final MapCodec<LastPageGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(ChunkGenerator::getBiomeSource)
            ).apply(instance, LastPageGenerator::new));

    /** 1.16 world bottom of the dimension. */
    public static final int MIN_Y = 0;
    /** 1.16 world height: the original is a {@code NoneGeneratorSettings} world, 0..255. */
    public static final int GEN_DEPTH = 256;
    /** No sea: nothing but the message floor. */
    public static final int SEA_LEVEL = 0;
    /** The characters per chunk edge (2×2 characters per chunk). */
    public static final int CELLS_PER_CHUNK = 2;

    /** {@code Blocks.GRASS_BLOCK} of the original's {@code SimpleStateProvider}. */
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();

    public LastPageGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** The dimension's generator: the {@code the_void} biome, like the original's {@code a(THE_VOID)}. */
    public static LastPageGenerator withVoidBiome(HolderGetter<Biome> biomeLookup) {
        registerCodec();
        return new LastPageGenerator(
                new FixedBiomeSource(biomeLookup.getOrThrow(Biomes.THE_VOID)));
    }

    /** Guards {@link #registerCodec()}. */
    private static final java.util.concurrent.atomic.AtomicBoolean CODEC_REGISTERED =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Registers the codec lazily (see {@code G35RoomsGenerator#registerCodec()} for why it is not in
     * the dimension's {@code register()}).
     */
    public static void registerCodec() {
        if (!CODEC_REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} (LastPage)", ID);
        } catch (Throwable t) {
            InfinityMod.LOGGER.debug(
                    "[worldgen] could not register {}; LastPage still works in memory ({})", ID,
                    t.toString());
        }
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * Void terrain plus the message: the original's {@code fillFromNoise} prints the four characters
     * of the chunk, and there is nothing else to generate.
     */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        printMessage(chunk);
        return CompletableFuture.completedFuture(chunk);
    }

    /** The original's {@code applyBiomeDecoration} is empty: there is no decoration in this world. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
    }

    /** The original's {@code getSpawnHeight()}. */
    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return LastPageMessage.ORIGINAL_SPAWN_HEIGHT;
    }

    /** The original returns 0: the message is not terrain. */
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

    /** No structures in the original; a flat structure state with an empty stream. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(randomState, legacyLevelSeed,
                getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("LastPage: " + LastPageMessage.summary() + " at y=" + LastPageMessage.TEXT_Y);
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

    // ---------------------------------------------------------------------------------------
    // The message
    // ---------------------------------------------------------------------------------------

    /**
     * Prints this chunk's 2×2 characters, exactly the original's {@code tryPrintChar} grid.
     *
     * <p>Blocks are written straight into the {@link ChunkAccess} (the original's
     * {@code chunkaccess.setBlockState(..., false)}), so nothing outside the chunk is touched and no
     * neighbour update is queued.
     */
    public void printMessage(ChunkAccess chunk) {
        ChunkPos chunkPos = chunk.getPos();
        int minX = chunkPos.getMinBlockX();
        int minZ = chunkPos.getMinBlockZ();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int printed = 0;

        for (int cellLine = 0; cellLine < CELLS_PER_CHUNK; cellLine++) {
            int lineIndex = chunkPos.z() * CELLS_PER_CHUNK + cellLine;
            String text = LastPageMessage.line(lineIndex);
            if (text == null) {
                continue;
            }
            for (int cellColumn = 0; cellColumn < CELLS_PER_CHUNK; cellColumn++) {
                int columnIndex = chunkPos.x() * CELLS_PER_CHUNK + cellColumn;
                if (columnIndex < 0 || columnIndex >= text.length()) {
                    continue;
                }
                placeGlyph(chunk, cursor, text.charAt(columnIndex), minX + cellColumn * LastPageFont.WIDTH,
                        minZ + cellLine * LastPageFont.HEIGHT);
                printed++;
            }
        }
        if (printed > 0) {
            int logged = LOGGED.incrementAndGet();
            if (logged <= 12) {
                InfinityMod.LOGGER.info("[lastpage] printed {} character(s) in chunk [{}, {}]",
                        printed, chunkPos.x(), chunkPos.z());
            } else {
                InfinityMod.LOGGER.debug("[lastpage] printed {} character(s) in chunk [{}, {}]",
                        printed, chunkPos.x(), chunkPos.z());
            }
        }
    }

    /** Bounded INFO diagnostics for the first message chunks of a session (report evidence). */
    private static final java.util.concurrent.atomic.AtomicInteger LOGGED =
            new java.util.concurrent.atomic.AtomicInteger();

    /**
     * One 8×8 glyph at {@code (originX, TEXT_Y, originZ)}: glyph row {@code r} is the block row
     * {@code originZ + r} (the original's {@code ROT_90_X_NEG} turns DOWN into SOUTH) and glyph column
     * {@code c} is {@code originX + c} (EAST stays EAST).
     */
    private static void placeGlyph(ChunkAccess chunk, BlockPos.MutableBlockPos cursor, char c,
                                   int originX, int originZ) {
        for (int row = 0; row < LastPageFont.HEIGHT; row++) {
            for (int column = 0; column < LastPageFont.WIDTH; column++) {
                if (LastPageFont.pixel(c, column, row)) {
                    // Flag 0: a chunk-local write, like the original's setBlockState(..., false).
                    chunk.setBlockState(cursor.set(originX + column, LastPageMessage.TEXT_Y,
                            originZ + row), GRASS, 0);
                }
            }
        }
    }

    @Override
    public String toString() {
        return "LastPageGenerator[void, " + LastPageMessage.summary() + ", y="
                + LastPageMessage.TEXT_Y + "]";
    }
}
