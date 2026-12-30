package net.jhjack.gameplay.mixin.storage;

import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.jhjack.gameplay.speedrun.client.StorageTooltip;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Append after vanilla has inserted its own optional image (e.g. the bundle contents). */
@Mixin(GuiGraphicsExtractor.class)
abstract class StorageTooltipMixin {
    @ModifyArg(method = "setTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Ljava/util/List;Ljava/util/Optional;IILnet/minecraft/resources/Identifier;Z)V",
            index = 1, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;setTooltipForNextFrameInternal("
            + "Lnet/minecraft/client/gui/Font;Ljava/util/List;IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;"
            + "Lnet/minecraft/resources/Identifier;ZZ)V"))
    private List<ClientTooltipComponent> gameplay$appendItemPaths(List<ClientTooltipComponent> parts,
            @Local(argsOnly = true) Font font, @Local(argsOnly = true) List<Component> lines) {
        return StorageTooltip.combine(font, lines, parts);
    }
}
