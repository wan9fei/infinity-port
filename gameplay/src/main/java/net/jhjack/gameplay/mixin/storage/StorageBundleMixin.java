package net.jhjack.gameplay.mixin.storage;

import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.jhjack.gameplay.speedrun.client.StorageHighlight;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientBundleTooltip;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientBundleTooltip.class)
abstract class StorageBundleMixin {
    @Inject(method = "extractSlot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;item(Lnet/minecraft/world/item/ItemStack;III)V"))
    private void gameplay$markBundle(int number, int x, int y, List<ItemStackTemplate> items, int index, Font font,
                                     GuiGraphicsExtractor graphics, CallbackInfo ci, @Local ItemStack item) {
        StorageHighlight.preview(graphics, item, x + 4, y + 4);
    }
}
