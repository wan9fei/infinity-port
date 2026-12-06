package net.jhjack.gameplay.mixin.bingo.client;

import me.jfenn.bingo.client.common.hud.screen.BingoCardsWidget;
import net.jhjack.gameplay.bingo.CompositeTooltipPaginator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Routes mouse-wheel scrolling to the hovered composite objective tooltip when more than one page
 * of sub-items is present, preventing horizontal card carousel scrolling during tooltip inspection
 * (#4).
 */
@Mixin(value = BingoCardsWidget.class, remap = false)
public class BingoCardsWidgetMixin {

    @Inject(method = "mouseScrolled(DDD)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void gameplay$scrollCompositeTooltip(
            double mouseX, double mouseY, double scrollDelta, CallbackInfoReturnable<Boolean> cir) {
        if (CompositeTooltipPaginator.consumeScroll(scrollDelta)) {
            cir.setReturnValue(true);
        }
    }
}
