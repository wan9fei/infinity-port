package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

final class FloatingTerrain extends WildGrowth {
    FloatingTerrain(long seed) {
        super(seed);
    }

    @Override
    void grow(WildKind kind) {
        switch (kind) {
            case NEEDLE_ISLE -> needleIsle();
            case BOULDER_DRIFT -> boulderDrift();
            case WINDOW_ROCK -> windowRock();
            case SHELF_MESA -> shelfMesa();
            case SPLIT_RIDGE -> splitRidge();
            case TUFA_TOWERS -> tufaTowers();
            case CRATER -> crater();
            case GEODE -> geode();
            case ICEBERG -> iceberg();
            case ROCK_BRIDGE -> rockBridge();
            case BALANCE -> balance();
            case RIFT_PLATES -> riftPlates();
            case BASALT_FAN -> basaltFan();
            default -> throw new IllegalArgumentException(kind.name());
        }
    }

    private void needleIsle() {
        int roots = n(3, 8);
        double h = d(67, 137), r = d(52, 85);
        V tip = jitter(30, 0).add(0, -h, 0);
        strata(tip, O, 2, r, 13, d(4, 18), BODY);
        for (int j = 0; j < roots; j++) {
            V a = polar(phase + j * TAU / roots, r * .65, -5);
            taper(a, a.mul(.85).add(jitter(13, 0)).add(0, -d(22, h * .83), 0), d(8, 25), 1, VEIN);
        }
        rock(up(6), r, 9, r * .86, TIP);
        for (int i = 0, k = n(2, 7); i < k; i++) {
            V at = polar(d(0, TAU), d(0, r * .7), 9);
            rock(at, d(6, 18), d(7, 26), d(6, 18), SEED);
        }
    }

    private void boulderDrift() {
        int count = n(8, 24);
        double slope = signed(.46), bend = signed(35);
        for (int i = 0; i < count; i++) {
            double t = 2. * i / (count - 1) - 1, r = d(10, 27) * (1 - .43 * abs(t));
            V at = p(t * 95, t * 80 * slope, bend * sin(t * PI)).add(jitter(22, 26));
            rock(at, r, r * d(.57, 1.39), r * d(.63, 1.29), n(1, 3));
            if (chance(.56))
                rock(at.add(jitter(19, 23)), r * .28, r * .39, r * .47, SEED);
        }
    }

    private void windowRock() {
        double w = d(63, 95), h = d(50, 76), lean = signed(22);
        for (int i = -6; i <= 6; i++) {
            double t = i / 6.;
            rock(p(t * lean, t * h, 0), w * (1 - .31 * t * t), 12, d(18, 27), i % 3 == 0 ? VEIN : BODY);
        }
        int holes = n(1, 3);
        for (int i = 0; i < holes; i++)
            blob(p(signed(w * .6), signed(h * .46), 0), d(19, 31), d(14, 29), 39, CUT);
    }

    private void shelfMesa() {
        double lean = signed(47);
        int count = n(4, 9);
        for (int i = 0; i < count; i++) {
            double t = (double) i / count, w = 22 + 60 * pow(t, 3) + signed(6);
            rock(p(lean * t, i * 18, 0), w, 13, w * d(.68, 1.08), i % 3 == 1 ? VEIN : BODY);
        }
        rock(p(lean, count * 18, 0), 93, 14, d(46, 72), TIP);
    }

    private void splitRidge() {
        double separation = d(11, 21), tilt = signed(23);
        for (int i = -8; i <= 8; i++) {
            double x = i * 11, fracture = sin(i * .8 + phase) * 9, h = 26 + 29 * pow(cos(i * .46), 2);
            for (int s : new int[] {-1, 1}) {
                double rad = d(19, 37);
                V a = p(x, s * tilt + x * .17, fracture + s * (rad + separation));
                rock(a, 20, h * d(.72, 1.3), rad, BODY);
                taper(a, a.add(3, h * .8, -s * rad * .45), 10, 3, s == 1 ? VEIN : TIP);
            }
        }
    }

    private void tufaTowers() {
        for (int i = 0, k = n(6, 17); i < k; i++) {
            V a = polar(d(0, TAU), d(5, 70), signed(8));
            double h = d(27, 132), w = d(5, 16);
            V top = a.add(jitter(13, 0)).add(0, h, 0);
            taper(a, top, w * 1.48, w * .47, BODY);
            rock(top, w * d(.82, 1.58), w * .87, w, VEIN);
            for (int j = 1; j < h / 17; j++)
                orb(a.to(top, j * 17 / h), w * .88, j % 2 == 0 ? TIP : BODY);
        }
    }

    private void crater() {
        double depth = d(27, 53), offset = signed(19);
        rock(O, 86, depth, 81, BODY);
        blob(p(0, depth, offset), 54, depth * 1.38, 51, CUT);
        for (int j = 0, k = n(18, 39); j < k; j++) {
            V lip = polar(TAU * j / k, d(51, 67), depth * .67 + signed(5));
            rock(lip, 11, d(6, 19), 12, chance(.3) ? TIP : VEIN);
        }
        blob(p(0, -depth * .39, offset), 29, 6, 31, SEED);
    }

    private void geode() {
        rock(O, d(59, 73), 65, d(54, 69), BODY);
        blob(p(18, 20, 0), 54, 51, 45, CUT);
        blob(p(65, 51, 0), 56, 41, 42, CUT);
        for (int i = 0, k = n(20, 47); i < k; i++) {
            double a = d(0, TAU), phi = d(-1.1, 1.1);
            V x = polar(a, cos(phi) * 51, sin(phi) * 51);
            if (x.x() + x.y() > 35)
                continue;
            V at = x.add(18, 20, 0);
            taper(at, at.sub(x.mul(d(.23, .63))), d(4, 10), .4, n(2, 4));
        }
    }

    private void iceberg() {
        double water = d(66, 100);
        rock(O, water, 24, 58, VEIN);
        strata(p(signed(19), -d(54, 101), 0), O, 7, 47, 9, 11, BODY);
        for (int i = 0, k = n(5, 12); i < k; i++) {
            V base = jitter(38, 0);
            V peak = base.add(jitter(14, 0)).add(0, d(18, 76), 0);
            taper(base, peak, d(14, 33), d(2, 6), TIP);
            taper(peak, peak.add(6, -24, 6), 6, 1, SEED);
        }
    }

    private void rockBridge() {
        double rise = d(46, 89), width = d(55, 98);
        V prev = null;
        for (int i = 0; i <= 24; i++) {
            double t = i / 24., a = PI * t;
            V at = p(-width * cos(a), rise * sin(a), 19 * sin(TAU * t + phase));
            double r = (22 - 10 * sin(a)) * d(.85, 1.27);
            rock(at, r, r, r * d(1, 1.5), i % 5 == 0 ? TIP : BODY);
            if (prev != null)
                rod(prev, at, 8, VEIN);
            prev = at;
            if (i > 2 && i < 22 && chance(.2))
                taper(at, at.add(0, -d(12, 31), 1), 7, 0, VEIN);
        }
    }

    private void balance() {
        int height = n(4, 9);
        V a = O;
        for (int i = 0; i < height; i++) {
            double w = d(15, 39), h = d(7, 22);
            a = a.add(jitter(8, 0)).add(0, h * .85, 0);
            rock(a, w, h, w * d(.6, 1.4), i % 3 + 1);
            a = a.add(0, h * .80, 0);
        }
        rock(a.add(0, 17, 0), d(38, 64), 25, d(23, 45), SEED);
    }

    private void riftPlates() {
        int layers = n(3, 6);
        for (int j = 0; j < layers; j++) {
            double shear = signed(28), offset = signed(20);
            for (int i = -5; i <= 5; i++) {
                V c = p(14 * i + offset, j * 29 + shear * i / 5, 6 * sin(i + phase));
                blob(c, d(8, 13), d(4, 8), d(33, 60), j % 3 + 1);
                if (chance(.33))
                    rock(c.add(jitter(16, 14)), 9, 6, 8, SEED);
            }
        }
    }

    private void basaltFan() {
        int count = n(9, 22);
        double arc = d(.6, 1.4);
        for (int i = -count; i <= count; i++) {
            double a = arc * i / count, radius = d(55, 120);
            V end = p(sin(a) * radius, cos(a) * radius, signed(29));
            V root = p(19 * sin(a), 0, signed(13));
            rod(root, end, d(4.5, 9.5), i % 4 == 0 ? VEIN : BODY);
            taper(end, end.add(end.mul(.06)), 6, 4, i % 3 == 0 ? SEED : TIP);
        }
    }
}
