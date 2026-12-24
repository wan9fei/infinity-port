package net.jhjack.gameplay.speedrun;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A recipe is an AND of input slots. Each slot accepts several alternatives (OR).
 * Group identical slots before planning so mixed tags and recipe yields retain their counts.
 * Names without a namespace are vanilla. A leading $ denotes a reusable capability.
 */
public final class Routes {
    public enum Action {
        COLLECT, MINE, PICK_UP, CRAFT, COOK, CUT, SMITH, BREW, GROW, STRIP, WAX, SCRAPE,
        SHEAR, FILL, USE, ENCHANT, KILL, VISIT, PREPARE, FIND, EXPLORE, HUNT, PROGRESS, TAKE, SMELTING, REFUEL
    }

    public record Input(List<String> options, int count, boolean reusable) {
        public Input {
            options = List.copyOf(options);
            if (options.isEmpty() || count < 1) throw new IllegalArgumentException("empty ingredient");
        }
        public static Input one(String key) { return new Input(List.of(key), 1, false); }
        public static Input tool(String key) { return new Input(List.of(key), 1, true); }
        public static Input of(String key, int count) { return new Input(List.of(key), count, false); }
    }

    public record Rule(String result, int yield, Action action, List<Input> inputs, String station, int penalty) {
        public Rule {
            inputs = List.copyOf(inputs);
            if (result.isBlank() || yield < 1 || inputs.isEmpty()) throw new IllegalArgumentException(result);
        }
    }

    /** A progress objective can require an encounter and reusable or consumable materials. */
    public record Activity(List<String> encounters, List<Input> items, String brew) {
        public Activity { encounters = List.copyOf(encounters); items = List.copyOf(items); }
    }
    private final Map<String, Activity> activities = new HashMap<>();
    void activity(String task, Activity activity) { activities.put("^infinity_bingo:bac/" + task, activity); }
    Activity activity(String task) { return activities.get(task); }
    int activityCount() { return activities.size(); }

    private final Map<String, List<Rule>> byProduct = new HashMap<>();
    private final Map<String, String> preparation = new HashMap<>();
    private int size;

    public void add(Rule rule) {
        var bucket = byProduct.computeIfAbsent(rule.result, ignored -> new ArrayList<>());
        if (!bucket.contains(rule)) {
            bucket.add(rule);
            size++;
        }
    }

    public void add(String product, int yield, Action action, String station, int penalty, Input... items) {
        add(new Rule(product, yield, action, List.of(items), station, penalty));
    }

    public void recipe(String product, int yield, Action action, String station, List<List<String>> slots) {
        var counts = new LinkedHashMap<List<String>, Integer>();
        for (var slot : slots) counts.merge(slot, 1, Integer::sum);
        List<Input> inputs = new ArrayList<>();
        counts.forEach((items, n) -> inputs.add(new Input(items, n, false)));
        // Decompression is useful only if the storage block exists. Penalise detours through
        // expensive equipment and recycling, so normal ore and compact blocks win.
        int cost = (action == Action.COOK && product.endsWith("_nugget")) ? 70 : 0;
        add(new Rule(product, yield, action, inputs, station, cost));
    }

    /** True if every way of making the intermediate spends materials that could
     * have been converted directly for at least as much output. This never removes
     * the recipe for a player who can obtain or already has the intermediate. */
    boolean redundantConversion(Rule via) {
        if (via.action() != Action.CRAFT || via.inputs().size() != 1) return false;
        Input input = via.inputs().getFirst();
        if (input.count() != 1 || input.reusable() || input.options().size() != 1) return false;
        List<Rule> producers = forItem(input.options().getFirst());
        if (producers.isEmpty()) return false;
        for (Rule make : producers) {
            if (make.action() != Action.CRAFT || !hasShortcut(via, make)) return false;
        }
        return true;
    }

    private boolean hasShortcut(Rule via, Rule make) {
        long result = (long) via.yield() * make.yield();
        for (Input material : make.inputs()) {
            if (material.reusable() || material.options().size() != 1) continue;
            String id = material.options().getFirst();
            if (via.result().equals(id) && result <= material.count()) return true;
            for (Rule direct : forItem(via.result())) {
                if (direct == via || direct.action() != Action.CRAFT || direct.inputs().size() != 1
                        || !direct.station().isEmpty() && !direct.station().equals(via.station())) continue;
                Input raw = direct.inputs().getFirst();
                if (!raw.reusable() && raw.options().contains(id)
                        && (long) (material.count() / raw.count()) * direct.yield() >= result) return true;
            }
        }
        return false;
    }

    public void requires(String product, String tool) { preparation.put(product, tool); }
    public String toolFor(String product) { return preparation.getOrDefault(product, ""); }
    public List<Rule> forItem(String product) { return byProduct.getOrDefault(product, List.of()); }
    public int size() { return size; }

    public static final String SILK_BOOK = "enchanted_book#silk_touch";
    public static final String SILK = "$silk";
    public static final String[] PICKS = {"wooden_pickaxe", "stone_pickaxe", "iron_pickaxe", "diamond_pickaxe"};
    public static final Set<String> STATIONS = Set.of("crafting_table", "furnace", "blast_furnace",
            "smoker", "brewing_stand", "stonecutter", "smithing_table", "anvil", "enchanting_table");
    public static String toolItem(String key) {
        return switch (key) {
            case "$pick0" -> "wooden_pickaxe";
            case "$pick1" -> "stone_pickaxe";
            case "$pick2" -> "iron_pickaxe";
            case "$pick3" -> "diamond_pickaxe";
            case "$axe" -> "wooden_axe";
            case "$shovel" -> "wooden_shovel";
            case "$hoe" -> "wooden_hoe";
            case "$fuel" -> "coal";
            case "$enchantable" -> "wooden_pickaxe";
            case "$damageable" -> "wooden_pickaxe";
            case "$silk" -> SILK_BOOK;
            default -> key;
        };
    }
}
