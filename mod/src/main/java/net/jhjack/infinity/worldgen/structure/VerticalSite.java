package net.jhjack.infinity.worldgen.structure;

import java.util.function.IntPredicate;
import net.jhjack.infinity.worldgen.random.Seeds;

/** Coordinates refer to the first block above the foundation. All upper limits are inclusive. */
final class VerticalSite {
    private VerticalSite() {}

    static int choose(LandmarkMode mode, long hash, int min, int max, int below, int above,
                      int lavaLine, IntPredicate solid, IntPredicate fluid) {
        int bottom = Math.max(min + 3, lavaLine) + below;
        int top = max - above - 2;
        if (bottom > top) return UndergroundSites.ABSENT;
        if (mode == LandmarkMode.UNDERGROUND) {
            // UndergroundSites reserves 19 blocks below the floor for a temple trap.
            return UndergroundSites.floor(hash, Math.max(min, bottom - 19), max,
                    Math.max(9, above + 5), solid, fluid);
        }
        if (mode == LandmarkMode.SURFACE) {
            // Nether roofs are solid all the way to the world ceiling. Prefer the highest
            // open shelf with enough headroom; reject intersections with solid ceilings.
            if (!solid.test(max)) {
                // On open maps stop at the first obstruction. A lake must never send a
                // surface camp to a dry cave below the lake bed.
                for (int y = max; y >= bottom - 1; y--) {
                    if (fluid.test(y)) return UndergroundSites.ABSENT;
                    if (solid.test(y)) return y + 1 <= top ? y + 1 : UndergroundSites.ABSENT;
                }
                return UndergroundSites.ABSENT;
            }
            int open = 0;
            for (int y = max; y >= bottom; y--) {
                open = solid.test(y) || fluid.test(y) ? 0 : open + 1;
                if (y <= top && open >= above + 1 && solid.test(y - 1)) return y;
            }
            return UndergroundSites.ABSENT;
        }
        // A floating start has no substrate, sea level or biome-tag requirement. Prefer
        // a clear band and keep the full shape in bounds even on a completely empty map.
        int target = bottom + Math.floorMod(Seeds.mix64(hash), top - bottom + 1);
        int free = 0, best = UndergroundSites.ABSENT;
        for (int y = max; y >= bottom - below - 6 && y >= min; y--) {
            free = solid.test(y) || fluid.test(y) ? 0 : free + 1;
            int floor = y + below + 6;
            if (floor > top || floor < bottom || free < above + below + 9) continue;
            if (best == UndergroundSites.ABSENT || Math.abs(floor - target) < Math.abs(best - target)) best = floor;
        }
        return best == UndergroundSites.ABSENT ? target : best;
    }
}
