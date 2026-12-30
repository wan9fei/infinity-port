package net.jhjack.gameplay.speedrun;

import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.RunItems.Bag;
import net.jhjack.gameplay.speedrun.RunPlanner.Goal;
import net.jhjack.gameplay.speedrun.RunPlanner.Hint;
import org.jspecify.annotations.Nullable;

/** Packed supplies suppress duplicate gathering, but cannot be used directly in a recipe. */
final class PackedSteps {
    private PackedSteps() {}

    static @Nullable Hint objective(Goal goal, Bag bag) {
        if (!bag.packed().isEmpty()) for (var target : goal.targets()) {
            String key = target.item();
            if (bag.all().getOrDefault(key, 0) < target.count()) continue;
            var take = unpack(bag, goal.slot(), key, List.of(key), target.count());
            if (take != null) return take;
        }
        return null;
    }

    static int starterCount(Hint step) {
        return switch (step.product()) {
            case "crafting_table" -> 4;
            case "wooden_pickaxe" -> 3;
            case "stick" -> 2;
            default -> 1;
        };
    }

    static Hint before(Hint step, Bag bag, Routes routes, RunPlanner.View view, Map<String, Integer> inputs) {
        if (!bag.packed().isEmpty() && step.target().startsWith("^")
                && (step.action() == Action.PROGRESS || step.action() == Action.ENCHANT
                || step.action() == Action.FIND && (step.subject().startsWith("!")
                        || step.subject().startsWith("$pair_")))) {
            var task = routes.activity(step.target(), view);
            if (task != null) for (var input : task.items()) {
                var take = unpack(bag, step.slot(), step.target(), input.options(), input.count());
                if (take != null) return take;
            }
        }
        return before(step, bag, routes, inputs);
    }

    static Hint before(Hint step, Bag bag, Routes routes) {
        return before(step, bag, routes, Map.of());
    }

    private static Hint before(Hint step, Bag bag, Routes routes, Map<String, Integer> inputs) {
        if (bag.packed().isEmpty() || step.action() == Action.TAKE) return step;
        if (step.action() == Action.GROW && step.pos() == null) {
            var substrate = unpack(bag, step.slot(), step.target(), List.of(step.subject()), 1);
            if (substrate != null) return substrate;
        }
        if (!step.station().isEmpty() && (step.pos() == null || step.station().startsWith("$")
                || step.action() == Action.USE || step.action() == Action.GROW
                || step.station().equals("shears"))) {
            var tool = unpack(bag, step.slot(), step.target(), List.of(step.station()), 1);
            if (tool != null) return tool;
        }
        if (step.action() == Action.COLLECT || step.action() == Action.MINE || step.action() == Action.PICK_UP)
            return step;
        if (step.action() == Action.CRAFT && step.subject().equals("$planks")) {
            // The starter groups plank types, whereas real crafting rules list each wood species.
            var planks = unpack(bag, step.slot(), step.target(), List.of("$planks"), starterCount(step));
            if (planks != null) return planks;
            if (step.product().equals("wooden_pickaxe")) {
                var sticks = unpack(bag, step.slot(), step.target(), List.of("stick"), 2);
                if (sticks != null) return sticks;
            }
            return step;
        }
        if (step.action() == Action.REFUEL || step.action() == Action.COOK && !step.station().equals("campfire")) {
            var fuel = unpack(bag, step.slot(), step.target(), List.of("$fuel"), 1);
            if (fuel != null) return fuel;
        }
        if (!inputs.isEmpty()) {
            for (var entry : inputs.entrySet()) {
                var take = unpack(bag, step.slot(), step.target(), List.of(entry.getKey()), entry.getValue());
                if (take != null) return take;
            }
            return step;
        }
        for (var rule : routes.forItem(step.product())) {
            if (rule.action() != step.action() || !rule.station().equals(step.station())
                    || !rule.inputs().getFirst().options().contains(step.subject())) continue;
            for (var input : rule.inputs()) {
                if (step.pos() != null && rule.station().isEmpty() && input == rule.inputs().getFirst()
                        && step.action() != Action.CRAFT) continue;
                int count = input.count() * (input.reusable() ? 1 : Math.ceilDiv(step.count(), rule.yield()));
                if (step.action() == Action.CUT || input.options().size() == 1) {
                    var take = unpack(bag, step.slot(), step.target(), step.action() == Action.CUT
                            ? List.of(step.subject()) : input.options(), count);
                    if (take != null) return take;
                    continue;
                }
                // Reserve the same types as the highlight pass. A few loose
                // spruce planks do not reduce a chosen stack of 32 packed oak.
                var order = new java.util.ArrayList<>(input.options());
                order.sort(java.util.Comparator.<String>comparingInt(key -> bag.all().getOrDefault(key, 0))
                        .reversed().thenComparing(java.util.Comparator.naturalOrder()));
                for (String key : order) {
                    int used = Math.min(count, bag.all().getOrDefault(key, 0));
                    if (used == 0) continue;
                    var take = unpack(bag, step.slot(), step.target(), List.of(key), used);
                    if (take != null) return take;
                    count -= used;
                    if (count == 0) break;
                }
            }
            break;
        }
        return step;
    }

    private static @Nullable Hint unpack(Bag bag, int slot, String target, List<String> options, int count) {
        for (var key : options) {
            count -= bag.loose().getOrDefault(key, 0);
            if (count <= 0) return null;
        }
        for (var entry : bag.packed()) {
            for (var key : options) {
                if (StoredItems.matches(entry.stack(), key)) {
                    return new Hint(slot, target, Action.TAKE, entry.container(), RunItems.key(entry.stack()),
                            Math.min(count, entry.stack().getCount()), "", null, -5, 0);
                }
            }
        }
        return null;
    }
}
