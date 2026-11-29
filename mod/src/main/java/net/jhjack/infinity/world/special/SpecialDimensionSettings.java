package net.jhjack.infinity.world.special;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.core.GeneratorSpec;
import net.jhjack.infinity.registry.DimensionTypeFactory;
import net.jhjack.infinity.worldgen.InfinityChunkGenerator;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/**
 * Reusable building blocks for G-series dimensions that are "the normal overworld, but …".
 *
 * <p>Many of the 43 hard-coded dimensions are 20w14's {@code NormalDimension} subclasses: the same
 * terrain, sea and DimensionType as the overworld, with the twist living elsewhere (G40's holes, G14's
 * colour filter, G20's retro textures, …). Without these helpers every batch would copy the same
 * 20-line {@code DimensionType} constructor and the same stone/water {@link GeneratorSpec}.
 *
 * <p>Anything that is not overworld-shaped should ignore this class and build its own type/generator
 * (see {@code g06.G06Dimension} for the void case).
 */
public final class SpecialDimensionSettings {

    /**
     * The vanilla-overworld generator settings of a special dimension: sea level 63, vanilla biome /
     * river size, stone under water.
     *
     * <p>Note that this is the <b>1.16 overworld</b> block palette, not the random ground/liquid of a
     * {@code GeneratedDimension}; {@code GeneratorSpec#from(DimensionSpec)} must not be used for these
     * dimensions.
     */
    public static final GeneratorSpec OVERWORLD = new GeneratorSpec(
            GeneratorSpec.DEFAULT_SEA_LEVEL, GeneratorSpec.DEFAULT_BIOME_SIZE,
            GeneratorSpec.DEFAULT_RIVER_SIZE, "stone", GeneratorSpec.WATER, true);

    /** {@code NormalDimension} ambient light (the overworld's). */
    public static final float NORMAL_AMBIENT_LIGHT = 0.0F;

    private SpecialDimensionSettings() {}

    /**
     * The overworld-shaped {@code DimensionType}: overworld minY/height/logicalHeight, ambient light
     * 0, no ceiling, sky light, overworld attributes (fog, clouds, …) copied verbatim.
     */
    public static DimensionType normalType(Registry<DimensionType> registry) {
        DimensionType base = registry.getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
        return DimensionTypeFactory.createSpecial(base, base.minY(), base.height(),
                base.logicalHeight(), NORMAL_AMBIENT_LIGHT, false, true, base.attributes());
    }

    /**
     * The generic {@link InfinityChunkGenerator} with {@link #OVERWORLD} settings.
     *
     * @param holes true for G40-style dimensions: append {@code HolesPass} after the normal
     *              decoration
     */
    public static ChunkGenerator normalGenerator(BiomeSource biomeSource, DimensionSpec spec,
                                                 boolean holes) {
        return new InfinityChunkGenerator(biomeSource, spec.generatorSeed(),
                InfinityChunkGenerator.TYPE_SURFACE, OVERWORLD, spec.biomeSettingsSeed(), holes);
    }

    /**
     * The <b>real</b> overworld generator: vanilla multi-noise biomes plus
     * {@code minecraft:overworld} noise settings.
     *
     * <p>This is what 20w14's {@code NormalDimension} subclasses use — {@code NormalDimension}
     * returns the level's own overworld generator provider, so the easter eggs that say "the normal
     * overworld, but …" have real hills, rivers, oceans, trees, villages, correct water colour and
     * real overworld mobs. {@link #normalGenerator} only imitates that with a stone/water
     * {@code InfinityChunkGenerator} and was the reason G08/G25/G35/G40 looked like a random
     * ground/void world instead of the overworld.
     *
     * <p>{@code NoiseBasedChunkGenerator} is final, so the per-dimension gimmicks are applied by
     * {@link SpecialDimension#decorate} (the {@code ChunkGenerator#applyBiomeDecoration} tail hook).
     */
    public static ChunkGenerator overworldGenerator(MinecraftServer server) {
        RegistryAccess access = server.registryAccess();
        Holder<MultiNoiseBiomeSourceParameterList> preset = access
                .lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
        BiomeSource source = MultiNoiseBiomeSource.createFromPreset(preset);
        Holder<NoiseGeneratorSettings> settings = access
                .lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        return new NoiseBasedChunkGenerator(source, settings);
    }
}
