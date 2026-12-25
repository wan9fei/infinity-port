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
}
