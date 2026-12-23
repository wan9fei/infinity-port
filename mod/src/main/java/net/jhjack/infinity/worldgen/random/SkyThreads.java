package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

final class SkyThreads extends WildGrowth {
    SkyThreads(long seed) {
        super(seed);
    }

    @Override
    void grow(WildKind kind) {
        switch (kind) {
            case HAIRLINE -> hairline();
            case ZIGZAG -> zigzag();
            case BRAID -> braid();
            case KNOT -> knot();
            case STREAMER -> streamer();
            case LOOPS -> loops();
            case FAN_WEB -> fanWeb();
            case CORKSCREW -> corkscrew();
            case RIPPLE -> ripple();
            case MAGNET -> magnet();
            case PENDULUM -> pendulum();
            case CROSSWIND -> crosswind();
            case RANDOM_WALK -> randomWalk();
            default -> throw new IllegalArgumentException(kind.name());
        }
    }

    private void hairline() {
        V a = p(-98, signed(34), signed(22));
        double h = d(22, 53), freq = d(3.5, 10), amp = d(19, 64);
        for (int i = 1; i <= 52; i++) {
            double t = i / 52.;
            V b = p(-98 + t * 196, h * sin(t * freq + phase), amp * cos(1.44 * t * freq + phase));
            thread(a, b, 1 + (i / 13) % 4);
            a = b;
        }
    }

    private void zigzag() {
        int corners = n(2, 6);
        V a = O;
        for (int i = 0; i < corners; i++) {
            V b = a.add(d(9, 22), signed(23), (i % 2 == 0 ? 1 : -1) * d(7, 35));
            thread(a, b, 1 + i % 3);
            a = b;
        }
    }

    private void braid() {
        int strands = n(3, 5);
        double waves = d(2.5, 5.5), w = d(14, 23), sag = d(9, 36);
        for (int i = 0; i < strands; i++) {
            V a = null;
            for (int j = 0; j <= 86; j++) {
                double t = j / 86., u = TAU * (waves * t + i / (double) strands);
                V b = p(t * 188 - 94, cos(u) * w - sag * sin(t * PI), w * sin(2 * u + phase));
                if (a != null)
                    rod(a, b, d(2.8, 3.6), i % 4 + 1);
                a = b;
            }
        }
    }

    private void knot() {
        int loops = n(2, 4), turns = loops + 1;
        double tube = d(15, 33), r = d(43, 64);
        V a = null;
        for (int i = 0; i <= 144; i++) {
            double u = i * TAU / 144, v = u * turns + phase;
            V b = polar(hand * u * loops, r + tube * cos(v), tube * sin(v));
            if (a != null)
                rod(a, b, 5, 1 + (i / 12) % 3);
            a = b;
        }
    }

    private void streamer() {
        int tails = n(3, 7);
        double curl = d(3, 8);
        for (int i = 0; i < tails; i++) {
            V prev = p(-90, 0, 0);
            for (int j = 1; j <= 32; j++) {
                double t = j / 32., f = (i - .5 * (tails - 1)) * 8;
                V pos = p(180 * t - 90, 28 * sin(t * curl + phase) + t * t * f, t * f * cos(t * 5 + .21 * i));
                taper(prev, pos, 6 - 4 * t, 5 - 4 * t, i % 3 + 1);
                prev = pos;
            }
        }
    }

    private void loops() {
        double loops = n(3, 8) * TAU, tilt = signed(27);
        V a = null;
        for (int i = 0; i <= 128; i++) {
            double t = i / 128., u = loops * t;
            V b = p(166 * t + 17 * sin(u), 23 * cos(u) + tilt * t, 11 * cos(u + phase));
            if (a != null)
                rod(a, b, 2.9, cos(u) > .73 ? TIP : BODY);
            a = b;
        }
    }

    private void fanWeb() {
        int rays = n(8, 18), steps = n(4, 9);
        double arc = d(2, 5.8), bend = signed(38);
        V[] a = new V[rays + 1];
        for (int i = 0; i <= rays; i++) {
            double t = i / (double) rays, ang = t * arc;
            a[i] = polar(ang, d(70, 99), bend * sin(t * 6));
            rod(O, a[i], 2, BODY);
            if (i > 0)
                for (int j = 1; j <= steps; j++) {
                    if (chance(.09))
                        continue;
                    double f = (double) j / steps;
                    V lo = a[i - 1].mul(f), hi = a[i].mul(f);
                    V mid = lo.to(hi, .5).add(0, -f * 6, 0);
                    thread(lo, mid, VEIN);
                    thread(mid, hi, TIP);
                }
        }
    }

    private void corkscrew() {
        int turns = n(2, 6);
        double lean = signed(31), pitch = d(85, 183);
        V prev = null;
        for (int i = 0; i <= 92; i++) {
            double t = i / 92.;
            V a = polar(t * TAU * turns * hand, 5 + 54 * (1 - t) * (1 - t), t * pitch).add(lean * t, 0, 0);
            if (prev != null)
                rod(prev, a, 7 - 5 * t, i % 8 == 0 ? TIP : BODY);
            prev = a;
        }
    }

    private void ripple() {
        int count = n(3, 8);
        double wave = signed(12);
        for (int i = 1; i <= count; i++) {
            double r = i * 92. / count, gap = d(.18, 1.45), start = d(0, TAU);
            V a = null;
            for (int j = 0; j <= 42; j++) {
                double u = start + (TAU - gap) * j / 42.;
                V b = polar(u, r, cos(3 * u + phase) * wave);
                if (a != null)
                    rod(a, b, 2.9, i % 2 + 1);
                a = b;
            }
        }
    }

    private void magnet() {
        V south = p(-42, 0, 0), north = p(42, 0, 0);
        int lines = n(8, 17);
        for (int i = 0; i < lines; i++) {
            double u = i * TAU / lines;
            V x = p(0, sin(u), cos(u)).mul(d(48, 116));
            curve(south, x.add(-113, 0, 0), x.add(113, 0, 0), north, 2, 2, i % 3 + 1);
        }
        orb(south, 12, SEED);
        orb(north, 14, VEIN);
    }

    private void pendulum() {
        int chains = n(2, 5);
        for (int j = 0; j < chains; j++) {
            double sag = d(38, 99), amt = d(11, 36);
            V prev = null;
            for (int i = 0; i <= 31; i++) {
                double t = i / 31.;
                V pos = p(184 * t - 92, -sag * 4 * t * (1 - t), j * amt + 3 * sin(phase + 5 * t));
                if (prev != null)
                    thread(prev, pos, BODY);
                if (i % 3 == 0)
                    orb(pos, d(4, 8), i % 2 == 0 ? TIP : VEIN);
                prev = pos;
            }
        }
    }

    private void crosswind() {
        double wind = signed(56), rise = d(3, 46);
        for (int i = 0, k = n(10, 26); i < k; i++) {
            V a = p(-90 + signed(19), signed(36), signed(46));
            V b = a.add(160 + signed(27), rise, wind);
            V c = a.add(43, 37, 18), e = b.add(-61, -29, 12);
            double t = d(.59, 1);
            curve(a, c, e, cubic(a, c, e, b, t), 0, 0, n(1, 4));
        }
    }

    private void randomWalk() {
        V a = O;
        int len = n(22, 61);
        for (int i = 0; i < len; i++) {
            V b = a.add(jitter(18, 21)).add(0, 3, 0);
            thread(a, b, 1 + (i / 6) % 3);
            if (i % 6 == 0)
                orb(b, d(2, 5), SEED);
            a = b;
        }
    }
}
