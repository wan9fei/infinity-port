package net.jhjack.gameplay.mixin.bingo.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import me.jfenn.bingo.client.common.hud.card.ClientCardRenderer;
import me.jfenn.bingo.client.common.state.ClientCard;
import me.jfenn.bingo.client.platform.renderer.IDrawService;
import me.jfenn.bingo.common.map.CardTile;
import me.jfenn.bingo.impl.TextImpl;
import me.jfenn.bingo.platform.text.IText;
import net.jhjack.gameplay.bingo.CompositeTooltipPaginator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Slices long composite sub-item tooltips into a scrollable window on the client while hovering
 * over a tile on the Bingo card (#4).
 */
@Mixin(value = ClientCardRenderer.class, remap = false)
public class ClientCardRendererMixin {

    @WrapOperation(
            method = "drawTooltip",
            at = @At(value = "INVOKE",
                    target = "Lme/jfenn/bingo/client/platform/renderer/IDrawService;drawTooltip(Ljava/util/List;II)V"),
            require = 0)
    private void gameplay$paginateCompositeTooltip(
            IDrawService drawService,
            List<IText> text,
            int x,
            int y,
            Operation<Void> original,
            @Local(argsOnly = true) ClientCard card,
            @Local(argsOnly = true) CardTile tile) {
        String cardKey = "";
        if (card != null && card.getTeamName() != null && card.getTeamName().getValue() != null) {
            cardKey = card.getTeamName().getValue().getString();
        }
        String key = cardKey + ":" + (tile == null ? "" : tile.getId());
        List<IText> paginated = CompositeTooltipPaginator.prepareTooltipForRender(
                key,
                text,
                t -> t == null || t.getValue() == null ? "" : t.getValue().getString(),
                TextImpl::new);
        original.call(drawService, paginated, x, y);
    }
}
