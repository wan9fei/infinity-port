package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Reconcile the selected item routes once per automatic board. Collecting an
 * objective is a milestone, not a payment: a book can count first, then go
 * into an enchanting table. Two tables, however, must pay for two books.
 */
final class SharedRecipes {
    private static final int LIMIT = 384, MAX_TAG = 24;
    private record Root(int slot, String key) {}
    private record Choice(Rule rule, int score) {}
    private static final class Stock {
        final String key;
        final List<Stock> inputs = new ArrayList<>();
        final List<Root> owners = new ArrayList<>();
        int target, spent, produced, tools;
        boolean contested, expanding, blocked, station;
        @Nullable Rule recipe;

        Stock(String key) { this.key = key; }
        int need() { return Math.max(Math.max(tools, station ? 1 : 0), Math.max(target, spent)); }
    }
    private static final class Group {
        final List<Stock> consumers = new ArrayList<>();
        int amount;
    }
    private final Routes routes;
    private final View view;
    private final SharedDyes dyes;
    private final List<Root> goals = new ArrayList<>();
    private final Map<Root, DyeOrder.Tail> tails = new HashMap<>();
    private final Map<String, Choice> choices = new HashMap<>();
    private final Map<String, Stock> stock = new LinkedHashMap<>();
    private final Map<List<String>, Group> tags = new LinkedHashMap<>();
    private final Map<List<String>, Map<String, Integer>> settled = new HashMap<>();
    private int budget = LIMIT;
    private boolean prepared;

    SharedRecipes(Routes routes, View view, SharedDyes dyes) {
        this.routes = routes;
        this.view = view;
        this.dyes = dyes;
    }

    void goal(int slot, Target target) {
        String key = target.item();
        if (key.startsWith("^")) {
            Activity activity = routes.activity(key, view);
            if (activity == null) return;
            // Multiple advancements can share one rod. Its ingredients still
            // have to be paid alongside string spent on other card recipes.
            for (Input input : activity.items()) {
                if (!input.reusable() || input.options().size() != 1) continue;
                String item = input.options().getFirst();
                if (item.startsWith("$") || routes.forItem(item).isEmpty()) continue;
                var root = stock.computeIfAbsent(key, Stock::new);
                if (root.inputs.isEmpty()) goals.add(new Root(slot, key));
                var tool = stock.computeIfAbsent(item, Stock::new);
                tool.tools = Math.max(tool.tools, input.count());
                root.inputs.add(tool);
            }
            return;
        }
        if (key.startsWith("!") || key.startsWith("$")) return;
        goals.add(new Root(slot, key));
        var node = stock.computeIfAbsent(key, Stock::new);
        node.target = Math.min(65536, node.target + target.count());
    }

    void split(int slot, String key, DyeOrder.Tail tail) {
        tails.put(new Root(slot, key), tail);
    }

    DyeOrder.@Nullable Tail tail(int slot, String key, int missing) {
        if (tails.isEmpty()) return null;
        var tail = tails.get(new Root(slot, key));
        return tail != null && tail.bulk() + tail.count() == missing ? tail : null;
    }

    void selected(Rule rule, int score) {
        if (rule.action() != Action.CRAFT && rule.action() != Action.CUT && rule.action() != Action.COOK) return;
        Choice old = choices.get(rule.result());
        if (old == null || old.score < score) choices.put(rule.result(), new Choice(rule, score));
    }

    private @Nullable Point nearest(String key) {
        Point best = null;
        for (Point p : view.sources(key)) {
            if (p.action() != Action.COLLECT && p.action() != Action.MINE
                    && p.action() != Action.PICK_UP && p.action() != Action.TAKE) continue;
            if (!view.has(p.tool()) || !p.product(key).equals(key)) continue;
            if (best == null || view.distance(p.pos()) < view.distance(best.pos())) best = p;
        }
        return best;
    }

    // A material already sufficient for each individual tile may never have
    // entered the search queue. Only recover a short, grounded conversion for it.
    private @Nullable Rule recipe(String key) {
        if (dyes.handles(key)) return null;
        Choice picked = choices.get(key);
        if (picked != null) {
            var rule = picked.rule;
            if (!routes.exchange(rule) || accessible(rule.inputs().getFirst())) return rule;
        }
        if (nearest(key) != null) return null;
        for (Rule rule : routes.forItem(key)) {
            if (rule.action() != Action.CRAFT || rule.inputs().size() != 1 || !view.station(rule.station())) continue;
            var input = rule.inputs().getFirst();
            if (input.reusable() || input.options().size() > MAX_TAG || input.options().contains(key)
                    || routes.exchange(rule) && rule.yield() == 1) continue;
            if (accessible(input)) return rule;
        }
        return null;
    }

    private boolean accessible(Input input) {
        return accessible(input, 1);
    }

    private boolean accessible(Input input, int quantity) {
        for (String key : input.options()) {
            quantity -= view.count(key);
            if (quantity <= 0 || nearest(key) != null) return true;
        }
        return false;
    }

    private void spend(Stock parent, String key, int amount, int depth) {
        var node = stock.computeIfAbsent(key, Stock::new);
        if (node.expanding || node == parent || amount <= 0) return;
        if (!parent.inputs.contains(node)) parent.inputs.add(node);
        node.spent = Math.min(65536, node.spent + amount);
        expand(node, depth);
    }

    // A missing workbench costs four boards once, even for several
    // different 3x3 recipes. A carried or placed one costs nothing.
    private void workbench(Stock parent, int depth) {
        String key = "crafting_table";
        if (view.station(key)) return;
        Stock table = stock.computeIfAbsent(key, Stock::new);
        if (table.expanding || table == parent) return;
        if (!parent.inputs.contains(table)) parent.inputs.add(table);
        if (table.station) return;
        table.station = true;
        if (table.recipe == null && nearest(key) == null) {
            for (var rule : routes.forItem(key)) {
                if (rule.action() == Action.CRAFT && rule.station().isEmpty() && rule.inputs().size() == 1) {
                    table.recipe = rule;
                    break;
                }
            }
        }
        expand(table, depth + 1);
    }

    // Expand only the extra batches. Any rounding surplus stays in this
    // recipe's stock for the next edge, including a later flexible input.
    private void expand(Stock node, int depth) {
        int missing = node.need() - view.count(node.key) - node.produced;
        if (missing <= 0 || --budget < 0 || depth >= MAX_DEPTH) return;
        if (node.recipe == null) node.recipe = recipe(node.key);
        Rule rule = node.recipe;
        if (rule == null) return;
        node.expanding = true;
        if (!tails.isEmpty() && node.produced == 0 && rule.inputs().size() == 1) {
            for (var entry : tails.entrySet()) {
                var tail = entry.getValue();
                if (entry.getKey().key.equals(node.key) && tail.bulk() + tail.count() == missing) {
                    charge(node, tail.finish(), tail.count(), depth);
                    missing -= tail.count();
                    break;
                }
            }
        }
        charge(node, rule, Math.ceilDiv(missing, rule.yield()), depth);
        node.expanding = false;
    }

    private void charge(Stock node, Rule rule, int batches, int depth) {
        node.produced += batches * rule.yield();
        if (rule.station().equals("crafting_table")) workbench(node, depth);
        for (Input input : rule.inputs()) {
            if (input.reusable() || input.options().size() > MAX_TAG) continue;
            int n = Math.min(65536, input.count() * batches);
            String plain = plainContainer(rule, input);
            if (!plain.isEmpty()) {
                // A future red bundle cannot be the prerequisite for a
                // future blue one and vice versa. A completed colour can
                // be dyed again, so share the largest outstanding batch.
                for (String key : input.options()) {
                    if (plain.equals(key)) continue;
                    n -= view.count(key);
                    Point point = nearest(key);
                    if (point != null) n -= point.yield();
                    if (n <= 0) break;
                }
                if (n <= 0) continue;
                Stock base = stock.computeIfAbsent(plain, Stock::new);
                if (!node.inputs.contains(base)) node.inputs.add(base);
                base.spent = Math.max(base.spent, n);
                expand(base, depth + 1);
            } else if (input.options().size() == 1) {
                spend(node, input.options().getFirst(), n, depth + 1);
            } else {
                Group group = tags.computeIfAbsent(input.options(), ignored -> new Group());
                if (!group.consumers.contains(node)) group.consumers.add(node);
                group.amount = Math.min(65536, group.amount + n);
            }
        }
    }

    private int free(String key) {
        var node = stock.get(key);
        return node == null ? view.count(key) : Math.max(0,
                Math.max(node.target, view.count(key) + node.produced) - node.spent);
    }

    // A tag may cover several different products. Link all its consumers so
    // every row referring to the same supply gets the same outstanding count.
    private void assign(Group group, String key, int amount, boolean contested) {
        var node = stock.computeIfAbsent(key, Stock::new);
        node.contested |= contested;
        for (Stock parent : group.consumers)
            if (!parent.inputs.contains(node)) parent.inputs.add(node);
        spend(group.consumers.getFirst(), key, amount, 1);
        group.amount -= amount;
    }

    private boolean loop(Group group, String key) {
        Stock item = stock.get(key);
        if (item == null) return false;
        for (Stock parent : group.consumers)
            if (item == parent || item.inputs.contains(parent)) return true;
        return false;
    }

    // A planned batch is not inventory. If the oak objective is out of reach,
    // spruce logs can still cover a chest, and the resulting boards must stay
    // usable. Keep the pooled estimate when there is no local alternative.
    private boolean deferMilestone(Stock item, List<String> keys, Group group) {
        if (item.target <= view.count(item.key) || nearest(item.key) != null) return false;
        Rule rule = item.recipe;
        if (rule != null && view.station(rule.station())) {
            int batches = Math.ceilDiv(item.target - view.count(item.key), rule.yield());
            if (rule.inputs().stream().allMatch(in -> accessible(in, in.count() * (in.reusable() ? 1 : batches))))
                return false;
        }
        for (String key : keys) {
            if (key.equals(item.key) || loop(group, key)) continue;
            Stock other = stock.get(key);
            // Logs already reserved for a wood objective cannot also be
            // offered here as an independent way to make planks.
            if (view.count(key) > (other == null ? 0 : other.spent) || nearest(key) != null) return true;
            Rule via = recipe(key);
            if (via != null && view.station(via.station())
                    && via.inputs().stream().allMatch(in -> accessible(in, in.count()))) return true;
        }
        return false;
    }

    private void allocate(List<String> keys, Group group) {
        var available = new ArrayList<String>();
        boolean contested = group.consumers.size() > 1;
        int milestones = 0;
        for (String key : keys) {
            var node = stock.get(key);
            if (node != null && node.spent > 0) contested = true;
            if (free(key) <= 0 || loop(group, key) || node != null && deferMilestone(node, keys, group)) continue;
            available.add(key);
            if (node != null && node.target > 0) milestones += free(key);
        }
        // Spend required intermediates first. In particular 4 logs -> 3
        // wood costs one extra log but all three outputs can become planks.
        int balance = group.amount - milestones;
        available.sort(Comparator.<String>comparingInt(k -> {
            Stock item = stock.get(k);
            if (item != null && item.target > 0) return 2;
            return item != null && item.spent > 0 && free(k) >= balance ? 1 : 0;
        }).thenComparingInt(this::free).reversed().thenComparing(Comparator.naturalOrder()));
        for (String key : available) {
            int take = Math.min(group.amount, free(key));
            if (take > 0) {
                if (milestones > 0) settled.computeIfAbsent(keys, ignored -> new LinkedHashMap<>())
                        .merge(key, take, Integer::sum);
                assign(group, key, take, contested);
            }
            if (group.amount == 0) return;
        }
        // Credit held conversions across species without reusing the stock
        // already paid for a named demand. Do not unpack a consumer into itself.
        var reserved = new HashMap<String, Integer>();
        stock.forEach((k, node) -> { if (node.spent > 0) reserved.put(k, node.spent); });
        for (var supply : IngredientChoice.conversions(routes, view, keys, reserved, group.amount)) {
            String key = supply.rule().result();
            if (loop(group, key) || supply.inputs().keySet().stream().anyMatch(k -> loop(group, k))) continue;
            Stock node = stock.computeIfAbsent(key, Stock::new);
            if (node.recipe != null && node.recipe != supply.rule()) continue;
            node.recipe = supply.rule();
            assign(group, key, supply.quantity(), contested);
            if (group.amount == 0) return;
        }
        // Choose a reachable alternative, not all tag members. A material
        // already required as a raw input is a useful fallback out of sight.
        String best = null;
        double score = Double.POSITIVE_INFINITY;
        for (String key : keys) {
            if (loop(group, key)) continue;
            var node = stock.get(key);
            Point local = nearest(key);
            double cost = local == null ? Double.POSITIVE_INFINITY : view.distance(local.pos());
            if (node != null && node.spent > 0 && node.recipe == null) cost = Math.min(cost, 1e8);
            Rule rule = local == null ? recipe(key) : null;
            if (rule != null && rule.inputs().size() == 1 && !routes.exchange(rule)) {
                Input in = rule.inputs().getFirst();
                // Making wood from logs only to make planks wastes logs.
                if (in.count() >= rule.yield() && keys.containsAll(in.options())) continue;
                for (String source : in.options()) {
                    Point p = nearest(source);
                    if (p != null) cost = Math.min(cost, 1e5 + view.distance(p.pos()));
                    if (view.has(source)) cost = Math.min(cost, 1e9);
                }
            }
            if (cost < score) { best = key; score = cost; }
        }
        if (best != null) assign(group, best, group.amount, contested);
    }

    private void mark(Stock node, Root root) {
        if (node.owners.contains(root)) return;
        node.owners.add(root);
        for (Stock child : node.inputs) {
            if (child.target > view.count(child.key)) node.blocked = true;
            if (node.contested) child.contested = true;
            mark(child, root);
        }
    }

    private static int amount(Point point, int missing) {
        return point.action() == Action.TAKE || point.action() == Action.PICK_UP
                ? Math.min(missing, point.yield()) : Math.ceilDiv(missing, Math.max(1, point.yield()));
    }

    private static boolean collecting(Action action) {
        return action == Action.COLLECT || action == Action.MINE || action == Action.TAKE || action == Action.PICK_UP;
    }

    private boolean shared(Stock node) {
        return node != null && (node.owners.size() > 1 || node.contested) && !dyes.handles(node.key);
    }

    // Only expose allocations that actually replaced an independent tile's
    // estimate. Optional goals and manual focus retain their own decisions.
    int pooledOwners(String key, int amount) {
        var node = stock.get(key);
        if (!prepared || budget < 0 || !shared(node) || amount != node.need()) return 0;
        int mask = 0;
        for (var root : node.owners) mask |= slotBit(root.slot);
        return mask;
    }

    @Nullable Rule pooledConversion(String key, int amount) {
        if (amount <= view.count(key) || !view.has(key) || pooledOwners(key, amount) == 0) return null;
        Rule rule = stock.get(key).recipe;
        if (rule == null || rule.inputs().size() != 1 || rule.inputs().getFirst().reusable()
                || rule.inputs().getFirst().options().size() != 1) return null;
        return rule;
    }

    void prepare() {
        if (prepared || goals.isEmpty() || goals.size() > LIMIT) return;
        prepared = true;
        for (Root root : goals) {
            Stock node = stock.get(root.key);
            if (root.key.startsWith("^")) {
                for (Stock tool : node.inputs) expand(tool, 0);
            } else expand(node, 0);
        }
        while (!tags.isEmpty() && --budget >= 0) {
            // Narrow groups (e.g. oak logs) have fewer substitutes than
            // arbitrary wood. Finish them before spending flexible materials.
            var keys = tags.keySet().stream().min(Comparator.comparingInt(List::size)).orElseThrow();
            allocate(keys, tags.remove(keys));
        }
        if (budget < 0) return;
        for (Root root : goals) mark(stock.get(root.key), root);
    }

    /** A pooled shortage can have a single emitted move and several consumers.
     * Manual focus skips finish(), so only fill the graph, never change its moves. */
    int relatedSlots(String key) {
        prepare();
        int slots = dyes.relatedSlots(key);
        var node = stock.get(key);
        if (node != null) for (Root root : node.owners) slots |= RunPlanner.slotBit(root.slot);
        return slots;
    }

    // Don't highlight substitutes when a mandatory intermediate and the
    // remaining stock already cover this entire interchangeable slot.
    Map<String, Integer> settled(List<String> keys, int wanted) {
        var paid = settled.get(keys);
        if (budget < 0 || paid == null) return Map.of();
        for (int n : paid.values()) wanted -= n;
        return wanted == 0 ? paid : Map.of();
    }

    Map<String, Integer> finish(Map<Integer, List<Hint>> rows, Map<String, Integer> needs, Comparator<Hint> order) {
        if (budget < 0 || goals.isEmpty() || goals.size() > LIMIT) return needs;
        var result = new LinkedHashMap<>(needs);
        var pending = new LinkedHashMap<String, Stock>();
        for (Stock node : stock.values()) {
            if (!shared(node) || node.owners.isEmpty()) continue;
            if (result.size() < LIMIT || result.containsKey(node.key)) result.put(node.key, node.need());
            if (node.recipe == null && node.need() > view.count(node.key)) pending.put(node.key, node);
        }

        // Replace the old smaller quantities in place. Merely appending a
        // new suggestion leaves the shorter per-tile move ahead in the HUD.
        rows.replaceAll((slot, row) -> {
            var updated = new ArrayList<Hint>();
            for (Hint h : row) {
                Stock node = stock.get(h.product());
                if (node != null && node.owners.contains(new Root(slot, h.target()))) {
                    if (h.action() == Action.CRAFT && node.blocked) continue;
                    if (shared(node) && collecting(h.action()) && node.recipe == null) {
                        int missing = node.need() - view.count(node.key);
                        if (missing <= 0) continue;
                        Point point = RunPlanner.nearestBox(view, node.key, missing);
                        if (point == null) point = nearest(node.key);
                        if (point != null) {
                            h = new Hint(slot, h.target(), point.action(), point.source(), node.key, amount(point, missing),
                                    point.tool(), point.pos(), h.cost(), h.depth());
                            pending.remove(node.key);
                        }
                    }
                }
                updated.add(h);
            }
            updated.sort(order);
            return List.copyOf(updated);
        });

        // Some deficits were invisible to every individual search. Add
        // one move to an affected tile without disturbing a packed objective.
        for (Stock node : pending.values()) {
            var root = node.owners.getLast();
            var row = rows.get(root.slot);
            if (row == null || !row.isEmpty() && row.getFirst().action() == Action.TAKE) continue;
            int missing = node.need() - view.count(node.key);
            var point = RunPlanner.nearestBox(view, node.key, missing);
            if (point == null) point = nearest(node.key);
            if (point == null && (node.owners.size() < 2 || !view.sources(node.key).isEmpty())) continue;
            // An otherwise invisible shortage is a direct board collection,
            // unless a different objective must be made first (e.g. craft
            // the wood objective before spending that wood on planks).
            boolean prerequisite = node.owners.stream().anyMatch(r -> stock.get(r.key).blocked);
            var hint = point == null
                    ? new Hint(root.slot, root.key, Action.FIND, node.key, node.key, missing, "", null, 70, 2)
                    : new Hint(root.slot, root.key, point.action(), point.source(), node.key, amount(point, missing),
                            point.tool(), point.pos(), 0, prerequisite ? 2 : 0);
            var more = new ArrayList<>(row);
            more.add(hint);
            more.sort(order);
            rows.put(root.slot, more.stream().limit(MAX_PER_TILE).toList());
        }
        return Map.copyOf(result);
    }
}
