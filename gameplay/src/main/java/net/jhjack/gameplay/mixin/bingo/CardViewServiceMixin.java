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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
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
            // In 2.15.1 BingoTeam.getKey is the inline wrapper of getId(). Avoid reflection
            // on every unfinished item for every team and every card update.
            boolean achieved = teamId != null && child != null && child.hasTeamAchieved(teamId);
            items.add(gameplay$subItem(childId, child, achieved));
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
    private static CompositeCardLore.SubItem gameplay$subItem(String id, BingoObjective child, boolean achieved) {
        var display = child == null ? null : child.getDisplay();
        var entry = child instanceof BingoObjective.ItemEntry item ? item : null;
        var handle = entry == null ? null : entry.getItemStack();
        if (handle == null && display != null) handle = display.getItem();
        ItemStack stack = handle == null ? ItemStack.EMPTY : handle.getStack();
        // Random children are created after Bingo resolved its catalog. They may have only
        // ObjectiveData.Item, with neither a display nor an IItemStack.
        if (stack == null || stack.isEmpty()) {
            Identifier key = Identifier.tryParse(entry == null ? id : entry.getItemId());
            stack = key == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(key)
                    .map(item -> item.getDefaultInstance()).orElse(ItemStack.EMPTY);
        }
        Identifier icon = stack.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(stack.getItem());
        Component name = display != null && display.getName() != null ? display.getName().getValue() : null;
        if (!stack.isEmpty() && (entry != null || name == null)) name = CompositeCardLore.itemName(stack);
        if (name == null) name = Component.translatableWithFallback("infinity.bingo.unknown", "Unknown objective");
        if (entry != null && entry.getItemCount() > 1) {
            name = name.copy().append(" × " + entry.getItemCount());
        }
        return new CompositeCardLore.SubItem(name, icon, achieved);
    }
}
