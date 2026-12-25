package net.jhjack.gameplay.mixin.storage;

import net.jhjack.gameplay.speedrun.client.StorageHighlight;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class StorageHotbarMixin {
    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void gameplay$markHotbar(GuiGraphicsExtractor graphics, int x, int y, DeltaTracker delta,
                                     Player player, ItemStack stack, int seed, CallbackInfo ci) {
        StorageHighlight.draw(graphics, stack, x, y, true);
    }
}
