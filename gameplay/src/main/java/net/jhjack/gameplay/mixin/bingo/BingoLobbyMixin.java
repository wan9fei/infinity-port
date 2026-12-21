package net.jhjack.gameplay.mixin.bingo;

import me.jfenn.bingo.common.spawn.SpawnService;
import me.jfenn.bingo.common.state.BingoState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** In SMP mode there is no lobby level. Keep the controller's remaining reset work. */
@Mixin(value = SpawnService.class, remap = false)
abstract class BingoLobbyMixin {
    @Shadow @Final private BingoState state;

    @Inject(method = "teleportToLobby", at = @At("HEAD"), cancellable = true, require = 0)
    private void gameplay$skipMissingSmpLobby(CallbackInfo ci) {
        if (!state.isLobbyMode()) ci.cancel();
    }
}
