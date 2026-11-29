package net.jhjack.infinity.world.special.g12;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.shape.ColoredBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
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
import net.minecraft.world.level.block.Block;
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
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G12} ({@code /warp brand}, id
 * {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G12}).
 *
 * <h2>Original</h2>
 * <pre>
 * G12.Generator: two PerlinSimplexNoise fields (octaves -5..0) and a WorldgenRandom, all seeded from
 * an unseeded WorldgenRandom (i.e. different every server run). fillFromNoise places the four 8x8
 * cells of the chunk with placeFace(0,0), (0,8), (8,0), (8,8):
 *     d0 = (1 + face.getValue(chunkX, chunkZ, false)) * 16
 *     d1 = (1 + background.getValue(chunkX, chunkZ, false)) * 16
 *     random.setBaseChunkSeed(2*chunkX + i, 2*chunkZ + j)
 *     family / face colour / background colour drawn from it, then the FACE[64] mask decides
 *     which of the two blocks and which of the two heights each of the 8x8 columns uses.
 * G12#createRandomLevelGenerator uses Biomes.JUNGLE; getSpawnHeight() = 100; getBaseHeight() = 100;
 * no decoration, no carvers, no structures.
 * </pre>
 *
 * <h2>26.3 mapping</h2>
 * {@link G12Face} holds the mask, the height formula and the per-cell draw; this class supplies the
 * two noise fields and the block palette. The noise is rebuilt as what 1.16's {@code PerlinSimplexNoise}
 * is: six {@code SimplexNoise} octaves summed with weights {@code 2^i / 63} and inputs scaled by
 * {@code 2^-i} (see {@code PerlinSimplexNoise#getValue}), which is why the pillars still form the
 * same smooth 0..32 landscape.
 *
 * <p><b>Determinism.</b> The original seeds its noise from an unseeded {@code WorldgenRandom}, so G12
 * differed between server runs; the port fixes the seed at {@value #NOISE_SEED} — a batch requirement
 * ("确定性图案") and the only way the creeper face can be verified. Absolute heights therefore differ
 * from any particular 20w14 session, but not between sessions of the port.
 */
public final class G12Generator extends ChunkGenerator {

    /** Registered name of this generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID =
            Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g12_brand");

    /** Only the biome source is needed to rebuild the generator; the noise seed is a constant. */
    public static final MapCodec<G12Generator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G12Generator::new));

    /** 1.16 world bottom. */
    public static final int MIN_Y = 0;
    /** 1.16 world height: the face ends at Y 31, everything above is air. */
    public static final int GEN_DEPTH = 256;
    /** {@code NoneGeneratorSettings}: no sea. */
    public static final int SEA_LEVEL = 0;
    /** Original {@code getSpawnHeight()} / {@code getBaseHeight()}. */
    public static final int ORIGINAL_SPAWN_HEIGHT = 100;

    /** Fixed seed of the two simplex stacks (the original used an unseeded RNG). */
    public static final long NOISE_SEED = 0L;
    /** Octaves of the original {@code IntStream.rangeClosed(-5, 0)}. */
    public static final int OCTAVES = 6;
    /** 1.16 {@code highestFreqValueFactor = 1 / (2^6 - 1)}. */
    private static final double VALUE_FACTOR = 1.0 / ((1 << OCTAVES) - 1);

    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /** Registers the codec (see {@code G01Generator#register()} for why this is guarded). */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            if (!BuiltInRegistries.CHUNK_GENERATOR.containsKey(ID)) {
                Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
                InfinityMod.LOGGER.info("[g12] registered chunk generator {} (brand)", ID);
            }
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[g12] could not register the chunk generator codec {}: {}",
                    ID, t.toString());
        }
    }

    /** The six- octave "face" field of the original ({@code PerlinSimplexNoise face}). */
    private final SimplexNoise[] faceNoise;
    /** The six- octave "background" field. */
    private final SimplexNoise[] groundNoise;

    /**
     * Per-cell cache: a chunk has four cells but 65k block lookups, and
     * {@link #buildTerrain} needs every one of them. Values are pure functions of
     * {@code (cellX, cellZ)}, so dropping entries is always safe.
     */
    private final ConcurrentHashMap<Long, G12Face.Cell> cells = new ConcurrentHashMap<>();

    /** The 8×16 block palette, resolved on first use (touches the block registry). */
    private final BlockState[][] palette = buildPalette();

    /**
     * @param biomeSource the dimension's biome source ({@code minecraft:jungle}); the terrain is a
     *                    constant, but {@code ChunkGenerator} requires one
     */
    public G12Generator(BiomeSource biomeSource) {
        super(biomeSource);
        RandomSource random = RandomSource.create(NOISE_SEED);
        this.faceNoise = new SimplexNoise[OCTAVES];
        this.groundNoise = new SimplexNoise[OCTAVES];
        // Same construction order as the original: the face field first, then the background field,
        // both from the same RNG stream (PerlinSimplexNoise creates octave 0 first, then -1 .. -5).
        for (int octave = 0; octave < OCTAVES; octave++) {
            this.faceNoise[octave] = new SimplexNoise(random);
        }
        for (int octave = 0; octave < OCTAVES; octave++) {
            this.groundNoise[octave] = new SimplexNoise(random);
        }
    }

    private static BlockState[][] buildPalette() {
        BlockState[][] states = new BlockState[G12Face.FAMILY_COUNT][];
        for (int family = 0; family < G12Face.FAMILY_COUNT; family++) {
            List<Block> blocks = ColoredBlocks.GROUPS.get(family);
            BlockState[] familyStates = new BlockState[blocks.size()];
            for (int colour = 0; colour < familyStates.length; colour++) {
                familyStates[colour] = blocks.get(colour).defaultBlockState();
            }
            states[family] = familyStates;
        }
        return states;
    }

    // ---------------------------------------------------------------------------------------
    // ChunkGenerator contract
    // ---------------------------------------------------------------------------------------

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /** Writes the four 8×8 pillars of the chunk: the creeper face, one layer at a time. */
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
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int localX = 0; localX < 16; localX++) {
            int x = x0 + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = z0 + localZ;
                G12Face.Cell cell = cellAt(x >> 3, z >> 3);
                int k = x & (G12Face.CELL_BLOCKS - 1);
                int l = z & (G12Face.CELL_BLOCKS - 1);
                boolean face = G12Face.isFacePixel(k, l);
                double height = cell.heightAt(face);
                BlockState state = palette[cell.family()][cell.colourAt(face)];
                for (int y = G12Face.MIN_FILL_Y; y < G12Face.MAX_HEIGHT; y++) {
                    if (!G12Face.fills(y, height)) {
                        continue;
                    }
                    chunk.setBlockState(pos.set(x, y, z), state, 0);
                    oceanFloor.update(localX, y, localZ, state);
                    worldSurface.update(localX, y, localZ, state);
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The 1.16 {@code applyBiomeDecoration}: G12 has no features. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    /** G12 has no structures in the original. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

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
        int cellX = feetPos.getX() >> 3;
        int cellZ = feetPos.getZ() >> 3;
        G12Face.Cell cell = cellAt(cellX, cellZ);
        text.add("Infinity G12 brand (cell " + cellX + "," + cellZ + " family=" + cell.family()
                + " face=" + (int) cell.faceHeight() + " ground=" + (int) cell.groundHeight() + ")");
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
    // The face
    // ---------------------------------------------------------------------------------------

    /** The block at {@code (x, y, z)}: the cell's block up to its pillar height, air elsewhere. */
    public BlockState blockAt(int x, int y, int z) {
        if (y < G12Face.MIN_FILL_Y || y >= G12Face.MAX_HEIGHT) {
            return Blocks.AIR.defaultBlockState();
        }
        G12Face.Cell cell = cellAt(x >> 3, z >> 3);
        boolean face = G12Face.isFacePixel(x & (G12Face.CELL_BLOCKS - 1),
                z & (G12Face.CELL_BLOCKS - 1));
        if (!G12Face.fills(y, cell.heightAt(face))) {
            return Blocks.AIR.defaultBlockState();
        }
        return palette[cell.family()][cell.colourAt(face)];
    }

    /** The cached cell of {@code (cellX, cellZ)}. */
    public G12Face.Cell cellAt(int cellX, int cellZ) {
        long key = ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        G12Face.Cell cell = cells.get(key);
        if (cell != null) {
            return cell;
        }
        cell = G12Face.cell(cellX, cellZ, noise(faceNoise, cellX, cellZ),
                noise(groundNoise, cellX, cellZ));
        if (cells.size() > 8192) {
            // Bounded cache: values are pure, so a clear only costs a little recomputation.
            cells.clear();
        }
        cells.put(key, cell);
        return cell;
    }

    /** 1.16 {@code PerlinSimplexNoise#getValue(x, y, false)} over the given octave stack. */
    private static double noise(SimplexNoise[] octaves, double x, double z) {
        double sum = 0.0;
        double input = 1.0;
        double weight = VALUE_FACTOR;
        for (SimplexNoise octave : octaves) {
            sum += octave.get(x * input, z * input) * weight;
            input /= 2.0;
            weight *= 2.0;
        }
        return sum;
    }

    @Override
    public String toString() {
        return "G12Generator[brand, octaves=" + OCTAVES + ", noiseSeed=" + NOISE_SEED
                + ", minY=" + MIN_Y + ", depth=" + GEN_DEPTH + "]";
    }
}
