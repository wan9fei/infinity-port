package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class SharedRecipeTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>(Map.of("crafting_table", 1));

    private static Goal goal(int slot, String key, int count) {
        return new Goal(slot, "", key, List.of(new Target(key, count)), 1);
    }

    // Only one local source. A row with the old, smaller quantity must not
    // survive beside the corrected action and win a tie on the HUD.
    private Map<String, Integer> checkPickup(String item, int expected, Goal... goals) {
        var pile = new Point(BlockPos.ZERO.east(), item, PICK_UP, "", 64);
        var view = new View(bag, Map.of(item, List.of(pile)), Map.of(), BlockPos.ZERO);
        var planner = new RunPlanner(routes, view);
        var rows = new LinkedHashMap<Integer, List<Hint>>();
        for (Goal goal : goals) rows.put(goal.slot(), planner.plan(goal).choices());
        var needs = planner.finishBoard(rows);
        var counts = rows.values().stream().flatMap(List::stream)
                .filter(h -> h.action() == PICK_UP && h.product().equals(item))
                .map(Hint::count).distinct().toList();
        assertEquals(expected == 0 ? List.of() : List.of(expected), counts, () -> bag + " " + rows);
        return needs;
    }

    @Test void twoArmorPiecesCannotSpendTheSameLeather() {
        routes.add("leather_helmet", 1, CRAFT, "crafting_table", 0, of("leather", 5));
        routes.add("leather_boots", 1, CRAFT, "crafting_table", 0, of("leather", 4));
        var helmet = goal(1, "leather_helmet", 1);
        var boots = goal(2, "leather_boots", 1);
        for (int held : List.of(0, 4, 5, 8, 9)) {
            bag.put("leather", held);
            var needs = checkPickup("leather", 9 - held, helmet, boots);
            assertEquals(9, needs.get("leather"));
            assertEquals(1, needs.get("crafting_table"));
            checkPickup("leather", 9 - held, boots, helmet);
        }
        bag.put("leather", 5);
        checkPickup("leather", 0, helmet);
        bag.put("leather_boots", 1);
        checkPickup("leather", 0, helmet, boots);
    }

    @Test void combinePaperBeforeRoundingToBatchesAndDebitBothKindsOfStockOnce() {
        routes.add("map", 1, CRAFT, "crafting_table", 0, of("paper", 8), one("compass"));
        routes.add("flower_banner_pattern", 1, CRAFT, "", 0, one("paper"), one("oxeye_daisy"));
        routes.add("paper", 3, CRAFT, "crafting_table", 0, of("sugar_cane", 3));
        bag.putAll(Map.of("compass", 1, "oxeye_daisy", 1));
        var map = goal(1, "map", 1);
        var pattern = goal(2, "flower_banner_pattern", 1);
        for (int paper : List.of(0, 1, 2, 3, 7, 8, 9)) {
            bag.put("paper", paper);
            int cane = 3 * Math.ceilDiv(9 - paper, 3);
            for (int held : List.of(0, 2, 3, 6, 9)) {
                bag.put("sugar_cane", held);
                checkPickup("sugar_cane", Math.max(0, cane - held), map, pattern);
            }
        }
    }

    @Test void collectedBooksCanThenGoIntoEnchantingTables() {
        routes.add("book", 1, CRAFT, "", 0, of("paper", 3), one("leather"));
        routes.add("enchanting_table", 1, CRAFT, "crafting_table", 0,
                one("book"), of("diamond", 2), of("obsidian", 4));
        bag.putAll(Map.of("diamond", 4, "obsidian", 8, "paper", 9));
        var tables = goal(2, "enchanting_table", 2);
        for (int count : List.of(1, 3)) {
            var books = goal(1, "book", count);
            for (int held : List.of(0, 1)) {
                bag.put("book", held);
                int missing = Math.max(count, 2) - held;
                checkPickup("leather", missing, books, tables);
                checkPickup("leather", missing, tables, books);
            }
        }
    }

    @Test void reserveNamedStoneBeforeSpendingMixedStoneOnTheFurnace() {
        var stone = List.of("cobblestone", "blackstone", "cobbled_deepslate");
        routes.add("furnace", 1, CRAFT, "crafting_table", 0, new Input(stone, 8, false));
        routes.add("dropper", 1, CRAFT, "crafting_table", 0, of("cobblestone", 7), one("redstone"));
        bag.putAll(Map.of("redstone", 1, "cobblestone", 7, "blackstone", 4, "cobbled_deepslate", 2));
        var furnace = goal(1, "furnace", 1);
        var dropper = goal(2, "dropper", 1);
        checkPickup("blackstone", 2, furnace, dropper);
        checkPickup("blackstone", 2, dropper, furnace);
        bag.put("blackstone", 6);
        checkPickup("blackstone", 0, furnace, dropper);
    }
}
