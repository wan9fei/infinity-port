package net.jhjack.gameplay.speedrun.client;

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
    private final Map<ItemStack, Mark> marks = new IdentityHashMap<>();

    StorageTargets(Container bag, ItemStack carried, Map<String, Integer> needs) {
        this.needs = needs;
        groups = needs.keySet().stream().filter(k -> k.startsWith("$")).toList();
        cursor = carried.copy();
        StoredItems.each(cursor, this::count);
        inventory = new ItemStack[bag.getContainerSize()];
        for (int i = 0; i < inventory.length; i++) {
            inventory[i] = bag.getItem(i).copy();
            StoredItems.each(inventory[i], this::count);
        }
    }

    boolean current(Container bag, ItemStack carried, Map<String, Integer> wanted) {
        if (!needs.equals(wanted) || !ItemStack.matches(cursor, carried) || inventory.length != bag.getContainerSize()) return false;
        for (int i = 0; i < inventory.length; i++)
            if (!ItemStack.matches(inventory[i], bag.getItem(i))) return false;
        return true;
    }

    private void count(ItemStack item) {
        String id = RunItems.id(item.getItem());
        String key = RunItems.key(item);
        if (needs.containsKey(id)) held.merge(id, item.getCount(), Integer::sum);
        if (!key.equals(id) && needs.containsKey(key)) held.merge(key, item.getCount(), Integer::sum);
        for (String group : groups)
            if (StoredItems.matches(item, group)) held.merge(group, item.getCount(), Integer::sum);
    }

    boolean highlights(ItemStack item, boolean inBag) {
        if (item.isEmpty()) return false;
        var mark = marks.get(item);
        if (mark == null || !ItemStack.isSameItemSameComponents(mark.sample, item)) {
            // GUI previews create transient copies. Bound their lifetime without retaining screens.
            if (marks.size() >= 256) marks.clear();
            mark = new Mark(item.copy());
            marks.put(item, mark);
        }
        return inBag ? mark.useful : mark.missing;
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
                for (String group : groups) if (StoredItems.matches(item, group)) check(group);
            });
        }

        private void check(String key) {
            int amount = needs.getOrDefault(key, 0);
            if (amount <= 0) return;
            useful = true;
            if (held.getOrDefault(key, 0) < amount) missing = true;
        }
    }
}
