package net.jhjack.infinity.world;

import java.util.Optional;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.registry.RegistryBridge;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/**
 * Test-only deep-noise builders.
 *
 * <p>The constant bias in {@link TestOptions} can only move an existing zero crossing; it cannot
 * create a cave, an overhang or a different terrain frequency. This class therefore registers
 * <b>new {@link NormalNoise} instances</b> for a test dimension (the same technique the abandoned
 * {@code infinity-26.3} prototype used in its {@code NoiseBank}) and wraps them into the density
 * graph:
 *
 * <ul>
 *   <li><b>caves</b> - subtract a noise mask where the density is positive, so the flat preset gets
 *       real noise caves instead of only carver tunnels;</li>
 *   <li><b>shelf</b> - add a signed 3D bias above y≈180, which turns the flat 256..320 fill into
 *       islands/arches instead of a solid slab;</li>
 *   <li><b>rough</b> - add a small 3D density perturbation to solid rock, for a different terrain
 *       texture without changing the preset.</li>
 * </ul>
 *
 * <h2>Amplitude calibration</h2>
 * 26.3's vanilla {@code finalDensity} is squeezed to about {@code ±0.458}, while the flat plane is a
 * full {@code -1..+1} gradient. A single carve amplitude cannot serve both:
 *
 * <pre>
 * flat      1.0   (+ a density gate and a floor guard; the guard keeps the bottom 24 blocks solid)
 * overworld 1.0   (+ a density gate; the floor guard prevents a bottom opening even in deep air)
 * </pre>
 *
 * <p>All of this is reachable only from {@link TestDimensions}; {@code RandomWorldPlan} never calls
 * this class. The noise entries are registered in the running server's {@code minecraft:noise}
 * registry under {@code infinity:test/<preset>/...}, and the terrain seed is derived from the preset
 * only, so two variants that differ only in amplitude share the same terrain and noise fields.
 */
public final class TestNoise {

    /** The noise holders needed by the enabled modifiers; unused entries are {@code null}. */
    public record Noises(Holder<NormalNoise> cave, Holder<NormalNoise> shelf,
                         Holder<NormalNoise> rough) {}

    /**
     * Effective multiplier for the user-facing {@code rough=} value.
     *
     * <p>A NormalNoise sample has a standard deviation of about 1/3, and the vanilla density slope
     * near the surface is small; the first 0.02–0.04 values therefore moved the ground by only a few
     * blocks and were invisible in play. 4x makes the default noticeably bumpy while the y=220 gate
     * still keeps it out of the high-air region.
     */
    public static final double ROUGH_GAIN = 4.0D;

    private TestNoise() {}

    /** Creates (or reuses) the noise entries for one test dimension preset. */
    public static Noises create(MinecraftServer server, String preset, TestOptions options) {
        if (options == null || options.isPlain()) {
            return new Noises(null, null, null);
        }
        Registry<NormalNoise> registry = server.registryAccess().lookupOrThrow(Registries.NOISE);
        Holder<NormalNoise> cave = options.caves()
                ? noise(registry, preset, "cave", 0x43415645L) : null;
        Holder<NormalNoise> shelf = options.shelf()
                ? noise(registry, preset, "shelf", 0x5348454CL) : null;
        Holder<NormalNoise> rough = options.rough()
                ? noise(registry, preset, "rough", 0x524F5547L) : null;
        return new Noises(cave, shelf, rough);
    }

    /**
     * Registers a deterministic new noise parameter set.
     *
     * <p>The base octave is fixed at -2 for every role: with a fixed {@code xzScale}, the wavelength
     * is then the same across variants, so an A/B test changes only the amplitude/threshold. The
     * noise values themselves are seeded by the level's {@code RandomState} through the holder key.
     */
    private static Holder<NormalNoise> noise(Registry<NormalNoise> registry, String preset,
                                             String role, long salt) {
        ResourceKey<NormalNoise> key = ResourceKey.create(Registries.NOISE,
                Identifier.fromNamespaceAndPath(InfinityMod.MOD_ID,
                        "test/" + preset + "/" + role));
        Optional<Holder.Reference<NormalNoise>> existing = registry.get(key);
        if (existing.isPresent()) {
            return existing.get();
        }

        long seed = Integer.toUnsignedLong(DimHash.hash(
                "test-noise:" + preset + ":" + role + ":" + salt));
        int baseOctave = -2;
        // Four is the safe upper bound: the vanilla 4x8x4 density cells cannot represent the higher
        // octaves of a 90-block base wavelength without visible banding.
        int octaves = 3 + (int) ((seed >>> 8) & 1L);
        NormalNoise.Builder builder = NormalNoise.builder()
                .setBaseOctave(baseOctave)
                .setOctaveCount(octaves)
                .setBaseAmplitude(1.0D)
                .setNormalize(true);
        for (int i = 0; i < octaves; i++) {
            double amplitude = 0.55D
                    + (((seed >>> (12 + i * 5)) & 31L) / 31.0D) * 0.95D;
            builder.setAmplitudeModifier(i, amplitude);
        }
        NormalNoise noise = builder.build();
        Holder.Reference<NormalNoise> holder = RegistryBridge.register(registry, key, noise);
        InfinityMod.LOGGER.info("[test] noise {} baseOctave={} octaves={} seed={}",
                key.identifier(), baseOctave, octaves, seed);
        return holder;
    }

    /**
     * Applies the enabled modifiers to a final-density function.
     *
     * <p>Order matters: roughness and shelf are additive, cave carving is last and gated by the
     * density that is already positive, so it can never delete the very top layer of a flat plane
     * without leaving the surface rule something to paint.
     */
    public static DensityFunction apply(DensityFunction base, String preset, TestOptions options,
                                        Noises noises) {
        if (base == null || options == null || options.isPlain() || noises == null) {
            return base;
        }
        DensityFunction tuned = base;
        if (options.rough() && noises.rough() != null) {
            // Terrain roughness: a real additive density perturbation, faded out above y=220 so it
            // cannot create floating stone in the high-air region. Unlike the first attempt it is
            // not restricted to positive density, so it actually moves the zero crossing and can
            // produce visible spikes/overhangs.
            DensityFunction cached = DensityFunctions.cache(tuned);
            DensityFunction gate = DensityFunctions.sub(
                    DensityFunctions.constant(1.0F),
                    DensityFunctions.yClampedGradient(160, 220, 0.0F, 1.0F));
            DensityFunction noise = DensityFunctions.noise(noises.rough(),
                    options.roughScale(), options.roughScale() * 1.6D);
            tuned = cached.add(DensityFunctions.mul(
                    DensityFunctions.mul(gate, noise),
                    DensityFunctions.constant((float) (options.roughAmp() * ROUGH_GAIN))));
        }
        if (options.shelf() && noises.shelf() != null) {
            tuned = "flat".equals(preset)
                    ? flatShelf(tuned, noises.shelf(), options.shelfAmp())
                    : floatingShelf(tuned, noises.shelf(), options.shelfAmp());
        }
        if (options.caves() && noises.cave() != null) {
            tuned = carve(tuned, noises.cave(), options.caveAmp(), options.caveScale());
        }
        return tuned;
    }

    /**
     * A signed shelf on top of a vanilla router: the mean is negative, so it mainly removes pieces of
     * the accidental high-altitude fill instead of adding a new solid cap.
     */
    private static DensityFunction floatingShelf(DensityFunction base, Holder<NormalNoise> noise,
                                                  double amplitude) {
        DensityFunction band = DensityFunctions.yClampedGradient(180, 240, 0.0F, 1.0F);
        DensityFunction n = DensityFunctions.noise(noise, 0.030D, 0.085D);
        DensityFunction bias = DensityFunctions.mul(
                DensityFunctions.sub(
                        DensityFunctions.mul(n, DensityFunctions.constant((float) amplitude)),
                        DensityFunctions.constant((float) (amplitude * 0.25D))),
                band);
        return base.add(bias);
    }

    /**
     * A true floating-island shelf for the flat preset, where adding to the y=200..300 air region
     * would be invisible (the base density there is about -1). The {@code max} only ever adds land,
     * never removes the ground plane, and the band fades out before y=304.
     */
    private static DensityFunction flatShelf(DensityFunction base, Holder<NormalNoise> noise,
                                             double amplitude) {
        DensityFunction low = DensityFunctions.yClampedGradient(200, 232, 0.0F, 1.0F);
        DensityFunction high = DensityFunctions.yClampedGradient(304, 272, 0.0F, 1.0F);
        DensityFunction band = DensityFunctions.mul(low, high);
        DensityFunction n = DensityFunctions.noise(noise, 0.030D, 0.085D);
        DensityFunction island = DensityFunctions.sub(
                DensityFunctions.mul(n, DensityFunctions.constant((float) (amplitude * 7.5D))),
                DensityFunctions.constant((float) (amplitude * 1.25D)));
        DensityFunction outside = DensityFunctions.mul(
                DensityFunctions.sub(DensityFunctions.constant(1.0F), band),
                DensityFunctions.constant(-2.0F));
        return DensityFunctions.max(base, DensityFunctions.add(
                DensityFunctions.mul(band, island), outside));
    }

    /**
     * Noise caves shared by flat and vanilla-style routers.
     *
     * <p>The gate uses the density that is already positive, so the surface is untouched; the
     * {@code lerp(floor, 1.0, ...)} is the vanilla {@code slide} trick and keeps the bottom 24 blocks
     * solid even at {@code amp=1.0}. The carve amplitude is intentionally around 1.0: the squeezed
     * overworld density is only about ±0.458, and the first version's 0.4 only shaved a few blocks,
     * which is why the user could not feel it.
     */
    public static DensityFunction carve(DensityFunction base, Holder<NormalNoise> noise,
                                        double amplitude, double scale) {
        DensityFunction cached = DensityFunctions.cache(base);
        DensityFunction cheese = cheeseMask(noise, scale);
        // The gate is delayed a little below the surface: density 0.05 is roughly 10-20 blocks down,
        // so caves do not perforate the top soil.
        DensityFunction alive = DensityFunctions.clampedMap(cached, 0.05F, 0.25F, 0.0F, 1.0F);
        DensityFunction carve = DensityFunctions.mul(
                DensityFunctions.mul(alive, cheese),
                DensityFunctions.constant((float) amplitude));
        DensityFunction floor = DensityFunctions.yClampedGradient(-64, -40, 0.0F, 1.0F);
        return DensityFunctions.lerp(floor, 1.0F, cached.sub(carve));
    }

    /** A two-scale zero-isosurface mask: 1 where the noise is near zero, 0 at |noise| ≳ 0.2. */
    private static DensityFunction cheeseMask(Holder<NormalNoise> noise, double scale) {
        DensityFunction coarse = DensityFunctions.noise(noise, scale, scale * 1.6D);
        DensityFunction coarseMask = DensityFunctions.clampedMap(
                DensityFunctions.abs(coarse), 0.0F, scale <= 0.015D ? 0.26F : 0.20F,
                1.0F, 0.0F);
        if (scale <= 0.015D) {
            // A broad, smooth cavern style: no high-frequency branch at all, and a softer threshold.
            return coarseMask;
        }
        DensityFunction fine = DensityFunctions.noise(noise, scale * 2.2D, scale * 3.2D);
        DensityFunction fineMask = DensityFunctions.mul(
                DensityFunctions.clampedMap(DensityFunctions.abs(fine), 0.0F, 0.24F, 1.0F, 0.0F),
                DensityFunctions.constant(0.45F));
        return DensityFunctions.max(coarseMask, fineMask);
    }
}
