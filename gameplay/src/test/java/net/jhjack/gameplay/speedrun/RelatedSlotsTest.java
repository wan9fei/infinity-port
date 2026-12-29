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

class RelatedSlotsTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> nearby = new HashMap<>();
    private final Map<Integer, List<Hint>> rows = new LinkedHashMap<>();
    private final RunPlanner planner = new RunPlanner(routes, new View(bag, nearby,
            Map.of("crafting_table", BlockPos.ZERO), BlockPos.ZERO));

    private void goal(int slot, String key, int count) {
        var goal = new Goal(slot, "", "", List.of(new Target(key, count)), 1);
        rows.put(slot, planner.plan(goal).choices());
    }

    private Hint move(int slot, Action action, String subject, String product) {
        return new Hint(slot, "card" + slot, action, subject, product, 1, "", null, 0, 0);
    }

    private void wood() {
        routes.add("oak_planks", 4, CRAFT, "", 0, new Input(List.of("oak_log", "oak_wood"), 1, false));
        routes.add("oak_wood", 3, CRAFT, "", 0, of("oak_log", 4));
        nearby.put("oak_log", List.of(new Point(BlockPos.ZERO.east(), "oak_log", COLLECT, "", 1)));
    }

    @Test void oneSharedLogMoveLinksBothTablesButNotUnrelatedWorkbenchRecipes() {
        wood();
        var boards = new Input(List.of("oak_planks", "spruce_planks"), 4, false);
        routes.add("fletching_table", 1, CRAFT, "crafting_table", 0, of("flint", 2), boards);
        routes.add("smithing_table", 1, CRAFT, "crafting_table", 0, of("iron_ingot", 2), boards);
        routes.add("furnace", 1, CRAFT, "crafting_table", 0, of("cobblestone", 8));
        bag.putAll(Map.of("oak_log", 1, "flint", 2, "iron_ingot", 2, "cobblestone", 8));
        goal(1, "fletching_table", 1);
        goal(13, "furnace", 1);
        goal(25, "smithing_table", 1);
        planner.finishBoard(rows);
        var moves = rows.values().stream().flatMap(List::stream).filter(h -> h.action() == COLLECT).toList();
        assertEquals(1, moves.size());
        assertEquals(1 | 1 << 24, planner.relatedSlots(moves.getFirst(), rows));
        assertEquals(1 << 12, planner.relatedSlots(rows.get(13).getFirst(), rows));
        rows.remove(1);
        assertEquals(1 << 24, planner.relatedSlots(moves.getFirst(), rows));
    }

    @Test void manualFocusKeepsItsQuantityButShowsWhoCanUseTheWoodLater() {
        wood();
        bag.put("oak_log", 15);
        goal(4, "oak_planks", 52);
        goal(11, "oak_wood", 6);
        planner.useful();
        var craft = rows.get(11).getFirst();
        assertEquals("oak_wood", craft.product());
        assertEquals(6, craft.count());
        for (int pass = 0; pass < 2; pass++)
            assertEquals(1 << 3 | 1 << 10, planner.relatedSlots(craft, rows));
        assertEquals(52, rows.get(4).getFirst().count());
    }

    @Test void flowerOnlyAppearsOnOneRowButBothTilesNeedTheDye() {
        routes.add("red_dye", 1, CRAFT, "", 0, one("poppy"));
        routes.add("red_candle", 1, CRAFT, "", 0, one("candle"), one("red_dye"));
        routes.add("red_stained_glass_pane", 8, CRAFT, "crafting_table", 0, of("glass_pane", 8), one("red_dye"));
        bag.put("poppy", 1);
        nearby.put("poppy", List.of(new Point(BlockPos.ZERO.east(), "poppy", COLLECT, "", 1)));
        goal(1, "red_candle", 1);
        goal(7, "red_stained_glass_pane", 1);
        goal(8, "blue_banner", 1);
        planner.finishBoard(rows);
        var hint = rows.get(7).getFirst();
        assertEquals("poppy", hint.product());
        assertEquals(COLLECT, hint.action());
        assertEquals(1 | 1 << 6, planner.relatedSlots(hint, rows));
    }

    @Test void twoShootingActivitiesSharePackedArrowsButNotTheEncounter() {
        ProgressRoutes.shooting(routes);
        bag.putAll(Map.of("arrow", 1, "bow", 1, "$piercing", 1));
        String aim = "^minecraft:adventure/shoot_arrow";
        goal(2, aim, 1);
        goal(7, ProgressRoutes.TWO_BIRDS, 1);
        planner.finishBoard(rows);
        assertEquals(1 << 1 | 1 << 6, planner.relatedSlots(move(2, TAKE, "bundle", "arrow"), rows));
        assertEquals(1 << 1, planner.relatedSlots(rows.get(2).getFirst(), rows));
    }

    @Test void matchTheItemNotItsContainerOreOrStation() {
        rows.put(1, List.of(move(1, TAKE, "shulker_box", "diamond")));
        rows.put(2, List.of(move(2, TAKE, "shulker_box", "torch")));
        rows.put(3, List.of(move(3, PICK_UP, "diamond", "diamond")));
        rows.put(4, List.of(move(4, MINE, "diamond_ore", "diamond")));
        rows.put(5, List.of(move(5, MINE, "diamond_ore", "diamond_ore")));
        rows.put(6, List.of(move(6, CRAFT, "oak_planks", "chest")));
        rows.put(7, List.of(move(7, CRAFT, "oak_planks", "oak_door")));
        for (int slot : List.of(1, 3, 4))
            assertEquals(13, planner.relatedSlots(rows.get(slot).getFirst(), rows));
        for (int slot : List.of(2, 5, 6, 7))
            assertEquals(1 << (slot - 1), planner.relatedSlots(rows.get(slot).getFirst(), rows));
        assertEquals(0, planner.relatedSlots(null, rows));
        for (int slot : List.of(-1, 0, 26, 33))
            assertEquals(0, planner.relatedSlots(move(slot, PICK_UP, "diamond", "diamond"), rows));
    }
}
