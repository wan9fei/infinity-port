package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;
import static net.jhjack.infinity.worldgen.random.MegaLandforms.Kind;

/** Ten giant, non-building phenomena. All sizes below are relative design coordinates. */
final class MegaNature extends Growth {
    private static final Kind[] TYPES = {Kind.CORONA, Kind.WORMHOLE, Kind.LEVIATHAN, Kind.SHATTER, Kind.SERPENT,
            Kind.PLUME, Kind.FALLS, Kind.KRAKEN, Kind.HARMONIC, Kind.IRIS};

    static Kind select(long seed) {
        int i = floorMod(Seeds.mix64(seed ^ 0x937aadc037fa19efL), TYPES.length + 5);
        return i < TYPES.length ? TYPES[i] : null;
    }
    private MegaNature(long seed) {
        super(seed);
    }

    static Model make(Kind kind, long seed, int radius, int height) {
        MegaNature g = new MegaNature(Seeds.mix64(seed ^ 0x7d045b17a32fa0e8L));
        switch (kind) {
            case CORONA -> g.corona();
            case WORMHOLE -> g.wormhole();
            case LEVIATHAN -> g.leviathan();
            case SHATTER -> g.shatter();
            case SERPENT -> g.serpent();
            case PLUME -> g.plume();
            case FALLS -> g.falls();
            case KRAKEN -> g.kraken();
            case HARMONIC -> g.harmonic();
            case IRIS -> g.iris();
            default -> throw new IllegalArgumentException(kind.name());
        }
        return g.finish(radius, height);
    }

    private void corona() {
        double r = d(34, 58), tilt = signed(.56);
        orb(O, r, BODY);
        orb(O, r - 2.6, CUT);
        int rays = n(16, 32);
        for (int j = 0; j < rays; j++) {
            double a = j * TAU / rays, reach = r + d(15, 67), w = d(.18, .61);
            V left = p(r * cos(a), r * sin(a), 0), right = p(r * cos(a + w), r * sin(a + w), 0);
            V outer = p(reach * cos(a + w * .5), reach * sin(a + w * .5), signed(28));
            curve(left, outer.add(0, 11, 14), outer.add(19, -13, -11), right, 2.3, .6, j % 3 == 0 ? TIP : VEIN);
            if (chance(.45))
                orb(outer, d(1, 4), SEED);
        }
        for (int i = 0; i < 99; i++) {
            double a = i * TAU / 99;
            orb(polar(a, r + 6, tilt * r * sin(a)), 2.6, i % 8 == 0 ? SEED : TIP);
        }
    }

    private void wormhole() {
        double bend = signed(37), twist = d(1, 4) * hand, rim = d(42, 70);
        int count = n(10, 20);
        V[] prev = new V[count];
        for (int j = -21; j <= 21; j++) {
            double t = j / 21., radius = 10 + rim * t * t;
            V c = p(t * 96, bend * (1 - t * t), 21 * sin(t * PI));
            V first = null, last = null;
            for (int i = 0; i < count; i++) {
                double a = i * TAU / count + twist * t;
                V v = c.add(0, radius * cos(a), radius * sin(a));
                if (prev[i] != null)
                    rod(prev[i], v, 1.6, i % 3 == 0 ? TIP : BODY);
                if (first == null)
                    first = v;
                if (j % 3 == 0 && last != null)
                    rod(last, v, abs(j) == 21 ? 3.4 : 1.7, abs(j) == 21 ? SEED : VEIN);
                last = v;
                prev[i] = v;
            }
            if (j % 3 == 0)
                rod(last, first, abs(j) == 21 ? 3.4 : 1.7, VEIN);
        }
    }

    private void leviathan() {
        whale(O, 1);
        int young = n(1, 3);
        for (int j = 0; j < young; j++) {
            double angle = phase + j * TAU / young;
            whale(p(signed(52), 65 * sin(angle), 79 * cos(angle)), d(.24, .49));
        }
    }
    private void whale(V c, double size) {
        double lift = signed(25), sway = signed(18);
        V head = c.add(-18 * size, 0, 0), tail = c.add(86 * size, lift * size, sway * size);
        blob(head, 57 * size, 21 * size, 24 * size, BODY);
        blob(head, 54 * size, 18 * size, 21 * size, CUT);
        curve(c.add(28 * size, 0, 0), c.add(52 * size, -8 * size, 0), tail.add(-17 * size, 0, 0), tail, 10 * size,
                4 * size, VEIN);
        for (int s : new int[] {-1, 1}) {
            V end = tail.add(6 * size, 3 * size, 33 * size * s);
            taper(tail, end, 7 * size, 1, TIP);
            taper(head.add(-8 * size, -8 * size, s * 17 * size), c.add(13 * size, -27 * size, s * 46 * size),
                    6 * size, 1, VEIN);
            orb(head.add(-29 * size, 0, s * 20 * size), 3 * size, SEED);
            curve(head.add(-57 * size, -3 * size, 0), head.add(-48 * size, -9 * size, s * 12 * size),
                    head.add(-23 * size, -12 * size, s * 26 * size), head.add(-8 * size, -9 * size, s * 22 * size),
                    1.5, 1.5, TIP);
        }
        if (size == 1)
            for (int i = 0, k = n(4, 7); i < k; i++) {
                V a = head.add(-13, 20, 0);
                curve(a, a.add(0, 26, 0), a.add(jitter(24, 8)).add(0, 48, 0), a.add(jitter(24, 6)).add(0, 30, 0), 1.6,
                        0, SEED);
            }
    }

    private void shatter() {
        int shards = n(24, 43);
        double slope = signed(.8);
        for (int j = 0; j < shards; j++) {
            double a = j * 2.399963, dist = d(14, 76), w = d(4, 19);
            V point = polar(a, dist, signed(23) + slope * cos(a) * dist);
            V end = point.add(polar(a, d(17, 55), signed(22)));
            V edge = end.add(polar(a + PI / 2, w, signed(10)));
            for (int k = 0; k <= 11; k++)
                rod(point, end.to(edge, k / 11.), 1.45, k == 0 ? VEIN : k == 11 ? SEED : j % 3 + 1);
            rod(edge, end, 1.6, TIP);
            if (chance(.64))
                orb(end.add(jitter(20, 19)), d(1, 4), VEIN);
        }
    }

    private void serpent() {
        double r = d(49, 73), wave = d(11, 27), tilt = signed(.54);
        int humps = n(2, 5);
        V head = null, prev = null;
        for (int i = 0; i <= 99; i++) {
            double t = i / 99., a = t * (TAU - .19);
            V c = polar(a, r + 11 * sin(3 * a), wave * sin(humps * a) + tilt * r * cos(a));
            if (prev == null)
                head = c;
            else
                taper(prev, c, 9 - 6 * t, 9 - 6 * t, i % 8 == 0 ? VEIN : BODY);
            if (i % 3 == 0)
                taper(c, c.add(polar(a, 4, 18 - 12 * t)), 5 - 2 * t, 0, TIP);
            prev = c;
        }
        blob(head, 14, 13, 21, VEIN);
        blob(head.add(0, -2, -11), 16, 4, 18, CUT);
        for (int s : new int[] {-1, 1}) {
            orb(head.add(s * 11, 6, -4), 3, SEED);
            taper(head.add(s * 6, 7, 8), head.add(s * 13, 26, 23), 4, 1, TIP);
        }
    }

    private void plume() {
        double h = d(89, 148), wind = signed(43), w = d(44, 74);
        for (int j = 0; j < 38; j++) {
            double t = j / 37., r = d(8, 15) + 12 * (1 - t);
            V c = p(wind * t, h * t, 9 * sin(phase + t * 5)).add(jitter(7, 6));
            rock(c, r, r * 1.15, r, j % 3 == 0 ? TIP : BODY);
        }
        for (int i = 0; i < 47; i++) {
            double a = i * 2.39996, f = sqrt((i + 1) / 47.), r = d(10, 22);
            V c = polar(a, w * f, h + 30 * (1 - f * f)).add(wind, signed(5), 0);
            rock(c, r, r * .82, r, chance(.21) ? SEED : VEIN);
            blob(c, r * .78, r * .64, r * .78, CUT);
        }
        for (int i = 0; i < 111; i++) {
            double a = TAU * i / 111;
            orb(polar(a, w * 1.31, h * .73 + 6 * sin(3 * a)).add(wind, 0, 0), d(2, 5), TIP);
        }
    }

    private void falls() {
        double height = d(84, 134), bend = signed(43);
        int ribbons = n(7, 15);
        for (int i = 0; i < ribbons; i++) {
            double z = 61. * i / ribbons - 30;
            V source = p(-91, height, z), rim = p(-7 + signed(8), height - 14, z + bend);
            curve(source, source.add(24, 5, bend), rim.add(-22, 3, 21), rim, 5, 4, i % 3 == 0 ? VEIN : BODY);
            V basin = p(d(28, 71), 0, z);
            curve(rim, rim.add(34, 0, 0), basin.add(-19, 31, 0), basin, 4, 2, i % 2 == 0 ? TIP : BODY);
            for (int j = 0; j < 6; j++)
                orb(basin.add(jitter(21, 12)), d(1.8, 5), SEED);
        }
        blob(p(-84, height - 3, 0), 21, 7, 41, VEIN);
        blob(p(51, -8, 0), 47, 9, 51, VEIN);
        blob(p(51, 2, 0), 38, 10, 43, CUT);
    }

    private void kraken() {
        blob(up(25), 32, 47, 32, BODY);
        blob(up(25), 29, 43, 29, CUT);
        for (int s : new int[] {-1, 1})
            orb(p(s * 25, 12, 17), 6, SEED);
        int arms = n(7, 12);
        for (int i = 0; i < arms; i++) {
            double a = i * TAU / arms, len = d(49, 88), sweep = signed(1.42), rise = signed(41);
            V last = polar(a, 28, 9);
            for (int j = 1; j <= 30; j++) {
                double t = j / 30., angle = a + t * sweep;
                V b = polar(angle, 26 + len * t, -42 * sin(t * PI) + rise * t + 10 * cos(t * 8 + phase));
                taper(last, b, 7 - 5 * t, 6.9 - 5 * t, i % 2 == 0 ? BODY : VEIN);
                if (j % 3 == 0)
                    orb(b.add(0, -7 + 4 * t, 0), d(2, 4), TIP);
                last = b;
            }
        }
    }

    private void harmonic() {
        int a = n(2, 5), b = a + 1, f = n(3, 7), strands = n(2, 5);
        double elongation = d(.6, .98);
        for (int i = 0; i < strands; i++) {
            double radius = 91 - 7 * i;
            V prev = null;
            for (int j = 0; j <= 288; j++) {
                double t = j * TAU / 288;
                V at = p(radius * sin(a * t + phase + i * .28), radius * elongation * sin(b * t),
                        radius * cos(f * t + i * .58));
                if (prev != null)
                    rod(prev, at, 2.1, i % 4 + 1);
                if (j % 24 == 0)
                    orb(at, d(3.5, 6), SEED);
                prev = at;
            }
        }
    }

    private void iris() {
        double width = d(63, 109), height = d(36, 59), pupil = d(5, 14), skew = signed(14);
        for (int i = 0; i < 129; i++) {
            double a = i * TAU / 128, c = cos(a), s = sin(a);
            V from = p(c * pupil, s * height * .66, 12);
            V to = p(c * height, s * height, 0);
            rod(from, to, 1.9, i % 4 == 0 ? VEIN : i % 3 == 0 ? TIP : BODY);
            orb(from, 2.5, SEED);
            if (i % 5 == 0)
                taper(to, to.add(d(8, 21) * c, s * d(8, 26), signed(12)), 2.4, .1, TIP);
        }
        for (int sign : new int[] {-1, 1}) {
            V prev = p(-width, 0, 0);
            for (int i = 1; i <= 48; i++) {
                double t = i / 48., u = 2 * t - 1;
                V next = p(width * u, sign * (height + 13) * sin(t * PI) + u * skew, 7 * sin(t * PI));
                rod(prev, next, 4, VEIN);
                if (i % 3 == 1)
                    taper(next, next.add(19 * u, sign * d(13, 41), signed(11)), 3, .5, TIP);
                prev = next;
            }
        }
    }
}
