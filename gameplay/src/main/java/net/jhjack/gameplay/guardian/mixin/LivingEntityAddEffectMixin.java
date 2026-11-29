package net.jhjack.gameplay.guardian.mixin;

import net.jhjack.gameplay.guardian.GuardianKeeper;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.ElderGuardian;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 在效果生效的唯一入口处取消「远古守卫者施加的挖掘疲劳」（0.9.26）。
 *
 * <p>目标方法为 MC 26.3 的
 * {@code LivingEntity#addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z}：
 *
 * <ul>
 *   <li>远古守卫者路径：{@code MobEffectUtil.addEffectToPlayersAround} 对半径 50 格内的存活玩家调用
 *       {@code ServerPlayer#addEffect(instance.copy(), elderGuardian)}，最终落到这个方法；</li>
 *   <li>命令/药水路径：单参重载是 {@code final} 且以 {@code source=null} 转发到本方法，因此
 *       {@code /effect give ... mining_fatigue} 的 source 不是远古守卫者，不会被拦；</li>
 *   <li>客户端同步：{@code ClientboundUpdateMobEffectPacket} 走 {@code forceAddEffect}，不经过本方法，
 *       客户端的药水 HUD 展示不受影响。</li>
 * </ul>
 *
 * <p>版本假设（26.3，javap 证据见 {@code docs/0.9.26-guardian-mining-fatigue.md}）：
 * 该两参重载存在且是 {@code public boolean}；{@code MobEffects.MINING_FATIGUE} 是
 * {@code Holder<MobEffect>}，用 {@link MobEffectInstance#is(net.minecraft.core.Holder)} 比较。
 * 若未来 MC 改签名，mixin 注入失败也不影响启动：配置 {@code required=false}，功能静默降级为原版。
 */
@Mixin(LivingEntity.class)
public class LivingEntityAddEffectMixin {

    /**
     * HEAD 取消：只拦「挖掘疲劳 + 远古守卫者来源」。整段 try/catch 包住，
     * 任何异常都放行原版 {@code addEffect}，绝不把异常抛进实体/服务器 tick。
     *
     * @param effect 即将施加的效果实例（可能为 {@code null}，原版容忍）
     * @param source 效果来源实体（远古守卫者为 ElderGuardian；命令/药水为 {@code null} 或药水实体）
     * @param cir    返回值回调；取消时返回 {@code false} 表示「未施加」
     */
    @Inject(
            method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true)
    private void gameplay$suppressElderGuardianMiningFatigue(
            MobEffectInstance effect, Entity source, CallbackInfoReturnable<Boolean> cir) {
        try {
            // 快速路径：绝大多数 addEffect 到这里就返回（不是挖掘疲劳就无需看来源/配置）。
            if (effect == null || !effect.is(MobEffects.MINING_FATIGUE)) {
                return;
            }
            if (!(source instanceof ElderGuardian)) {
                return;
            }
            if (!GuardianKeeper.shouldSuppressNow(true, true)) {
                return;
            }
            GuardianKeeper.noteSuppressed();
            cir.setReturnValue(false);
        } catch (Throwable t) {
            GuardianKeeper.noteSuppressionError(t);
        }
    }
}
