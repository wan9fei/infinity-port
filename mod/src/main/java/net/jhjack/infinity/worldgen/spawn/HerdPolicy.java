package net.jhjack.infinity.worldgen.spawn;

import net.jhjack.infinity.worldgen.random.Seeds;

/** Tuned independently of hostile and aquatic caps. The weights are local to one biome. */
public final class HerdPolicy {
    public static final int TYPES = 5;
    public static final int WOLF = 4;
    public static final int RADIUS = 88;
    public static final int LIMIT = 16;
    public static final int INTERVAL = 80;

    private HerdPolicy() {}

    public static int localLimit(long seed, int biome, int otherAnimals) {
        int typical = 9 + (int) (Seeds.mix64(seed ^ biome ^ 0x57494c444c494645L) & 7L);
        // A bustling pasture needs fewer additions than a lifeless cave.
        return Math.max(6, typical - Math.max(0, otherAnimals - 8) / 2);
    }

    // A biome lacking livestock still supports a small, stable subset. Keep the original
    // table meaningful and vary the alternatives, including in single-biome dimensions.
    public static int habitat(long seed, int biome, int listed) {
        long h = Seeds.mix64(seed ^ (0x9e3779b97f4a7c15L * biome));
        int count = Math.max(0, 3 - Integer.bitCount(listed));
        for (int i = 0; i < count; i++) {
            int index = (int) Math.floorMod(h, (long) TYPES);
            while ((listed & 1 << index) != 0) index = (index + 1) % TYPES;
            listed |= 1 << index;
            h = Seeds.mix64(h + 1);
        }
        return listed;
    }

    public static int weight(int i, int habitat, int listed, int present) {
        if ((habitat & (1 << i)) == 0 || present >= (i == WOLF ? 2 : 6)) return 0;
        int base = (listed & (1 << i)) != 0 ? 6 : 3;
        if (i == WOLF) base /= 2;
        return present == 0 ? base * 4 : base;
    }

    public static int group(int species, int existing, int total, boolean large) {
        return Math.max(0, Math.min(LIMIT - total, species == WOLF
                ? Math.min(1, 2 - existing) : Math.min(large ? 4 : 3, 6 - existing)));
    }
}
