package net.jhjack.infinity.worldgen.random;

/**
 * Stable per-draw seeds for the random-dimension decoration.
 *
 * <p>20w14 draws the whole decoration of one biome from a single {@code new Random(biomeId)} stream.
 * The port cannot replay that stream bit-for-bit: 26.3's feature registry is different, some 1.16
 * feature configurations have no counterpart, and several port-only features ({@code char},
 * {@code shape}) consume their own values. What the port <b>does</b> preserve is the distribution:
 * every draw is still {@code nextInt(8)} step / {@code nextInt(75)} feature / {@code nextInt(38)}
 * decorator, and every draw is a pure function of the biome id and the draw index.
 *
 * <p>Each of the {@value DrawContext#DRAW_COUNT} draws therefore gets its own stream:
 * {@code RandomSource.create(Seeds.of(biomeId, drawIndex))}. Inside one draw the order still mirrors
 * the original — step, feature index, feature config, decorator index, decorator config — so a
 * feature with a large configuration shifts its own decorator exactly like 20w14 did.
 *
 * <h2>Why not one stream</h2>
 * Because the port would have to replicate every 1.16 {@code XConfiguration#random} draw count
 * <i>exactly</i> to stay aligned, and a single wrong count would desynchronise every later draw. It
 * would also make the decoration depend on implementation details that this port deliberately
 * changed (e.g. {@code char} reads a different glyph table). Per-draw seeds keep the result stable
 * across refactors and identical on client and server, which is what the save format needs.
 */
public final class Seeds {

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    private Seeds() {}

    /**
     * The seed of draw {@code drawIndex} of biome {@code oldBiomeId}.
     *
     * <p>SplitMix64 finalisation so that adjacent ids/indices do not produce correlated streams.
     */
    public static long of(int oldBiomeId, int drawIndex) {
        long z = GOLDEN * (oldBiomeId + 1L) + 0xC2B2AE3D27D4EB4FL * (drawIndex + 1L);
        return mix64(z);
    }

    /** Keep both signed coordinates. XOR of separately multiplied components can map
     * (u, v) and (-u, -v) to the same stream, particularly for pairs of odd numbers. */
    static long cell(long seed, int u, int v) {
        long pair = ((long) u << 32) | Integer.toUnsignedLong(v);
        return mix64(mix64(seed) ^ pair);
    }

    /** SplitMix64's finaliser. */
    public static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
