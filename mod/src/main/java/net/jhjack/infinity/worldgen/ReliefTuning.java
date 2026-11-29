package net.jhjack.infinity.worldgen;

import net.jhjack.infinity.InfinityMod;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseRouterData;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/**
 * Rebuilds the overworld-family terrain with a <b>reduced-amplitude</b> density graph.
 *
 * <p>This is the "reverse amplified" experiment. 26.3's amplified preset differs from the
 * default overworld in exactly three transforms ({@code TerrainProvider}):
 *
 * <pre>
 * amplified offset      : positive offset * 2, negative unchanged
 * amplified factor      : 1.25 - 6.25 / (factor + 5)      (about /9.5)
 * amplified jaggedness  : jaggedness * 2
 * </pre>
 *
 * Amplified therefore raises the positive climate offset and, much more importantly, divides
 * {@code factor}; the base 3D noise is divided by {@code factor} in the height equation, so a
 * smaller factor magnifies every small-scale bump. Doing the opposite (scale the positive
 * climate offset down, multiply {@code factor}, scale the jagged spline down) lowers the
 * mountains and makes the remaining noise broader, without touching the sea-level baseline.
 *
 * <h2>Why the previous {@code gentle} failed</h2>
 *
 * <p>Adding a constant bias to {@code finalDensity} moves the zero crossing but keeps every
 * slope, ridge and noise bump. It also bypassed the vanilla {@code slideOverworld} and
 * {@code beardifier}, and left {@code chunkSurfaceLevel} (used by {@code MaterialSystem} to
 * place grass/dirt on slopes) at the vanilla height, which is what produced the "grass/dirt
 * slice" look. This class rebuilds the <b>whole</b> vanilla graph from the registry components:
 * modified {@code sloped_cheese} -> vanilla caves -> {@code slideOverworld} ->
 * {@code postProcess} -> {@code beardifier}, and rebuilds the matching preliminary surface as
 * well.
 */
public final class ReliefTuning {

    /** Vanilla's sea-level offset constant inside {@code overworld/offset}. */
    private static final float OFFSET_BASELINE = -0.50375F;

    /** {@code overworld/base_3d_noise}: BlendedNoise(0.25, 0.125, 80, 160, 8). */
    private static final double BASE_XZ_SCALE = 0.25D;
    private static final double BASE_Y_SCALE = 0.125D;
    private static final double BASE_XZ_FACTOR = 80.0D;
    private static final double BASE_Y_FACTOR = 160.0D;
    private static final double BASE_SMEAR = 8.0D;

    private ReliefTuning() {}

    /**
     * Result of a rebuild: the tuned router plus the preliminary surface function that the
     * aquifers must use as well.
     *
     * @param router           the router with the tuned final density and chunk surface level
     * @param preliminarySurface the {@code find_top_surface} function matching the tuned terrain
     * @param changed          {@code false} when the vanilla router was returned unchanged
     */
    public record Result(NoiseRouter router, DensityFunction preliminarySurface,
                         DensityFunction depth, boolean changed) {}

    /**
     * Applies the relief rebuild to a vanilla-style router.
     *
     * @param access    the server registries
     * @param base      the preset's router (overworld or amplified)
     * @param amplified whether {@code base} is the amplified graph (affects the registry prefix
     *                  and the slide/preliminary constants)
     * @param params    the requested relief parameters
     * @return the original router for identity parameters, otherwise a rebuilt router
     */
    public static Result apply(RegistryAccess access, NoiseRouter base, boolean amplified,
                               ReliefParams params) {
        if (base == null || params == null || params.isIdentity()) {
            return new Result(base, base == null ? null : base.chunkSurfaceLevel(),
                    base == null ? null : base.depth(), false);
        }
        try {
            return rebuild(access, base, amplified, params);
        } catch (Throwable t) {
            InfinityMod.LOGGER.warn("[relief] could not rebuild the density router ({}); keeping the"
                    + " vanilla field", t.toString(), t);
            return new Result(base, base.chunkSurfaceLevel(), base.depth(), false);
        }
    }

    private static Result rebuild(RegistryAccess access, NoiseRouter base, boolean amplified,
                                  ReliefParams params) {
        Registry<DensityFunction> functions = access.lookupOrThrow(Registries.DENSITY_FUNCTION);
        Registry<NormalNoise> noises = access.lookupOrThrow(Registries.NOISE);
        // Deliberately always use the default overworld shaper here. Applying the relief to the
        // amplified components would leave factor at ~0.65 (10x the noise lever), so `gentle` could
        // not lower anything; "reverse amplified" means mapping the amplified graph back to the
        // default one and then applying the relief on top. The amplified router is still used as
        // the baseline when no relief is requested.
        String prefix = "overworld";
        boolean slideAmplified = false;

        DensityFunction offset = holder(functions, prefix + "/offset");
        DensityFunction factor = holder(functions, prefix + "/factor");
        DensityFunction jaggedSpline = holder(functions, prefix + "/jaggedness");

        // The climate part of the offset, i.e. offset minus the sea-level baseline. Scaling only
        // this part keeps the sea-level surface at y鈮?3 and leaves the negative (ocean) side of
        // the spline untouched, so plains and oceans keep their vanilla height.
        DensityFunction climate = offset.add(DensityFunctions.constant(-OFFSET_BASELINE));
        DensityFunction zero = DensityFunctions.zero();
        DensityFunction positive = DensityFunctions.max(climate, zero)
                .mul(DensityFunctions.constant(params.relief()));
        DensityFunction negative = DensityFunctions.min(climate, zero);
        DensityFunction tunedOffset = DensityFunctions.add(
                DensityFunctions.add(positive, negative),
                DensityFunctions.constant(OFFSET_BASELINE));

        DensityFunction tunedFactor = factor.mul(DensityFunctions.constant(params.sharpness()));

        Holder<NormalNoise> jagged = noises.getOrThrow(ResourceKey.create(Registries.NOISE,
                Identifier.fromNamespaceAndPath("minecraft", "jagged")));
        DensityFunction jaggedTerm = jaggedSpline
                .mul(DensityFunctions.constant(params.jaggedness()))
                .mul(DensityFunctions.halfNegative(DensityFunctions.noise(jagged, 1500.0D, 0.0D)));

        DensityFunction depth = DensityFunctions.yClampedGradient(-64, 320, 1.5F, -1.5F)
                .add(tunedOffset);
        DensityFunction shaper = DensityFunctions.quarterNegative(
                        DensityFunctions.mul(depth.add(jaggedTerm), tunedFactor))
                .mul(DensityFunctions.constant(4.0F));
        DensityFunction base3d = base3d(access, params);
        DensityFunction sloped = DensityFunctions.cache(DensityFunctions.add(shaper, base3d));

        DensityFunction preliminary = NoiseRouterData.preliminarySurfaceLevel(tunedOffset, tunedFactor,
                slideAmplified);
        DensityFunction chunkSurface = DensityFunctions.interpolated(preliminary, 16, 1);

        DensityFunction finalDensity;
        if (params.caves()) {
            DensityFunction entrances = holder(functions, "overworld/caves/entrances");
            DensityFunction noodle = holder(functions, "overworld/caves/noodle");
            DensityFunction surfaceWithEntrances = DensityFunctions.min(sloped, entrances.mul(5.0F));
            // The range_choice threshold is a sloped_cheese value, and the tuned factor changes the
            // magnitude of that field; scale the threshold with the factor to keep the cave start
            // at the same depth in blocks (vanilla: 1.5625 鈮?32 blocks below the surface).
            float caveThreshold = 1.5625F * params.sharpness();
            DensityFunction caves = DensityFunctions.rangeChoice(sloped, -1_000_000.0F, caveThreshold,
                    surfaceWithEntrances, NoiseRouterData.underground(functions, noises, sloped));
            finalDensity = DensityFunctions.add(
                    DensityFunctions.min(
                            NoiseRouterData.postProcess(
                                    NoiseRouterData.slideOverworld(slideAmplified, caves),
                                    params.cellXZ(), params.cellY()),
                            noodle),
                    DensityFunctions.beardifier());
        } else {
            finalDensity = DensityFunctions.add(
                    NoiseRouterData.postProcess(
                            NoiseRouterData.slideOverworld(slideAmplified, sloped),
                            params.cellXZ(), params.cellY()),
                    DensityFunctions.beardifier());
        }

        return new Result(new NoiseRouter(
                base.temperature(),
                base.vegetation(),
                base.continents(),
                base.erosion(),
                depth,
                base.ridges(),
                chunkSurface,
                finalDensity), preliminary, depth, true);
    }

    /** The base 3D noise, optionally replaced by a scaled / lower-frequency {@link BlendedNoise}. */
    private static DensityFunction base3d(RegistryAccess access, ReliefParams params) {
        if (params.baseScale() == 1.0F && params.baseFreq() == 1.0F) {
            Registry<DensityFunction> functions = access.lookupOrThrow(Registries.DENSITY_FUNCTION);
            return holder(functions, "overworld/base_3d_noise");
        }
        // BlendedNoise is a public record and implements DensityFunction. Its sampler is seeded by
        // the fixed "terrain" identifier, so a lower-frequency instance is the same noise field
        // with broader features rather than an unrelated world.
        BlendedNoise noise = new BlendedNoise(
                BASE_XZ_SCALE * params.baseFreq(),
                BASE_Y_SCALE * params.baseFreq(),
                BASE_XZ_FACTOR,
                BASE_Y_FACTOR,
                BASE_SMEAR);
        return DensityFunctions.mul(noise, DensityFunctions.constant(params.baseScale()));
    }

    private static DensityFunction holder(Registry<DensityFunction> functions, String path) {
        return new DensityFunctions.HolderHolder(functions.getOrThrow(ResourceKey.create(
                Registries.DENSITY_FUNCTION,
                Identifier.fromNamespaceAndPath("minecraft", path))));
    }
}
