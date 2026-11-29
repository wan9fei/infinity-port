package net.jhjack.gameplay.recipe.mixin;

import java.util.Optional;
import net.jhjack.gameplay.recipe.DynamicRecipes;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 运行期动态配方注入的 mixin（配置见 {@code infinity-gameplay.recipe.mixins.json}）。
 *
 * <p>拦截 26.3 的 {@code RecipeManager#getRecipeFor(RecipeType, RecipeInput, Level)}（三参重载）
 * 的 HEAD：{@link DynamicRecipes#matchCrafting} 命中当前局的两个动态配方时，直接返回对应的
 * {@link RecipeHolder}；没命中就什么都不做（不 cancel），继续走原版 {@code RecipeMap} 查询。
 *
 * <p>为什么是这个重载（详见 docs/0.9.18-dynamic-recipes.md）：
 *
 * <ul>
 *   <li>{@code CraftingMenu/InventoryMenu.slotsChanged} → {@code CraftingMenu.slotChangedCraftingGrid}
 *       → {@code RecipeManager.getRecipeFor(RecipeType.CRAFTING, CraftingInput, Level, RecipeHolder)}
 *       四参重载；玩家手动摆材料时 previous 传 {@code null}，该方法会立刻委托到三参重载，
 *       因此三参 HEAD 就是所有「手动合成」必经点（2×2 物品栏合成格同样走这里）；</li>
 *   <li>四参的 previous 非空只发生在「从配方书自动摆放」——动态配方本来就不在配方书里，
 *       不需要拦；</li>
 *   <li>{@code /gameplay recipe test} 也直接调用三参重载，能顺带验证 mixin 是否真的生效。</li>
 * </ul>
 *
 * <p>注入方法描述符必须与 26.3 完全一致（官方名 + 26.x 未混淆）：
 * {@code (Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;}
 * （{@code javap -s} 核对过；泛型在字节码里已擦除）。注入失败时 {@code defaultRequire=0} 保证
 * 服务器照常启动，{@code /gameplay recipe test} 会明确 FAIL。
 */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin {

    @Inject(
            method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;",
            at = @At("HEAD"),
            cancellable = true)
    private void infinityGameplay$dynamicCraftingRecipe(RecipeType<?> type, RecipeInput input,
            Level level, CallbackInfoReturnable<Optional<RecipeHolder<?>>> callback) {
        // 0.9.25：数据包模式生效时合成由原版 RecipeManager 处理，注入让路。
        if (net.jhjack.gameplay.recipe.DynamicRecipeDatapack.isActive()) {
            return;
        }
        Optional<RecipeHolder<CraftingRecipe>> matched =
                DynamicRecipes.matchCrafting(type, input, level);
        if (!matched.isEmpty()) {
            // 泛型擦除后都是 Optional；mixin 的 setReturnValue 只接受原始类型，这里做一次窄化强转。
            @SuppressWarnings("unchecked")
            Optional<RecipeHolder<?>> raw = (Optional<RecipeHolder<?>>) (Optional<?>) matched;
            callback.setReturnValue(raw);
        }
    }
}
