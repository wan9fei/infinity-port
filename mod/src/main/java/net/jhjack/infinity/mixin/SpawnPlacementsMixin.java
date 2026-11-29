package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.SpawnFixRules;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.SpawnPlacementType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M41-B2：给 <b>没有</b> {@code SpawnPlacements} 条目的 {@code minecraft:zombie_nautilus} 补一套
 * “水生”放置规则，只改注册表查询的三个公开入口，<b>不往私有 {@code DATA_BY_TYPE} 里塞条目</b>。
 *
 * <h2>为什么不真的“注册”</h2>
 *
 * <p>26.3 的 {@code SpawnPlacements#register} 是 {@code private static}，并且对重复注册直接
 * {@code throw new IllegalStateException("Duplicate registration for type ...")}（反编译源码 53–60
 * 行）。用反射/accessor 去调用它需要猜方法名、还要自己防重复；而所有调用方其实只经过三个公开静态
 * 方法：{@code getPlacementType}（{@code isSpawnPositionOk} 也走它）、{@code getHeightmapType}、
 * {@code checkSpawnRules}（{@code NaturalSpawner} 的两条自然生成路径：
 * {@code isValidSpawnPostitionForType} 用前两个，{@code spawnMobsForChunkGeneration} 也用同一套）。
 * 在这三个入口的 {@code RETURN} 处做类型特判，效果与“注册”完全等价，却：
 *
 * <ul>
 *   <li>不碰私有 map → 不可能与既有/其他 mod 的注册冲突，<b>重复注册防护是结构性的</b>；</li>
 *   <li>不依赖类加载时机（不需要 mod initializer 在 {@code SpawnPlacements} 的 {@code <clinit>}
 *       之前跑），也不会在 registry 冻结前访问 registry；</li>
 *   <li>{@code /summon}、刷怪蛋、刷怪笼、结构模板这些<b>不走 {@code SpawnPlacements}</b> 的路径
 *       保持原版（“只在自然生成路径生效”）。</li>
 * </ul>
 *
 * <p>配置 {@code randomMobs.zombieNautilusWaterOnly=false} 时三个钩子全部回到原版值
 * （{@code NO_RESTRICTIONS} / {@code MOTION_BLOCKING_NO_LEAVES} / 无谓词），可直接做 A/B 对照。
 * 判定细节（为什么是 3 格水柱、随机维度为什么去掉原版水深带）见
 * {@link SpawnFixRules} 的类 javadoc。
 *
 * <p>{@code require = 1}：26.3 是钉死版本，方法签名/方法名一旦变化应当启动失败，而不是安静地退化成
 * “僵尸鹦鹉螺又能满世界刷”。
 */
@Mixin(SpawnPlacements.class)
public abstract class SpawnPlacementsMixin {

    /** {@code public static SpawnPlacementType getPlacementType(EntityType<?>)}。 */
    private static final String GET_PLACEMENT_TYPE =
            "getPlacementType(Lnet/minecraft/world/entity/EntityType;)"
                    + "Lnet/minecraft/world/entity/SpawnPlacementType;";

    /** {@code public static Heightmap.Types getHeightmapType(EntityType<?>)}。 */
    private static final String GET_HEIGHTMAP_TYPE =
            "getHeightmapType(Lnet/minecraft/world/entity/EntityType;)"
                    + "Lnet/minecraft/world/level/levelgen/Heightmap$Types;";

    /** {@code public static <T extends Entity> boolean checkSpawnRules(EntityType<T>, ...)}。 */
    private static final String CHECK_SPAWN_RULES =
            "checkSpawnRules(Lnet/minecraft/world/entity/EntityType;"
                    + "Lnet/minecraft/world/level/ServerLevelAccessor;"
                    + "Lnet/minecraft/world/entity/EntitySpawnReason;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/util/RandomSource;)Z";

    @Inject(method = GET_PLACEMENT_TYPE, at = @At("RETURN"), cancellable = true, require = 1)
    private static void infinity$zombieNautilusPlacementType(EntityType<?> type,
                                                             CallbackInfoReturnable<SpawnPlacementType> cir) {
        if (!SpawnFixRules.isZombieNautilus(type)) {
            return;
        }
        cir.setReturnValue(SpawnFixRules.zombieNautilusPlacementType());
    }

    @Inject(method = GET_HEIGHTMAP_TYPE, at = @At("RETURN"), cancellable = true, require = 1)
    private static void infinity$zombieNautilusHeightmapType(EntityType<?> type,
                                                             CallbackInfoReturnable<Heightmap.Types> cir) {
        if (!SpawnFixRules.isZombieNautilus(type)) {
            return;
        }
        cir.setReturnValue(SpawnFixRules.zombieNautilusHeightmapType());
    }

    @Inject(method = CHECK_SPAWN_RULES, at = @At("RETURN"), cancellable = true, require = 1)
    private static <T extends Entity> void infinity$zombieNautilusSpawnRules(
            EntityType<T> type, ServerLevelAccessor level, EntitySpawnReason reason, BlockPos pos,
            RandomSource random, CallbackInfoReturnable<Boolean> cir) {
        if (!SpawnFixRules.isZombieNautilus(type)) {
            return;
        }
        // 原版先做“和平难度里不许生成 MONSTER”的判定；它已经返回 false 时必须保持 false，
        // 否则我们的水生谓词会把和平难度下的僵尸鹦鹉螺放出来。
        if (!cir.getReturnValueZ()) {
            return;
        }
        cir.setReturnValue(SpawnFixRules.zombieNautilusSpawnRules(level, pos));
    }
}
