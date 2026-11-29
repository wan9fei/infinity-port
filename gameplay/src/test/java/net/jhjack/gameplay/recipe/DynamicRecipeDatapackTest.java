package net.jhjack.gameplay.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@link DynamicRecipeDatapack} 的纯 JVM 单测（0.9.25）。
 *
 * <p>只覆盖不依赖 Minecraft 注册表的纯逻辑：配方 JSON 形状、状态文案、失败回退标记。
 * 真实的「写文件 + PackRepository 启用 + 热重载」由 dev 服务器 e2e 覆盖（{@code /gameplay recipe test}）。
 */
class DynamicRecipeDatapackTest {

    /** 反射调用私有的 {@code shapelessJson}：空材料列表不会触碰 {@code BuiltInRegistries}。 */
    private static String shapelessJson(List<?> materials, String resultId, String componentsJson) throws Exception {
        Method method = DynamicRecipeDatapack.class.getDeclaredMethod(
                "shapelessJson", List.class, String.class, String.class);
        method.setAccessible(true);
        return (String) method.invoke(null, materials, resultId, componentsJson);
    }

    @Test
    void bookJsonCarriesSilkTouchComponent() throws Exception {
        String json = shapelessJson(List.of(), "minecraft:enchanted_book",
                "{\"minecraft:stored_enchantments\":{\"minecraft:silk_touch\":1}}");
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("minecraft:crafting_shapeless", root.get("type").getAsString());
        assertEquals("misc", root.get("category").getAsString());
        JsonObject result = root.getAsJsonObject("result");
        assertEquals("minecraft:enchanted_book", result.get("id").getAsString());
        assertEquals(1, result.get("count").getAsInt());
        assertTrue(result.getAsJsonObject("components")
                .getAsJsonObject("minecraft:stored_enchantments")
                .get("minecraft:silk_touch").getAsInt() == 1);
        assertTrue(root.getAsJsonArray("ingredients").isEmpty());
    }

    @Test
    void bottleJsonHasNoComponents() throws Exception {
        String json = shapelessJson(List.of(), "minecraft:experience_bottle", null);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject result = root.getAsJsonObject("result");
        assertEquals("minecraft:experience_bottle", result.get("id").getAsString());
        assertEquals(1, result.get("count").getAsInt());
        assertFalse(result.has("components"));
    }

    @Test
    void statusTextAndFallbackAreStable() {
        assertNotNull(DynamicRecipeDatapack.statusText());
        assertFalse(DynamicRecipeDatapack.statusText().isEmpty());
        assertFalse(DynamicRecipeDatapack.isActive(), "未 apply 前不应标记为数据包模式");
        DynamicRecipeDatapack.resetForTest();
        assertFalse(DynamicRecipeDatapack.isActive());
        assertFalse(DynamicRecipeDatapack.isReloadPending());
    }
}
