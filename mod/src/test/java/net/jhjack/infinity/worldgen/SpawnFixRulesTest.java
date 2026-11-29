package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.worldgen.RandomMobVariants.Group;
import net.jhjack.infinity.worldgen.RandomMobVariants.Strategy;
import net.jhjack.infinity.worldgen.RandomMobVariants.Value;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.level.levelgen.Heightmap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M41-B2：僵尸鹦鹉螺水生限制 + 海龟/骆驼放宽 + 牛→哞菇 / 疣猪兽→僵尸疣猪兽变种的数据/纯判定测试。
 *
 * <p>这里<b>不</b>构造 {@code ServerLevel}/{@code ChunkAccess}：真正需要世界状态的只有两个 mixin 的
 * 注入点（{@code SpawnPlacements} 的 {@code getPlacementType}/{@code getHeightmapType}/
 * {@code checkSpawnRules} 和 {@code Turtle}/{@code Camel} 的静态谓词），它们的判定逻辑已经抽成
 * {@link SpawnFixRules} 的纯函数（boolean/int 入参），所以本测试覆盖“决策表”本身；注入点与
 * {@code NaturalSpawner} 的接线只能在服务器里验证（报告 §7 列为未验证）。
 *
 * <p>需要 MC bootstrap 的两类断言（{@link SpawnPlacementTypes}、{@link Heightmap.Types}、
 * {@link EntityTypes} 常量、{@code mob_variants.json} 里的实体 id）沿用
 * {@code RandomMobVariantsTest} 的 {@code Bootstrap.bootStrap()} 模式。
 */
class SpawnFixRulesTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void setUp() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @AfterEach
    void clearOverrides() {
        TuningSupport.clearOverrides();
        RandomMobVariants.reload();
    }

    // ---------------------------------------------------------------------------------------
    // 僵尸鹦鹉螺：纯决策表
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("a zombie nautilus needs water at, above and below its spawn position")
    void waterColumnRequiresThreeWaterBlocks() {
        assertTrue(SpawnFixRules.zombieNautilusWaterColumn(true, true, true));
        // 水面（上方是空气）：水一退就落地，正是用户报的“浮空摔死”的来源之一。
        assertFalse(SpawnFixRules.zombieNautilusWaterColumn(true, false, true));
        // 陆地/空中（位置本身不是水）：NO_RESTRICTIONS 时代最常见的错误生成点。
        assertFalse(SpawnFixRules.zombieNautilusWaterColumn(false, true, true));
        // 水底只有一格水（下方是固体）：同样不是可长期存活的水体。
        assertFalse(SpawnFixRules.zombieNautilusWaterColumn(true, true, false));
    }

    @Test
    @DisplayName("the vanilla nautilus depth band is kept for vanilla dimensions only")
    void vanillaDepthBandOnlyAppliesOutsideRandomDimensions() {
        // 原版 = AbstractNautilus#checkNautilusSpawnRules: seaLevel-25 <= y <= seaLevel-5.
        assertTrue(SpawnFixRules.zombieNautilusHeightBand(38, 63));
        assertFalse(SpawnFixRules.zombieNautilusHeightBand(37, 63), "seaLevel-26 is too deep");
        assertFalse(SpawnFixRules.zombieNautilusHeightBand(59, 63), "seaLevel-4 is too shallow");

        // 原版维度：完全等于原版谓词。
        assertTrue(SpawnFixRules.zombieNautilusSpawnAllowed(true, true, true, 38, 63, false));
        assertFalse(SpawnFixRules.zombieNautilusSpawnAllowed(true, true, true, 70, 63, false),
                "above the vanilla band: vanilla nautilus never spawns there");

        // 随机维度：去掉名义海平面带，但水柱硬条件不变。
        assertTrue(SpawnFixRules.zombieNautilusSpawnAllowed(true, true, true, 70, 63, true));
        assertTrue(SpawnFixRules.zombieNautilusSpawnAllowed(true, true, true, 38, 63, true));
        assertFalse(SpawnFixRules.zombieNautilusSpawnAllowed(true, true, false, 70, 63, true),
                "a one-block pond must never spawn a water mob");
        assertFalse(SpawnFixRules.zombieNautilusSpawnAllowed(false, true, true, 70, 63, true),
                "land/air is never allowed after the fix");
    }

    @Test
    @DisplayName("the height band arithmetic cannot overflow on extreme sea levels")
    void heightBandIsOverflowSafe() {
        // Integer.MIN_VALUE / MAX_VALUE: the comparison is widened to long on purpose.
        assertFalse(SpawnFixRules.zombieNautilusHeightBand(Integer.MIN_VALUE, 63));
        assertFalse(SpawnFixRules.zombieNautilusHeightBand(Integer.MAX_VALUE, -63));
        assertTrue(SpawnFixRules.zombieNautilusHeightBand(0, 25), "y=0, seaLevel=25 -> band 0..20");
    }

    @Test
    @DisplayName("the config switch flips the placement and the heightmap independently")
    void placementAndHeightmapFollowTheConfigSwitch() {
        // Default: ON -> IN_WATER + OCEAN_FLOOR.
        assertEquals(SpawnPlacementTypes.IN_WATER, SpawnFixRules.zombieNautilusPlacementType());
        assertEquals(Heightmap.Types.OCEAN_FLOOR, SpawnFixRules.zombieNautilusHeightmapType());

        // OFF: exactly the pre-M41-B2 "no SpawnPlacements entry" behaviour.
        TuningSupport.override(ContentTuning.ZOMBIE_NAUTILUS_WATER_ONLY, false);
        assertEquals(SpawnPlacementTypes.NO_RESTRICTIONS, SpawnFixRules.zombieNautilusPlacementType());
        assertEquals(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                SpawnFixRules.zombieNautilusHeightmapType());
    }

    @Test
    @DisplayName("the spawn placement is applied to zombie_nautilus and to nothing else")
    void onlyZombieNautilusIsAffected() {
        assertTrue(SpawnFixRules.isZombieNautilus(EntityTypes.ZOMBIE_NAUTILUS));
        assertFalse(SpawnFixRules.isZombieNautilus(EntityTypes.NAUTILUS),
                "the nautilus keeps its vanilla registration");
        assertFalse(SpawnFixRules.isZombieNautilus(EntityTypes.COW));
        assertFalse(SpawnFixRules.isZombieNautilus(EntityTypes.TURTLE));
        assertFalse(SpawnFixRules.isZombieNautilus(EntityTypes.CAMEL));
        assertFalse(SpawnFixRules.isZombieNautilus(EntityTypes.ZOGLIN));
    }

    // ---------------------------------------------------------------------------------------
    // 海龟 / 骆驼：放宽判定的公共部分
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the relaxed ground rule is the same as AnimalSpawnRulesMixin's ground test")
    void relaxedGroundRequiresAFullSolidGround() {
        assertTrue(SpawnFixRules.fullSolidGround(false, true, false, true));
        assertFalse(SpawnFixRules.fullSolidGround(true, true, false, true), "air below");
        assertFalse(SpawnFixRules.fullSolidGround(false, false, false, true), "non-solid below");
        assertFalse(SpawnFixRules.fullSolidGround(false, true, true, true), "fluid below");
        assertFalse(SpawnFixRules.fullSolidGround(false, true, false, false),
                "a slab/fence/wall is not a full block");
    }

    @Test
    @DisplayName("the light rule is exactly the vanilla getRawBrightness > 8 / TRIAL_SPAWNER rule")
    void lightRuleMatchesVanilla() {
        assertEquals(8, SpawnFixRules.ANIMAL_MIN_LIGHT);
        assertFalse(SpawnFixRules.brightEnough(8, EntitySpawnReason.NATURAL), "8 is not enough");
        assertTrue(SpawnFixRules.brightEnough(9, EntitySpawnReason.NATURAL));
        assertTrue(SpawnFixRules.brightEnough(0, EntitySpawnReason.TRIAL_SPAWNER),
                "trial spawners ignore the light requirement");
        assertFalse(SpawnFixRules.brightEnough(0, EntitySpawnReason.CHUNK_GENERATION),
                "chunk generation still needs light in 26.3");
    }

    // ---------------------------------------------------------------------------------------
    // 开关默认值 / 开关接线
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("all three M41-B2 switches default to true (the user wants the fix on)")
    void switchesDefaultToOn() {
        assertTrue(ContentTuning.zombieNautilusWaterOnly(),
                "randomMobs.zombieNautilusWaterOnly must default to true");
        assertTrue(ContentTuning.turtleSpawnRelaxed(),
                "randomMobs.turtleSpawnRelaxed must default to true");
        assertTrue(ContentTuning.camelSpawnRelaxed(),
                "randomMobs.camelSpawnRelaxed must default to true");
    }

    @Test
    @DisplayName("the switches are real TuningSupport keys (override reaches the getter)")
    void switchesAreWiredThroughTuningSupport() {
        TuningSupport.override(ContentTuning.ZOMBIE_NAUTILUS_WATER_ONLY, false);
        TuningSupport.override(ContentTuning.TURTLE_SPAWN_RELAXED, false);
        TuningSupport.override(ContentTuning.CAMEL_SPAWN_RELAXED, false);
        assertFalse(ContentTuning.zombieNautilusWaterOnly());
        assertFalse(ContentTuning.turtleSpawnRelaxed());
        assertFalse(ContentTuning.camelSpawnRelaxed());
        // The relaxation helpers must honour the switch, not just the flag getter.
        assertFalse(SpawnFixRules.turtleSpawnRelaxed(null, EntitySpawnReason.NATURAL, null));
        assertFalse(SpawnFixRules.camelSpawnRelaxed(null, EntitySpawnReason.NATURAL, null));
    }

    // ---------------------------------------------------------------------------------------
    // mob_variants.json：牛→哞菇 / 疣猪兽→僵尸疣猪兽
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the cow keeps its temperature group first and gains the cow -> mooshroom replace")
    void cowGainsTheMooshroomReplacementAfterItsTemperatureGroup() {
        RandomMobVariants.reload();
        List<Group> cowGroups = RandomMobVariants.table().groupsFor("minecraft:cow");
        assertEquals(2, cowGroups.size(),
                "cow groups must be the temperature data_variant + the mooshroom replace: "
                        + cowGroups.stream().map(Group::id).toList());

        // Contract kept from M35 (RandomMobVariantsTest): groupsFor(cow).get(0) is the climate-tagged
        // data_variant group. Appending the replacement keeps old saves/behaviour readable.
        Group temperature = cowGroups.get(0);
        assertEquals(Strategy.DATA_VARIANT, temperature.strategy());
        assertTrue(temperature.values().stream().allMatch(value -> value.climate() != null));

        Group mooshroom = cowGroups.get(1);
        assertEquals("cow_mooshroom", mooshroom.id());
        assertEquals(Strategy.ENTITY_REPLACE, mooshroom.strategy());
        assertEquals(List.of("minecraft:mooshroom"),
                mooshroom.values().stream().map(Value::id).toList());
        assertNull(mooshroom.enabledBy(),
                "the fix is on by default: no opt-in switch");
        assertFalse(mooshroom.vanilla().isBlank(), "the group must document the vanilla acquisition");

        // The replacement's own group (brown/red) must stay a setter with both colours, because the
        // M41-B2 replacement chain applies it to the freshly created mooshroom.
        Group mushroomVariant = RandomMobVariants.table().groupsFor("minecraft:mooshroom").get(0);
        assertEquals(Strategy.SETTER, mushroomVariant.strategy());
        assertEquals("setVariant", mushroomVariant.method());
        assertEquals(List.of("red", "brown"),
                mushroomVariant.values().stream().map(Value::id).toList());
    }

    @Test
    @DisplayName("the natural hoglin gains a hoglin -> zoglin replacement")
    void hoglinGainsTheZoglinReplacement() {
        RandomMobVariants.reload();
        List<Group> hoglinGroups = RandomMobVariants.table().groupsFor("minecraft:hoglin");
        assertEquals(1, hoglinGroups.size(),
                "the hoglin must gain exactly one variant group: "
                        + hoglinGroups.stream().map(Group::id).toList());
        Group zoglin = hoglinGroups.get(0);
        assertEquals("hoglin_zoglin", zoglin.id());
        assertEquals(Strategy.ENTITY_REPLACE, zoglin.strategy());
        assertEquals(List.of("minecraft:zoglin"),
                zoglin.values().stream().map(Value::id).toList());
        assertNull(zoglin.enabledBy(), "the fix is on by default");
        assertNotNull(BuiltInRegistriesEntity(zoglin),
                "zoglin must be a registered 26.3 entity type");
    }

    private static Object BuiltInRegistriesEntity(Group group) {
        return net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(
                net.minecraft.resources.Identifier.parse(group.values().get(0).id()));
    }

    @Test
    @DisplayName("the table keeps every pre-M41-B2 group (32 + the 2 new ones)")
    void tableKeepsAllExistingGroups() {
        RandomMobVariants.reload();
        assertTrue(RandomMobVariants.table().size() >= 34,
                "expected 32 pre-existing + 2 M41-B2 groups, got "
                        + RandomMobVariants.table().size());
        for (String entity : List.of("minecraft:nautilus", "minecraft:zombie_nautilus",
                "minecraft:camel", "minecraft:pig", "minecraft:chicken")) {
            assertFalse(RandomMobVariants.table().groupsFor(entity).isEmpty(),
                    "pre-existing group lost for " + entity);
        }
        assertEquals(1, RandomMobVariants.table().groupsFor("minecraft:nautilus").size(),
                "the nautilus group count is pinned by RandomMobVariantsGroupSwitchTest");
    }
}
