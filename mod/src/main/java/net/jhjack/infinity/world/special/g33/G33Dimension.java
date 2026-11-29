package net.jhjack.infinity.world.special.g33;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/**
 * 20w14inf's {@code G33} - {@code /warp busy} (id {@link SpecialDimensionIds#G33}).
 *
 * <p>The original is a {@code NormalDimension}: the ordinary overworld generator with a custom
 * {@code BusyBiome} ("Biome For Player With No Time For Nonsense", parent {@code snowy_taiga}) whose
 * twelve ore entries are the finished blocks and redstone components instead of ores, at
 * {@code y < 128} in vanilla-style clusters. See {@link G33OreVeins} for the table and the algorithm,
 * and {@link G33BusyPass} for how the pass is appended to the normal decoration.
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: a real {@link NoiseBasedChunkGenerator} with the vanilla
 *       {@code minecraft:overworld} noise settings — the original generates the overworld's terrain, not
 *       a stone/water approximation. Unlike the other six dimensions of this batch the biome source is
 *       <b>fixed</b> (20w14's {@code BusyBiome} is the only biome of the dimension), so it is built here
 *       as a {@link FixedBiomeSource}.</li>
 *   <li><b>Biome</b>: {@code minecraft:snowy_taiga}, the original's parent biome, instead of a
 *       registered {@code busy} biome. That keeps the {@code _generated:<id>} registry untouched
 *       (ADR-013); the accepted cost is that snowy_taiga's own vanilla ores generate as well.</li>
 *   <li><b>Ores</b>: {@link G33BusyPass} runs the twelve {@link G33OreVeins.Kind}s at the tail of the
 *       vanilla decoration, the port's stand-in for the biome's {@code UNDERGROUND_ORES} features.</li>
 *   <li><b>DimensionType</b>: {@link SpecialDimensionSettings#normalType} (the original is a
 *       {@code NormalDimension}).</li>
 *   <li><b>Spawn</b>: the generic {@code SpawnFinder} arrival, which on real overworld terrain is the
 *       same kind of spot the 1.16 {@code NormalDimension.getSpawnPosInChunk} search produced.</li>
 * </ul>
 */
public final class G33Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light. */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    /**
     * The biome of the dimension: 20w14's {@code busy} biome has {@code snowy_taiga} as its parent, so
     * the closest vanilla biome is used without registering a new one.
     */
    public static final net.minecraft.resources.ResourceKey<Biome> BIOME = Biomes.SNOWY_TAIGA;

    private static final G33Dimension INSTANCE = new G33Dimension();

    /** The generator seed of the current level, used as the vein RNG salt; set by createGenerator. */
    private volatile long seed;

    private G33Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G33Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G33;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G33);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    /**
     * A real overworld {@link NoiseBasedChunkGenerator} pinned to the busy biome.
     *
     * <p>The {@code biomeSource} handed over by {@code DimensionManager} is the fixed placeholder of a
     * dimension without generated biomes — the same fixed biome this method builds itself, so the
     * parameter is deliberately unused here (the generator wants a {@link FixedBiomeSource} and the
     * holder lookup already happens in this method).
     */
    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        RegistryAccess access = server.registryAccess();
        Holder<Biome> busy = access.lookupOrThrow(Registries.BIOME).getOrThrow(BIOME);
        Holder<NoiseGeneratorSettings> settings = access.lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        // 1.16 placed the biome's ores through the feature system, whose decoration seed includes the
        // level seed; ServerLevel#getSeed() is the world generation seed, so the veins differ per world
        // and reproduce within one.
        this.seed = server.getWorldGenSettings().options().seed();
        return new NoiseBasedChunkGenerator(new FixedBiomeSource(busy), settings);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public void decorate(WorldGenLevel level, ChunkAccess chunk) {
        G33BusyPass.apply(level, chunk, seed);
    }

    /** The vein RNG salt of the current level: the level seed (tests / diagnostics). */
    long seed() {
        return seed;
    }
}
