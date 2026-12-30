package net.jhjack.gameplay.speedrun.client;

import com.google.gson.Gson;
import java.util.List;
import net.jhjack.gameplay.speedrun.SpeedWire.Need;
import net.jhjack.gameplay.speedrun.SpeedWire.Preview;
import net.jhjack.gameplay.speedrun.SpeedWire.Tile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CompositeIconsTest {
    private static final List<Need> NEEDS = List.of("oak_log", "stick", "glass", "book", "bread")
            .stream().map(key -> new Need(key, 1, 0)).toList();

    private static Tile tile(Preview preview, List<Need> needs) {
        var gson = new Gson();
        return gson.fromJson(gson.toJson(new Tile(8, "物资", "chest", 1, List.of(), needs, preview)), Tile.class);
    }

    @Test void oneOfStacksFirstThreeInBingoOrder() {
        assertEquals(List.of(new CompositeIcons("oak_log", 0, 0, 12),
                new CompositeIcons("stick", 2, 2, 12), new CompositeIcons("glass", 4, 4, 12)),
                CompositeIcons.layout(tile(Preview.STACK, NEEDS), k -> true));
    }

    @Test void someOfWithOneRemainingStillDrawsFourCorners() {
        assertEquals(List.of(new CompositeIcons("oak_log", 0, 0, 9),
                new CompositeIcons("stick", 6.75f, 0, 9), new CompositeIcons("glass", 0, 6.75f, 9),
                new CompositeIcons("book", 6.75f, 6.75f, 9)),
                CompositeIcons.layout(tile(Preview.GRID, NEEDS), k -> true));
    }

    @Test void oneRemainingChildReplacesPlaceholderButRealChestIsUnchanged() {
        assertEquals(List.of(new CompositeIcons("bread", 0, 0, 16)),
                CompositeIcons.layout(tile(Preview.GRID, List.of(NEEDS.getLast())), k -> true));
        var chest = tile(Preview.ITEM, List.of(new Need("chest", 1, 0)));
        assertTrue(CompositeIcons.layout(chest, k -> true).isEmpty());
    }

    @Test void skipsMissingIconsAndSupportsLegacySnapshots() {
        assertEquals(List.of("stick", "glass", "book", "bread"),
                CompositeIcons.layout(tile(Preview.GRID, NEEDS), k -> !k.equals("oak_log"))
                        .stream().map(CompositeIcons::key).toList());
        assertTrue(CompositeIcons.layout(tile(Preview.STACK, NEEDS), k -> false).isEmpty());
        var legacy = new Gson().fromJson("""
                {"slot":1,"icon":"chest","remaining":1,"steps":[],"needs":[{"key":"book"},{"key":"bread"}]}
                """, Tile.class);
        assertEquals(Preview.STACK, legacy.preview());
    }
}
