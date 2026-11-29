package net.jhjack.gameplay.recipe;

import java.util.List;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/**
 * 动态配方用的「无序合成」实现：直接继承 26.3 的 {@link ShapelessRecipe}，
 *
 * <ul>
 *   <li>复用原版 {@code matches}/{@code assemble}/{@code display} 语义（玩家把材料摆成任意形状都能合成）；</li>
 *   <li>覆写 {@link #isSpecial()} 为 {@code true}：{@code CraftingMenu} 里的
 *       {@code ResultContainer.setRecipeUsed} 对 special 配方<b>不做「是否已解锁」检查</b>，
 *       所以即使服务器开了 {@code limitedCrafting} 也能合（客户端配方书不显示也不会卡住）；</li>
 *   <li>{@link #kind()} 标记这是哪一个动态配方，供 {@code /gameplay recipe test} 与调试日志使用。</li>
 * </ul>
 *
 * <p>为什么不用自定义 {@code Recipe}/{@code RecipeSerializer}：26.3 的 {@code RecipeSerializer}
 * 已经是带 {@code MapCodec+StreamCodec} 的 record，自己造一个 serializer 没有收益；而
 * {@code ShapelessRecipe} 是 public 非 final 类，直接实例化 + 子类化最稳。
 */
public final class DynamicCraftingRecipe extends ShapelessRecipe {

    /** 两个动态配方。 */
    public enum Kind {
        /** 精准采集附魔书：书 + 3~5 种随机物品。 */
        SILK_TOUCH_BOOK("精准采集附魔书", "书"),
        /** 附魔之瓶：玻璃瓶 + 1~3 种随机物品。 */
        EXPERIENCE_BOTTLE("附魔之瓶", "玻璃瓶");

        private final String label;
        private final String baseMaterial;

        Kind(String label, String baseMaterial) {
            this.label = label;
            this.baseMaterial = baseMaterial;
        }

        /** 中文显示名（精准采集附魔书 / 附魔之瓶）。 */
        public String label() {
            return label;
        }

        /** 固定材料的中文名（书 / 玻璃瓶）。 */
        public String baseMaterial() {
            return baseMaterial;
        }
    }

    private final Kind kind;

    public DynamicCraftingRecipe(Kind kind, Recipe.CommonInfo commonInfo,
                                 CraftingRecipe.CraftingBookInfo bookInfo,
                                 ItemStackTemplate result, List<Ingredient> ingredients) {
        super(commonInfo, bookInfo, result, ingredients);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    /**
     * 动态配方一律算 special：绕过 {@code limitedCrafting} 对「配方书里必须有该配方」的限制，
     * 也避免 {@code awardUsedRecipes} 往配方书里塞一个 RecipeManager 里不存在的 id。
     */
    @Override
    public boolean isSpecial() {
        return true;
    }
}
