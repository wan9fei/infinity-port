package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

final class SkyFlora extends WildGrowth {
    SkyFlora(long seed) {
        super(seed);
    }

    @Override
    void grow(WildKind kind) {
        switch (kind) {
            case WATERLILY -> waterlily();
            case DANDELION -> dandelion();
            case FERN -> fern();
            case AGAVE -> agave();
            case PITCHER -> pitcher();
            case POD -> pod();
            case CATKIN -> catkin();
            case BROMELIAD -> bromeliad();
            case GRAPES -> grapes();
            case LOTUS_ROOT -> lotusRoot();
            case WILLOW_ROOT -> willowRoot();
            case BURDOCK -> burdock();
            case SPORANGIA -> sporangia();
            default -> throw new IllegalArgumentException(kind.name());
        }
    }

    private void waterlily() {
        int whorls = n(1, 3), petals = n(5, 14);
        for (int h = 0; h < whorls; h++)
            for (int i = 0; i < petals; i++) {
                double a = TAU * (i + .47 * h) / petals, reach = d(70, 101) - 13 * h, height = d(6, 36) + 17 * h;
                V end = polar(a + signed(.16), reach, height);
                for (int j = -3; j <= 3; j++) {
                    double t = j / 3.;
                    V mid = polar(a + t * 2.8 / petals, .66 * reach, height * .26 + 7 * t * t);
                    curve(O, polar(a, 24, -9), mid, end, 4.7, 2.4, j == 0 ? VEIN : h % 2 == 0 ? BODY : TIP);
                }
            }
        blob(up(6), 18, 12, 18, SEED);
    }

    private void dandelion() {
        V center = up(d(80, 130));
        curve(O, p(19, 37, 7), p(-25, 63, 21), center, 4, 2, VEIN);
        double radius = d(33, 65), wind = d(9, 56);
        orb(center, 13, SEED);
        for (int i = 0, k = n(46, 90); i < k; i++) {
            double h = d(-.84, 1);
            V dir = polar(i * 2.39996, sqrt(1 - h * h), h);
            V end = center.add(dir.mul(radius * d(.83, 1.09)));
            if (dir.x() > .1 && chance(.29))
                end = end.add(wind, d(12, 34), 0);
            else
                thread(center, end, BODY);
            blob(end, d(3, 8), 4, 5, TIP);
        }
    }

    private void fern() {
        double curl = d(4.5, 8.1);
        V prev = O;
        for (int i = 1; i <= 47; i++) {
            double t = i / 47., a = t * t * curl;
            V next = prev.add(4 * sin(a), 4 * cos(a), .64 * cos(t * 7));
            rod(prev, next, 5 - 3 * t, BODY);
            if (i % 2 == 0)
                for (int side : new int[] {-1, 1}) {
                    double l = d(22, 46) * (1 - t);
                    V leaf = next.add(8 * sin(a), 10 * cos(a), side * l);
                    taper(prev, leaf, 6 * (1 - t) + 1, .3, i % 4 == 0 ? TIP : VEIN);
                }
            prev = next;
        }
    }

    private void agave() {
        for (int i = 0, k = n(13, 27); i < k; i++) {
            double a = i * 2.39996, t = (double) i / k, h = 99 - 71 * t + d(0, 17), w = 13 + 68 * t;
            V end = polar(a + .28 * hand, w, h);
            V joint = polar(a, .42 * w, h * .73);
            curve(O, joint, joint.add(0, 19, 0), end, 10, 1, i % 3 + 1);
            for (int side : new int[] {-1, 1})
                taper(O, joint.add(polar(a + side * PI * .5, 10, 3)), 6, 2, VEIN);
            taper(end, end.add(polar(a, 7, 7)), 3, 0, SEED);
        }
    }

    private void pitcher() {
        double h = d(62, 123), r = d(25, 42);
        V lip = p(h * .24, h, 0);
        taper(O, lip, r * .39, r, BODY);
        blob(lip, r + 7, 7, r + 7, VEIN);
        taper(lip.add(0, 11, 0), lip.add(-5, -h * .58, 0), r - 3, r * .36, CUT);
        V tip = lip.add(-r * .92, 0, 0), cover = tip.add(d(13, 31), d(26, 44), 0);
        rod(tip, cover, 5, BODY);
        blob(cover, r, 6, r * .82, TIP);
        curve(O, p(-71, 12, 0), p(-44, -33, 32), p(-58, -55, 0), 6, 1, SEED);
    }

    private void pod() {
        int ribs = n(3, 6);
        double gap = d(17, 42);
        for (int i = 0; i < ribs; i++) {
            double a = i * TAU / ribs;
            for (int j = -2; j <= 2; j++)
                curve(O, polar(a + .2 * j, 53, 37), polar(a + .2 * j, 28, 80), polar(a, gap, 106), 6, 2,
                        j == 0 ? VEIN : BODY);
        }
        for (int i = 0; i < 6; i++)
            orb(up(11 + i * 15), d(6, 10), TIP);
        for (int i = 0; i < 8; i++)
            orb(polar(i * 2.4, d(30, 73), d(65, 125)), d(2, 7), SEED);
    }

    private void catkin() {
        V last = O;
        for (int i = 1, k = n(10, 19); i <= k; i++) {
            V a = last.add(11, 3 * cos(i * .52), 4 * sin(i * .3));
            rod(last, a, 4, VEIN);
            if (chance(.76)) {
                int len = n(4, 14);
                for (int j = 1; j <= len; j++) {
                    V at = a.add(2 * sin(j * .5), -6 * j, 4 * cos(j * .4));
                    blob(at, 5 + 2 * sin(PI * j / len), 5, 6, j == len ? SEED : j % 3 == 0 ? TIP : BODY);
                }
            }
            last = a;
        }
    }

    private void bromeliad() {
        int n = n(14, 29);
        for (int i = 0; i < n; i++) {
            double a = i * 2.39996;
            V b = polar(a, d(54, 93), signed(6));
            curve(O, polar(a, 22, 31), b.add(0, 24, 0), b, 10, 1, i % 2 == 0 ? BODY : VEIN);
        }
        double lean = signed(18);
        for (int i = 0; i < 24; i++) {
            double h = i * 4, width = 16 - .45 * i;
            V c = p(lean * i / 23, h, 0);
            taper(c, c.add(polar(i * 2.4, width, d(7, 19))), 9, 2, i > 15 ? SEED : TIP);
        }
    }

    private void grapes() {
        int amount = n(6, 12);
        for (int j = 0; j < amount; j++) {
            double a = j * TAU / amount, length = d(39, 117);
            V right = polar(a, d(20, 50), -28);
            rod(up(25), right, 3, VEIN);
            for (int i = 0; i < length / 11; i++) {
                V c = right.add(4 * sin(i + .2 * j), -i * 11, 5 * cos(i * .63));
                orb(c, d(8, 14), i % 4 == 0 ? TIP : BODY);
            }
        }
        for (int i = 0; i < 3; i++)
            blob(polar(i * 2.1, 23, 22), 26, 5, 17, SEED);
    }

    private void lotusRoot() {
        V prev = O;
        for (int j = 0, k = n(2, 5); j < k; j++) {
            V a = prev.add(51, signed(25), signed(19));
            taper(prev, a, 14, 12, BODY);
            V mid = prev.to(a, .5);
            blob(mid, 31, 22, 22, TIP);
            for (int i = 0; i < 7; i++) {
                double angle = i * TAU / 7;
                V c = mid.add(0, sin(angle) * 13, cos(angle) * 13);
                rod(c.add(-22, 0, 0), c.add(22, 0, 0), 4, CUT);
            }
            for (int i = 0; i < 5; i++)
                taper(a, a.add(jitter(9, 5)).add(3, -d(9, 24), 0), 2, 0, VEIN);
            prev = a;
        }
    }

    private void willowRoot() {
        double bend = signed(32);
        for (int i = -8; i <= 8; i++) {
            V a = p(i * 9, 14 * cos(.31 * i), sin(i * .7) * 13);
            rod(a, a.add(10, -2, 0), 9, BODY);
            V end = a.add(bend, -d(31, 129), signed(24));
            V joint = a.to(end, .42).add(jitter(13, 0));
            curve(a, joint, joint.add(-16, -31, 0), end, d(3, 7), 1, VEIN);
            for (int j = 0; j < 3; j++)
                thread(joint, end.add(jitter(23, 18)), TIP);
        }
    }

    private void burdock() {
        double w = d(36, 60);
        rock(O, w, w, w, BODY);
        int count = n(40, 90);
        for (int i = 0; i < count; i++) {
            double h = (2. * i + 1) / count - 1;
            V u = polar(i * 2.39996, sqrt(1 - h * h), h);
            V end = u.mul(w + d(7, 26));
            taper(u.mul(.8 * w), end, 6, 1, VEIN);
            rod(end, end.add(-3, 5, -3), 2.2, TIP);
        }
    }

    private void sporangia() {
        for (int i = 0, k = n(9, 24); i < k; i++) {
            double a = i * 2.39996, len = d(25, 96);
            V from = polar(a, d(0, 22), 0), top = polar(a, d(32, 72), len);
            curve(from, from.add(0, len * .64, 0), top.add(jitter(26, 10)), top, 3, 1.7, BODY);
            blob(top, d(7, 13), d(9, 21), 8, i % 3 == 0 ? VEIN : TIP);
            if (chance(.35))
                for (int j = 0; j < 6; j++)
                    orb(top.add(jitter(13, 12)).add(0, 27, 0), 2, SEED);
        }
    }
}
