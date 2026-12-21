package net.jhjack.infinity.worldgen.random;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;

/** 729 cubed envelope. A ternary digit mask cuts atria on five scales, from 243 down to 3. */
final class GiantLattice {
    private static final int N = CityDistrict.SPONGE;
    private static final int H = 12;
    private static final int[] CUT = new int[N];

    static {
        for (int i = 0; i < N; i++) {
            for (int scale = 3, bit = 1; scale < N; scale *= 3, bit <<= 1) {
                if ((i / scale) % 3 == 1) CUT[i] |= bit;
            }
        }
    }
    private GiantLattice() {}

    static boolean present(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= N || y >= N || z >= N) return false;
        int a = CUT[x], b = CUT[y], c = CUT[z];
        return ((a & b) | (a & c) | (b & c)) == 0;
    }

    static void build(CityColumn out, long seed, int x, int z) {
        int u = x + N / 2, v = z + N / 2;
        if (u >= 0 && u < N && v >= 0 && v < N && (CUT[u] & CUT[v]) == 0) {
            int holes = CUT[u] | CUT[v];
            boolean edge = u % 81 < 2 || u % 81 >= 79 || v % 81 < 2 || v % 81 >= 79;
            boolean pier = u % 27 < 4 || v % 27 < 4;
            if (pier) out.span(-16, H - 1, edge ? FRAME : WALL);
            boolean marker = u % 81 == 1 && v % 27 == 1 && (Seeds.mix64(seed + x + 31L * z) & 1) == 0;
            for (int h = 0; h < N; h += 3) {
                if ((holes & CUT[h]) != 0) continue;
                byte body = edge ? FRAME : (u % 9 == 1 || v % 9 == 7) ? TRIM : WALL;
                if (h % 81 == 0 || h % 81 == 78) body = DARK;
                out.span(H + h, H + h + 2, body);
                if (marker && h % 27 == 0) out.put(H + h, LAMP);
            }
        }
        // Footbridges enter the main aperture from the observation pier on each face.
        if (Math.abs(z) <= 7) out.gantry(x, z, 6, 320, 18, false);
        if (Math.abs(x) <= 7) out.gantry(z, x, 6, 400, 18, false);
        int a = Math.abs(x);
        if (a >= 448 && a <= 480 && Math.abs(z) <= 16) {
            out.truss(a - 464, z, 14, -16, 320);
            out.span(318, 320, ROOF);
            if (Math.abs(z) == 16) out.put(321, FRAME);
        }
        if (Math.abs(z) >= 448 && Math.abs(z) <= 480 && a <= 16) {
            out.truss(x, Math.abs(z) - 464, 14, -16, 400);
            out.span(398, 400, ROOF);
            if (a == 16) out.put(401, FRAME);
        }
    }
}
