package net.jhjack.infinity.worldgen.shape;

import java.util.SplittableRandom;
import net.jhjack.infinity.worldgen.random.Seeds;

/** Deterministic rotations for cubic random features, independent of the decoration RNG. */
record CubeRotation(int x, int y, int z) {
    static final CubeRotation UPRIGHT = new CubeRotation(0, 0, 0);

    static CubeRotation forSite(long seed, int biomeHash, long position) {
        long biome = Seeds.mix64(seed ^ (biomeHash * 0x9e3779b97f4a7c15L) ^ 0x40acf272d133980bL);
        if (Math.floorMod(biome, 5) >= 3) return UPRIGHT;
        var random = new SplittableRandom(Seeds.mix64(biome ^ position));
        return new CubeRotation(random.nextInt(360), random.nextInt(360), random.nextInt(360));
    }

    /** Local coordinates are dot products with the three rotated basis vectors. */
    private record Axis(double x, double y, double z, double stride) {
        Axis(double x, double y, double z) {
            this(x, y, z, Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))));
        }
    }

    private Axis[] axes() {
        double a = Math.toRadians(x), b = Math.toRadians(y), c = Math.toRadians(z);
        double sa = Math.sin(a), ca = Math.cos(a), sb = Math.sin(b), cb = Math.cos(b);
        double sc = Math.sin(c), cc = Math.cos(c);
        return new Axis[]{
                new Axis(cc * cb, sc * cb, -sb),
                new Axis(cc * sb * sa - sc * ca, sc * sb * sa + cc * ca, cb * sa),
                new Axis(cc * sb * ca + sc * sa, sc * sb * ca - cc * sa, cb * ca)
        };
    }

    /** X interval of the inverse-rotated cube on one scanline. The inner interval
     * subtracts the largest possible change from a single face step on each axis.
     * This is precisely the six-neighbour shell test, even at a compound angle. */
    private static int span(Axis[] axes, int y, int z, double half, boolean interior, byte[] out, int at) {
        double low = -32, high = 32;
        for (Axis axis : axes) {
            double limit = half - (interior ? axis.stride : 0) - 1.0e-9;
            double offset = axis.y * y + axis.z * z;
            if (Math.abs(axis.x) < 1.0e-10) {
                if (Math.abs(offset) > limit) return empty(out, at);
            } else {
                double q = -offset / axis.x;
                double r = limit / Math.abs(axis.x);
                low = Math.max(low, q - r);
                high = Math.min(high, q + r);
                if (low > high) return empty(out, at);
            }
        }
        int first = (int) Math.ceil(low), last = (int) Math.floor(high);
        out[at] = (byte) first;
        out[at + 1] = (byte) last;
        return last - first + 1;
    }

    private static int empty(byte[] out, int at) {
        out[at] = 1;
        out[at + 1] = 0;
        return 0;
    }

    @FunctionalInterface
    interface Visitor { void visit(int dx, int dy, int dz, boolean interior); }

    /** Two signed-byte intervals per row. The source radius is at most 15 blocks. */
    record Raster(int extent, byte[] rows, int volume, int writes) {
        void visit(Visitor visitor) {
            int i = 0;
            for (int dz = -extent; dz <= extent; dz++) {
                for (int dy = -extent; dy <= extent; dy++, i += 4) {
                    for (int dx = rows[i]; dx <= rows[i + 1]; dx++) {
                        visitor.visit(dx, dy, dz, dx >= rows[i + 2] && dx <= rows[i + 3]);
                    }
                }
            }
        }
    }

    /** The original cube contains side^3 lattice points. Fit the complete result before
     * writing any block. Estimate a shell from 6*n^2+2 for n = side-1, then count
     * actual scanlines to account for integer rounding on near-axis-aligned planes. */
    Raster fit(int side, int volumeBudget, int writeBudget, boolean shell, int maxExtent) {
        if (side < 1 || side > 29 || volumeBudget < 1 || writeBudget < 1 || maxExtent < 0)
            throw new IllegalArgumentException("Invalid random cube budget");
        var basis = axes();
        double scale = Math.max(Math.abs(basis[0].x) + Math.abs(basis[1].x) + Math.abs(basis[2].x),
                Math.max(Math.abs(basis[0].y) + Math.abs(basis[1].y) + Math.abs(basis[2].y),
                        Math.abs(basis[0].z) + Math.abs(basis[1].z) + Math.abs(basis[2].z)));
        double half = Math.min(side * 0.5, (maxExtent + 0.999) / scale);
        half = Math.min(half, Math.cbrt(volumeBudget) * 0.5);
        half = Math.min(half, shell ? Math.sqrt(Math.max(0, writeBudget - 2) / 24.0) + 0.5
                : Math.cbrt(writeBudget) * 0.5);
        int width = 2 * (int) (scale * half) + 1;
        byte[] rows = new byte[width * width * 4];
        while (true) {
            int extent = (int) (scale * half);
            int i = 0, volume = 0, inside = 0;
            for (int dz = -extent; dz <= extent; dz++) {
                for (int dy = -extent; dy <= extent; dy++, i += 4) {
                    int length = span(basis, dy, dz, half, false, rows, i);
                    volume += length;
                    if (length != 0 && shell) inside += span(basis, dy, dz, half, true, rows, i + 2);
                    else empty(rows, i + 2);
                }
            }
            if (volume <= volumeBudget && volume - inside <= writeBudget)
                return new Raster(extent, rows, volume, volume - inside);
            half = Math.max(0.5, half - 0.125);
        }
    }
}
