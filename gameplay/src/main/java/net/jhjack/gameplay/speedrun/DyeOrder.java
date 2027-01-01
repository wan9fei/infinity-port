package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Choose where to apply the dye before the search deduplicates demands by item.
 * Only compare two-step crafts when the bag can supply every non-dye ingredient. */
record DyeOrder(Rule recipe, String pigment, int dyes, @Nullable Tail tail) {
    private DyeOrder(Rule recipe, String pigment, int dyes) { this(recipe, pigment, dyes, null); }

    // The final incomplete batch can instead be dyed one piece at a time.
    // Keep the two real recipes separate for actions, costs and explanations.
    record Tail(Rule finish, int count, int bulk) {}

    // A table in a box or craftable from loose boards can support the
    // cheaper dye order. This view must never be used to execute a step.
    static @Nullable DyeOrder project(Routes routes, RunPlanner.View carried, RunPlanner.View stock,
                                      List<Rule> rules, int missing) {
        if (rules.stream().noneMatch(RunPlanner::recolour)) return null;
        if (!stock.station("crafting_table")) {
            for (Rule table : routes.forItem("crafting_table")) {
                if (table.action() != Action.CRAFT || !table.station().isEmpty()
                        || !RunPlanner.stocked(stock, table, 1)) continue;
                var stations = new java.util.HashMap<>(stock.blocks());
                stations.put("crafting_table", stock.origin());
                stock = new RunPlanner.View(stock.bag(), stock.nearby(), stations, stock.origin());
                break;
            }
        }
        return stock == carried ? null : choose(routes, stock, rules, missing);
    }

    static @Nullable DyeOrder choose(Routes routes, RunPlanner.View view, List<Rule> rules, int missing) {
        if (rules.size() < 2 || missing <= 0 || missing > 65536) return null;
        for (Rule dye : rules) {
            if (!RunPlanner.recolour(dye) || !view.station(dye.station())) continue;
            Input first = dye.inputs().getFirst(), second = dye.inputs().getLast();
            Input pigment = first.options().size() == 1 ? first : second;
            Input variants = first == pigment ? second : first;
            if (pigment.reusable() || variants.reusable()) continue;
            String colour = pigment.options().getFirst();
            for (Rule shape : rules) {
                if (shape.action() != Action.CRAFT || shape.inputs().size() != 1
                        || !view.station(shape.station())) continue;
                Input input = shape.inputs().getFirst();
                if (input.options().size() != 1 || input.reusable()) continue;
                String material = input.options().getFirst();
                int needed = Math.ceilDiv(missing, shape.yield()) * input.count() - view.count(material);
                if (needed <= 0) return new DyeOrder(shape, colour, 0);
                for (Rule tint : routes.forItem(material)) {
                    if (!RunPlanner.recolour(tint) || !tint.inputs().contains(pigment)
                            || !view.station(tint.station())) continue;
                    Input raw = tint.inputs().getFirst().equals(pigment)
                            ? tint.inputs().getLast() : tint.inputs().getFirst();
                    int early = Math.ceilDiv(needed, tint.yield());
                    int late = Math.ceilDiv(missing, dye.yield());
                    boolean before = held(view, raw) >= early * raw.count();
                    int left = late * variants.count() - held(view, variants);
                    if (early < late && (!before || view.count(colour) < early * pigment.count())) {
                        var split = split(routes, view, missing, shape, tint, dye, pigment, raw, variants);
                        if (split != null) return split;
                    }
                    if (before && early < late) return new DyeOrder(shape, colour, early * pigment.count());
                    // Only same-colour batches can be shaped without first paying dye.
                    // E.g. one red and two blue wool cannot make a red slab batch.
                    if (left > 0) {
                        for (var supply : IngredientChoice.conversions(routes, view, variants.options(), Map.of(), left))
                            left -= supply.quantity();
                    }
                    if (left <= 0) return new DyeOrder(dye, colour, late * pigment.count());
                    if (before) return new DyeOrder(shape, colour, early * pigment.count());
                }
            }
        }
        return null;
    }

    // Only stage a split after proving both portions are affordable. Requiring a
    // single stocked colour for a new tail batch prevents double-spending mixed
    // wool on the bulk part. With ample dye, save clicks by shaping one more batch.
    private static @Nullable DyeOrder split(Routes routes, RunPlanner.View view, int missing,
            Rule shape, Rule tint, Rule finish, Input pigment, Input raw, Input variants) {
        int tail = missing % shape.yield();
        if (tail == 0 || tail == missing || finish.yield() != 1 || variants.count() != 1
                || pigment.count() != 1 || raw.count() != 1 || tint.yield() != 1) return null;
        Input base = shape.inputs().getFirst();
        int toTint = Math.max(0, missing / shape.yield() * base.count() - view.count(base.options().getFirst()));
        String colour = pigment.options().getFirst();
        int dyes = toTint + tail;
        if (view.count(colour) < dyes || held(view, raw) < toTint) return null;
        if (held(view, variants) < tail) {
            var made = IngredientChoice.conversions(routes, view, variants.options(), Map.of(), tail);
            if (made.size() != 1 || made.getFirst().quantity() < tail || made.getFirst().inputs().size() != 1)
                return null;
            var source = made.getFirst().inputs().entrySet().iterator().next();
            if (!raw.options().contains(source.getKey())
                    || view.count(source.getKey()) < source.getValue() + toTint) return null;
        }
        return new DyeOrder(shape, colour, dyes, new Tail(finish, tail, missing - tail));
    }

    private static int held(RunPlanner.View view, Input slot) {
        int n = 0;
        for (String key : slot.options()) n += view.count(key);
        return n;
    }
}
