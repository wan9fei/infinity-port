package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@link RetiredGoalGuard} 的纯函数测试（0.9.21，0.9.30 扩展生物头颅）。
 *
 * <p>覆盖：22 张唱片 + 9 张结构地图 + 6 个生物头颅都被识别为退役；仍允许的单品（`minecraft:map`/`filled_map`、
 * 未退役方块）不被误判；{@code one_of_music_disc} / {@code one_of_explorer_map} / {@code one_of_mob_head}
 * 这类复合目标 id 不被误判；卡面扫描按格顺序返回、去重计数正确。
 */
class RetiredGoalGuardTest {

    private static BingoCardProbe.Tile tile(int x, int y, String objectiveId) {
        return new BingoCardProbe.Tile(x, y, objectiveId, "D", null, 1, 0, "", "", -1);
    }

    private static BingoCardProbe.CardView card(BingoCardProbe.Tile... tiles) {
        return new BingoCardProbe.CardView("test-card", 123L, List.of(tiles), "[1, 4, 3, 2, 15]", "lines:1");
    }

    @Test
    void allTwentyTwoMusicDiscsAreRetired() {
        List<String> discs = List.of(
                "minecraft:music_disc_11", "minecraft:music_disc_13", "minecraft:music_disc_5",
                "minecraft:music_disc_blocks", "minecraft:music_disc_bounce", "minecraft:music_disc_cat",
                "minecraft:music_disc_chirp", "minecraft:music_disc_creator",
                "minecraft:music_disc_creator_music_box", "minecraft:music_disc_far",
                "minecraft:music_disc_lava_chicken", "minecraft:music_disc_mall",
                "minecraft:music_disc_mellohi", "minecraft:music_disc_otherside",
                "minecraft:music_disc_pigstep", "minecraft:music_disc_precipice",
                "minecraft:music_disc_relic", "minecraft:music_disc_stal", "minecraft:music_disc_strad",
                "minecraft:music_disc_tears", "minecraft:music_disc_wait", "minecraft:music_disc_ward");
        assertEquals(22, discs.size());
        for (String id : discs) {
            assertTrue(RetiredGoalGuard.isRetiredObjective(id), "应判退役：" + id);
        }
    }

    @Test
    void allNineExplorerMapsAreRetired() {
        List<String> maps = List.of(
                "minecraft:abandoned_camp_map", "minecraft:buried_ancient_city_map",
                "minecraft:buried_mineshaft_map", "minecraft:buried_treasure_map",
                "minecraft:buried_trial_chambers_map", "minecraft:desert_pyramid_map",
                "minecraft:jungle_pyramid_map", "minecraft:warm_ocean_ruins_map",
                "minecraft:woodland_mansion_map");
        assertEquals(9, maps.size());
        for (String id : maps) {
            assertTrue(RetiredGoalGuard.isRetiredObjective(id), "应判退役：" + id);
        }
    }

    @Test
    void allSixMobHeadsAreRetired() {
        List<String> heads = List.of(
                "minecraft:creeper_head", "minecraft:dragon_head", "minecraft:piglin_head",
                "minecraft:skeleton_skull", "minecraft:wither_skeleton_skull",
                "minecraft:zombie_head");
        assertEquals(6, heads.size());
        for (String id : heads) {
            assertTrue(RetiredGoalGuard.isRetiredObjective(id), "应判退役：" + id);
        }
    }

    @Test
    void stillObtainableItemsAreNotRetired() {
        for (String id : List.of(
                "minecraft:map", "minecraft:filled_map", "minecraft:music_disc_placeholder_unknown",
                "minecraft:stone", "minecraft:oak_leaves", "minecraft:glass_bottle",
                "minecraft:player_head", "minecraft:dragon_egg", "minecraft:skeleton_head",
                "infinity_bingo:one_of_music_disc", "infinity_bingo:one_of_explorer_map",
                "infinity_bingo:one_of_mob_head",
                "infinity_bingo:kill_zombie", "minecraft:book")) {
            assertFalse(RetiredGoalGuard.isRetiredObjective(id), "不应判退役：" + id);
        }
        assertFalse(RetiredGoalGuard.isRetiredObjective(null));
        assertFalse(RetiredGoalGuard.isRetiredObjective(" "));
    }

    @Test
    void findRetiredReturnsOffendersInTileOrder() {
        BingoCardProbe.CardView view = card(
                tile(0, 0, "minecraft:stone"),
                tile(1, 0, "minecraft:music_disc_pigstep"),
                tile(2, 0, "infinity_bingo:one_of_music_disc"),
                tile(3, 0, "minecraft:buried_treasure_map"),
                tile(4, 0, "minecraft:music_disc_pigstep"));
        List<String> found = RetiredGoalGuard.findRetired(view);
        assertEquals(List.of("minecraft:music_disc_pigstep", "minecraft:buried_treasure_map",
                "minecraft:music_disc_pigstep"), found);
        assertEquals(2, RetiredGoalGuard.retiredKindCount(found));
    }

    @Test
    void cleanCardHasNoRetired() {
        BingoCardProbe.CardView view = card(
                tile(0, 0, "minecraft:stone"),
                tile(1, 0, "infinity_bingo:one_of_music_disc"),
                tile(2, 0, "infinity_bingo:one_of_explorer_map"),
                tile(3, 0, "infinity_bingo:rand_some_3_6"),
                tile(4, 0, "minecraft:filled_map"));
        assertTrue(RetiredGoalGuard.findRetired(view).isEmpty());
        assertEquals(0, RetiredGoalGuard.retiredKindCount(List.of()));
        assertEquals(0, RetiredGoalGuard.retiredKindCount(null));
        assertTrue(RetiredGoalGuard.findRetired(null).isEmpty());
    }
}
