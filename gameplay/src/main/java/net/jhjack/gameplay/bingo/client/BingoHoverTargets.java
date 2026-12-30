package net.jhjack.gameplay.bingo.client;

import java.util.ArrayList;
import java.util.List;
import me.jfenn.bingo.common.map.CardTile;
import me.jfenn.bingo.common.map.CardTileAction;
import net.jhjack.gameplay.bingo.CompositeCardLore;
import net.jhjack.gameplay.speedrun.RunItems;
import net.jhjack.gameplay.speedrun.SpeedWire.Need;
import net.jhjack.gameplay.speedrun.client.ItemDetails;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Resolve only the visible, currently hovered YAMB tile. Its icon can be decorative. */
public final class BingoHoverTargets {
    private static final String KILL = "infinity_bingo:kill_";
    private CardTile cached;
    private Language language;
    private String title;
    private List<Need> items;

    public void publish(int slot, CardTile tile) {
        if (tile != cached || language != Language.getInstance()) {
            cached = tile;
            language = Language.getInstance();
            title = tile.getName() == null ? "" : tile.getName().getValue().getString();
            items = targets(tile);
        }
        ItemDetails.hoverCard(slot, title, items);
    }

    static List<Need> targets(CardTile tile) {
        if (tile.isHidden() || tile.isLocked()) return List.of();
        var lore = tile.getLore();
        for (int i = 0; i < lore.size(); i++) {
            if (CompositeCardLore.isHeader(lore.get(i).getValue())) {
                // The image list may be truncated or sorted by team progress.
                // Read the actual child IDs, never the parent chest/box.
                var rows = new ArrayList<Component>();
                for (int j = i + 1; j < lore.size(); j++) rows.add(lore.get(j).getValue());
                return children(rows);
            }
        }
        String id = tile.getId();
        if (tile.getAction() instanceof CardTileAction.Advancement entry)
            return List.of(new Need("^" + entry.getId(), 1, 0));
        if (id != null && id.startsWith(KILL))
            return List.of(new Need("!" + id.substring(KILL.length()), 1, 0));
        if (!tile.getImageList().isEmpty()) return List.of();
        var display = tile.getImage().getItem();
        var image = display == null ? ItemStack.EMPTY : display.getStack();
        if (tile.getAction() instanceof CardTileAction.Item entry) {
            var stack = entry.getItem().getStack();
            if (!stack.isEmpty()) {
                int amount = image.is(stack.getItem()) ? Math.max(image.getCount(), stack.getCount()) : stack.getCount();
                return List.of(new Need(RunItems.key(stack), amount, 0));
            }
        }
        // Cards with no explicit action are safe only when their actual
        // objective ID agrees with the visible item (e.g. minecraft:stick).
        if (id == null || image.isEmpty() || !display.getIdentifier().equals(Identifier.tryParse(id))) return List.of();
        return List.of(new Need(RunItems.key(image), image.getCount(), 0));
    }

    static List<Need> children(List<Component> lore) {
        var todo = new ArrayList<Need>();
        var done = new ArrayList<Need>();
        for (Component line : lore) {
            var child = CompositeCardLore.decode(line);
            if (child == null || child.icon() == null) continue;
            var item = new Need(RunItems.key(child.icon()), quantity(child.name().getString()), 0);
            (child.achieved() ? done : todo).add(item);
        }
        todo.addAll(done);
        return List.copyOf(todo);
    }

    // CardViewServiceMixin appends this exact suffix only for item counts > 1.
    static int quantity(String name) {
        int suffix = name.lastIndexOf(" × ");
        if (suffix >= 0) {
            try {
                int value = Integer.parseInt(name, suffix + 3, name.length(), 10);
                if (value > 0 && value <= 65536) return value;
            } catch (NumberFormatException ignored) { }
        }
        return 1;
    }
}
