package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.SpawnFixRules;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M41-B2：随机 {@code infinity:dim_<id>} 维度里的骆驼刷怪放宽（只在原版谓词返回 {@code false} 时介入）。
 *
 * <p>26.3 的 {@code Camel#checkCamelSpawnRules}（反编译源码 {@code Camel.java:145-149}）：
 * {@code level.getBlockState(pos.below()).is(BlockTags.CAMELS_SPAWNABLE_ON) && isBrightEnoughToSpawn}。
 * {@code #minecraft:camels_spawnable_on} 是沙子系列方块，随机维度的地表永远不满足；骆驼又只在
 * 1–3 只/群系的现代追加池里（权重 1–20，需要更长窗口），普查里因此零出现。
 *
 * <p>放宽后：随机维度 + 配置开 + 原版亮度条件 + 脚下完整固体方块即可；原版维度不变。见
 * {@link SpawnFixRules#relaxedGroundSpawnRules}。开关
 * {@code randomMobs.camelSpawnRelaxed}（默认开）。
 *
 * <p>{@code require = 1}：26.3 钉死版本，签名变化应当启动失败。
 */
@Mixin(Camel.class)
public abstract class CamelSpawnRulesMixin {

    /**
     * {@code public static boolean checkCamelSpawnRules(EntityType<Camel>, LevelAccessor,
     * EntitySpawnReason, BlockPos, RandomSource)}.
     */
    private static final String CHECK =
            "checkCamelSpawnRules(Lnet/minecraft/world/entity/EntityType;"
                    + "Lnet/minecraft/world/level/LevelAccessor;"
                    + "Lnet/minecraft/world/entity/EntitySpawnReason;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/util/RandomSource;)Z";

    @Inject(method = CHECK, at = @At("RETURN"), cancellable = true, require = 1)
    private static void infinity$relaxCamelSpawnRules(EntityType<?> type, LevelAccessor level,
                                                      EntitySpawnReason reason, BlockPos pos,
                                                      RandomSource random,
                                                      CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            return;                                  // 原版已经放行（真沙漠世界）：什么都不做
        }
        cir.setReturnValue(SpawnFixRules.camelSpawnRelaxed(level, reason, pos));
    }
}
