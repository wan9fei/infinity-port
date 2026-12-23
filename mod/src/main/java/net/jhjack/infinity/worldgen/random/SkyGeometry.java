package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

/**
 * Voxel tests in the site's rotated unit ball. Test the interior of the shape,
 * not rounded vertex positions, so an oblique edge stays connected across chunks.
 * Zero is empty. Positive numbers select one of four stable biome materials.
 */
final class SkyGeometry {
    private static final double PHI = (1 + sqrt(5)) / 2;
    private static final double SQRT3 = sqrt(3);
    private static final double[] CS = new double[6], SN = new double[6];
    static {
        for (int i = 0; i < CS.length; i++) {
            CS[i] = cos(i * PI / 3);
            SN[i] = sin(i * PI / 3);
        }
    }

    static int at(SkyForms.Kind kind, double x, double y, double z, SkyVariation params) {
        double a = abs(x), b = abs(y), c = abs(z);
        return switch (kind) {
            case CUBE_FRAME -> box(a, b, c, .56, .56, .56, .089 * params.width());
            case BOX_FRAME -> box(a, b, c, .81, .3 * params.aspect(), .40 * params.width(), .083 * params.width());
            case DODECAHEDRON -> polyhedron(a, b, c, false, false);
            case DODECA_FRAME -> polyhedron(a, b, c, false, true);
            case ICOSA_FRAME -> polyhedron(a, b, c, true, true);
            case TETRAKIS -> {
                // The 24 planes are all signed permutations of (1,1/2,0).
                double hi = max(a, max(b, c)), lo = min(a, min(b, c)), mid = a + b + c - hi - lo;
                double plane = hi + .5 * mid;
                if (plane > .49)
                    yield 0;
                if (plane < .437)
                    yield 1;
                yield mid - lo < .06 || hi - mid < .05 ? 4 : hi == a ? 1 : hi == b ? 2 : 3;
            }
            case TETRAHEDRON -> {
                double d = max(max(x + y + z, x - y - z), max(-x + y - z, -x - y + z));
                if (d > .305)
                    yield 0;
                yield d < .245 ? 1 : y > 0 ? (x > 0 ? 2 : 3) : (z > 0 ? 4 : 2);
            }
            case OCTA_FRAME -> {
                double h = a + b + c;
                yield h > .97 || h < .83 || min(a, min(b, c)) > .057 ? 0
                        : max(a, max(b, c)) > .82                    ? 4
                        : a < b&& a < c                              ? 1
                        : b < c                                      ? 2
                                                                     : 3;
            }
            case CYLINDER -> {
                double r2 = x * x + z * z;
                r2 /= params.aspect() * params.aspect();
                if (r2 > .281 || b > .72)
                    yield 0;
                if (b > .64)
                    yield r2 > .222 ? 4 : 2;
                if (r2 < .194 * params.width())
                    yield 0;
                yield b < .055 ? 3 : 1;
            }
            case MOBIUS -> mobius(x, y / params.width(), z * params.chirality());
            case GYROSCOPE -> params.gyroscope(x, y, z);
            case HOURGLASS -> hourglass(x / params.aspect(), y, z / params.aspect());
            case GEAR -> gear(x, y, z, params);
            case HORN -> horn(x, y / params.aspect(), z);
            case CRESCENT -> crescent(x, y, z / params.aspect());
            case BLOOM -> bloom(x, y, z, params);
            case LANTERN -> lantern(x / params.aspect(), y, z / params.aspect());
            case SNOWFLAKE -> snowflake(x, y / params.width(), z);
            case HONEYCOMB -> honeycomb(x, y / params.width(), z);
            case SAILBOAT -> sailboat(x * params.chirality(), y / params.aspect(), z);
            default -> throw new IllegalArgumentException(kind.name());
        };
    }

    private static int box(double x, double y, double z, double a, double b, double c, double edge) {
        if (x > a || y > b || z > c)
            return 0;
        boolean xx = x > a - edge, yy = y > b - edge, zz = z > c - edge;
        if (xx && yy && zz)
            return 4;
        return xx && yy ? 1 : yy && zz ? 2 : zz && xx ? 3 : 0;
    }

    /** Face normals of dual Platonic solids. In each sign orbit we need only the two
     * largest dot products. The second plane is essential for edges crossing a mirror plane. */
    private static int polyhedron(double x, double y, double z, boolean ico, boolean frame) {
        double r = ico ? PHI : 1, s = ico ? PHI - 1 : PHI;
        double a = r * x + s * y, b = r * y + s * z, c = r * z + s * x;
        double hi = max(a, max(b, c)), second = max(min(a, b), min(max(a, b), c));
        double samePlane = max(abs(r * x - s * y), max(abs(r * y - s * z), abs(r * z - s * x)));
        second = max(second, samePlane);
        if (ico) {
            double d = x + y + z;
            second = max(max(second, min(hi, d)), d - 2 * min(x, min(y, z)));
            hi = max(hi, d);
        }
        double limit = (ico ? 1.37638 : 1.51152) * (frame ? .94 : .53);
        if (hi > limit || frame && second < limit - .163)
            return 0;
        if (second > limit - .089)
            return 4;
        if (!frame && hi < limit - .095)
            return 1;
        return hi == a ? 1 : hi == b ? 2 : hi == c ? 3 : 4;
    }

    private static int mobius(double x, double y, double z) {
        if (abs(y) > .30)
            return 0;
        double r = sqrt(x * x + z * z);
        if (r < .37 || r > .96)
            return 0;
        // Half-angle identities turn the strip over exactly once.
        double co = sqrt(max(0, (1 + x / r) * .5)), si = copySign(sqrt(max(0, (1 - x / r) * .5)), z);
        double u = (r - .66) * co + y * si, v = y * co - (r - .66) * si;
        if (abs(u) > .26 || abs(v) > .044)
            return 0;
        return abs(u) > .204 ? 4 : abs(u) < .049 ? 2 : 1;
    }

    private static int hourglass(double x, double y, double z) {
        double h = abs(y), r2 = x * x + z * z;
        if (h > .86 || r2 > .25)
            return 0;
        if (h > .765)
            return 2;
        if (abs(abs(x) - .32) < .032 && abs(abs(z) - .32) < .032)
            return 4;
        double r = sqrt(r2), bound = h * .433 + .048;
        if (r > bound)
            return 0;
        if (r > bound - .04)
            return 1;
        return r < .032 || y > 0 && y < .43 || y < -.48 - r * .76 ? 3 : 0;
    }

    private static int gear(double x, double y, double z, SkyVariation params) {
        if (abs(y) > .14)
            return 0;
        double r = sqrt(x * x + z * z);
        if (r < .155 || r > .95)
            return 0;
        if (r < .30)
            return 4;
        if (abs(y) > .09)
            return 0;
        if (r >= .67 && r < .816)
            return 2;
        double a = atan2(z, x);
        if (r > .81)
            return cos(params.teeth() * a) > .02 ? 3 : 0;
        return abs(sin(params.struts() * a)) * r < .189 ? 1 : 0;
    }

    private static int horn(double x, double y, double z) {
        if (abs(y) > .71)
            return 0;
        double r = sqrt(x * x + z * z), w = .127 + .243 * (y + .71) * (y + .71);
        if (y > .61 && r > .52 && r < .68)
            return 4;
        if (y < -.596 && r < .22)
            return 2;
        if (abs(r - w) > .047)
            return 0;
        return y < -.2 ? 1 : cos(8 * atan2(z, x)) > .35 ? 3 : 2;
    }

    private static int crescent(double x, double y, double z) {
        double outer = x * x + y * y + z * z, inner = (x - .415) * (x - .415) + (y - .11) * (y - .11) + z * z;
        if (outer < .76 && inner > .69)
            return inner < .79 ? 2 : 1;
        double u = abs(x - .49), v = abs(y + .035);
        return u + v + abs(z) + 1.75 * min(u, v) < .29 ? 4 : 0;
    }

    private static int bloom(double x, double y, double z, SkyVariation params) {
        if (abs(y) > .41)
            return 0;
        double r = sqrt(x * x + z * z);
        if (r < .19 && abs(y) < .185)
            return 4;
        double a = atan2(z, x);
        double lobes = cos(params.petals() * a);
        double rim = .62 + .28 * lobes + .033 * cos(3 * a);
        if (r < .10 || r > rim || abs(y - params.curl() * r * r + .105) > .055 * params.width())
            return 0;
        return r > rim - .066 ? 3 : lobes > .91 ? 2 : 1;
    }

    private static int lantern(double x, double y, double z) {
        double h = abs(y), r = sqrt(x * x + z * z);
        if (y < -.63 && y > -.97 && r < .077)
            return 3;
        if (h > .655 || r > .535)
            return 0;
        if (h > .52)
            return r < .32 ? 2 : 0;
        double radius = .533 - y * y * .88;
        if (abs(r - radius) > .049)
            return 0;
        return cos(10 * atan2(z, x)) > .82 ? 4 : h < .075 ? 2 : 1;
    }

    private static int snowflake(double x, double y, double z) {
        if (abs(y) > .045)
            return 0;
        // Fold into one of six sectors, then test the trunk and two pairs of branches.
        double u = max(abs(x), abs(x) * .5 + abs(z) * .5 * SQRT3);
        double v = sqrt(max(0, x * x + z * z - u * u));
        if (u < .142)
            return 4;
        if (u < .93 && v < .047)
            return 1;
        if (v < .245 && abs(u - .56 - v * .74) < .05)
            return 2;
        return v < .138 && abs(u - .29 - v * .88) < .045 ? 3 : 0;
    }

    private static int honeycomb(double x, double y, double z) {
        if (abs(y) > .195)
            return 0;
        for (int i = 0; i < 7; i++) {
            double u = abs(i == 6 ? x : x - .55 * CS[i]), v = abs(i == 6 ? z : z - .55 * SN[i]);
            double hex = max(u, .5 * (u + SQRT3 * v));
            if (hex < .294 && hex > .224)
                return i == 6 ? 4 : i % 3 + 1;
        }
        return 0;
    }

    private static int sailboat(double x, double y, double z) {
        double w = abs(z);
        if (y < -.26 && y > -.56 && abs(x) < .79 + (y + .26) * .84 && w < .31 + (y + .26) * .54) {
            return y < -.33 ? 1 : 2;
        }
        if (abs(x) < .038 && y >= -.27 && y < .83 && w < .04)
            return 4;
        if (y < -.18 || y > .72)
            return 0;
        double breadth = (.74 - y) * (x < 0 ? .69 : .54);
        if (abs(x) > breadth || abs(x) < .03 || abs(z - .48 * x * (breadth - abs(x))) > .036)
            return 0;
        return x < 0 ? 2 : 3;
    }

    private SkyGeometry() {}
}
