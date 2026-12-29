package net.jhjack.gameplay.mixin.relay;

import net.jhjack.gameplay.speedrun.client.SpeedPanel;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "com.jhjack.relay.client.HudLayout$Row", remap = false)
abstract class GuideRowMixin implements SpeedPanel.Anchor {
    @Unique private @Nullable SpeedPanel gameplay$body;

    @Override public void gameplay$attach(SpeedPanel panel) { gameplay$body = panel; }
    @Override public @Nullable SpeedPanel gameplay$panel() { return gameplay$body; }
}
