package net.jhjack.gameplay.speedrun;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One placed box. Its contents are external sources until they enter the runner's inventory. */
final class ShulkerStock {
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private final Map<String, String> aliases = new LinkedHashMap<>();
    private final ItemStack[] observed = new ItemStack[ShulkerBoxBlockEntity.CONTAINER_SIZE];

    // Even isEmpty() can unpack a loot table. Never call canOpen(player):
    // checking a lock that way emits a message and sound to the player.
    static boolean readable(ShulkerBoxBlockEntity box) {
        return !box.isRemoved() && !box.isLocked() && box.getLootTable() == null;
    }

    // Same swept half-block as ShulkerBoxBlock.canOpen, for all six directions.
    static AABB lid(BlockPos pos, Direction facing) {
        return Shulker.getProgressDeltaAabb(1, facing, 0, 0.5F, Vec3.atBottomCenterOf(pos)).deflate(1.0E-6);
    }

    int read(ShulkerBoxBlockEntity box, int budget) {
        if (!readable(box)) return budget;
        for (int i = 0; i < box.getContainerSize() && budget > 0; i++) {
            var stack = box.getItem(i);
            observed[i] = stack.copy();
            if (!stack.isEmpty()) budget = StoredItems.each(stack, this::add, budget);
        }
        return budget;
    }

    boolean current(ShulkerBoxBlockEntity box) {
        if (!readable(box)) return false;
        for (int slot = 0; slot < observed.length && observed[slot] != null; slot++)
            if (!ItemStack.matches(observed[slot], box.getItem(slot))) return false;
        return true;
    }

    private void add(ItemStack stack) {
        String item = RunItems.key(stack);
        counts.merge(item, stack.getCount(), Integer::sum);
        String base = RunItems.id(stack.getItem());
        if (!base.equals(item)) alias(base, item);
        ProgressTools.each(stack, key -> alias(key, item));
        if (stack.is(ItemTags.LOGS)) alias("$log", item);
        if (stack.is(ItemTags.PLANKS)) alias("$planks", item);
        if (stack.is(ItemTags.AXES)) alias("$axe", item);
        if (stack.is(ItemTags.SHOVELS)) alias("$shovel", item);
        if (stack.is(ItemTags.HOES)) alias("$hoe", item);
        if (stack.isDamageableItem()) alias("$damageable", item);
        if (stack.isEnchantable() && !stack.isEnchanted()) alias("$enchantable", item);
        boolean silk = RunItems.silk(stack.getEnchantments());
        if (silk) alias(Routes.SILK, item);
        if (silk || stack.is(Items.SHEARS)) alias("$shear_or_silk", item);
        if (stack.is(ItemTags.PICKAXES)) {
            for (int tier = StoredItems.tier(stack); tier >= 0; tier--) {
                alias("$pick" + tier, item);
                alias((silk ? "$silk" : "$plain") + tier, item);
            }
        }
        if (stack.is(Items.COAL) || stack.is(Items.CHARCOAL) || stack.is(Items.COAL_BLOCK)
                || stack.is(Items.DRIED_KELP_BLOCK)) alias("$fuel", item);
    }

    private void alias(String group, String item) {
        String old = aliases.get(group);
        if (old == null || counts.get(item) > counts.get(old)) aliases.put(group, item);
    }

    @FunctionalInterface
    interface Offer {
        void accept(String key, String item, int count);
    }

    void offer(Offer output) {
        counts.forEach((item, count) -> output.accept(item, item, count));
        // A request for an interchangeable material must name one real stack
        // and never promise more of that type than this box actually contains.
        aliases.forEach((key, item) -> output.accept(key, item, counts.get(item)));
    }
}
