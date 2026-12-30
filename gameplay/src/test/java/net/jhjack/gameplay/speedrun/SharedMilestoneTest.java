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

class SharedMilestoneTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> nearby = new HashMap<>();
    private final Target chest = new Target("chest", 1), oak = new Target("oak_planks", 8);
    private Map<String, Integer> needs;

    SharedMilestoneTest() {
        for (String wood : List.of("oak", "spruce")) {
            routes.add(wood + "_planks", 4, CRAFT, "", 0,
                    new Input(List.of(wood + "_log", wood + "_wood", "stripped_" + wood + "_log"), 1, false));
            routes.add(wood + "_wood", 3, CRAFT, "crafting_table", 0, of(wood + "_log", 4));
        }
        routes.add("chest", 1, CRAFT, "crafting_table", 0,
                new Input(List.of("oak_planks", "spruce_planks"), 8, false));
    }

    private List<Hint> plan(boolean combined, Target... targets) {
        var view = new View(bag, nearby, Map.of("crafting_table", BlockPos.ZERO), BlockPos.ZERO);
        var planner = new RunPlanner(routes, view);
        var rows = new LinkedHashMap<Integer, List<Hint>>();
        if (combined) {
            rows.put(1, planner.plan(new Goal(1, "", "", List.of(targets), targets.length)).choices());
        } else {
            int slot = 0;
            for (var target : targets)
                rows.put(++slot, planner.plan(new Goal(slot, "", "", List.of(target), 1)).choices());
        }
        needs = planner.finishBoard(rows);
        return rows.values().stream().flatMap(List::stream).sorted(planner.order()).toList();
    }

    @Test void missingOakDoesNotHideSpruceAcrossPickupDropAndConversion() {
        for (boolean combined : List.of(false, true)) {
            bag.clear();
            for (Action action : List.of(COLLECT, PICK_UP)) {
                nearby.put("spruce_log", List.of(new Point(BlockPos.ZERO.east(), "spruce_log", action, "", 1)));
                assertEquals(action, plan(combined, chest, oak).getFirst().action());
            }
            nearby.clear();
            bag.put("spruce_log", 2);
            var step = plan(combined, chest, oak).getFirst();
            assertEquals("spruce_log", step.subject());
            assertEquals(8, step.count());
            assertEquals(2, needs.get("spruce_log"), needs::toString);
            bag.remove("spruce_log");
            bag.put("spruce_planks", 8);
            assertEquals("chest", plan(combined, oak, chest).getFirst().product());
            assertEquals(8, needs.get("spruce_planks"));
            assertEquals(8, needs.get("oak_planks"));
            bag.put("spruce_planks", 7);
            nearby.put("spruce_planks", List.of(new Point(BlockPos.ZERO.east(), "spruce_planks", PICK_UP, "", 1)));
            assertEquals(PICK_UP, plan(combined, chest, oak).getFirst().action());
            assertEquals(8, needs.get("spruce_planks"));
            nearby.clear();
        }
    }

    @Test void missingRawMilestoneCannotDisplaceAnAvailableAlternative() {
        routes.add("torch", 4, CRAFT, "", 0, new Input(List.of("coal", "charcoal"), 1, false), one("stick"));
        bag.putAll(Map.of("charcoal", 1, "stick", 1));
        var steps = plan(false, new Target("torch", 1), new Target("coal", 1));
        assertEquals("charcoal", steps.getFirst().subject());
        assertEquals(1, needs.get("charcoal"));
        assertEquals(1, needs.get("coal"));
    }

    @Test void halfTheRequiredOakDoesNotCountAsAFinishedBatch() {
        bag.putAll(Map.of("oak_log", 1, "spruce_planks", 8));
        assertEquals("chest", plan(false, chest, oak).getFirst().product());
        assertEquals(8, needs.get("spruce_planks"));
        assertEquals(2, needs.get("oak_log"));
    }

    @Test void onlyTheActualInputOfTheWoodRecipeIsReserved() {
        var plank = new Target("oak_planks", 1);
        var wood = new Target("oak_wood", 1);
        bag.put("oak_log", 1);
        assertFalse(plan(false, plank, wood).stream().anyMatch(h -> h.action() == CRAFT));
        assertEquals(4, needs.get("oak_log"));
        bag.clear();
        bag.put("stripped_oak_log", 1);
        var next = plan(false, plank, wood).getFirst();
        assertEquals("oak_planks", next.product());
        assertEquals("stripped_oak_log", next.subject());
        assertEquals(1, needs.get("stripped_oak_log"));
    }

    @Test void availableMilestoneStillGoesFirstAndCanBeReused() {
        bag.putAll(Map.of("oak_log", 2, "spruce_planks", 8));
        var steps = plan(false, chest, oak);
        assertEquals("oak_planks", steps.getFirst().product());
        assertFalse(steps.stream().anyMatch(h -> h.product().equals("chest")));
        assertFalse(needs.containsKey("spruce_planks"));
        assertEquals(2, needs.get("oak_log"));
        bag.remove("oak_log");
        nearby.put("oak_planks", List.of(new Point(BlockPos.ZERO.east(), "oak_planks", PICK_UP, "", 8)));
        assertEquals(PICK_UP, plan(false, oak, chest).getFirst().action());
        assertFalse(needs.containsKey("spruce_planks"));
    }
}
