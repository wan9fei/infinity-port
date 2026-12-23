package net.jhjack.infinity.worldgen.shape;

import java.util.SplittableRandom;
import net.jhjack.infinity.worldgen.random.Seeds;

import static java.lang.Math.*;

/** Site-dependent rotation and size. Uses the pre-existing volume as a hard ceiling. */
record ShapeVariation(boolean variable, CubeRotation rotation, double fraction, double flatten) {
    static ShapeVariation at(long seed, int biome, long pos) {
        var rotation = CubeRotation.forSite(seed, biome, pos);
        boolean varied = !rotation.equals(CubeRotation.UPRIGHT);
        var rng = new SplittableRandom(Seeds.mix64(seed ^ pos ^ ((long) biome << 23) ^ 0x53d267663914e47dL));
        return new ShapeVariation(varied, rotation, .47 + .53 * sqrt(rng.nextDouble()), rng.nextDouble(.48, .95));
    }

    double radius(double drawn, int minimum) {
        return variable ? min(drawn, max(minimum, drawn * fraction)) : drawn;
    }

    /** Exact count of the unrotated shape, including truncation by the world limits. */
    static int legacyVolume(ShapeMetric metric, double radius, int bottom, int top) {
        int e = (int) ceil(radius) - 1;
        int n = 0;
        for (int y = max(-e, bottom); y <= min(top, e); y++) {
            if (metric == ShapeMetric.TAXICAB) {
                int side = e - abs(y);
                n += 1 + 2 * side * (side + 1);
            } else {
                for (int z = -e; z <= e; z++) {
                    double q = radius * radius - y * y - z * z;
                    if (q > 0)
                        n += 2 * (int) ceil(sqrt(q)) - 1;
                }
            }
        }
        return n;
    }

    CubeRotation.Raster fit(
            ShapeMetric metric, double radius, int volumeCap, int writeCap, boolean shell, int extentCap) {
        if (metric == ShapeMetric.CHESSBOARD || volumeCap <= 0 || writeCap <= 0 || extentCap < 0)
            throw new IllegalArgumentException("Invalid shape budget");
        var a = rotation.axes();
        boolean oct = metric == ShapeMetric.TAXICAB;
        // An octahedron has four pairs of opposing planes. An oblate sphere
        // satisfies x²+y²+z² + (1/b²-1)(axis · p)² < R².
        CubeRotation.Axis[] planes = null;
        if (oct) {
            planes = new CubeRotation.Axis[4];
            for (int i = 0; i < 4; i++) {
                int s = (i & 1) == 0 ? 1 : -1, t = (i & 2) == 0 ? 1 : -1;
                planes[i] = new CubeRotation.Axis(a[0].x() + s * a[1].x() + t * a[2].x(),
                        a[0].y() + s * a[1].y() + t * a[2].y(), a[0].z() + s * a[1].z() + t * a[2].z());
            }
        }
        double rad = min(radius, extentCap + .95);
        int w = 2 * (int) ceil(rad) - 1;
        var rows = new byte[w * w * 4];
        while (true) {
            int e = (int) ceil(rad) - 1;
            int width = 2 * e + 1, volume = 0, interior = 0, i = 0;
            for (int z = -e; z <= e; z++)
                for (int y = -e; y <= e; y++, i += 4) {
                    volume += oct ? CubeRotation.span(planes, y, z, rad, false, rows, i)
                                  : ellipse(a[1], y, z, rad, rows, i);
                    rows[i + 2] = 1;
                    rows[i + 3] = 0;
                }
            if (shell) {
                // Intersect all six neighbouring intervals. This excludes thin diagonals
                // from the interior and keeps the shell intact for arbitrary rotation.
                int stride = 4 * width;
                for (int z = 1; z < width - 1; z++)
                    for (int y = 1; y < width - 1; y++) {
                        i = 4 * (z * width + y);
                        if (rows[i] + 2 > rows[i + 1])
                            continue;
                        int lo = max(rows[i] + 1,
                                max(max(rows[i - 4], rows[i + 4]), max(rows[i - stride], rows[i + stride])));
                        int hi = min(rows[i + 1] - 1,
                                min(min(rows[i - 3], rows[i + 5]), min(rows[i - stride + 1], rows[i + stride + 1])));
                        if (lo > hi)
                            continue;
                        rows[i + 2] = (byte) lo;
                        rows[i + 3] = (byte) hi;
                        interior += hi - lo + 1;
                    }
            }
            if (volume <= volumeCap && volume - interior <= writeCap)
                return new CubeRotation.Raster(e, rows, volume, volume - interior);
            double shrink =
                    min(cbrt((double) volumeCap / volume), sqrt((double) writeCap / max(1, volume - interior)));
            rad = max(.5, min(rad - .125, rad * shrink));
        }
    }

    private int ellipse(CubeRotation.Axis axis, int y, int z, double radius, byte[] out, int i) {
        double f = 1 / (flatten * flatten) - 1;
        double h = y * axis.y() + z * axis.z();
        double a = 1 + f * axis.x() * axis.x(), b = f * h * axis.x(), c = y * y + z * z + f * h * h - radius * radius;
        double d = b * b - a * c;
        if (d <= 0) {
            out[i] = 1;
            out[i + 1] = 0;
            return 0;
        }
        double r = sqrt(d);
        int lo = (int) floor((-b - r) / a) + 1, hi = (int) ceil((-b + r) / a) - 1;
        out[i] = (byte) lo;
        out[i + 1] = (byte) hi;
        return max(0, hi - lo + 1);
    }
}
