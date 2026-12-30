package net.jhjack.gameplay.speedrun.client;

import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CollectionHighlightTest {
    private static Frame frame(Step current, boolean restricted, boolean watching, Step... nearby) {
        return new Frame(1, 0, current, "", List.of(), Map.of(), 0, restricted, 0,
                false, 2, 0, "", Map.of(), List.of(nearby), watching);
    }

    @Test void aBreedingPairSharingOneBlockStillHasTwoDistinctOutlines() {
        var first = new Step(2, "breed", Action.PROGRESS, "$pair_cow", "", 1, "", true, 3, 66, 7, 51);
        var second = new Step(2, "breed", Action.PROGRESS, "!cow", "", 1, "", true, 3, 66, 7, 52);
        var pair = frame(first, false, false, second);
        assertSame(first, CollectionHighlight.entityStep(pair, 51, 0));
        assertSame(second, CollectionHighlight.entityStep(pair, 52, 0));
        assertSame(first, CollectionHighlight.entityStep(pair, 51));
        assertSame(second, CollectionHighlight.entityStep(pair, 52));
        assertNull(CollectionHighlight.entityStep(pair, 53));
        assertFalse(CollectionHighlight.isBlock(first));
        assertFalse(CollectionHighlight.isEntity(
                new Step(2, "breed", Action.PROGRESS, "$pair_cow", "", 1, "", false, 0, 0, 0)));
    }

    @Test void relayWatchersSeeNearbyDropsAndBlocksOnlyWhenUnrestricted() {
        var craft = new Step(3, "bread", Action.CRAFT, "crafting_table", "bread", 1, "", false, 0, 0, 0);
        var drop = new Step(5, "glass", Action.PICK_UP, "sand", "sand", 4, "", true, 2, 64, 3, 17);
        var block = new Step(6, "stick", Action.COLLECT, "oak_log", "oak_log", 1, "", true, 0, 65, 5);
        var watching = frame(craft, false, true, block, drop);
        assertTrue(CollectionHighlight.visible(watching, true));
        assertTrue(CollectionHighlight.isBlock(block));
        assertSame(drop, CollectionHighlight.entityStep(watching, 17));
        assertNull(CollectionHighlight.entityStep(watching, 0));
        assertFalse(CollectionHighlight.visible(frame(craft, false, false, drop), true));
        assertFalse(CollectionHighlight.visible(frame(craft, true, true, drop), true));
        assertFalse(CollectionHighlight.visible(Frame.EMPTY, false));
    }

    @Test void nearbyLimitIsSharedAcrossBlocksAndEntitiesAndExcludesTheBreedingPartner() {
        var cow = new Step(2, "breed", Action.PROGRESS, "$pair_cow", "", 1, "", true, 3, 66, 7, 51);
        var partner = new Step(2, "breed", Action.PROGRESS, "!cow", "", 1, "", true, 3, 66, 7, 52);
        var block = new Step(6, "stick", Action.COLLECT, "oak_log", "oak_log", 1, "", true, 0, 65, 5);
        var drop = new Step(5, "glass", Action.PICK_UP, "sand", "sand", 4, "", true, 2, 64, 3, 17);
        var frame = frame(cow, false, true, partner, block, drop);
        assertSame(partner, CollectionHighlight.entityStep(frame, 52, 0));
        assertNull(CollectionHighlight.entityStep(frame, 17, 0));
        assertNull(CollectionHighlight.entityStep(frame, 17, 1));
        assertSame(drop, CollectionHighlight.entityStep(frame, 17, 2));
    }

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
