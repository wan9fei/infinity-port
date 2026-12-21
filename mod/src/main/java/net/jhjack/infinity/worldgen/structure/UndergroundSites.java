package net.jhjack.infinity.worldgen.structure;

import java.util.List;
import java.util.function.IntPredicate;
import net.jhjack.infinity.worldgen.random.Seeds;

/** Stable choice on one shared grid. Adjacent biomes never start several competing grids. */
public final class UndergroundSites {
    private UndergroundSites() {}

    public static final List<String> TYPES = List.of("village_plains", "village_desert", "village_savanna",
            "village_snowy", "village_taiga", "pillager_outpost", "desert_pyramid", "jungle_pyramid");
    public static final int SPACING = 14;
    public static final int SEPARATION = 11;
    public static final int SALT = 0x46A11E7;
    public static final int ABSENT = Integer.MIN_VALUE;

    static long siteSeed(long seed, int x, int z) {
        return Seeds.mix64(seed ^ (341873128712L * x + 132897987541L * z) ^ SALT);
    }

    static String choose(long hash) {
        int pick = Math.floorMod(hash, 100);
        // 35% villages, 22% outposts, 26% desert temples, 17% jungle temples.
        return TYPES.get(pick < 35 ? pick / 7 : pick < 57 ? 5 : pick < 83 ? 6 : 7);
    }

    /** Permit 24..88% of viable sites, keyed to the biome at the chamber, not the surface. */
    public static int chance(String biome) {
        return 24 + Math.floorMod(Seeds.mix64(biome.hashCode() * 0x9E3779B97F4A7C15L), 65);
    }

    static boolean accepted(long hash, String biome) {
        return Math.floorMod(Seeds.mix64(hash + 0x1B078DA7L), 100) < chance(biome);
    }

    static int clearance(String type) {
        return type.startsWith("village_") ? 34 : type.equals("pillager_outpost") ? 41 : 28;
    }

    /**
     * Pick the first free Y above a solid ledge. Prefer a natural air pocket. If buried, we
     * excavate just the footprint of the pieces. Require a sound roof and leave space for the
     * desert pyramid's trap. A thin sky island, an ocean and a void are not cave chambers.
     */
    static int floor(long hash, int minY, int maxY, int clearance, IntPredicate solid, IntPredicate fluid) {
        int low = minY + 19;
        int roof = maxY;
        int rock = 0;
        for (; roof >= low + clearance; roof--) {
            if (solid.test(roof)) {
                if (++rock == 5) break;
            } else rock = 0;
        }
        int high = roof - clearance;
        if (high < low) return ABSENT;
        int target = low + Math.floorMod(Seeds.mix64(hash), high - low + 1);
        int score = Integer.MIN_VALUE;
        int chosen = ABSENT;
        int free = 0;
        int water = Integer.MAX_VALUE;
        for (int y = high + clearance; y >= low; y--) {
            if (fluid.test(y)) water = y;
            free = solid.test(y) || water == y ? 0 : Math.min(9, free + 1);
            if (y > high || water <= y + clearance || !solid.test(y - 1)
                    || !solid.test(y - 2) || !solid.test(y - 3)) continue;
            int value = free * 7 - Math.abs(target - y);
            if (value > score) {
                score = value;
                chosen = y;
            }
        }
        return chosen;
    }
}
