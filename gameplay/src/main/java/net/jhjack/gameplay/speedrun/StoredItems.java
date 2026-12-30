package net.jhjack.gameplay.speedrun;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/** Read only the contents attached to the item. Never open or roll a loot table. */
public final class StoredItems {
    private StoredItems() {}

    public static void each(ItemStack stack, Consumer<ItemStack> visitor) {
        each(stack, visitor, 512);
    }

    /** The root has no parent. Each child refers to the same container instance visited earlier. */
    public static void eachWithParent(ItemStack stack, BiConsumer<ItemStack, @Nullable ItemStack> visitor) {
        visit(stack, null, visitor, 0, 512);
    }

    // A scan through many container slots shares a single recursion budget.
    static int each(ItemStack stack, Consumer<ItemStack> visitor, int remaining) {
        return visit(stack, null, (item, parent) -> visitor.accept(item), 0, remaining);
    }

    private static int visit(ItemStack stack, @Nullable ItemStack parent,
                             BiConsumer<ItemStack, @Nullable ItemStack> visitor, int depth, int remaining) {
        if (stack.isEmpty() || remaining <= 0) return remaining;
        visitor.accept(stack, parent);
        --remaining;
        if (depth >= 8) return remaining;
        var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) for (var entry : bundle.items()) {
            if (remaining == 0) break;
            remaining = visit(entry.create(), stack, visitor, depth + 1, remaining);
        }
        var contents = stack.get(DataComponents.CONTAINER);
        if (contents != null) for (var entry : contents.nonEmptyItems()) {
            if (remaining == 0) break;
            remaining = visit(entry.create(), stack, visitor, depth + 1, remaining);
        }
        return remaining;
    }

    static int tier(ItemStack stack) {
        if (stack.isCorrectToolForDrops(Blocks.ANCIENT_DEBRIS.defaultBlockState())) return 3;
        if (stack.isCorrectToolForDrops(Blocks.DIAMOND_ORE.defaultBlockState())) return 2;
        if (stack.isCorrectToolForDrops(Blocks.IRON_ORE.defaultBlockState())) return 1;
        return 0;
    }

    public static boolean matches(ItemStack stack, String key) {
        if (stack.isEmpty() || key == null || key.isEmpty()) return false;
        if (!key.startsWith("$")) return key.equals(key.indexOf('#') < 0
                ? RunItems.id(stack.getItem()) : RunItems.key(stack));
        return switch (key) {
            case "$log" -> stack.is(ItemTags.LOGS);
            case "$planks" -> stack.is(ItemTags.PLANKS);
            case "$axe" -> stack.is(ItemTags.AXES);
            case "$hoe" -> stack.is(ItemTags.HOES);
            case "$shovel" -> stack.is(ItemTags.SHOVELS);
            case "$damageable" -> stack.isDamageableItem();
            case "$enchantable", "$fresh" -> stack.isEnchantable() && !stack.isEnchanted();
            case "$fuel" -> stack.has(DataComponents.COOKING_FUEL) && !stack.isDamageableItem()
                    && !Routes.STATIONS.contains(RunItems.id(stack.getItem()));
            case "$silk" -> RunItems.silk(stack.getEnchantments());
            case "$shear_or_silk" -> stack.is(Items.SHEARS) || RunItems.silk(stack.getEnchantments());
            case "$charged_arrow", "$charged_poison", "$charged_piercing", "$named_tag", "$piercing",
                    "$plain_crossbow", "$piercing_book" -> ProgressTools.matches(stack, key);
            default -> {
                if (!stack.is(ItemTags.PICKAXES)) yield false;
                int end = key.length() - 1, required = key.charAt(end) - '0';
                if (required < 0 || required > 3 || tier(stack) < required) yield false;
                yield switch (key.substring(0, end)) {
                    case "$pick" -> true;
                    case "$newPick" -> !stack.isEnchanted() && stack.isEnchantable();
                    case "$silk" -> RunItems.silk(stack.getEnchantments());
                    case "$plain" -> !RunItems.silk(stack.getEnchantments());
                    default -> false;
                };
            }
        };
    }
}
