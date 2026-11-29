package net.jhjack.infinity.world.special.g11;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensionSettings;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * 20w14inf's {@code G11} — {@code /warp darkness} (id {@link SpecialDimensionIds#G11}).
 *
 * <p>A {@code NormalDimension}: the ordinary overworld, but every block and living entity is tinted
 * with a grey multiplier that is 1 within 50 blocks of the origin, fades to 0 at 100 blocks and stays
 * 0 beyond ({@link G11Darkness}) — "no light outside the spawn area". The original additionally
 * returns {@code Vec3.ZERO} from {@code getBrightnessDependentFogColor}, i.e. black fog.
 *
 * <h2>26.3 mapping</h2>
 * <ul>
 *   <li>terrain/type: the plain overworld preset ({@link SpecialDimensionSettings#normalType},
 *       {@link SpecialDimensionSettings#overworldGenerator}) — G11 is a normal dimension, so it gets
 *       the real vanilla multi-noise terrain rather than the old stone/water approximation;</li>
 *   <li>black fog: 26.3 reads the fog colour from the {@code visual/fog_color} environment
 *       attribute, so {@link #createType} builds the normal overworld type and overrides just that
 *       attribute to black. Overworld biomes do not write {@code visual/fog_color} (only the nether
 *       and a few swamp/garden biomes do), so the dimension value is what the player sees for the
 *       normal biome set;</li>
 *   <li>{@link #usesGeneratedBiomes()} is {@code false}: the overworld generator brings its own
 *       vanilla biome source, so the id's random {@code _generated} biomes are not registered;</li>
 *   <li>the radial darkening is client-side:
 *       {@code net.jhjack.infinity.mixin.batchc.BatchCBlockTintMixin} /
 *       {@code BatchCIndigoTintMixin} / {@code BatchCEntityTintMixin} multiply by
 *       {@link G11Darkness#argb(int, int)} when the level is {@code infinity:dim_1210674279}. The
 *       original had no lightmap hook, so the sky stays visible (bright sky above a black world),
 *       which is what the research notes describe; fluids remain untinted (see
 *       {@code OVERWORLD-A-REPORT.md}).</li>
 * </ul>
 */
public final class G11Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light. */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    /** {@code G11.getBrightnessDependentFogColor(...) = Vec3.ZERO}. */
    public static final int FOG_COLOR = 0x000000;

    private static final G11Dimension INSTANCE = new G11Dimension();

    private G11Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G11Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G11;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G11);
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        EnvironmentAttributeMap attributes = EnvironmentAttributeMap.builder()
                .putAll(base.attributes())
                // G11.getBrightnessDependentFogColor -> Vec3.ZERO: pitch black fog.
                .set(EnvironmentAttributes.FOG_COLOR, ARGB.vector3fFromRGB24(FOG_COLOR))
                .build();
        return DimensionTypeFactory.createSpecial(base, base.minY(), base.height(),
                base.logicalHeight(), AMBIENT_LIGHT, /*hasCeiling=*/false, /*hasSkyLight=*/true,
                attributes);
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
        return "G11Dimension[" + G11Darkness.describe() + ", id=" + id() + "]";
    }
}
