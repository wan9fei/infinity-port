package net.jhjack.infinity.worldgen.random;

import java.util.Random;

/**
 * 1.16's {@code net.minecraft.world.level.levelgen.synth.ImprovedNoise}, ported verbatim.
 *
 * <p>This is the octave implementation <b>20w14 actually uses</b>: {@code PerlinNoise(WorldgenRandom,
 * octaves)} creates one {@code ImprovedNoise} per requested octave (see
 * {@code reference/20w14-deobf/.../synth/PerlinNoise.java}). The constructor consumes the RNG in the
 * original order ({@code nextDouble} ×3 then 256 × {@code nextInt(256 - k)}), which matters because
 * every following {@code MultiNoiseBiomeSource} noise is created from the same stream.
 *
 * <p>{@code Mth.smoothstep} / {@code Mth.lerp3} are inlined so the class stays free of Minecraft
 * types and can be replayed in a plain unit test.
 */
public final class ImprovedNoise116 {

    private final byte[] p;

    /** Offsets added to every sample ({@code random.nextDouble() * 256}), as {@code xo/yo/zo}. */
    public final double xo;
    public final double yo;
    public final double zo;

    public ImprovedNoise116(Random random) {
        this.xo = random.nextDouble() * 256.0;
        this.yo = random.nextDouble() * 256.0;
        this.zo = random.nextDouble() * 256.0;
        this.p = new byte[256];
        for (int i = 0; i < 256; i++) {
            this.p[i] = (byte) i;
        }
        for (int k = 0; k < 256; k++) {
            int j = random.nextInt(256 - k);
            byte b0 = this.p[k];
            this.p[k] = this.p[k + j];
            this.p[k + j] = b0;
        }
    }

    /**
     * The original {@code noise(x, y, z, yFreqScale, yFreqOffset)}.
     *
     * <p>{@code yFreqScale}/{@code yFreqOffset} are 0 in every call 20w14 makes through
     * {@code PerlinNoise#getValue}; they are kept so the port stays a transliteration rather than a
     * special case (the reference's {@code noise(0,0,0,0,0)} call in the constructor is the only
     * place that could have used them).
     */
    public double noise(double x, double y, double z, double yFreqScale, double yFreqOffset) {
        double d5 = x + this.xo;
        double d6 = y + this.yo;
        double d7 = z + this.zo;
        int i = floor(d5);
        int j = floor(d6);
        int k = floor(d7);
        double d8 = d5 - i;
        double d9 = d6 - j;
        double d10 = d7 - k;
        double d11 = smoothstep(d8);
        double d12 = smoothstep(d9);
        double d13 = smoothstep(d10);
        double d14;
        if (yFreqScale != 0.0) {
            double d15 = Math.min(yFreqOffset, d9);
            d14 = floor(d15 / yFreqScale) * yFreqScale;
        } else {
            d14 = 0.0;
        }
        return sampleAndLerp(i, j, k, d8, d9 - d14, d10, d11, d12, d13);
    }

    private static double gradDot(int gradientIndex, double x, double y, double z) {
        return SimplexNoise116.dot(SimplexNoise116.GRADIENT[gradientIndex & 15], x, y, z);
    }

    private int p(int i) {
        return this.p[i & 0xFF] & 0xFF;
    }

    /** The original's {@code sampleAndLerp}: eight gradient corners, trilinearly blended. */
    public double sampleAndLerp(int i, int j, int k, double x, double y, double z,
                                double deltaX, double deltaY, double deltaZ) {
        int l = this.p(i) + j;
        int i1 = this.p(l) + k;
        int j1 = this.p(l + 1) + k;
        int k1 = this.p(i + 1) + j;
        int l1 = this.p(k1) + k;
        int i2 = this.p(k1 + 1) + k;
        double d6 = gradDot(this.p(i1), x, y, z);
        double d7 = gradDot(this.p(l1), x - 1.0, y, z);
        double d8 = gradDot(this.p(j1), x, y - 1.0, z);
        double d9 = gradDot(this.p(i2), x - 1.0, y - 1.0, z);
        double d10 = gradDot(this.p(i1 + 1), x, y, z - 1.0);
        double d11 = gradDot(this.p(l1 + 1), x - 1.0, y, z - 1.0);
        double d12 = gradDot(this.p(j1 + 1), x, y - 1.0, z - 1.0);
        double d13 = gradDot(this.p(i2 + 1), x - 1.0, y - 1.0, z - 1.0);
        return lerp3(deltaX, deltaY, deltaZ, d6, d7, d8, d9, d10, d11, d12, d13);
    }

    /** {@code Mth.smoothstep}. */
    static double smoothstep(double value) {
        return value * value * value * (value * (value * 6.0 - 15.0) + 10.0);
    }

    /** {@code Mth.lerp3(deltaX, deltaY, deltaZ, v000, v100, v010, v110, v001, v101, v011, v111)}. */
    static double lerp3(double deltaX, double deltaY, double deltaZ,
                        double v000, double v100, double v010, double v110,
                        double v001, double v101, double v011, double v111) {
        return lerp(deltaZ,
                lerp(deltaY, lerp(deltaX, v000, v100), lerp(deltaX, v010, v110)),
                lerp(deltaY, lerp(deltaX, v001, v101), lerp(deltaX, v011, v111)));
    }

    /** {@code Mth.lerp}. */
    static double lerp(double delta, double from, double to) {
        return from + delta * (to - from);
    }

    /** {@code Mth.floor}. */
    static int floor(double value) {
        int i = (int) value;
        return value < i ? i - 1 : i;
    }
}
