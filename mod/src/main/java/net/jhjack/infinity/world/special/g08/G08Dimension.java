package net.jhjack.infinity.world.special.g08;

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
 * 20w14inf's {@code G08} — {@code /warp colors} (id {@link SpecialDimensionIds#G08}).
 *
 * <p>A {@code NormalDimension}: the ordinary overworld terrain, sea and {@code DimensionType}, with
 * the twist entirely on the client — a four-quadrant colour multiplier centred on the origin
 * ({@link G08Quadrants}), giving the Microsoft-logo look. The server side therefore only has to say
 * "overworld, please":
 *
 * <ul>
 *   <li>{@link #createType} → {@link SpecialDimensionSettings#normalType} (overworld height,
 *       ambient light 0, no ceiling, sky light);</li>
 *   <li>{@link #createGenerator} → {@link SpecialDimensionSettings#overworldGenerator}: the
 *       <b>real</b> vanilla overworld generator (multi-noise biomes + {@code minecraft:overworld}
 *       noise settings). 20w14's {@code NormalDimension} returned the level's own overworld generator,
 *       so {@code colors} had real hills, rivers, oceans, trees and overworld mobs behind the tint;
 *       the old stone/water {@code InfinityChunkGenerator} approximation is gone;</li>
 *   <li>{@link #usesGeneratedBiomes()} is {@code false}: the overworld generator carries its own
 *       vanilla biome source, so the id's random {@code _generated} biomes are not registered at all
 *       (the {@code FixedBiomeSource} placeholder {@code DimensionManager} hands over is ignored);</li>
 *   <li>no fixed spawn and no platform: the world is the overworld, so {@code SpawnFinder} works
 *       exactly as it does for a random dimension.</li>
 * </ul>
 *
 * <p>Client side, {@code net.jhjack.infinity.mixin.batchc.BatchCBlockTintMixin},
 * {@code BatchCIndigoTintMixin} and {@code BatchCEntityTintMixin} multiply block/entity vertex
 * colours by {@link G08Quadrants#argb(int, int)} whenever the current level is
 * {@code infinity:dim_378547252}. That is visual only and id-gated in {@code BatchCState}.
 * Fluids are drawn by {@code FluidRenderer} (not through the block renderer), so 26.3 cannot tint
 * water/lava quads the way 1.16's {@code getExtraTint} did — see {@code OVERWORLD-A-REPORT.md}.
 */
public final class G08Dimension implements SpecialDimension {

    /** {@code NormalDimension} ambient light. */
    public static final float AMBIENT_LIGHT = SpecialDimensionSettings.NORMAL_AMBIENT_LIGHT;

    private static final G08Dimension INSTANCE = new G08Dimension();

    private G08Dimension() {}

    /** Called by {@link net.jhjack.infinity.world.special.SpecialDimensions#bootstrap()}. */
    public static void register() {
        SpecialDimensionRegistry.register(INSTANCE);
    }

    /** The shared instance (tests / diagnostics). */
    public static G08Dimension instance() {
        return INSTANCE;
    }

    @Override
    public int id() {
        return SpecialDimensionIds.G08;
    }

    @Override
    public String name() {
        return SpecialDimensionIds.name(SpecialDimensionIds.G08);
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
        return "G08Dimension[colors, id=" + id() + ", quadrants="
                + G08Quadrants.describe(G08Quadrants.Quadrant.RED) + "/"
                + G08Quadrants.describe(G08Quadrants.Quadrant.BLUE) + "/"
                + G08Quadrants.describe(G08Quadrants.Quadrant.GREEN) + "/"
                + G08Quadrants.describe(G08Quadrants.Quadrant.YELLOW) + "]";
    }
}
