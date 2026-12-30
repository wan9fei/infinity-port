package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.RunPlanner.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.SpeedWire.Reason;
import net.minecraft.core.BlockPos;

/** Carried stock and reachable boxes determine what to keep. The live planner
 * independently chooses where to go. Rebuild only when an input changes. */
final class InventoryGuide {
    record Key(List<Goal> goals, Map<String, Integer> bag, Map<String, Integer> boxes,
               int disabled, Speedrun.Focus focus, boolean collectFirst, boolean fullCraft, boolean upgrades) {
        Key {
            goals = List.copyOf(goals);
            bag = Map.copyOf(bag);
            boxes = Map.copyOf(boxes);
        }
    }

    private final Key key;
    private final Routes routes;
    private final View stock;
    private final RunPlanner planner;
    private final Map<Integer, List<Hint>> actions = new LinkedHashMap<>();
    private final MaterialReasons reasons;
    private int next;
    private Map<String, Integer> needs;
    private Map<String, List<Reason>> details;

    InventoryGuide(Routes routes, Key key) {
        this.key = key;
        this.routes = routes;
        var sources = new HashMap<String, List<Point>>();
        // Boxes are external sources. Do not credit a stack towards a craft
        // until the runner has taken it. Distances never break recipe ties.
        key.boxes.forEach((item, count) -> sources.put(item, List.of(new Point(BlockPos.ZERO,
                "shulker_box", Routes.Action.TAKE, "", count))));
        stock = new View(key.bag, sources, Map.of(), BlockPos.ZERO);
        planner = new RunPlanner(routes, stock, key.collectFirst, key.fullCraft);
        planner.inventoryMode();
        reasons = planner.explanations();
    }

    boolean matches(Routes book, Key current) { return book == routes && current.equals(key); }

    // Charge cache misses to the same per-tick budget as the live search.
    boolean work(long deadline) {
        if (details != null) return true;
        var focus = key.focus;
        while (next < key.goals.size()) {
            if (System.nanoTime() >= deadline) return false;
            var goal = focus.restrict(key.goals.get(next++));
            if ((slotBit(goal.slot()) & key.disabled) != 0) continue;
            boolean pinned = goal.slot() == focus.slot() && focus.action() != null;
            var plan = pinned ? planner.plan(goal, h -> focus.matches(SpeedWire.Step.of(h))) : planner.plan(goal);
            actions.put(goal.slot(), plan.choices());
            var selected = new HashMap<String, Routes.Rule>();
            planner.recordRecipes(selected);
            reasons.include(goal, selected, plan.best());
        }
        if (needs == null) {
            if (System.nanoTime() >= deadline) return false;
            var marked = new LinkedHashMap<>(focus.slot() == 0 ? planner.finishBoard(actions) : planner.useful());
            for (var row : actions.entrySet()) {
                if (row.getValue().isEmpty()) continue;
                Hint h = row.getValue().getFirst();
                if (row.getKey() == focus.slot() && focus.action() != null)
                    for (var choice : row.getValue()) if (focus.matches(SpeedWire.Step.of(choice))) { h = choice; break; }
                var inputs = planner.inputsFor(h, marked);
                for (var entry : inputs.entrySet()) marked.merge(entry.getKey(), entry.getValue(), Math::max);
                reasons.action(h, inputs);
            }
            if (focus.slot() == 0 && !actions.isEmpty()) {
                var starter = planner.starter();
                if (starter != null && starter.action() == Routes.Action.CRAFT) {
                    var parts = new HashMap<String, Integer>();
                    parts.put(starter.subject(), PackedSteps.starterCount(starter));
                    if (starter.product().equals("wooden_pickaxe")) parts.put("stick", 2);
                    parts.forEach((k, n) -> marked.merge(k, n, Math::max));
                    reasons.auxiliary("开局工具", starter, parts);
                }
                if (key.upgrades) {
                    var upgrade = UpgradePlan.choose(stock, routes, null);
                    if (upgrade != null) {
                        upgrade.materials().forEach((k, n) -> marked.merge(k, n, Math::max));
                        reasons.auxiliary("装备升级", upgrade.step(), upgrade.materials());
                    }
                }
            }
            needs = Map.copyOf(marked);
        }
        if (!reasons.work(needs, deadline)) return false;
        details = reasons.result();
        return true;
    }

    Map<String, List<Reason>> details() { return details; }

    // No world source can add or remove a held key. A chest can still
    // contribute the shortfall of a material already selected for the bag.
    Map<String, Integer> apply(Map<String, Integer> live) {
        var result = new LinkedHashMap<String, Integer>();
        for (var entry : needs.entrySet())
            if (stock.has(entry.getKey())) result.put(entry.getKey(), entry.getValue());
        for (var entry : live.entrySet()) {
            if (result.size() >= 512) break;
            if (!stock.has(entry.getKey())) result.put(entry.getKey(), entry.getValue());
        }
        return Map.copyOf(result);
    }
}
