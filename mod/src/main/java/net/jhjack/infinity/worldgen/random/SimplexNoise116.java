package net.jhjack.infinity.worldgen.random;

import java.util.Random;

/**
 * 1.16's {@code net.minecraft.world.level.levelgen.synth.SimplexNoise}, ported verbatim.
 *
 * <p>Only needed because {@code ImprovedNoise} uses {@link #GRADIENT} and {@link #dot(int[], double,
 * double, double)} to evaluate its gradient corners; the perlin noise of 20w14's
 * {@code MultiNoiseBiomeSource} is built out of {@link ImprovedNoise116}, <b>not</b> out of simplex
 * noise (verified in {@code reference/20w14-deobf/.../synth/PerlinNoise.java}, which constructs
 * {@code new ImprovedNoise(worldgenrandom)} per octave).
 *
 * <p>This is pure JVM code: no Minecraft types, so it can be unit tested without bootstrapping a
 * registry. The translation keeps the original's field names and evaluation order because the noise
 * is <i>seed sensitive</i> — the constructor consumes the {@link Random} in a very specific pattern
 * ({@code nextDouble} ×3, then 256 × {@code nextInt(256 - l)}), and any deviation would shift the
 * whole {@code MultiNoiseBiomeSource} stream.
 */
public final class SimplexNoise116 {

    /** The 1.16 gradient table, in the original order (index {@code p % 12} / {@code p & 15}). */
    public static final int[][] GRADIENT = {
            {1, 1, 0},
            {-1, 1, 0},
            {1, -1, 0},
            {-1, -1, 0},
            {1, 0, 1},
            {-1, 0, 1},
            {1, 0, -1},
            {-1, 0, -1},
            {0, 1, 1},
            {0, -1, 1},
            {0, 1, -1},
            {0, -1, -1},
            {1, 1, 0},
            {0, -1, 1},
            {-1, 1, 0},
            {0, -1, -1}
    };

    private static final double SQRT_3 = Math.sqrt(3.0);
    private static final double F2 = 0.5 * (SQRT_3 - 1.0);
    private static final double G2 = (3.0 - SQRT_3) / 6.0;

    private final int[] p = new int[512];

    /** Offsets added to every sample ({@code random.nextDouble() * 256}). */
    public final double xo;
    public final double yo;
    public final double zo;

    public SimplexNoise116(Random random) {
        this.xo = random.nextDouble() * 256.0;
        this.yo = random.nextDouble() * 256.0;
        this.zo = random.nextDouble() * 256.0;
        for (int i = 0; i < 256; i++) {
            this.p[i] = i;
        }
        for (int l = 0; l < 256; l++) {
            int j = random.nextInt(256 - l);
            int k = this.p[l];
            this.p[l] = this.p[j + l];
            this.p[j + l] = k;
        }
    }

    private int p(int i) {
        return this.p[i & 0xFF];
    }

    /** {@code SimplexNoise.dot}: the gradient dot product used by {@link ImprovedNoise116}. */
    public static double dot(int[] gradient, double x, double y, double z) {
        return gradient[0] * x + gradient[1] * y + gradient[2] * z;
    }

    private double getCornerNoise3D(int gradientIndex, double x, double y, double z, double squareRadius) {
        double d2 = squareRadius - x * x - y * y - z * z;
        if (d2 < 0.0) {
            return 0.0;
        }
        d2 *= d2;
        return d2 * d2 * dot(GRADIENT[gradientIndex], x, y, z);
    }

    /** 2D simplex noise, in {@code [-1, 1]} (the original returns {@code 70 * sum}). */
    public double getValue(double x, double y) {
        double s = (x + y) * F2;
        int i = floor(x + s);
        int j = floor(y + s);
        double t = (i + j) * G2;
        double d4 = i - t;
        double d5 = j - t;
        double d6 = x - d4;
        double d7 = y - d5;
        int k;
        int l;
        if (d6 > d7) {
            k = 1;
            l = 0;
        } else {
            k = 0;
            l = 1;
        }
        double d8 = d6 - k + G2;
        double d9 = d7 - l + G2;
        double d10 = d6 - 1.0 + 2.0 * G2;
        double d11 = d7 - 1.0 + 2.0 * G2;
        int i1 = i & 0xFF;
        int j1 = j & 0xFF;
        int k1 = this.p(i1 + this.p(j1)) % 12;
        int l1 = this.p(i1 + k + this.p(j1 + l)) % 12;
        int i2 = this.p(i1 + 1 + this.p(j1 + 1)) % 12;
        double d12 = getCornerNoise3D(k1, d6, d7, 0.0, 0.5);
        double d13 = getCornerNoise3D(l1, d8, d9, 0.0, 0.5);
        double d14 = getCornerNoise3D(i2, d10, d11, 0.0, 0.5);
        return 70.0 * (d12 + d13 + d14);
    }

    /** 3D simplex noise, in {@code [-1, 1]} (the original returns {@code 32 * sum}). */
    public double getValue(double x, double y, double z) {
        double f = (x + y + z) * 0.3333333333333333;
        int i = floor(x + f);
        int j = floor(y + f);
        int k = floor(z + f);
        double g = (i + j + k) * 0.16666666666666666;
        double d7 = i - g;
        double d8 = j - g;
        double d9 = k - g;
        double d10 = x - d7;
        double d11 = y - d8;
        double d12 = z - d9;
        int l;
        int i1;
        int j1;
        int k1;
        int l1;
        int i2;
        if (d10 >= d11) {
            if (d11 >= d12) {
                l = 1;
                i1 = 0;
                j1 = 0;
                k1 = 1;
                l1 = 1;
                i2 = 0;
            } else if (d10 >= d12) {
                l = 1;
                i1 = 0;
                j1 = 0;
                k1 = 1;
                l1 = 0;
                i2 = 1;
            } else {
                l = 0;
                i1 = 0;
                j1 = 1;
                k1 = 1;
                l1 = 0;
                i2 = 1;
            }
        } else if (d11 < d12) {
            l = 0;
            i1 = 0;
            j1 = 1;
            k1 = 0;
            l1 = 1;
            i2 = 1;
        } else if (d10 < d12) {
            l = 0;
            i1 = 1;
            j1 = 0;
            k1 = 0;
            l1 = 1;
            i2 = 1;
        } else {
            l = 0;
            i1 = 1;
            j1 = 0;
            k1 = 1;
            l1 = 1;
            i2 = 0;
        }
        double d13 = d10 - l + 0.16666666666666666;
        double d14 = d11 - i1 + 0.16666666666666666;
        double d15 = d12 - j1 + 0.16666666666666666;
        double d16 = d10 - k1 + 0.3333333333333333;
        double d17 = d11 - l1 + 0.3333333333333333;
        double d18 = d12 - i2 + 0.3333333333333333;
        double d19 = d10 - 1.0 + 0.5;
        double d20 = d11 - 1.0 + 0.5;
        double d21 = d12 - 1.0 + 0.5;
        int j2 = i & 0xFF;
        int k2 = j & 0xFF;
        int l2 = k & 0xFF;
        int i3 = this.p(j2 + this.p(k2 + this.p(l2))) % 12;
        int j3 = this.p(j2 + l + this.p(k2 + i1 + this.p(l2 + j1))) % 12;
        int k3 = this.p(j2 + k1 + this.p(k2 + l1 + this.p(l2 + i2))) % 12;
        int l3 = this.p(j2 + 1 + this.p(k2 + 1 + this.p(l2 + 1))) % 12;
        double d22 = getCornerNoise3D(i3, d10, d11, d12, 0.6);
        double d23 = getCornerNoise3D(j3, d13, d14, d15, 0.6);
        double d24 = getCornerNoise3D(k3, d16, d17, d18, 0.6);
        double d25 = getCornerNoise3D(l3, d19, d20, d21, 0.6);
        return 32.0 * (d22 + d23 + d24 + d25);
    }

    /** {@code Mth.floor}: a floor that truncates towards negative infinity, exactly like 1.16. */
    static int floor(double value) {
        int i = (int) value;
        return value < i ? i - 1 : i;
    }
}
