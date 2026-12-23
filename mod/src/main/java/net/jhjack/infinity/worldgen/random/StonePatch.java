package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

final class StonePatch extends WildGrowth {
    StonePatch(long seed) {
        super(seed);
    }

    @Override
    void grow(WildKind kind) {
        switch (kind) {
            case HOO_DOOS -> hooDoos();
            case SPLINTERS -> splinters();
            case TERRACES -> terraces();
            case BOMB -> bomb();
            case RIBBONS -> ribbons();
            case BLADE_KARST -> bladeKarst();
            case ERRATIC -> erratic();
            case VENT -> vent();
            case DROPSTONE -> dropstone();
            case BRAIDED_DELTA -> braidedDelta();
            case MUD_CRACK -> mudCrack();
            case STONE_WAVE -> stoneWave();
            case QUARTZ_ROSE -> quartzRose();
            default -> throw new IllegalArgumentException(kind.name());
        }
    }

    private void hooDoos() {
        for (int i = 0, k = n(2, 6); i < k; i++) {
            V foot = polar(i * TAU / k, d(18, 55), 0), cap = foot.add(signed(6), d(49, 129), signed(7));
            double w = d(11, 23);
            taper(foot, cap, w * 1.34, w * .67, BODY);
            rock(cap, w * 1.66, 14, w * 1.43, VEIN);
        }
    }

    private void splinters() {
        rock(O, 23, 23, 23, SEED);
        double arc = d(.7, 1.8);
        for (int i = 0, k = n(7, 22); i < k; i++) {
            double a = signed(arc), r = d(24, 90);
            V dir = polar(a, r, 0);
            taper(dir.mul(.63), dir.add(0, d(6, 20), 0), d(7, 16), 2, n(1, 3));
        }
    }

    private void terraces() {
        int steps = n(3, 6);
        for (int i = 0; i < steps; i++) {
            V c = p(23 * i - steps * 10, i * 13, signed(14));
            double w = d(32, 59);
            blob(c, 31, 17, w, VEIN);
            blob(c.add(0, 10, 0), 24, 8, w * .79, TIP);
        }
    }

    private void bomb() {
        V head = p(-14, 24, 0);
        rock(head, d(37, 58), d(39, 66), 41, BODY);
        for (int i = 0, k = n(3, 7); i < k; i++) {
            V t = p(d(37, 99), -2, signed(38));
            taper(head, t, d(9, 24), 2, i % 2 == 1 ? TIP : VEIN);
        }
    }

    private void ribbons() {
        int ridges = n(3, 7);
        for (int j = 0; j < ridges; j++) {
            V last = null;
            for (int i = -7; i <= 7; i++) {
                double f = i / 7., y = 7 * sin(5 * f + j);
                V b = p(i * 10, y, 18 * j + 23 * cos(3 * f + phase) - ridges * 9);
                if (last != null)
                    rod(last, b, d(9, 14), j % 2 == 0 ? BODY : VEIN);
                last = b;
            }
        }
    }

    private void bladeKarst() {
        double wind = signed(39);
        for (int j = 0, k = n(3, 6); j < k; j++) {
            double x = (j - k * .5) * 26, h = d(49, 127);
            for (int i = -2; i <= 2; i++) {
                V at = p(x, 0, i * 19);
                taper(at, at.add(wind, h - 9 * i * i + signed(6), -22), 12, 3, j % 3 + 1);
            }
        }
    }

    private void erratic() {
        rock(up(13), d(41, 78), d(31, 66), d(37, 61), BODY);
        for (int i = 0, k = n(5, 12); i < k; i++) {
            V x = polar(d(0, TAU), d(49, 84), -6);
            rock(x, d(8, 27), d(8, 22), d(9, 25), i % 3 == 0 ? TIP : VEIN);
        }
    }

    private void vent() {
        double h = d(59, 94), w = d(27, 49);
        taper(O, up(h), w + 22, w, BODY);
        for (int i = 0; i < 10; i++)
            rock(polar(i * TAU / 10, w, h + signed(11)), 15, 14, 15, VEIN);
        rod(up(11), up(h + 27), w * .77, CUT);
        blob(up(14), w * .69, 10, w * .69, SEED);
    }

    private void dropstone() {
        rock(O, 65, 22, 71, VEIN);
        blob(up(23), 54, 32, 48, CUT);
        V c = p(signed(14), 6, signed(14));
        rock(c, 29, d(25, 49), 27, SEED);
        for (int j = 0, k = n(4, 8); j < k; j++)
            orb(polar(j * TAU / k, 58, 12), d(6, 14), TIP);
    }

    private void braidedDelta() {
        V start = p(-82, 41, 0);
        for (int j = -2; j <= 2; j++) {
            V split = p(-24, 21, j * 13), last = p(d(32, 89), 1, j * 34);
            taper(start, split, 19, 12, BODY);
            curve(split, p(8, 16, j * 39), last.add(-29, 3, -18), last, 14, 4, VEIN);
            rock(last, 18, 6, 17, TIP);
        }
    }

    private void mudCrack() {
        int spokes = n(4, 8);
        // At radius four a shallow patch becomes a single voxel layer. Keep
        // a lower bed beneath the fissures and expose it through a dry crust.
        rock(O, 77, 26, 77, BODY);
        rock(up(17), 68, 10, d(58, 70), VEIN);
        for (int j = 0; j < spokes; j++) {
            double a = TAU * j / spokes;
            V crack = polar(a + signed(.26), d(32, 48), 16);
            rod(up(18), crack, 6, CUT);
            taper(crack, polar(a, d(68, 84), 10), 7, 2, CUT);
            taper(crack, polar(a + d(.29, .65) * hand, 60, 15), 5, 1, CUT);
        }
    }

    private void stoneWave() {
        int bands = n(3, 6);
        for (int j = 0; j < bands; j++) {
            double offset = d(4, 22);
            for (int i = -7; i <= 7; i++) {
                V x = p(i * 11, 0, 26 * (j - bands * .5) + 18 * sin(i * .41 + phase));
                taper(x, x.add(-offset, 39 + 23 * cos(i * .56 + j), 4), 14, 5, j % 2 == 1 ? BODY : VEIN);
            }
        }
    }

    private void quartzRose() {
        int k = n(5, 11);
        for (int j = 0; j < k; j++) {
            double a = TAU * j / k, h = d(18, 71);
            V end = polar(a, d(46, 77), h);
            for (int i = -2; i <= 2; i++) {
                V d = polar(a + PI * .5, i * 13, 0);
                taper(d.mul(.41), end.add(d).add(0, -5 * i * i, 0), 10, 5, i == 0 ? VEIN : BODY);
            }
        }
        rock(up(27), 23, 27, 24, TIP);
    }
}
