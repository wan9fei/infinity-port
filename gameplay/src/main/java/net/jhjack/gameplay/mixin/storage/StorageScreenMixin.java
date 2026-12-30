package net.jhjack.gameplay.mixin.storage;

import java.util.List;
import net.jhjack.gameplay.speedrun.client.ItemDetails;
import net.jhjack.gameplay.speedrun.client.StorageHighlight;
import net.jhjack.gameplay.speedrun.client.StorageTooltip;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
abstract class StorageScreenMixin implements StorageHighlight.Hover {
    @Shadow protected @Nullable Slot hoveredSlot;
    @Unique private final StorageTooltip gameplay$details = new StorageTooltip();

    @Override public @Nullable Slot gameplay$hoveredStorageSlot() {
        return hoveredSlot;
    }

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void gameplay$markStorageSlot(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        StorageHighlight.slot(graphics, ((AbstractContainerScreen<?>) (Object) this).getMenu(), slot);
    }

    @Inject(method = "extractTooltip", at = @At("HEAD"), cancellable = true)
    private void gameplay$hideBehindDetails(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        if (ItemDetails.open()) ci.cancel();
    }

    // Keep the screen's own tooltip text, image, style and carried-item visibility checks.
    @ModifyArg(method = "extractTooltip", index = 1, at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/GuiGraphicsExtractor;setTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Ljava/util/List;Ljava/util/Optional;IILnet/minecraft/resources/Identifier;Z)V"))
    private List<Component> gameplay$explainStorageSlot(List<Component> lines) {
        return gameplay$details.append((AbstractContainerScreen<?>) (Object) this, hoveredSlot, lines);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void gameplay$turnDetailsPage(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (gameplay$details.turn(hoveredSlot, event.key())) cir.setReturnValue(true);
    }
}
