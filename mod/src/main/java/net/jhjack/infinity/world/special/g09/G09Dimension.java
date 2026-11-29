package net.jhjack.infinity.world.special.g09;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G09} — {@code /warp chess} (id {@link SpecialDimensionIds#G09}).
 *
 * <p>A {@code NormalDimension}: ordinary overworld terrain, with every block and living entity whose
 * {@code (x ^ y ^ z) & 1} is 1 rendered pure black ({@link G09Chess}). Server side this is therefore
 * the plain overworld preset:
 *
 * <ul>
 *   <li>{@link #createType} → {@link SpecialDimensionSettings#normalType};</li>
 *   <li>{@link #createGenerator} → {@link SpecialDimensionSettings#overworldGenerator}: real vanilla
 *       multi-noise biomes and {@code minecraft:overworld} noise settings, so the checkerboard lies
 *       over actual hills, rivers and trees (20w14's {@code NormalDimension} terrain), not over the
 *       old stone/water approximation;</li>
 *   <li>{@link #usesGeneratedBiomes()} is {@code false}: the overworld generator brings its own
 *       vanilla biome source, so this id registers no {@code _generated} biomes;</li>
 *   <li>default spawn ({@code SpawnFinder}).</li>
 * </ul>
 *
 * <p>Client side, {@code BatchCBlockTintMixin} / {@code BatchCIndigoTintMixin} /
 * {@code BatchCEntityTintMixin} apply {@link G09Chess#argb(int, int, int)} when the level is
 * {@code infinity:dim_94341406}. The effect is visual only, exactly like the original; fluids stay
 * untinted because 26.3 renders them outside the block renderer.
 */
public final class G09Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light. */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    private static final G09Dimension INSTANCE = new G09Dimension();

    private G09Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G09Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G09;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G09);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // The real overworld generator; `biomeSource` is the framework's fixed-biome placeholder and
        // is deliberately unused (see usesGeneratedBiomes()).
        return SpecialDimensionSettings.overworldGenerator(server);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        return "G09Dimension[chess, id=" + id() + "]";
    }
}
