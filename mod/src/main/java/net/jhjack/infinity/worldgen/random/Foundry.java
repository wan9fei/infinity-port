package net.jhjack.infinity.worldgen.random;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;

/** Long pipe works, suspended catwalks, hollow pressure vessels and open X-braced bents. */
final class Foundry {
    private Foundry() {}

    static void build(CityColumn out, long seed, int x, int z) {
        int a = Math.abs(x);
        int dz = (z & 255) - 128;
        int station = Math.floorDiv(z, 256);
        long s = Seeds.mix64(seed + 40199L * station + (x < 0 ? 77 : 0));
        int pier = a - 78;
        int module = Math.floorMod(z + 64, 128) - 64;
        if (Math.abs(pier) <= 18 && Math.abs(module) <= 18) {
            out.truss(pier, module, 16, -16, 544);
        }
        if (Math.abs(dz) < 120 && Math.abs(a - 259) < 120) {
            tank(out, a - 259, dz, 92 + (int) (s & 7), 400 + 16 * (int) (s >>> 9 & 15), s);
        }
        if (a >= 407 && a < 647) {
            int chimney = Math.floorMod(a - 407, 112) - 56;
            if (Math.abs(module) < 48 && Math.abs(chimney) < 46) {
                stack(out, chimney, module, 440 + 32 * (int) (s >>> 16 & 7));
            }
        }

        if (a < 8) {
            out.span(-2, 0, ROOF);
            if (a == 7 || (z & 15) == 0) out.span(-16, -1, FRAME);
            if (a == 6 && (z & 31) == 0) out.put(0, LAMP);
        }
        if (a <= 390 && Math.abs(dz) <= 8) out.gantry(x, dz, 7, 24, 12, false);
        if (a <= 96 && Math.abs(module) <= 13) {
            out.gantry(x, module, 12, 123, 32, true);
            out.gantry(x, module, 9, 358, 24, false);
            out.gantry(x, module, 8, 535, 20, false);
        }
        if (a > 58 && a < 97) {
            out.gantry(z, a - 78, 16, 93, 28, false);
            out.gantry(z, a - 78, 12, 321, 32, false);
            out.gantry(z, a - 78, 11, 488, 40, true);
        }

        // Interlocked risers and 38-block overhead conduits continue through each section.
        pipe(out, a - 78, z, 178, 19);
        pipe(out, a - 121, z, 316, 14);
        if (a < 510 && Math.abs(dz) < 65) {
            pipe(out, dz - 31, x, 138, 16);
            pipe(out, dz + 31, x, 128, 14);
            if (a >= 75 && Math.abs(dz) < 11) out.gantry(x, dz, 9, 292, 26, true);
        }
    }

    private static void pipe(CityColumn out, int x, int along, int y, int radius) {
        int joint = Math.floorMod(along, 48);
        boolean collar = joint < 4;
        int r = collar ? radius + 2 : radius;
        if (Math.abs(x) > r) return;
        int outer = (int) Math.sqrt(r * r - x * x);
        int core = radius - 3;
        int inner = Math.abs(x) >= core ? 0 : (int) Math.sqrt(core * core - x * x);
        byte material = collar ? FRAME : Math.abs(x) < 2 ? ACCENT : TRIM;
        out.span(y + inner, y + outer, material);
        out.span(y - outer, y - inner, material);
        if (Math.abs(x) < 6) out.put(y - core + 2, ROOF);
        if (x == 0 && joint == 0) out.put(y + core - 1, LAMP);
    }

    private static void stack(CityColumn out, int x, int z, int height) {
        double r = Math.sqrt(x * x + z * z);
        if (r < 17 || r > 42) return;
        for (int y = -16; y < height; y++) {
            double wall = 36.0 - 15.0 * Math.max(0, y) / height;
            if (r <= wall && r >= wall - 3) out.put(y, (y & 63) < 7 ? ACCENT : WALL);
            else if (r > wall && r <= wall + 6 && (y & 63) == 0) out.put(y, FRAME);
        }
    }

    private static void tank(CityColumn out, int x, int z, int width, int height, long seed) {
        double radial = Math.sqrt(x * x + z * z);
        if (radial > width + 6 || radial < width * .46) return;
        double angle = Math.atan2(z, x) + .001 * (seed & 63);
        boolean rib = Math.abs(Math.sin(16 * angle)) < .18;
        for (int y = -16; y <= height; y++) {
            double t = Math.max(0, y) / (double) height;
            double r = width * (.63 + .83 * (t - .65) * (t - .65));
            double d = radial - r;
            if (y < 36 && !rib && Math.abs(Math.sin(8 * angle)) < .75) continue;
            if (d >= -5 && d < 0) out.put(y, y > height - 15 || y < 50 ? FRAME : WALL);
            else if (d >= 0 && d < 3 && rib) out.put(y, TRIM);
            if ((y & 63) == 0 && d >= -12 && d <= 6) out.put(y, FRAME);
            if (y == height && d > -9 && d < 5) out.put(y, ACCENT);
        }
    }
}
