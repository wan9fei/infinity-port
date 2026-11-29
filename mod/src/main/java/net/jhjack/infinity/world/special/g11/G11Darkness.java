package net.jhjack.infinity.world.special.g11;

/**
 * The radial "no light outside the spawn area" rule of 20w14inf's {@code G11} —
 * {@code /warp darkness} (id {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G11}),
 * as pure Java.
 *
 * <h2>Original (1.16, deobfuscated {@code G11})</h2>
 * <pre>
 * static Vector3f getColor(BlockPos pos) {
 *     double dx = pos.getX();
 *     double dz = pos.getZ();
 *     double distance = Math.sqrt(dx * dx + dz * dz);
 *     float f = (float) Mth.clamp(1.0 - Mth.pct(distance, 50.0, 100.0), 0.0, 1.0);
 *     return new Vector3f(f, f, f);
 * }
 * getExtraTint(state, pos)   -&gt; getColor(pos)
 * getEntityExtraTint(entity) -&gt; getColor(entity.blockPosition())
 * getBrightnessDependentFogColor(vec, f) -&gt; Vec3.ZERO   // black fog
 * </pre>
 *
 * <p>{@code Mth.pct(value, min, max)} is {@code (value - min) / (max - min)}, so
 * {@code f = clamp((100 - distance) / 50, 0, 1)}: fully lit (multiplier 1) within 50 blocks of the
 * origin, fading linearly to black at 100 blocks, and pitch black beyond — the "no light outside the
 * spawn area" effect. The distance is horizontal (x/z only), the y coordinate is irrelevant.
 *
 * <p>No Minecraft types are imported, so {@code G11DarknessTest} can verify the curve.
 */
public final class G11Darkness {

    /** Inner radius: fully lit inside this distance. */
    public static final double INNER_RADIUS = 50.0;

    /** Outer radius: black from this distance on. */
    public static final double OUTER_RADIUS = 100.0;

    /** {@code 1.0F} multiplier — {@code 0xFFFFFFFF}. */
    public static final int WHITE = 0xFFFFFFFF;

    /** {@code 0.0F} multiplier — {@code 0xFF000000}. */
    public static final int BLACK = 0xFF000000;

    private G11Darkness() {}

    /**
     * {@code clamp(1 - (distance - 50) / 50, 0, 1)}, the original's multiplier for one position.
     *
     * @param distance horizontal distance from the origin (never negative in practice)
     * @return the grey multiplier in {@code 0..1}
     */
    public static float brightness(double distance) {
        double pct = (distance - INNER_RADIUS) / (OUTER_RADIUS - INNER_RADIUS);
        return (float) clamp01(1.0 - pct);
    }

    /** {@link #brightness(double)} for a horizontal block position, using {@code x} and {@code z}. */
    public static float brightness(int x, int z) {
        double dx = x;
        double dz = z;
        return brightness(Math.sqrt(dx * dx + dz * dz));
    }

    /** The opaque grey ARGB multiplier at {@code (x, z)}. */
    public static int argb(int x, int z) {
        return greyArgb(brightness(x, z));
    }

    /** Packs a {@code 0..1} grey level into an opaque ARGB multiplier (rounded to bytes). */
    public static int greyArgb(float level) {
        int channel = (int) Math.round(clamp01(level) * 255.0F);
        channel = Math.max(0, Math.min(255, channel));
        return 0xFF000000 | channel << 16 | channel << 8 | channel;
    }
    /** {@code "darkness (lit within 50, black past 100)"}, for logs and the report. */
    public static String describe() {
        return "darkness (lit within " + (int) INNER_RADIUS + ", black past " + (int) OUTER_RADIUS + ")";
    }

    private static double clamp01(double value) {
        if (!(value >= 0.0)) {
            return 0.0;
        }
        return Math.min(value, 1.0);
    }
}
