package net.jhjack.infinity.worldgen;

import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.SpawnPlacementType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * M41-B2：随机维度里三类“原版合适条件”失效的生物的<b>放置/刷怪规则放宽</b>，以及僵尸鹦鹉螺的
 * <b>水生生境</b>。
 *
 * <p>本类只放<b>判定</b>：mixin 负责把 26.3 的静态方法钩子接进来，{@link ContentTuning} 负责配置开关。
 * 判定被拆成「纯函数」（入参全是 boolean/int）和「MC 读值」两层，纯函数部分可以在没有世界、
 * 没有 server 的 JVM 单测里直接断言（见 {@code SpawnFixRulesTest}）。
 *
 * <h2>1. 僵尸鹦鹉螺（{@code minecraft:zombie_nautilus}）</h2>
 *
 * <p>26.3 的 {@code SpawnPlacements.java}（反编译源码第 87–190 行的注册块）<b>没有</b>
 * {@code ZOMBIE_NAUTILUS} 的条目：{@code EntityTypes.java:1144} 把它注册为
 * {@link net.minecraft.world.entity.MobCategory#MONSTER}，而 {@code SpawnPlacements#getPlacementType}
 * 对没有条目的类型返回 {@code NO_RESTRICTIONS}（源码 62–65 行），{@code checkSpawnRules} 对没有条目的
 * 类型直接返回 {@code true}（源码 82–83 行）。因此它一旦进入某个群系的刷怪表（
 * {@code RandomSpawnerFactory} 的现代追加池，或 {@code mob_variants.json} 的
 * 鹦鹉螺→僵尸鹦鹉螺替换），就可能在<b>任何位置</b>生成：地表、空中、岩浆上方。用户看到的
 * “浮空生成后摔死”就是这个原因。
 *
 * <p>修复：把它的放置类型改成水生的 {@link SpawnPlacementTypes#IN_WATER}、高度图改成
 * {@link Heightmap.Types#OCEAN_FLOOR}，并补一条与 {@code AbstractNautilus#checkNautilusSpawnRules}
 * （源码 134–142 行）同义的谓词：位置本身是水、上方是水、下方也是水（≥3 格水柱，排除“一格水坑”
 * 这种会在水排掉后落地的位置）。
 *
 * <p><b>与原版鹦鹉螺唯一有意的差异</b>：原版谓词还要求 {@code seaLevel - 25 <= y <= seaLevel - 5}
 * （深海带）。随机维度是 20w14 的随机地形，水位/海平面只是名义值，地形可以从深处到高处任意分布，
 * 照搬这个窄带会让僵尸鹦鹉螺在随机维度几乎永远不出现（等于换了个方式“零生成”）。所以：
 * <ul>
 *   <li>原版维度（{@link RandomDimensions#isRandomDimension(net.minecraft.server.level.ServerLevel)}
 *       {@code == false}）：保持原版鹦鹉螺的全部条件（含水深带），行为与 26.3 完全一致；</li>
 *   <li>随机 {@code infinity:dim_<id>} 维度：只去掉水深带，保留“≥3 格水柱”的水生硬条件。</li>
 * </ul>
 *
 * <p>开关 {@code randomMobs.zombieNautilusWaterOnly}（默认 {@code true}）；关掉即完全回到 M41-A 之前
 * 的“无限制”行为（{@code NO_RESTRICTIONS} + 无谓词），用于对照组，<b>不改变</b>
 * {@code randomMobs.zombieNautilus}（是否进入现代池）与 {@code randomMobs.zombieNautilusVariant}
 * （是否替换鹦鹉螺）两个既有开关的语义与 1–20 原权重。
 *
 * <h2>2. 海龟 / 骆驼 / 僵尸疣猪兽</h2>
 *
 * <p>三者的原版谓词（26.3 反编译源码）：
 * <ul>
 *   <li>海龟 {@code Turtle#checkTurtleSpawnRules}（{@code Turtle.java:146-150}）：
 *       {@code y < seaLevel + 4 && TurtleEggBlock.onSand(level, pos) && isBrightEnoughToSpawn}；
 *       {@code onSand} 要求脚下是 {@code #minecraft:sand}（{@code TurtleEggBlock.java:115-121}）。</li>
 *   <li>骆驼 {@code Camel#checkCamelSpawnRules}（{@code Camel.java:145-149}）：
 *       脚下是 {@code BlockTags.CAMELS_SPAWNABLE_ON}（沙子系列）且亮度够。</li>
 *   <li>僵尸疣猪兽：26.3 <b>有</b>放置注册（{@code SpawnPlacements.java:165}，
 *       {@code ON_GROUND + Monster#checkAnyLightMonsterSpawnRules}），谓词很宽松（
 *       {@code Monster.java:106-110} → {@code Mob#checkMobSpawnRules}），所以“放宽 placement”对它
 *       没有任何意义；它零出现的真正原因是<b>刷怪表里没有它</b>：1.16 的 106 索引基础表不含
 *       {@code zoglin}（{@code docs/research/24-random-mobs.md} §3.5、
 *       {@code docs/research/64-modern-mobs.md} §1.2），现代追加池也不含它。修复因此走
 *       {@code mob_variants.json} 的 {@code hoglin -> zoglin} 替换（hoglin 在基础表 index 100，
 *       普查里确实自然生成），不碰刷怪表工厂。</li>
 * </ul>
 *
 * <p>海龟/骆驼的放宽：仍然要求<b>基础合法性</b>——ON_GROUND 的空位检查（由
 * {@code SpawnPlacementTypes.ON_GROUND} 本身负责）加上“脚下是完整固体方块、不是空气/流体”，
 * 亮度条件与原版一致（{@code getRawBrightness(pos, 0) > 8}，{@code TRIAL_SPAWNER} 例外）。掉落的
 * 只是“必须是沙子 / 必须在海平面附近”这两条随机维度里永远无法满足的材质/高程条件。
 * 开关 {@code randomMobs.turtleSpawnRelaxed} / {@code randomMobs.camelSpawnRelaxed}（默认
 * {@code true}），且<b>只在</b>随机 {@code infinity} 维度生效，原版世界行为不变。
 */
public final class SpawnFixRules {

    /** 原版 {@code isBrightEnoughToSpawn} 的阈值：{@code getRawBrightness(pos, 0) > 8}。 */
    public static final int ANIMAL_MIN_LIGHT = 8;

    /** 原版鹦鹉螺水深带的上偏移：{@code y >= seaLevel - 25}。 */
    public static final int NAUTILUS_MIN_SEA_LEVEL_OFFSET = -25;

    /** 原版鹦鹉螺水深带的下偏移：{@code y <= seaLevel - 5}。 */
    public static final int NAUTILUS_MAX_SEA_LEVEL_OFFSET = -5;

    private SpawnFixRules() {}

    // ---------------------------------------------------------------------------------------
    // 纯判定（可在纯 JVM 单测里直接断言）
    // ---------------------------------------------------------------------------------------

    /**
     * 僵尸鹦鹉螺的“水生硬条件”：位置、上方、下方都是水（≥3 格水柱）。
     *
     * <p>为什么要求下方也是水：{@code IN_WATER} 只保证 {@code pos} 这一格是水；一格水坑/瀑布下的
     * 一格水同样满足它，但水一流动/被排掉，水生的僵尸鹦鹉螺就落地摔死——正是用户报的问题。要求
     * 3 格连续水柱后，刷怪点必然在一个真正的水体里。
     */
    public static boolean zombieNautilusWaterColumn(boolean waterAt, boolean waterAbove,
                                                   boolean waterBelow) {
        return waterAt && waterAbove && waterBelow;
    }

    /** 原版鹦鹉螺的水深带：{@code seaLevel - 25 <= y <= seaLevel - 5}（源码 {@code AbstractNautilus:134-142}）。 */
    public static boolean zombieNautilusHeightBand(int y, int seaLevel) {
        return (long) y >= (long) seaLevel + NAUTILUS_MIN_SEA_LEVEL_OFFSET
                && (long) y <= (long) seaLevel + NAUTILUS_MAX_SEA_LEVEL_OFFSET;
    }

    /**
     * 僵尸鹦鹉螺能否在 {@code (y, seaLevel)} 的水柱里生成。
     *
     * <p>原版维度完全等于 {@code AbstractNautilus#checkNautilusSpawnRules}；随机维度去掉水深带
     * （见类 javadoc）。这是本类最核心的纯函数，单测覆盖它而不用构造世界。
     */
    public static boolean zombieNautilusSpawnAllowed(boolean waterAt, boolean waterAbove,
                                                     boolean waterBelow, int y, int seaLevel,
                                                     boolean randomDimension) {
        if (!zombieNautilusWaterColumn(waterAt, waterAbove, waterBelow)) {
            return false;                              // 任何维度都必须是≥3格水柱
        }
        return randomDimension || zombieNautilusHeightBand(y, seaLevel);
    }

    /**
     * 放宽后的“可站立地表”：不是空气、是固体、不带流体、且碰撞形状是整方块。
     *
     * <p>与 {@code AnimalSpawnRulesMixin} 用的是同一套判据（那里已由 M9/M35 的 A/B 验证），本类只是把
     * 它抽成纯函数，海龟/骆驼两个谓词共用。
     */
    public static boolean fullSolidGround(boolean isAir, boolean isSolid, boolean hasFluid,
                                          boolean isFullShape) {
        return !isAir && isSolid && !hasFluid && isFullShape;
    }

    /** 原版亮度条件：{@code ignoresLightRequirements(reason) || getRawBrightness(pos, 0) > 8}。 */
    public static boolean brightEnough(int rawBrightness, EntitySpawnReason reason) {
        return EntitySpawnReason.ignoresLightRequirements(reason) || rawBrightness > ANIMAL_MIN_LIGHT;
    }

    // ---------------------------------------------------------------------------------------
    // 僵尸鹦鹉螺：SpawnPlacements 的替代注册
    // ---------------------------------------------------------------------------------------

    /** 是否是僵尸鹦鹉螺（一次对象身份比较，热路径没有 registry 查询）。 */
    public static boolean isZombieNautilus(EntityType<?> type) {
        return type == EntityTypes.ZOMBIE_NAUTILUS;
    }

    /**
     * 僵尸鹦鹉螺的放置类型：{@code IN_WATER}（修复后）或 {@code NO_RESTRICTIONS}（配置关闭 = M41-A
     * 之前的原版行为）。
     */
    public static SpawnPlacementType zombieNautilusPlacementType() {
        return ContentTuning.zombieNautilusWaterOnly()
                ? SpawnPlacementTypes.IN_WATER
                : SpawnPlacementTypes.NO_RESTRICTIONS;
    }

    /**
     * 僵尸鹦鹉螺的刷怪高度图：{@code OCEAN_FLOOR}（修复后）或 26.3 对未注册类型的默认值
     * {@code MOTION_BLOCKING_NO_LEAVES}（配置关闭）。
     */
    public static Heightmap.Types zombieNautilusHeightmapType() {
        return ContentTuning.zombieNautilusWaterOnly()
                ? Heightmap.Types.OCEAN_FLOOR
                : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
    }

    /**
     * 僵尸鹦鹉螺的 {@code checkSpawnRules} 等价谓词（{@code SpawnPlacements#checkSpawnRules} 的
     * 返回值）。配置关闭时返回 {@code true}，即“没有条目 = 任意位置”的原版语义。
     */
    public static boolean zombieNautilusSpawnRules(LevelAccessor level, BlockPos pos) {
        if (!ContentTuning.zombieNautilusWaterOnly()) {
            return true;
        }
        boolean waterAt = level.getFluidState(pos).is(FluidTags.WATER);
        BlockState above = level.getBlockState(pos.above());
        boolean waterAbove = above.is(Blocks.WATER);
        boolean waterBelow = level.getFluidState(pos.below()).is(FluidTags.WATER);
        return zombieNautilusSpawnAllowed(waterAt, waterAbove, waterBelow, pos.getY(),
                level.getSeaLevel(), RandomDimensions.isRandomDimension(level));
    }

    // ---------------------------------------------------------------------------------------
    // 海龟 / 骆驼：随机维度放宽
    // ---------------------------------------------------------------------------------------

    /**
     * 海龟放宽谓词：原版已经放行时由 mixin 直接保留；这里只处理“原版返回 false”的情况——
     * 随机维度 + 配置开 + 亮度够 + 脚下完整固体，就放行。原版维度返回 {@code false}。
     */
    public static boolean turtleSpawnRelaxed(LevelAccessor level, EntitySpawnReason reason,
                                             BlockPos pos) {
        return ContentTuning.turtleSpawnRelaxed() && relaxedGroundSpawnRules(level, reason, pos);
    }

    /** 骆驼放宽谓词；语义同 {@link #turtleSpawnRelaxed}。 */
    public static boolean camelSpawnRelaxed(LevelAccessor level, EntitySpawnReason reason,
                                            BlockPos pos) {
        return ContentTuning.camelSpawnRelaxed() && relaxedGroundSpawnRules(level, reason, pos);
    }

    /**
     * 海龟/骆驼共用的放宽判定：只在随机 {@code infinity:dim_<id>} 维度生效；亮度条件与原版完全一致；
     * 地表只要求“完整固体方块”（随机维度的地表材质是随机抽的，永远不是沙/草）。
     */
    public static boolean relaxedGroundSpawnRules(LevelAccessor level, EntitySpawnReason reason,
                                                  BlockPos pos) {
        if (!RandomDimensions.isRandomDimension(level)) {
            return false;
        }
        if (!brightEnough(level.getRawBrightness(pos, 0), reason)) {
            return false;
        }
        BlockState below = level.getBlockState(pos.below());
        return fullSolidGround(below.isAir(), below.isSolid(),
                !below.getFluidState().isEmpty(),
                below.isCollisionShapeFullBlock(level, pos.below()));
    }
}
