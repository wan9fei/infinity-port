package net.jhjack.gameplay.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@link StaticRecipeVerifier} 的「期望表」纯逻辑单测：
 *
 * <ul>
 *   <li>{@code /gameplay recipe verify} 的主检查必须是 11 条（e2e 断言 {@code PASS 11/11}）；</li>
 *   <li>11 条 id 与 lead 给的清单一致（防止手滑漏一条）；</li>
 *   <li>patten 裁剪逻辑与 26.3 {@code ShapedRecipePattern.shrink()} 一致。</li>
 * </ul>
 *
 * <p>需要真正查 {@code RecipeManager} 的部分（e2e）不在单测里覆盖——见 docs 的 e2e 步骤。
 */
class StaticRecipeVerifierTest {

    private static final List<String> EXPECTED_IDS = List.of(
            "infinity_bingo:netherite_upgrade_smithing_template_from_blocks",
            "infinity_bingo:copper_horse_armor",
            "infinity_bingo:iron_horse_armor",
            "infinity_bingo:golden_horse_armor",
            "infinity_bingo:diamond_horse_armor",
            "infinity_bingo:copper_nautilus_armor",
            "infinity_bingo:iron_nautilus_armor",
            "infinity_bingo:golden_nautilus_armor",
            "infinity_bingo:diamond_nautilus_armor",
            "infinity_bingo:poisonous_potato",
            "infinity_bingo:honeycomb_from_honeycomb_block");

    @Test
    void elevenStaticRecipesAreChecked() {
        assertEquals(11, StaticRecipeVerifier.expectedRecipeIds().size(),
                "e2e 断言 PASS 11/11，主检查必须正好 11 条");
        assertEquals(EXPECTED_IDS, StaticRecipeVerifier.expectedRecipeIds(),
                "静态配方 id 清单应与 lead 给的 11 条一致");
    }

    @Test
    void copperGolemSeriesIsExtraPresenceOnly() {
        assertEquals(8, StaticRecipeVerifier.copperGolemRecipeIds().size(),
                "copper_golem_statue 系列附加存在性检查 8 条（不计入 11/11）");
        assertFalse(StaticRecipeVerifier.expectedRecipeIds()
                .contains("infinity_bingo:copper_golem_statue_from_copper_block"),
                "golem 系列只在附加存在性里检查，不应混入 11/11");
    }

    @Test
    void specTableMatchesExpectations() {
        Map<String, Object> table = StaticRecipeVerifier.describeSpecTable();
        assertEquals(11, table.size());

        // 每个 shaped spec 的 pattern 行数与第 1 行长度相等，且 key 表覆盖用到的字符。
        List<Object> horse = asList(table.get("infinity_bingo:copper_horse_armor"));
        assertEquals(List.of("X X", "XXX", "X X"), horse.get(0));
        assertEquals(Map.of('X', "minecraft:copper_ingot"), horse.get(1));
        assertEquals("minecraft:copper_horse_armor", horse.get(2));
        assertEquals(1, horse.get(3));

        List<Object> nautilus = asList(table.get("infinity_bingo:diamond_nautilus_armor"));
        assertEquals(List.of(" XX", " XX", "XXX"), nautilus.get(0));
        assertEquals(Map.of('X', "minecraft:diamond"), nautilus.get(1));

        List<Object> netherite =
                asList(table.get("infinity_bingo:netherite_upgrade_smithing_template_from_blocks"));
        assertEquals(List.of("XXX", "XYX", "XXX"), netherite.get(0));
        assertEquals(Map.of('X', "minecraft:diamond_block", 'Y', "minecraft:netherite_block"),
                netherite.get(1));
        assertEquals("minecraft:netherite_upgrade_smithing_template", netherite.get(2));

        // honeycomb 是 shapeless：材料清单 + 产物 + 数量。
        List<Object> honeycomb =
                asList(table.get("infinity_bingo:honeycomb_from_honeycomb_block"));
        assertEquals(List.of("minecraft:honeycomb_block"), honeycomb.get(0));
        assertEquals("minecraft:honeycomb", honeycomb.get(1));
        assertEquals(4, honeycomb.get(2));
    }

    @Test
    void trimExpectedMatchesShapedPatternShrink() {
        // 26.3 会裁掉整行/整列空白（包括左边距），因此运行期宽高可能小于 JSON 里写的。
        assertEquals(List.of("XXX"), StaticRecipeVerifier.trimExpected(List.of("  XXX")));
        assertEquals(List.of("XXX", "XXX"),
                StaticRecipeVerifier.trimExpected(List.of("  XXX", "  XXX")));
        assertEquals(List.of("XX", "XX", "XX"),
                StaticRecipeVerifier.trimExpected(List.of("  XX", "  XX", "  XX")));
        assertEquals(List.of("X X", "XXX", "X X"),
                StaticRecipeVerifier.trimExpected(List.of("X X", "XXX", "X X")));
        assertTrue(StaticRecipeVerifier.trimExpected(List.of("", "  ")).isEmpty());
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object value) {
        assertTrue(value instanceof List<?>, "spec table 的值应是 List");
        return (List<Object>) value;
    }
}
