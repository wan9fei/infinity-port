package net.jhjack.infinity.worldgen.random;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;

/** Broken towers suspended from a cross-braced overhead platform, with torn lower stories. */
final class HangingCity {
    private HangingCity() {}

    static void build(CityColumn out, long seed, int x, int z) {
        // A broad shaft opens above the starting point. The broken face of every segment
        // varies independently from the neighbouring facade, even across negative coordinates.
        int i = Math.floorDiv(x, 160), j = Math.floorDiv(z, 160);
        long s = Seeds.mix64(seed + i * 7981L + j * 71299L);
        int dx = (x - 160 * i) - 80, dz = (z - 160 * j) - 80;
        int ax = Math.abs(dx), az = Math.abs(dz);
        int across = Math.max(ax, az);
        if (Math.abs(i) <= 5 && Math.abs(j) <= 6 && (s & 7) != 0) {
            int w = 45 + (int) (s >>> 5 & 15);
            int l = 46 + (int) (s >>> 15 & 15);
            int d = Math.min(w - ax, l - az);
            int bottom = 48 + 16 * (int) (s >>> 27 & 15);
            int top = 480 + 16 * (int) (s >>> 36 & 7);
            if (d >= 0) ruin(out, s, dx, dz, d, bottom, top);
            if (across <= 19) out.truss(dx, dz, 18, top, 662);
            if (across >= 47 && Math.min(ax, az) < 3 && (s & 128) == 0) {
                out.gantry(across, ax >= az ? dz : dx, 2, top - 104, 12, false);
            }
        }
        int distanceX = 80 - ax, distanceZ = 80 - az;
        if (distanceX < 9) out.gantry(z, distanceX, 7, 224, 14, false);
        if (distanceZ < 9) out.gantry(x, distanceZ, 7, 320, 16, false);
        if (across > 61) {
            out.span(656, 660, DARK);
            out.put(661, ROOF);
            if (across > 72) out.span(638, 655, FRAME);
            if ((across & 15) == 0) out.put(662, ACCENT);
        }
        if (Math.min(ax, az) <= 13) {
            out.gantry(ax < az ? z : x, ax < az ? dx : dz, 12, 658, 22, true);
        }
        if (Math.abs(z) < 6) {
            out.span(-2, 0, ROOF);
            if ((x & 15) < 2) out.span(-14, -3, FRAME);
        }
        // A few continuous maintenance shafts establish the vertical distance to the ground.
        if (i % 3 == 0 && j % 2 == 0 && dx < -39 && dz < -39) {
            out.truss(dx + 62, dz + 62, 10, -16, 660);
        }
    }

    private static void ruin(CityColumn out, long seed, int x, int z, int d, int base, int top) {
        int along = Math.abs(x) > Math.abs(z) ? z : x;
        int y0 = base + ((x + z + 140) / 4) + (int) (Seeds.mix64(seed + (x >> 2) * 83L + (z >> 2)) & 31);
        boolean window = Math.floorMod(along, 6) < 4;
        if (d >= 4 && (x & 15) > 2 && (z & 15) > 2) {
            for (int y = (y0 + 31) & ~31; y < top; y += 32) {
                if ((Seeds.mix64((x >> 3) * 8549L + (z >> 3) + 7L * y + seed) & 7) != 0) out.put(y, FRAME);
            }
        } else {
            for (int y = y0; y <= top; y++) {
                int h = y & 7;
                if (y < top - 38 && (Seeds.mix64(seed + (x >> 3) * 8191L + (z >> 3) + (y >> 4) * 133L) & 15) == 1) continue;
                if (d == 0 && (!window || h < 3)) out.put(y, y % 48 < 4 ? ACCENT : WALL);
                else if (d == 1 && (!window || (along & 15) == 3)) out.put(y, DARK);
                else if (d == 3 && h == 0) out.put(y, TRIM);
                else if (d >= 4 && ((x & 15) < 2 && (z & 15) < 2 || (y & 15) < 2)) out.put(y, FRAME);
            }
        }
        if (d == 1 && (along & 15) == 0) {
            int tail = (int) (Seeds.mix64(seed + along) & 63);
            out.span(y0 - tail, y0, FRAME);
            out.put(y0 - tail, LAMP);
        }
        out.span(top, top + 1, ROOF);
    }
}
