package net.jhjack.infinity.worldgen.random;

import static net.jhjack.infinity.worldgen.random.CityColumn.*;

/** Parallel inhabited walls. Each 128-block bay has a hangar, an atrium and a stairwell. */
final class Avenue {
    private Avenue() {}

    static void build(CityColumn out, long seed, int x, int z) {
        int a = x < 0 ? -x - 1 : x;
        int bay = Math.floorDiv(z, 128), q = z & 127, side = q - 64;
        long pitch = Seeds.mix64(seed + bay * 3911L);
        long panel = Seeds.mix64(pitch ^ (x < 0 ? 7937 : 1129));
        int front = 56 + 4 * (int) (panel & 3);
        int face = a - front;
        int roof = (bay == 0 || bay == -1) ? 744 : 624 + 8 * (int) ((panel >>> 9) & 15);

        // Long ground promenade and short transverse approaches. People can leave the road
        // via stair-stepped embankments. The rest of the valley retains its original terrain.
        if (a < 6 || Math.abs(side) < 5 && a < 600) {
            out.span(-2, -1, FRAME);
            out.put(0, a == 5 && Math.abs(side) >= 5 ? TRIM : ROOF);
            if ((z & 15) < 2 || a == 5 || Math.abs(side) == 4) out.span(-16, -3, FRAME);
            if (a == 5 && (z & 31) == 6) out.put(0, LAMP);
        } else if (a < 15) {
            out.span(-14, 5 - a, FRAME);
        }

        int low = bridgeLevel(bay);
        int middle = 304 + 48 * (bay & 3);
        boolean upper = (pitch & 1) == 0;
        if (face >= -6 && face <= 109) {
            wall(out, face, q, roof, panel, low, middle, upper);
        } else if (a < front - 6) {
            // A single staggered service pier every other bay preserves the view of the
            // window grid from the street. The foundry carries the denser scaffolding.
            int postX = a - (front - 17);
            if (Math.abs(postX) <= 9 && (bay & 1) == (x < 0 ? 0 : 1)) {
                int dz = q - 20;
                if (Math.abs(dz) <= 9) out.truss(postX, dz, 8, -16, 432 + 32 * (bay & 3));
            }
        } else {
            wings(out, seed, x, a, q, panel);
        }

        // Portal openings are aligned on both walls independent of facade setbacks.
        if (Math.abs(side) <= 11 && face < 9) {
            out.gantry(x, side, 9, low, 18, (bay & 1) == 0);
            out.gantry(x, side, 6, middle, 24, false);
            if (upper) out.gantry(x, side, 8, 568, 20, true);
        }
        // The rear gallery crosses the gap between the stepped facade and the first tower.
        if (Math.abs(side) <= 6 && face >= 96 && a < 560) {
            out.gantry(x, side, 5, 128, 16, false);
        }
        // A cantilevered overlook above the central crossing, on both sides of the canyon.
        if (bay == 0 && a >= 32 && face <= 2 && Math.abs(side) <= 12) {
            int across = Math.abs(side);
            // A glazed prow and a canopy over the sight line keep snowfall off the railing.
            boolean glazed = a <= 35 && across < 10;
            out.span(742, 744, glazed ? CLEAR : ROOF);
            if (a == 32 || across == 12 && face < 0) {
                out.put(745, glazed ? CLEAR : (a & 7) == 0 && across == 12 ? LAMP : GLASS);
            }
            if (a <= 44) {
                if (across == 11 && (a == 33 || a == 43)) out.span(745, 753, TRIM);
                out.put(753, across == 11 || a == 32 || a == 44 ? FRAME : CLEAR);
                if (across == 9 && (a & 7) == 3) out.put(752, LAMP);
            }
            if (Math.abs(side) >= 10 && face < 0) out.span(741 - (a - 32) / 2, 741, FRAME);
        }
    }

    private static int bridgeLevel(int bay) {
        return switch (Math.floorMod(bay, 4)) {
            case 0 -> 80;
            case 1 -> 40;
            case 2 -> 176;
            default -> 136;
        };
    }

    private static void wall(CityColumn out, int u, int q, int top, long seed,
                             int low, int middle, boolean upper) {
        int depth = Math.min(u, 103 - u);
        int end = Math.min(q, 127 - q);
        int d = Math.min(depth, end);
        int cut = Math.abs(q - 64);
        int arch = cut <= 17 ? 29 + (int) Math.sqrt(18 * 18 - cut * cut) : -1;
        if (depth >= 0) {
            if (depth < 8 || end < 5 || u % 24 < 2 && (q & 15) < 2) out.span(-16, -2, FRAME);
            out.span(-1, 0, (q & 15) == 0 ? TRIM : WALL);
            // A gridded skylight lights the central shaft without exposing the gallery to snow.
            boolean skylight = d > 22 && (u & 15) > 1 && (q & 15) > 1;
            if (skylight) out.put(top, GLASS);
            else out.span(top - 1, top, d > 21 ? FRAME : ROOF);
        }

        // Continuous return flights on the inner side connect every 8-block storey.
        if (u >= 8 && u < 16 && q >= 36 && q < 52) {
            stairs(out, u - 8, q - 36, top);
            return;
        }
        // A 66 x 90 void inside each bay. Walkways wrap the atrium; crossing floors
        // are staggered in height and short transverse beams make its scale readable.
        if (d >= 4) {
            boolean court = depth > 18 && end > 18;
            if ((depth == 18 && (q & 15) <= 1 && cut > 6)
                    || (u & 15) < 2 && end == 18 && Math.abs(u - 51) > 6) {
                out.span(0, top, FRAME);
                for (int h = 4; h < top - 2; h += 16) out.span(h, h + 1, LAMP);
                return;
            }
            boolean crossing = cut <= 5 || Math.abs(u - 51) <= 5;
            boolean edge = depth == 18 || end == 18;
            for (int h = 8; h < top; h += 8) {
                if (arch > h && (depth < 7 || cut < 11) && !(u <= 18 && h == low)) continue;
                if (!court || (h & 63) == 0 && crossing) {
                    out.put(h, (h & 63) == 0 ? TRIM : FRAME);
                    if (edge && (!crossing || (h & 63) != 0)) {
                        out.put(h + 1, ((depth == 18 ? q : u) & 15) == 8 ? LAMP : TRIM);
                    }
                    if (court && (cut == 5 || Math.abs(u - 51) == 5)
                            && cut >= 5 && Math.abs(u - 51) >= 5) {
                        out.put(h + 1, ((u + q) & 15) == 6 ? LAMP : TRIM);
                    }
                    if (depth == 12 && (q & 15) == 8 || end == 12 && (u & 15) == 8) out.put(h, LAMP);
                }
            }
            return;
        }

        int along = depth <= end ? q : u;
        int mullion = along & 15;
        int rib = Math.min(mullion, 15 - mullion);
        int repeat = ((seed & 16) == 0 ? 4 : 5);
        int window = Math.floorMod(along, repeat);
        boolean opening = window == 1 || window == 2;
        boolean corner = end < 4 && depth < 6;
        int band = 48 + (int) ((seed >>> 5) & 1) * 16;

        // Projecting columns and balcony rims cast real shadows even with vanilla rendering.
        if (d < 0) {
            if (u < 0 && (corner || cut > 14 && rib < 2 && d >= -3)) {
                out.span(-16, top + (corner ? 14 : 4), rib == 0 ? FRAME : WALL);
                if (d == -3 && !corner) {
                    for (int h = 13; h < top; h += band) out.span(h, h + 2, ACCENT);
                }
            }
            for (int h = band; h < top; h += band) {
                out.span(h - 2, h, d == -6 ? TRIM : FRAME);
                boolean doorway = u < 0 ? h == low && cut < 9 || h == middle && cut < 6
                        || upper && h == 568 && cut < 8 : h == 128 && cut < 5;
                if (!doorway && d == -6 && (along & 7) == 0) out.put(h + 1, LAMP);
            }
            return;
        }
        if (corner) {
            out.span(0, top + 14, d == 0 ? FRAME : WALL);
            return;
        }

        for (int h = 1; h < top; h++) {
            if (h <= arch) continue;
            int floor = h & 7, belt = h % band;
            if (u < 4 && (cut < 9 && bridgeOpening(h, low)
                    || cut < 6 && bridgeOpening(h, middle)
                    || upper && cut < 8 && bridgeOpening(h, 568))) continue;
            if (u >= 100 && cut < 5 && bridgeOpening(h, 128)) continue;
            if (belt == 0 || h >= top - 4 || floor == 0 && d > 0) {
                out.put(h, belt == 0 ? TRIM : FRAME);
            } else if (d == 0) {
                if (h <= arch + 3 && arch > 0) out.put(h, TRIM);
                else if (belt >= band - 6) {
                    if (rib <= 1 || Math.abs(2 * (band - belt) - rib) <= 1) out.put(h, FRAME);
                } else if (!opening || floor < 2 || floor > 5) {
                    out.put(h, rib == 0 ? TRIM : WALL);
                }
            } else if (d == 1) {
                if (belt >= band - 6) out.put(h, DARK);
                else if (floor == 1 || floor == 6 || !opening && (along & 3) == 0) out.put(h, FRAME);
            } else if (d == 2 && opening && floor > 1 && floor < 6) {
                long light = Seeds.mix64(seed + (long) Math.floorDiv(along, repeat) * 8039 + (h >> 3) * 377L);
                if ((light & 63) == 1 && floor == 4) out.put(h, LAMP);
                else if ((light & 3) == 0) out.put(h, depth <= end ? WINDOW_Z : WINDOW_X);
            }
        }
    }

    private static boolean bridgeOpening(int h, int deck) {
        return h > deck && h <= deck + 6;
    }

    private static void stairs(CityColumn out, int x, int z, int roof) {
        // The first full step starts above the floor. At the top the last step is
        // flush with the next landing. Keep the other half of the roof walkable.
        if (z >= 4 && z < 12 && (x < 4) == (((roof - 8) & 8) == 0)) {
            out.span(roof - 1, roof, EMPTY);
        }
        for (int h = 0; h < roof; h += 8) {
            boolean ascending = (h & 8) == 0;
            if (z < 4 || z >= 12) {
                out.put(h, (x == 0 || x == 7) && (z == 1 || z == 14) ? LAMP : FRAME);
                if (z == 3 && !ascending || z == 12 && ascending) out.put(h + 1, TRIM);
            } else if ((x < 4) == ascending) {
                out.put(h + (ascending ? z - 3 : 12 - z), ascending ? STAIR : RETURN);
            }
        }
    }

    private static void wings(CityColumn out, long seed, int x, int a, int q, long panel) {
        if (a < 192) return;
        if (Math.abs(a - 336) <= 5) {
            out.span(-2, 0, ROOF);
            if (Math.abs(a - 336) == 5 || (q & 15) == 0) out.span(-16, -3, FRAME);
        }
        int side = (a - 192) / 144, u = (a - 192) % 144 - 72;
        long tower = Seeds.mix64(seed ^ panel ^ side * 39989L);
        int w = 34 + (int) ((tower >>> 10) & 15);
        int l = 40 + (int) ((tower >>> 21) & 15);
        int roof = 312 + 8 * (int) ((tower >>> 27) & 47);
        int dz = q - 64;
        int d = Math.min(w - Math.abs(u), l - Math.abs(dz));
        if (d >= 0) {
            if (d <= 2) out.span(-16, 0, FRAME);
            else out.put(0, WALL);
            int along = w - Math.abs(u) < l - Math.abs(dz) ? dz : u;
            for (int h = 1; h < roof; h++) {
                if (d < 2 && (Math.abs(along) < 7 && h < 18
                        || a < 560 && Math.abs(dz) < 5 && bridgeOpening(h, 128))) continue;
                if (d == 0 && ((h & 7) < 3 || Math.floorMod(along, 5) < 3)) out.put(h, WALL);
                else if (d == 1 && (along & 7) == 0) out.put(h, FRAME);
                else if ((h & 7) == 0 && (d < 9 || (h & 63) == 0)) out.put(h, FRAME);
            }
            out.put(roof, ROOF);
        } else if (d >= -4) {
            for (int h = 32; h <= roof; h += 64) out.put(h, TRIM);
        }
    }
}
