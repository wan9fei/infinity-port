package net.jhjack.infinity.worldgen.random;

import net.jhjack.infinity.worldgen.ReliefParams;

/**
 * Maps a {@link TerrainTuning.Tuning} band to the reusable relief parameters.
 *
 * <p>The same record drives both families:
 *
 * <ul>
 *   <li>overworld-family presets: through {@code ReliefTuning} (offset/factor/jaggedness);</li>
 *   <li>nether/sky/end: through {@code BlendedTuning} (xz/y scale and smear).</li>
 * </ul>
 *
 * <p>The <b>normal</b> band is the identity so most dimensions keep the preset exactly as before.
 * <b>smooth</b> lowers the positive relief to 55% and softens the noise; <b>flat</b> goes further
 * (40%); <b>steep</b> and <b>extreme</b> deliberately go the other way (relief &gt; 1, smaller
 * factor / larger vertical noise) to make the rare tall dimensions the opposite of the smooth
 * ones. All values are pure functions of the dimension's band, so the same {@code dim_<id>} always
 * gets the same terrain.
 */
public final class RandomRelief {

    private RandomRelief() {}

    /** The relief parameters of a tuning band. */
    public static ReliefParams params(TerrainTuning.Tuning tuning) {
        if (tuning == null || tuning.isIdentity()) {
            return ReliefParams.NONE;
        }
        return switch (tuning.kind()) {
            case "smooth" -> new ReliefParams(0.55F, 4.50F, 0.10F, 0.85F, 0.55F, true, 2, 4);
            case "flat" -> new ReliefParams(0.40F, 6.00F, 0.00F, 0.80F, 0.45F, true, 2, 4);
            case "steep" -> new ReliefParams(1.20F, 0.85F, 1.20F, 1.00F, 1.15F, true);
            case "extreme" -> new ReliefParams(1.45F, 0.70F, 1.50F, 1.00F, 1.30F, true);
            default -> ReliefParams.NONE;
        };
    }

    /** True when the band changes the density graph at all. */
    public static boolean changes(TerrainTuning.Tuning tuning) {
        return !params(tuning).isIdentity();
    }

    /** Player-facing description for the {@code [worldplan]} log. */
    public static String describe(TerrainTuning.Tuning tuning) {
        ReliefParams params = params(tuning);
        return params.isIdentity() ? "vanilla" : params.describe();
    }
}
