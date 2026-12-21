package net.jhjack.gameplay.mixin.bingo;

import com.google.common.collect.MapMaker;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import java.util.Map;
import me.jfenn.bingo.impl.StatusEffectHandle;
import me.jfenn.bingo.platform.IPlayerHandle;
import me.jfenn.bingo.platform.IStatusEffectHandle;
import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** YAMB 2.15.1 otherwise assumes every infinite night vision effect belongs to its controller. */
@Mixin(targets = "me.jfenn.bingo.common.controller.NightVisionController", remap = false)
abstract class NightVisionControllerMixin {
    // The platform creates a new wrapper on every getEffects(). Compare underlying instances
    // by identity, without retaining effects that expired through death, milk, or disconnect.
    @Unique private final Map<MobEffectInstance, Boolean> infinityGameplay$grants =
            new MapMaker().weakKeys().makeMap();

    @ModifyExpressionValue(method = "updateNightVision", require = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Lme/jfenn/bingo/platform/IPlayerHandle;addEffect(Lme/jfenn/bingo/platform/EffectType;IIZZ)Lme/jfenn/bingo/platform/IStatusEffectHandle;"))
    private IStatusEffectHandle infinityGameplay$recordGrant(IStatusEffectHandle handle) {
        if (handle instanceof StatusEffectHandle effect) {
            infinityGameplay$grants.put(effect.getInstance(), Boolean.TRUE);
        }
        return handle;
    }

    @WrapWithCondition(method = "updateNightVision", require = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Lme/jfenn/bingo/platform/IPlayerHandle;removeEffect(Lme/jfenn/bingo/platform/IStatusEffectHandle;)V"))
    private boolean infinityGameplay$mayRevoke(IPlayerHandle player, IStatusEffectHandle handle) {
        if (!(handle instanceof StatusEffectHandle effect)) return true;
        MobEffectInstance active = effect.getInstance();
        return infinityGameplay$grants.remove(active) != null && active.getAmplifier() == 0 && !active.isVisible();
    }
}
