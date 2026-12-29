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

class SharedWoodTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> nearby = new HashMap<>();
    private final Map<Integer, List<Hint>> rows = new LinkedHashMap<>();
    private Map<String, Integer> needs;
    private boolean collect = true, full = true;
    private Map<String, BlockPos> stations = Map.of("crafting_table", BlockPos.ZERO);

    SharedWoodTest() {
        for (String wood : List.of("oak", "spruce")) {
            routes.add(wood + "_planks", 4, CRAFT, "", 0, new Input(List.of(wood + "_log",
                    wood + "_wood", "stripped_" + wood + "_log", "stripped_" + wood + "_wood"), 1, false));
            routes.add(wood + "_wood", 3, CRAFT, "", 0, of(wood + "_log", 4));
        }
        var planks = new Input(List.of("oak_planks", "spruce_planks"), 4, false);
        routes.add("fletching_table", 1, CRAFT, "crafting_table", 0, of("flint", 2), planks);
        routes.add("smithing_table", 1, CRAFT, "crafting_table", 0, of("iron_ingot", 2), planks);
        routes.add("crafting_table", 1, CRAFT, "", 0, planks);
        nearby.put("oak_log", List.of(new Point(BlockPos.ZERO.east(), "oak_log", COLLECT, "", 1)));
    }

    private List<Hint> run(Target... targets) {
        rows.clear();
        var planner = new RunPlanner(routes, new View(bag, nearby, stations,
                BlockPos.ZERO), collect, full);
        int slot = 0;
        for (Target t : targets) {
            var goal = new Goal(++slot, "", "", List.of(t), 1);
            rows.put(slot, planner.plan(goal).choices());
        }
        needs = planner.finishBoard(rows);
        return rows.values().stream().flatMap(List::stream).sorted(planner.order()).toList();
    }

    private final Target planks = new Target("oak_planks", 52), wood = new Target("oak_wood", 6);
    private final Target fletching = new Target("fletching_table", 1), smithing = new Target("smithing_table", 1);

    @Test void woodFirstInEitherSlotAndAllPreferenceCombinations() {
        for (boolean first : List.of(true, false)) for (boolean wait : List.of(true, false))
            for (boolean reverse : List.of(true, false)) for (int held = 0; held <= 21; held++) {
                collect = first;
                full = wait;
                bag.put("oak_log", held);
                var hints = reverse ? run(wood, planks) : run(planks, wood);
                assertEquals(15, needs.get("oak_log"), () -> bag + " " + needs);
                assertEquals(6, needs.get("oak_wood"));
                assertFalse(hints.stream().anyMatch(h -> h.action() == CRAFT && h.product().equals("oak_planks")));
                if (held < 8) {
                    assertEquals(COLLECT, hints.getFirst().action());
                    assertEquals(15 - held, hints.getFirst().count());
                } else {
                    assertEquals(CRAFT, hints.getFirst().action(), () -> bag + " " + hints);
                    assertEquals("oak_wood", hints.getFirst().product());
                    assertEquals(6, hints.getFirst().count());
                }
            }
    }

    @Test void countSurplusBoardsAndAlreadyCollectedWood() {
        bag.put("oak_wood", 3);
        bag.put("oak_planks", 4);
        assertEquals(10, run(planks, wood).getFirst().count());
        bag.clear();
        assertEquals(15, run(planks, new Target("oak_wood", 4)).getFirst().count());
        assertEquals(13, run(planks, new Target("oak_log", 6)).getFirst().count());
        bag.put("oak_planks", 28);
        bag.put("oak_log", 7);
        assertEquals(1, run(planks, wood).getFirst().count());
        bag.clear();
        bag.put("oak_wood", 6);
        assertEquals(7, run(planks).getFirst().count());
        bag.put("oak_log", 7);
        var ready = run(planks).getFirst();
        assertEquals(CRAFT, ready.action());
        assertEquals(52, ready.count());
    }

    @Test void twoTablesShareLogsAndExistingMixedPlanks() {
        for (boolean first : List.of(true, false)) for (boolean wait : List.of(true, false)) {
            collect = first;
            full = wait;
            bag.clear();
            bag.putAll(Map.of("flint", 2, "iron_ingot", 2));
            var hints = run(fletching, smithing);
            assertEquals(2, hints.getFirst().count());
            assertEquals(2, needs.get("oak_log"));
            bag.put("oak_log", 1);
            assertTrue(run(smithing, fletching).stream().anyMatch(h -> h.action() == COLLECT && h.count() == 1));
            bag.put("spruce_planks", 3);
            assertTrue(run(fletching, smithing).stream().anyMatch(h -> h.action() == COLLECT && h.count() == 1));
            bag.put("oak_planks", 1);
            assertTrue(run(fletching, smithing).stream().noneMatch(h -> h.action() == COLLECT));
            bag.remove("oak_log");
            assertTrue(run(fletching, smithing).stream().anyMatch(h -> h.action() == COLLECT && h.count() == 1));
            assertTrue(run(smithing).stream().noneMatch(h -> h.action() == COLLECT));
        }
    }

    @Test void optionalStrippedWoodIsMarkedOnlyIfActuallyUsed() {
        bag.putAll(Map.of("oak_log", 15, "stripped_oak_log", 4));
        run(planks, wood);
        assertFalse(needs.containsKey("stripped_oak_log"));
        assertFalse(needs.containsKey("stripped_oak_wood"));
        bag.put("stripped_oak_log", 32);
        run(wood, planks);
        assertFalse(needs.containsKey("stripped_oak_log"));
        bag.putAll(Map.of("oak_log", 10, "stripped_oak_log", 5));
        run(planks, wood);
        assertEquals(10, needs.get("oak_log"));
        assertEquals(5, needs.get("stripped_oak_log"));
    }

    @Test void collectingFirstOnlyChangesTheOrderOfFeasibleMoves() {
        bag.putAll(Map.of("flint", 2, "iron_ingot", 2, "oak_planks", 4));
        for (boolean first : List.of(true, false)) {
            collect = first;
            var steps = run(fletching, smithing);
            assertEquals(first ? COLLECT : CRAFT, steps.getFirst().action());
            assertTrue(steps.stream().anyMatch(h -> h.action() == COLLECT && h.count() == 1));
        }
    }

    @Test void missingWorkbenchIsPaidForOnce() {
        bag.putAll(Map.of("flint", 2, "iron_ingot", 2));
        stations = Map.of();
        assertEquals(3, run(fletching, smithing).getFirst().count());
        assertEquals(3, needs.get("oak_log"));
        assertEquals(2, run(smithing).getFirst().count());
        bag.put("crafting_table", 1);
        assertEquals(2, run(fletching, smithing).getFirst().count());
        assertEquals(1, run(smithing).getFirst().count());
    }

    @Test void fittedToOnePointAndToOneEnabledGoal() {
        nearby.put("oak_log", List.of(new Point(BlockPos.ZERO, "red_shulker_box", TAKE, "", 10)));
        assertEquals(10, run(wood, planks).getFirst().count());
        assertEquals(15, needs.get("oak_log"));
        assertEquals(8, run(wood).getFirst().count());
        nearby.put("oak_log", List.of(new Point(BlockPos.ZERO, "oak_log", PICK_UP, "", 64)));
        assertEquals(15, run(wood, planks).getFirst().count());
        nearby.clear();
        var find = run(wood, planks).getFirst();
        assertEquals(FIND, find.action());
        assertEquals("oak_log", find.product());
        assertEquals(15, find.count());
    }
}
