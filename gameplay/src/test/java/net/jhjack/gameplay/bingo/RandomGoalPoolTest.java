package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@link RandomGoalPool} 的纯逻辑/资源单测（不加载 Minecraft/Bingo 类）。
 *
 * <p>覆盖：第一件从全池均匀抽、后续优先同家族（escape=0 时完全家族内）、escape=1 时允许全池、
 * 结果无重复、K 被夹到 1..min(pool, 16)、同种子确定性；以及打包进 jar 的
 * {@code infinity/item_families.json} + {@code infinity/random_goals.json} 能被正确读出来
 * （1304 个物品、9 个随机目标、缠根泥土家族含草方块/菌丝/泥土/砂土）。
 */
class RandomGoalPoolTest {

    private static List<String> pool(int n) {
        List<String> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add("minecraft:item_" + i);
        }
        return list;
    }

    /** 12 个物品、一个 4 人家族（0,1,2,3）的合成池。 */
    private static RandomGoalPool synthetic() {
        List<String> pool = pool(12);
        int[][] families = {{0, 1, 2, 3}, {4, 5}, {6}, {7, 8, 9}, {10, 11}};
        int[] itemFamily = {0, 0, 0, 0, 1, 1, 2, 3, 3, 3, 4, 4};
        Map<String, RandomGoalPool.Spec> specs = new HashMap<>();
        specs.put("infinity_bingo:rand", new RandomGoalPool.Spec(
                "infinity_bingo:rand", "some_of", 2, 6));
        return RandomGoalPool.forTest(pool, families, itemFamily, specs);
    }

    @Test
    void selectsKMembersWithoutDuplicates() {
        RandomGoalPool p = synthetic();
        for (long seed = 0; seed < 20; seed++) {
            List<String> picked = p.select(3, new Random(seed), 0.15);
            assertEquals(3, picked.size());
            assertEquals(3, new HashSet<>(picked).size(), "不应有重复");
            for (String id : picked) {
                assertTrue(id.startsWith("minecraft:item_"));
            }
        }
    }

    @Test
    void clampsKToPoolAndMax() {
        RandomGoalPool p = synthetic();
        assertEquals(1, p.select(0, new Random(1), 0.15).size(), "K<1 应夹到 1");
        assertEquals(12, p.select(99, new Random(1), 0.15).size(), "K>pool 应夹到 pool");
        // MAX_K = 16，池只有 12，因此 12 是上限。
        assertTrue(p.select(99, new Random(1), 0.15).size() <= 12);
    }

    @Test
    void familyPreferenceWithZeroEscapeKeepsSubsequentPicksInFamily() {
        // 池 12 个；选中第一个后，其家族有 3 个剩余成员。K=4 时 escape=0 → 后续 3 个必须来自家族。
        boolean sawFamilyFirst = false;
        for (long seed = 0; seed < 200; seed++) {
            List<String> picked = ((RandomGoalPool) synthetic()).select(4, new Random(seed), 0.0);
            assertEquals(4, picked.size());
            int first = Integer.parseInt(picked.get(0).substring("minecraft:item_".length()));
            int[] family = familyOf(first);
            Set<Integer> familySet = new HashSet<>();
            for (int idx : family) {
                familySet.add(idx);
            }
            // 剩余成员中，属于家族的数量不得少于 2（家族本来有 4 个，最多只能取 3 个）。
            int inFamily = 0;
            for (int i = 1; i < picked.size(); i++) {
                int idx = Integer.parseInt(picked.get(i).substring("minecraft:item_".length()));
                if (familySet.contains(idx)) {
                    inFamily++;
                }
            }
            if (first >= 0 && first <= 3) {
                sawFamilyFirst = true;
                assertEquals(3, inFamily, "escape=0 时 family(0..3) 的第一个物品后续 3 个都应在家族内");
            } else if (first == 4 || first == 5) {
                assertEquals(1, inFamily, "family(4,5) 只有 1 个剩余成员");
            }
        }
        assertTrue(sawFamilyFirst, "200 个种子里应该抽到过 0..3 家族的第一个物品");
    }

    @Test
    void escapeProbabilityAllowsPicksOutsideFamily() {
        // escape=1 → 每个后续抽取都直接全池抽，4 人小家族不应该总是占满后续 3 格。
        boolean sawOutside = false;
        for (long seed = 0; seed < 100 && !sawOutside; seed++) {
            List<String> picked = synthetic().select(4, new Random(seed), 1.0);
            int first = Integer.parseInt(picked.get(0).substring("minecraft:item_".length()));
            int[] family = familyOf(first);
            Set<Integer> familySet = new HashSet<>();
            for (int idx : family) {
                familySet.add(idx);
            }
            for (int i = 1; i < picked.size(); i++) {
                int idx = Integer.parseInt(picked.get(i).substring("minecraft:item_".length()));
                if (!familySet.contains(idx)) {
                    sawOutside = true;
                    break;
                }
            }
        }
        assertTrue(sawOutside, "escape=1 时应该出现家族外的成员");
    }

    @Test
    void deterministicForSameSeed() {
        RandomGoalPool p = synthetic();
        List<String> a = p.select(4, new Random(42L), 0.15);
        List<String> b = p.select(4, new Random(42L), 0.15);
        assertEquals(a, b);
    }

    @Test
    void firstPickIsSpreadOverWholePool() {
        // 第一件是均匀抽：不同种子的第一件应该覆盖到多个不同物品。
        Set<String> firsts = new HashSet<>();
        for (long seed = 0; seed < 300; seed++) {
            firsts.add(synthetic().select(1, new Random(seed), 0.0).get(0));
        }
        assertTrue(firsts.size() >= 8, "第一件应在大池里分散（实得 " + firsts.size() + " 种）");
    }

    @Test
    void specLookup() {
        RandomGoalPool p = synthetic();
        assertTrue(p.isRandomGoal("infinity_bingo:rand"));
        assertFalse(p.isRandomGoal("infinity_bingo:armor_set_diamond"));
        assertNotNull(p.spec("infinity_bingo:rand"));
        assertEquals("some_of", p.spec("infinity_bingo:rand").kind());
        assertEquals(1, p.randomGoalCount());
    }

    /** 家族表与池都是写死的，测试里复制一份（与 synthetic() 保持一致）。 */
    private static int[] familyOf(int idx) {
        return switch (idx) {
            case 0, 1, 2, 3 -> new int[] {0, 1, 2, 3};
            case 4, 5 -> new int[] {4, 5};
            case 6 -> new int[] {6};
            case 7, 8, 9 -> new int[] {7, 8, 9};
            default -> new int[] {10, 11};
        };
    }

    // ---------------------------------------------------------------------------------
    // 打包资源
    // ---------------------------------------------------------------------------------

    @Test
    void bundledResourcesLoad() {
        RandomGoalPool.resetForTest();
        RandomGoalPool pool = RandomGoalPool.get();
        assertNotNull(pool, "infinity/item_families.json + infinity/random_goals.json 应能加载");
        assertEquals(1304, pool.poolSize(),
                "池 = infinity_all_items 的 1304 个物品（已扣 8 类 one_of 分类/铜系列/黑名单/审计移除；"
                        + "0.9.18 起 9 张探险家地图 + 22 张唱片移出、5 件鹦鹉螺铠移回；"
                        + "0.9.30 起 6 个生物头颅移出改 one_of_mob_head）");
        assertEquals(9, pool.randomGoalCount(), "0.7.0 有 9 个随机池目标");

        // 固定 one_of（含 0.9.30 的 one_of_mob_head）不在 random_goals.json 里，
        // 因此 CompositeGoalRandomizer 不会把它改写成“集齐 K 个”，仍是任意 1 个即完成。
        assertFalse(pool.isRandomGoal("infinity_bingo:one_of_mob_head"),
                "one_of_mob_head 是固定 one_of，不能被随机池改写");
        assertFalse(pool.isRandomGoal("infinity_bingo:one_of_music_disc"),
                "固定 one_of 不在随机目标清单里");

        for (String id : new String[] {
                "infinity_bingo:rand_some_2_4", "infinity_bingo:rand_all_2_3",
                "infinity_bingo:rand_one_3_5"}) {
            RandomGoalPool.Spec spec = pool.spec(id);
            assertNotNull(spec, id + " 应在 random_goals.json 里");
            assertTrue(spec.kMax() >= spec.kMin() && spec.kMin() >= 1);
        }
        assertFalse(pool.isRandomGoal("infinity_bingo:armor_set_diamond"),
                "固定套装不在随机目标清单里");

        // 缠根泥土的家族应包含用户举例的那些方块（草方块/菌丝/泥土/砂土）。
        List<String> family = familyMembers(pool, "minecraft:rooted_dirt");
        assertTrue(family.contains("minecraft:grass_block"), "缠根泥土家族应含草方块");
        assertTrue(family.contains("minecraft:mycelium"), "缠根泥土家族应含菌丝");
        assertTrue(family.contains("minecraft:dirt"), "缠根泥土家族应含泥土");
        assertTrue(family.contains("minecraft:coarse_dirt"), "缠根泥土家族应含砂土");
    }

    /** 通过公共 select 反推家族：escape=0、K=家族大小+1 时从家族抽满。 */
    private static List<String> familyMembers(RandomGoalPool pool, String first) {
        // 用反射读私有字段，避免为测试暴露更多 API。
        try {
            java.lang.reflect.Field poolField = RandomGoalPool.class.getDeclaredField("pool");
            poolField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<String> ids = (List<String>) poolField.get(pool);
            java.lang.reflect.Field familyField =
                    RandomGoalPool.class.getDeclaredField("familyPools");
            familyField.setAccessible(true);
            int[][] families = (int[][]) familyField.get(pool);
            java.lang.reflect.Field itemFamilyField =
                    RandomGoalPool.class.getDeclaredField("itemFamily");
            itemFamilyField.setAccessible(true);
            int[] itemFamily = (int[]) itemFamilyField.get(pool);
            int index = ids.indexOf(first);
            List<String> members = new ArrayList<>();
            for (int familyIndex : families[itemFamily[index]]) {
                members.add(ids.get(familyIndex));
            }
            return members;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("读取 family 失败", e);
        }
    }
}
