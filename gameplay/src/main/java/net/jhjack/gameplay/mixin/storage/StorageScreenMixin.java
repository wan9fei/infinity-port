package net.jhjack.gameplay.mixin.storage;

import net.jhjack.gameplay.speedrun.client.StorageHighlight;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
abstract class StorageScreenMixin implements StorageHighlight.Hover {
    @Shadow protected @Nullable Slot hoveredSlot;

    @Override public @Nullable Slot gameplay$hoveredStorageSlot() {
        return hoveredSlot;
    }

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void gameplay$markStorageSlot(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        StorageHighlight.slot(graphics, ((AbstractContainerScreen<?>) (Object) this).getMenu(), slot);
    }
}
