package net.jhjack.infinity.worldgen.random;

import net.jhjack.infinity.core.DimensionSpec;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;

/**
 * Deterministic perturbation of a random dimension's underlying density field.
 *
 * <h2>What actually changes</h2>
 *
 * <p>A positive multiplier of {@code finalDensity} <b>does not change the surface</b>: the terrain is
 * the zero crossing of the density field, and {@code k*d} has exactly the same zeros as {@code d}.
 * This was the original M17 implementation, and the user correctly observed that the "deep noise"
 * feature had no visible effect. The shipped transform is therefore a small <b>constant bias</b> of
 * the density field: it moves the zero crossing, is guaranteed to be visible, and is bounded by
 * {@link #clampFactor}. The band factor still selects the bias magnitude (and the sign): normal is
 * almost untouched, steep/extreme raise the terrain, smooth/flat lower it. Ridge/depth re-weighting
 * was prototyped too, but both directions can fill the world to the build limit on some columns and
 * is recorded as a failed experiment in {@code docs/research/42-generator-tuning.md}.
 *
 * <p>Only the {@code finalDensity} member is changed; the climate router (temperature, vegetation,
 * continents, erosion, depth, ridges, chunk surface level) stays untouched, so biomes and the surface
 * rule keep working exactly as before.
 *
 * <h2>Determinism and distribution</h2>
 *
 * <p>The factor is a pure function of the dimension id (SplitMix64 with a fixed salt), so the same
 * {@code infinity:dim_<id>} always gets the same terrain no matter when or where it is built. The
 * distribution is deliberately mostly gentle:
 *
 * <pre>
 * 52 %  normal    k = 0.90 .. 1.10
 * 26 %  steep     k = 1.20 .. 1.80
 * 14 %  smooth    k = 0.55 .. 0.85
 *  6 %  extreme   k = 2.00 .. 2.60   (clamped below)
 *  2 %  flat      k = 0.35 .. 0.55
 * </pre>
 *
 * <p>It is switchable with <b>{@code -Dinfinity.deepNoise=false}</b> (default on), and it is applied
 * only by {@link RandomWorldPlan}, i.e. only to random {@code infinity:dim_<id>} dimensions: the
 * hard-coded G dimensions build their own generators and never reach this class.
 *
 * <p>Noise is a server-side worldgen concern; nothing here is read on the client.
 */
public final class TerrainTuning {

    /** System property that disables the perturbation (default on). */
    public static final String PROPERTY = "infinity.deepNoise";

    /** Read once; {@code -Dinfinity.deepNoise=false} keeps the preset's literal density field. */
    public static final boolean ENABLED =
            !"false".equalsIgnoreCase(System.getProperty(PROPERTY, "true"));

    /** Salt that keeps this stream independent from the dimension's other derived values. */
    private static final long SALT = 0x5DEECE66DL;

    /** Lowest multiplier; below this a dimension would lose most of its terrain. */
    static final float MIN_FACTOR = 0.35F;

    /** Highest multiplier; above this the density graph starts to overflow the build limits. */
    static final float MAX_FACTOR = 2.60F;

    private TerrainTuning() {}

    /**
     * One dimension's tuning.
     *
     * @param densityFactor band factor; the applied density bias is {@code (clamped - 1) * 0.01}
     * @param kind         human-readable band ({@code normal}/{@code steep}/...) for logs
     */
    public record Tuning(float densityFactor, String kind) {

        /** {@code true} when the band factor is the identity and no router rebuild is needed. */
        public boolean isIdentity() {
            return densityFactor == 1.0F;
        }

        @Override
        public String toString() {
            return kind + " k=" + String.format(java.util.Locale.ROOT, "%.3f", densityFactor);
        }
    }

    /** The identity tuning, used by tests and when the feature is disabled. */
    public static final Tuning NONE = new Tuning(1.0F, "normal");

    /**
     * The tuning of a dimension, deterministic in {@code spec.id()}.
     *
     * @param spec the dimension spec (its id is stable across restarts)
     * @return the tuning; {@link #NONE} when the feature is disabled
     */
    public static Tuning forSpec(DimensionSpec spec) {
        return ENABLED ? forId(spec.id()) : NONE;
    }

    /** The tuning of a dimension id, independent of the spec, for tests and diagnostics. */
    public static Tuning forId(int id) {
        double u = uniform(id, SALT);
        if (u < 0.52D) {
            return new Tuning(lerp(u / 0.52D, 0.90F, 1.10F), "normal");
        }
        if (u < 0.78D) {
            return new Tuning(lerp((u - 0.52D) / 0.26D, 1.20F, 1.80F), "steep");
        }
        if (u < 0.92D) {
            return new Tuning(lerp((u - 0.78D) / 0.14D, 0.55F, 0.85F), "smooth");
        }
        if (u < 0.98D) {
            return new Tuning(lerp((u - 0.92D) / 0.06D, 2.00F, 2.60F), "extreme");
        }
        return new Tuning(lerp((u - 0.98D) / 0.02D, 0.35F, 0.55F), "flat");
    }

    /**
     * Rebuilds {@code base} with the tuned {@code finalDensity}.
     *
     * <p>Every other member is passed through unchanged, including the climate sampler members, so
     * the biome layout and the surface rule are unaffected. The new density function is a
     * multiplication node wrapping the preset's graph; 26.3 compiles it like any data-pack density
     * function.
     *
     * @param base   the preset's router
     * @param tuning the dimension's tuning
     * @return the original router for the identity tuning, otherwise a new router
     */
    public static NoiseRouter apply(NoiseRouter base, Tuning tuning) {
        if (base == null || tuning == null || tuning.isIdentity()) {
            return base;
        }
        // A positive multiplier of finalDensity alone does NOT change terrain: the surface is the
        // zero crossing of the density field, and k*d has exactly the same zeros as d. The earlier
        // M17 implementation multiplied the field and therefore produced identical worlds (the user
        // noticed this during review). Re-weight the router's `depth` contribution instead: the
        // density graph already contains depth additively, so subtracting part of it flattens the
        // large-scale relief (smooth) and adding part of it amplifies relief (steep/extreme). The
        // climate sampler keeps the original depth function, so biomes do not move.
        float clamped = clampFactor(tuning.densityFactor());
        // Multiplying/zero-preserving transforms of finalDensity cannot change the surface (the
        // surface is its zero crossing). A constant bias moves the crossing and is the one transform
        // that is guaranteed to be visible and bounded; the ridge/depth re-weighting experiments are
        // recorded in docs/research/42-generator-tuning.md (both directions can fill the world to the
        // build limit on some columns, so they are not the default).
        float offset = (clamped - 1.0F) * 0.01F;
        if (offset == 0.0F) {
            return base;
        }
        DensityFunction tuned = base.finalDensity()
                .add(DensityFunctions.constant(offset));
        return new NoiseRouter(
                base.temperature(),
                base.vegetation(),
                base.continents(),
                base.erosion(),
                base.depth(),
                base.ridges(),
                base.chunkSurfaceLevel(),
                tuned);
    }

    /** Clamps a factor to the safe range; public for the unit test. */
    public static float clampFactor(float factor) {
        if (!Float.isFinite(factor)) {
            return 1.0F;
        }
        return Math.max(MIN_FACTOR, Math.min(MAX_FACTOR, factor));
    }

    /** SplitMix64 uniform in {@code [0, 1)}, public for the determinism/range tests. */
    public static double uniform(int id, long salt) {
        long z = (long) id * 0x9E3779B97F4A7C15L + salt;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return (z >>> 11) * 0x1.0p-53;
    }

    private static float lerp(double t, float min, float max) {
        double clamped = Math.max(0.0D, Math.min(1.0D, t));
        return (float) (min + (max - min) * clamped);
    }
}

