package net.jhjack.infinity.worldgen.random;

import com.mojang.serialization.MapCodec;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.Nullable;

/**
 * M42-G sample generator: the vanilla noise generator with the finished chunk mirrored top-to-bottom
 * (see {@link MirrorTerrain}).
 *
 * <p>This is the {@code /infinity test inverted} sample ("inverted plain"). It is a <b>test
 * dimension</b>, not a random-dimension kind: nothing in {@code RandomWorldPlan},
 * {@code ResolvedPlan}, {@code ResolvedPlanResolver} or {@code PlanTuning} knows about it, its level
 * key is {@code infinity:test_inverted_*} (never {@code infinity:dim_<id>}), and therefore its random
 * pool weight is identically zero by construction (see the M42-G report).
 *
 * <h2>Terrain</h2>
 *
 * <p>{@code delegate} is a plain {@link NoiseBasedChunkGenerator} built from the caller's settings
 * (the test dimension uses a direct copy of the vanilla overworld settings and the overworld
 * multi-noise biome source, so the sample is "the overworld upside down", not a new terrain
 * vocabulary). {@link #buildTerrain} forwards to it and then applies
 * {@link MirrorTerrain#mirrorChunk}, which is where the inversion actually happens: terrain, material
 * rule (grass/dirt/sand/etc.) and carvers have all been painted by the delegate before the blocks
 * are swapped.
 *
 * <h2>Decoration</h2>
 *
 * <p>Structures, features and original-mob spawning are deliberately disabled: block-level mirroring
 * only works on a <em>finished</em> chunk, while features would be placed on the not-yet-mirrored
 * chunk and neighbours would later write their own (unmirrored) feature blocks into it. The sample
 * is the raw inverted landscape plus a hand-built arrival platform (see
 * {@code SampleDimensions}); it is not meant to be a pretend normal dimension.
 */
public final class InvertedTerrainGenerator extends ChunkGenerator {

    private final NoiseBasedChunkGenerator delegate;

    public InvertedTerrainGenerator(BiomeSource biomeSource, Holder<NoiseGeneratorSettings> settings) {
        super(biomeSource);
        this.delegate = new NoiseBasedChunkGenerator(biomeSource, settings);
    }

    /**
     * Never encoded: a runtime-built test dimension's level stem is not part of the world's
     * {@code WorldGenSettings}, so nothing serialises this generator. The codec accessor still has to
     * return a <b>registered</b> generator codec because 26.3 asks
     * {@code ChunkGenerator#getTypeNameForDataFixer()} for the chunk datafixer context on every chunk
     * load; the vanilla noise codec gives the correct legacy name ({@code minecraft:noise}).
     */
    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return NoiseBasedChunkGenerator.CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender,
                                                       RandomState randomState,
                                                       StructureManager structureManager,
                                                       BiomeManager biomeManager,
                                                       @Nullable WorldGenRegion carverBiomeRegion,
                                                       Set<Holder<Biome>> possibleBiomes) {
        return this.delegate.buildTerrain(chunk, blender, randomState, structureManager, biomeManager,
                        carverBiomeRegion, possibleBiomes)
                .thenApply(mirrored -> {
                    MirrorTerrain.mirrorChunk(mirrored);
                    return mirrored;
                });
    }

    /** Deliberately empty; see the class javadoc ("Decoration"). */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk,
                                     StructureManager structureManager) {
        // no features and no structure pieces in a mirrored sample
    }

    /** Deliberately empty: no structure starts are created for the sample. */
    @Override
    public void createStructures(RegistryAccess registryAccess,
                                 ChunkGeneratorStructureState structureState,
                                 StructureManager structureManager, ChunkAccess chunk,
                                 StructureTemplateManager templateManager, ResourceKey<Level> levelKey) {
        // no structures
    }

    /** Deliberately empty: there are no structure starts to reference. */
    @Override
    public void createReferences(WorldGenLevel level, StructureManager structureManager,
                                 ChunkAccess chunk) {
        // no structures
    }

    /** Deliberately empty: original-mob spawning assumes a normal heightfield. */
    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
        // no mobs at generation time
    }

    /** Deliberately empty: skips the vanilla feature-sorter validation for decoration we never run. */
    @Override
    public void validate() {
        // nothing to validate: decoration is disabled
    }

    /**
     * The first free height from above is the build limit + 1 for every column: the mirrored source
     * bedrock floor caps the chunk at {@code maxY - 1}, i.e. the first free Y is {@code maxY + 1}.
     */
    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor,
                             RandomState randomState) {
        return heightAccessor.getMaxY() + 1;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor,
                                     RandomState randomState) {
        return MirrorTerrain.mirrorColumn(
                this.delegate.getBaseColumn(x, z, heightAccessor, randomState),
                this.delegate.getMinY(), this.delegate.getGenDepth());
    }

    @Override
    public void addDebugScreenInfo(List<String> result, RandomState randomState, BlockPos feetPos,
                                   SamplerContext samplerContext) {
        this.delegate.addDebugScreenInfo(result, randomState, feetPos, samplerContext);
    }

    @Override
    public int getGenDepth() {
        return this.delegate.getGenDepth();
    }

    @Override
    public int getMinY() {
        return this.delegate.getMinY();
    }

    @Override
    public int getSeaLevel() {
        return this.delegate.getSeaLevel();
    }

    @Override
    public ChunkPos getOrigin(RandomState randomState) {
        // Structures are disabled, so the "origin chunk" only matters for structure placement math.
        return ChunkPos.ZERO;
    }

    /** The wrapped vanilla generator, for diagnostics and the {@code /infinity test} log line. */
    public NoiseBasedChunkGenerator delegate() {
        return this.delegate;
    }
}
