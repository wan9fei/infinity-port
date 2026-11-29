package net.jhjack.infinity.world.special.g34;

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
import net.minecraft.world.level.block.FireBlock;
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
 * The chunk generator of 20w14inf's {@code G34} ({@code /warp message}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G34}): an empty world whose {@code z = 0}
 * chunk row spells {@code " We apologise for the inconvenience."} in fire.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G34.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     void buildSurfaceAndBedrock(..) { }                 // void
 *     int  getSpawnHeight() { return 30; }
 *     void fillFromNoise(LevelAccessor l, ChunkAccess chunk) {
 *         if (chunk.getPos().z == 0) printChar(chunk, chunk.getPos().x);
 *     }
 *     void applyCarvers(..) { }
 *     void applyBiomeDecoration(..) { }                   // no super: the void biome has nothing to place
 *     int  getBaseHeight(..) { return 0; }
 *     BlockGetter getBaseColumn(..) { return EmptyBlockGetter.INSTANCE; }
 * }
 * </pre>
 * One character per chunk, glyphs from {@link G34FireFont}, every lit pixel stamped as a 2×2×2 cube of
 * fire with the five "hanging fire" flags set ({@code north/south/east/west/up}) so the blocks keep
 * burning without support - exactly the state of the original.
 *
 * <h2>26.3 mapping</h2>
 * {@code fillFromNoise}/{@code buildSurfaceAndBedrock} were folded into
 * {@link ChunkGenerator#buildTerrain} (see {@code FlatLevelSource}), so the text is stamped there: the
 * chunk is still a {@code ProtoChunk} at that point, {@code setBlockState(pos, state, 0)} performs no
 * neighbour updates and the fire therefore cannot be extinguished by the terrain pass.
 *
 * <p>Like {@code G06ShapesGenerator} this generator keeps its own structure state (flat, empty): the
 * original declares no structures and the {@code minecraft:the_void} biome has none.
 */
public final class G34MessageGenerator extends ChunkGenerator {

    public static final MapCodec<G34MessageGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G34MessageGenerator::new));

    /** 1.16 world bottom / height of the hard-coded dimensions. */
    public static final int MIN_Y = 0;
    public static final int GEN_DEPTH = 256;
    /** {@code NoneGeneratorSettings} has no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = 30;

    /** 1.16 {@code chunk.setBlockState(pos, state, false)}: write without neighbour updates. */
    private static final int PLACE_FLAGS = 0;

    private G34MessageGenerator(BiomeSource biomeSource) {
        super(biomeSource);
    }

    /** The generator of this dimension: a void world with the {@code the_void} biome. */
    public static G34MessageGenerator theVoid(HolderGetter<Biome> biomes) {
        return new G34MessageGenerator(new FixedBiomeSource(biomes.getOrThrow(Biomes.THE_VOID)));
    }

    // ---------------------------------------------------------------------------------------
    // The fire state
    // ---------------------------------------------------------------------------------------

    /**
     * {@code G34.Generator.STATE}.
     *
     * <p>Held in a nested class so that merely loading {@link G34MessageGenerator} (or its constants,
     * which the unit tests do) does not initialise the block registry: the state is only built when a
     * chunk is actually generated. {@code HANGING_FIRE_FLAGS} documents the snapshot's literal {@code 0}
     * for {@code setBlockState}'s "moved" flag - the port uses the 26.3 flag {@code 0} for the same
     * "no neighbour updates" reason.
     */
    private static final class Fire {

        private static final BlockState STATE = Blocks.FIRE.defaultBlockState()
                .setValue(FireBlock.NORTH, true)
                .setValue(FireBlock.SOUTH, true)
                .setValue(FireBlock.EAST, true)
                .setValue(FireBlock.WEST, true)
                .setValue(FireBlock.UP, true);

        private Fire() {}
    }

    /** The block of one lit pixel: the original's fire state. */
    public static BlockState fireState() {
        return Fire.STATE;
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** Void terrain, but {@code fillFromNoise}'s text is stamped while the chunk is still writable. */
    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        printChunk(chunk);
        return CompletableFuture.completedFuture(chunk);
    }

    /** The original's {@code applyBiomeDecoration} is empty (it does not even call {@code super}). */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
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
        text.add("Infinity G34 message (" + G34FireFont.MESSAGE_CHUNKS + " chars, "
                + G34FireFont.MESSAGE_FIRE_BLOCKS + " fire blocks at x=0.." + G34FireFont.maxX()
                + ", y=" + G34FireFont.minY() + ".." + G34FireFont.maxY() + ")");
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

    /** No structures: the original declares none and {@code the_void} has none. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    // ---------------------------------------------------------------------------------------
    // The text
    // ---------------------------------------------------------------------------------------

    /** {@code if (chunk.getPos().z == 0) printChar(chunk, chunk.getPos().x);} */
    private void printChunk(ChunkAccess chunk) {
        ChunkPos chunkPos = chunk.getPos();
        if (!G34FireFont.isTextChunk(chunkPos.x(), chunkPos.z())) {
            return;
        }
        int printed = printChar(chunk, chunkPos.x());
        if (printed > 0) {
            int logged = LOGGED.incrementAndGet();
            if (logged <= 8) {
                InfinityMod.LOGGER.info("[g34] char {} '{}' -> {} fire block(s) in chunk {}",
                        chunkPos.x(), G34FireFont.MESSAGE.charAt(chunkPos.x()), printed, chunkPos);
            } else {
                InfinityMod.LOGGER.debug("[g34] char {} '{}' -> {} fire block(s) in chunk {}",
                        chunkPos.x(), G34FireFont.MESSAGE.charAt(chunkPos.x()), printed, chunkPos);
            }
        }
    }

    /**
     * Stamps one character of {@link G34FireFont#MESSAGE} into {@code chunk}.
     *
     * @return the number of fire blocks written (0 for a space, or for a chunk outside the message)
     */
    public static int printChar(ChunkAccess chunk, int charIndex) {
        if (!G34FireFont.isTextChunk(charIndex, chunk.getPos().z())) {
            return 0;
        }
        char glyph = G34FireFont.MESSAGE.charAt(charIndex);
        BlockState fire = Fire.STATE;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int written = 0;
        for (int row = 0; row < G34FireFont.GLYPH_ROWS; row++) {
            int y = G34FireFont.pixelY(row);
            for (int col = 0; col < G34FireFont.GLYPH_COLS; col++) {
                if (!G34FireFont.pixel(glyph, row, col)) {
                    continue;
                }
                int x = G34FireFont.pixelX(charIndex, col);
                // The eight corners of the original's 2x2x2 cube, in its order.
                written += set(chunk, pos, x, y, G34FireFont.PLANE_Z, fire);
                written += set(chunk, pos, x + 1, y, G34FireFont.PLANE_Z + 1, fire);
                written += set(chunk, pos, x + 1, y, G34FireFont.PLANE_Z, fire);
                written += set(chunk, pos, x, y, G34FireFont.PLANE_Z + 1, fire);
                written += set(chunk, pos, x, y + 1, G34FireFont.PLANE_Z, fire);
                written += set(chunk, pos, x + 1, y + 1, G34FireFont.PLANE_Z + 1, fire);
                written += set(chunk, pos, x + 1, y + 1, G34FireFont.PLANE_Z, fire);
                written += set(chunk, pos, x, y + 1, G34FireFont.PLANE_Z + 1, fire);
            }
        }
        return written;
    }

    /**
     * One {@code chunk.setBlockState(pos, state, 0)} of the original.
     *
     * <p>The {@code 2x2x2} cubes of two neighbouring pixels overlap in their shared face, so a block
     * can be written twice; the second write is skipped so the reported count is the number of
     * <i>distinct</i> fire blocks (2888 for the whole message).
     */
    private static int set(ChunkAccess chunk, BlockPos.MutableBlockPos pos, int x, int y, int z,
                           BlockState state) {
        pos.set(x, y, z);
        if (chunk.getBlockState(pos) == state) {
            return 0;
        }
        chunk.setBlockState(pos, state, PLACE_FLAGS);
        return 1;
    }

    /** Bounded INFO diagnostics (the first few chunks of a session). */
    private static final java.util.concurrent.atomic.AtomicInteger LOGGED =
            new java.util.concurrent.atomic.AtomicInteger();

    @Override
    public String toString() {
        return "G34MessageGenerator[void, message=" + G34FireFont.MESSAGE.length()
                + " chars, fire=" + G34FireFont.MESSAGE_FIRE_BLOCKS + ", minY=" + MIN_Y
                + ", depth=" + GEN_DEPTH + "]";
    }
}
