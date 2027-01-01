package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.View;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Deterministic allocation for an interchangeable recipe slot, shared by hints and highlights. */
final class IngredientChoice {
    private IngredientChoice() {}

    // Bind interchangeable inputs once for both the bag prompt and the
    // highlight. Prefer the displayed subject, then already allocated stock.
    static Map<String, Integer> forStep(Rule rule, RunPlanner.Hint step, View view,
                                        Map<String, Integer> needs) {
        var used = new LinkedHashMap<String, Integer>();
        for (Input input : rule.inputs()) {
            boolean first = input == rule.inputs().getFirst();
            if (first && step.pos() != null && rule.station().isEmpty() && rule.action() != Action.CRAFT)
                continue;
            int left = input.count() * (input.reusable() ? 1 : Math.ceilDiv(step.count(), rule.yield()));
            List<String> keys = input.options();
            if (keys.size() > 1) {
                keys = ordered(keys, view, used);
                keys.sort(Comparator.<String>comparingInt(k -> first && k.equals(step.subject()) ? 0
                        : needs.containsKey(k) ? 1 : 2));
            }
            for (String key : keys) {
                int count = Math.min(left, available(view, used, key));
                if (count <= 0) continue;
                used.merge(key, count, Integer::sum);
                if ((left -= count) == 0) break;
            }
        }
        return used;
    }

    static String first(Routes routes, Rule rule, Input input, View view) {
        return first(routes, rule, input, view::count);
    }

    static String first(Routes routes, Rule rule, Input input, java.util.function.ToIntFunction<String> stock) {
        String best = input.options().getFirst();
        int largest = 0;
        boolean unpack = false;
        for (String key : input.options()) {
            int count = stock.applyAsInt(key);
            if (count <= 0 || key.equals(rule.result())) continue;
            boolean undo = input.options().size() > 1 && routes.unpacks(rule, input, key);
            if (largest == 0 || unpack && !undo || undo == unpack &&
                    (count > largest || count == largest && key.compareTo(best) < 0)) {
                best = key;
                largest = count;
                unpack = undo;
            }
        }
        return best;
    }

    static int available(View view, Map<String, Integer> reserved, String key) {
        return Math.max(0, view.count(key) - reserved.getOrDefault(key, 0));
    }

    // The largest stack comes first. If a single kind suffices, no second
    // option is marked. Pool all stacks of a kind, including packed supplies.
    static List<String> ordered(List<String> keys, View view, Map<String, Integer> reserved) {
        var held = new ArrayList<String>();
        for (String key : keys) if (available(view, reserved, key) > 0) held.add(key);
        held.sort(Comparator.<String>comparingInt(k -> available(view, reserved, k)).reversed()
                .thenComparing(Comparator.naturalOrder()));
        return held;
    }

    record Supply(Rule rule, int quantity, Map<String, Integer> inputs) {}
    private record Candidate(Rule rule, int capacity, boolean single) {}

    // Bound lookahead to one material conversion. In particular, 5 spruce
    // and 3 oak logs supply 20 + 12 planks; neither species needs 32 alone.
    static List<Supply> conversions(Routes routes, View view, List<String> keys,
                                    Map<String, Integer> reserved, int missing) {
        if (missing <= 0 || keys.size() > 24) return List.of();
        List<Candidate> candidates = null;
        for (String key : keys) for (Rule rule : routes.forItem(key)) {
            if (rule.action() != Action.CRAFT || rule.inputs().size() != 1
                    || !view.station(rule.station()) || routes.exchange(rule) && rule.yield() == 1) continue;
            Input input = rule.inputs().getFirst();
            if (input.reusable() || input.options().size() > 24) continue;
            int count = 0, largest = 0;
            for (String source : input.options()) {
                int have = available(view, reserved, source);
                if (have <= 0 || keys.contains(source)) continue;
                count += have;
                largest = Math.max(largest, have);
            }
            if (count < input.count()) continue;
            if (candidates == null) candidates = new ArrayList<>();
            candidates.add(new Candidate(rule, count / input.count() * rule.yield(),
                    largest / input.count() * rule.yield() >= missing));
        }
        if (candidates == null) return List.of();
        candidates.sort(Comparator.comparing(Candidate::single).thenComparingInt(Candidate::capacity)
                .reversed().thenComparing(c -> c.rule.result()));
        var taken = new HashMap<>(reserved);
        var supplies = new ArrayList<Supply>();
        for (var candidate : candidates) {
            Rule rule = candidate.rule;
            Input input = rule.inputs().getFirst();
            var sources = ordered(input.options(), view, taken);
            int have = 0;
            for (String key : sources) if (!keys.contains(key)) have += available(view, taken, key);
            int batches = Math.min(have / input.count(), Math.ceilDiv(missing, rule.yield()));
            if (batches == 0) continue;
            int use = batches * input.count();
            var inputs = new LinkedHashMap<String, Integer>();
            for (String key : sources) {
                if (keys.contains(key)) continue;
                int n = Math.min(use, available(view, taken, key));
                taken.merge(key, n, Integer::sum);
                inputs.put(key, n);
                use -= n;
                if (use == 0) break;
            }
            int quantity = Math.min(missing, batches * rule.yield());
            supplies.add(new Supply(rule, quantity, inputs));
            missing -= quantity;
            if (missing == 0) break;
        }
        return supplies;
    }
}
