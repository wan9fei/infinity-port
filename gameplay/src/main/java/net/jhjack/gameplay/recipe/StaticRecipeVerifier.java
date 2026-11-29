package net.jhjack.gameplay.recipe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/**
 * {@code /gameplay recipe verify}：校验本轮新增的 11 个<b>静态</b>配方（都在
 * {@code data/infinity_bingo/recipe/*.json}）真的被 26.3 的 {@link RecipeManager} 加载，且结构符合预期。
 *
 * <p>为什么从运行期 {@link RecipeManager} 而不是只读 JSON：e2e 要验证的是「服务器真的注册了这些配方」，
 * 读取 recipe 对象能同时发现「JSON 写错/没被打进 jar/被过滤掉」三类问题。
 *
 * <p>针对 26.3 的 API（见 {@code docs/0.9.18-dynamic-recipes.md}）：
 *
 * <ul>
 *   <li>shaped：{@link ShapedRecipe#getWidth()} / {@link ShapedRecipe#getHeight()} 给出（已 shrink 的）
 *       图案尺寸，{@link ShapedRecipe#getIngredients()} 返回<b>行优先</b>的
 *       {@code Optional<Ingredient>} 列表（空格 = {@code Optional.empty()}），因此可以逐格还原图案；</li>
 *   <li>shapeless：{@code ShapelessRecipe} 没有 public 材料 getter，用反射读私有字段
 *       {@code ingredients}（{@code List<Ingredient>}）；</li>
 *   <li>产物：两种配方都有私有字段 {@code result}（{@link ItemStackTemplate}），反射读出来得到
 *       item id + count；反射不可用时退回 {@code recipe.assemble(CraftingInput.EMPTY)}
 *       （shaped/shapeless 的 assemble 不依赖输入，只 create result）。</li>
 * </ul>
 *
 * <p>输出用于 lead 的 dev-server e2e：全部通过时必须包含 {@code PASS 11/11}（e2e 脚本按这个字符串断言）。
 */
public final class StaticRecipeVerifier {

    /** 配方命名空间（数据包 {@code data/infinity_bingo/recipe/}）。 */
    public static final String RECIPE_NAMESPACE = "infinity_bingo";

    /** 本轮新增、做完整结构校验的 shaped 配方。 */
    private record ShapedSpec(String path, List<String> pattern, Map<Character, String> keys,
                              String resultId, int resultCount) {}

    /** 本轮新增、做完整结构校验的 shapeless 配方。 */
    private record ShapelessSpec(String path, List<String> ingredients,
                                 String resultId, int resultCount) {}

    private StaticRecipeVerifier() {}

    private static final List<ShapedSpec> SHAPED_SPECS = List.of(
            new ShapedSpec("netherite_upgrade_smithing_template_from_blocks",
                    List.of("XXX", "XYX", "XXX"),
                    Map.of('X', "minecraft:diamond_block", 'Y', "minecraft:netherite_block"),
                    "minecraft:netherite_upgrade_smithing_template", 1),
            new ShapedSpec("copper_horse_armor",
                    List.of("X X", "XXX", "X X"),
                    Map.of('X', "minecraft:copper_ingot"), "minecraft:copper_horse_armor", 1),
            new ShapedSpec("iron_horse_armor",
                    List.of("X X", "XXX", "X X"),
                    Map.of('X', "minecraft:iron_ingot"), "minecraft:iron_horse_armor", 1),
            new ShapedSpec("golden_horse_armor",
                    List.of("X X", "XXX", "X X"),
                    Map.of('X', "minecraft:gold_ingot"), "minecraft:golden_horse_armor", 1),
            new ShapedSpec("diamond_horse_armor",
                    List.of("X X", "XXX", "X X"),
                    Map.of('X', "minecraft:diamond"), "minecraft:diamond_horse_armor", 1),
            new ShapedSpec("copper_nautilus_armor",
                    List.of(" XX", " XX", "XXX"),
                    Map.of('X', "minecraft:copper_ingot"), "minecraft:copper_nautilus_armor", 1),
            new ShapedSpec("iron_nautilus_armor",
                    List.of(" XX", " XX", "XXX"),
                    Map.of('X', "minecraft:iron_ingot"), "minecraft:iron_nautilus_armor", 1),
            new ShapedSpec("golden_nautilus_armor",
                    List.of(" XX", " XX", "XXX"),
                    Map.of('X', "minecraft:gold_ingot"), "minecraft:golden_nautilus_armor", 1),
            new ShapedSpec("diamond_nautilus_armor",
                    List.of(" XX", " XX", "XXX"),
                    Map.of('X', "minecraft:diamond"), "minecraft:diamond_nautilus_armor", 1),
            new ShapedSpec("poisonous_potato",
                    List.of("XXX", "XXX", "XXX"),
                    Map.of('X', "minecraft:potato"), "minecraft:poisonous_potato", 1));

    private static final List<ShapelessSpec> SHAPELESS_SPECS = List.of(
            new ShapelessSpec("honeycomb_from_honeycomb_block",
                    List.of("minecraft:honeycomb_block"), "minecraft:honeycomb", 4));

    /** 附加存在性检查（0.9.17 已有的 copper_golem_statue 系列；不计入 11/11）。 */
    private static final List<String> COPPER_GOLEM_SPECS = List.of(
            "copper_golem_statue_from_copper_block",
            "exposed_copper_golem_statue_from_exposed_copper",
            "oxidized_copper_golem_statue_from_oxidized_copper",
            "weathered_copper_golem_statue_from_weathered_copper",
            "waxed_copper_golem_statue_from_waxed_copper_block",
            "waxed_exposed_copper_golem_statue_from_waxed_exposed_copper",
            "waxed_oxidized_copper_golem_statue_from_waxed_oxidized_copper",
            "waxed_weathered_copper_golem_statue_from_waxed_weathered_copper");

    /**
     * 校验 11 个静态配方并生成多行中文报告。
     *
     * <p>报告格式：逐条 {@code PASS}/{@code FAIL} + 附加存在性 + {@code 汇总：PASS n/11}。
     */
    public static String verify(MinecraftServer server) {
        if (server == null) {
            return "服务器还没启动完，无法校验静态配方。";
        }
        RecipeManager recipeManager = server.getRecipeManager();
        List<String> lines = new ArrayList<>();
        lines.add("静态配方校验（RecipeManager 实际加载，" + totalCount() + " 条）：");
        int pass = 0;

        for (ShapedSpec spec : SHAPED_SPECS) {
            String problem = checkShaped(recipeManager, spec);
            if (problem == null) {
                pass++;
                lines.add("PASS " + fullId(spec.path()) + "：" + describeShaped(spec));
            } else {
                lines.add("FAIL " + fullId(spec.path()) + "：" + problem);
            }
        }
        for (ShapelessSpec spec : SHAPELESS_SPECS) {
            String problem = checkShapeless(recipeManager, spec);
            if (problem == null) {
                pass++;
                lines.add("PASS " + fullId(spec.path()) + "：" + describeShapeless(spec));
            } else {
                lines.add("FAIL " + fullId(spec.path()) + "：" + problem);
            }
        }

        // 附加存在性（单独汇总，避免和主 11 条混在一起）。
        int golemPass = 0;
        List<String> golemProblems = new ArrayList<>();
        for (String path : COPPER_GOLEM_SPECS) {
            Optional<RecipeHolder<?>> holder = recipeManager.byKey(recipeKey(path));
            if (holder.isPresent() && holder.get().value() instanceof ShapelessRecipe) {
                golemPass++;
            } else if (holder.isEmpty()) {
                golemProblems.add(path + "（未加载）");
            } else {
                golemProblems.add(path + "（不是 shapeless）");
            }
        }
        lines.add("附加存在性（copper_golem_statue 系列 " + COPPER_GOLEM_SPECS.size()
                + " 条，不计入 " + totalCount() + "）：PASS " + golemPass + "/"
                + COPPER_GOLEM_SPECS.size()
                + (golemProblems.isEmpty() ? "" : "，问题：" + String.join("；", golemProblems)));
        if (pass == totalCount()) {
            lines.add("汇总：PASS " + pass + "/" + totalCount());
        } else {
            lines.add("汇总：PASS " + pass + "/" + totalCount()
                    + "，FAIL " + (totalCount() - pass));
        }
        return String.join("\n", lines);
    }

    private static int totalCount() {
        return SHAPED_SPECS.size() + SHAPELESS_SPECS.size();
    }

    private static String fullId(String path) {
        return RECIPE_NAMESPACE + ":" + path;
    }

    private static ResourceKey<Recipe<?>> recipeKey(String path) {
        return ResourceKey.create(Registries.RECIPE,
                Identifier.fromNamespaceAndPath(RECIPE_NAMESPACE, path));
    }

    // ----------------------------------------------------------------------------------
    // shaped
 // ----------------------------------------------------------------------------------

    private static String checkShaped(RecipeManager recipeManager, ShapedSpec spec) {
        Optional<RecipeHolder<?>> holder = recipeManager.byKey(recipeKey(spec.path()));
        if (holder.isEmpty()) {
            return "未加载：RecipeManager 里找不到该 recipe id";
        }
        if (!(holder.get().value() instanceof ShapedRecipe shaped)) {
            return "类型不对：期望 minecraft:crafting_shaped，实际 "
                    + holder.get().value().getClass().getSimpleName();
        }
        List<String> expectedPattern = trimExpected(spec.pattern());
        int expectedWidth = expectedPattern.get(0).length();
        int expectedHeight = expectedPattern.size();
        int actualWidth = shaped.getWidth();
        int actualHeight = shaped.getHeight();
        if (actualWidth != expectedWidth || actualHeight != expectedHeight) {
            return "图案尺寸 " + actualWidth + "x" + actualHeight + " != 期望 "
                    + expectedWidth + "x" + expectedHeight;
        }
        List<Optional<Ingredient>> actual = shaped.getIngredients();
        if (actual.size() != expectedWidth * expectedHeight) {
            return "ingredients 数量 " + actual.size() + " != "
                    + (expectedWidth * expectedHeight);
        }
        for (int row = 0; row < expectedHeight; row++) {
            String rowText = expectedPattern.get(row);
            for (int col = 0; col < expectedWidth; col++) {
                char symbol = rowText.charAt(col);
                Optional<Ingredient> ingredient = actual.get(row * expectedWidth + col);
                if (symbol == ' ') {
                    if (ingredient.isPresent()) {
                        return "格子 (" + row + "," + col + ") 应为空，实际是 "
                                + itemId(ingredient.get());
                    }
                    continue;
                }
                String expectedItem = spec.keys().get(symbol);
                if (expectedItem == null) {
                    return "图案里的字符 '" + symbol + "' 没有在 key 里定义";
                }
                if (ingredient.isEmpty()) {
                    return "格子 (" + row + "," + col + ") 应为 " + expectedItem + "，实际为空";
                }
                String actualItem = itemId(ingredient.get());
                if (!expectedItem.equals(actualItem)) {
                    return "格子 (" + row + "," + col + ") 材料 " + actualItem
                            + " != 期望 " + expectedItem;
                }
            }
        }
        String resultProblem = checkResult(holder.get().value(), spec.resultId(), spec.resultCount());
        return resultProblem;
    }

    private static String describeShaped(ShapedSpec spec) {
        List<String> expectedPattern = trimExpected(spec.pattern());
        StringBuilder sb = new StringBuilder();
        sb.append(expectedPattern.get(0).length()).append('x').append(expectedPattern.size())
                .append(" 图案 ");
        sb.append(spec.pattern());
        sb.append("，key ").append(spec.keys());
        sb.append(" → ").append(spec.resultId()).append(" ×").append(spec.resultCount());
        return sb.toString();
    }

    // ----------------------------------------------------------------------------------
    // shapeless
    // ----------------------------------------------------------------------------------

    private static String checkShapeless(RecipeManager recipeManager, ShapelessSpec spec) {
        Optional<RecipeHolder<?>> holder = recipeManager.byKey(recipeKey(spec.path()));
        if (holder.isEmpty()) {
            return "未加载：RecipeManager 里找不到该 recipe id";
        }
        if (!(holder.get().value() instanceof ShapelessRecipe shapeless)) {
            return "类型不对：期望 minecraft:crafting_shapeless，实际 "
                    + holder.get().value().getClass().getSimpleName();
        }
        Object rawIngredients = readPrivateField(shapeless, "ingredients");
        if (!(rawIngredients instanceof List<?> list)) {
            return "读不到 ingredients 字段（26.3 ShapelessRecipe 没有 public 材料 getter）";
        }
        List<String> actualIds = new ArrayList<>(list.size());
        for (Object element : list) {
            if (element instanceof Ingredient ingredient) {
                actualIds.add(itemId(ingredient));
            } else {
                return "ingredients 里有非 Ingredient 元素：" + element;
            }
        }
        List<String> expectedIds = new ArrayList<>(spec.ingredients());
        List<String> sortedActual = new ArrayList<>(actualIds);
        List<String> sortedExpected = new ArrayList<>(expectedIds);
        sortedActual.sort(String::compareTo);
        sortedExpected.sort(String::compareTo);
        if (!sortedActual.equals(sortedExpected)) {
            return "ingredients " + actualIds + " != 期望 " + spec.ingredients();
        }
        return checkResult(holder.get().value(), spec.resultId(), spec.resultCount());
    }

    private static String describeShapeless(ShapelessSpec spec) {
        return "shapeless " + spec.ingredients() + " → " + spec.resultId()
                + " ×" + spec.resultCount();
    }

    // ----------------------------------------------------------------------------------
    // 产物 / 反射工具
 // ----------------------------------------------------------------------------------

    private static String checkResult(Recipe<?> recipe, String expectedId, int expectedCount) {
        ItemStackTemplate template = templateOf(recipe);
        ItemStack stack;
        try {
            stack = template != null ? template.create() : fallbackAssemble(recipe);
        } catch (Throwable t) {
            stack = fallbackAssemble(recipe);
        }
        if (stack == null || stack.isEmpty()) {
            return "读不到产物（26.3 recipe.result 字段反射失败且 assemble 兜底失败）";
        }
        String actualId = resultId(stack);
        if (!expectedId.equals(actualId)) {
            return "产物 " + actualId + " != 期望 " + expectedId;
        }
        if (stack.getCount() != expectedCount) {
            return "产物数量 " + stack.getCount() + " != 期望 " + expectedCount;
        }
        return null;
    }

    private static ItemStackTemplate templateOf(Recipe<?> recipe) {
        Object value = readPrivateField(recipe, "result");
        return value instanceof ItemStackTemplate template ? template : null;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ItemStack fallbackAssemble(Recipe<?> recipe) {
        try {
            return ((Recipe) recipe).assemble(CraftingInput.EMPTY);
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }

    /** 从对象（含父类）读私有字段；读不到返回 {@code null}。 */
    private static Object readPrivateField(Object target, String name) {
        if (target == null) {
            return null;
        }
        for (Class<?> type = target.getClass(); type != null && type != Object.class;
                type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                // 继续往父类找（DynamicCraftingRecipe 继承了 ShapelessRecipe 的私有字段）。
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static String itemId(Ingredient ingredient) {
        Optional<Holder<Item>> single = ingredient.getSingleItem();
        if (single.isEmpty()) {
            return "<标签/多物品材料>";
        }
        return holderId(single.get());
    }

    private static String holderId(Holder<Item> holder) {
        Optional<ResourceKey<Item>> key = holder.unwrapKey();
        if (key.isPresent()) {
            return key.get().identifier().toString();
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(holder.value());
        return id == null ? "<未知物品>" : id.toString();
    }

    private static String resultId(ItemStack stack) {
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id == null ? "<未知物品>" : id.toString();
    }

    /** 按 26.3 {@code ShapedRecipePattern} 的规则裁剪图案：去掉整行/整列的空白。 */
    static List<String> trimExpected(List<String> pattern) {
        int firstRow = 0;
        int lastRow = pattern.size() - 1;
        while (firstRow <= lastRow && pattern.get(firstRow).isBlank()) {
            firstRow++;
        }
        while (lastRow >= firstRow && pattern.get(lastRow).isBlank()) {
            lastRow--;
        }
        if (firstRow > lastRow) {
            return List.of();
        }
        int firstCol = Integer.MAX_VALUE;
        int lastCol = -1;
        for (int row = firstRow; row <= lastRow; row++) {
            String text = pattern.get(row);
            for (int col = 0; col < text.length(); col++) {
                if (text.charAt(col) != ' ') {
                    firstCol = Math.min(firstCol, col);
                    lastCol = Math.max(lastCol, col);
                }
            }
        }
        List<String> trimmed = new ArrayList<>();
        for (int row = firstRow; row <= lastRow; row++) {
            trimmed.add(pattern.get(row).substring(firstCol, lastCol + 1));
        }
        return trimmed;
    }

    /** 单测/诊断用：全部 expectation 的 id 清单（按校验顺序）。 */
    public static List<String> expectedRecipeIds() {
        List<String> ids = new ArrayList<>();
        for (ShapedSpec spec : SHAPED_SPECS) {
            ids.add(fullId(spec.path()));
        }
        for (ShapelessSpec spec : SHAPELESS_SPECS) {
            ids.add(fullId(spec.path()));
        }
        return ids;
    }

    /** 单测/诊断用：附加存在性清单。 */
    public static List<String> copperGolemRecipeIds() {
        return COPPER_GOLEM_SPECS;
    }

    /** 单测用：把 shaped spec 的 pattern 列表整理成「行 → key 字符」的 map（防止手滑改动）。 */
    public static Map<String, Object> describeSpecTable() {
        Map<String, Object> table = new LinkedHashMap<>();
        for (ShapedSpec spec : SHAPED_SPECS) {
            table.put(fullId(spec.path()), Arrays.asList(
                    spec.pattern(), spec.keys(), spec.resultId(), spec.resultCount()));
        }
        for (ShapelessSpec spec : SHAPELESS_SPECS) {
            table.put(fullId(spec.path()), Arrays.asList(
                    spec.ingredients(), spec.resultId(), spec.resultCount()));
        }
        return table;
    }
}
