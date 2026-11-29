package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 随机维度被动生物修复：把「脚下必须在 {@code #minecraft:animals_spawnable_on} 里」放宽为
 * 「脚下是任意完整固体方块」，<b>只对随机 {@code infinity:dim_<id>} 维度生效</b>。
 *
 * <h2>问题</h2>
 * 26.3 的 {@code Animal#checkAnimalSpawnRules} 就是（javap 反编译的原始字节码）：
 *
 * <pre>
 * boolean light = EntitySpawnReason.ignoresLightRequirements(reason)
 *         || isBrightEnoughToSpawn(level, pos);           // getRawBrightness(pos, 0) &gt; 8
 * return level.getBlockState(pos.below()).is(BlockTags.ANIMALS_SPAWNABLE_ON) &amp;&amp; light;
 * </pre>
 *
 * {@code ANIMALS_SPAWNABLE_ON} 只有草方块、菌丝体、灰化土等少数方块。20w14 的随机维度地表是从
 * {@code SAFE_BLOCKS} 里抽出来的随机方块（石头、木板、陶瓦、……），**永远不满足这个 tag**，
 * 所以猪/牛/羊/鸡即使在该群系的 spawn 表里、亮度也够，仍然一次都刷不出来。
 *
 * <h2>修复</h2>
 * 在 {@code RETURN} 处介入：原版已经返回 {@code true} 时什么都不做；只有返回 {@code false}、配置
 * {@code randomMobs.animalsAnyGround}（默认 {@code true}）打开、且当前 level 是本端口的随机维度时，
 * 重新判定
 *
 * <pre>
 * light &amp;&amp; 脚下完整固体 &amp;&amp; 脚下不是流体
 * </pre>
 *
 * 亮度条件用与原版完全相同的阈值（{@code getRawBrightness(pos, 0) > 8}），所以随机维度白天照样
 * 不刷怪、夜晚/洞穴里刷，和原版的手感一致；变的只是「地表材质」。原版维度、43 个硬编码 G 维度、
 * 下界与末地都不满足 {@link RandomDimensions#isRandomDimension(ServerLevel)}，因此完全不受影响。
 *
 * <p>为什么不在 {@code SpawnPlacements}/ {@code NaturalSpawner} 层做：那一层每个群系/每种类型
 * 都要重新注册谓词，而且 {@code ON_GROUND} 的 {@code isValidSpawn} 检查会先放行任意固体方块，
 * 真正卡住动物的**只有**这一个 tag 判断。改这一处是最小、最精确的落点。
 *
 * <h2>签名</h2>
 * 26.3（merged jar，未混淆）的
 * {@code javap -classpath minecraft-merged.jar net.minecraft.world.entity.animal.Animal} 明确给出
 * 唯一的重载：
 *
 * <pre>
 * public static boolean checkAnimalSpawnRules(EntityType&lt;? extends Animal&gt;, LevelAccessor,
 *                                             EntitySpawnReason, BlockPos, RandomSource);
 * </pre>
 *
 * 描述符里 {@code EntityType<?>} 擦除为 {@code EntityType}，因此下面的 {@link #CHECK} 固定了
 * 5 参数 + {@code boolean} 返回。{@code require = 1}（显式写出，不依赖
 * {@code injectors.defaultRequire}）：26.3 是本项目钉死的版本，方法名一旦变化应当让启动立刻失败，
 * 而不是安静地把被动生物再次关掉。
 */
@Mixin(Animal.class)
public abstract class AnimalSpawnRulesMixin {

    /**
     * {@code public static boolean checkAnimalSpawnRules(EntityType, LevelAccessor,
     * EntitySpawnReason, BlockPos, RandomSource)}.
     */
    private static final String CHECK =
            "checkAnimalSpawnRules(Lnet/minecraft/world/entity/EntityType;"
                    + "Lnet/minecraft/world/level/LevelAccessor;"
                    + "Lnet/minecraft/world/entity/EntitySpawnReason;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/util/RandomSource;)Z";

    /** 原版 {@code isBrightEnoughToSpawn} 的阈值：{@code getRawBrightness(pos, 0) > 8}。 */
    private static final int ANIMAL_MIN_LIGHT = 8;

    @Inject(method = CHECK, at = @At("RETURN"), cancellable = true, require = 1)
    private static void infinity$animalsAnyGround(EntityType<? extends Animal> entityType,
                                                  LevelAccessor level, EntitySpawnReason reason,
                                                  BlockPos pos, RandomSource random,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            return;                                  // 原版已经放行（草方块世界）：什么都不做
        }
        if (!InfinityConfig.animalsAnyGround()) {
            return;                                  // 配置关闭：完全保持原版行为
        }
        if (!(level instanceof ServerLevel serverLevel)
                || !RandomDimensions.isRandomDimension(serverLevel)) {
            return;                                  // 只放宽随机 infinity:dim_<id> 维度
        }
        // 与原版 isBrightEnoughToSpawn 完全相同的亮度检查；COMMAND 等理由本来就不看亮度。
        if (!EntitySpawnReason.ignoresLightRequirements(reason)
                && level.getRawBrightness(pos, 0) <= ANIMAL_MIN_LIGHT) {
            return;
        }
        BlockState below = level.getBlockState(pos.below());
        if (below.isAir() || !below.isSolid() || !below.getFluidState().isEmpty()) {
            return;                                  // 空气 / 非固体 / 水面：仍然不许刷
        }
        // 「完整方块」：碰撞箱就是一个整方块（排除台阶、栅栏、告示牌之类只有一部分体积的方块，
        // 动物站在它们上面本来也不合理）。isCollisionShapeFullBlock 对同一个 state 做了缓存。
        if (!below.isCollisionShapeFullBlock(level, pos.below())) {
            return;
        }
        cir.setReturnValue(true);
    }
}
