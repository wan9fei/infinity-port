package net.jhjack.gameplay.mixin.bingo.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.ArrayList;
import java.util.List;
import me.jfenn.bingo.client.common.hud.card.ClientCardBufferRenderer;
import me.jfenn.bingo.client.common.hud.card.ClientCardRenderer;
import me.jfenn.bingo.client.common.state.BingoHudState;
import me.jfenn.bingo.client.common.state.ClientCard;
import me.jfenn.bingo.client.mixin.DrawContextAccessor;
import me.jfenn.bingo.client.platform.renderer.IDrawService;
import me.jfenn.bingo.common.map.CardTile;
import net.jhjack.gameplay.bingo.CompositeCardLore;
import net.jhjack.gameplay.bingo.CompositeTooltipPaginator;
import net.jhjack.gameplay.bingo.client.BingoHoverTargets;
import net.jhjack.gameplay.bingo.client.CompositeTooltip;
import net.jhjack.gameplay.speedrun.client.CardCorners;
import net.jhjack.gameplay.speedrun.client.ItemDetails;
import net.jhjack.gameplay.speedrun.client.SpeedClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2f;
import org.joml.Vector2ic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientCardRenderer.class, remap = false)
public class ClientCardRendererMixin {
    @Shadow @Final private BingoHudState state;
    @Unique private final BingoHoverTargets infinityGameplay$hover = new BingoHoverTargets();

    // The first pop belongs to the optional winner banner. The second releases
    // the card transform, before tooltips. Paint here on every frame so both
    // cached and live cards follow a changed task without invalidating YAMB.
    @Inject(method = "draw", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lme/jfenn/bingo/client/platform/renderer/IMatrixStack;pop()V"), require = 1)
    private void infinityGameplay$taskTiles(IDrawService draw, ClientCard card, float x, float y, int z,
            float scale, int mouseX, int mouseY, boolean focused, boolean hovered, boolean winner,
            boolean transition, CallbackInfo ci) {
        if (transition || state.getNow().isBefore(card.getShuffledAt()
                .plus(ClientCardBufferRenderer.Companion.getSHUFFLE_DURATION()))) return;
        // YAMB passes hover for its full screen and chat HUD only. Its
        // inventory HUD still passes the real mouse position and scale.
        if (!ItemDetails.open() && SpeedClient.frame().enhanced() && scale > 0
                && (hovered || Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?>)) {
            var cell = ((ClientCardRenderer) (Object) this).getItem((int) x, (int) y, scale, mouseX, mouseY);
            if (cell != null) {
                int column = cell.getFirst(), row = cell.getSecond();
                var tile = card.getView().tile(column, row);
                if (tile != null && !tile.isHidden() && !tile.isLocked())
                    infinityGameplay$hover.publish(1 + 5 * row + column, tile);
            }
        }
        if (winner || SpeedClient.frame().current() == null) return;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        boolean ownCard = false;
        for (var member : card.getDisplay().getPlayers()) {
            if (player.getUUID().equals(member.getUuid())) {
                ownCard = true;
                break;
            }
        }
        if (!ownCard) return;
        // YAMB's getItem uses (11,21) and a 20px pitch on its 122x132 card.
        var tiles = card.getTiles();
        for (int i = 0; i < Math.min(25, tiles.size()); i++) {
            if (!SpeedClient.highlightsSlot(i + 1)) continue;
            var tile = tiles.get(i);
            if (tile == null || tile.isHidden() || tile.isLocked() || tile.getImage().isAchieved()) continue;
            var icon = tile.getImage().getItem();
            CardCorners.draw(draw.getContext(), 11 + i % 5 * 20, 21 + i / 5 * 20,
                    20, 20, !tile.getTeamKeys().isEmpty(), icon != null && icon.getStack().getCount() > 1);
        }
    }

    @Inject(method = "drawTooltip", at = @At("HEAD"), cancellable = true)
    private void infinityGameplay$hideCoveredTooltip(CallbackInfo ci) {
        if (ItemDetails.open()) {
            CompositeTooltipPaginator.clearHover();
            ci.cancel();
        }
    }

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
