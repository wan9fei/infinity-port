package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

/**
 * A read-only recipe illustration built on demand from the active card's index.
 * The root is the finished item. Children follow their parent in preorder.
 * Show complete batches even when the player already owns the product.
 */
public record RecipeTree(String root, int quantity, int choice, int choices, List<Node> nodes, boolean truncated) {
    public record Node(String key, int count, int held, int parent, Action action, String station,
                       int yield, int batches, boolean reusable, int alternatives) {}

    public RecipeTree { nodes = List.copyOf(nodes); }

    /** The supplied reason runs in the other direction, from the hovered material to the goal. */
    public static RecipeTree build(Routes book, Map<String, Integer> bag, List<String> path,
                                   List<Integer> counts, int choice) {
        if (path.isEmpty()) throw new IllegalArgumentException("missing item");
        var tree = new Builder(book, bag, path, counts);
        int last = path.size() - 1;
        String root = path.get(last);
        int quantity = Math.max(1, tree.quantity(last));
        tree.visit(new Part(root, quantity, false, 0, last), -1, choice);
        return new RecipeTree(root, quantity, tree.choice, tree.choices, tree.nodes, tree.truncated);
    }

    private record Part(String key, int count, boolean tool, int alternatives, int pathIndex) {}
    private record Candidate(Rule rule, int cost) {}

    private static final class Builder {
        private static final int LIMIT = 96, DEPTH = 12;
        private final Routes book;
        private final RunPlanner.View view;
        private final List<String> path;
        private final List<Integer> counts;
        private final List<Node> nodes = new ArrayList<>();
        private final Set<String> ancestors = new HashSet<>();
        private int choice, choices = 1, budget = 16_384;
        private boolean truncated;

        Builder(Routes book, Map<String, Integer> bag, List<String> path, List<Integer> counts) {
            this.book = book;
            view = new RunPlanner.View(bag, Map.of(), Map.of(), BlockPos.ZERO);
            this.path = path;
            this.counts = counts;
        }

        int quantity(int index) {
            return index >= 0 && index < counts.size() ? Math.max(0, counts.get(index)) : 0;
        }

        private int amount(Input input, int batches) {
            long total = (long) input.count() * (input.reusable() ? 1 : batches);
            if (total > Integer.MAX_VALUE) truncated = true;
            return (int) Math.min(total, Integer.MAX_VALUE);
        }

        void visit(Part part, int parent, int selected) {
            visit(part, parent, selected, null);
        }

        private void visit(Part part, int parent, int selected, @Nullable Rule fixed) {
            if (nodes.size() >= LIMIT || !ancestors.add(part.key)) { truncated = true; return; }
            int here = nodes.size();
            int previous = part.pathIndex - 1;
            String via = previous >= 0 ? path.get(previous) : "";
            var candidates = fixed == null ? recipes(part.key, part.count, via, parent < 0)
                    : List.of(new Candidate(fixed, 0));
            int index = 0;
            if (parent < 0 && via.isEmpty() && !candidates.isEmpty()) {
                var dye = candidates.size() > 1 ? DyeOrder.choose(book, view, book.forItem(part.key), part.count) : null;
                var tail = dye == null ? null : dye.tail();
                choices = candidates.size();
                if (tail != null) choices++;
                choice = Math.floorMod(selected, choices);
                if (tail != null && choice == 0) {
                    // Group two real batches without presenting a fictitious crafting recipe.
                    nodes.add(new Node(part.key, part.count, view.count(part.key), -1,
                            Action.PREPARE, "", 0, 0, false, 0));
                    ancestors.remove(part.key);
                    visit(new Part(part.key, tail.bulk(), false, 0, -1), here, 0, dye.recipe());
                    visit(new Part(part.key, tail.count(), false, 0, -1), here, 0, tail.finish());
                    return;
                }
                index = tail == null ? choice : choice - 1;
                if (dye != null) candidates.sort(Comparator.comparing(c -> c.rule != dye.recipe()));
            }
            Rule rule = candidates.isEmpty() ? null : candidates.get(index).rule;
            int batches = rule == null ? 0 : batches(rule, part.count);
            // A tool used to mine a block or an indirect prerequisite is not
            // a crafting recipe. Retain the reason without inventing a yield.
            Action action = rule != null ? rule.action() : part.key.startsWith("^") ? Action.PROGRESS
                    : via.isEmpty() ? Action.FIND : Action.PREPARE;
            nodes.add(new Node(part.key, part.count, view.count(part.key), parent, action,
                    rule == null ? "" : rule.station(), rule == null ? 0 : rule.yield(),
                    batches, part.tool, part.alternatives));

            if (ancestors.size() > DEPTH) {
                if (rule != null || previous >= 0) truncated = true;
            } else {
                var children = new ArrayList<Part>();
                if (rule != null) for (Input input : rule.inputs()) {
                    if (seed(input, rule)) {
                        children.add(new Part(part.key, input.count(), true, 0, -1));
                        continue;
                    }
                    boolean follow = !via.isEmpty() && accepts(input, via);
                    branch(children, input, amount(input, batches), follow ? previous : -1);
                    if (follow) via = "";
                }
                if (!via.isEmpty()) {
                    boolean tool = via.startsWith("$") || STATIONS.contains(via) || via.equals(book.harvestTool(part.key));
                    children.add(new Part(via, Math.max(1, quantity(previous)), tool, 0, previous));
                }
                // Keep the explicitly requested branch even if another branch is exceptionally large.
                children.sort(Comparator.comparingInt(p -> p.pathIndex < 0 ? 1 : 0));
                for (Part child : children) {
                    if (nodes.size() >= LIMIT) { truncated = true; break; }
                    if (child.tool && child.key.equals(part.key)) {
                        // A template or flower starts a replication recipe.
                        // Keep exactly one seed and never recurse back into it.
                        nodes.add(new Node(child.key, child.count, view.count(child.key), here,
                                Action.FIND, "", 0, 0, true, 0));
                    } else visit(child, here, 0);
                }
            }
            ancestors.remove(part.key);
        }

        private static boolean seed(Input input, Rule rule) {
            return input.options().size() == 1 && input.options().getFirst().equals(rule.result())
                    && (input.reusable() || rule.yield() > input.count());
        }

        private static int batches(Rule rule, int wanted) {
            for (var in : rule.inputs()) if (!in.reusable() && seed(in, rule)) {
                // Template duplication takes one, returns two, then reuses
                // one output as the seed of the next craft.
                return Math.max(1, Math.ceilDiv(wanted - in.count(), rule.yield() - in.count()));
            }
            return Math.ceilDiv(wanted, rule.yield());
        }

        private static boolean accepts(Input input, String key) {
            if (input.options().contains(key)) return true;
            if (key.equals("$planks")) return input.options().stream().anyMatch(k -> k.endsWith("_planks"));
            if (key.equals("$log")) return input.options().stream().anyMatch(k -> k.endsWith("_log") || k.endsWith("_stem"));
            return false;
        }

        private List<Candidate> recipes(String key, int wanted, String via, boolean root) {
            if (key.startsWith("^")) {
                var task = book.activity(key, view);
                if (task == null) return List.of();
                var ingredients = new ArrayList<>(task.items());
                if (!task.brew().isEmpty()) ingredients.add(Input.one(task.brew()));
                if (ingredients.isEmpty() || ingredients.size() > 32) return List.of();
                return List.of(new Candidate(new Rule(key, 1, Action.PROGRESS, ingredients, "", 0), 0));
            }
            var candidates = new ArrayList<Candidate>();
            var rules = book.forItem(key);
            for (Rule rule : rules) {
                if (budget-- <= 0 || candidates.size() >= 64) { truncated = true; break; }
                if (rule.inputs().size() > 32) { truncated = true; continue; }
                boolean matches = via.isEmpty() || via.equals(rule.station());
                boolean held = false, possible = true;
                int cost = Math.clamp(rule.penalty(), 0, 1000) + (view.station(rule.station()) ? 0 : 4);
                int batches = batches(rule, wanted);
                for (Input input : rule.inputs()) {
                    if ((budget -= input.options().size()) < 0 || input.options().size() > 96) {
                        truncated = true;
                        possible = false;
                        break;
                    }
                    if (seed(input, rule)) continue;
                    matches |= accepts(input, via);
                    long available = 0;
                    boolean usable = false;
                    for (String option : input.options()) if (!ancestors.contains(option)) {
                        usable = true;
                        available += view.count(option);
                    }
                    if (!usable) { possible = false; break; }
                    held |= available > 0;
                    long need = (long) input.count() * (input.reusable() ? 1 : batches);
                    cost += available >= need ? 0 : available > 0 ? 15 : 30;
                    // Prefer a base item over a chain of colour substitutions.
                    if (input.options().size() > 1 && available == 0 && !input.reusable()
                            && rule.inputs().stream().anyMatch(i -> i.options().getFirst().endsWith("_dye"))) {
                        // Recolouring blue wool to white wool must not imply
                        // recolouring green wool to blue and so on.
                        if (via.isEmpty() && input.options().stream().anyMatch(ancestors::contains)
                                && !input.options().contains("bundle") && !input.options().contains("shulker_box")) {
                            possible = false;
                            break;
                        }
                        cost += 40;
                    }
                }
                if (!possible || !matches) continue;
                // Keep manual alternatives at the root. In a deeper branch don't
                // suggest packing and unpacking absent materials or recycling gear.
                if (via.isEmpty() && !held) {
                    Input first = rule.inputs().getFirst();
                    String source = first.options().getFirst();
                    if (book.exchange(rule) && rule.yield() > first.count() || rule.action() == Action.SCRAPE
                            || rule.action() == Action.USE && key.equals("dirt")
                            || rule.action() == Action.COOK && (rule.penalty() >= 70 || source.endsWith("_ore"))) {
                        if (!root) continue;
                        cost += 100;
                    }
                    if (book.exchange(rule) && source.endsWith("_nugget")) cost += 50;
                }
                candidates.add(new Candidate(rule, cost));
            }
            candidates.sort(Comparator.comparingInt(Candidate::cost));
            if (!root && via.isEmpty() && candidates.size() > 1) {
                var order = DyeOrder.choose(book, view, rules, wanted);
                if (order != null) candidates.sort(Comparator.comparing(c -> c.rule != order.recipe()));
            }
            return candidates;
        }

        // Show one concrete selection for a tag. If stock spans several species,
        // apportion the slot in the same order as the planner. Preserve a pinned
        // material's share before allocating the other alternatives.
        private void branch(List<Part> parts, Input input, int needed, int previous) {
            List<String> keys = input.options();
            if (keys.size() == 1) {
                parts.add(new Part(keys.getFirst(), needed, input.reusable(), 0, previous));
                return;
            }
            var options = new ArrayList<String>();
            for (String key : keys) if (!ancestors.contains(key)) options.add(key);
            if (options.isEmpty()) return;
            int alternatives = options.size() - 1;
            String pinned = previous < 0 ? "" : path.get(previous);
            // A generic category is an alias, not an extra tag member.
            if (!options.contains(pinned)) pinned = "";
            int left = needed;
            int start = parts.size();
            if (!pinned.isEmpty()) {
                int n = quantity(previous);
                if (n <= 0 || n >= needed || options.size() == 1) n = needed;
                parts.add(new Part(pinned, n, input.reusable(), alternatives, previous));
                if ((left -= n) == 0) return;
                options.remove(pinned);
            }
            for (String key : IngredientChoice.ordered(options, view, Map.of())) {
                int n = Math.min(left, view.count(key));
                parts.add(new Part(key, n, input.reusable(), alternatives, -1));
                if ((left -= n) == 0) return;
            }
            if (!input.reusable() && left < 1_000_000 && options.size() <= 24 && !view.bag().isEmpty()) {
                for (var supply : IngredientChoice.conversions(book, view, options, Map.of(), left)) {
                    if (supply.inputs().keySet().stream().anyMatch(ancestors::contains)) continue;
                    String key = supply.rule().result();
                    int n = supply.quantity();
                    merge(parts, start, key, n, false, alternatives);
                    if ((left -= n) == 0) return;
                }
            }
            String key = parts.size() == start ? options.getFirst() : parts.getLast().key;
            merge(parts, start, key, left, input.reusable(), alternatives);
        }

        private void merge(List<Part> parts, int start, String key, int n, boolean tool, int alternatives) {
            for (int i = start; i < parts.size(); i++) {
                Part old = parts.get(i);
                if (old.key.equals(key)) {
                    parts.set(i, new Part(key, old.count + n, tool, alternatives, old.pathIndex));
                    return;
                }
            }
            parts.add(new Part(key, n, tool, alternatives, -1));
        }
    }
}
