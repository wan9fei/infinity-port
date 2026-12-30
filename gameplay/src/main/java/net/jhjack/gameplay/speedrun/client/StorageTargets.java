package net.jhjack.gameplay.speedrun.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.RunItems;
import net.jhjack.gameplay.speedrun.StoredItems;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** The same stack can be useful in our backpack but redundant in a loot chest. */
final class StorageTargets {
    private final Map<String, Integer> needs;
    private final List<String> groups;
    private final Map<String, Integer> held = new HashMap<>();
    private final ItemStack[] inventory;
    private final ItemStack cursor;
    // Associate a chosen tool with its actual slot or outer container. Two
    // identical axes in different slots should not both be marked.
    private final Map<ItemStack, List<ItemStack>> selected = new IdentityHashMap<>();
    private final Map<ItemStack, Mark> marks = new IdentityHashMap<>();
    private record Candidate(ItemStack root, ItemStack stack, String id, boolean loose) {}

    StorageTargets(Container bag, ItemStack carried, Map<String, Integer> needs) {
        this.needs = needs;
        groups = needs.keySet().stream().filter(k -> k.startsWith("$")).sorted().toList();
        var candidates = new HashMap<String, List<Candidate>>();
        var parents = new IdentityHashMap<ItemStack, ItemStack>();
        for (String group : groups) candidates.put(group, new ArrayList<>());
        cursor = carried.copy();
        inventory = new ItemStack[bag.getContainerSize()];
        for (int i = 0; i < inventory.length; i++) {
            var root = bag.getItem(i);
            inventory[i] = root.copy();
            count(root, inventory[i], candidates, parents);
        }
        count(carried, cursor, candidates, parents);
        // Satisfy the narrowest tool requirements first. A pick suitable for
        // diamond ore can also cover a request for any pick.
        groups.stream().sorted(Comparator.comparingInt(g -> candidates.get(g).size()))
                .forEach(group -> select(group, candidates.get(group)));
        // Mark the intermediate bundles of the winning stacks only. Resolve
        // their paths here so drawing previews never has to scan them again.
        if (!parents.isEmpty()) for (var choices : selected.values()) {
            for (int i = 0; i < choices.size(); i++) {
                var parent = parents.get(choices.get(i));
                if (parent != null && !choices.contains(parent)) choices.add(parent);
            }
        }
    }

    boolean current(Container bag, ItemStack carried, Map<String, Integer> wanted) {
        if (!needs.equals(wanted) || !ItemStack.matches(cursor, carried) || inventory.length != bag.getContainerSize()) return false;
        for (int i = 0; i < inventory.length; i++) {
            var item = bag.getItem(i);
            if (!ItemStack.matches(inventory[i], item) || !known(item)) return false;
        }
        return known(carried);
    }

    private boolean known(ItemStack stack) {
        return groups.isEmpty() || stack.isEmpty() || selected.containsKey(stack);
    }

    private static boolean matches(ItemStack item, String group) {
        // Older servers sent $fuel for every active furnace route. A generic
        // fuel request must never light up buttons, wool, logs or furniture.
        if (group.equals("$fuel")) return switch (RunItems.id(item.getItem())) {
            case "coal", "charcoal", "coal_block", "dried_kelp_block" -> true;
            default -> false;
        };
        return StoredItems.matches(item, group);
    }

    private void count(ItemStack root, ItemStack sample, Map<String, List<Candidate>> candidates,
                       Map<ItemStack, ItemStack> parents) {
        if (root.isEmpty()) return;
        if (!groups.isEmpty()) selected.put(root, new ArrayList<>());
        StoredItems.eachWithParent(sample, (item, parent) -> {
            if (!groups.isEmpty() && parent != null && parent != sample) parents.put(item, parent);
            String id = RunItems.id(item.getItem());
            String key = RunItems.key(item);
            if (needs.containsKey(id)) held.merge(id, item.getCount(), Integer::sum);
            if (!key.equals(id) && needs.containsKey(key)) held.merge(key, item.getCount(), Integer::sum);
            for (String group : groups) {
                if (!matches(item, group)) continue;
                candidates.get(group).add(new Candidate(root, item, id, sample == item));
                held.merge(group, item.getCount(), Integer::sum);
            }
        });
    }

    private void select(String group, List<Candidate> options) {
        if (options.isEmpty()) return;
        if (!group.equals("$planks") && !group.equals("$log") && !group.equals("$fuel")) {
            Candidate tool = options.stream().min(Comparator
                    .comparing((Candidate c) -> group.equals("$axe") && StoredItems.matches(c.stack, "$silk"))
                    .thenComparing(c -> !selected.get(c.root).contains(c.stack) && !needs.containsKey(c.id))
                    .thenComparing(c -> !c.loose)
                    .thenComparing(c -> c.stack.getDamageValue())).orElseThrow();
            selected.get(tool.root).add(tool.stack);
            return;
        }
        // Choose by total per species, not by slot size. A split stack of one
        // wood type may already cover the whole craft. Keep exact needs aside.
        var amounts = new HashMap<String, Integer>();
        for (Candidate c : options) amounts.merge(c.id, c.stack.getCount(), Integer::sum);
        amounts.replaceAll((id, n) -> Math.max(0, n - needs.getOrDefault(id, 0)));
        held.put(group, amounts.values().stream().mapToInt(Integer::intValue).sum());
        options.sort(Comparator.comparingInt((Candidate c) -> -amounts.get(c.id))
                .thenComparing(Candidate::id).thenComparing(c -> !c.loose)
                .thenComparingInt(c -> -c.stack.getCount()));
        int need = needs.get(group);
        for (Candidate c : options) {
            int used = Math.min(amounts.get(c.id), c.stack.getCount());
            if (used <= 0) continue;
            selected.get(c.root).add(c.stack);
            amounts.put(c.id, amounts.get(c.id) - used);
            if ((need -= used) <= 0) break;
        }
    }

    boolean highlights(ItemStack item, boolean inBag) {
        return highlights(item, inBag, item);
    }

    boolean highlights(ItemStack item, boolean inBag, ItemStack outer) {
        if (item.isEmpty()) return false;
        var mark = marks.get(item);
        if (mark == null || !ItemStack.isSameItemSameComponents(mark.sample, item)) {
            // GUI previews create transient copies. Bound their lifetime without retaining screens.
            if (marks.size() >= 256) marks.clear();
            mark = new Mark(item.copy());
            marks.put(item, mark);
        }
        if (!inBag) return mark.missing;
        if (mark.useful) return true;
        var choices = selected.get(outer);
        if (choices == null || choices.isEmpty()) return false;
        if (outer == item) return true;
        // Bundle and shulker previews are copies. Match their full components
        // within the hovered container, not against tools in another slot.
        for (var choice : choices)
            if (ItemStack.isSameItemSameComponents(item, choice)) return true;
        return false;
    }

    private final class Mark {
        private final ItemStack sample;
        private boolean useful, missing;

        Mark(ItemStack sample) {
            this.sample = sample;
            StoredItems.each(sample, item -> {
                if (missing) return;
                check(RunItems.id(item.getItem()));
                check(RunItems.key(item));
                for (String group : groups) if (matches(item, group)) check(group);
            });
        }

        private void check(String key) {
            int amount = needs.getOrDefault(key, 0);
            if (amount <= 0) return;
            if (!key.startsWith("$")) useful = true;
            if (held.getOrDefault(key, 0) < amount) missing = true;
        }
    }
}
