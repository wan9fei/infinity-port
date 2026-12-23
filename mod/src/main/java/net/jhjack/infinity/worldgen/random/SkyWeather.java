package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

final class SkyWeather extends WildGrowth {
    SkyWeather(long seed) {
        super(seed);
    }

    @Override
    void grow(WildKind kind) {
        switch (kind) {
            case STORM_CLOUD -> stormCloud();
            case TORNADO -> tornado();
            case LIGHTNING -> lightning();
            case BREAKER -> breaker();
            case AURORA -> aurora();
            case SUNDOG -> sundog();
            case CIRRUS -> cirrus();
            case DUST -> dust();
            case GEYSER -> geyser();
            case FOAM -> foam();
            case SNOW_CORNICE -> snowCornice();
            case WHIRLPOOL -> whirlpool();
            case SPLASH -> splash();
            default -> throw new IllegalArgumentException(kind.name());
        }
    }

    private void stormCloud() {
        double wind = signed(24);
        for (int i = 0, k = n(8, 17); i < k; i++) {
            V puff = jitter(47, 13);
            rock(puff, d(24, 39), d(13, 34), d(18, 31), i % 4 == 0 ? VEIN : BODY);
            for (int j = 0; j < 3; j++) {
                V drop = puff.add(jitter(14, 0)).add(0, -21, 0);
                thread(drop, drop.add(wind, -d(15, 85), 0), TIP);
            }
        }
    }

    private void tornado() {
        double height = d(107, 171), slope = signed(46), waves = d(2.1, 4.5);
        int lanes = n(3, 6);
        for (int j = 0; j < lanes; j++) {
            V prev = O;
            for (int i = 1; i <= 67; i++) {
                double t = i / 67., r = 6 + 59 * t * t;
                V at = polar(TAU * (t * waves + j / (double) lanes), r, t * height)
                               .add(slope * t, 0, 14 * sin(t * 5));
                rod(prev, at, 3 + 3 * t, j % 2 + 1);
                if (chance(.08))
                    rock(at.add(jitter(14, 14)), 4, 5, 5, TIP);
                prev = at;
            }
        }
    }

    private void lightning() {
        V a = up(82);
        int steps = n(10, 18);
        for (int i = 1; i <= steps; i++) {
            V b = a.add(signed(18), -145. / steps, signed(12));
            taper(a, b, 4, 3, SEED);
            if (chance(.43)) {
                V end = a.add(jitter(58, 11)).add(0, -47, 0);
                V fork = a.to(end, .6).add(jitter(14, 7));
                rod(a, fork, 2.6, TIP);
                thread(fork, end, VEIN);
                thread(fork, fork.add(jitter(31, 9)).add(0, -20, 0), BODY);
            }
            a = b;
        }
    }

    private void breaker() {
        double arc = d(3.5, 5.1);
        for (int j = -18; j <= 18; j++) {
            double h = 42 + 12 * cos(j * .28 + phase);
            V c = p(5 * j, 0, 0), prev = c;
            for (int i = 1; i <= 17; i++) {
                double t = i / 17., a = t * arc;
                V b = c.add(0, (1 - cos(a)) * h, sin(a) * h * (1 - t * .51));
                rod(prev, b, 8 - 4 * t, t > .8 ? VEIN : BODY);
                prev = b;
            }
            if (chance(.61))
                orb(prev.add(jitter(18, 14)), d(3, 8), TIP);
        }
    }

    private void aurora() {
        double waves = d(6, 14), lean = signed(17);
        for (int i = 0; i < 82; i++) {
            double t = i / 81., a = waves * t;
            V base = p(196 * t - 98, 18 * cos(a * .7), 43 * sin(a + phase));
            double len = d(22, 41) + 23 * cos(t * 4);
            taper(base, base.add(lean, len, 4), 3.8, 1.2, t < .36 ? BODY : t < .74 ? VEIN : TIP);
            if (chance(.5))
                thread(base, base.add(-3, -d(5, 31), 0), SEED);
        }
    }

    private void sundog() {
        double slope = signed(.43);
        for (int j = 0, k = n(2, 4); j < k; j++) {
            double r = 46 + j * 14;
            for (int i = 0; i < 52; i++) {
                double a = TAU * i / 52 + phase;
                if (cos(3 * a) < -.58 || chance(.13))
                    continue;
                V c = p(cos(a) * r, sin(a) * r, cos(a) * r * slope);
                orb(c, d(3, 7), j + 1);
                if (i % 13 == 0)
                    rod(c, c.mul(1.26), 5, SEED);
            }
        }
        orb(O, 16, SEED);
    }

    private void cirrus() {
        double curl = d(20, 54);
        for (int i = 0, k = n(10, 23); i < k; i++) {
            V a = jitter(16, 7).add(-70, 0, 0), end = a.add(d(101, 169), signed(25), signed(33));
            curve(a, a.add(65, -6, curl), end.add(0, curl, -7), end, d(3, 8), 0, i % 3 + 1);
        }
    }

    private void dust() {
        double wind = d(67, 171);
        for (int i = 0; i < 50; i++) {
            double t = i / 49., r = 6 + t * 24;
            V a = p(wind * t * t, t * 100, 15 * sin(phase + t * 6)).add(jitter(r, r * .8));
            rock(a, r * d(.57, 1.15), r * .77, r * d(.75, 1.16), n(1, 3));
            if (i % 3 == 0)
                orb(a.add(jitter(r * 2, 33)), r * .19, SEED);
        }
    }

    private void geyser() {
        int sprays = n(7, 14);
        for (int i = 0; i < sprays; i++) {
            double a = i * TAU / sprays, h = d(61, 147), reach = d(31, 85);
            for (int j = 0; j <= 24; j++) {
                double t = j / 24.;
                V b = polar(a, reach * t * t, 4 * h * t * (1 - t));
                if (t < .63)
                    orb(b, (1 - t) * 8 + 2, t < .35 ? BODY : VEIN);
                else if (chance(.77))
                    orb(b.add(jitter(4, 5)), d(2, 5), TIP);
            }
        }
    }

    private void foam() {
        int count = n(8, 19);
        for (int i = 0; i < count; i++) {
            V c = jitter(58, 43);
            double r = d(11, 34);
            orb(c, r, i % 3 + 1);
            orb(c, r - 5, CUT);
            orb(c.add(0, r * .69, r * .67), r * .21, SEED);
        }
    }

    private void snowCornice() {
        double incline = signed(43);
        for (int j = 0; j < 26; j++) {
            V c = p(7 * j, incline * j / 25., 13 * sin(j * .37 + phase));
            rock(c, 14, d(8, 16), d(19, 35), BODY);
            V root = c.add(0, 1, -12);
            taper(root, root.add(signed(6), -d(15, 86), signed(6)), d(5, 11), .4, j % 2 == 0 ? VEIN : TIP);
        }
    }

    private void whirlpool() {
        int arms = n(3, 6);
        for (int j = 0; j < arms; j++) {
            V prev = up(-85);
            for (int i = 1; i <= 63; i++) {
                double t = i / 63.;
                V at = polar(TAU * (j / (double) arms + 1.55 * t), 12 + 77 * t, -85 * pow(1 - t, 3));
                taper(prev, at, 6 + t * 4, 6 + t * 3, j % 3 + 1);
                if (i % 5 == 0)
                    orb(at.add(0, d(6, 14), 0), 5, SEED);
                prev = at;
            }
        }
    }

    private void splash() {
        double waves = n(6, 12);
        for (int i = 0; i < 65; i++) {
            double a = i * TAU / 65, h = 32 + 23 * cos(waves * a + phase);
            V root = polar(a, 37, -21), top = polar(a, 62 + h * .24, h);
            taper(root, top, 7, 3, BODY);
            if (h > 43)
                orb(top.add(jitter(6, 9)).add(0, 17, 0), d(3, 7), TIP);
            orb(top, 4, VEIN);
        }
        orb(up(16), d(9, 22), SEED);
    }
}
