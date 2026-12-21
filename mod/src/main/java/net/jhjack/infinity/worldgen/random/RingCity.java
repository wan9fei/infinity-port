package net.jhjack.infinity.worldgen.random;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;

/**
 * Two concentric halls, a six-turn walk up the inner wall and a crown of 24 towers.
 * Measured in turns rather than metres along a chord so that the spiral stays joined
 * across the polar seam. Angles increase towards positive Z from the east entrance.
 */
final class RingCity {
    private static final int COUNT = 24;
    private static final int ORBIT = 684;
    private static final int[] X = new int[COUNT], Z = new int[COUNT];

    static {
        for (int i = 0; i < COUNT; i++) {
            X[i] = (int) Math.round(ORBIT * Math.cos(Math.TAU * i / COUNT));
            Z[i] = (int) Math.round(ORBIT * Math.sin(Math.TAU * i / COUNT));
        }
    }

    private RingCity() {}

    static void build(CityColumn out, long seed, int x, int z) {
        double r = Math.sqrt(x * x + z * z);
        if (r >= 796) return;
        double turns = Math.atan2(z, x) / Math.TAU;
        if (turns < 0) turns += 1;
        int axis = Math.min(Math.abs(x), Math.abs(z));
        int along = Math.max(Math.abs(x), Math.abs(z));
        int slice = (int) (turns * 1024);
        // The compass rose meets four radial streets. Thin aprons cover the cellar,
        // leaving the random terrain visible between the halls and below the bridges.
        if (axis <= 6 || r <= 33 || r >= 106 && r <= 213 || r >= 332 && r <= 461) {
            out.span(-2, 0, ROOF);
            if (axis == 6 || r > 28 && r < 31 || (along & 31) == 0 && axis < 7) {
                out.span(-16, -1, FRAME);
                out.put(0, (along & 15) == 0 && axis == 6 ? LAMP : TRIM);
            }
            if (r < 28 && Math.abs(Math.sin(8 * Math.TAU * turns)) * r < 1.2) out.put(0, FRAME);
        }

        if (r >= 111 && r < 134) spiral(out, r, slice);
        if (r >= 134 && r < 222) hall(out, r - 142, 68, 384, slice, axis);
        if (r >= 330 && r < 464) hall(out, r - 342, 108, 592, slice * 2, axis);
        // Slender uprights and continuous light bands suspend the open oculus above
        // the inner ring. Keep a clear view of the sky from the centre of the plaza.
        if (r >= 88 && r < 224) {
            int rib = slice & 63;
            if (r >= 146 && r < 159 && rib >= 28 && rib <= 35) {
                out.span(384, 528, FRAME);
                if ((rib == 28 || rib == 35) && r < 148) out.span(411, 491, ACCENT);
            }
            if (rib >= 29 && rib <= 34) out.span(510, 520, FRAME);
            if (r < 113 || r >= 145 && r < 161) {
                out.span(519, 523, TRIM);
                out.span(524, 541, WALL);
                out.span(542, 544, FRAME);
                if ((slice & 15) <= 2 && (r < 89 || r >= 160)) out.span(527, 537, LAMP);
            }
            if (r >= 113 && r < 145 && (slice & 7) < 2) out.span(527, 528, FRAME);
            if (r >= 160 && r < 224 && rib >= 28 && rib <= 35) {
                int h = 520 - (int) (r - 160) * 2;
                out.span(h - 7, h + 7, FRAME);
            }
        }
        if (r >= ORBIT - 108) {
            int i = (int) Math.round(turns * COUNT) % COUNT;
            tower(out, Seeds.mix64(seed + 167L * i), x - X[i], z - Z[i], axis);
            if (r > 721 && r <= 752) {
                out.span(429, 432, FRAME);
                out.span(433, 438, EMPTY);
                if (r < 723 || r > 750) out.put(433, (slice & 15) == 5 ? LAMP : TRIM);
                // Paired reflectors on the carriageway remain visible under an overhanging tower.
                if ((r >= 730 && r < 732 || r >= 741 && r < 743) && (slice & 3) == 0) out.put(432, LAMP);
            }
        }
        if (axis <= 10 && along >= 194 && along <= ORBIT) {
            out.gantry(along, axis, 8, 192, 20, false);
            out.gantry(along, axis, 9, 384, 28, true);
        }
    }

    private static void spiral(CityColumn out, double r, int slice) {
        int first = slice >> 4;
        for (int h = first; h <= 384; h += 64) {
            out.span(h - 2, h, FRAME);
            if (r < 113 && h > 0) out.put(h + 1, (slice & 31) < 2 ? LAMP : TRIM);
            if (r >= 129 && r < 131) out.put(h, TRIM);
            // The centre of a 23-wide deck receives neither skylight nor enough light
            // from the rail. Inset guides repeat once per step, including the polar seam.
            boolean guide = r >= 117 && r < 119 || r >= 126 && r < 128;
            if (guide) out.put(h, (slice & 15) <= 2 ? LAMP : TRIM);
            if (r >= 132 && (slice & 15) == 0) out.put(h, LAMP);
        }
    }

    private static void hall(CityColumn out, double radius, int width, int top, int slice, int axis) {
        int d = (int) Math.floor(Math.min(radius, width - radius));
        int bay = slice & 31;
        boolean rib = bay < 3 || bay > 28;
        if (d < 0) {
            if (axis > 11 && rib && d >= -6) out.span(-12, top, FRAME);
            for (int y = 64; y <= top; y += 64) {
                out.span(y - 3, y, d <= -7 ? TRIM : FRAME);
                if (axis > 11 && d == -7) out.put(y + 1, bay == 14 ? LAMP : WALL);
            }
            return;
        }
        out.span(-14, 0, FRAME);
        out.span(top - 2, top, ROOF);
        if (d >= 4) {
            boolean light = (d & 15) == 9 && (bay & 15) < 2;
            if (light) out.put(0, LAMP);
            for (int y = 8; y < top; y += 8) {
                if (axis < 12 && y < 42) continue;
                if (d < 16 || (y & 63) == 0) out.put(y, d == 15 ? TRIM : FRAME);
                if (d == 15 && bay == 18 || light && (d < 16 || (y & 63) == 0)) out.put(y, LAMP);
            }
            return;
        }
        int window = slice & 7;
        int arch = axis < 23 ? 28 + (int) Math.sqrt(23 * 23 - axis * axis) : 0;
        for (int y = 1; y < top; y++) {
            if (y <= arch || axis < 8 && (y > 192 && y < 201 || y > 384 && y < 393)) continue;
            int step = y & 7;
            if (y < arch + 5 || (y & 63) < 5 || rib && d < 2) out.put(y, FRAME);
            else if (step == 0 || d == 0 && (window < 4 || step < 2 || step >= 6)) out.put(y, WALL);
            else if (d == 2 && window >= 4 && step > 1 && step < 6) {
                out.put(y, (slice + (y >> 3)) % 43 == 0 && step == 4 ? LAMP : GLASS);
            }
        }
    }

    private static void tower(CityColumn out, long seed, int x, int z, int axis) {
        int a = Math.max(Math.abs(x), Math.abs(z)), b = Math.min(Math.abs(x), Math.abs(z));
        int radial = Math.max(a, (a + b) * 181 / 256);
        int width = 51 + (int) (seed & 15);
        if (radial > width + 9) return;
        int top = 544 + 8 * (int) ((seed >>> 6) % 26);
        int stripe = (Math.abs(x) - Math.abs(z)) & 15;
        out.span(-8, 0, FRAME);
        for (int h = 1; h <= top; h++) {
            int inset = Math.max(0, (h - top + 140) / 24) * 4;
            int d = width - inset - radial;
            if (d < -8) break;
            if (axis < 10 && (h < 18 || h > 192 && h < 202 || h > 384 && h < 394)) continue;
            if ((h & 63) < 3 || h == top) out.put(h, FRAME);
            else if (d < 0) {
                if (stripe < 3 && d > -6) out.put(h, TRIM);
            } else if (d < 3 && (stripe < 9 || (h & 7) < 3)) out.put(h, WALL);
            else if (d == 3 && stripe == 12 && (h & 31) < 2) out.put(h, LAMP);
            else if ((h & 7) == 0 && d < 12) out.put(h, FRAME);
        }
    }
}
