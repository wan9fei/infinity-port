package net.jhjack.gameplay.mixin.storage;

import net.jhjack.gameplay.speedrun.client.StorageHighlight;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tweakeroo and MiniHUD share MaLiLib's preview renderer. The pose is already translated and scaled. */
@Pseudo
@Mixin(targets = "fi.dy.masa.malilib.render.InventoryOverlay", remap = false)
abstract class MaLiLibPreviewMixin {
    @Inject(method = "renderStackAt(Lfi/dy/masa/malilib/render/GuiContext;Lnet/minecraft/world/item/ItemStack;FFFDD)V",
            at = @At(value = "INVOKE",
                    target = "Lfi/dy/masa/malilib/render/GuiContext;item(Lnet/minecraft/world/item/ItemStack;II)V"),
            require = 0)
    private static void gameplay$markPreview(@Coerce Object context, ItemStack item, float x, float y,
                                             float scale, double mouseX, double mouseY, CallbackInfo ci) {
        if (context instanceof GuiGraphicsExtractor graphics) StorageHighlight.preview(graphics, item, 0, 0);
    }
}
