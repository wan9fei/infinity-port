package net.jhjack.gameplay.speedrun;

import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Capabilities must belong to one physical stack. In particular a charged
 * crossbow and a separate piercing crossbow do not make a loaded piercing bow. */
final class ProgressTools {
    private ProgressTools() {}

    static boolean matches(ItemStack stack, String key) {
        return switch (key) {
            case "$named_tag" -> stack.is(Items.NAME_TAG) && stack.has(DataComponents.CUSTOM_NAME)
                    && "Slenderman".equals(stack.get(DataComponents.CUSTOM_NAME).getString());
            case "$piercing_book" -> stack.is(Items.ENCHANTED_BOOK) && piercing(
                    stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY));
            case "$plain_crossbow" -> stack.is(Items.CROSSBOW) && !piercing(stack.getEnchantments())
                    && stack.getEnchantments().keySet().stream().noneMatch(e -> e.is(Enchantments.MULTISHOT));
            case "$piercing" -> stack.is(Items.CROSSBOW) && piercing(stack.getEnchantments());
            case "$charged_piercing" -> matches(stack, "$piercing") && matches(stack, "$charged_arrow");
            case "$charged_arrow", "$charged_poison" -> {
                var payload = stack.get(DataComponents.CHARGED_PROJECTILES);
                yield stack.is(Items.CROSSBOW) && payload != null && payload.itemCopies().anyMatch(
                        arrow -> key.equals("$charged_arrow") ? arrow.is(ItemTags.ARROWS)
                                : ProgressRoutes.POISON_ARROWS.options().contains(RunItems.key(arrow)));
            }
            default -> false;
        };
    }

    private static boolean piercing(ItemEnchantments enchantments) {
        return enchantments.keySet().stream().anyMatch(e -> e.is(Enchantments.PIERCING));
    }

    static void each(ItemStack stack, Consumer<String> accept) {
        if (stack.is(Items.CROSSBOW)) {
            boolean piercing = matches(stack, "$piercing");
            if (piercing) accept.accept("$piercing");
            else if (matches(stack, "$plain_crossbow")) accept.accept("$plain_crossbow");
            if (matches(stack, "$charged_arrow")) {
                accept.accept("$charged_arrow");
                if (piercing) accept.accept("$charged_piercing");
                if (matches(stack, "$charged_poison")) accept.accept("$charged_poison");
            }
        } else if (matches(stack, "$named_tag")) accept.accept("$named_tag");
        else if (matches(stack, "$piercing_book")) accept.accept("$piercing_book");
    }
}
