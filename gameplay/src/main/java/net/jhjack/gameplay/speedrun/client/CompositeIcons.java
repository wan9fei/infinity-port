package net.jhjack.gameplay.speedrun.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.jhjack.gameplay.speedrun.SpeedWire.Preview;
import net.jhjack.gameplay.speedrun.SpeedWire.Tile;

/** Normalized to the same 16px square as YAMB's CardTileRenderer. */
record CompositeIcons(String key, float x, float y, float size) {
    static List<CompositeIcons> layout(Tile tile, Predicate<String> drawable) {
        if (tile.preview() == Preview.ITEM) return List.of();
        boolean stacked = tile.preview() == Preview.STACK;
        var icons = new ArrayList<CompositeIcons>(4);
        for (var need : tile.needs()) {
            if (!drawable.test(need.key())) continue;
            int i = icons.size();
            icons.add(stacked ? new CompositeIcons(need.key(), i * 2, i * 2, 12)
                    : new CompositeIcons(need.key(), (i % 2) * 6.75f, (i / 2) * 6.75f, 9));
            if (icons.size() == (stacked ? 3 : 4)) break;
        }
        if (icons.size() == 1) return List.of(new CompositeIcons(icons.getFirst().key(), 0, 0, 16));
        return List.copyOf(icons);
    }
}
