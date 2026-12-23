package net.jhjack.gameplay.mixin.relay;

import com.jhjack.relay.client.RelaySetupScreen;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.jhjack.gameplay.bingo.BingoSettingsNetwork;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RelaySetupScreen.class, remap = false)
public abstract class RelaySetupScreenMixin extends Screen {
    protected RelaySetupScreenMixin(Component title) { super(title); }

    /** Relay rebuilds its widgets when changing categories. Preserve its draft across the nested screen. */
    @Inject(method = "init()V", at = @At("TAIL"))
    private void gameplay$taskSettings(CallbackInfo ci) {
        if (minecraft.getConnection() == null || !ClientPlayNetworking.canSend(BingoSettingsNetwork.Apply.TYPE)) return;
        int y = height - 27;
        List<Button> actions = children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getY() == y && b.visible).toList();
        if (actions.size() != 3) return; // Different Relay layout. /gameplay bingo settings is still available.
        int gap = 5;
        int size = Math.min(104, (width - 16 - gap * 3) / 4);
        int left = (width - 4 * size - 3 * gap) / 2;
        for (int i = 0; i < actions.size(); i++) {
            actions.get(i).setWidth(size);
            actions.get(i).setX(left + (i + 1) * (size + gap));
        }
        addRenderableWidget(Button.builder(Component.literal("Bingo 任务"), button -> {
            if (minecraft.getConnection() != null) minecraft.getConnection().sendCommand("gameplay bingo settings");
        }).bounds(left, y, size, 20).build());
    }
}
