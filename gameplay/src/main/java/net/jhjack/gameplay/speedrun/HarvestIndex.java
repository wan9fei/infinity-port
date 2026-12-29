package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.jhjack.gameplay.GameplayMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Read the server's resolved 26.3 block loot tables. Unknown predicates are conservative.
 * No trial mining, loot RNG, loaded block entities or level access on the worker thread.
 */
public final class HarvestIndex {
    public record Amount(Map<String, String> properties, int minimum) {}

    public record Drop(String item, String tool, Map<String, String> properties, List<Amount> amounts) {
        public boolean applies(BlockState state) { return matches(state, properties); }

        public int minimum(BlockState state) {
            int n = 1;
            for (Amount amount : amounts)
                if (matches(state, amount.properties)) n = amount.minimum;
            return n;
        }

        private static boolean matches(BlockState state, Map<String, String> properties) {
            if (properties.isEmpty()) return true;
            for (var e : properties.entrySet()) {
                var prop = state.getBlock().getStateDefinition().getProperty(e.getKey());
                if (prop == null || !state.getValue(prop).toString().equalsIgnoreCase(e.getValue())) return false;
            }
            return true;
        }
    }

    // Use only deterministic counts or the bottom of a uniform range. Fortune, explosion
    // decay and probability modifiers never increase the estimate.
    private static List<Amount> amounts(JsonObject entry) {
        var modifiers = entry.get("modifier");
        if (modifiers == null) return List.of();
        var amounts = new ArrayList<Amount>();
        Iterable<JsonElement> entries = modifiers.isJsonArray() ? modifiers.getAsJsonArray() : List.of(modifiers);
        for (var element : entries) {
            if (!element.isJsonObject()) continue;
            var m = element.getAsJsonObject();
            if (!"minecraft:set_count".equals(field(m, "type")) || m.has("add") && m.get("add").getAsBoolean()) continue;
            JsonElement value = m.get("count");
            if (value != null && value.isJsonObject() && "minecraft:uniform".equals(field(value.getAsJsonObject(), "type")))
                value = value.getAsJsonObject().get("min");
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) continue;
            int n = value.getAsInt();
            if (n < 1 || n > 64) continue;
            var condition = m.get("condition");
            Map<String, String> props = Map.of();
            if (condition != null) {
                if (!condition.isJsonObject() || !"minecraft:match_block".equals(field(condition.getAsJsonObject(), "type"))) continue;
                var filter = condition.getAsJsonObject().get("state");
                if (filter == null || !filter.isJsonObject() || filter.getAsJsonObject().size() != 1) continue;
                var prop = filter.getAsJsonObject().entrySet().iterator().next();
                if (!prop.getValue().isJsonPrimitive()) continue;
                props = Map.of(prop.getKey(), prop.getValue().getAsString());
            }
            amounts.add(new Amount(props, n));
        }
        return List.copyOf(amounts);
    }
    private final Map<Block, List<Drop>> byBlock = new IdentityHashMap<>();
    private final Map<String, String> prepare = new HashMap<>();
    private final Map<String, String> oreTools = new HashMap<>();

    public static CompletableFuture<Map<String, List<Drop>>> read(ResourceManager resources) {
        return CompletableFuture.supplyAsync(() -> {
            Map<String, List<Drop>> all = new HashMap<>();
            int malformed = 0;
            var files = resources.listResources("loot_table/blocks", key -> key.getPath().endsWith(".json"));
            for (var entry : files.entrySet()) {
                var key = entry.getKey();
                String path = key.getPath();
                String name = key.getNamespace() + ":" + path.substring("loot_table/".length(), path.length() - 5);
                try (Reader reader = entry.getValue().openAsReader()) {
                    all.put(name, parse(JsonParser.parseReader(reader).getAsJsonObject()));
                } catch (Exception error) {
                    if (++malformed <= 2) GameplayMod.LOGGER.warn("[speedrun] 读取掉落表失败 {}", key, error);
                }
            }
            return all;
        });
    }

    static List<Drop> parse(JsonObject root) {
        List<Drop> drops = new ArrayList<>();
        visit(root, "", Map.of(), drops, 0);
        return List.copyOf(drops);
    }

    private static void visit(JsonObject obj, String gate, Map<String, String> props, List<Drop> out, int depth) {
        if (depth > 12) return;
        JsonElement condition = obj.get("condition");
        if (condition != null) {
            var key = condition.isJsonPrimitive() ? condition.getAsString()
                    : condition.isJsonObject() ? field(condition.getAsJsonObject(), "type") : "";
            switch (key) {
                case "minecraft:tool/can_silk_touch" -> gate = SILK;
                case "minecraft:tool/can_shear" -> gate = "shears";
                case "minecraft:survives_explosion" -> {}
                case "minecraft:any_of" -> {
                    String s = condition.toString();
                    if (s.contains("tool/can_shear") && s.contains("tool/can_silk_touch")) gate = "$shear_or_silk";
                    else return;
                }
                case "minecraft:match_block" -> {
                    var filter = condition.getAsJsonObject();
                    if (!filter.has("state")) return;
                    Map<String,String> next = new HashMap<>(props);
                    for (var e : filter.getAsJsonObject("state").entrySet()) {
                        if (!e.getValue().isJsonPrimitive()) return;
                        next.put(e.getKey(), e.getValue().getAsString());
                    }
                    props = Map.copyOf(next);
                }
                default -> { return; } // chance-only and custom tests aren't guaranteed drops
            }
        }
        if (field(obj, "type").equals("minecraft:item")) {
            String id = field(obj, "name");
            if (!id.isEmpty()) {
                var drop = new Drop(id.startsWith("minecraft:") ? id.substring(10) : id, gate, props, amounts(obj));
                if (!out.contains(drop)) out.add(drop);
            }
        }
        for (String list : List.of("pools", "entries", "children")) {
            if (!obj.has(list)) continue;
            boolean silkAlternative = false;
            for (var member : obj.getAsJsonArray(list)) {
                if (!member.isJsonObject()) continue;
                var child = member.getAsJsonObject();
                visit(child, silkAlternative && gate.isEmpty() ? "$plain" : gate, props, out, depth + 1);
                if (field(obj, "type").equals("minecraft:alternatives")
                        && field(child, "condition").equals("minecraft:tool/can_silk_touch")) silkAlternative = true;
            }
        }
    }

    private static String field(JsonObject obj, String name) {
        var node = obj.get(name);
        return node != null && node.isJsonPrimitive() ? node.getAsString() : "";
    }

    public HarvestIndex(Map<String, List<Drop>> tables) {
        for (Block block : BuiltInRegistries.BLOCK) {
            var key = block.getLootTable();
            if (key.isEmpty()) continue;
            var drops = tables.get(key.get().identifier().toString());
            if (drops == null || drops.isEmpty()) continue;
            var state = block.defaultBlockState();
            int tier = state.is(BlockTags.NEEDS_DIAMOND_TOOL) ? 3 : state.is(BlockTags.NEEDS_IRON_TOOL) ? 2
                    : state.is(BlockTags.NEEDS_STONE_TOOL) ? 1 : 0;
            boolean pick = state.requiresCorrectToolForDrops();
            List<Drop> entries = new ArrayList<>();
            for (var drop : drops) {
                // Gravel can drop itself both with Silk Touch and by hand.
                // Keep one source so the optional enchantment never requests
                // another batch of the very material we are gathering.
                if (!pick && drop.tool.equals(SILK) && drops.stream().anyMatch(other ->
                        (other.tool.isEmpty() || other.tool.equals("$plain"))
                                && other.item.equals(drop.item) && other.properties.equals(drop.properties)
                                && other.amounts.equals(drop.amounts))) continue;
                String need = switch (drop.tool) {
                    case "$plain" -> pick ? "$plain" + tier : "";
                    case SILK -> pick ? "$silk" + tier : SILK;
                    case "" -> pick ? "$pick" + tier : "";
                    default -> drop.tool;
                };
                entries.add(new Drop(drop.item, need, drop.properties, drop.amounts));
                // An unattainable mining target can still justify preparing its tool in
                // this dimension. A free alternative cancels that recommendation.
                if (RunItems.block(block).equals(drop.item)) {
                    if (!need.isEmpty()) prepare.put(drop.item, need);
                } else if (need.startsWith("$plain") && RunItems.block(block).endsWith("_ore")) {
                    // E.g. diamond_ore is mined with Silk Touch, diamond needs a plain
                    // iron pick. Highlight that pick even while the ore is out of view.
                    oreTools.put(drop.item, need);
                }
            }
            byBlock.put(block, List.copyOf(entries));
        }
        GameplayMod.LOGGER.info("[speedrun] 已索引 {} 种方块的掉落条件", byBlock.size());
    }

    public void install(Routes routes) {
        prepare.forEach(routes::requires);
        oreTools.forEach(routes::harvestedWith);
    }
    public List<Drop> drops(Block block) { return byBlock.getOrDefault(block, List.of()); }
}
