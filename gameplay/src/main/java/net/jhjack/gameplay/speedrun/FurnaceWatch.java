package net.jhjack.gameplay.speedrun;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;

/**
 * Only follow a batch observed through the runner's own open menu. No searches through
 * other players' containers. Forget empty, unloaded, replaced and out-of-range furnaces.
 */
final class FurnaceWatch {
    private final Map<BlockPos, AbstractFurnaceBlockEntity> known = new LinkedHashMap<>();

    void observe(ServerPlayer runner) {
        if (runner.containerMenu instanceof AbstractFurnaceMenu menu
                && menu.getSlot(0).container instanceof AbstractFurnaceBlockEntity oven
                && oven.getLevel() == runner.level() && oven.stillValid(runner)
                && (!oven.getItem(0).isEmpty() || !oven.getItem(2).isEmpty())) {
            known.put(oven.getBlockPos(), oven);
            if (known.size() > 8) known.remove(known.keySet().iterator().next());
        }
    }

    void addTo(SceneScan scan, ServerPlayer runner) {
        var level = runner.level();
        var origin = runner.blockPosition();
        var it = known.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var pos = entry.getKey();
            var oven = entry.getValue();
            if (oven.isRemoved() || level != oven.getLevel() || origin.distSqr(pos) > 40 * 40
                    || oven.getItem(0).isEmpty() && oven.getItem(2).isEmpty()) {
                it.remove();
                continue;
            }
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null || chunk.getBlockEntity(pos) != oven) {
                it.remove();
                continue;
            }
            var state = oven.getBlockState();
            if (!state.hasProperty(AbstractFurnaceBlock.LIT)
                    || !SceneScan.exposed(level, pos, new BlockPos.MutableBlockPos())) continue;
            String station = RunItems.block(state.getBlock());
            ItemStack result = oven.getItem(2);
            if (!result.isEmpty())
                scan.point(RunItems.key(result), pos, station, Routes.Action.TAKE, "", result.getCount());
            ItemStack input = oven.getItem(0);
            if (input.isEmpty()) continue;
            var next = output(level, oven, input);
            if (next.isEmpty() || !result.isEmpty() && !ItemStack.isSameItemSameComponents(result, next)) continue;
            int count = Math.min(next.getMaxStackSize() - result.getCount(), input.getCount() * next.getCount());
            if (count <= 0) continue;
            var phase = state.getValue(AbstractFurnaceBlock.LIT) ? Routes.Action.SMELTING : Routes.Action.REFUEL;
            scan.point(RunItems.key(next), pos, station, phase, "", count);
        }
    }

    private static ItemStack output(ServerLevel level, AbstractFurnaceBlockEntity oven, ItemStack stack) {
        var state = oven.getBlockState();
        var input = new SingleRecipeInput(stack);
        var recipes = level.getServer().getRecipeManager();
        var match = state.is(Blocks.BLAST_FURNACE) ? recipes.getRecipeFor(RecipeType.BLASTING, input, level)
                : state.is(Blocks.SMOKER) ? recipes.getRecipeFor(RecipeType.SMOKING, input, level)
                : recipes.getRecipeFor(RecipeType.SMELTING, input, level);
        return match.map(recipe -> recipe.value().assemble(input)).orElse(ItemStack.EMPTY);
    }
}

