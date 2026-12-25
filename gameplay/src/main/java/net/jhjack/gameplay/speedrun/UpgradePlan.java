package net.jhjack.gameplay.speedrun;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.RunPlanner.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Optional automatic equipment goals. Never displace an explicitly selected tile. */
final class UpgradePlan {
    private UpgradePlan() {}
    private static final List<String> IDLE = List.of("pickaxe", "chestplate", "leggings",
            "helmet", "boots", "axe", "sword", "shovel", "hoe");
    private static final String[] TIERS = {"wooden", "stone", "copper", "iron", "diamond", "netherite"};
    private static final String[][] SOURCES = {
            {"$log", "$planks"}, {"cobblestone", "cobbled_deepslate", "blackstone"},
            {"copper_ingot", "raw_copper", "copper_block", "raw_copper_block"},
            {"iron_ingot", "raw_iron", "iron_block", "raw_iron_block"},
            {"diamond", "diamond_block"}, {"netherite_ingot", "netherite_block"}
    };
    record Result(Hint step, Map<String, Integer> materials) {}

    static @Nullable Result choose(View scene, Routes book, @Nullable Hint leading) {
        BlockState state = null;
        List<String> slots = IDLE;
        if (leading != null && (leading.action() == Action.COLLECT || leading.action() == Action.MINE)) {
            var id = Identifier.tryParse(leading.subject());
            if (id == null) return null;
            var block = BuiltInRegistries.BLOCK.getOptional(id);
            if (block.isEmpty()) return null;
            state = block.get().defaultBlockState();
            String tool = state.is(BlockTags.MINEABLE_WITH_PICKAXE) ? "pickaxe"
                    : state.is(BlockTags.MINEABLE_WITH_AXE) ? "axe"
                    : state.is(BlockTags.MINEABLE_WITH_SHOVEL) ? "shovel"
                    : state.is(BlockTags.MINEABLE_WITH_HOE) ? "hoe" : "";
            if (tool.isEmpty()) return null;
            slots = List.of(tool);
        } else if (leading != null && !idle(leading)) return null;
        for (String target : candidates(scene, slots, state)) {
            RunPlanner extra = new RunPlanner(book, scene);
            var plan = extra.plan(new Goal(0, "装备升级", target, List.of(new Target(target, 1)), 1));
            for (Hint hint : plan.choices()) {
                if (idle(hint)) continue;
                // Keep the original quantity when both goals point at the same block.
                if (leading != null && hint.action() == leading.action() && hint.subject().equals(leading.subject()))
                    return null;
                return new Result(hint, extra.useful());
            }
        }
        return null;
    }

    private static boolean idle(Hint h) {
        return switch (h.action()) {
            case FIND, EXPLORE, PREPARE, SMELTING -> true;
            case PROGRESS -> h.pos() == null;
            default -> false;
        };
    }

    static List<String> candidates(View scene, List<String> slots, @Nullable BlockState block) {
        var result = new ArrayList<String>(3);
        for (String slot : slots) {
            boolean armor = switch (slot) { case "helmet", "chestplate", "leggings", "boots" -> true; default -> false; };
            int owned = -1;
            for (int tier = TIERS.length - 1; tier >= 0; --tier) {
                if (scene.has(TIERS[tier] + "_" + slot)) { owned = tier; break; }
            }
            float speed = block == null ? 0 : speedOfHeld(scene, slot, block);
            for (int tier = TIERS.length - 1; tier > owned && tier >= (armor ? 2 : 0); --tier) {
                String next = TIERS[tier] + "_" + slot;
                boolean finished = accessible(scene, next);
                if (!finished && tier == 5 && (!scene.has("diamond_" + slot)
                        || !accessible(scene, "netherite_upgrade_smithing_template"))) continue;
                if (!finished && !hasMaterial(scene, tier, slot)) continue;
                if (block != null && speed(next, block) <= speed) continue;
                result.add(next);
                if (result.size() == 3) return result;
            }
        }
        return result;
    }

    private static boolean hasMaterial(View scene, int tier, String slot) {
        int required = tier == 5 ? 1 : switch (slot) {
            case "chestplate" -> 8;
            case "leggings" -> 7;
            case "helmet" -> 5;
            case "boots" -> 4;
            case "axe", "pickaxe" -> 3;
            case "shovel" -> 1;
            default -> 2;
        };
        for (String key : SOURCES[tier]) {
            // Nearby blocks represent the closest source, not the size of a vein.
            for (Point point : scene.sources(key)) if (scene.has(point.tool())) return true;
            int yield = key.equals("$log") ? 4 : key.endsWith("_block") ? 9 : 1;
            required -= yield * scene.count(key);
            if (required <= 0) return true;
        }
        return false;
    }

    private static boolean accessible(View scene, String key) {
        if (scene.has(key)) return true;
        for (Point source : scene.sources(key)) if (scene.has(source.tool())) return true;
        return false;
    }

    private static float speedOfHeld(View scene, String slot, BlockState state) {
        float speed = 1.0F;
        for (var key : scene.bag().keySet()) if (key.endsWith("_" + slot))
            speed = Math.max(speed, speed(key, state));
        return speed;
    }

    private static float speed(String key, BlockState state) {
        var id = Identifier.tryParse(key);
        return id == null ? 0 : BuiltInRegistries.ITEM.getOptional(id)
                .map(item -> item.getDefaultInstance().getDestroySpeed(state)).orElse(0F);
    }
}
