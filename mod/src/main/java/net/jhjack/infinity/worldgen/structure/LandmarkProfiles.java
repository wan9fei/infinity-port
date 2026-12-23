package net.jhjack.infinity.worldgen.structure;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomStructureSelection;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.jhjack.infinity.worldgen.random.PlanTuning;

/** Immutable biome rules for the 26.3 built-in structures. All type names are bare vanilla paths. */
public final class LandmarkProfiles {
    private LandmarkProfiles() {}

    private static final String GENERATED = RandomBiomeRegistry.NAMESPACE + ":";
    private static final LandmarkMode[] MODES = LandmarkMode.values();
    private static final long MODE_SALT = 0x39d566c9f89ac40dL;
    private static final long DENSITY_SALT = 0xe9dc4b8bc2153173L;
    private static final long CANDIDATE_SALT = 0xf520c944b65a41deL;

    private record Grid(int salt, int spacing, int separation, int minChance, int maxChance) {}

    private static final Map<String, Grid> GRIDS = grids();
    public static final List<String> TYPES = GRIDS.keySet().stream().sorted().toList();

    /**
     * Use one placement per family, including across biome boundaries. Explicit salts avoid
     * moving any existing candidate when a new variant is added. Distances are in chunks.
     * The nearest neighbouring centres are at least (separation + 1) chunks apart. Leave
     * room for a village's 80-block expansion and for the 116-block city and trial pools.
     */
    private static Map<String, Grid> grids() {
        var result = new HashMap<String, Grid>();
        var camp = new Grid(0x416e01, 4, 2, 20, 100);
        var portal = new Grid(0x416e02, 9, 5, 25, 90);
        for (String type : RandomStructureSelection.ABANDONED_CAMP_VARIANTS) result.put(type, camp);
        for (String type : RandomStructureSelection.RUINED_PORTAL_VARIANTS) result.put(type, portal);
        family(result, new Grid(0x416e03, 18, 11, 24, 72), "village_plains", "village_desert",
                "village_savanna", "village_snowy", "village_taiga");
        family(result, new Grid(0x416e04, 18, 12, 24, 66), "mineshaft", "mineshaft_mesa");
        family(result, new Grid(0x416e05, 9, 5, 28, 90), "ocean_ruin_cold", "ocean_ruin_warm");
        family(result, new Grid(0x416e06, 9, 5, 28, 90), "shipwreck", "shipwreck_beached");
        result.put("ancient_city",     new Grid(0x416e07, 30, 17, 20, 56));
        result.put("bastion_remnant",  new Grid(0x416e08, 20, 12, 26, 68));
        result.put("buried_treasure",  new Grid(0x416e09, 6,  3, 20, 86));
        result.put("desert_pyramid",   new Grid(0x416e0a, 9,  5, 28, 90));
        result.put("end_city",         new Grid(0x416e0b, 22, 14, 22, 65));
        result.put("fortress",         new Grid(0x416e0c, 24, 15, 22, 65));
        result.put("igloo",            new Grid(0x416e0d, 8,  4, 25, 94));
        result.put("jungle_pyramid",   new Grid(0x416e0e, 9,  5, 28, 90));
        result.put("mansion",          new Grid(0x416e0f, 26, 14, 20, 60));
        result.put("monument",         new Grid(0x416e10, 24, 12, 20, 60));
        result.put("nether_fossil",    new Grid(0x416e11, 6,  3, 25, 92));
        result.put("pillager_outpost", new Grid(0x416e12, 14, 11, 24, 78));
        result.put("stronghold",       new Grid(0x416e13, 26, 16, 22, 64));
        result.put("swamp_hut",        new Grid(0x416e14, 8,  4, 25, 94));
        result.put("trail_ruins",      new Grid(0x416e15, 10, 7, 25, 82));
        result.put("trial_chambers",   new Grid(0x416e16, 26, 17, 20, 60));
        return Map.copyOf(result);
    }

    private static void family(Map<String, Grid> result, Grid grid, String... types) {
        for (String type : types) result.put(type, grid);
    }

    private static Grid grid(String type) {
        Grid grid = GRIDS.get(type);
        if (grid == null) throw new IllegalArgumentException("Unknown landmark: " + type);
        return grid;
    }

    public static int spacing(String type) { return grid(type).spacing(); }
    public static int separation(String type) { return grid(type).separation(); }
    public static int salt(String type) { return grid(type).salt(); }

    /**
     * Compute once per actual biome in a generator. Preserve the original 20w14 content
     * seed for generated biomes. Vanilla and modern biome keys need a dimension-specific
     * draw. Mode and density depend on the concrete type, never on traversal or slot order.
     */
    public static List<Rule> rules(long dimensionSeed, String biomeKey) {
        long biomeSeed = Seeds.mix64(dimensionSeed ^ keySeed(biomeKey));
        int drawSeed = drawSeed(biomeKey, biomeSeed);
        var rules = new ArrayList<Rule>();
        for (String type : RandomStructureSelection.allStructures(drawSeed)) {
            if (RandomStructureSelection.SHIP_MODERN_ID.equals(type)) continue;
            var grid = grid(type);
            long seed = biomeSeed ^ keySeed(type);
            LandmarkMode mode = MODES[Math.floorMod(Seeds.mix64(seed ^ MODE_SALT), MODES.length)];
            int chance = grid.minChance() + Math.floorMod(Seeds.mix64(seed ^ DENSITY_SALT),
                    grid.maxChance() - grid.minChance() + 1);
            rules.add(new Rule(type, mode, chance));
        }
        return List.copyOf(rules);
    }

    private static int drawSeed(String key, long biomeSeed) {
        if (key.startsWith(GENERATED)) {
            try {
                return Integer.parseInt(key, GENERATED.length(), key.length(), 10);
            } catch (NumberFormatException ignored) {
                // A foreign, non-numeric key in this namespace has no 20w14 id.
            }
        }
        return 1 + Math.floorMod(biomeSeed, Integer.MAX_VALUE);
    }

    private static long keySeed(String key) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < key.length(); i++) hash = (hash ^ key.charAt(i)) * 0x100000001b3L;
        return Seeds.mix64(hash);
    }

    private static final List<String> HOUSE_STYLES = List.of("village_plains", "village_desert",
            "village_savanna", "village_snowy", "village_taiga");

    /** Dense starts must not share a placement with the sparse version in a neighbouring biome.
     * Hold one extra grid per *active* variant. House plots contain one template, not a full
     * vanilla village. Camps, portals and pyramids get a 32-block cell each. */
    public static boolean denseVariant(String type, LandmarkMode mode) {
        if (type.equals("desert_pyramid")) return mode == LandmarkMode.FLOATING;
        return mode == LandmarkMode.SURFACE && (type.startsWith("abandoned_camp_")
                || type.startsWith("ruined_portal") || type.startsWith("village_"));
    }

    public static int denseSpacing(String type) {
        return type.startsWith("village_") ? 1 : 2;
    }

    /** One in eight nonempty vanilla draws (roughly one in ten biome profiles). Reuse
     * the biome's slot budget, respect a zero portal weight and keep only one look of
     * the featured family. A biome without any vanilla slots must stay empty. */
    public static List<Rule> regionalRules(long dimensionSeed, String biomeKey) {
        List<Rule> base = rules(dimensionSeed, biomeKey);
        if (base.isEmpty()) return base;
        long hash = Seeds.mix64(dimensionSeed ^ keySeed(biomeKey) ^ 0xe84c559b53a31317L);
        if ((hash & 7) != 0) return base;
        int variant = (int) (hash >>> 32);
        String target = switch ((int) (hash >>> 3) & 3) {
            case 0 -> pick(RandomStructureSelection.ABANDONED_CAMP_VARIANTS, variant);
            case 1 -> pick(RandomStructureSelection.RUINED_PORTAL_VARIANTS, variant);
            case 2 -> pick(HOUSE_STYLES, variant);
            default -> "desert_pyramid";
        };
        if (target.startsWith("ruined_portal")
                && PlanTuning.structureWeights().getOrDefault("ruinedPortal", 1) <= 0) return base;

        var result = new ArrayList<>(base);
        int familySalt = salt(target);
        boolean found = result.removeIf(r -> salt(r.type()) == familySalt);
        if (!found) result.remove(Math.floorMod(Seeds.mix64(hash), result.size()));
        var mode = target.equals("desert_pyramid") ? LandmarkMode.FLOATING : LandmarkMode.SURFACE;
        result.add(new Rule(target, mode, target.startsWith("village_") ? 85 : 100, true));
        return List.copyOf(result);
    }

    private static String pick(List<String> names, int variant) {
        return names.get(Math.floorMod(variant, names.size()));
    }

    public record Rule(String type, LandmarkMode mode, int chance, boolean dense) {
        public Rule(String type, LandmarkMode mode, int chance) { this(type, mode, chance, false); }

        public int spacing() { return dense ? denseSpacing(type) : LandmarkProfiles.spacing(type); }

        public Rule {
            grid(type);
            Objects.requireNonNull(mode);
            if (dense && !denseVariant(type, mode)) throw new IllegalArgumentException("Unsupported dense start: " + type);
            if (chance < 0 || chance > 100) throw new IllegalArgumentException("chance: " + chance);
        }

        /** Additional retention rate for a candidate already selected by its spread grid. */
        public boolean accepts(long dimensionSeed, int chunkX, int chunkZ) {
            if (chance == 0 || chance == 100) return chance == 100;
            long coord = ((long) chunkX << 32) | (chunkZ & 0xffffffffL);
            long roll = Seeds.mix64(coord ^ dimensionSeed ^ CANDIDATE_SALT ^ (type.hashCode() * 0x9e3779b97f4a7c15L));
            return Math.floorMod(roll, 100) < chance;
        }
    }
}
