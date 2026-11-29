package net.jhjack.infinity.world.special.g10;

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
 * 20w14inf's {@code G10} — {@code /warp blacklight} (id {@link SpecialDimensionIds#G10}).
 *
 * <p>A {@code NormalDimension} whose only change is {@code modifyLightmapColor}: the finished
 * lightmap colour is inverted, so daylight is black and caves/night are bright ({@link G10Blacklight}).
 * The terrain is therefore the plain overworld preset:
 *
 * <ul>
 *   <li>{@link #createType} → {@link SpecialDimensionSettings#normalType} (sky light on, ambient 0 —
 *       the sky still darkens/brightens with the world clock, which is what keeps the inversion
 *       moving);</li>
 *   <li>{@link #createGenerator} → {@link SpecialDimensionSettings#overworldGenerator}: the real
 *       vanilla overworld generator, matching 20w14's {@code NormalDimension}. Blacklight needs real
 *       caves to light up, so the noise terrain is the point of this dimension, not decoration;</li>
 *   <li>{@link #usesGeneratedBiomes()} is {@code false}: the overworld generator carries its own
 *       vanilla biome source; no {@code _generated} biomes are registered for this id;</li>
 *   <li>default spawn ({@code SpawnFinder}).</li>
 * </ul>
 *
 * <p>Client side, {@code net.jhjack.infinity.mixin.batchc.BatchCBlacklightMixin} takes over
 * {@code Lightmap#render} for {@code infinity:dim_1174283440} only: it rebuilds the 16x16 lightmap
 * with the existing Java shader port and inverts every texel, then uploads it through a private
 * {@code DynamicTexture}. The gate is {@code BatchCState#isBlacklight()}, i.e. the dimension id.
 */
public final class G10Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light. */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    private static final G10Dimension INSTANCE = new G10Dimension();

    private G10Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G10Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G10;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G10);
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
        return "G10Dimension[" + G10Blacklight.describe() + ", id=" + id() + "]";
    }
}
