package net.jhjack.infinity.worldgen.random;

/** Reuse existing canopy slots rather than adding draws or shifting unrelated features. */
final class FeatureBalance {
    private FeatureBalance() {}

    // TreesGroup's last two indices are patches. They never enter the tree budget.
    static boolean canopy(int index) {
        return (index >= 18 && index <= 24) || index == 34 || index == 35 || index == 59;
    }

    /** With the shipped weights each of the four families gets 2.5/75, on average.
     * Glyphs and shapes already have one slot each. The last two shares go to
     * piles, patches, columns, small boulders and spikes for extra variety. */
    static int choose(int index, long salt, boolean shapes) {
        if (!canopy(index)) return index;
        long draw = Seeds.mix64(salt ^ 0x2b342549eb9517dbL);
        int ticket = Math.floorMod(draw, 20);
        int variant = (int) (draw >>> 32);
        if (ticket < 5) return 18 + Math.floorMod(variant, 7);
        if (ticket < 10) return switch (Math.floorMod(variant, 3)) {
            case 0 -> 34;
            case 1 -> 35;
            default -> 59;
        };
        if (ticket < 13) return 74;
        if (ticket < 16 && shapes) return PlanTuning.SHAPE_INDEX;
        return VARIETY[Math.floorMod(variant, VARIETY.length)];
    }

    private static final int[] VARIETY = {25, 26, 27, 29, 32, 36, 37, 43, 52, 61, 62};
}
