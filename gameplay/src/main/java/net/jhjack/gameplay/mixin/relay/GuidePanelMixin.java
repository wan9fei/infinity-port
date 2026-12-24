package net.jhjack.gameplay.mixin.relay;

import com.jhjack.relay.net.HudData;
import net.jhjack.gameplay.speedrun.client.SpeedClient;
import net.jhjack.gameplay.speedrun.client.SpeedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Append to Relay's own flow, inheriting its configured anchor, scaling, colors and clipping. */
@Pseudo
@Mixin(targets = "com.jhjack.relay.client.HudLayout$Builder", remap = false)
abstract class GuidePanelMixin {
    @Shadow abstract void line(String left, int color, String right, int rightColor);
    @Shadow abstract void wrap(String value, int color, int lines, String right, int rightColor);
    @Shadow abstract void finish(int accent, float time, float progress);

    @Inject(method = "compose", at = @At("RETURN"))
    private void gameplay$guide(HudData data, CallbackInfo ci) {
        var frame = SpeedClient.frame();
        var task = frame.current();
        if (task == null) return;
        int accent = frame.focus() == 0 ? 0xFF78E3DD : 0xFFFFD46B;
        line(SpeedText.heading(frame), accent, SpeedText.distance(task), 0xFF84E7AD);
        wrap(SpeedText.describe(task, frame.title()), 0xFFF1F6FF, 2, "", 0);
        String detail = SpeedText.detail(task);
        if (!detail.isEmpty()) line(detail, 0xFFB8C8DA, "", 0);
        if (!task.target().equals(task.product()) && !task.target().startsWith("^"))
            line("目标 · " + SpeedText.label(frame), 0xFFB8C8DA, "", 0);
        finish(accent, -1, -1);
    }
}
