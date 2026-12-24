package net.jhjack.gameplay.mixin.relay;

import com.jhjack.relay.client.RelayHud;
import com.jhjack.relay.net.HudData;
import net.jhjack.gameplay.speedrun.client.SpeedClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RelayHud.class, remap = false)
abstract class GuideHudMixin {
    @Shadow private HudData lastData;
    @Unique private int gameplay$revision;

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void gameplay$refresh(CallbackInfo ci) {
        if (gameplay$revision != SpeedClient.revision()) {
            gameplay$revision = SpeedClient.revision();
            lastData = null;
        }
    }
}
