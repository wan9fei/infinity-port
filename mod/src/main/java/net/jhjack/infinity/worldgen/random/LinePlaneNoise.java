package net.jhjack.infinity.worldgen.random;

import java.util.Optional;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;

/**
 * Builds the 26.3 {@link NoiseGeneratorSettings} of a line/plane dimension in pure code.
 *
 * <h2>Why the terrain settings exist at all</h2>
 *
 * <p>A line/plane dimension is an <b>air world</b>: the noise router's {@code final_density} is a
 * negative constant, so the noise generator itself writes nothing (exactly the rare void preset's
 * router, see {@link RandomWorldPlan#voidRouter()}). The visible terrain — the deterministic
 * families of straight lines and planes — is placed by
 * {@code worldgen/feature/LinePlaneFeature}, i.e. by a real 26.3 placed feature. Doing it that way
 * rather than through a custom {@code DensityFunction} is the route this port chose; see
 * {@code docs/research/76-line-plane-dimension.md} for the A/B comparison.
 *
 * <p>A dimension still needs a {@link NoiseGeneratorSettings} object (the
 * {@code NoiseBasedChunkGenerator} delegate, the dimension type's build height and the surface
 * material all read it), so this class provides the minimal air-world settings:
 *
 * <ul>
 *   <li>{@code noise = (-64, 384)}: the overworld shape every random dimension uses
 *       ({@link LinePlaneDimensions#MIN_Y}/{@link LinePlaneDimensions#HEIGHT});</li>
 *   <li>{@code default_block} = the dimension's own material — the state the line/plane feature
 *       writes. It is resolved by the caller through {@code ShapeMaterial.solidFallback} so it is
 *       always an occluding, block-entity-free full block;</li>
 *   <li>{@code default_fluid} = water, but the sea level is {@link LinePlaneDimensions#SEA_LEVEL}
 *       {@code = min_y}, i.e. no layer is below sea level, so the fluid rule never runs and the
 *       world really is air;</li>
 *   <li>{@code material_rule} = the live {@code minecraft:overworld} rule (a data pack that changes
 *       it is honoured; with the void router it has nothing to paint);</li>
 *   <li>no aquifers, no legacy random source, the overworld's spawn targets, mob generation on.</li>
 * </ul>
 *
 * <p>Keep the build height here and in the dimension type ({@code DimensionTypeFactory}) in sync;
 * both read {@link LinePlaneDimensions}.
 */
public final class LinePlaneNoise {

    private LinePlaneNoise() {}

    /**
     * The air-world {@link NoiseGeneratorSettings} of a line/plane dimension.
     *
     * @param registries {@code server.registryAccess()} with the worldgen registries loaded
     * @param material   the deterministic solid block the geometry is made of, already resolved
     *                   through {@code ShapeMaterial.solidFallback}; it becomes the settings'
     *                   {@code default_block} so {@code /infinity sample}'s "expected ground" and the
     *                   written blocks cannot drift apart
     */
    public static NoiseGeneratorSettings settings(RegistryAccess registries, BlockState material) {
        NoiseGeneratorSettings overworld = registries.lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        NoiseRouter router = RandomWorldPlan.voidRouter();
        return new NoiseGeneratorSettings(
                new NoiseSettings(LinePlaneDimensions.MIN_Y, LinePlaneDimensions.HEIGHT),
                material,
                Blocks.WATER.defaultBlockState(),
                router,
                overworld.materialRule(),
                overworld.spawnTarget(),
                LinePlaneDimensions.SEA_LEVEL,
                false,                                  // mob generation stays on
                Optional.empty(),                       // no aquifers: there is no terrain to flood
                false,                                  // legacy_random_source
                NoiseGeneratorSettings.DebugFunctions.EMPTY);
    }
}
