package net.jhjack.infinity.world.special.g14;

import java.util.Arrays;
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
 * 20w14inf's {@code G14} — {@code red} / {@code green} / {@code blue} (ids
 * {@link SpecialDimensionIds#G14_RED}, {@link SpecialDimensionIds#G14_GREEN},
 * {@link SpecialDimensionIds#G14_BLUE}).
 *
 * <h2>One class, three ids</h2>
 * This is the framework's example of the multi-id convention: the class has <b>no</b> single
 * {@code id()}; it holds one instance per colour and registers all three in {@code register()}.
 * {@link SpecialDimensions#IDS_TO_CLASSES} lists the same class three times,
 * {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()} loads it once, and
 * {@code forId} answers for all three ids.
 *
 * <h2>Behaviour (server side)</h2>
 * In the original each colour is a {@code NormalDimension} (ordinary overworld terrain) whose twist
 * is client-side only: the R/G/B channels of the frame are filtered by {@code G14.create(r,g,b)}.
 * The terrain part is therefore the <b>real</b> overworld generator —
 * {@link SpecialDimensionSettings#overworldGenerator} (vanilla multi-noise biomes +
 * {@code minecraft:overworld} noise settings) — and the overworld-shaped
 * {@link SpecialDimensionSettings#normalType}. That is exactly 20w14's {@code NormalDimension}; the
 * old stone/water {@code InfinityChunkGenerator} approximation is gone. Neither the generator nor the
 * type depends on the colour, so the three ids share this class and no per-colour field leaks into the
 * level stem.
 *
 * <p>{@link #usesGeneratedBiomes()} is {@code false} for all three ids: the overworld generator
 * carries its own vanilla biome source, so none of them registers {@code _generated} biomes.
 *
 * <h2>Behaviour (client side)</h2>
 * {@link #tint()} is the selector of {@code G14.getExtraTint / getEntityExtraTint /
 * getBrightnessDependentFogColor / modifyLightmapColor / getSunTint / getMoonTint}. The batch-D
 * mixins ({@code net.jhjack.infinity.mixin.batchd.G14*Mixin}) read it through
 * {@link G14ChannelFilter#selector(int)} and multiply the frame at the four 26.3 equivalents:
 *
 * <ul>
 *   <li>{@code ModelBlockRenderer#putQuadWithTint} — every block quad colour;</li>
 *   <li>{@code Lightmap#render} — the lightmap uniforms ({@code blockLightTint}, {@code skyLightColor},
 *       {@code ambientColor}), i.e. the original {@code modifyLightmapColor};</li>
 *   <li>{@code AtmosphericFogEnvironment#getBaseColor} — the fog colour, which the original replaced
 *       with the selector outright;</li>
 *   <li>{@code SkyRenderer#extractRenderState} — the sky dome colour (26.3's equivalent of the
 *       original's sun/moon tint, extended to the sky disc so the filter really covers the screen).</li>
 * </ul>
 *
 * <p>The selector channels are {@code 0}/{@code 1}, so applying the filter at several stages is
 * idempotent (see {@link G14ChannelFilter}). Fluids are not routed through the block renderer in
 * 26.3, so water/lava quads stay unfiltered — recorded in {@code OVERWORLD-A-REPORT.md}.
 */
public final class G14Dimension implements SpecialDimension {

    /** {@code G14.create(1,0,0)}. */
    public static final G14Dimension RED = new G14Dimension(SpecialDimensionIds.G14_RED, "red",
            1.0F, 0.0F, 0.0F);
    /** {@code G14.create(0,1,0)}. */
    public static final G14Dimension GREEN = new G14Dimension(SpecialDimensionIds.G14_GREEN, "green",
            0.0F, 1.0F, 0.0F);
    /** {@code G14.create(0,0,1)}. */
    public static final G14Dimension BLUE = new G14Dimension(SpecialDimensionIds.G14_BLUE, "blue",
            0.0F, 0.0F, 1.0F);

    private final int id;
    private final String name;
    private final float[] tint;

    private G14Dimension(int id, String name, float red, float green, float blue) {
        this.id = id;
        this.name = name;
        this.tint = new float[] {red, green, blue};
    }

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(RED);
        SpecialDimensionRegistry.register(GREEN);
        SpecialDimensionRegistry.register(BLUE);
    }

    /**
     * The instance of one of the three ids, or {@code null} for any other id (convenience for the
     * client hooks, which need the tint vector from a dimension id).
     */
    public static G14Dimension forId(int id) {
        if (id == SpecialDimensionIds.G14_RED) {
            return RED;
        }
        if (id == SpecialDimensionIds.G14_GREEN) {
            return GREEN;
        }
        if (id == SpecialDimensionIds.G14_BLUE) {
            return BLUE;
        }
        return null;
    }

    /** The channel filter {@code G14.create(r,g,b)} of this colour. */
    public float[] tint() {
        return Arrays.copyOf(tint, tint.length);
    }

    public float red() {
        return tint[0];
    }

    public float green() {
        return tint[1];
    }

    public float blue() {
        return tint[2];
    }

    @Override
    public int id() {
        return id;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public DimensionType createType(Registry<DimensionType> registry, DimensionSpec spec) {
        return SpecialDimensionSettings.normalType(registry);
    }

    @Override
    public ChunkGenerator createGenerator(MinecraftServer server, DimensionSpec spec,
                                          BiomeSource biomeSource) {
        // All three colours are the real overworld; `biomeSource` is the framework's fixed-biome
        // placeholder and is deliberately unused (see usesGeneratedBiomes()).
        return SpecialDimensionSettings.overworldGenerator(server);
    }

    @Override
    public boolean usesGeneratedBiomes() {
        return false;
    }

    @Override
    public String toString() {
        return "G14Dimension[" + name + ", id=" + id + ", tint=" + Arrays.toString(tint) + "]";
    }
}
