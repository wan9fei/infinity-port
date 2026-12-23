package net.jhjack.infinity.worldgen.random;

import static java.lang.Math.*;

final class SkyRemains extends WildGrowth {
    SkyRemains(long seed) {
        super(seed);
    }

    @Override
    void grow(WildKind kind) {
        switch (kind) {
            case RIBCAGE -> ribcage();
            case SPINE -> spine();
            case AMMONITE -> ammonite();
            case CLAW -> claw();
            case TUSKS -> tusks();
            case SCUTE -> scute();
            case FEATHER -> feather();
            case WING -> wing();
            case ANTLER -> antler();
            case JAW -> jaw();
            case TRACK -> track();
            case TRILOBITE -> trilobite();
            case VERTEBRA -> vertebra();
            default -> throw new IllegalArgumentException(kind.name());
        }
    }

    private void ribcage() {
        int count = n(7, 13);
        double arc = signed(23);
        V prev = null;
        for (int i = 0; i < count; i++) {
            double t = i / (double) (count - 1), w = 24 + 24 * sin(PI * t);
            V c = p(t * 165 - 82, 12 * sin(t * PI), arc * cos(t * PI));
            orb(c, 9, VEIN);
            if (prev != null)
                rod(prev, c, 6, BODY);
            for (int side : new int[] {-1, 1}) {
                if (chance(.13))
                    continue;
                V tip = c.add(5, -w * d(1, 1.63), side * w * .51);
                curve(c, c.add(3, 3, side * w), tip.add(0, 5, side * w * .68), tip, 5, 1, TIP);
            }
            prev = c;
        }
    }

    private void spine() {
        int length = n(13, 24);
        double bend = d(20, 47), frequency = d(3, 8);
        for (int i = 0; i < length; i++) {
            double t = i / (double) length, w = 13 - 8 * t;
            V a = p(216 * t - 108, 12 * cos(t * 4), bend * sin(t * frequency + phase));
            blob(a, 7, w, w, VEIN);
            taper(a, a.add(-11, w * 2.27, 0), w * .6, 1, BODY);
            for (int sign : new int[] {-1, 1})
                taper(a, a.add(-4, 3, sign * w * 2), w * .4, 1, TIP);
        }
    }

    private void ammonite() {
        double loops = d(1.35, 2.2);
        for (int i = 0; i < 97; i++) {
            double t = i / 96., a = t * loops * TAU, r = 5 + 71 * t * t, th = 4 + 23 * t * t;
            V at = p(r * cos(a), r * sin(a), 0);
            orb(at, th, i % 4 == 0 ? VEIN : BODY);
            if (i > 56 && i % 3 == 0)
                taper(at, at.mul(1.53), 6, 1, TIP);
        }
    }

    private void claw() {
        rock(O, 48, 35, 23, BODY);
        int teeth = n(4, 9);
        for (int s : new int[] {-1, 1}) {
            V prev = O;
            for (int i = 0; i <= teeth; i++) {
                double t = (double) i / teeth;
                V tip = p(26 + t * 83, s * (17 + 21 * sin(t * PI) - 12 * t), 7 * cos(t * PI));
                taper(prev, tip, 15 - 10 * t, 14 - 12 * t, BODY);
                if (i > 0)
                    taper(tip, tip.add(3, -s * d(8, 21), 0), 6, 0, VEIN);
                prev = tip;
            }
        }
    }

    private void tusks() {
        int count = n(2, 5);
        for (int i = 0; i < count; i++) {
            V root = p(-69 + i * 36, signed(14), signed(16));
            int side = i % 2 == 0 ? 1 : -1;
            double h = d(71, 137);
            V end = root.add(38 * side, h, -13);
            curve(root, root.add(74 * side, 5, 24), end.add(51 * side, -19, 8), end, 18, 1, BODY);
            rock(root, 23, 19, 21, TIP);
        }
    }

    private void scute() {
        int layers = n(4, 8);
        for (int j = 0; j < layers; j++) {
            double t = (double) j / layers, w = 36 + 31 * sin(t * PI);
            for (int i = -2; i <= 2; i++) {
                if (chance(.09))
                    continue;
                V c = p(i * w * .4, -5 * i * i, 23 * j);
                blob(c, w * .27, 12, 17, abs(i) == 2 ? VEIN : j % 2 == 0 ? BODY : TIP);
                taper(c, c.add(0, 15, -12), 6, 1, SEED);
            }
        }
    }

    private void feather() {
        double curve = signed(37), slant = signed(19);
        int vanes = n(18, 32);
        V prev = O;
        for (int i = 0; i < vanes; i++) {
            double t = i / (double) vanes;
            V a = p(slant * t, 169 * t, curve * t * t);
            taper(prev, a, 5 - 3 * t, 5 - 4 * t, VEIN);
            for (int s : new int[] {-1, 1}) {
                if (t < .1 || chance(.09))
                    continue;
                double reach = 44 * pow(sin(PI * t), .65) * d(.69, 1.1);
                taper(a, a.add(reach * s, 28 * (1 - t) + 8, 7), 4, .6, i % 5 == 0 ? TIP : BODY);
            }
            prev = a;
        }
    }

    private void wing() {
        V elbow = p(47, d(54, 81), 0), tip = elbow.add(d(62, 119), -28, 3);
        rod(O, elbow, 7, VEIN);
        rod(elbow, tip, 5, VEIN);
        int fingers = n(4, 8);
        V prev = O;
        for (int i = 0; i <= fingers; i++) {
            double t = (double) i / fingers;
            V end = p(119 * t, -44 + 99 * t * t, 23 * sin(t * PI));
            for (int j = 1; j < 8; j++) {
                double u = j / 8.;
                rod(elbow, prev.to(end, u).add(0, 6 * sin(u * PI), 0), 2.6, BODY);
            }
            taper(elbow, end, 5, 2, TIP);
            prev = end;
        }
    }

    private void antler() {
        double h = d(56, 92), lean = signed(17);
        for (int s : new int[] {-1, 1}) {
            V a = O;
            for (int j = 1, k = n(4, 7); j <= k; j++) {
                double t = (double) j / k;
                V b = p(s * (17 + 51 * sin(t * PI * .78)), h * t, lean * t - 9);
                taper(a, b, 10 - 7 * t, 9 - 7 * t, BODY);
                taper(b, b.add(s * signed(25), d(19, 45), signed(27)), 7 - t * 4, 0, VEIN);
                a = b;
            }
        }
    }

    private void jaw() {
        int teeth = n(11, 21);
        double depth = d(44, 75);
        V prev = null;
        for (int i = 0; i <= teeth; i++) {
            double a = i * PI / teeth;
            V at = p(cos(a) * 67, 9 * cos(a * 2), sin(a) * depth);
            if (prev != null)
                rod(prev, at, 10, BODY);
            if (chance(.87))
                taper(at, at.add(signed(7), d(12, 43), signed(5)), 7, .6, TIP);
            if (i == 0 || i == teeth)
                taper(at, at.add(0, 44, -20), 12, 9, VEIN);
            prev = at;
        }
    }

    private void track() {
        int marks = n(3, 7);
        for (int i = 0; i < marks; i++) {
            V c = p(i * 37, i * 5 + signed(5), (i % 2 == 0 ? -1 : 1) * 21);
            rock(c, 24, 8, 21, BODY);
            blob(c.add(-4, 7, 0), 10, 4, 11, VEIN);
            for (int j = -1; j <= 1; j++)
                taper(c.add(0, 7, j * 4), c.add(18, 9, j * 12), 5, 1, TIP);
        }
    }

    private void trilobite() {
        int bands = n(8, 16);
        for (int i = 0; i < bands; i++) {
            double t = i / (double) bands, w = 19 + 29 * sin(PI * t);
            V c = p(0, 11 * sin(PI * t), 139 * t);
            blob(c, w, 10, 9, BODY);
            blob(c.add(0, 6, 0), w * .31, 10, 8, VEIN);
            for (int s : new int[] {-1, 1})
                taper(c.add(s * w * .55, 0, 0), c.add(s * w * 1.31, -7, -14), 9, 0, TIP);
        }
        blob(up(3), 42, 15, 21, SEED);
    }

    private void vertebra() {
        double w = d(36, 57), height = d(30, 52);
        blob(O, w, height, 25, BODY);
        blob(up(7), w * .46, height * .52, 38, CUT);
        taper(up(height - 7), p(0, height + 51, -12), 16, 4, VEIN);
        for (int sign : new int[] {-1, 1}) {
            V end = p(sign * d(78, 106), signed(17), signed(13));
            taper(p(sign * (w - 13), -7, 0), end, 19, 6, TIP);
            blob(end, 9, 12, 9, BODY);
        }
    }
}
