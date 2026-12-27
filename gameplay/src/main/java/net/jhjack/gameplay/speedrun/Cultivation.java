package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;

import java.util.List;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

/** A single observed growing opportunity, never a credit for a future random harvest. */
record Cultivation(Action action, String source, String product, String held, @Nullable BlockPos pos,
                   String seed, boolean hoe, boolean place) {
    private record Crop(String block, String seed) {}
    private static final Crop POTATO = new Crop("potatoes", "potato");
    private static final Crop CARROT = new Crop("carrots", "carrot");
    private static final Crop WHEAT = new Crop("wheat", "wheat_seeds");
    private static final Crop BEET = new Crop("beetroots", "beetroot_seeds");
    static boolean isCrop(String block) {
        return block.equals(POTATO.block) || block.equals(CARROT.block) || block.equals(WHEAT.block) || block.equals(BEET.block);
    }
    private static final List<String> SOILS = List.of("dirt", "grass_block", "dirt_path", "coarse_dirt", "rooted_dirt");

    private static @Nullable Crop crop(String key) {
        return switch (key) {
            case "potato" -> POTATO;
            case "carrot" -> CARROT;
            case "wheat", "wheat_seeds" -> WHEAT;
            case "beetroot", "beetroot_seeds" -> BEET;
            default -> null;
        };
    }

    static @Nullable Cultivation farm(View view, String key) {
        Crop crop = crop(key);
        if (crop == null) return null;
        var blocks = view.blocks();
        if (blocks.containsKey(FarmSites.harvest(crop.block))) return null;
        var growing = blocks.get(FarmSites.grow(crop.block));
        if (growing != null) return fertilize(crop.block, key, growing);
        if (!view.has(crop.seed)) return null;
        var soil = blocks.get(FarmSites.PLANT);
        if (soil != null)
            return new Cultivation(Action.USE, "farmland", crop.seed, crop.seed, soil, crop.seed, false, false);
        if (!view.has("$hoe")) return null;
        String ground = "";
        for (String type : SOILS) {
            var pos = blocks.get(FarmSites.till(type));
            if (pos != null && (soil == null || view.distance(pos) < view.distance(soil))) {
                soil = pos;
                ground = type;
            }
        }
        if (soil != null) {
            String result = ground.equals("coarse_dirt") || ground.equals("rooted_dirt") ? "dirt" : "farmland";
            return new Cultivation(Action.USE, ground, result, "$hoe", soil, crop.seed, true, false);
        }
        if (!view.has("dirt")) return null;
        String support = FarmSites.support(blocks);
        return support.isEmpty() ? null : new Cultivation(Action.USE, support, "dirt", "dirt",
                blocks.get(FarmSites.PLACE), crop.seed, true, true);
    }

    private static Cultivation fertilize(String source, String product, @Nullable BlockPos pos) {
        return new Cultivation(Action.GROW, source, product, "bone_meal", pos, "", false, false);
    }

    static @Nullable Cultivation fromRule(View view, Rule rule) {
        String base = rule.inputs().getFirst().options().getFirst();
        var blocks = view.blocks();
        BlockPos pos = blocks.get(FarmSites.grow(base));
        if (pos == null && !blocks.containsKey(FarmSites.blocked(base))) pos = blocks.get(base);
        if (pos == null && !view.has(base)) return null;
        return fertilize(base, rule.result(), pos);
    }

    // Preserve a plant which can be multiplied, but never mask a ready
    // item drop, a mature crop, a stored supply or a one-flower finish.
    boolean keepPlant(Point p, int missing) {
        return missing > 1 && action == Action.GROW && p.action() == Action.COLLECT && source.equals(p.source());
    }

    void mark(UsefulMaterials materials) {
        if (!seed.isEmpty()) materials.keep(seed);
        if (hoe) materials.keep("$hoe");
        if (place) materials.keep("dirt");
        if (pos == null) materials.keep(source);
    }
}
