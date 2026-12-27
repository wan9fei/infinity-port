package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CollectionHighlightTest {
    @Test void onlyLocatedBlockCollectionCounts() {
        assertFalse(CollectionHighlight.isCollection(null));
        for (var action : Action.values()) {
            var step = new Step(9, "ancient_debris", action, "diamond_ore", "diamond", 3, "$pick2", true, -7, 14, 18);
            assertEquals(action == Action.MINE || action == Action.COLLECT, CollectionHighlight.isCollection(step), action.name());
            assertFalse(CollectionHighlight.isCollection(
                    new Step(9, "oak_log", action, "oak_log", "oak_log", 1, "", false, 0, 0, 0)));
        }
    }

    @Test void starterAndOriginAreValid() {
        assertTrue(CollectionHighlight.isCollection(
                new Step(0, "wooden_pickaxe", Action.COLLECT, "oak_log", "oak_log", 1, "", true, 0, 0, 0)));
    }

    @Test void locatePlacedShulkersWithoutConfusingCarriedBoxesOrFurnaces() {
        for (String id : java.util.List.of("shulker_box", "cyan_shulker_box")) {
            var placed = new Step(1, "diamond", Action.TAKE, id, "diamond_pickaxe", 1, "$plain2", true, -7, 66, 5);
            assertTrue(CollectionHighlight.isBlock(placed));
            assertFalse(CollectionHighlight.isEntity(placed));
            assertFalse(CollectionHighlight.isCollection(placed));
            assertEquals("-7  66  5 · 打开附近潜影盒", SpeedText.detail(placed));
            assertEquals("diamond_pickaxe", SpeedText.icon(placed));
            var carried = new Step(1, "diamond", Action.TAKE, id, "diamond", 1, "", false, 0, 0, 0);
            assertFalse(CollectionHighlight.isBlock(carried));
            assertEquals("放置潜影盒并取出材料", SpeedText.detail(carried));
        }
        var furnace = new Step(1, "glass", Action.TAKE, "furnace", "glass", 3, "", true, 1, 2, 3);
        assertFalse(CollectionHighlight.isBlock(furnace));
        assertEquals("1  2  3", SpeedText.detail(furnace));
    }
}
