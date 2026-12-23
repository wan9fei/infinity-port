package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

final class SkyReef extends WildGrowth {
    SkyReef(long seed) {
        super(seed);
    }

    @Override
    void grow(WildKind kind) {
        switch (kind) {
            case SEA_FAN -> seaFan();
            case MEDUSA -> medusa();
            case ANEMONE -> anemone();
            case STARFISH -> starfish();
            case BIVALVE -> bivalve();
            case KELP -> kelp();
            case URCHIN -> urchin();
            case TUBE_SPONGE -> tubeSponge();
            case BRAIN_CORAL -> brainCoral();
            case LIONFISH -> lionfish();
            case NAUTILUS -> nautilus();
            case BARNACLE -> barnacle();
            case RAY -> ray();
            default -> throw new IllegalArgumentException(kind.name());
        }
    }

    private void seaFan() {
        int ribs = n(7, 14);
        double half = d(.75, 1.41);
        V prev = null;
        for (int j = 0; j <= ribs; j++) {
            double a = half * (2. * j / ribs - 1), len = d(79, 123);
            V tip = p(len * sin(a), len * cos(a), signed(9));
            taper(O, tip, 7, 2, BODY);
            for (int k = 1; k <= 7; k++) {
                V at = tip.mul(k / 7.);
                if (prev != null && chance(.83))
                    rod(at, prev.mul((k - .36) / 7.), 2.5, VEIN);
                if (chance(.48))
                    taper(at, at.add(signed(14), d(6, 21), signed(4)), 2, .3, TIP);
            }
            prev = tip;
        }
    }

    private void medusa() {
        double w = d(40, 67);
        blob(O, w, 36, w, BODY);
        blob(up(-16), w + 1, 27, w + 1, CUT);
        int count = n(9, 21);
        for (int j = 0; j < count; j++) {
            double angle = j * TAU / count;
            V top = polar(angle, w * .77, 10);
            V end = top.add(jitter(32, 7)).add(0, -d(72, 136), 0);
            curve(top, top.add(-16, -55, -23), end.add(26, 44, 21), end, d(2, 6), 0, j % 2 == 0 ? VEIN : TIP);
            orb(top, 6, SEED);
        }
    }

    private void anemone() {
        blob(O, 43, 28, 43, BODY);
        for (int i = 0, k = n(20, 48); i < k; i++) {
            double a = i * 2.39996;
            V start = polar(a, d(4, 37), 12), end = polar(a, d(23, 83), d(38, 104));
            curve(start, start.add(jitter(28, 3)).add(0, 42, 0), end.add(-21, -18, 19), end, 6, 3, VEIN);
            orb(end, d(4, 9), i % 5 == 0 ? SEED : TIP);
        }
    }

    private void starfish() {
        int limbs = n(4, 9);
        double bend = d(7, 37) * hand;
        rock(O, 31, 15, 31, BODY);
        for (int i = 0; i < limbs; i++) {
            double a = TAU * i / limbs;
            V end = polar(a, d(64, 103), signed(15));
            V elbow = end.mul(.46).add(polar(a + PI * .5, bend, 9));
            curve(O, elbow, elbow, end, 21, 1, BODY);
            for (int j = 1; j < 7; j++) {
                V c = cubic(O, elbow, elbow, end, j / 7.);
                orb(c.add(0, 14 - 1.7 * j, 0), 4, j % 2 == 0 ? VEIN : TIP);
            }
        }
    }

    private void bivalve() {
        int ribs = n(22, 38);
        double gape = d(19, 69);
        for (int i = 0; i <= ribs; i++) {
            double a = 2.3 * (i / (double) ribs - .5);
            for (int s : new int[] {-1, 1}) {
                V edge = p(88 * sin(a), s * gape, 86 * cos(a));
                curve(O, edge.mul(.32), edge.mul(.65).add(0, 22 * s, 0), edge, 6, 4, i % 3 == 0 ? VEIN : BODY);
            }
        }
        orb(p(0, 0, 49), 15, SEED);
    }

    private void kelp() {
        double current = signed(37);
        for (int j = 0, k = n(4, 11); j < k; j++) {
            V root = jitter(36, 5), a = root;
            int count = n(9, 21);
            for (int i = 1; i <= count; i++) {
                V b = root.add(current * i / count + 16 * sin(i * .54 + j), i * 8, 10 * sin(j + i * .21));
                rod(a, b, 3.8, BODY);
                V end = b.add(12, signed(26), i % 2 == 0 ? 19 : -19);
                taper(b, end, 6, 0, i % 3 == 0 ? TIP : VEIN);
                a = b;
            }
        }
    }

    private void urchin() {
        double size = d(24, 48);
        orb(O, size, BODY);
        for (int i = 0, k = n(80, 156); i < k; i++) {
            double t = (2. * i + 1) / k - 1;
            V axis = polar(2.39996 * i + phase, sqrt(1 - t * t), t);
            double len = size + d(23, 58);
            taper(axis.mul(size * .88), axis.mul(len), 4, .4, i % 5 == 0 ? TIP : VEIN);
        }
    }

    private void tubeSponge() {
        for (int i = 0, k = n(7, 14); i < k; i++) {
            V a = polar(i * 2.4, d(9, 56), 0), b = a.add(jitter(24, 3)).add(0, d(34, 117), 0);
            double r = d(9, 22);
            taper(a, b, r * .66, r, BODY);
            blob(b, r + 3, 6, r + 3, TIP);
            taper(b.add(0, 15, 0), b.to(a, .53), r * .77, r * .47, CUT);
        }
    }

    private void brainCoral() {
        rock(O, 72, 44, 65, BODY);
        int rows = n(10, 18);
        for (int j = 0; j <= rows; j++) {
            double h = PI * (.11 + .78 * j / rows);
            V prev = null;
            for (int i = 0; i <= 54; i++) {
                double a = TAU * i / 54;
                V at = polar(a, 68 * sin(h) + 4 * sin(6 * a + phase), 46 * cos(h) + 6 * cos(8 * a + j * .6));
                if (prev != null)
                    rod(prev, at, 4, j % 3 == 0 ? TIP : VEIN);
                prev = at;
            }
        }
    }

    private void lionfish() {
        int spines = n(7, 14);
        double lean = signed(31);
        for (int j = 0; j < spines; j++) {
            double a = j * 1.93 / spines;
            V b = p(j * 10, 6 * cos(a), 0);
            V tip = b.add(-56 * cos(a), d(64, 109) * cos(a * .6), lean * sin(a * 3));
            taper(b, tip, 6, 1, j % 2 == 0 ? SEED : VEIN);
            for (int i = 1; i <= 6; i++)
                taper(b.add(10. * i / 6, 0, 0), tip.to(b, .32), 3.3, 1, BODY);
            taper(b, b.add(-17, -d(9, 38), signed(12)), 7, 1, TIP);
        }
    }

    private void nautilus() {
        double sweep = d(8.1, 12.6);
        for (int i = 0; i < 72; i++) {
            double t = i / 71., u = t * sweep, r = 7 + 47 * t * t, th = 5 + 25 * t;
            V at = polar(u, r, 109 * t);
            blob(at, th, th * .8, th, i % 6 < 2 ? VEIN : BODY);
            if (i > 54)
                taper(at, at.add(polar(u, th * 1.46, 11)), 7, 1, TIP);
        }
    }

    private void barnacle() {
        int count = n(8, 17);
        rock(O, 71, 17, 57, BODY);
        for (int i = 0; i < count; i++) {
            V at = polar(i * 2.39996, 51 * sqrt(i / (double) count), 7);
            double h = d(18, 46), r = d(11, 20);
            taper(at, at.add(0, h, 0), r, r * .48, VEIN);
            for (int j = 0; j < 5; j++) {
                V peak = at.add(polar(j * TAU / 5, r * .48, h));
                taper(peak, peak.add(0, d(5, 17), 0), r * .29, 1, TIP);
            }
            orb(at.add(0, h + 3, 0), r * .42, CUT);
        }
    }

    private void ray() {
        double rise = signed(27);
        for (int s : new int[] {-1, 1})
            for (int j = 0; j <= 29; j++) {
                double t = j / 29.;
                V root = p(0, 6 * sin(PI * t), 98 * t - 52);
                V tip = p(s * (15 + 76 * pow(sin(PI * t), 1.5)), rise * sin(PI * t), 34 * t - 32);
                curve(root, root.to(tip, .32).add(0, -11, 0), tip.add(0, 7, 0), tip, 5, 3, j % 7 == 0 ? VEIN : BODY);
            }
        curve(p(0, 0, 32), p(0, 0, 87), p(34, 9, 96), p(0, 23, 137), 6, 0, TIP);
    }
}
