package net.jhjack.gameplay.mixin.bingo.client;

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
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientCardRenderer.class, remap = false)
public class ClientCardRendererMixin {
    // Read raw components before Bingo caches and wraps them at 200 pixels. A drawn item list
    // also replaces the independent, unpaginated icon strip normally added by Bingo.
    @Inject(method = "drawTooltip", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinityGameplay$tooltip(IDrawService draw, ClientCard card, CardTile tile,
            int x, int y, int z, CallbackInfo ci) {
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
        if (rows.isEmpty()) return;
        List<ItemStack> icons = new ArrayList<>();
        for (var image : tile.getImageList()) {
            if (image.getItem() != null) icons.add(image.getItem().getStack());
        }
        var graphics = draw.getContext();
        var mouse = graphics.pose().transformPosition((float) x, (float) y, new Vector2f());
        String key = (card.getTeamName() == null ? "" : card.getTeamName().getValue().getString())
                + ":" + tile.getId();
        var tooltip = CompositeTooltip.layout(key, graphics, draw.getTextRenderer(), title, rows, icons);
        ((DrawContextAccessor) (Object) graphics).setTooltipDrawer(
                () -> tooltip.draw(graphics, draw.getTextRenderer(), (int) mouse.x, (int) mouse.y));
        ci.cancel();
    }
}
