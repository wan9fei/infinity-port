package net.jhjack.infinity.world.special.g30;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G30} - {@code /warp slime} (id {@link SpecialDimensionIds#G30}).
 *
 * <p>The original is a {@code NormalDimension}: the ordinary overworld (generator, biomes, sea,
 * DimensionType) whose only twist is that {@code applyBiomeDecoration} paints a ten-block slime layer
 * over every column after the normal decoration.
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: the <b>real</b> overworld generator
 *       ({@link SpecialDimensionSettings#overworldGenerator}) — vanilla multi-noise biomes plus the
 *       {@code minecraft:overworld} noise settings, i.e. hills, oceans, rivers and trees as in the
 *       original. The earlier port used a stone/water {@code InfinityChunkGenerator} with the
 *       {@code _generated} biomes, which is why the dimension looked like a random ground world
 *       instead of the overworld it is supposed to be.</li>
 *   <li><b>Pass</b>: {@link G30SlimePass} from {@link #decorate}, the tail of
 *       {@code ChunkGenerator#applyBiomeDecoration} — the 26.3 seam for the original's
 *       {@code super.applyBiomeDecoration(region); ...slime...}.</li>
 *   <li><b>Biomes</b>: {@link #usesGeneratedBiomes()} is {@code false}; the overworld generator brings
 *       its own multi-noise source.</li>
 *   <li><b>DimensionType</b>: {@link SpecialDimensionSettings#normalType}.</li>
 *   <li><b>Spawn</b>: the generic {@code SpawnFinder} arrival (the slime layer is solid, so the search
 *       lands on top of it at the chunk it inspects - the same place a player would reach by walking).</li>
 * </ul>
 */
public final class G30Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light. */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    private static final G30Dimension INSTANCE = new G30Dimension();

    private G30Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G30Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G30;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G30);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The biomeSource is the fixed placeholder of a dimension without generated biomes; the real
        // overworld generator builds the vanilla multi-noise source itself.
        return SpecialDimensionSettings.overworldGenerator(server);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public void decorate(WorldGenLevel level, ChunkAccess chunk) {
        G30SlimePass.apply(level, chunk);
    }
}
