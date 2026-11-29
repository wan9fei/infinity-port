package net.jhjack.gameplay.recipe;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;

/**
 * 一轮动态配方的不可变快照：「精准采集附魔书」+「附魔之瓶」两个 {@link RecipeHolder} 及其材料清单。
 *
 * <p>每次换卡（card id / seed 变化）或手动刷新时由 {@link DynamicRecipes} 重建；同一快照内同种子
 * 结果确定。两个配方都是 {@link DynamicCraftingRecipe}（无序合成），材料来自
 * {@link DynamicRecipePool}（3~5 / 1~3 种、每种 1 个、互不重复）。
 *
 * <p>产物由运行期注册表构造：
 *
 * <ul>
 *   <li>书 → {@code minecraft:enchanted_book} + 精准采集（silk touch）等级 1
 *       （{@code EnchantmentHelper.createBook(new EnchantmentInstance(SILK_TOUCH, 1))}）；</li>
 *   <li>瓶 → {@code minecraft:experience_bottle} ×1。</li>
 * </ul>
 */
public final class DynamicRecipeSet {

    /** 动态配方 holder 的 id 命名空间（不必进 RecipeManager 的 map，只用于 holder 标识/日志）。 */
    public static final String RECIPE_NAMESPACE = "infinity_gameplay";

    /** 种子来源：Bingo 活动卡。 */
    public static final String SOURCE_CARD = "card";
    /** 种子来源：上一次 Bingo 卡种子（当前没有活动卡时沿用）。 */
    public static final String SOURCE_LAST_CARD = "last-card";
    /** 种子来源：服务器世界种子兜底（Bingo 未装/从未开局）。 */
    public static final String SOURCE_WORLD = "world";

    private final long seed;
    private final String source;
    private final String cardId;
    private final List<Item> bookMaterials;
    private final List<Item> bottleMaterials;
    private final DynamicCraftingRecipe bookRecipe;
    private final DynamicCraftingRecipe bottleRecipe;
    private final RecipeHolder<CraftingRecipe> bookHolder;
    private final RecipeHolder<CraftingRecipe> bottleHolder;
    private final DynamicRecipePool pool;

    private DynamicRecipeSet(long seed, String source, String cardId, DynamicRecipePool pool,
                             List<Item> bookMaterials, List<Item> bottleMaterials,
                             DynamicCraftingRecipe bookRecipe, DynamicCraftingRecipe bottleRecipe,
                             RecipeHolder<CraftingRecipe> bookHolder,
                             RecipeHolder<CraftingRecipe> bottleHolder) {
        this.seed = seed;
        this.source = source;
        this.cardId = cardId;
        this.pool = pool;
        this.bookMaterials = List.copyOf(bookMaterials);
        this.bottleMaterials = List.copyOf(bottleMaterials);
        this.bookRecipe = bookRecipe;
        this.bottleRecipe = bottleRecipe;
        this.bookHolder = bookHolder;
        this.bottleHolder = bottleHolder;
    }

    /**
     * 按种子构造一轮动态配方。
     *
     * @param registries 服务器注册表访问（用来取精准采集 {@link Holder}）
     * @param seed 种子（Bingo 卡种子 / 上次卡种子 / 世界种子）
     * @param source 种子来源（{@link #SOURCE_CARD} / {@link #SOURCE_LAST_CARD} / {@link #SOURCE_WORLD}）
     * @param cardId Bingo 卡 id（没有就 {@code null}）
     * @param pool 非精准采集池
     */
    public static DynamicRecipeSet build(RegistryAccess registries, long seed, String source,
                                         String cardId, DynamicRecipePool pool) {
        Holder<Enchantment> silkTouch = registries.lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.SILK_TOUCH);

        DynamicRecipeSampler.Selection selection = DynamicRecipeSampler.sample(seed, pool.size());
        List<Item> poolItems = pool.items();

        List<Item> bookMaterials = new ArrayList<>(selection.bookExtras() + 1);
        bookMaterials.add(Items.BOOK);
        for (int index : selection.bookIndices()) {
            bookMaterials.add(poolItems.get(index));
        }
        List<Item> bottleMaterials = new ArrayList<>(selection.bottleExtras() + 1);
        bottleMaterials.add(Items.GLASS_BOTTLE);
        for (int index : selection.bottleIndices()) {
            bottleMaterials.add(poolItems.get(index));
        }

        Recipe.CommonInfo commonInfo = new Recipe.CommonInfo(false);
        CraftingRecipe.CraftingBookInfo bookInfo =
                new CraftingRecipe.CraftingBookInfo(CraftingBookCategory.MISC, "");

        ItemStack enchantedBook = EnchantmentHelper.createBook(
                new EnchantmentInstance(silkTouch, 1));
        ItemStackTemplate bookResult = ItemStackTemplate.fromNonEmptyStack(enchantedBook);
        ItemStack experienceBottle = new ItemStack(Items.EXPERIENCE_BOTTLE);
        ItemStackTemplate bottleResult = ItemStackTemplate.fromNonEmptyStack(experienceBottle);

        DynamicCraftingRecipe bookRecipe = new DynamicCraftingRecipe(
                DynamicCraftingRecipe.Kind.SILK_TOUCH_BOOK, commonInfo, bookInfo, bookResult,
                ingredientsFor(bookMaterials));
        DynamicCraftingRecipe bottleRecipe = new DynamicCraftingRecipe(
                DynamicCraftingRecipe.Kind.EXPERIENCE_BOTTLE, commonInfo, bookInfo, bottleResult,
                ingredientsFor(bottleMaterials));

        RecipeHolder<CraftingRecipe> bookHolder = new RecipeHolder<>(
                recipeKey("dynamic/" + Long.toUnsignedString(seed) + "/silk_touch_book"), bookRecipe);
        RecipeHolder<CraftingRecipe> bottleHolder = new RecipeHolder<>(
                recipeKey("dynamic/" + Long.toUnsignedString(seed) + "/experience_bottle"), bottleRecipe);

        return new DynamicRecipeSet(seed, source, cardId, pool, bookMaterials, bottleMaterials,
                bookRecipe, bottleRecipe, bookHolder, bottleHolder);
    }

    private static ResourceKey<Recipe<?>> recipeKey(String path) {
        return ResourceKey.create(Registries.RECIPE,
                Identifier.fromNamespaceAndPath(RECIPE_NAMESPACE, path));
    }

    private static List<Ingredient> ingredientsFor(List<Item> materials) {
        List<Ingredient> ingredients = new ArrayList<>(materials.size());
        for (Item item : materials) {
            ingredients.add(Ingredient.of(item));
        }
        return ingredients;
    }

    /** 书配方材料（含固定的书，第一个元素）。 */
    public List<Item> bookMaterials() {
        return bookMaterials;
    }

    /** 附魔之瓶材料（含固定的玻璃瓶，第一个元素）。 */
    public List<Item> bottleMaterials() {
        return bottleMaterials;
    }

    /** 书配方额外随机材料种数（3~5）。 */
    public int bookExtraCount() {
        return bookMaterials.size() - 1;
    }

    /** 附魔之瓶额外随机材料种数（1~3）。 */
    public int bottleExtraCount() {
        return bottleMaterials.size() - 1;
    }

    public long seed() {
        return seed;
    }

    public String source() {
        return source;
    }

    public String cardId() {
        return cardId;
    }

    public DynamicCraftingRecipe bookRecipe() {
        return bookRecipe;
    }

    public DynamicCraftingRecipe bottleRecipe() {
        return bottleRecipe;
    }

    public RecipeHolder<CraftingRecipe> bookHolder() {
        return bookHolder;
    }

    public RecipeHolder<CraftingRecipe> bottleHolder() {
        return bottleHolder;
    }

    public boolean matchesBook(CraftingInput input, Level level) {
        return bookRecipe.matches(input, level);
    }

    public boolean matchesBottle(CraftingInput input, Level level) {
        return bottleRecipe.matches(input, level);
    }

    /** 用书配方材料摆出的合成输入（2×2 或 3×3，材料不足的空格）。 */
    public CraftingInput bookInput() {
        return inputFor(bookMaterials);
    }

    /** 用附魔之瓶材料摆出的合成输入（2×2 或 3×3，材料不足的空格）。 */
    public CraftingInput bottleInput() {
        return inputFor(bottleMaterials);
    }

    /** 材料种数 ≤4 时 2×2 就能摆下，否则要 3×3。 */
    public static boolean fitsPlayerGrid2x2(int materialCount) {
        return materialCount <= 4;
    }

    static CraftingInput inputFor(List<Item> materials) {
        int side = fitsPlayerGrid2x2(materials.size()) ? 2 : 3;
        List<ItemStack> stacks = new ArrayList<>(side * side);
        for (int i = 0; i < side * side; i++) {
            stacks.add(i < materials.size() ? new ItemStack(materials.get(i)) : ItemStack.EMPTY);
        }
        return CraftingInput.of(side, side, stacks);
    }

    /** 唯一标识一轮配方（换卡/换种子时变化）：{@code cardId|seed|source}。 */
    public String identity() {
        return (cardId == null ? "-" : cardId) + "|" + seed + "|" + source;
    }

    /** 种子来源的中文说明（不含 seed 数值以外的东西）。 */
    public String seedSourceText() {
        return switch (source) {
            case SOURCE_CARD -> "Bingo 活动卡（card id=" + cardId + "，card seed=" + seed + "）";
            case SOURCE_LAST_CARD -> "沿用上次 Bingo 卡种子（当前没有活动卡，seed=" + seed + "）";
            default -> "服务器世界种子兜底（Bingo 未装/未开局，seed=" + seed + "）";
        };
    }

    /** {@code /gameplay recipe} 里的「精准采集附魔书」一行。 */
    public String bookLine() {
        return DynamicCraftingRecipe.Kind.SILK_TOUCH_BOOK.label() + " = " + materialLine(bookMaterials)
                + "（" + bookExtraCount() + " 种随机材料 ×1，" + gridHint(bookMaterials.size()) + "）";
    }

    /** {@code /gameplay recipe} 里的「附魔之瓶」一行。 */
    public String bottleLine() {
        return DynamicCraftingRecipe.Kind.EXPERIENCE_BOTTLE.label() + " = " + materialLine(bottleMaterials)
                + "（" + bottleExtraCount() + " 种随机材料 ×1，" + gridHint(bottleMaterials.size()) + "）";
    }

    /** 书配方的完整材料清单（聊天/命令用，中文名 + 短 id）。 */
    public String bookMaterialLine() {
        return materialLine(bookMaterials);
    }

    /** 附魔之瓶的完整材料清单（聊天/命令用，中文名 + 短 id）。 */
    public String bottleMaterialLine() {
        return materialLine(bottleMaterials);
    }

    private static String gridHint(int materialCount) {
        return fitsPlayerGrid2x2(materialCount) ? "2×2 或 3×3 合成格" : "需要 3×3 合成台";
    }

    private String materialLine(List<Item> materials) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Item item : materials) {
            if (!first) {
                sb.append('、');
            }
            sb.append(displayName(item));
            first = false;
        }
        return sb.toString();
    }

    /** 单个材料的展示名：池里的物品用池内中文名，固定的书/玻璃瓶用内置中文名。 */
    public String displayName(Item item) {
        if (item == Items.BOOK) {
            return "书(book)";
        }
        if (item == Items.GLASS_BOTTLE) {
            return "玻璃瓶(glass_bottle)";
        }
        if (item == Items.ENCHANTED_BOOK) {
            return "附魔书(enchanted_book)";
        }
        if (item == Items.EXPERIENCE_BOTTLE) {
            return "附魔之瓶(experience_bottle)";
        }
        return pool.displayName(item);
    }

    /** 池大小（诊断用）。 */
    public int poolSize() {
        return pool.size();
    }
}
