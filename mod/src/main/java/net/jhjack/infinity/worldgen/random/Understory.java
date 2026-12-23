package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

final class Understory extends WildGrowth {
    Understory(long seed) {
        super(seed);
    }

    @Override
    void grow(WildKind kind) {
        switch (kind) {
            case REEDS -> reeds();
            case CLOVER -> clover();
            case SUNBURST -> sunburst();
            case CREEPER -> creeper();
            case CONE -> cone();
            case CURL -> curl();
            case HAIR_GRASS -> hairGrass();
            case PINCUSHION -> pincushion();
            case CALABASH -> calabash();
            case BELLFLOWER -> bellflower();
            case TOADSTOOL -> toadstool();
            case SHOOT -> shoot();
            case SPIDER_LILY -> spiderLily();
            default -> throw new IllegalArgumentException(kind.name());
        }
    }

    private void reeds() {
        int sprigs = n(3, 11);
        double wind = signed(17);
        for (int i = 0; i < sprigs; i++) {
            V base = jitter(42, 0), end = base.add(wind, d(61, 127), signed(13));
            rod(base, end, 5, BODY);
            taper(base.to(end, .22), end.add(28, -19, 7), 9, 0, VEIN);
            blob(end, 9, d(15, 26), 9, TIP);
        }
    }

    private void clover() {
        for (int i = 0, k = n(2, 5); i < k; i++) {
            V stem = jitter(42, 0), center = stem.add(jitter(13, 0)).add(0, d(25, 71), 0);
            rod(stem, center, 4, BODY);
            int leaves = chance(.18) ? 4 : 3;
            for (int j = 0; j < leaves; j++) {
                V leaf = center.add(polar(j * TAU / leaves + phase, 17, 4));
                blob(leaf, 17, 6, 17, j == 0 ? TIP : VEIN);
            }
        }
    }

    private void sunburst() {
        V top = p(signed(12), d(41, 87), signed(6));
        rod(O, top, 8, BODY);
        int count = n(6, 13);
        for (int j = 0; j < count; j++) {
            double a = j * TAU / count, r = d(39, 73);
            V petal = top.add(polar(a, r, signed(19)));
            taper(top, petal, 14, 6, j % 2 == 1 ? VEIN : TIP);
        }
        blob(top.add(0, 11, 0), 23, 11, 23, SEED);
    }

    private void creeper() {
        V a = p(-68, 0, -18);
        for (int j = 0, k = n(6, 10); j < k; j++) {
            V b = a.add(16, signed(5), signed(22));
            rod(a, b, 7, BODY);
            V tip = a.add(-9, 11, (j % 2 == 0 ? 1 : -1) * d(17, 39));
            taper(a, tip, 10, 3, VEIN);
            if (chance(.36))
                orb(tip, 12, TIP);
            a = b;
        }
    }

    private void cone() {
        int scales = n(14, 29);
        taper(O, up(111), 26, 9, BODY);
        for (int i = 0; i < scales; i++) {
            double t = i / (double) scales, a = 2.4 * i;
            V outer = polar(a, 24 + 21 * sin(PI * t), t * 111);
            taper(up(t * 99), outer, 16, 7, i % 4 == 0 ? VEIN : TIP);
        }
    }

    private void curl() {
        int curls = n(2, 5);
        for (int j = 0; j < curls; j++) {
            V foot = polar(j * TAU / curls, 34, 0), c = foot.add(0, d(49, 107), 0);
            rod(foot, c, 5, BODY);
            V prev = c;
            for (int i = 0; i <= 15; i++) {
                double a = .53 * i, r = 21 - i;
                V at = c.add(19 + r * cos(PI - a), r * sin(PI - a), 4);
                rod(prev, at, 6, i < 10 ? VEIN : TIP);
                prev = at;
            }
        }
    }

    private void hairGrass() {
        double wind = d(28, 72);
        for (int i = 0, k = n(12, 23); i < k; i++) {
            V base = jitter(46, 0), tip = base.add(wind, d(48, 96), signed(32));
            curve(base, base.add(0, 42, 0), tip.add(-36, 3, 0), tip, 8, 0, n(1, 3));
        }
    }

    private void pincushion() {
        int humps = n(5, 13);
        for (int i = 0; i < humps; i++) {
            V c = polar(i * 2.4, sqrt(i / (double) humps) * 57, 0);
            double h = d(12, 36);
            rock(c, d(23, 42), h, d(17, 38), i % 2 + 1);
            if (chance(.49))
                taper(c.add(0, h - 4, 0), c.add(7, h + 19, 0), 6, 3, TIP);
        }
    }

    private void calabash() {
        int count = n(2, 5);
        for (int j = 0; j < count; j++) {
            V base = polar(TAU * j / count, d(22, 52), 0);
            double r = d(16, 28);
            blob(base, r, r * 1.12, r, BODY);
            V top = base.add(signed(7), 1.31 * r, 0);
            orb(top, r * .72, VEIN);
            rod(top, top.add(-12, r * 1.29, 7), 5, TIP);
        }
    }

    private void bellflower() {
        V a = up(27), b = up(d(79, 142));
        rod(O, b, 6, BODY);
        for (int i = 0, k = n(3, 6); i < k; i++) {
            V c = a.to(b, i / (double) (k - 1));
            V end = c.add(polar(i * 2.4, 39, 0));
            rod(c, end, 4, VEIN);
            taper(end, end.add(0, -24, 0), 10, 19, TIP);
            orb(end.add(0, -32, 0), 7, SEED);
        }
    }

    private void toadstool() {
        double height = d(42, 91), radius = d(37, 74);
        V top = up(height);
        taper(O, top, 13, 8, BODY);
        blob(top, radius, 24, radius, VEIN);
        for (int i = 0; i < 15; i++) {
            V rim = top.add(polar(i * TAU / 15, radius * .81, -5));
            taper(rim, rim.add(0, -d(14, 31), 0), 11, 3, TIP);
            if (chance(.4))
                orb(rim.mul(.69).add(0, height * .31 + 25, 0), 8, SEED);
        }
    }

    private void shoot() {
        for (int i = 0, k = n(2, 7); i < k; i++) {
            V a = polar(i * 2.4, 11 + 7 * i, 0);
            double h = d(57, 147);
            taper(a, a.add(0, h, 0), 22, 1, BODY);
            for (int j = 0; j < 4; j++) {
                V leaf = a.add(polar(j * 2.4, 13, j * h * .18));
                taper(leaf, leaf.add(polar(j * 2.4, 9, 24)), 9, 0, j % 2 == 0 ? TIP : VEIN);
            }
        }
    }

    private void spiderLily() {
        V center = up(d(48, 86));
        rod(O, center, 6, BODY);
        int threads = n(7, 14);
        for (int j = 0; j < threads; j++) {
            double a = j * TAU / threads;
            V tip = center.add(polar(a, d(44, 74), signed(40)));
            curve(center, center.add(polar(a, 32, 52)), tip.add(polar(a, 25, 36)), tip, 7, 2,
                    j % 2 == 0 ? VEIN : TIP);
            orb(tip, 6, SEED);
        }
    }
}
