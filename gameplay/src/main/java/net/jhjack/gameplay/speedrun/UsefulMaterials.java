package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The guide plans one move, but players also need to know what to keep for other tiles.
 * Trace one promising recipe per material from the existing search, not every plausible
 * detour (an iron nugget must not light up every piece of smeltable equipment).
 */
final class UsefulMaterials {
    private static final int MAX_KEYS = 384, MAX_DEPTH = 4, MAX_TRACE = 48;
    private record Choice(Rule rule, int missing, int score) {}
    private final Routes routes;
    private final View view;
    private final Map<String, Choice> choices = new HashMap<>();
    private final Set<String> traced = new HashSet<>();
    private final Map<String, Integer> tile = new LinkedHashMap<>();
    private final Map<String, Integer> direct = new LinkedHashMap<>();
    private final Map<String, Integer> supplies = new LinkedHashMap<>();
    private final Map<Rule, Integer> demand = new IdentityHashMap<>();
    private final Map<List<String>, Integer> alternatives = new LinkedHashMap<>();
    private boolean silkRequired;
    private final Set<String> reusable = new HashSet<>();

    UsefulMaterials(Routes routes, View view) {
        this.routes = routes;
        this.view = view;
    }

    void begin() {
        silkRequired = false;
        choices.clear();
        traced.clear();
        tile.clear();
    }

    void requireSilk() { silkRequired = true; }

    void recipe(Rule rule, int missing, boolean ready, boolean material, boolean local, int depth) {
        if (depth >= MAX_DEPTH) return;
        int score = (ready ? 256 : 0) + (material ? 128 : 0) + (local ? 64 : 0)
                + (view.station(rule.station()) ? 16 : 0) - rule.penalty();
        Choice old = choices.get(rule.result());
        if (old == null || old.score < score)
            choices.put(rule.result(), new Choice(rule, missing, score));
    }

    void finish(Goal goal, List<Hint> hints) {
        for (Target target : goal.targets()) {
            String key = target.item();
            if (key.startsWith("^")) {
                Activity task = routes.activity(key);
                if (task != null) {
                    for (Input input : task.items()) input(input, 1, 0);
                    if (!task.brew().isEmpty()) trace(task.brew(), 1, 0);
                }
            } else if (!key.startsWith("!")) {
                add(direct, key, target.count(), false);
                trace(key, target.count(), 0);
            }
        }
        if (silkRequired) {
            tool(SILK_BOOK);
            if (!view.has(SILK_BOOK)) trace(SILK_BOOK, 1, 0);
        }
        // A deep route can still identify a currently actionable tool or ingredient.
        for (Hint hint : hints) {
            if (!hint.station().isEmpty() && !view.blocks().containsKey(hint.station()))
                tool(hint.station());
            if (hint.action() == Action.CRAFT || hint.action() == Action.COOK || hint.action() == Action.CUT)
                trace(hint.product(), view.count(hint.product()) + hint.count(), 0);
        }
        tile.forEach((key, n) -> add(supplies, key, n, reusable.contains(key)));
    }

    Map<String, Integer> totals() {
        var result = new LinkedHashMap<>(direct);
        supplies.forEach((key, n) -> add(result, key, n, reusable.contains(key)));
        alternatives.forEach((keys, n) -> creditAlternatives(result, keys, n));
        return Map.copyOf(result);
    }

    private static void add(Map<String, Integer> to, String key, int amount, boolean shared) {
        if (amount <= 0 || key.isEmpty() || key.startsWith("!") || key.startsWith("^")
                || key.equals("$xp") || key.equals("$fresh") || key.equals("$plain")) return;
        if (to.size() >= MAX_KEYS && !to.containsKey(key)) return;
        to.merge(key, Math.min(amount, 65536), shared ? Math::max : (a,b) -> Math.min(65536, a+b));
    }

    private void tool(String key) {
        if (key.isEmpty()) return;
        reusable.add(key);
        add(tile, key, 1, true);
    }

    private void trace(String key, int wanted, int depth) {
        if (depth >= MAX_DEPTH || traced.size() >= MAX_TRACE || !traced.add(key)) return;
        Choice next = choices.get(key);
        if (view.count(key) < wanted) {
            String mine = routes.harvestTool(key);
            for (Point point : view.sources(key)) {
                if (point.action() == Action.SMELTING || point.action() == Action.REFUEL) continue;
                mine = point.tool();
                if (view.has(mine)) break;
            }
            if (next == null || !view.sources(key).isEmpty()) tool(mine);
        }
        if (next == null) return;
        Rule rule = next.rule;
        // One copper block unpacks to nine ingots. Credit the same batch toward
        // both a pick and a hoe, even if they belong to different active tiles.
        int batches = next.missing;
        if (rule.yield() > 1) {
            int previous = demand.getOrDefault(rule, 0);
            int total = previous + next.missing;
            demand.put(rule, total);
            batches = Math.ceilDiv(total, rule.yield()) - Math.ceilDiv(previous, rule.yield());
            if (batches == 0) return;
        }
        if (!view.blocks().containsKey(rule.station())) tool(rule.station());
        if (rule.action() == Action.COOK && !rule.station().equals("campfire")
                && rule.inputs().getFirst().options().stream().anyMatch(view::has)) tool("$fuel");
        for (Input in : rule.inputs()) input(in, batches, depth);
    }

    private void input(Input input, int batches, int depth) {
        var keys = input.options();
        int wanted = Math.min(65536, input.count() * (input.reusable() ? 1 : batches));
        if (keys.size() == 1) {
            String key = keys.getFirst();
            if (input.reusable()) tool(key);
            else add(tile, key, wanted, true);
            if (wanted > view.count(key)) trace(key, wanted, depth + 1);
            return;
        }
        if (keys.size() >= 8 && keys.stream().allMatch(s -> s.endsWith("_planks"))) {
            add(tile, "$planks", wanted, true);
            return;
        }
        alternatives.merge(keys, wanted, input.reusable() ? Math::max : (a, b) -> Math.min(65536, a + b));
        int missing = wanted;
        for (String key : keys) missing -= view.count(key);
        if (missing > 0) for (String key : keys) {
            if (choices.containsKey(key)) trace(key, view.count(key) + missing, depth + 1);
        }
    }

    // Each colour is a substitute for the missing part, not an independent batch.
    // At 1 white + 4 blue of 6 wool, the white threshold is 2 and blue is 5.
    // Pool the requirements first, so a second tile cannot spend that same wool.
    private void creditAlternatives(Map<String, Integer> result, List<String> keys, int missing) {
        for (String key : keys) {
            int available = Math.max(0, view.count(key) - result.getOrDefault(key, 0));
            int used = Math.min(missing, available);
            if (used > 0) add(result, key, used, false);
            missing -= used;
            if (missing == 0) return;
        }
        for (String key : keys) {
            if (keys.size() > 24 && !view.has(key) && view.sources(key).isEmpty()) continue;
            add(result, key, missing, false);
        }
    }
}
