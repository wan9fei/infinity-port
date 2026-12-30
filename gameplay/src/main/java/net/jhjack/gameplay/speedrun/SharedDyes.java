package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/** Two separate tile searches can both spend the same flower. Reconcile only
 * the selected recipes, after every enabled tile has contributed its needs. */
final class SharedDyes {
    private record Claim(int slot, String target, int count) {}
    private static final class Demand {
        final Map<Integer, Claim> claims = new LinkedHashMap<>();
        final Map<String, Integer> charged = new HashMap<>();
    }

    private final Map<String, Demand> dyes = new LinkedHashMap<>();
    private final Map<String, Integer> materials = new HashMap<>();
    private final Routes routes;
    private final View view;
    private @Nullable Goal goal;
    private String target;

    SharedDyes(Routes routes, View view) {
        this.routes = routes;
        this.view = view;
    }

    void start(Goal goal, Target root) {
        this.goal = goal;
        target = root.item();
        require(target, root.count());
    }

    void end() { goal = null; }

    int relatedSlots(String key) { return materials.getOrDefault(key, 0); }

    // Remember only the ingredients actually selected to cover this dye.
    // A red tulip should not point at every tile that might use a red dye.
    private void link(String key, int slots) {
        materials.merge(key, slots, (a, b) -> a | b);
    }

    private void require(String key, int n) {
        if (goal == null || !key.endsWith("_dye")) return;
        var dye = dyes.computeIfAbsent(key, ignored -> new Demand());
        var prior = dye.claims.get(goal.slot());
        if (prior != null) {
            // A one-of group can finish on either child. Never charge both.
            if (goal.remaining() >= goal.targets().size()) n += prior.count;
            else if (n <= prior.count) return;
        }
        dye.claims.put(goal.slot(), new Claim(goal.slot(), target, n));
    }

    void trace(Rule rule, int batches) {
        // A supplemental CRAFT action may trace an ingredient already paid for
        // by another tile's spare batch. Remove that charge as well before
        // reallocating the real inventory, but do not count a new goal.
        var dye = rule.result().endsWith("_dye") ? dyes.computeIfAbsent(rule.result(), ignored -> new Demand()) : null;
        if (goal == null && dye == null) return;
        for (var input : rule.inputs()) {
            if (input.reusable() || input.options().size() != 1) continue;
            String source = input.options().getFirst();
            require(source, input.count() * batches);
            if (dye != null) dye.charged.merge(source, input.count() * batches, Integer::sum);
        }
    }

    boolean handles(String key) {
        var dye = dyes.get(key);
        if (dye == null || dye.claims.size() < 2 || routes.forItem(key).isEmpty()) return false;
        // Never bypass the main planner's mixing, brewing, reversible storage
        // or furnace logic. Only pool dyes made directly from one raw item.
        for (Rule rule : routes.forItem(key)) {
            if (rule.action() != Action.CRAFT || rule.inputs().size() != 1 || !rule.station().isEmpty()) return false;
            Input input = rule.inputs().getFirst();
            if (input.reusable() || input.count() != 1 || input.options().size() != 1) return false;
            for (var prior : routes.forItem(input.options().getFirst()))
                if (prior.action() != Action.GROW) return false;
        }
        return true;
    }

    void resolve(Map<String, Integer> result, Consumer<Hint> accept, boolean inventoryMode) {
        dyes.forEach((key, dye) -> {
            if (!handles(key)) return;
            int total = 0, largest = 0, slots = 0;
            Claim owner = null;
            for (Claim claim : dye.claims.values()) {
                slots |= RunPlanner.slotBit(claim.slot);
                total += claim.count;
                largest = Math.max(largest, claim.count);
                if (owner == null || claim.slot > owner.slot) owner = claim;
            }
            // Reallocate just the inputs traced for this dye, leaving unrelated
            // needs for flowers intact. Credit batch yields and mixed stock.
            link(key, slots);
            dye.charged.forEach((source, count) ->
                    result.computeIfPresent(source, (k, n) -> n > count ? n - count : null));
            int missing = total - view.count(key);
            for (var supply : IngredientChoice.conversions(routes, view, List.of(key), result, missing)) {
                for (String source : supply.inputs().keySet()) link(source, slots);
                supply.inputs().forEach((k, n) -> result.merge(k, n, Integer::sum));
                missing -= supply.quantity();
            }
            if (missing <= 0 || owner == null) return;
            Hint next = nearest(owner, key, 1, missing, null);
            for (var rule : routes.forItem(key))
                next = nearest(owner, rule.inputs().getFirst().options().getFirst(), rule.yield(), missing, next);
            if (inventoryMode && next == null && dye.charged.size() == 1) {
                String held = dye.charged.keySet().iterator().next();
                if (view.has(held)) for (Rule rule : routes.forItem(key)) {
                    if (rule.inputs().getFirst().options().contains(held)) {
                        result.merge(held, Math.ceilDiv(missing, rule.yield()), Integer::sum);
                        break;
                    }
                }
            }
            if (next != null && !key.equals(next.product())) {
                link(next.product(), slots);
                result.merge(next.product(), next.count(), Integer::sum);
            }
            // If a single tile was already short, its normal search still owns
            // the move (e.g. fertilising a rose bush or a planted beetroot).
            if (total - missing < largest) return;
            accept.accept(next != null ? next : new Hint(owner.slot, owner.target, Action.FIND,
                    key, key, missing, "", null, 70, 2));
        });
    }

    private @Nullable Hint nearest(Claim owner, String key, int yield, int missing, @Nullable Hint best) {
        for (Point point : view.sources(key)) {
            if (point.action() != Action.COLLECT && point.action() != Action.MINE
                    && point.action() != Action.PICK_UP && point.action() != Action.TAKE) continue;
            if (!view.has(point.tool()) || best != null && view.distance(point.pos()) >= view.distance(best.pos())) continue;
            int n = Math.ceilDiv(missing, yield);
            n = point.action() == Action.TAKE || point.action() == Action.PICK_UP ? Math.min(n, point.yield())
                    : Math.ceilDiv(n, Math.max(1, point.yield()));
            // This shortage exists only on the combined board. It is a direct
            // collection objective there, irrespective of which tile displays it.
            best = new Hint(owner.slot, owner.target, point.action(), point.source(), point.product(key), n,
                    point.tool(), point.pos(), 0, 0);
        }
        return best;
    }
}
