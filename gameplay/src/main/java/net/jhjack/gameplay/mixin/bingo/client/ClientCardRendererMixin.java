package net.jhjack.gameplay.mixin.bingo.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.ArrayList;
import java.util.List;
import me.jfenn.bingo.client.common.hud.card.ClientCardRenderer;
import me.jfenn.bingo.client.common.state.ClientCard;
import me.jfenn.bingo.client.mixin.DrawContextAccessor;
import me.jfenn.bingo.client.platform.renderer.IDrawService;
import me.jfenn.bingo.common.map.CardTile;
import net.jhjack.gameplay.bingo.CompositeCardLore;
import net.jhjack.gameplay.bingo.CompositeTooltipPaginator;
import net.jhjack.gameplay.bingo.client.CompositeTooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2f;
import org.joml.Vector2ic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ClientCardRenderer.class, remap = false)
public class ClientCardRendererMixin {
    // Only replace the text drawer. YAMB still appends its own image grid with team colours
    // and completion overlays, including tile images which aren't represented by ItemStacks.
    @WrapOperation(method = "drawTooltip", at = @At(value = "INVOKE", target =
            "Lme/jfenn/bingo/client/platform/renderer/IDrawService;drawTooltip(Ljava/util/List;II)V"), require = 1)
    private void infinityGameplay$details(IDrawService draw, List<?> wrappedText, int x, int y, Operation<Void> original,
            @Local(argsOnly = true) ClientCard card, @Local(argsOnly = true) CardTile tile,
            @Share("details") LocalRef<CompositeTooltip.Placement> details) {
        // Decode the original components, not the wrapped text cached by YAMB.
        var lore = tile.getLore();
        int header = -1;
        for (int i = 0; i < lore.size(); i++) {
            if (CompositeCardLore.isHeader(lore.get(i).getValue())) {
                header = i;
                break;
            }
        }
        if (header < 0 || tile.isHidden()) {
            CompositeTooltipPaginator.clearHover();
            original.call(draw, wrappedText, x, y);
            return;
        }
        List<Component> title = new ArrayList<>();
        if (tile.getName() != null) title.add(tile.getName().getValue());
        List<CompositeCardLore.SubItem> rows = new ArrayList<>();
        for (int i = 0; i < lore.size(); i++) {
            if (i == header) continue;
            Component text = lore.get(i).getValue();
            var row = i < header ? null : CompositeCardLore.decode(text);
            if (row != null) rows.add(row);
            else if (text != null) title.add(text);
        }
        if (rows.isEmpty()) {
            CompositeTooltipPaginator.clearHover();
            original.call(draw, wrappedText, x, y);
            return;
        }
        List<ItemStack> icons = new ArrayList<>();
        for (var image : tile.getImageList()) {
            if (image.getItem() != null) icons.add(image.getItem().getStack());
        }
        var graphics = draw.getContext();
        var mouse = graphics.pose().transformPosition((float) x, (float) y, new Vector2f());
        String key = (card.getTeamName() == null ? "" : card.getTeamName().getValue().getString())
                + ":" + tile.getId();
        CompositeTooltip.Placement placement = (panelWidth, panelHeight) -> {
            var font = draw.getTextRenderer();
            var tooltip = CompositeTooltip.layout(key, graphics, font, title, rows, icons,
                    (int) mouse.x, (int) mouse.y, panelWidth, panelHeight);
            ((DrawContextAccessor) (Object) graphics).setTooltipDrawer(() -> tooltip.draw(graphics, font));
            return tooltip.position();
        };
        if (tile.getImageList().isEmpty()) placement.place(0, 0);
        else details.set(placement);
    }

    // This call only occurs for tiles with images. Use the actual grid size calculated by
    // YAMB and return the same text anchor to both drawers before drawTooltipAddon runs.
    @ModifyExpressionValue(method = "drawTooltip", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;positionTooltip(IIIIII)Lorg/joml/Vector2ic;"),
            require = 1)
    private Vector2ic infinityGameplay$anchor(Vector2ic original, @Local(name = "componentWidth") int panelWidth,
            @Local(name = "componentHeight") int panelHeight,
            @Share("details") LocalRef<CompositeTooltip.Placement> details) {
        return details.get() == null ? original : details.get().place(panelWidth, panelHeight);
    }
}
