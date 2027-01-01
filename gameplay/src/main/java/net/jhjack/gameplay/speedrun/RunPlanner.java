package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Pure backwards search over one immutable observation. Edge costs are positive. A cheaper
 * visit dominates a more expensive visit to the same material (including dye/storage cycles).
 * We recommend just the next move and re-evaluate on pickup, tool changes and card progress.
 */
public final class RunPlanner {
    public static final int MAX_DEPTH = 10, MAX_VISITS = 160, MAX_QUEUE = 360;
    public static final int MAX_PER_TILE = 6;
    static final int SAMPLE_LIMIT = 8;
    private static final int FURNACE_PRIORITY = 700, SEARCH_PRIORITY = 1300;
    public record Target(String item, int count) {}
    public record Goal(int slot, String title, String icon, List<Target> targets, int remaining,
                       SpeedWire.Preview preview) {
        public Goal { targets = List.copyOf(targets); }
        public Goal(int slot, String title, String icon, List<Target> targets, int remaining) {
            this(slot, title, icon, targets, remaining, targets.size() <= 1 ? SpeedWire.Preview.ITEM
                    : remaining == 1 ? SpeedWire.Preview.STACK : SpeedWire.Preview.GRID);
        }

        /** When one component is complete, resume the remaining choices on the same tile. */
        Goal child(String item) {
            if (item.isEmpty()) return this;
            for (var target : targets)
                if (target.item().equals(item)) return new Goal(slot, title, icon, List.of(target), 1);
            return this;
        }
    }
    // Visible supply is an estimate for ranking only. Zero means unmeasured.
    public record Point(BlockPos pos, String source, Action action, String tool, int yield, String contents, int visible) {
        public Point(BlockPos pos, String source, Action action, String tool, int yield, String contents) {
            this(pos, source, action, tool, yield, contents, 0);
        }
        public Point(BlockPos pos, String source, Action action, String tool, int yield) {
            this(pos, source, action, tool, yield, "");
        }
        String product(String requested) { return contents.isEmpty() ? requested : contents; }
        boolean boxed(String key) {
            return action == Action.TAKE && tool.isEmpty() && source.endsWith("shulker_box")
                    && !key.startsWith("$") && product(key).equals(key);
        }
    }
    public record Material(String source, String tool) {}
    public record View(Map<String, Integer> bag, Map<String, List<Point>> nearby,
                       Map<String, BlockPos> blocks, BlockPos origin, Map<String, List<Material>> terrain,
                       boolean mobDrops, Vec3 position, Map<String, Integer> shearSites) {
        public View(Map<String, Integer> bag, Map<String, List<Point>> nearby, Map<String, BlockPos> blocks,
                    BlockPos origin, Map<String, List<Material>> terrain, boolean mobDrops, Vec3 position) {
            this(bag, nearby, blocks, origin, terrain, mobDrops, position, Map.of());
        }
        public View(Map<String, Integer> bag, Map<String, List<Point>> nearby, Map<String, BlockPos> blocks,
                    BlockPos origin, Map<String, List<Material>> terrain, boolean mobDrops) {
            this(bag, nearby, blocks, origin, terrain, mobDrops,
                    new Vec3(origin.getX() + .5, origin.getY() + .5, origin.getZ() + .5));
        }
        public View(Map<String, Integer> bag, Map<String, List<Point>> nearby, Map<String, BlockPos> blocks,
                    BlockPos origin, Map<String, List<Material>> terrain) {
            this(bag, nearby, blocks, origin, terrain, true);
        }
        public View(Map<String, Integer> bag, Map<String, List<Point>> nearby, Map<String, BlockPos> blocks, BlockPos origin) {
            this(bag, nearby, blocks, origin, Map.of());
        }
        int count(String key) { return bag.getOrDefault(key, 0); }
        boolean has(String key) { return key.isEmpty() || count(key) > 0; }
        boolean station(String key) { return has(key) || blocks.containsKey(key); }
        @Nullable BlockPos stationPos(String key) { return has(key) ? null : blocks.get(key); }
        int shearable(String key) { return blocks.containsKey(key) ? shearSites.getOrDefault(key, 1) : 0; }
        List<Point> sources(String item) { return nearby.getOrDefault(item, List.of()); }
        double distance(BlockPos pos) {
            return pos == null ? 0 : position.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        }
    }
    public record Hint(int slot, String target, Action action, String subject, String product, int count,
                       String station, @Nullable BlockPos pos, int cost, int depth, boolean finishesRecipe) {
        public Hint(int slot, String target, Action action, String subject, String product, int count,
                    String station, @Nullable BlockPos pos, int cost, int depth) {
            this(slot, target, action, subject, product, count, station, pos, cost, depth, false);
        }
    }
    public record Plan(List<Hint> choices, int visits) {
        public @Nullable Hint best() { return choices.isEmpty() ? null : choices.getFirst(); }
    }
    private record Demand(String key, int required, String target, int cost, int depth, boolean dyed,
                          @Nullable Rule parent, int parentBatches, @Nullable Target batch, int delay) {
        Demand(String key, int required, String target, int cost, int depth) {
            this(key, required, target, cost, depth, false, null, 0, null, 0);
        }

        // Carry the entire batch across every crafting and cutting step.
        @Nullable Target through(@Nullable Rule recipe) {
            return recipe != null && (recipe.action() == Action.CRAFT || recipe.action() == Action.CUT) ? batch : null;
        }

        int after(@Nullable Rule recipe, int batches) {
            return recipe == null ? delay : Math.min(60, delay + recipe.seconds(batches));
        }
    }
    private record Move(Action action, String subject, String product) {
        Move(Hint hint) { this(hint.action, hint.subject, hint.product); }
    }
    private record Candidate(Hint hint, @Nullable Rule recipe, @Nullable Rule parent) {}

    private final Routes routes;
    private final View view;
    private final View available;
    private final Map<Demand, CraftStock.Part> covered = new java.util.IdentityHashMap<>();
    private int stockBudget;
    private final UsefulMaterials materials;
    private final Comparator<Hint> order;
    private final Map<Move, Candidate> hints = new LinkedHashMap<>();
    // The search map is reused for every tile. Keep the emitted recipes
    // until board reconciliation and manual selection have picked a step.
    private final Map<Hint, Rule> emitted = new java.util.IdentityHashMap<>();
    private final PriorityQueue<Demand> queue = new PriorityQueue<>(Comparator.comparingInt(Demand::cost)
            .thenComparingInt(Demand::depth).thenComparing(Demand::key));
    private final Map<String, Demand> costs = new HashMap<>();
    private final Map<String, Integer> packedActivities = new HashMap<>();
    private final boolean finishFirst;
    private final boolean fullCraft;
    private boolean woodForCard;
    private boolean lastTarget;
    private int slot, visits;

    public RunPlanner(Routes routes, View view) {
        this(routes, view, true);
    }

    public RunPlanner(Routes routes, View view, boolean collectFirst) {
        this(routes, view, collectFirst, true);
    }

    public RunPlanner(Routes routes, View view, boolean collectFirst, boolean fullCraft) {
        // The saved setting and packets use the original polarity.
        this.finishFirst = !collectFirst;
        this.fullCraft = fullCraft;
        this.routes = routes;
        this.view = view;
        this.available = withBoxes(view);
        this.materials = new UsefulMaterials(routes, view);
        this.order = Comparator.comparingDouble(this::priority)
                .thenComparingDouble(h -> view.distance(h.pos()))
                .thenComparingInt(Hint::depth).thenComparingInt(Hint::slot)
                // For equally good conversions of mixed stock, use the larger stack first.
                .thenComparingInt(h -> h.action() == Action.CRAFT ? -h.count() : 0)
                .thenComparing(Hint::subject);
    }

    // Only for deciding which branch to pursue. All executable actions
    // (including partial batches) still check the real carried inventory.
    private static View withBoxes(View view) {
        Map<String, Integer> stock = null;
        for (var entry : view.nearby.entrySet()) {
            String key = entry.getKey();
            for (Point point : entry.getValue()) {
                if (!point.boxed(key)) continue;
                if (stock == null) stock = new HashMap<>(view.bag);
                stock.merge(key, point.yield, Integer::sum);
            }
        }
        return stock == null ? view : new View(stock, view.nearby, view.blocks, view.origin, view.terrain,
                view.mobDrops, view.position, view.shearSites);
    }

    // Search edges bound the backwards walk, not the time to click through
    // recipes. Score the proposed action and remaining waits independently.
    double priority(Hint hint) {
        int cost = hint.cost();
        int adjustment = switch (hint.action()) {
            case COLLECT, MINE, PICK_UP, TAKE -> hint.depth() == 0 ? -2 : hint.finishesRecipe() ? 0 : 6;
            case REFUEL, COOK, SMELTING -> FURNACE_PRIORITY;
            case FIND, EXPLORE, PREPARE -> SEARCH_PRIORITY;
            case PROGRESS -> hint.pos() == null || cost >= 300 ? SEARCH_PRIORITY : 0;
            default -> 0;
        };
        int detour = Math.clamp(2 * (hint.depth() - 2), 0, 8);
        return cost + adjustment + detour + Math.sqrt(view.distance(hint.pos())) + scarcity(hint);
    }

    // Re-evaluate against the final quantity: shared deficits may replace the
    // original hint. An isolated find remains useful if nothing else is near.
    private double scarcity(Hint hint) {
        if (hint.count <= 2 || hint.slot <= 0 || hint.action != Action.MINE && hint.action != Action.COLLECT)
            return 0;
        for (Point point : view.sources(hint.product)) {
            if (point.action != hint.action || !point.tool.equals(hint.station) || !point.pos.equals(hint.pos)) continue;
            double available = (double) point.visible / Math.max(1, point.yield);
            if (available < 1 || available >= SAMPLE_LIMIT || hint.count <= 2 * available) return 0;
            double shortfall = 1 - 2 * available / hint.count;
            return 24 * shortfall * shortfall * Math.exp(-.5 * (available - 1));
        }
        return 0;
    }

    public Comparator<Hint> order() { return order; }
    /** Total useful counts for this snapshot, accumulated across the goals passed to plan. */
    public Map<String, Integer> useful() { return materials.totals(); }

    void inventoryMode() { materials.inventoryMode = true; }

    void recordRecipes(Map<String, Rule> selected) { materials.recordRecipes(selected); }

    MaterialReasons explanations() { return new MaterialReasons(routes, view, materials.board); }

    Map<String, Integer> inputsFor(Hint step, Map<String, Integer> needs) {
        Rule rule = emitted.get(step);
        if (rule == null || rule.action() != step.action()) return Map.of();
        return IngredientChoice.forStep(rule, step, view, needs);
    }

    Map<String, Integer> markAction(Hint step, Map<String, Integer> needs) {
        return markAction(step, needs, inputsFor(step, needs));
    }

    // Cross-tile allocations can replace a route after its ingredients
    // were traced. The selected action must still be executable from the
    // highlighted stacks. Never charge the same batch twice.
    Map<String, Integer> markAction(Hint step, Map<String, Integer> needs, Map<String, Integer> inputs) {
        var result = markCollection(step, needs);
        boolean take = step.action == Action.TAKE && step.pos == null && !step.product.startsWith("$")
                && result.getOrDefault(step.product, 0) < step.count;
        boolean station = !step.station.isEmpty() && view.has(step.station) && !view.blocks.containsKey(step.station)
                && !step.station.equals("$fresh") && !step.station.equals("$plain") && !result.containsKey(step.station);
        var marked = take || station ? new HashMap<>(result) : null;
        if (take) marked.put(step.product, step.count);
        if (station) marked.put(step.station, 1);
        for (var entry : inputs.entrySet()) {
            if (result.getOrDefault(entry.getKey(), 0) >= entry.getValue()) continue;
            if (marked == null) marked = new HashMap<>(result);
            marked.merge(entry.getKey(), entry.getValue(), Math::max);
        }
        return marked == null ? result : Map.copyOf(marked);
    }

    private static Map<String, Integer> atLeast(Map<String, Integer> needs, String key, int required) {
        if (needs.getOrDefault(key, 0) >= required) return needs;
        var marked = new HashMap<>(needs);
        marked.put(key, required);
        return Map.copyOf(marked);
    }

    /** A board merge or a manually selected step may differ from the
     * per-tile winner. Cover at least the requested pickup, keeping larger quotas
     * and the distinction between a source block and its actual drop. */
    Map<String, Integer> markCollection(Hint step, Map<String, Integer> needs) {
        if (step.action != Action.COLLECT && step.action != Action.MINE
                && step.action != Action.PICK_UP) return needs;
        String item = material(step);
        if (item.isEmpty()) return needs;
        // Mining hints count operations. Without a recipe quota, use the
        // guaranteed minimum (one per operation), never a Fortune estimate.
        int required = Math.min(65536, view.count(item) + step.count);
        return atLeast(needs, item, required);
    }

    static int slotBit(int slot) { return slot > 0 && slot <= 25 ? 1 << (slot - 1) : 0; }

    /** The HUD describes one operation, not necessarily a single Bingo objective.
     * Match its result (a drop, a requested item, a recipe output), never just
     * the clicked block, container, tool or workstation. */
    public int relatedSlots(@Nullable Hint current, Map<Integer, List<Hint>> actions) {
        if (current == null || slotBit(current.slot) == 0 || !actions.containsKey(current.slot)) return 0;
        int slots = slotBit(current.slot);
        String key = material(current);
        if (!key.isEmpty()) {
            slots |= materials.board.relatedSlots(key);
            if (current.action == Action.TAKE && current.pos == null)
                slots |= packedActivities.getOrDefault(key, 0);
        }
        int active = 0;
        for (var row : actions.entrySet()) {
            int bit = slotBit(row.getKey());
            active |= bit;
            if ((slots & bit) != 0) continue;
            for (Hint hint : row.getValue()) {
                if (!key.isEmpty() && key.equals(material(hint))
                        || current.action == hint.action && current.product.equals(hint.product)
                        && current.subject.equals(hint.subject)
                        || (current.action == Action.HUNT || current.action == Action.KILL)
                        && (hint.action == Action.HUNT || hint.action == Action.KILL)
                        && current.subject.equals(hint.subject)) {
                    slots |= bit;
                    break;
                }
            }
        }
        return slots & active;
    }

    private static String material(Hint h) {
        String key = switch (h.action) {
            case PROGRESS, VISIT, KILL, ENCHANT -> "";
            case PREPARE, FIND -> h.subject;
            default -> h.product;
        };
        return key.startsWith("^") || key.startsWith("!") || key.startsWith("$") ? "" : key;
    }

    /** Add any missed cross-tile collection step once the whole board is known. */
    Map<String, Integer> finishBoard(Map<Integer, List<Hint>> actions) {
        materials.board.prepare();
        var needs = materials.totals(extra -> {
            List<Hint> previous = actions.get(extra.slot());
            if (previous == null || !previous.isEmpty() && previous.getFirst().action() == Action.TAKE) return;
            var more = new java.util.ArrayList<>(previous);
            more.add(extra);
            more.sort(order);
            actions.put(extra.slot(), more.stream().limit(MAX_PER_TILE).toList());
        });
        actions.replaceAll((slot, row) -> materials.preferMarkedDyes(row, needs));
        return materials.board.finish(actions, needs, order);
    }

    public Plan plan(Goal goal) {
        return plan(goal, null);
    }

    Plan plan(Goal goal, @Nullable Predicate<Hint> preferred) {
        materials.begin();
        hints.clear();
        costs.clear();
        covered.clear();
        stockBudget = MAX_VISITS;
        queue.clear();
        visits = 0;
        slot = goal.slot();
        lastTarget = slot > 0 && goal.remaining() == 1;
        for (Target target : goal.targets()) {
            int count = Math.clamp(target.count(), 1, 65536);
            enqueue(target.item(), count, target.item(), 0, 0, false, null, 0, null, 0);
        }
        while (!queue.isEmpty() && visits < MAX_VISITS) {
            var next = queue.remove();
            if (next != costs.get(next.key)) continue;
            visits++;
            visit(next, goal);
        }
        var sorted = hints.values().stream().map(Candidate::hint).sorted(order).toList();
        // If a particular goal can be performed now, hide its detours. Keep alternatives
        // for different unfinished children of a composite, even when one child is ready.
        if (sorted.size() > 1) {
            var ready = new java.util.HashSet<String>();
            var keep = new java.util.ArrayList<Hint>();
            for (var hint : sorted) {
                if (hint.depth() == 0 && hint.cost() < 30) ready.add(hint.target());
                else if (ready.contains(hint.target())) continue;
                keep.add(hint);
                if (keep.size() == MAX_PER_TILE) break;
            }
            sorted = List.copyOf(keep);
        }
        for (var hint : sorted) {
            var candidate = hints.get(new Move(hint));
            if (candidate.recipe != null && candidate.recipe.action() == hint.action())
                emitted.put(hint, candidate.recipe);
        }
        Hint first = sorted.isEmpty() ? null : sorted.getFirst();
        if (preferred != null)
            for (var hint : sorted) if (preferred.test(hint)) { first = hint; break; }
        if (first != null) {
            var selected = hints.get(new Move(first));
            Rule via = selected.parent;
            Rule child = selected.recipe;
            // A gathering hint may be several steps below the choice of
            // route. Pin that chain before computing stock for this tile.
            // Never cross a cheaper visit from another composite child.
            for (int depth = first.depth; depth > 0 && via != null; depth--) {
                materials.prefer(via, child);
                child = via;
                Demand output = costs.get(via.result());
                if (output == null || output.depth != depth - 1 || !output.target.equals(first.target)) break;
                via = output.parent;
            }
            // PREPARE names the missing ingredient, which need not be the
            // first input. Keep the exact winning recipe through deduplication.
            if (selected.recipe != null) materials.prefer(selected.recipe);
        }
        materials.finish(goal, first);
        return new Plan(sorted, visits);
    }

    private void enqueue(String key, int required, Demand from, int edge) {
        enqueue(key, required, from, edge, false, null, 0);
    }

    private void enqueue(String key, int required, Demand from, int edge, boolean dyed,
                         @Nullable Rule parent, int batches) {
        enqueue(key, required, from.target, from.cost + edge, from.depth + 1, dyed, parent, batches,
                from.through(parent), from.after(parent, batches));
    }

    private void enqueue(String key, int required, String target, int cost, int depth, boolean dyed,
                         @Nullable Rule parent, int parentBatches, @Nullable Target batch, int delay) {
        if (key.isEmpty() || depth > MAX_DEPTH || queue.size() >= MAX_QUEUE
                || view.count(key) >= required) return;
        var old = costs.get(key);
        // Equally short paths can have different quantities (dye six wool vs. dye stairs).
        // Prefer the path that credits the runner's other colours, regardless of recipe order.
        if (old != null && (old.cost < cost || old.cost == cost && old.required <= required)) return;
        // The HUD still points to the original tile. A separate preparation
        // (tool, dynamic book, fertilizer, etc.) must be affordable in full
        // before crafting its parts, even if the tile itself is mined or grown.
        if (batch == null && slot > 0 && !key.startsWith("^") && !key.startsWith("!"))
            batch = new Target(key, required);
        var next = new Demand(key, required, target, cost, depth, dyed, parent, parentBatches, batch, delay);
        costs.put(key, next);
        queue.add(next);
    }

    private void suggest(Demand d, Action action, String subject, String product, int count,
                         String station, @Nullable BlockPos pos, int extra) {
        offer(d, new Hint(slot, d.target, action, subject, product, Math.max(1, count), station,
                pos, d.delay + extra, d.depth));
    }

    private void offer(Demand d, Hint hint) {
        offer(d, hint, null);
    }

    private void offer(Demand d, Hint hint, @Nullable Rule recipe) {
        var move = new Move(hint);
        var old = hints.get(move);
        if (old == null || order.compare(hint, old.hint) < 0)
            hints.put(move, new Candidate(hint, recipe, d.parent));
    }

    private void preparation(Demand d, Rule rule, String subject, int count, int cost) {
        offer(d, new Hint(slot, d.target, Action.PREPARE, subject, d.key, Math.max(1, count),
                rule.station(), null, d.delay + cost, d.depth), rule);
    }

    private int spare(Demand d, String source) {
        int available = view.count(source);
        if (d.parent == null) return available;
        // Keep the other slots of the consuming recipe intact (chain, anvil).
        for (Input input : d.parent.inputs()) {
            if (input.options().size() == 1 && input.options().getFirst().equals(source))
                available -= input.count() * (input.reusable() ? 1 : d.parentBatches);
        }
        return Math.max(0, available);
    }

    private int creditExchanges(Demand d, int missing) {
        Rule best = null;
        int total = 0, most = 0;
        for (Rule rule : routes.exchanges(d.key)) {
            var input = rule.inputs().getFirst();
            String source = input.options().getFirst();
            if (!view.station(rule.station()) || d.parent != null && d.parent.result().equals(source)) continue;
            int output = spare(d, source) / input.count() * rule.yield();
            if (output == 0) continue;
            total += output;
            if (output > most) {
                best = rule;
                most = output;
            }
        }
        if (total < missing) return missing - total;
        // A complete preferred craft was already handled by finishCraft.
        if (d.depth == 0 && view.sources(d.key).stream().anyMatch(p ->
                p.action != Action.REFUEL && p.action != Action.SMELTING && p.action != Action.HUNT && view.has(p.tool)))
            return missing;
        int amount = Math.min(missing, most);
        materials.recipe(best, amount, true, true, false);
        int output = Math.ceilDiv(amount, best.yield()) * best.yield();
        if (!canUseExchange(d, output, total) || !recommend(d, best, output / best.yield(),
                best.inputs().getFirst().options().getFirst())) return 0;
        offer(d, new Hint(slot, d.target, Action.CRAFT, best.inputs().getFirst().options().getFirst(), d.key, output,
                best.station(), view.blocks.get(best.station()), d.delay + 3 + best.penalty(), d.depth), best);
        return 0;
    }

    // Different goals can pull a stack in opposite directions (e.g. lantern vs
    // shield). Wait for the other ingredients of the next craft before converting.
    // Ingredients in a different storage form can be unpacked in either order.
    private boolean canUseExchange(Demand d, int output, int total) {
        if (d.parent == null || d.parent.action() != Action.CRAFT) return true;
        for (Input other : d.parent.inputs()) {
            if (other.options().contains(d.key)) continue;
            int need = other.count() * (other.reusable() ? 1 : d.parentBatches);
            for (String key : other.options()) {
                need -= view.count(key);
                if (need <= 0) break;
                // One split may supply both the main recipe and a component:
                // eight copper nuggets for a lantern, one for the torch inside.
                if (enablesComponent(d.key, output, key, need)) {
                    need = 0;
                    break;
                }
                for (Rule swap : routes.exchanges(key)) {
                    var input = swap.inputs().getFirst();
                    String source = input.options().getFirst();
                    // The current material can itself supply another slot (iron
                    // ingots for a chain's nuggets or for an anvil's blocks).
                    if (!view.station(swap.station())) continue;
                    int free = source.equals(d.key) ? view.count(d.key) + total - d.required : spare(d, source);
                    need -= free / input.count() * swap.yield();
                }
            }
            if (need > 0) return false;
        }
        if (view.station(d.parent.station())) return true;
        enqueue(d.parent.station(), 1, d.target, d.cost + 4, d.depth, false, null, 0, d.through(d.parent), d.delay);
        return false;
    }

    private boolean enablesComponent(String material, int output, String component, int missing) {
        for (Rule recipe : routes.forItem(component)) {
            if (recipe.action() != Action.CRAFT || routes.exchange(recipe) || !view.station(recipe.station())) continue;
            boolean usesOutput = false, supplied = true;
            int batches = Math.ceilDiv(missing, recipe.yield());
            for (Input input : recipe.inputs()) {
                int need = input.count() * (input.reusable() ? 1 : batches);
                for (String key : input.options()) need -= view.count(key);
                if (input.options().contains(material)) {
                    usesOutput = true;
                    need -= output;
                }
                if (need > 0) {
                    supplied = false;
                    break;
                }
            }
            if (usesOutput && supplied) return true;
        }
        return false;
    }

    // A some-of tile can award the slab first and then the block made from
    // those same slabs. The direct demand wins queue deduplication. Extend
    // only its gathering hint, never the quantity needed to earn that item.
    private int withFollowUp(Goal goal, Demand d, int missing) {
        if (d.depth != 0 || goal.remaining() < 2 || goal.remaining() >= goal.targets().size()
                || view.sources(d.key).isEmpty()) return missing;
        int best = Integer.MAX_VALUE;
        for (Target other : goal.targets()) {
            int left = other.count() - view.count(other.item());
            if (left <= 0 || other.item().equals(d.key) || !view.sources(other.item()).isEmpty()) continue;
            for (Rule rule : routes.forItem(other.item())) {
                if (rule.action() != Action.CRAFT && rule.action() != Action.CUT || !view.station(rule.station())) continue;
                int batches = Math.ceilDiv(left, rule.yield());
                for (Input input : rule.inputs()) {
                    if (input.reusable() || !input.options().contains(d.key)) continue;
                    int extra = input.count() * batches;
                    for (String option : input.options()) extra -= view.count(option);
                    if (extra > missing && extra < best && distinctStock(rule, batches, d.key, extra))
                        best = extra;
                }
            }
        }
        return best == Integer.MAX_VALUE ? missing : best;
    }

    // Readiness is independent of distance and whether any of this material
    // is already held. Never credit a future pickup to the actual inventory.
    private boolean completesRecipe(Demand d, Point point, int missing) {
        Rule rule = d.parent;
        return d.depth == 1 && rule != null && rule.result().equals(d.target)
                && (rule.action() == Action.CRAFT || rule.action() == Action.CUT)
                && point.product(d.key).equals(d.key) && point.yield >= missing
                && view.station(rule.station()) && d.batch != null && d.batch.item().equals(d.target)
                && view.count(d.target) + rule.yield() * d.parentBatches >= d.batch.count()
                && distinctStock(rule, d.parentBatches, d.key, missing);
    }

    // Relative effort, not a promise of loot. Pack overrides, equipment
    // and kill conditions can all change what actually drops.
    private static int huntCost(String product) {
        return switch (product) {
            case "beef", "chicken", "porkchop", "mutton", "ink_sac", "glow_ink_sac" -> 14;
            case "ender_pearl", "blaze_rod", "phantom_membrane", "spider_eye", "magma_cream",
                    "coal", ProgressRoutes.POISON_ARROW -> 30;
            default -> 22;
        };
    }

    private void visit(Demand d, Goal goal) {
        int missing = d.required - view.count(d.key);
        if (missing <= 0) return;
        // Try the final recipe before a nearby source short-circuits the search.
        // Never promote a partial batch, prerequisite, starter or unfinished group.
        if (finishFirst && lastTarget && d.depth == 0 && finishCraft(d, missing)) return;
        var part = covered.get(d);
        if (part != null && part.recipe() == null) {
            Point box = nearestBox(view, d.key, missing);
            if (box != null) {
                suggest(d, Action.TAKE, box.source, d.key, Math.min(missing, box.yield), "", box.pos, 0);
                return;
            }
        }
        // Account for held storage forms once. Only recommend a conversion
        // when our stock can cover the step, never to manufacture its own input.
        missing = creditExchanges(d, missing);
        if (missing == 0) return;
        if (part != null && part.recipe() != null && !redundantInput(d, part.recipe())) {
            Rule via = part.recipe();
            if (!routes.exchange(via)) {
                expand(d, via, missing);
                return;
            }
            // Reversible conversions must still pass creditExchanges after
            // withdrawal. Do not split the same stack back and forth.
            Input input = via.inputs().getFirst();
            String item = input.options().getFirst();
            int need = Math.ceilDiv(missing, via.yield()) * input.count();
            var box = nearestBox(view, item, need);
            if (box != null) {
                materials.recipe(via, missing, false, true, true);
                enqueue(item, view.count(item) + need, d, 14, d.dyed, via, Math.ceilDiv(missing, via.yield()));
                var next = costs.get(item);
                if (next != null && next.parent == via) covered.put(next, new CraftStock.Part(item, need, null));
                return;
            }
        }
        Rule growing = routes.growth(d.key);
        var plant = growing == null ? Cultivation.farm(view, d.key) : Cultivation.fromRule(view, growing);
        boolean canGrow = plant != null && canFertilize();
        boolean direct = false;
        int pending = 0;
        int gather = withFollowUp(goal, d, missing);
        for (Point point : view.sources(d.key)) {
            if (canGrow && plant.keepPlant(point, missing)) continue;
            if (point.action == Action.SMELTING || point.action == Action.REFUEL) {
                pending += point.yield;
                boolean stalled = point.action == Action.REFUEL;
                if (stalled && !view.has("$fuel")) prepare(d, "$fuel", 12);
                // A running batch is a reason to skip duplicate gathering, never an
                // inventory credit. Keep productive actions for other tiles ahead of it.
                suggest(d, point.action, point.source, d.key, Math.min(missing, point.yield),
                        "", point.pos, stalled ? 20 : 480);
                continue;
            }
            if (!view.has(point.tool)) {
                prepare(d, point.tool, 8);
                continue;
            }
            boolean gathering = point.action == Action.MINE || point.action == Action.COLLECT
                    || point.action == Action.PICK_UP || point.action == Action.TAKE;
            int wanted = gathering ? gather : missing;
            int n = point.action == Action.PICK_UP || point.action == Action.TAKE ? Math.min(wanted, point.yield)
                    : Math.ceilDiv(wanted, Math.max(1, point.yield));
            if (point.action == Action.COLLECT && (Cultivation.isCrop(point.source)
                    || TALL_FLOWERS.contains(point.source))) n = 1;
            boolean uncertain = point.action == Action.HUNT;
            if (uncertain && view.sources(d.key).stream().anyMatch(p ->
                    (p.action == Action.PICK_UP || p.action == Action.TAKE)
                            && p.yield >= wanted && view.has(p.tool))) continue;
            String tool = point.action == Action.TAKE && d.key.startsWith("$") ? d.key : point.tool;
            // A pooled multi-card shortage may replace this single pickup.
            // Its new quantity must not inherit a per-recipe completion bonus.
            offer(d, new Hint(slot, d.target, point.action, point.source, point.product(d.key), Math.max(1, n),
                    tool, point.pos, d.delay + (uncertain ? huntCost(d.key) : 0), d.depth,
                    gathering && completesRecipe(d, point, missing)));
            if (!uncertain) direct = true;
        }
        if (direct || pending >= missing) return;
        missing -= pending;
        // Use a real seed/plant plus one application. A harvest may need
        // several clicks, and only the actual picked-up items count.
        if (canGrow && !readyRecipe(d, missing)) {
            plant.mark(materials);
            if (!view.has("bone_meal")) {
                // The chosen move may be taking prepared meal from a box.
                // Only the selected recipe should mark its raw ingredients.
                enqueue("bone_meal", 1, d, 2);
            } else {
                materials.keep("bone_meal");
                suggest(d, plant.action(), plant.source(), plant.product(), 1, plant.held(), plant.pos(), 1);
            }
            return;
        }
        if (plant != null && !canGrow) {
            // Do not uproot an immature crop just because the current
            // batch of meal ran out. Keep nearby drops and hunting available.
            enqueue("bone_meal", 1, d, 6);
            if (growing == null && plant.action() == Action.GROW)
                suggest(d, Action.FIND, "bone_meal", d.key, 1, "", null, 95);
        }
        if (d.key.startsWith("^")) {
            var activity = routes.activity(d.key, view);
            if (activity != null) progress(d, activity);
            return;
        }
        for (var material : view.terrain.getOrDefault(d.key, List.of())) {
            if (view.has(material.tool()))
                suggest(d, Action.EXPLORE, material.source(), d.key, missing, material.tool(), null, 250);
        }
        String neededTool = routes.toolFor(d.key);
        // Do not start a chain of tools and enchantments for unseen intermediate blocks.
        // A real nearby drop is handled above. The actual target, or a natural resource
        // indicated by this dimension, may justify gearing up before finding it.
        if (!view.has(neededTool) && (d.depth == 0 || view.terrain.containsKey(d.key)))
            prepare(d, neededTool, 25);
        if (d.key.equals(SILK) || d.key.startsWith("$applySilk")) {
            silkTouch(d, d.key.equals(SILK) ? 0 : d.key.charAt(d.key.length() - 1) - '0');
            return;
        }
        var options = routes.forItem(d.key);
        Map<Rule, CraftStock.Coverage> checked = null;
        // Once a whole batch is feasible, don't ask for inputs for a second,
        // unrelated way of making the same product. Especially important for
        // smelting: a ready furnace must not trigger re-gathering the same dye.
        boolean supplied = false, immediate = false;
        java.util.Set<Input> suppliedBases = null;
        if (options.size() > 1) {
            for (var rule : options) {
                // A missing water bottle must not send us after sugar if we
                // already hold stone for the very same mundane potion.
                if (rule.action() == Action.BREW && hasReagent(rule, missing)) {
                    if (suppliedBases == null) suppliedBases = new java.util.HashSet<>();
                    suppliedBases.add(rule.inputs().getFirst());
                }
                if (!routes.exchange(rule) && canFinish(d, rule, missing)) {
                    expand(d, rule, missing);
                    supplied = true;
                    if (rule.action() != Action.COOK) immediate = true;
                }
            }
            if (immediate) return;
            if (!supplied && !d.dyed) {
                var tint = DyeOrder.choose(routes, view, options, missing);
                boolean projected = tint == null;
                if (projected) tint = DyeOrder.project(routes, view, available, options, missing);
                if (tint != null) {
                    // Don't start a paid split batch until withdrawals are real.
                    var tail = projected ? null : tint.tail();
                    if (projected && tint.tail() != null && !view.station(tint.recipe().station()))
                        enqueue(tint.recipe().station(), 1, d, 4);
                    if (tail != null && d.depth == 0) {
                        // Both stages are paid for. Recommend the full batches first
                        // and plan the remainder normally on the next observation.
                        int bulk = view.count(d.key) + tail.bulk();
                        var head = new Demand(d.key, bulk, d.target, d.cost, d.depth, false, null, 0,
                                new Target(d.key, bulk), d.delay);
                        materials.split(slot, tint.recipe(), tail);
                        expand(head, tint.recipe(), tail.bulk());
                        return;
                    }
                    expand(d, tint.recipe(), missing);
                    int dyes = tint.dyes() - available.count(tint.pigment());
                    if (dyes > 0 && d.depth == 0)
                        suggest(d, Action.FIND, tint.pigment(), tint.pigment(), dyes, "", null, 350);
                    return;
                }
            }
            if (supplied) {
                // One nearby storage block can replace a whole furnace batch. Keep
                // that direct shortcut without exploring unrelated crafting trees.
                for (Rule rule : options) {
                    if (rule.action() != Action.CRAFT || rule.inputs().size() != 1 || rule.yield() <= 1) continue;
                    Input input = rule.inputs().getFirst();
                    if (input.count() == 1 && input.options().stream().anyMatch(key -> !view.sources(key).isEmpty()))
                        expand(d, rule, missing);
                }
                return;
            }
            if (!view.station("stonecutter")) {
                for (Rule cut : options) {
                    if (cut.action() != Action.CUT || !routes.alternativeToCut(cut) || !stocked(cut, missing)) continue;
                    for (Rule make : routes.forItem(cut.station())) {
                        if (make.action() == Action.CRAFT && canFinish(d, make, 1)) {
                            // The cutter can be made now and uses only existing stock.
                            // No reason to quarry the workbench's extra materials.
                            expand(d, cut, missing);
                            return;
                        }
                    }
                }
            }
            // Different stations may accept different tags and quantities
            // for the same product. Pick a paid route before cheaper visits
            // from an unaffordable route can displace the real demand.
            if (stockBudget > 0 && !available.bag.isEmpty() && options.stream().anyMatch(this::localInput)) {
                checked = new java.util.IdentityHashMap<>();
                for (Rule rule : options) {
                    if (!quick(rule) || !view.station(rule.station()) || d.dyed && recolour(rule)
                            || redundantInput(d, rule) || routes.exchange(rule)
                            || rule.action() == Action.CRAFT && view.station("stonecutter")
                            && routes.alternativeToCut(rule)) continue;
                    var proof = coverage(rule, Math.ceilDiv(missing, rule.yield()), d.dyed || recolour(rule));
                    if (proof.complete()) {
                        expand(d, rule, missing, proof.parts());
                        return;
                    }
                    checked.put(rule, proof);
                    if (stockBudget <= 0) break;
                }
            }
        }
        for (var rule : options) {
            // An unavailable 1:1 shortcut must not erase the real workbench
            // deficit (6 blocks per 4 stairs) in the shortest path table.
            if (rule.action() == Action.CUT && !view.station(rule.station()) && routes.alternativeToCut(rule)) continue;
            if (suppliedBases != null && rule.action() == Action.BREW
                    && suppliedBases.contains(rule.inputs().getFirst()) && !hasReagent(rule, missing)) continue;
            var proof = checked == null ? null : checked.get(rule);
            expand(d, rule, missing, proof == null ? null : proof.parts());
        }
    }

    private boolean hasReagent(Rule rule, int missing) {
        if (rule.inputs().size() < 2) return false;
        var reagent = rule.inputs().get(1);
        int need = reagent.count() * Math.ceilDiv(missing, rule.yield());
        for (String key : reagent.options())
            need -= Math.max(0, view.count(key) - (key.equals("blaze_powder") ? 1 : 0));
        return need <= 0;
    }

    private boolean readyRecipe(Demand d, int missing) {
        for (Rule rule : routes.forItem(d.key))
            if (rule.action() == Action.CRAFT && canFinish(d, rule, missing)
                    && distinctStock(rule, Math.ceilDiv(missing, rule.yield()))) return true;
        return false;
    }

    private boolean canFertilize() {
        if (view.has("bone_meal")) return true;
        for (Rule rule : routes.forItem("bone_meal")) {
            if (rule.action() != Action.CRAFT || !view.station(rule.station()) || rule.inputs().size() != 1) continue;
            var input = rule.inputs().getFirst();
            for (String key : input.options())
                if (!key.equals("bone_meal") && view.count(key) >= input.count()) return true;
        }
        for (String key : List.of("bone_meal", "bone", "bone_block"))
            for (Point p : view.sources(key))
                if (p.action != Action.HUNT && view.has(p.tool)) return true;
        return false;
    }

    private boolean finishCraft(Demand d, int missing) {
        for (Rule rule : routes.forItem(d.key)) {
            if (rule.action() != Action.CRAFT || !canFinish(d, rule, missing)) continue;
            int batches = Math.ceilDiv(missing, rule.yield());
            if (!distinctStock(rule, batches)) continue;
            String subject = IngredientChoice.first(routes, rule, rule.inputs().getFirst(), view);
            materials.recipe(rule, missing, true, true, false);
            offer(d, new Hint(slot, d.target, Action.CRAFT, subject, d.key, batches * rule.yield(), rule.station(),
                    view.stationPos(rule.station()), d.delay - 100 + rule.penalty(), d.depth), rule);
            return true;
        }
        return false;
    }

    // An item may satisfy more than one ingredient tag, but each unit can only
    // occupy one slot. Check the capacity of overlapping groups (at most 3x3),
    // excluding finished items already credited towards this objective.
    private boolean distinctStock(Rule rule, int batches) {
        return distinctStock(rule, batches, "", 0);
    }

    private boolean distinctStock(Rule rule, int batches, String incoming, int quantity) {
        var inputs = rule.inputs();
        if (inputs.size() > 9) return false;
        var masks = new HashMap<String, Integer>();
        boolean overlap = false;
        for (int i = 0; i < inputs.size(); i++) {
            int bit = 1 << i;
            Input input = inputs.get(i);
            int need = input.count() * (input.reusable() ? 1 : batches);
            for (String key : input.options()) {
                int available = view.count(key) + (key.equals(incoming) ? quantity : 0);
                if (key.equals(rule.result()) || available <= 0) continue;
                int mask = masks.getOrDefault(key, 0);
                if ((mask & bit) != 0) continue;
                overlap |= mask != 0;
                masks.put(key, mask | bit);
                need -= available;
            }
            if (need > 0) return false;
        }
        if (!overlap) return true;
        for (int subset = 3; subset < (1 << inputs.size()); subset++) {
            if (Integer.bitCount(subset) < 2) continue;
            int need = 0;
            for (int i = 0; i < inputs.size(); i++) if ((subset & (1 << i)) != 0) {
                Input input = inputs.get(i);
                need += input.count() * (input.reusable() ? 1 : batches);
            }
            for (var entry : masks.entrySet())
                if ((entry.getValue() & subset) != 0)
                    need -= view.count(entry.getKey()) + (entry.getKey().equals(incoming) ? quantity : 0);
            if (need > 0) return false;
        }
        return true;
    }

    private boolean canFinish(Demand d, Rule rule, int missing) {
        if (rule.action() != Action.CRAFT && rule.action() != Action.CUT && rule.action() != Action.COOK
                || !view.station(rule.station()) || d.dyed && recolour(rule)) return false;
        if (!stocked(rule, missing) || redundantInput(d, rule)
                || noNetGain(d, rule, Math.ceilDiv(missing, rule.yield()))) return false;
        if (rule.action() != Action.COOK || rule.station().equals("campfire")) return true;
        String fuel = rule.inputs().getFirst().options().getFirst();
        return view.count("$fuel") > Math.min(Math.ceilDiv(missing, rule.yield()), view.count("$fuel/" + fuel));
    }

    // A cycle can also use tags or return containers. Spending the parent's
    // output is legitimate only if the next complete batch gives back more.
    // Four slabs + a block can make six slabs. Six slabs alone cannot make eight.
    private boolean noNetGain(Demand d, Rule rule, int batches) {
        if (d.parent == null || d.parent.action() != Action.CRAFT || rule.action() != Action.CRAFT) return false;
        for (Input input : rule.inputs()) {
            if (input.reusable() || !input.options().contains(d.parent.result())) continue;
            int spent = input.count() * batches;
            for (String key : input.options()) if (!key.equals(d.parent.result())) spent -= view.count(key);
            if (spent <= 0) continue;
            for (Input slot : d.parent.inputs()) {
                if (!slot.options().contains(d.key)) continue;
                int before = 0;
                for (String key : slot.options()) before += view.count(key);
                // Already complete batches (e.g. a honey block lacking empty
                // bottles) are not new progress made by this operation.
                int after = before + rule.yield() * batches;
                int extraBatches = after / slot.count() - before / slot.count();
                if (extraBatches * d.parent.yield() <= spent) return true;
            }
        }
        return false;
    }

    // Two independent goals have no shared parent. A partial unpacking of
    // nothing but a reversible stack would let the other goal pack it right
    // back. Keep mixed recipes which can draw on fresh raw material.
    private boolean partialUnpack(Rule rule, int missing) {
        if (rule.action() != Action.CRAFT || rule.yield() <= 1) return false;
        boolean reversible = false, shortfall = false;
        for (Input input : rule.inputs()) {
            int held = 0;
            boolean undo = true;
            for (String key : input.options()) {
                if (!view.has(key)) continue;
                held += view.count(key);
                undo &= routes.unpacks(rule, input, key);
            }
            reversible |= held > 0 && undo;
            // Count exact units before rounding to batches. Four pillars can
            // yield eight slabs by repacking four of the first six slabs.
            shortfall |= (long) held * rule.yield() < (long) missing * input.count();
        }
        return reversible && shortfall;
    }

    private boolean stocked(Rule rule, int missing) {
        return stocked(view, rule, missing);
    }

    static boolean stocked(View view, Rule rule, int missing) {
        int batches = Math.ceilDiv(missing, rule.yield());
        for (Input input : rule.inputs()) {
            int needed = input.count() * (input.reusable() ? 1 : batches);
            for (String key : input.options()) needed -= view.count(key);
            if (needed > 0) return false;
        }
        return true;
    }

    private void silkTouch(Demand d, int tier) {
        materials.requireSilk();
        if (!view.has(SILK_BOOK)) {
            enqueue(SILK_BOOK, 1, d, 4);
            if (view.station("enchanting_table") && view.has("lapis_lazuli")
                    && view.has("$newPick" + tier) && view.count("$xp") >= 15) {
                suggest(d, Action.ENCHANT, "lapis_lazuli", SILK, 1, "enchanting_table",
                        view.blocks.get("enchanting_table"), 64);
            }
            return;
        }
        int fee = view.count("$silkFee" + tier);
        int cost = fee + view.count("$bookTax");
        if (fee == 0 || cost >= 40) {
            String pick = PICKS[tier];
            // A Fortune pick cannot accept Silk Touch. A second tool may be necessary.
            enqueue(pick, view.count(pick) + 1, d, 12);
            suggest(d, Action.PREPARE, pick, SILK, 1, "$fresh", null, 95);
        } else if (!view.station("anvil")) {
            enqueue("anvil", 1, d, 12);
            suggest(d, Action.PREPARE, "anvil", SILK, 1, "", null, 90);
        } else if (view.count("$xp") < cost) {
            experience(d);
        } else {
            suggest(d, Action.ENCHANT, SILK_BOOK, SILK, cost, "anvil", view.blocks.get("anvil"), 3);
        }
    }

    private void experience(Demand d) {
        Point nearest = null;
        if (view.mobDrops) for (Point point : view.sources("$xp")) {
            if (point.action != Action.KILL || !point.source.startsWith("!")) continue;
            if (nearest == null || view.distance(point.pos) < view.distance(nearest.pos)) nearest = point;
        }
        // One target at a time. XP drops vary and a level is not a kill.
        if (nearest != null) suggest(d, Action.KILL, nearest.source, "$xp", 1, "", nearest.pos, 18);
        else suggest(d, Action.FIND, "$xp", "$xp", 1, view.mobDrops ? "" : "$noMobDrops", null, 95);
    }

    private void progress(Demand d, Activity task) {
        if (!task.brew().isEmpty()) {
            // A looted potion does not satisfy a brewing event. Require actually brewing it.
            var potion = new Demand(task.brew(), 1, d.target, d.cost, d.depth);
            Rule best = null;
            int fewest = Integer.MAX_VALUE;
            for (var rule : routes.forItem(task.brew())) {
                if (rule.action() != Action.BREW) continue;
                int missing = 0;
                for (var input : rule.inputs()) if (needed(input) > 0) ++missing;
                if (missing < fewest) {
                    fewest = missing;
                    best = rule;
                }
            }
            if (best != null) {
                expand(potion, best, 1);
                if (!view.station(best.station()))
                    suggest(d, Action.FIND, best.station(), d.key, 1, "", null, 340);
                for (var input : best.inputs()) {
                    int n = needed(input);
                    if (n > 0) suggest(d, Action.FIND, input.options().getFirst(), d.key, n, "", null, 350);
                }
            }
            return;
        }
        String encounter = "";
        BlockPos nearest = null;
        for (String key : task.encounters()) {
            var pos = view.blocks.get(key);
            if (pos != null && (nearest == null || view.distance(pos) < view.distance(nearest))) {
                nearest = pos;
                encounter = key;
            }
        }
        boolean ready = true;
        boolean missingAmmo = task.items().contains(ProgressRoutes.ARROWS) && needed(ProgressRoutes.ARROWS) > 0;
        for (var input : task.items()) {
            int needed = needed(input);
            if (needed <= 0) {
                // An advancement may show the encounter while PackedSteps
                // still needs the player to take the arrow out of a bundle.
                for (String key : input.options()) if (view.has(key))
                    packedActivities.merge(key, slotBit(slot), (a, b) -> a | b);
                continue;
            }
            ready = false;
            if (input.options().equals(List.of("$xp"))) {
                experience(d);
                continue;
            }
            // Do not divert an arrow search into a chain of workstations
            // and components for a different piece of equipment.
            if (!missingAmmo || input.equals(ProgressRoutes.ARROWS)
                    || input.options().stream().anyMatch(key -> !view.sources(key).isEmpty()))
                expandInput(d, input, needed, nearest == null ? 32 : 10, null, 0);
            // A tag can have no known local source. Still say what is missing
            // instead of silently falling back to the opening pickaxe route.
            if (input.equals(ProgressRoutes.POISON_ARROWS)) continue;
            String example = ProgressRoutes.example(input);
            if (!example.equals("$unavailable"))
                suggest(d, Action.FIND, example, d.key, needed, "", null,
                        input.equals(ProgressRoutes.ARROWS) ? 285 : input.equals(ProgressRoutes.LAUNCHER) ? 380
                        : example.equals("crossbow") ? 320 : example.equals("anvil") ? 350 : 330);
        }
        if (!ready) return;
        if (d.key.equals(ProgressRoutes.TWO_BIRDS) && !view.has("$piercing") && !view.has("$charged_piercing")) {
            suggest(d, Action.ENCHANT, "$piercing_book", "$piercing", 1, "anvil", view.blocks.get("anvil"), 5);
        } else if (nearest != null) {
            String subject = encounter.equals("$pair_phantom") ? "!phantom" : ActivityContext.subject(encounter);
            suggest(d, Action.PROGRESS, subject, d.key, 1, "", nearest, 6);
        } else if (!task.encounters().isEmpty()) {
            String target = ActivityContext.subject(task.encounters().getFirst());
            // If the workstation is already carried, the player can place it here.
            if (STATIONS.contains(target) && view.has(target))
                suggest(d, Action.PROGRESS, target, d.key, 1, target, null, 300);
            else suggest(d, Action.FIND, target, d.key, 1, "", null, 420);
        } else {
            suggest(d, Action.PROGRESS, d.key, d.key, 1, "", null, 315);
        }
    }

    private int needed(Input input) {
        int count = input.count();
        for (String key : input.options()) count -= view.count(key);
        return count;
    }

    private void prepare(Demand d, String key, int cost) {
        if (view.has(key)) return;
        if (key.equals("$piercing") || key.equals("$piercing_book") || key.equals("$named_tag")) {
            enqueue(key, 1, d, cost);
            return;
        }
        // A usable tool already in a box may be better than the minimum
        // tier we would otherwise craft, e.g. diamond instead of iron.
        if (key.startsWith("$") && view.sources(key).stream().anyMatch(p -> p.action == Action.TAKE)) {
            enqueue(key, 1, d, cost);
            return;
        }
        // Silk is optional for products such as glass panes. Do not chase a
        // dynamic book's components solely to avoid crafting or smelting them.
        if (key.startsWith(SILK) && !view.has(SILK_BOOK)) {
            for (Rule rule : routes.forItem(d.key))
                if (rule.action() == Action.CRAFT || rule.action() == Action.COOK || rule.action() == Action.CUT)
                    return;
        }
        if (key.startsWith("$silk") && !key.equals(SILK)) {
            char tier = key.charAt(key.length() - 1);
            enqueue("$applySilk" + tier, 1, d, cost);
            prepare(d, "$pick" + tier, cost);
            return;
        }
        if (key.startsWith("$plain")) {
            String item = toolItem("$pick" + key.charAt(key.length() - 1));
            if (view.has(item)) {
                suggest(d, Action.PREPARE, item, d.key, 1, "$plain", null, 60);
                return;
            }
            key = item;
        }
        if (key.equals("$shear_or_silk")) key = "shears";
        if (key.equals("$xp")) {
            experience(d);
            return;
        }
        String item = key.equals(SILK) ? key : toolItem(key);
        enqueue(item, 1, d, cost);
    }

    // Don't spend four logs on three wood blocks just to turn them back
    // into planks. The consuming slot already accepts the original logs.
    private static boolean redundantInput(Demand d, Rule rule) {
        if (d.parent == null || (rule.action() != Action.STRIP
                && (rule.action() != Action.CRAFT || rule.inputs().size() != 1))) return false;
        Input source = rule.inputs().getFirst();
        if (source.reusable() || source.count() < rule.yield()) return false;
        for (Input slot : d.parent.inputs()) {
            if (slot.options().size() > 1 && slot.options().contains(d.key)
                    && slot.options().containsAll(source.options())) return true;
        }
        return false;
    }

    private boolean recommend(Demand d, Rule rule, int batches, String subject) {
        Target batch = d.through(rule);
        if (batch == null) return true;
        if (batch.item().equals(d.target)
                && (d.key.equals("stick") || d.key.endsWith("_planks") || subject.endsWith("_planks")))
            woodForCard = true;
        if (!fullCraft) return true;
        if (d.key.equals(batch.item()) && batches * rule.yield() + view.count(d.key) >= batch.count()
                && (rule.action() == Action.CUT || distinctStock(rule, batches))) return true;
        return new CraftStock(routes, view).covers(rule, batches, subject, batch.item(), batch.count());
    }

    private void expand(Demand d, Rule rule, int missing) {
        expand(d, rule, missing, null);
    }

    private void expand(Demand d, Rule rule, int missing, @Nullable Map<Input, List<CraftStock.Part>> proof) {
        if (rule.action() == Action.GROW || redundantInput(d, rule)) return;
        Input base = rule.inputs().getFirst();
        String sourceKey = base.options().getFirst();
        // A waxed block may be taken as-is, but do not make it by waxing
        // the very block we wanted to uncover. The same loop occurs in
        // reverse, and waxing can be either a recipe or a world interaction.
        Rule parent = d.parent;
        // Both soils can be watered directly. Tilling an intermediate
        // back into dirt would re-enter the very recipe that needs it.
        if (parent != null && rule.action() == Action.USE && rule.result().equals("dirt")
                && (MudSoil.applies(parent) || MudSoil.standardRecipe(parent))) return;
        if (parent != null && parent.action() == Action.USE && parent.result().equals("dirt")
                && MudSoil.standardRecipe(rule) && view.count("dirt") < 2) return;
        if (parent != null && (parent.action() == Action.SCRAPE || parent.action() == Action.WAX)
                && parent.inputs().getFirst().options().contains(d.key)) {
            for (Input in : rule.inputs())
                if (!in.reusable() && in.count() >= rule.yield()
                        && in.options().size() == 1 && in.options().getFirst().equals(parent.result())) return;
        }
        // Stone -> cobblestone -> stone cannot increase either stock. Do not
        // start crafting a furnace/cutter just to unlock the return trip.
        if (d.parent != null && (rule.action() == Action.COOK || rule.action() == Action.CUT)
                && (d.parent.action() == Action.COOK || d.parent.action() == Action.CUT)
                && base.options().size() == 1 && sourceKey.equals(d.parent.result())
                && (long) rule.yield() * d.parent.yield() <= (long) base.count() * d.parent.inputs().getFirst().count())
            return;
        boolean exchange = routes.exchange(rule);
        if (exchange && d.parent != null && d.parent.result().equals(sourceKey)) return;
        if (rule.action() == Action.CRAFT && view.station("stonecutter") && routes.alternativeToCut(rule)) return;
        if (rule.action() == Action.CRAFT && rule.inputs().size() == 1
                && !view.has(sourceKey) && view.sources(sourceKey).isEmpty()
                && !view.terrain.containsKey(sourceKey) && routes.redundantConversion(rule)) return;
        if (rule.action() == Action.COOK) {
            // Salvage existing equipment only. Do not craft an axe to smelt it into a nugget.
            if (rule.result().endsWith("_nugget") && base.options().stream().noneMatch(view::has)) return;
            // Normal ore drops either yield the requested item (e.g. lapis) or its raw
            // feedstock. Do not make a Silk Touch book just to melt an ore block.
            if (sourceKey.endsWith("_ore") && !view.has(sourceKey)
                    && routes.toolFor(sourceKey).startsWith(SILK) && !view.has(routes.toolFor(sourceKey))
                    && view.sources(sourceKey).stream().noneMatch(p -> view.has(p.tool()))) return;
        }
        int batches = Math.ceilDiv(missing, rule.yield());
        int penalty = rule.penalty();
        Input variants = null;
        if (recolour(rule)) {
            // A second recolouring along one material chain wastes dye. Do not turn
            // orange wool green just because lime wool also accepts green wool.
            if (d.dyed) return;
            variants = finishedVariants(rule);
            if (variants != null && variants.options().stream().noneMatch(this::availableVariant)) return;
            d = new Demand(d.key, d.required, d.target, d.cost, d.depth, true, d.parent, d.parentBatches, d.batch, d.delay);
        }
        int canMake = batches;
        int largestCut = 0;
        boolean anyMaterial = false;
        boolean singleSource = false;
        boolean local = false;
        boolean process = switch (rule.action()) {
            case STRIP, WAX, SCRAPE, SHEAR, FILL, USE -> true;
            default -> false;
        };
        String subject = sourceKey;
        if (!process && base.options().size() > 1) {
            // E.g. keep the six named planks for a sign and make the stick
            // from two other boards, even when the named stack is larger.
            Demand demand = d;
            subject = IngredientChoice.first(routes, rule, base, key -> spare(demand, key));
        }
        BlockPos source = process ? view.blocks.get(subject) : null;
        int substrate = batches;
        if (MudSoil.applies(rule)) {
            var soil = MudSoil.plan(routes, view, batches);
            substrate = subject.equals("dirt") ? soil.dirt() : soil.coarse();
            if (substrate == 0 && source == null) return;
            canMake = Math.min(canMake, Math.max(1, substrate));
        }
        // A pair of shears can be affordable even when there is nothing
        // to shear. Check before queuing its iron or marking it as useful.
        if (rule.action() == Action.SHEAR) {
            int sites = view.shearable(subject);
            // Without a placed substrate, a one-slot recipe with the same
            // yield needs no shears. Keep carving when a pumpkin is in reach.
            if (sites == 0 && !base.reusable()) {
                for (Rule alternate : routes.forItem(rule.result())) {
                    if (alternate.action() == Action.CRAFT && alternate.station().isEmpty()
                            && alternate.inputs().size() == 1 && alternate.inputs().getFirst().equals(base)
                            && alternate.yield() >= rule.yield()) return;
                }
            }
            int available = sites + (base.reusable() ? 0 : view.count(subject));
            if (fullCraft && (available == 0 || !view.has("shears"))) {
                if (available < batches) {
                    if (!base.reusable()) expandInput(d, base, batches - available, 14 + penalty, rule, batches);
                    return;
                }
                if (d.batch != null && !d.key.equals(d.batch.item())
                        && !new CraftStock(routes, view).afterShearing(rule, batches, sites, d.batch)) return;
                if (parent != null && parent.action() == Action.WAX) {
                    String waxable = parent.inputs().getFirst().options().getFirst();
                    if (view.count(waxable) + (view.blocks.containsKey(waxable) ? 1 : 0) < d.parentBatches) return;
                }
            }
            // A full hive is not an infinite supply. With the tool in hand
            // we can still collect a partial batch and recheck after harvest.
            canMake = Math.min(canMake, available);
        }
        String firstShort = "";
        var branches = proof;
        if (branches == null && stockBudget > 0 && quick(rule) && !available.bag.isEmpty() && localInput(rule))
            branches = coverage(rule, batches, d.dyed).parts();
        for (int i = 0; i < rule.inputs().size(); i++) {
            Input input = rule.inputs().get(i);
            int portions = i == 0 ? Math.max(1, substrate) : batches;
            int wanted = Math.min(65536, input.count() * (input.reusable() ? 1 : portions));
            int owned = 0;
            for (String option : input.options()) {
                int have = exchange ? spare(d, option) : view.count(option);
                if (exchange && view.station(rule.station())) have %= input.count();
                if (i == 0 && rule.action() == Action.CUT) largestCut = Math.max(largestCut, have);
                if (!local && !input.reusable() && !view.sources(option).isEmpty()) local = true;
                owned += have;
            }
            // A placed substrate can be operated on without harvesting it first.
            if (process && i == 0 && source != null) owned = Math.max(owned, wanted);
            anyMaterial |= (exchange ? spare(d, sourceKey) > 0 : owned > 0) && !input.reusable();
            if (owned >= wanted) continue;
            canMake = Math.min(canMake, owned / input.count());
            var parts = branches == null ? null : branches.get(input);
            if (parts != null) {
                int edge = 14 + penalty;
                for (var part : parts) {
                    var previous = costs.get(part.item());
                    enqueue(part.item(), view.count(part.item()) + part.units(), d, edge++, d.dyed, rule, batches);
                    var selected = costs.get(part.item());
                    if (selected != previous) covered.put(selected, part);
                }
                continue;
            }
            if (firstShort.isEmpty()) firstShort = input.options().getFirst();
            int quantity = wanted - owned;
            // If one conversion alone covers this slot, use it consistently
            // instead of counting an unrelated handful in the next step.
            if (owned > 0 && input.options().size() > 1 && rule.action() == Action.CRAFT) {
                var all = conversions(rule, input, batches, wanted);
                if (all.size() == 1 && all.getFirst().quantity() == wanted && all.getFirst().inputs().size() == 1
                        && !all.getFirst().inputs().containsKey(d.key)) {
                    quantity = wanted;
                    singleSource = true;
                    canMake = 0;
                }
            }
            int edge = 14 + penalty + (input.reusable() ? 6 : 0);
            if (rule.action() == Action.COOK && rule.result().endsWith("_nugget")) continue;
            if (input != variants) {
                expandInput(d, input, quantity, edge, rule, batches);
                continue;
            }
            var supplies = conversions(rule, input, batches, quantity);
            if (queueConversions(d, supplies, quantity, edge, rule, batches)) {
                singleSource = true;
                continue;
            }
            for (String option : input.options()) {
                if (!availableVariant(option)) continue;
                int left = quantity;
                for (var supply : supplies)
                    if (!supply.rule().result().equals(option) || !view.sources(option).isEmpty())
                        left -= supply.quantity();
                enqueue(option, left + view.count(option), d, edge, true, rule, batches);
            }
        }
        // Mixing compatible cuts saves stock, but a single action can only
        // process the selected source. The next refresh will use the next stack.
        if (rule.action() == Action.CUT) canMake = Math.min(canMake, largestCut / base.count());
        String station = rule.station();
        boolean ready = canMake > 0 && !noNetGain(d, rule, canMake)
                && (canMake == batches || !partialUnpack(rule, missing));
        if (rule.action() == Action.BREW && rule.inputs().size() >= 2
                && rule.inputs().get(1).options().equals(List.of("blaze_powder"))) {
            // One powder is the reagent and a different one powers an empty stand.
            int need = batches + 1;
            int powder = view.count("blaze_powder");
            if (powder < need) enqueue("blaze_powder", need, d, 12);
            if (ready && powder < 2) preparation(d, rule, "blaze_powder", 2, 65);
            canMake = Math.min(canMake, Math.max(0, powder - 1));
            ready &= canMake > 0;
        }
        if (rule.action() == Action.COOK && !station.equals("campfire")
                && view.count("$fuel") <= Math.min(canMake, view.count("$fuel/" + subject))) {
            if (ready) {
                prepare(d, "$fuel", 15);
                preparation(d, rule, subject, canMake, 42 + penalty);
            }
            ready = false;
        }
        if (!view.station(station)) {
            if (ready || anyMaterial) enqueue(station, 1, d.target, d.cost + penalty + 18, d.depth + 1,
                    false, null, 0, d.through(rule), d.after(rule, batches));
            if (anyMaterial && rule.action() == Action.COOK)
                preparation(d, rule, subject, canMake, 42 + penalty);
            if (firstShort.isEmpty()) firstShort = station;
            ready = false;
        }
        materials.recipe(rule, missing, ready, anyMaterial, local);
        if (ready) {
            if (!recommend(d, rule, canMake, subject)) return;
            BlockPos poi = source != null ? source : view.stationPos(station);
            int output = canMake * rule.yield();
            // Keep a small batch selectable, but prefer gathering the missing inputs
            // when that would let us finish the entire conversion at once.
            int partial = 0;
            if (canMake < batches && (rule.action() == Action.CRAFT || rule.action() == Action.CUT)) {
                partial = 64;
                // If the very next batch is waiting on a ready furnace input,
                // do not repeatedly split it into tiny dye/crafting operations.
                for (Rule supply : routes.forItem(firstShort)) {
                    if (supply.action() == Action.COOK && canFinish(d, supply, batches - canMake)) {
                        partial += FURNACE_PRIORITY;
                        break;
                    }
                }
            }
            int actionCost = 3 + penalty + partial + d.after(rule, canMake);
            offer(d, new Hint(slot, d.target, rule.action(), subject, d.key, output, station, poi, actionCost, d.depth), rule);
        } else if (!singleSource && !firstShort.isEmpty() && rule.action() == Action.CRAFT && (d.key.equals("diamond_pickaxe") && view.count("diamond") >= 3
                || d.depth == 0 && anyMaterial && !firstShort.startsWith("$"))) {
            preparation(d, rule, firstShort, missing, d.key.equals("diamond_pickaxe") ? 85 : 160 + penalty);
        } else if (d.key.equals("diamond_pickaxe") && view.has("$pick2") && view.count("diamond") < 3
                && view.sources("diamond").isEmpty()) {
            suggest(d, Action.FIND, "diamond", d.key, 3 - view.count("diamond"), "", null, 360);
        }
    }

    private boolean queueConversions(Demand d, List<IngredientChoice.Supply> supplies, int missing, int edge,
                                     Rule parent, int batches) {
        for (var supply : supplies) missing -= supply.quantity();
        if (missing != 0) return false;
        for (var supply : supplies) {
            String key = supply.rule().result();
            enqueue(key, view.count(key) + supply.quantity(), d, edge++, d.dyed, parent, batches);
        }
        return true;
    }

    private List<IngredientChoice.Supply> conversions(Rule rule, Input slot, int batches, int missing) {
        // Credit partial batches in boxes too. A conversion here only queues
        // the intermediate, which still needs a real withdrawal before use.
        // Only price competing external intermediates here. At a leaf the
        // normal search already credits carried stock before requesting a
        // withdrawal, even when a larger stack of another species is boxed.
        View stock = available != view && slot.options().stream().anyMatch(k -> !view.sources(k).isEmpty())
                ? available : view;
        var supplies = IngredientChoice.conversions(routes, stock, slot.options(), Map.of(), missing);
        if (supplies.isEmpty() || rule.inputs().size() == 1) return supplies;
        // The partial-stock fallback must respect the same reservations as
        // the complete proof. Otherwise eight boards still look like enough
        // to make both six barrel sides and a three-board batch of slabs.
        var reserved = new HashMap<String, Integer>();
        for (Input other : rule.inputs()) {
            if (other == slot) continue;
            int left = other.count() * (other.reusable() ? 1 : batches);
            for (String item : IngredientChoice.ordered(other.options(), stock, reserved)) {
                int n = Math.min(left, IngredientChoice.available(stock, reserved, item));
                reserved.merge(item, n, Integer::sum);
                if ((left -= n) == 0) break;
            }
        }
        for (var supply : supplies) for (String item : supply.inputs().keySet())
            if (reserved.containsKey(item))
                return IngredientChoice.conversions(routes, stock, slot.options(), reserved, missing);
        return supplies;
    }

    private void expandInput(Demand d, Input input, int missing, int edge, @Nullable Rule parent, int batches) {
        List<String> options = input.options();
        if (parent == null && input.equals(ProgressRoutes.ARROWS)) {
            // A normal arrow can be made directly or dropped by a skeleton.
            // Use special ammunition when available, never brew it unnecessarily.
            boolean local = options.stream().anyMatch(key -> !view.sources(key).isEmpty());
            for (String arrow : options)
                if (!view.sources(arrow).isEmpty() || !local && arrow.equals("arrow")
                        && (view.has("feather") || !view.sources("feather").isEmpty())
                        && (view.has("flint") || !view.sources("flint").isEmpty()))
                    enqueue(arrow, 1, d, edge);
            return;
        }
        if (input.equals(ProgressRoutes.POISON_ARROWS)) {
            // A real drop is always preferable. Don't expand a multi-step potion chain
            // when a nearby player kill can already supply the exact projectile.
            Point pickup = null;
            String projectile = "";
            for (String arrow : options) for (Point point : view.sources(arrow)) {
                if ((point.action == Action.PICK_UP || point.action == Action.TAKE)
                        && (pickup == null || view.distance(point.pos) < view.distance(pickup.pos))) {
                    pickup = point;
                    projectile = arrow;
                }
            }
            if (pickup != null) {
                suggest(d, pickup.action, pickup.source, projectile, 1, "", pickup.pos, 0);
                return;
            }
            String variant = ProgressRoutes.craftVariant(view);
            if (view.mobDrops && !ProgressRoutes.readyToCraft(view, variant)) {
                for (Point point : view.sources(ProgressRoutes.POISON_ARROW)) {
                    if (point.action != Action.HUNT || !point.source.equals(ProgressRoutes.BOGGED)) continue;
                    suggest(d, Action.HUNT, point.source, ProgressRoutes.POISON_ARROW, 1, "", point.pos,
                            huntCost(ProgressRoutes.POISON_ARROW));
                    return;
                }
                suggest(d, Action.FIND, ProgressRoutes.BOGGED, ProgressRoutes.POISON_ARROW, 1, "", null, 360);
            }
            enqueue(variant, 1, d, edge);
            return;
        }
        if (options.size() == 1) {
            String key = options.getFirst();
            if (key.startsWith("$")) prepare(d, key, edge);
            else enqueue(key, missing + view.count(key), d, edge, d.dyed, parent, batches);
            return;
        }
        // Every other colour is a usable container, but only the plain
        // container can be built from raw materials. Trace that one recipe
        // even when the dye wins the next step or only a log is in reach.
        String plain = parent == null ? "" : plainContainer(parent, input);
        if (!plain.isEmpty() && options.stream().allMatch(key -> view.sources(key).isEmpty())) {
            enqueue(plain, missing + view.count(plain), d, edge, true, parent, batches);
            return;
        }
        List<IngredientChoice.Supply> supplies = List.of();
        if (parent != null && parent.action() == Action.CRAFT) {
            supplies = conversions(parent, input, batches, missing);
            if (queueConversions(d, supplies, missing, edge, parent, batches)) return;
        }
        // Tags can contain hundreds of interchangeable inputs. Expand only alternatives with
        // a local source or a short conversion from something the runner can already reach.
        for (String option : options) {
            if (option.equals(d.key)) continue;
            if (!view.sources(option).isEmpty() || view.terrain.containsKey(option) || hasShortRoute(option)) {
                // Already held logs of another species reduce the plank deficit.
                // A conversion of this species is credited inside its own recipe,
                // unless there is a direct source (e.g. boards inside a placed box).
                int needed = missing;
                for (var supply : supplies)
                    if (!supply.rule().result().equals(option) || view.sources(option).stream().anyMatch(
                            p -> p.action != Action.HUNT && view.has(p.tool))) needed -= supply.quantity();
                enqueue(option, needed + view.count(option), d, edge, d.dyed, parent, batches);
            }
        }
    }

    // Stairs, slabs, carpets and similar products may be dyed either before or after
    // shaping. Only pursue the latter when a finished variant (or a whole batch of
    // its ingredients) is available. Otherwise the material recipe already accounts
    // for mixed colours, whereas each speculative shape demands another full batch.
    private @Nullable Input finishedVariants(Rule dye) {
        Input first = dye.inputs().get(0), second = dye.inputs().get(1);
        Input pigment = first.options().size() == 1 ? first : second;
        for (Rule shape : routes.forItem(dye.result())) {
            if (shape.action() != Action.CRAFT || recolour(shape)) continue;
            for (Input material : shape.inputs()) {
                if (material.options().size() != 1) continue;
                for (Rule tint : routes.forItem(material.options().getFirst())) {
                    if (recolour(tint) && tint.inputs().contains(pigment))
                        return pigment == first ? second : first;
                }
            }
        }
        return null;
    }

    private boolean availableVariant(String item) {
        if (view.has(item) || !view.sources(item).isEmpty()) return true;
        for (Rule rule : routes.forItem(item)) {
            if (rule.action() != Action.CRAFT || recolour(rule)) continue;
            if (stocked(available, rule, 1)) return true;
        }
        return false;
    }

    static @Nullable Point nearestBox(View view, String key, int missing) {
        Point nearest = null;
        int count = 0;
        for (Point point : view.sources(key)) {
            if (!point.boxed(key)) continue;
            count += point.yield;
            if (nearest == null || view.distance(point.pos) < view.distance(nearest.pos)) nearest = point;
        }
        return count >= missing ? nearest : null;
    }

    private static boolean quick(Rule rule) {
        return rule.action() == Action.CRAFT || rule.action() == Action.CUT;
    }

    private boolean localInput(Rule rule) {
        for (Input input : rule.inputs()) {
            if (input.reusable()) continue;
            for (String item : input.options()) {
                if (!view.sources(item).isEmpty() || view.terrain.containsKey(item)) return true;
            }
        }
        return false;
    }

    private CraftStock.Coverage coverage(Rule rule, int batches, boolean dyed) {
        if (available != view) {
            var carried = coverage(rule, batches, dyed, view);
            if (carried.complete() || stockBudget <= 0) return carried;
        }
        return coverage(rule, batches, dyed, available);
    }

    private CraftStock.Coverage coverage(Rule rule, int batches, boolean dyed, View stock) {
        int budget = Math.min(64, stockBudget);
        var ledger = new CraftStock(routes, stock);
        var result = ledger.branches(rule, batches, view, dyed, budget);
        stockBudget -= Math.max(1, budget - ledger.remaining());
        return result;
    }

    static String plainContainer(Rule rule, Input input) {
        if (input.options().size() < 2) return "";
        String plain = rule.result().endsWith("_bundle") ? "bundle"
                : rule.result().endsWith("_shulker_box") ? "shulker_box" : "";
        return !plain.isEmpty() && input.options().contains(plain) && recolour(rule) ? plain : "";
    }

    static boolean recolour(Rule rule) {
        if (rule.action() != Action.CRAFT || rule.inputs().size() != 2 || rule.result().endsWith("_dye")) return false;
        var a = rule.inputs().get(0).options();
        var b = rule.inputs().get(1).options();
        return a.size() == 1 && a.getFirst().endsWith("_dye") && b.size() > 1
                || b.size() == 1 && b.getFirst().endsWith("_dye") && a.size() > 1;
    }

    private boolean hasShortRoute(String item) {
        for (var rule : routes.forItem(item)) {
            if (rule.action() != Action.CRAFT && rule.action() != Action.COOK || recolour(rule)) continue;
            for (Input in : rule.inputs()) {
                if (in.reusable() || in.options().size() > 16) continue;
                for (String key : in.options()) if (view.has(key) || !view.sources(key).isEmpty()) return true;
            }
        }
        return false;
    }

    /** Only the unsatisfied part is left to find, including on an empty search. */
    @Nullable Hint search(Goal goal) {
        for (Target target : goal.targets()) {
            String key = target.item();
            int missing = target.count() - view.count(key);
            for (Rule swap : routes.exchanges(key)) {
                if (!view.station(swap.station())) continue;
                var input = swap.inputs().getFirst();
                missing -= view.count(input.options().getFirst()) / input.count() * swap.yield();
            }
            if (missing > 0)
                return new Hint(goal.slot(), key, Action.FIND, key, key, missing, "", null, 1000, 0);
        }
        return null;
    }

    /** Universal opening only supplements card actions. Direct goals always beat tool setup. */
    public @Nullable Hint starter() {
        if (view.has("$pick0")) return null;
        for (Point pick : view.sources("$pick0"))
            if (pick.action == Action.TAKE) return opening(pick, 1);
        if (view.count("$planks") >= 4 && !view.station("crafting_table"))
            return opening(Action.CRAFT, "$planks", "crafting_table", 1, null);
        if (view.station("crafting_table") && view.count("$planks") >= 3 && view.count("stick") >= 2)
            return opening(Action.CRAFT, "$planks", "wooden_pickaxe", 1, view.blocks.get("crafting_table"));
        if (view.has("$log")) {
            for (String key : view.bag.keySet()) {
                if (key.endsWith("_planks") || key.startsWith("$")) continue;
                String plank = plankFor(key);
                if (plank != null) return opening(Action.CRAFT, key, plank, 4, null);
            }
        }
        if (view.count("$planks") >= 2 && view.count("stick") < 2)
            return opening(Action.CRAFT, "$planks", "stick", 4, null);
        var source = view.sources("$log").stream().filter(p -> view.has(p.tool))
                .min(Comparator.comparingDouble(p -> view.distance(p.pos))).orElse(null);
        int missing = (view.station("crafting_table") ? 0 : 4) + (view.count("stick") >= 2 ? 0 : 2)
                + 3 - view.count("$planks");
        if (source != null) return opening(source, Math.max(1, Math.ceilDiv(missing, 4)));
        var plank = view.sources("$planks").stream().filter(p -> view.has(p.tool))
                .min(Comparator.comparingDouble(p -> view.distance(p.pos))).orElse(null);
        if (plank != null) return opening(plank, Math.max(1, missing));
        for (String kind : List.of("$log", "$planks")) {
            for (var material : view.terrain.getOrDefault(kind, List.of())) {
                if (view.has(material.tool()))
                    return new Hint(0, "wooden_pickaxe", Action.EXPLORE, material.source(), kind,
                            Math.max(1, kind.equals("$log") ? Math.ceilDiv(missing, 4) : missing), "", null, 340, 0);
            }
        }
        return new Hint(0, "wooden_pickaxe", Action.FIND, "$log", "$log",
                Math.max(1, Math.ceilDiv(missing, 4)), "", null, 550, 0);
    }

    private Hint opening(Point point, int count) {
        int available = point.action == Action.TAKE ? Math.min(count, point.yield) : count;
        return opening(point.action, point.source, point.product(point.source), available, point.pos);
    }

    private String plankFor(String key) {
        for (String suffix : List.of("_log", "_wood", "_hyphae", "_stem")) {
            if (key.endsWith(suffix)) {
                String wood = key.startsWith("stripped_") ? key.substring(9) : key;
                return wood.substring(0, wood.length() - suffix.length()) + "_planks";
            }
        }
        return null;
    }

    private @Nullable Hint opening(Action action, String source, String output, int n, @Nullable BlockPos pos) {
        // Don't split one log or build a table out of boards reserved for
        // a card. Its own suggestion knows the batch size and any shortage.
        if (action == Action.CRAFT && woodForCard) return null;
        String station = action == Action.CRAFT && output.equals("wooden_pickaxe") ? "crafting_table" : "";
        return new Hint(0, "wooden_pickaxe", action, source, output, n, station, pos,
                action == Action.CRAFT ? 16 : 35, 0);
    }
}
