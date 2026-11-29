package net.jhjack.infinity.world.special.g38;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G38} — {@code /warp decay} (id {@link SpecialDimensionIds#G38}).
 *
 * <p>A {@code NormalDimension}: ordinary overworld terrain, then increasingly destructive random block
 * swaps the further a chunk is from the spawn chunk ({@link G38DecayPass}). Near the origin the world is
 * untouched, which is also why the normal {@code SpawnFinder} arrival works here.
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li><b>Terrain</b>: the <b>real</b> overworld generator
 *       ({@link SpecialDimensionSettings#overworldGenerator}) — the swaps shred genuine overworld
 *       terrain (water included, exactly like the original).</li>
 *   <li><b>Pass</b>: {@link G38DecayPass} from {@link #decorate}, the tail of
 *       {@code ChunkGenerator#applyBiomeDecoration}.</li>
 *   <li><b>Biomes</b>: {@link #usesGeneratedBiomes()} is {@code false}; vanilla multi-noise biomes.</li>
 *   <li><b>DimensionType</b>: {@link SpecialDimensionSettings#normalType}.</li>
 *   <li><b>Spawn</b>: the generic {@code SpawnFinder} arrival (the spawn chunk is never decayed).</li>
 * </ul>
 *
 * <p>The original crashes once a chunk's squared distance overflows an {@code int} (≈ 741 000 blocks
 * from the origin) because {@code nextInt(negative)} throws; the port keeps the formula but computes it
 * in 64 bits and clamps the bound ({@link G38Decay#swapCountBound(long)}).
 */
public final class G38Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light (the overworld's). */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    private static final G38Dimension INSTANCE = new G38Dimension();

    private G38Dimension() {}

    /** Called by {@link SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    public static G38Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G38;
    }

    @Override
    public String name() {
        return "decay";
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        return SpecialDimensionSettings.overworldGenerator(server);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public void decorate(WorldGenLevel level, ChunkAccess chunk) {
        G38DecayPass.apply(level, chunk);
    }
}
