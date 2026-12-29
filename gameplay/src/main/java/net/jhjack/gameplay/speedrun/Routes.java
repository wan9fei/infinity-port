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

    public record Rule(String result, int yield, Action action, List<Input> inputs, String station, int penalty,
                       int ticks) {
        public Rule(String result, int yield, Action action, List<Input> inputs, String station, int penalty) {
            this(result, yield, action, inputs, station, penalty, switch (action) {
                case BREW -> net.minecraft.world.level.block.entity.BrewingStandBlockEntity.BREWING_TIME_SECONDS * 20;
                case COOK -> 200;
                default -> 0;
            });
        }

        // One station, normal fuel speed. No speculative parallel furnaces.
        int seconds(int batches) {
            if (ticks <= 0 || batches <= 0) return 0;
            int parallel = action == Action.BREW ? 3 : station.equals("campfire") ? 4 : 1;
            return (int) Math.min(60, Math.ceilDiv((long) ticks * Math.ceilDiv(batches, parallel), 20));
        }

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
    void activity(String task, Activity activity) {
        if (task.startsWith("minecraft:")) {
            activities.put("^" + task, activity);
            return;
        }
        activities.put("^infinity_bingo:bac/" + task, activity);
        if (task.startsWith("vanilla/"))
            activities.put("^minecraft:" + task.substring("vanilla/".length()), activity);
    }
    Activity activity(String task) { return activities.get(task); }
    Activity activity(String task, RunPlanner.View view) {
        var base = activity(task);
        if (base == null) return null;
        var specific = ActivityContext.resolve(task, base, view, this);
        return ProgressRoutes.resolve(task, specific, view);
    }
    int activityCount() { return activities.size(); }

    private final Map<String, List<Rule>> byProduct = new HashMap<>();
    private final Map<String, List<Rule>> exchanges = new HashMap<>();
    private final Map<String, Rule> growing = new HashMap<>();
    private final Map<String, String> preparation = new HashMap<>();
    private final Map<String, String> harvestTools = new HashMap<>();
    private int size;

    public void add(Rule rule) {
        var bucket = byProduct.computeIfAbsent(rule.result, ignored -> new ArrayList<>());
        // Equal-yield cuts are interchangeable. A cutter can turn raw, polished OR
        // brick blocks into the same stairs. Credit all three before requesting more.
        if (simpleCut(rule)) {
            for (int i = 0; i < bucket.size(); i++) {
                Rule old = bucket.get(i);
                if (!simpleCut(old) || old.yield != rule.yield || !old.station.equals(rule.station)
                        || old.penalty != rule.penalty) continue;
                var stock = new ArrayList<>(old.inputs.getFirst().options);
                for (String option : rule.inputs.getFirst().options)
                    if (!stock.contains(option)) stock.add(option);
                if (stock.size() > old.inputs.getFirst().options.size()) {
                    bucket.set(i, new Rule(old.result, old.yield, Action.CUT,
                            List.of(new Input(stock, 1, false)), old.station, old.penalty));
                    size++;
                }
                return;
            }
        }
        if (!bucket.contains(rule)) {
            bucket.add(rule);
            if (rule.action == Action.GROW) growing.putIfAbsent(rule.result, rule);
            linkExchange(rule);
            size++;
        }
    }

    // Index exact, lossless packing pairs once at recipe load. A one-way recipe
    // (e.g. log to planks), smelting or a tag with multiple inputs is not a swap.
    private void linkExchange(Rule rule) {
        if (!singleMaterial(rule)) return;
        Input input = rule.inputs.getFirst();
        String source = input.options.getFirst();
        if (source.equals(rule.result)) return;
        for (Rule back : forItem(source)) {
            if (!singleMaterial(back)) continue;
            Input reverse = back.inputs.getFirst();
            if (!reverse.options.getFirst().equals(rule.result)
                    || (long) rule.yield * back.yield != (long) input.count * reverse.count) continue;
            indexExchange(rule);
            indexExchange(back);
        }
    }

    private static boolean singleMaterial(Rule rule) {
        if (rule.action != Action.CRAFT || rule.inputs.size() != 1) return false;
        Input input = rule.inputs.getFirst();
        return !input.reusable && input.options.size() == 1;
    }

    private void indexExchange(Rule rule) {
        var list = exchanges.computeIfAbsent(rule.result, ignored -> new ArrayList<>());
        if (!list.contains(rule)) list.add(rule);
    }

    List<Rule> exchanges(String key) { return exchanges.getOrDefault(key, List.of()); }
    boolean exchange(Rule rule) { return exchanges(rule.result).contains(rule); }

    // A tagged or multi-input recipe may still undo exact packing of one
    // ingredient (three pillars to six slabs, honey block plus empty bottles).
    boolean unpacks(Rule recipe, Input input, String key) {
        if (recipe.action != Action.CRAFT || recipe.yield <= input.count) return false;
        for (Rule back : forItem(key)) {
            if (!singleMaterial(back)) continue;
            Input reverse = back.inputs.getFirst();
            if (reverse.options.getFirst().equals(recipe.result)
                    && (long) back.yield * recipe.yield == (long) input.count * reverse.count) return true;
        }
        return false;
    }

    private static boolean simpleCut(Rule rule) {
        return rule.action == Action.CUT && rule.inputs.size() == 1 &&
                rule.inputs.getFirst().count == 1 && !rule.inputs.getFirst().reusable;
    }

    /** A cheaper cut must not replace an available workbench route when there is no cutter. */
    boolean alternativeToCut(Rule rule) {
        if (rule.inputs.size() != 1 || rule.action != Action.CUT && rule.action != Action.CRAFT) return false;
        for (Rule other : forItem(rule.result)) {
            if (rule.action == other.action) continue;
            Rule cut = rule.action == Action.CUT ? rule : other;
            Rule craft = rule.action == Action.CRAFT ? rule : other;
            if (!simpleCut(cut) || craft.action != Action.CRAFT || craft.inputs.size() != 1) continue;
            Input stock = craft.inputs.getFirst();
            if (!stock.reusable && stock.count * cut.yield >= craft.yield
                    && cut.inputs.getFirst().options.containsAll(stock.options)) return true;
        }
        return false;
    }

    public void add(String product, int yield, Action action, String station, int penalty, Input... items) {
        add(new Rule(product, yield, action, List.of(items), station, penalty));
    }

    public void recipe(String product, int yield, Action action, String station, List<List<String>> slots) {
        recipe(product, yield, action, station, slots, action == Action.COOK ? 200 : 0);
    }

    void recipe(String product, int yield, Action action, String station, List<List<String>> slots, int ticks) {
        var counts = new LinkedHashMap<List<String>, Integer>();
        for (var slot : slots) counts.merge(slot, 1, Integer::sum);
        List<Input> inputs = new ArrayList<>();
        counts.forEach((items, n) -> inputs.add(new Input(items, n, false)));
        // Decompression is useful only if the storage block exists. Penalise detours through
        // expensive equipment and recycling, so normal ore and compact blocks win.
        int cost = (action == Action.COOK && product.endsWith("_nugget")) ? 70 : 0;
        add(new Rule(product, yield, action, inputs, station, cost, ticks));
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
            // Waxing a copper block before unpacking it yields exactly the
            // same ingots as unpacking the raw block, at the cost of honeycomb.
            if (make.action() != Action.CRAFT && make.action() != Action.WAX || !hasShortcut(via, make)) return false;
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
    void harvestedWith(String product, String tool) { harvestTools.put(product, tool); }
    String harvestTool(String product) { return harvestTools.getOrDefault(product, toolFor(product)); }
    public List<Rule> forItem(String product) { return byProduct.getOrDefault(product, List.of()); }
    Rule growth(String product) { return growing.get(product); }
    public int size() { return size; }

    public static final String SILK_BOOK = "enchanted_book#silk_touch";
    public static final List<String> TALL_FLOWERS = List.of("sunflower", "peony", "rose_bush", "lilac");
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
            case "$named_tag" -> "name_tag";
            case "$piercing", "$charged_piercing", "$charged_arrow", "$charged_poison", "$plain_crossbow" -> "crossbow";
            case "$piercing_book" -> "enchanted_book";
            default -> key;
        };
    }
}
