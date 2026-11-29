package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.SpawnFixRules;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.turtle.Turtle;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M41-B2：随机 {@code infinity:dim_<id>} 维度里的海龟刷怪放宽（只在原版谓词返回 {@code false} 时介入）。
 *
 * <p>26.3 的 {@code Turtle#checkTurtleSpawnRules}（反编译源码 {@code Turtle.java:146-150}）：
 * {@code y < seaLevel + 4 && TurtleEggBlock.onSand(level, pos) && isBrightEnoughToSpawn}。随机维度的
 * 地表是从随机方块池抽出来的（石/木板/陶瓦/…），永远不是 {@code #minecraft:sand}
 * （{@code TurtleEggBlock#onSand} → {@code isSand} 要求 {@code BlockTags.SAND}，
 * {@code TurtleEggBlock.java:115-121}），所以海龟在随机维度里零出现；即使偶尔有“海平面附近”的地形也
 * 一样。
 *
 * <p>这里保留原版已经放行的情况、保留原版<b>亮度</b>条件、只去掉“必须沙子 + 必须海平面附近”两条
 * 材质/高程条件，并要求脚下是完整固体方块（详见 {@link SpawnFixRules#relaxedGroundSpawnRules}）。
 * 只在 {@link net.jhjack.infinity.server.RandomDimensions#isRandomDimension} 为真的维度生效，原版世界、
 * 硬编码 G 维度、下界/末地行为不变。开关 {@code randomMobs.turtleSpawnRelaxed}（默认开）。
 *
 * <p>协同方式与 {@code AnimalSpawnRulesMixin} 相同：{@code @Inject(RETURN, cancellable)} 而不是重写
 * 整个谓词，这样“原版能刷的地方”永远按原版刷，放宽只处理原版判死的情况。{@code require = 1}：
 * 26.3 钉死版本，签名变化应当启动失败。
 */
@Mixin(Turtle.class)
public abstract class TurtleSpawnRulesMixin {

    /**
     * {@code public static boolean checkTurtleSpawnRules(EntityType<Turtle>, LevelAccessor,
     * EntitySpawnReason, BlockPos, RandomSource)}.
     */
    private static final String CHECK =
            "checkTurtleSpawnRules(Lnet/minecraft/world/entity/EntityType;"
                    + "Lnet/minecraft/world/level/LevelAccessor;"
                    + "Lnet/minecraft/world/entity/EntitySpawnReason;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/util/RandomSource;)Z";

    @Inject(method = CHECK, at = @At("RETURN"), cancellable = true, require = 1)
    private static void infinity$relaxTurtleSpawnRules(EntityType<?> type, LevelAccessor level,
                                                       EntitySpawnReason reason, BlockPos pos,
                                                       RandomSource random,
                                                       CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            return;                                  // 原版已经放行（真沙滩世界）：什么都不做
        }
        cir.setReturnValue(SpawnFixRules.turtleSpawnRelaxed(level, reason, pos));
    }
}
