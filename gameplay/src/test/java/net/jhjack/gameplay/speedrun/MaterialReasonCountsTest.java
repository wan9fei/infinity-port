package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.SpeedWire.Reason;
import org.junit.jupiter.api.Test;

class MaterialReasonCountsTest {
    private final Routes book = new Routes();
    private final Map<String, Integer> bag = new HashMap<>(Map.of("$pick0", 1, "crafting_table", 1));

    private static Goal goal(int slot, String item, int count) {
        return new Goal(slot, "", item, List.of(new Target(item, count)), 1);
    }

    private Map<String, List<Reason>> explain(Goal... goals) {
        var key = new InventoryGuide.Key(List.of(goals), bag, Map.of(), 0, Speedrun.Focus.AUTO, false, true, false);
        var guide = new InventoryGuide(book, key);
        assertTrue(guide.work(Long.MAX_VALUE));
        var details = guide.details();
        for (var rows : details.values()) for (var r : rows) {
            assertEquals(r.path().size(), r.counts().size());
            assertEquals(r.count(), r.counts().getFirst());
        }
        return details;
    }

    @Test void splitWoodTagShowsOnlyTheBoardsEachSpeciesSupplies() {
        book.add("oak_planks", 4, CRAFT, "", 0, one("oak_log"));
        book.add("spruce_planks", 4, CRAFT, "", 0, one("spruce_log"));
        book.add("stick", 4, CRAFT, "", 0, new Input(List.of("oak_planks", "spruce_planks"), 2, false));
        bag.putAll(Map.of("spruce_log", 5, "oak_log", 3));
        var details = explain(goal(13, "stick", 64));
        assertEquals(List.of(5, 20, 64), details.get("spruce_log").getFirst().counts());
        assertEquals(List.of(3, 12, 64), details.get("oak_log").getFirst().counts());
    }

    @Test void sharedWoolIsCreditedOnceAndSlabBatchesRoundUp() {
        book.add("white_wool", 1, CRAFT, "", 0, of("string", 4));
        book.add("white_wool_slab", 6, CRAFT, "crafting_table", 0, of("white_wool", 3));
        book.add("white_bed", 1, CRAFT, "crafting_table", 0, of("white_wool", 3), of("oak_planks", 3));
        bag.putAll(Map.of("white_wool", 3, "string", 3, "oak_planks", 3));
        var details = explain(goal(12, "white_wool_slab", 62), goal(20, "white_bed", 1));
        assertEquals(List.of(120, 33, 62), details.get("string").getFirst().counts());
        assertEquals(List.of(12, 3, 1), details.get("string").getLast().counts());
    }

    @Test void heldOutputsReduceInputsButTheGoalStillShowsItsFullCount() {
        book.add("red_stained_glass", 8, CRAFT, "crafting_table", 0, of("glass", 8), one("red_dye"));
        book.add("red_dye", 1, CRAFT, "", 0, one("poppy"));
        bag.putAll(Map.of("red_stained_glass", 8, "glass", 16, "poppy", 2));
        var details = explain(goal(17, "red_stained_glass", 23));
        assertEquals(List.of(23), details.get("red_stained_glass").getFirst().counts());
        assertEquals(List.of(2, 2, 23), details.get("poppy").getFirst().counts());
        assertEquals(List.of(16, 23), details.get("glass").getFirst().counts());
        assertEquals(List.of(1, 23), details.get("crafting_table").getFirst().counts());
    }

    @Test void fishingRodAdvancementHasOneRodAndOneEvent() {
        book.activity("minecraft:fishing", new Activity(List.of(), List.of(tool("fishing_rod")), ""));
        book.add("fishing_rod", 1, CRAFT, "crafting_table", 0, of("stick", 3), of("string", 2));
        bag.putAll(Map.of("stick", 3, "string", 2));
        var details = explain(goal(4, "^minecraft:fishing", 1));
        assertEquals(List.of(2, 1, 1), details.get("string").getFirst().counts());
        assertEquals(List.of(3, 1, 1), details.get("stick").getFirst().counts());
    }

    @Test void auxiliaryPathsDistinguishOutputCountsFromXpCosts() {
        var view = new View(Map.of("oak_planks", 8, SILK_BOOK, 1), Map.of(), Map.of(), net.minecraft.core.BlockPos.ZERO);
        var guide = new RunPlanner(book, view).explanations();
        var wood = new Hint(0, "wooden_pickaxe", CRAFT, "oak_planks", "stick", 4, "", null, 0, 0);
        guide.auxiliary("开局工具", wood, Map.of("oak_planks", 2));
        var silk = new Hint(0, "diamond_pickaxe", ENCHANT, SILK_BOOK, SILK, 7, "anvil", null, 0, 0);
        guide.auxiliary("装备升级", silk, Map.of(SILK_BOOK, 1));
        assertTrue(guide.work(Map.of("oak_planks", 2, SILK_BOOK, 1), Long.MAX_VALUE));
        var details = guide.result();
        assertEquals(List.of(2, 4, 1), details.get("oak_planks").getFirst().counts());
        assertEquals(List.of(1, 0, 1), details.get(SILK_BOOK).getFirst().counts());
    }
}
