package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * A small, disposable inventory for checking one proposed next step. A full
 * batch of an intermediate is not evidence that the entire card is affordable.
 * Debit the actual step first, then try to cover the target including existing
 * finished items, spare batch output and complementary recipe alternatives.
 */
final class CraftStock {
    private final Routes routes;
    private final RunPlanner.View view;
    private final HashMap<String, Integer> stock = new HashMap<>();
    private final HashSet<String> producing = new HashSet<>();
    private record Change(String key, int before) {}
    private final ArrayList<Change> changes = new ArrayList<>();
    private int remaining = RunPlanner.MAX_VISITS;

    CraftStock(Routes routes, RunPlanner.View view) {
        this.routes = routes;
        this.view = view;
    }

    // Test the rest of the batch with the available substrates. This simulation
    // never credits a harvest to the inventory or the shared board.
    boolean afterShearing(Rule shear, int batches, int sites, RunPlanner.Target batch) {
        Input source = shear.inputs().getFirst();
        if (batches > sites && !source.reusable()) consume(source.options().getFirst(), batches - sites);
        change(shear.result(), batches * shear.yield());
        return supply(List.of(batch.item()), batch.count(), 0);
    }

    boolean covers(Rule first, int batches, String subject, String target, int quota) {
        if (first.action() == Action.CUT) {
            int used = batches * first.inputs().getFirst().count();
            if (held(subject) < used) return false;
            change(subject, -used);
        } else if (!pay(first, batches, false, 0, subject)) return false;
        change(first.result(), batches * first.yield());
        return supply(List.of(target), quota, 0);
    }

    private int held(String key) {
        return stock.getOrDefault(key, view.count(key));
    }

    private int held(List<String> alternatives) {
        int count = 0;
        for (String key : alternatives) count += held(key);
        return count;
    }

    private void change(String key, int amount) {
        int before = held(key);
        changes.add(new Change(key, before));
        stock.put(key, before + amount);
    }

    private void consume(String key, int amount) {
        change(key, -amount);
        // Vanilla crafting returns these bottles to the player. They can
        // be used to unpack a held honey block for the next batch.
        if (key.equals("honey_bottle")) change("glass_bottle", amount);
    }

    private void rewind(int checkpoint) {
        while (changes.size() > checkpoint) {
            Change last = changes.removeLast();
            stock.put(last.key, last.before);
        }
    }

    private boolean pay(Rule rule, int batches, boolean recurse, int depth, String subject) {
        List<Input> inputs = rule.inputs();
        // A named material (oak) must be reserved before an interchangeable
        // one (any planks). Each unit can be spent only once, even across levels.
        if (inputs.size() > 1 && inputs.stream().anyMatch(i -> i.options().size() > 1)) {
            inputs = new ArrayList<>(inputs);
            inputs.sort(Comparator.comparingInt(i -> i.options().size()));
        }
        for (Input input : inputs) {
            int need = input.count() * (input.reusable() ? 1 : batches);
            if (need < 1 || need > 65536) return false;
            List<String> options = input.options();
            if (held(options) < need && (!recurse || !supply(options, need, depth + 1))) return false;
            if (input.reusable()) continue;
            if (input == rule.inputs().getFirst() && !subject.isEmpty() && held(subject) > 0) {
                int used = Math.min(need, held(subject));
                consume(subject, used);
                need -= used;
            }
            while (need > 0) {
                String best = null;
                boolean undo = false;
                for (String key : options) {
                    if (held(key) <= 0) continue;
                    boolean reverse = options.size() > 1 && routes.unpacks(rule, input, key);
                    if (best == null || undo && !reverse || reverse == undo && (held(key) > held(best)
                            || held(key) == held(best) && key.compareTo(best) < 0)) {
                        best = key;
                        undo = reverse;
                    }
                }
                if (best == null) return false;
                int used = Math.min(need, held(best));
                consume(best, used);
                need -= used;
            }
        }
        return true;
    }

    private boolean supply(List<String> options, int required, int depth) {
        if (held(options) >= required) return true;
        if (depth >= RunPlanner.MAX_DEPTH || remaining <= 0) return false;
        // First pool immediately available conversions across the tag, e.g.
        // two kinds of logs. Only then look for more distant prerequisites.
        for (int pass = 0; pass < 2; pass++) {
            boolean recurse = pass == 1;
            for (String key : options) {
                if (!producing.add(key)) continue;
                for (Rule rule : routes.forItem(key)) {
                    if (rule.action() != Action.CRAFT && rule.action() != Action.CUT) continue;
                    if (rule.action() == Action.CRAFT && routes.alternativeToCut(rule)
                            && (held("stonecutter") > 0 || view.blocks().containsKey("stonecutter"))) continue;
                    if (--remaining < 0) return false;
                    int before = held(options);
                    int batches = Math.ceilDiv(required - before, rule.yield());
                    int mark = changes.size();
                    String station = rule.station();
                    if (!station.isEmpty() && !view.blocks().containsKey(station) && held(station) == 0
                            && (!recurse || !supply(List.of(station), 1, depth + 1))) {
                        rewind(mark);
                        continue;
                    }
                    if (!recurse) {
                        for (Input in : rule.inputs()) if (!in.reusable())
                            batches = Math.min(batches, held(in.options()) / in.count());
                    }
                    if (batches > 0 && pay(rule, batches, recurse, depth, "")) {
                        change(key, rule.yield() * batches);
                        int now = held(options);
                        // A reversible intermediate can spend credited output.
                        // Use its surplus straight away to replace that output:
                        // three chiseled blocks + one raw block -> six slabs
                        // (spending two chiseled blocks) -> four chiseled blocks.
                        if (now < required && now < before + rule.yield() * batches) {
                            int extra = Math.ceilDiv(required - now, rule.yield());
                            int paid = changes.size();
                            if (pay(rule, extra, false, depth, "")) {
                                change(key, rule.yield() * extra);
                                now = held(options);
                            } else rewind(paid);
                        }
                        if (now >= required) {
                            producing.remove(key);
                            return true;
                        }
                        if (now > before) continue;
                    }
                    rewind(mark);
                }
                producing.remove(key);
            }
        }
        return false;
    }
}
