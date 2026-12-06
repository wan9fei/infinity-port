package net.jhjack.gameplay.mixin.bingo;

import java.util.ArrayList;
import java.util.List;
import me.jfenn.bingo.common.card.BingoCard;
import me.jfenn.bingo.common.card.BingoCardEntry;
import me.jfenn.bingo.common.card.objective.BingoObjective;
import me.jfenn.bingo.common.map.CardTile;
import me.jfenn.bingo.common.map.CardViewService;
import me.jfenn.bingo.common.team.BingoTeam;
import me.jfenn.bingo.impl.TextImpl;
import me.jfenn.bingo.platform.text.IText;
import net.jhjack.gameplay.bingo.CompositeCardLore;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Enriches composite ({@link BingoObjective.SomeOfEntry}) Bingo card tile lore with each child
 * item's localized name and current team completion state (#4).
 */
@Mixin(value = CardViewService.class, remap = false)
public class CardViewServiceMixin {

    @Inject(
            method = "getTileState",
            at = @At("RETURN"),
            cancellable = true,
            require = 0)
    private void gameplay$appendCompositeSubItems(
            BingoTeam team,
            BingoCardEntry entry,
            BingoObjective objective,
            BingoCard card,
            CallbackInfoReturnable<CardTile> cir) {
        CardTile tile = cir.getReturnValue();
        if (tile == null || tile.isHidden() || card == null
                || !(objective instanceof BingoObjective.SomeOfEntry someOf)
                || someOf.getSomeOfObjectives().isEmpty()) {
            return;
        }
        String teamId = team == null ? null : team.getId();
        List<CompositeCardLore.SubItem> items = new ArrayList<>(someOf.getSomeOfObjectives().size());
        for (String childId : someOf.getSomeOfObjectives()) {
            BingoObjective child = card.getObjectives().get(childId);
            boolean achieved = teamId != null && child != null && gameplay$hasTeamAchieved(child, team);
            Component name = gameplay$resolveChildName(childId, child);
            items.add(new CompositeCardLore.SubItem(name, achieved));
        }
        if (items.isEmpty()) {
            return;
        }
        List<IText> mergedLore = new ArrayList<>(tile.getLore().size() + items.size() + 1);
        mergedLore.addAll(tile.getLore());
        for (MutableComponent comp : CompositeCardLore.buildDetailComponents(items)) {
            mergedLore.add(new TextImpl(comp));
        }
        cir.setReturnValue(tile.copy(
                tile.getId(),
                tile.getImage(),
                tile.getImageList(),
                tile.getAction(),
                tile.getItemTier(),
                tile.getName(),
                mergedLore,
                tile.isHidden(),
                tile.isLocked(),
                tile.isFlashingOnMap(),
                tile.isFlashing(),
                tile.getProgress(),
                tile.getTeamKeys()));
    }

    @Unique
    private static boolean gameplay$hasTeamAchieved(BingoObjective child, BingoTeam team) {
        if (child.hasTeamAchieved(team.getId())) {
            return true;
        }
        try {
            Object rawKey = BingoTeam.class.getMethod("getKey-zo6Dpdc").invoke(team);
            if (rawKey instanceof String keyStr && child.hasTeamAchieved(keyStr)) {
                return true;
            }
        } catch (Throwable ignored) {
            // Fall through to unboxed key check above
        }
        return false;
    }

    @Unique
    private static Component gameplay$resolveChildName(String childId, BingoObjective child) {
        if (child != null) {
            if (child.getDisplay() != null && child.getDisplay().getName() != null) {
                return child.getDisplay().getName().getValue();
            }
            if (child instanceof BingoObjective.ItemEntry itemEntry && itemEntry.getItemStack() != null) {
                IText stackName = itemEntry.getItemStack().getDisplayName();
                if (stackName != null) {
                    return stackName.getValue();
                }
            }
        }
        return Component.literal(childId);
    }
}
