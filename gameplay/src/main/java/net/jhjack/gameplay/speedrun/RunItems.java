package net.jhjack.gameplay.speedrun;

import java.util.HashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Block;

/** Use registry ids, not translated text. Potions and Silk Touch must retain their components. */
public final class RunItems {
    private RunItems() {}
    public static String key(Identifier id) {
        return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
    }
    public static String id(Item item) { return key(BuiltInRegistries.ITEM.getKey(item)); }
    public static String block(Block block) { return key(BuiltInRegistries.BLOCK.getKey(block)); }

    public static String key(ItemStack stack) {
        if (stack.isEmpty()) return "";
        String item = id(stack.getItem());
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        if (potion != null && potion.potion().isPresent()) {
            return item + "#" + potion.potion().get().unwrapKey().map(k -> key(k.identifier())).orElse("");
        }
        if (stack.is(Items.ENCHANTED_BOOK)
                && silk(stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY))) {
            return Routes.SILK_BOOK;
        }
        return item;
    }

    static boolean silk(ItemEnchantments enchants) {
        return enchants.keySet().stream().anyMatch(holder -> holder.is(Enchantments.SILK_TOUCH));
    }

    public static Map<String, Integer> inventory(ServerPlayer player) {
        return inspect(player).all();
    }

    record Packed(String container, ItemStack stack) {}
    record Bag(Map<String, Integer> all, Map<String, Integer> loose, List<Packed> packed) {}

    static Bag inspect(ServerPlayer player) {
        List<ItemStack> loose = new ArrayList<>();
        List<Packed> inside = new ArrayList<>();
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); ++i)
            collect(inventory.getItem(i), loose, inside);
        // A pickup removes the stack from its slot immediately. The active menu
        // owns the cursor even over a chest. Never count the chest's slots.
        collect(player.containerMenu.getCarried(), loose, inside);
        var direct = count(player, loose);
        if (inside.isEmpty()) return new Bag(direct, direct, List.of());
        for (var entry : inside) loose.add(entry.stack());
        return new Bag(count(player, loose), direct, List.copyOf(inside));
    }

    private static void collect(ItemStack outer, List<ItemStack> loose, List<Packed> inside) {
        if (outer.isEmpty()) return;
        loose.add(outer);
        if (outer.has(DataComponents.BUNDLE_CONTENTS) || outer.has(DataComponents.CONTAINER)) {
            StoredItems.each(outer, stack -> {
                if (stack != outer) inside.add(new Packed(id(outer.getItem()), stack));
            });
        }
    }

    private static Map<String, Integer> count(ServerPlayer player, List<ItemStack> stacks) {
        var items = new HashMap<String, Integer>();
        var silkEntry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.SILK_TOUCH);
        int bookCost = 0;
        for (var stack : stacks) {
            String id = id(stack.getItem());
            String specific = key(stack);
            int n = stack.getCount();
            items.merge(id, n, Integer::sum);
            if (!specific.equals(id)) items.merge(specific, n, Integer::sum);
            ProgressTools.each(stack, ability -> items.put(ability, 1));
            if (stack.is(ItemTags.LOGS)) items.merge("$log", n, Integer::sum);
            if (stack.is(ItemTags.PLANKS)) items.merge("$planks", n, Integer::sum);
            if (specific.equals(Routes.SILK_BOOK)) {
                int cost = stack.getOrDefault(DataComponents.REPAIR_COST, 0);
                bookCost = items.containsKey("$bookSeen") ? Math.min(bookCost, cost) : cost;
                items.put("$bookSeen", 1);
            }
            // Do not ask the runner to burn a tool, workbench or the input itself.
            if (stack.has(DataComponents.COOKING_FUEL) && !stack.isDamageableItem()
                    && !Routes.STATIONS.contains(id)) {
                items.merge("$fuel", n, Integer::sum);
                items.merge("$fuel/" + id, n, Integer::sum);
            }
            if (stack.isDamageableItem()) items.put("$damageable", 1);
            if (stack.isEnchantable() && !stack.isEnchanted()) items.put("$enchantable", 1);
            if (stack.is(ItemTags.AXES)) items.put("$axe", 1);
            if (stack.is(ItemTags.SHOVELS)) items.put("$shovel", 1);
            if (stack.is(ItemTags.HOES)) items.put("$hoe", 1);
            if (stack.is(ItemTags.PICKAXES)) {
                int tier = StoredItems.tier(stack);
                boolean silk = silk(stack.getEnchantments());
                boolean compatible = !silk && silkEntry.isPresent() && silkEntry.get().value().isSupportedItem(stack)
                        && stack.getEnchantments().keySet().stream().allMatch(e -> Enchantment.areCompatible(silkEntry.get(), e));
                int fee = compatible ? Math.max(1, silkEntry.get().value().getAnvilCost() / 2)
                        + stack.getOrDefault(DataComponents.REPAIR_COST, 0) : 0;
                for (int t = 0; t <= tier; t++) {
                    items.put("$pick" + t, 1);
                    items.put((silk ? "$silk" : "$plain") + t, 1);
                    if (compatible) items.merge("$silkFee" + t, fee, Integer::min);
                    if (!stack.isEnchanted() && stack.isEnchantable()) items.put("$newPick" + t, 1);
                }
            }
            if (stack.isEnchanted() && silk(stack.getEnchantments())) items.put(Routes.SILK, 1);
        }
        if (bookCost > 0) items.put("$bookTax", bookCost);
        if (items.containsKey("shears") || items.containsKey(Routes.SILK)) items.put("$shear_or_silk", 1);
        if (player.experienceLevel > 0) items.put("$xp", player.experienceLevel);
        return Map.copyOf(items);
    }
}
