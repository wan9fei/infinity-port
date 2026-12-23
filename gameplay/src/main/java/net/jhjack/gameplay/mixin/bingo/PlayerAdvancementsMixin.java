package net.jhjack.gameplay.mixin.bingo;

import java.util.Set;
import net.jhjack.gameplay.bingo.TeamAdvancementAccess;
import net.jhjack.gameplay.bingo.TeamAdvancementSync;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerAdvancements.class)
abstract class PlayerAdvancementsMixin implements TeamAdvancementAccess {
    @Shadow private ServerPlayer player;
    @Shadow @Final private Set<AdvancementHolder> progressChanged;
    @Shadow private void unregisterListeners(AdvancementHolder holder) { throw new AssertionError(); }
    @Shadow private void markForVisibilityUpdate(AdvancementHolder holder) { throw new AssertionError(); }

    @Inject(method = "award", at = @At("HEAD"), cancellable = true)
    private void gameplay$filterPrivateTask(AdvancementHolder holder, String criterion,
                                            CallbackInfoReturnable<Boolean> cir) {
        if (TeamAdvancementSync.isTask(holder) && !TeamAdvancementSync.canEarnTask(player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "award", at = @At("RETURN"))
    private void gameplay$shareCriterion(AdvancementHolder holder, String criterion,
                                         CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) TeamAdvancementSync.earned(player, holder, criterion);
    }

    // Only the announcement belongs to this lambda in 26.3. Rewards and game rules are untouched.
    @Inject(method = "lambda$award$0", at = @At("HEAD"), cancellable = true)
    private void gameplay$hideSpectatorAnnouncement(AdvancementHolder holder, DisplayInfo display,
                                                    CallbackInfo ci) {
        if (!TeamAdvancementSync.canAnnounce(player)) ci.cancel();
    }

    @Override
    public boolean gameplay$mirrorCriterion(AdvancementHolder holder, String criterion) {
        var progress = ((PlayerAdvancements) (Object) this).getOrStartProgress(holder);
        boolean complete = progress.isDone();
        if (!progress.grantProgress(criterion)) return false;
        // Keep the bookkeeping from vanilla award() without firing it recursively on spectators.
        unregisterListeners(holder);
        progressChanged.add(holder);
        if (!complete && progress.isDone()) markForVisibilityUpdate(holder);
        return true;
    }
}
