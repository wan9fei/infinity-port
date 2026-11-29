package net.jhjack.gameplay.recipe.mixin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.jhjack.gameplay.recipe.DynamicRecipes;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让「每局动态配方」对任何枚举 {@code RecipeManager#getRecipes()} 的代码可见（0.9.22 起；
 * 0.9.30 起<b>不再特指 REI</b>，只是运行期注入回退模式的兼容兜底）。
 *
 * <h2>为什么需要</h2>
 *
 * <p>数据包模式（正常路径）下动态配方是真正的原版配方，本来就在 {@code RecipeManager} 里，
 * 本 mixin 直接让路。只有「运行期注入回退模式」（数据包写盘/启用失败）时，{@link RecipeManagerMixin}
 * 只在 {@code getRecipeFor(type, input, level)} 的 HEAD 拦合成匹配，配方并没有放进
 * {@code RecipeManager.recipes}（{@code RecipeMap} 的 {@code byType}/{@code byKey} 是
 * {@code ImmutableMultimap}/{@code ImmutableMap}，运行期无法追加）。结果：
 *
 * <ul>
 *   <li>玩家按材料清单摆材料 → 能合成（mixin 命中）；</li>
 *   <li>任何通过 {@code MinecraftServer#getRecipeManager()#getRecipes()} 枚举配方的代码
 *       （配方查看器、调试工具）看不到这两个配方。</li>
 * </ul>
 *
 * <p>这个 mixin 在 {@code getRecipes()} 的 RETURN 处把当前这一局的两个 {@link RecipeHolder} 追加进返回值
 * （构造一个新的 {@link ArrayList}，不修改原集合）。注意：
 *
 * <ul>
 *   <li>它们 {@code isSpecial()=true}，不会被塞进原版配方书，也不会被 {@code awardRecipes} 误发；</li>
 *   <li>0.9.30 起本模组<b>不再为 REI 做任何显示/同步保证</b>，REI 若自行枚举到这里属于它自己的行为，
 *       不是本模组承诺；玩家以原版配方书（数据包模式）为准；</li>
 *   <li>服务端合成仍然走 {@link RecipeManagerMixin}，两条路径互不影响。</li>
 * </ul>
 *
 * <p>当前无动态配方（未初始化/被禁用/数据包模式）时原样返回，零开销。
 */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerRecipesMixin {

    @Inject(method = "getRecipes", at = @At("RETURN"), cancellable = true)
    private void infinityGameplay$exposeDynamicRecipes(CallbackInfoReturnable<Collection<RecipeHolder<?>>> callback) {
        if (net.jhjack.gameplay.recipe.DynamicRecipeDatapack.isActive()) {
            return; // 数据包模式：配方本来就在 RecipeManager 里
        }
        List<RecipeHolder<?>> extra = DynamicRecipes.extraRecipes();
        if (extra.isEmpty()) {
            return;
        }
        Collection<RecipeHolder<?>> original = callback.getReturnValue();
        List<RecipeHolder<?>> merged = new ArrayList<>(original.size() + extra.size());
        merged.addAll(original);
        for (RecipeHolder<?> holder : extra) {
            if (holder != null && !merged.contains(holder)) {
                merged.add(holder);
            }
        }
        callback.setReturnValue(merged);
    }
}
