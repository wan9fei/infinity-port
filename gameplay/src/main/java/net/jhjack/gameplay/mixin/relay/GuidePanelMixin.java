package net.jhjack.gameplay.mixin.relay;

import com.jhjack.relay.net.HudData;
import java.util.List;
import net.jhjack.gameplay.speedrun.client.SpeedClient;
import net.jhjack.gameplay.speedrun.client.SpeedPanel;
import net.jhjack.gameplay.speedrun.client.SpeedText;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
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
    @Shadow @Final private List<?> rows;
    @Shadow abstract void finish(int accent, float time, float progress);

    @Inject(method = "compose", at = @At("RETURN"))
    private void gameplay$guide(HudData data, CallbackInfo ci) {
        var frame = SpeedClient.frame();
        var task = frame.current();
        if (task == null) return;
        int accent = frame.focus() == 0 ? 0xFF78E3DD : 0xFFFFD46B;
        line(SpeedText.heading(frame), accent, SpeedText.distance(task), 0xFF84E7AD);
        var body = new SpeedPanel(frame, Minecraft.getInstance().font);
        // Relay still measures, anchors and scales all rows. Attach the
        // item body to its first row, retaining plain text as a fallback.
        line(SpeedText.describe(task, frame.title()), 0xFFF1F6FF, "", 0);
        if (rows.getLast() instanceof SpeedPanel.Anchor anchor) {
            anchor.gameplay$attach(body);
            for (int i = 1; i < body.lines(); i++) line("", 0, "", 0);
        } else line(SpeedText.detail(task), 0xFFB8C8DA, "", 0);
        finish(accent, -1, -1);
    }
}
