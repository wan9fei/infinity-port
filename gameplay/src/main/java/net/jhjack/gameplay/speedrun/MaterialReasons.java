package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.SpeedWire.Reason;
import org.jspecify.annotations.Nullable;

/** Explain the chosen recipes, never the graph of all technically possible recipes.
 * Paths and per-card quantities are recomputed only on inventory cache misses. */
final class MaterialReasons {
    private record Row(Goal goal, Map<String, Rule> selected, @Nullable Hint first) {}
    private record Move(Hint step, Map<String, Integer> inputs) {}
    private final List<Row> rows = new ArrayList<>();
    private final Map<Integer, Move> moves = new HashMap<>();
    private final Routes routes;
    private final View stock;
    private final SharedRecipes board;
    private final Map<String, Integer> usedStock = new HashMap<>();
    private final Map<String, List<Reason>> byKey = new LinkedHashMap<>();
    private final List<String> path = new ArrayList<>();
    private final List<Integer> pathCounts = new ArrayList<>();
    private final Map<String, Integer> spent = new HashMap<>();
    private final Map<String, Integer> allocated = new HashMap<>();
    private Map<String, Integer> needs;
    private Row row;
    private int next, visits, mandatory;

    MaterialReasons(Routes routes, View stock, SharedRecipes board) {
        this.routes = routes;
        this.stock = stock;
        this.board = board;
    }

    void include(Goal goal, Map<String, Rule> selected, @Nullable Hint first) {
        rows.add(new Row(goal, selected, first));
        if (goal.remaining() >= goal.targets().size()) mandatory |= slotBit(goal.slot());
    }

    void action(Hint step, Map<String, Integer> inputs) {
        moves.put(step.slot(), new Move(step, inputs));
    }

    void auxiliary(String title, Hint step, Map<String, Integer> inputs) {
        if (step == null) return;
        String key = step.target().isEmpty() ? step.product() : step.target();
        var goal = new Goal(0, title, key, List.of(new Target(key, 1)), 1);
        for (var entry : inputs.entrySet()) {
            String item = entry.getKey();
            if (stock.has(item)) shortcut(goal, item, entry.getValue(), step);
        }
    }

    boolean work(Map<String, Integer> marked, long deadline) {
        needs = marked;
        while (next < rows.size()) {
            if (System.nanoTime() >= deadline) return false;
            row = rows.get(next++);
            visits = 0;
            spent.clear();
            for (Target target : row.goal.targets()) {
                String item = target.item();
                if (item.startsWith("^")) {
                    var activity = routes.activity(item, stock);
                    if (activity != null) {
                        push(item, target.count());
                        for (var ingredient : activity.items()) input(ingredient, 1);
                        if (!activity.brew().isEmpty()) trace(activity.brew(), stock.count(activity.brew()) + 1, 1);
                        pop();
                    }
                } else if (!item.startsWith("!")) trace(item, target.count());
            }
            var move = moves.get(row.goal.slot());
            var hint = move == null ? row.first : move.step;
            if (hint == null) continue;
            if (move != null) move.inputs.forEach((k, n) -> fallback(k, n, hint));
            fallback(hint.station(), 1, hint);
            if (hint.action() == Action.GROW) {
                fallback(hint.subject(), 1, hint);
                fallback("bone_meal", 1, hint);
            }
        }
        return true;
    }

    private void fallback(String key, int amount, Hint h) {
        if (key.isEmpty() || !stock.has(key) || !needs.containsKey(key)
                || byKey.getOrDefault(key, List.of()).stream().anyMatch(r -> r.slot() == row.goal.slot())) return;
        shortcut(row.goal, key, amount, h);
    }

    private void shortcut(Goal goal, String key, int amount, Hint step) {
        var chain = new ArrayList<String>(3);
        var counts = new ArrayList<Integer>(3);
        chain.add(key);
        counts.add(amount);
        if (!step.product().isEmpty() && !key.equals(step.product())) {
            chain.add(step.product());
            // A harvest count can refer to attempts, and enchanting can
            // report levels. Only actual recipe outputs have a known size.
            counts.add(switch (step.action()) {
                case CRAFT, CUT, COOK, SMITH, BREW, STRIP, SCRAPE, WAX, FILL, USE -> step.count();
                default -> 0;
            });
        }
        if (!step.target().isEmpty() && !chain.contains(step.target())) {
            chain.add(step.target());
            counts.add(0);
        }
        if (chain.size() > 1) {
            for (Target target : goal.targets()) {
                if (chain.getLast().equals(target.item())) {
                    counts.set(counts.size() - 1, target.count());
                    break;
                }
            }
        }
        add(goal, key, amount, chain, counts);
    }

    private void add(Goal goal, String key, int amount, List<String> chain, List<Integer> counts) {
        var reasons = byKey.computeIfAbsent(key, ignored -> new ArrayList<>());
        for (int i = 0; i < reasons.size(); ++i) {
            var old = reasons.get(i);
            if (old.slot() != goal.slot()) continue;
            if (!old.path().equals(chain)) {
                // One pick or workbench can serve many steps of one tile.
                // Keep a representative shortest route, without merging
                // separate consumables or losing the other tiles.
                if (!reusablePath(key, old.path(), chain)) continue;
                if (chain.size() < old.path().size())
                    reasons.set(i, new Reason(goal.slot(), goal.title(), goal.icon(), amount, chain, counts));
                return;
            }
            if (old.count() < amount) reasons.set(i, new Reason(goal.slot(), goal.title(), goal.icon(), amount, chain, counts));
            return;
        }
        reasons.add(new Reason(goal.slot(), goal.title(), goal.icon(), amount, chain, counts));
    }

    private static boolean reusablePath(String key, List<String> first, List<String> other) {
        if (key.startsWith("$pick") || key.startsWith(SILK) || key.equals("$axe")) return true;
        for (String step : first)
            if ((STATIONS.contains(step) || SILK_BOOK.equals(step)) && other.contains(step)) return true;
        return false;
    }

    private void push(String key, int quantity) {
        path.add(key);
        pathCounts.add(quantity);
    }

    private void pop() {
        path.removeLast();
        pathCounts.removeLast();
    }

    private void record(String key, int amount) {
        if (key.isEmpty() || !stock.has(key) || !needs.containsKey(key)) return;
        var chain = new ArrayList<String>(path.size() + 1);
        var counts = new ArrayList<Integer>(path.size() + 1);
        chain.add(key);
        counts.add(Math.min(amount, needs.get(key)));
        for (int i = path.size() - 1; i >= 0; i--) {
            String item = path.get(i);
            if (chain.getLast().equals(item)) continue;
            chain.add(item);
            counts.add(pathCounts.get(i));
        }
        add(row.goal, key, counts.getFirst(), chain, counts);
    }

    private void trace(String key, int wanted) {
        trace(key, wanted, wanted);
    }

    // Keep the amount required at this node. Deduct held items and round
    // up to whole recipe batches only when expanding its ingredients.
    private void trace(String key, int wanted, int quantity) {
        if (wanted <= 0 || key.isEmpty() || path.contains(key) || path.size() > MAX_DEPTH || ++visits > MAX_VISITS) return;
        record(key, wanted);
        boolean reserve = !key.startsWith("$") && (!STATIONS.contains(key)
                || !path.isEmpty() && row.selected.containsKey(path.getLast())
                && row.selected.get(path.getLast()).inputs().stream().anyMatch(in -> in.options().contains(key)));
        int held = reserve ? IngredientChoice.available(stock, spent, key) : stock.count(key);
        // Credit an intermediate (e.g. white wool) only once across the
        // recipes sharing it. The next card explains the extra raw inputs.
        Rule pooled = reserve ? conversion(key, needs.getOrDefault(key, 0)) : null;
        if (pooled != null) {
            held = Math.min(held, IngredientChoice.available(stock, usedStock, key));
            usedStock.merge(key, Math.min(held, wanted), Integer::sum);
        }
        if (reserve && held > 0) spent.merge(key, Math.min(wanted, held), Integer::sum);
        int missing = wanted - held;
        if (missing <= 0) return;
        Rule rule = pooled != null ? pooled : row.selected.get(key);
        var tail = path.isEmpty() && rule != null && rule.inputs().size() == 1
                ? board.tail(row.goal.slot(), key, missing) : null;
        if (tail != null) {
            // Both paths end at this tile, but only their own share is crafted.
            missing = quantity = tail.bulk();
        }
        push(key, quantity);
        String tool = routes.harvestTool(key);
        if (rule == null && !tool.isEmpty()) {
            record(tool, 1);
            if (tool.startsWith(SILK) && !stock.has(tool)) {
                trace(SILK_BOOK, 1);
                record("anvil", 1);
                if (tool.length() > SILK.length()) record("$pick" + tool.substring(SILK.length()), 1);
            }
        }
        if (rule != null) {
            int batches = Math.ceilDiv(missing, rule.yield());
            if (!rule.station().isEmpty()) trace(rule.station(), 1);
            if (rule.action() == Action.COOK && !rule.station().equals("campfire")) {
                for (String fuel : List.of("coal", "charcoal", "coal_block", "dried_kelp_block"))
                    if (needs.containsKey(fuel) && stock.has(fuel)) { record(fuel, 1); break; }
            }
            // Reserve named stock before expanding another slot which can
            // consume that same item (e.g. gate planks and planks for sticks).
            for (var in : rule.inputs()) {
                if (namedStock(rule, in)) input(in, batches);
            }
            for (var in : rule.inputs()) {
                if (namedStock(rule, in)) continue;
                if (in == rule.inputs().getFirst() && MudSoil.applies(rule)) {
                    var soil = MudSoil.plan(routes, stock, batches);
                    trace("coarse_dirt", soil.coarse());
                    trace("dirt", soil.dirt());
                } else if (rule.action() == Action.BREW && in == rule.inputs().get(1)
                        && in.options().equals(List.of("blaze_powder"))) trace("blaze_powder", batches + 1);
                else input(in, batches);
            }
        }
        if (rule == null || key.endsWith("_dye")) {
            // A cross-card allocation can spend a different held flower or
            // storage form from the first recipe of this individual tile.
            for (var supply : IngredientChoice.conversions(routes, stock, List.of(key), spent, missing)) {
                supply.inputs().forEach(this::record);
            }
        }
        pop();
        if (tail != null) {
            push(key, tail.count());
            for (var ingredient : tail.finish().inputs()) input(ingredient, tail.count());
            pop();
        }
    }

    private @Nullable Rule conversion(String key, int quota) {
        var rule = board.pooledConversion(key, quota);
        return rule != null && (board.pooledOwners(key, quota) & slotBit(row.goal.slot())) != 0 ? rule : null;
    }

    private boolean namedStock(Rule rule, Input in) {
        return rule.action() == Action.CRAFT && !in.reusable() && in.options().size() == 1
                && stock.has(in.options().getFirst()) && !MudSoil.applies(rule);
    }

    private void input(Input in, int batches) {
        int left = Math.min(65536, in.count() * (in.reusable() ? 1 : batches));
        var keys = in.options();
        if (keys.size() == 1) {
            trace(keys.getFirst(), left);
            return;
        }
        var candidates = IngredientChoice.ordered(keys, stock, spent);
        // The board may split a tag across wood species when several tiles
        // compete. Spend still-unassigned portions before sharing a stack.
        candidates.sort(java.util.Comparator.comparingInt(k ->
                needs.getOrDefault(k, 0) > allocated.getOrDefault(k, 0) ? 0 : 1));
        for (String key : candidates) {
            int quota = needs.getOrDefault(key, 0);
            int free = quota - allocated.getOrDefault(key, 0);
            int available = Math.min(IngredientChoice.available(stock, spent, key), free > 0 ? free : quota);
            if (available <= 0) continue;
            int count = Math.min(left, available);
            if (!in.reusable() && conversion(key, quota) != null) trace(key, count);
            else {
                record(key, count);
                if (!in.reusable()) spent.merge(key, count, Integer::sum);
            }
            allocated.merge(key, count, Integer::sum);
            if ((left -= count) == 0) return;
        }
        if (in.reusable() || keys.size() > 24) return;
        for (var supply : IngredientChoice.conversions(routes, stock, keys, spent, left)) {
            if (supply.inputs().keySet().stream().noneMatch(needs::containsKey)) continue;
            push(supply.rule().result(), supply.quantity());
            for (var input : supply.inputs().entrySet()) {
                record(input.getKey(), input.getValue());
                spent.merge(input.getKey(), input.getValue(), Integer::sum);
            }
            pop();
            if ((left -= supply.quantity()) <= 0) return;
        }
        for (String key : keys) {
            if (!key.equals("bundle") && !key.equals("shulker_box")) continue;
            if (row.selected.containsKey(key)) {
                trace(key, left);
                return;
            }
        }
        for (String key : keys) {
            if (!needs.containsKey(key) || !row.selected.containsKey(key) || path.contains(key)) continue;
            trace(key, left + stock.count(key), left);
            return;
        }
    }

    Map<String, List<Reason>> result() {
        byKey.replaceAll((key, list) -> {
            int wanted = needs.getOrDefault(key, 0);
            int owners = board.pooledOwners(key, wanted);
            // A nearby box can supply an alternative to one of the
            // individual recipes. Discard a superseded branch only when
            // the confirmed owners already explain the entire amount.
            if (owners != 0 && list.size() > 1) {
                int accounted = 0;
                for (var r : list) if ((slotBit(r.slot()) & owners) != 0) accounted += r.count();
                if (accounted == wanted)
                    list.removeIf(r -> (slotBit(r.slot()) & mandatory & ~owners) != 0
                            && r.path().size() > 1 && !r.path().getLast().startsWith("^"));
            }
            return List.copyOf(list);
        });
        return Map.copyOf(byKey);
    }
}
