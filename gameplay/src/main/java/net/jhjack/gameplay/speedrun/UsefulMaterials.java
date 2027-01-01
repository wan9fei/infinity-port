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
import org.jspecify.annotations.Nullable;

/**
 * The guide plans one move, but players also need to know what to keep for other tiles.
 * Trace one promising recipe per material from the existing search, not every plausible
 * detour (an iron nugget must not light up every piece of smeltable equipment).
 */
final class UsefulMaterials {
    private static final int MAX_KEYS = 384, MAX_TRACE = 48;
    private record Choice(Rule rule, int missing, int score) {}
    private final Routes routes;
    private final View view;
    private final SharedDyes dyes;
    final SharedRecipes board;
    private final Map<String, Choice> choices = new HashMap<>();
    private final Map<Rule, Choice> explored = new IdentityHashMap<>();
    private final Map<Rule, String> preparedVariants = new IdentityHashMap<>();
    private final Map<Rule, DyeOrder.Tail> tails = new IdentityHashMap<>();
    private final Set<String> pooled = new HashSet<>();
    private final Set<String> path = new HashSet<>();
    private final Set<String> traced = new HashSet<>();
    private final Map<String, Integer> tile = new LinkedHashMap<>();
    private final Map<String, Integer> direct = new LinkedHashMap<>();
    private final Map<String, Integer> dyeContainers = new LinkedHashMap<>();
    private final Map<String, Integer> supplies = new LinkedHashMap<>();
    private final Map<Rule, Integer> demand = new IdentityHashMap<>();
    private final Map<List<String>, Integer> alternatives = new LinkedHashMap<>();
    private final Map<String, Integer> shared = new HashMap<>();
    private boolean needsFuel;
    private boolean silkRequired;
    private boolean brewingFuel;
    boolean inventoryMode;
    // Several targets can share one enchanted pick. Remember the products
    // charged to its book across tiles, but not across inventory snapshots.
    private final Set<String> silkProducts = new HashSet<>();
    private final Set<String> reusable = new HashSet<>();
    private final Set<String> gardenSupplies = new HashSet<>();

    UsefulMaterials(Routes routes, View view) {
        this.routes = routes;
        this.view = view;
        this.dyes = new SharedDyes(routes, view);
        this.board = new SharedRecipes(routes, view, dyes);
    }

    void begin() {
        silkRequired = false;
        preparedVariants.clear();
        tails.clear();
        choices.clear();
        explored.clear();
        pooled.clear();
        path.clear();
        traced.clear();
        tile.clear();
    }

    void requireSilk() { silkRequired = true; }

    void split(int slot, Rule shape, DyeOrder.Tail tail) {
        tails.put(shape, tail);
        board.split(slot, shape.result(), tail);
    }

    void recordRecipes(Map<String, Rule> selected) {
        choices.forEach((key, choice) -> selected.put(key, choice.rule));
    }

    // One plant and one application at a time. Keep the first seed,
    // but don't add it again to the recipe's total potato requirement.
    void keep(String key) {
        gardenSupplies.add(key);
    }

    // RunPlanner already bounds the search. Keep every visited recipe eligible,
    // including a ready craft at the last depth after the final pickup.
    void recipe(Rule rule, int missing, boolean ready, boolean material, boolean local) {
        int score = (ready ? 256 : 0) + (material ? 128 : 0) + (local ? 64 : 0)
                + (view.station(rule.station()) ? 16 : 0) - rule.penalty();
        // A player carrying poppies already owns part of a pink dye recipe.
        // Credit one direct conversion, even when the other colour is missing.
        if (inventoryMode && !ready && !material && rule.result().endsWith("_dye")) {
            for (var input : rule.inputs()) {
                if (input.options().size() != 1 || !input.options().getFirst().endsWith("_dye")) continue;
                if (!IngredientChoice.conversions(routes, view, input.options(), Map.of(), input.count()).isEmpty())
                    score += 40;
            }
        }
        if (!ready && rule.action() == Action.BREW && rule.inputs().size() >= 2) {
            // A single blaze powder reserved for fuel cannot also be the
            // reagent. Keep a matching potion ahead of starting a new base.
            if (rule.inputs().getFirst().options().stream().anyMatch(view::has)) score += 32;
            if (rule.inputs().get(1).options().contains("blaze_powder") && view.count("blaze_powder") == 1)
                score -= 96;
        }
        // A different ingredient may now be the next step of a nested
        // recipe. Prefer recolouring a complete set of finished items over
        // rebuilding them from scratch just because raw materials are nearby.
        if (!ready && material && recolour(rule)) {
            for (Input input : rule.inputs()) {
                if (input.options().size() < 2) continue;
                int left = Math.ceilDiv(missing, rule.yield()) * input.count();
                for (String item : input.options()) left -= view.count(item);
                if (left <= 0) score += 96;
            }
        }
        // A full batch from a single accessible ingredient beats a partial
        // alternative. E.g. 8 logs can make all 64 sticks, two bamboo cannot.
        if (rule.action() == Action.CRAFT && rule.inputs().size() == 1) {
            var input = rule.inputs().getFirst();
            int left = Math.ceilDiv(missing, rule.yield()) * input.count();
            for (String key : input.options()) left -= view.count(key);
            if (left <= 0) score += 1024;
            else if (input.options().size() > 1) {
                for (var source : IngredientChoice.conversions(routes, view, input.options(), Map.of(), left))
                    left -= source.quantity();
                if (left == 0) score += 512;
            }
        }
        var choice = new Choice(rule, missing, score);
        explored.put(rule, choice);
        Choice old = choices.get(rule.result());
        if (old == null || old.score < score) choices.put(rule.result(), choice);
    }

    // The first actionable step resolves ties in the same direction as the HUD.
    // Follow only the recipe which asked for that step, not all ways to make
    // the same dye, plank or other intermediate.
    void prefer(Rule rule) {
        var selected = explored.get(rule);
        if (selected != null) choices.put(rule.result(), selected);
    }

    void prefer(Rule rule, @Nullable Rule child) {
        prefer(rule);
        // Flexible slots normally pool single-input conversions across
        // targets. A selected multi-input craft needs its own recipe tree.
        if (child != null && child.inputs().size() > 1)
            preparedVariants.put(rule, child.result());
    }

    void finish(Goal goal, @Nullable Hint hint) {
        if (goal.slot() > 0 && goal.remaining() >= goal.targets().size()) {
            for (Target target : goal.targets()) board.goal(goal.slot(), target);
            for (var choice : choices.values()) board.selected(choice.rule, choice.score);
        }
        for (Target target : goal.targets()) {
            String key = target.item();
            if (key.startsWith("^")) {
                Activity task = routes.activity(key, view);
                if (task != null) {
                    for (Input input : task.items()) {
                        // A multi-option slot may already have committed to
                        // a specific recipe (e.g. 4 arrows, flint + stick + feather).
                        // Trace its materials instead of marking all alternatives.
                        if (input.options().size() > 1 && input.options().stream().noneMatch(view::has)
                                && hint != null && hint.action() == Action.CRAFT
                                && input.options().contains(hint.product()))
                            input(Input.one(hint.product()), 1, 0);
                        else input(input, 1, 0);
                    }
                    if (!task.brew().isEmpty()) {
                        // The event requires brewing again even if an identical
                        // finished potion is already in the runner's inventory.
                        trace(task.brew(), view.count(task.brew()) + 1, 0);
                    }
                }
            } else if (!key.startsWith("!")) {
                add(direct, key, target.count(), false);
                dyes.start(goal, target);
                trace(key, target.count(), 0);
                dyes.end();
            }
        }
        if (silkRequired) {
            tool(SILK_BOOK);
            if (!view.has(SILK_BOOK) && !silkProducts.contains(SILK_BOOK)) trace(SILK_BOOK, 1, 0);
        }
        // The menu includes mutually exclusive actions. Only the next action
        // may supplement the chosen tree (e.g. building a missing stonecutter).
        if (hint != null) {
            if (!hint.station().isEmpty() && !view.blocks().containsKey(hint.station()))
                tool(hint.station());
            if (!pooled.contains(hint.product()) && !(silkRequired && silkProducts.contains(hint.product()))
                    && (hint.action() == Action.CRAFT
                    || hint.action() == Action.COOK || hint.action() == Action.CUT))
                trace(hint.product(), view.count(hint.product()) + hint.count(), 0);
        }
        tile.forEach((key, n) -> add(supplies, key, n, reusable.contains(key)));
    }

    Map<String, Integer> totals() {
        return totals(ignored -> {});
    }

    // When one rose bush covers both cards, keep the already validated
    // rose-bush recipe ahead of any competing single-poppy action.
    List<Hint> preferMarkedDyes(List<Hint> row, Map<String, Integer> needs) {
        if (row.size() < 2) return row;
        for (var hint : row) {
            if (hint.action() != Action.CRAFT || needs.containsKey(hint.subject())
                    || !dyes.handles(hint.product())) continue;
            if (row.stream().anyMatch(other -> other.action() == Action.CRAFT && other.target().equals(hint.target())
                    && other.product().equals(hint.product()) && needs.containsKey(other.subject())))
                row = row.stream().filter(other -> other != hint).toList();
        }
        return row;
    }

    Map<String, Integer> totals(java.util.function.Consumer<Hint> supplement) {
        var result = new LinkedHashMap<>(direct);
        dyeContainers.forEach((key, n) -> add(result, key, n, true));
        supplies.forEach((key, n) -> add(result, key, n, reusable.contains(key)));
        // Share one stand charge, separately from powder spent as reagent.
        if (brewingFuel) add(result, "blaze_powder", 1, false);
        for (String key : gardenSupplies) add(result, key, 1, true);
        // Cover named materials before flexible slots, e.g. reserve the
        // birch logs for birch doors before spending wood on sticks.
        var pending = new LinkedHashMap<>(alternatives);
        for (var entry : shared.entrySet()) {
            String key = entry.getKey();
            if (dyes.handles(key)) continue;
            int total = Math.max(0, result.getOrDefault(key, 0) - view.count(key));
            if (total > entry.getValue()) allocateShared(result, pending, key, total, entry.getValue());
        }
        dyes.resolve(result, supplement, inventoryMode);
        // If an alternative is itself a named demand (oak planks for
        // doors), reserve its ingredients before the flexible planks slot.
        // The relative sizes of the two tags do not imply dependency order.
        var slots = new java.util.ArrayList<>(pending.keySet());
        slots.sort(java.util.Comparator.<List<String>, Boolean>comparing(keys -> keys.stream().anyMatch(result::containsKey))
                .thenComparingInt(List::size));
        for (var keys : slots) creditAlternatives(result, keys, pending.get(keys));
        if (needsFuel) {
            // Burnable furniture, clothes and tools are not a shopping list.
            for (String fuel : List.of("coal", "charcoal", "coal_block", "dried_kelp_block")) {
                if (IngredientChoice.available(view, result, fuel) > 0) {
                    add(result, fuel, 1, true);
                    break;
                }
            }
        }
        return Map.copyOf(result);
    }

    // Each independent goal can see the same stack. Only cover the part
    // still missing after the selected routes and their spare batch output.
    private void allocateShared(Map<String, Integer> result, Map<List<String>, Integer> pending,
                                String key, int required, int covered) {
        // A block already in the bag is quicker than smelting more ore.
        // Prefer workstations actually present over a missing blast furnace.
        for (Rule rule : routes.exchanges(key)) {
            var input = rule.inputs().getFirst();
            String source = input.options().getFirst();
            int amount = (Math.ceilDiv(required, rule.yield()) - Math.ceilDiv(covered, rule.yield())) * input.count();
            if (amount > 0 && view.station(rule.station()) && IngredientChoice.available(view, result, source) >= amount) {
                add(result, source, amount, false);
                if (!view.blocks().containsKey(rule.station())) add(result, rule.station(), 1, true);
                return;
            }
        }
        for (Rule rule : routes.forItem(key)) {
            if (rule.inputs().size() != 1 || rule.action() != Action.CRAFT && rule.action() != Action.COOK
                    || !view.station(rule.station()) || routes.exchange(rule)) continue;
            Input input = rule.inputs().getFirst();
            if (input.reusable()) continue;
            int batches = Math.ceilDiv(required, rule.yield()) - Math.ceilDiv(covered, rule.yield());
            if (batches <= 0) continue;
            int amount = batches * input.count();
            if (input.options().size() > 1) {
                pending.merge(input.options(), amount, Integer::sum);
                if (!view.blocks().containsKey(rule.station())) add(result, rule.station(), 1, true);
                if (rule.action() == Action.COOK) needsFuel = true;
                return;
            }
            for (String source : input.options()) {
                if (IngredientChoice.available(view, result, source) < amount) continue;
                add(result, source, amount, false);
                if (!view.blocks().containsKey(rule.station())) add(result, rule.station(), 1, true);
                if (rule.action() == Action.COOK) needsFuel = true;
                return;
            }
        }
    }

    private static void add(Map<String, Integer> to, String key, int amount, boolean shared) {
        if (amount <= 0 || key.isEmpty() || key.startsWith("!") || key.startsWith("^")
                || key.equals("$xp") || key.equals("$fresh") || key.equals("$plain")) return;
        if (to.size() >= MAX_KEYS && !to.containsKey(key)) return;
        to.merge(key, Math.min(amount, 65536), shared ? Math::max : (a,b) -> Math.min(65536, a+b));
    }

    private void tool(String key) {
        if (key.isEmpty()) return;
        if (key.equals("$fuel")) {
            needsFuel = true;
            return;
        }
        reusable.add(key);
        add(tile, key, 1, true);
    }

    private void trace(String key, int wanted, int depth) {
        if (depth > RunPlanner.MAX_DEPTH || traced.size() >= MAX_TRACE || !traced.add(key)) return;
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
        for (Input input : rule.inputs()) {
            if (input.options().size() == 1 && path.contains(input.options().getFirst())) return;
        }
        // One copper block unpacks to nine ingots. Credit the same batch toward
        // both a pick and a hoe, even if they belong to different active tiles.
        int missing = Math.min(next.missing, Math.max(0, wanted - view.count(key)));
        if (missing == 0) return;
        if (rule.inputs().size() == 1) shared.merge(key, missing, Integer::sum);
        int batches = missing;
        if (rule.yield() > 1) {
            int previous = demand.getOrDefault(rule, 0);
            int total = previous + missing;
            demand.put(rule, total);
            batches = Math.ceilDiv(total, rule.yield()) - Math.ceilDiv(previous, rule.yield());
            if (batches == 0) return;
        }
        if (!view.blocks().containsKey(rule.station())) tool(rule.station());
        if (rule.action() == Action.COOK && !rule.station().equals("campfire")
                && rule.inputs().getFirst().options().stream().anyMatch(view::has)) tool("$fuel");
        if (key.equals(SILK_BOOK) || path.contains(SILK_BOOK)) silkProducts.add(key);
        path.add(key);
        dyes.trace(rule, batches);
        var tail = tails.get(rule);
        if (tail != null && missing == tail.bulk()) {
            dyes.trace(tail.finish(), tail.count());
            for (var in : tail.finish().inputs()) input(in, tail.count(), depth);
        }
        String variant = preparedVariants.get(rule);
        for (Input in : rule.inputs()) {
            String plain = plainContainer(rule, in);
            if (!plain.isEmpty()) {
                container(plain, in, batches, depth);
            } else if (rule.action() == Action.BREW && in.reusable() && in.options().contains("blaze_powder")) {
                brewingFuel = true;
            } else if (in == rule.inputs().getFirst() && MudSoil.applies(rule)) {
                // Keep the chosen allocation after the last gravel pickup,
                // when this tile no longer supplies the current HUD hint.
                var soil = MudSoil.plan(routes, view, batches);
                if (soil.coarse() > 0) input(Input.one("coarse_dirt"), soil.coarse(), depth);
                if (soil.dirt() > 0) input(Input.one("dirt"), soil.dirt(), depth);
            } else if (variant != null && in.options().size() > 1 && in.options().contains(variant)
                    && !in.reusable()) {
                int total = in.count() * batches, left = total;
                for (String item : in.options()) left -= view.count(item);
                if (left > 0) {
                    add(tile, variant, left, false);
                    trace(variant, view.count(variant) + left, depth + 1);
                }
                if (left < total) input(new Input(in.options(), 1, false), total - Math.max(0, left), depth);
            } else input(in, batches, depth);
        }
        path.remove(key);
    }

    // After a colour scores, the very same container can be dyed again.
    // Merge per-colour quotas by maximum, while paying each dye separately.
    private void container(String plain, Input input, int batches, int depth) {
        int left = input.count() * batches;
        for (String key : IngredientChoice.ordered(input.options(), view, Map.of())) {
            int used = Math.min(left, view.count(key));
            add(dyeContainers, key, used, true);
            if ((left -= used) == 0) return;
        }
        Choice base = choices.get(plain);
        boolean ready = base != null && view.station(base.rule.station()) && stocked(view, base.rule, left);
        for (String key : input.options()) {
            if (!ready || key.equals(plain)) add(dyeContainers, key, view.count(key) + left, true);
        }
        trace(plain, view.count(plain) + left, depth + 1);
    }

    private void input(Input input, int batches, int depth) {
        var keys = input.options();
        int wanted = Math.min(65536, input.count() * (input.reusable() ? 1 : batches));
        if (keys.size() == 1) {
            String key = keys.getFirst();
            if (input.reusable()) tool(key);
            else add(tile, key, wanted, false);
            if (wanted > view.count(key)) trace(key, wanted, depth + 1);
            else if (!input.reusable()) shared.putIfAbsent(key, 0);
            return;
        }
        pooled.addAll(keys);
        alternatives.merge(keys, wanted, input.reusable() ? Math::max : (a, b) -> Math.min(65536, a + b));
    }

    // Each colour is a substitute for the missing part, not an independent batch.
    // At 1 white + 4 blue of 6 wool, the white threshold is 2 and blue is 5.
    // Pool the requirements first, so a second tile cannot spend that same wool.
    private void creditAlternatives(Map<String, Integer> result, List<String> keys, int missing) {
        var settled = board.settled(keys, missing);
        if (!settled.isEmpty()) {
            settled.forEach((key, count) -> add(result, key, count, false));
            return;
        }
        var held = IngredientChoice.ordered(keys, view, result);
        if (!held.isEmpty() && IngredientChoice.available(view, result, held.getFirst()) < missing) {
            int total = 0;
            for (String key : held) total += IngredientChoice.available(view, result, key);
            if (total < missing) {
                var made = IngredientChoice.conversions(routes, view, keys, result, missing);
                if (made.size() == 1 && made.getFirst().quantity() == missing && made.getFirst().inputs().size() == 1) {
                    made.getFirst().inputs().forEach((key, n) -> add(result, key, n, false));
                    return;
                }
            }
        }
        for (String key : held) {
            int used = Math.min(missing, IngredientChoice.available(view, result, key));
            add(result, key, used, false);
            missing -= used;
            if (missing == 0) return;
        }
        for (var supply : IngredientChoice.conversions(routes, view, keys, result, missing)) {
            supply.inputs().forEach((key, n) -> add(result, key, n, false));
            missing -= supply.quantity();
            if (missing == 0) return;
        }
        for (String key : keys) {
            if (keys.size() > 24 && !view.has(key) && view.sources(key).isEmpty()) continue;
            add(result, key, missing, false);
        }
    }
}
