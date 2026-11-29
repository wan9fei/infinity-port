package net.jhjack.infinity.world.special.g26;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.jhjack.infinity.InfinityMod;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import org.jspecify.annotations.Nullable;

/**
 * The chunk generator of 20w14inf's {@code G26} ({@code /warp notes}): one layer of note blocks at
 * {@code y = 0}, its instrument and tone chosen by two noise fields.
 *
 * <p>See {@link G26NotePlan} for the transcribed original (and for the {@code NoteBlock} random-tick
 * chain that makes the layer play itself). This class adds the 26.3 plumbing and the noise stacks.
 *
 * <h2>Noise</h2>
 * 1.16 used two {@code PerlinSimplexNoise}s seeded from one {@code WorldgenRandom(levelSeed)}: the tone
 * noise with six octaves ({@code rangeClosed(-4, 1)}) and the instrument noise with eight
 * ({@code rangeClosed(-5, 2)}). 26.3 has no {@code PerlinSimplexNoise}, so both are rebuilt here as
 * normalised octave stacks of {@link SimplexNoise} — same octave counts, same draw order, same
 * {@code x / 4} sampling of the instrument field. The level seed of the original becomes the
 * dimension's {@code generatorSeed}, so the layer is deterministic per id and independent of the
 * world seed.
 */
public final class G26NotesGenerator extends ChunkGenerator {

    /** Registered name of the generator inside {@code BuiltInRegistries.CHUNK_GENERATOR}. */
    public static final Identifier ID = Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID, "g26_notes");

    /** Only the biome source is needed to rebuild the generator; its seed is the id's seed. */
    public static final MapCodec<G26NotesGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source")
                            .forGetter(generator -> generator.getBiomeSource())
            ).apply(instance, G26NotesGenerator::new));

    /** Original {@code getSpawnHeight()}. */
    public static final int SPAWN_HEIGHT = G26NotePlan.SPAWN_HEIGHT;

    /** Original {@code NoneGeneratorSettings} sea level: the void has no sea. */
    public static final int SEA_LEVEL = 0;

    /** {@code IntStream.rangeClosed(-4, 1)}: six tone octaves. */
    public static final int TONE_OCTAVES = 6;

    /** {@code IntStream.rangeClosed(-5, 2)}: eight instrument octaves. */
    public static final int INSTRUMENT_OCTAVES = 8;

    /** Guards the {@code CHUNK_GENERATOR} registration (bootstrap may run twice). */
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    /** Bounded INFO diagnostics for the first layers of a session. */
    private static final AtomicInteger LOGGED = new AtomicInteger();

    /** The tone field: six octaves, {@code x, z} in blocks. */
    private final Noise[] toneOctaves;

    /** The instrument field: eight octaves, sampled at {@code x/4, z/4}. */
    private final Noise[] instrumentOctaves;

    /**
     * @param biomeSource the dimension's biome source (the original fixes it to
     *                    {@code minecraft:the_void}); the layer does not read it
     */
    public G26NotesGenerator(BiomeSource biomeSource) {
        this(biomeSource, 0L);
    }

    /** The codec/canonical constructor: the same seed the dimension's spec carries. */
    public G26NotesGenerator(BiomeSource biomeSource, long seed) {
        super(biomeSource);
        // One RNG for both stacks, in the original's order: tone noises first, then instrument noises.
        RandomSource random = new LegacyRandomSource(seed);
        this.toneOctaves = new Noise[TONE_OCTAVES];
        for (int i = 0; i < TONE_OCTAVES; i++) {
            this.toneOctaves[i] = new SimplexNoise(random);
        }
        this.instrumentOctaves = new Noise[INSTRUMENT_OCTAVES];
        for (int i = 0; i < INSTRUMENT_OCTAVES; i++) {
            this.instrumentOctaves[i] = new SimplexNoise(random);
        }
    }

    /** Registers the codec, so {@code ChunkGenerator.CODEC} can resolve the level stem. */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            Registry.register(BuiltInRegistries.CHUNK_GENERATOR, ID, CODEC);
            InfinityMod.LOGGER.info("[worldgen] registered chunk generator {} ({})", ID,
                    G26NotePlan.describe());
        } catch (Throwable t) {
            REGISTERED.set(false);
            InfinityMod.LOGGER.warn("[worldgen] could not register {}: {}", ID, t.toString());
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
     * {@code fillFromNoise} of the original: one note block per column at {@code y = 0}, nothing else.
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
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int instruments = NoteBlockInstrument.values().length;
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);

        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int x = x0 + localX;
                int z = z0 + localZ;
                G26NotePlan.Column column = G26NotePlan.column(toneAt(x, z), instrumentAt(x, z),
                        instruments);
                BlockState state = Blocks.NOTE_BLOCK.defaultBlockState()
                        .setValue(NoteBlock.INSTRUMENT,
                                NoteBlockInstrument.values()[column.instrumentIndex()])
                        .setValue(NoteBlock.NOTE, column.note());
                chunk.setBlockState(cursor.set(x, G26NotePlan.NOTE_Y, z), state, 0);
                oceanFloor.update(localX, G26NotePlan.NOTE_Y, localZ, state);
                worldSurface.update(localX, G26NotePlan.NOTE_Y, localZ, state);
            }
        }

        int logged = LOGGED.incrementAndGet();
        if (logged <= 4) {
            InfinityMod.LOGGER.info("[g26] note layer of chunk [{}, {}]: {} blocks, {} instruments",
                    chunkPos.x(), chunkPos.z(), 256, instruments);
        } else {
            InfinityMod.LOGGER.debug("[g26] note layer of chunk [{}, {}] built", chunkPos.x(), chunkPos.z());
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The original's decoration is empty; deliberately no {@code super}. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
    }

    @Override
    public int getSpawnHeight(LevelHeightAccessor heightAccessor) {
        return SPAWN_HEIGHT;
    }

    /** The original returns 0: the layer is at the bottom of the world, not a surface. */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return G26NotePlan.NOTE_Y;
    }

    /** The original returns {@code EmptyBlockGetter}. */
    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return new NoiseColumn(G26NotePlan.NOTE_Y, new BlockState[0]);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        text.add("Infinity G26 " + G26NotePlan.describe());
    }

    @Override
    public int getGenDepth() {
        return 256;
    }

    @Override
    public int getMinY() {
        return 0;
    }

    @Override
    public int getSeaLevel() {
        return SEA_LEVEL;
    }

    /** No structures in the original. */
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structureSets,
                                                    RandomState randomState, long legacyLevelSeed) {
        return ChunkGeneratorStructureState.createForFlat(
                randomState, legacyLevelSeed, getOrigin(randomState), getBiomeSource(), Stream.empty());
    }

    // ---------------------------------------------------------------------------------------
    // Noise
    // ---------------------------------------------------------------------------------------

    /** {@code toneNoise.getValue(x, z, false)} of the original. */
    public double toneAt(int x, int z) {
        return sample(toneOctaves, x, z);
    }

    /** {@code instrumentNoise.getValue(x / 4.0F, z / 4.0F, false)} of the original. */
    public double instrumentAt(int x, int z) {
        return sample(instrumentOctaves, x * G26NotePlan.INSTRUMENT_FREQUENCY,
                z * G26NotePlan.INSTRUMENT_FREQUENCY);
    }

    /** Normalised octave sum in {@code [-1, 1]}; the 26.3 stand-in for {@code PerlinSimplexNoise}. */
    private static double sample(Noise[] octaves, double x, double z) {
        double sum = 0.0;
        double amplitude = 1.0;
        double frequency = 1.0;
        double normalisation = 0.0;
        for (Noise octave : octaves) {
            sum += octave.get(x * frequency, z * frequency) * amplitude;
            normalisation += amplitude;
            frequency *= 2.0;
            amplitude *= 0.5;
        }
        return sum / normalisation;
    }

    @Override
    public String toString() {
        return "G26NotesGenerator[" + G26NotePlan.describe() + ", toneOctaves=" + TONE_OCTAVES
                + ", instrumentOctaves=" + INSTRUMENT_OCTAVES + "]";
    }
}
