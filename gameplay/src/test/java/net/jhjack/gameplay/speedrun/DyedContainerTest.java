package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class DyedContainerTest {
    private static final List<String> COLORS = List.of("white", "orange", "magenta", "light_blue", "yellow",
            "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");
    private final Routes routes = new Routes();

    DyedContainerTest() {
        routes.add("bundle", 1, CRAFT, "", 0, one("string"), one("leather"));
        routes.add("leather", 1, CRAFT, "", 0, of("rabbit_hide", 4));
        routes.add("shulker_box", 1, CRAFT, "crafting_table", 0, of("shulker_shell", 2), one("chest"));
        routes.add("chest", 1, CRAFT, "crafting_table", 0, new Input(List.of("oak_planks", "birch_planks"), 8, false));
        routes.add("oak_planks", 4, CRAFT, "", 0, one("oak_log"));
        routes.add("red_dye", 1, CRAFT, "", 0, one("poppy"));
        routes.add("purple_dye", 2, CRAFT, "", 0, one("red_dye"), one("blue_dye"));
        for (String base : List.of("bundle", "shulker_box")) for (String color : COLORS) {
            var choices = new ArrayList<>(List.of(base));
            for (String other : COLORS) if (!color.equals(other)) choices.add(other + "_" + base);
            routes.add(color + "_" + base, 1, CRAFT, "", 0, new Input(choices, 1, false), one(color + "_dye"));
        }
    }

    private record Result(Hint hint, Map<String, Integer> needs) {}

    private Result plan(String key, int count, Map<String, Integer> bag, String drop, boolean collect, boolean full) {
        Map<String, List<Point>> points = drop.isEmpty() ? Map.of()
                : Map.of(drop, List.of(new Point(BlockPos.ZERO.east(), drop, PICK_UP, "", 1)));
        var planner = new RunPlanner(routes, new View(bag, points, Map.of(), BlockPos.ZERO), collect, full);
        if (drop.isEmpty()) planner.inventoryMode();
        var goal = new Goal(1, "", key, List.of(new Target(key, count)), 1);
        var plans = new HashMap<Integer, List<Hint>>();
        plans.put(1, planner.plan(goal).choices());
        var needs = planner.finishBoard(plans);
        var row = plans.get(1);
        return new Result(row.isEmpty() ? null : row.getFirst(), needs);
    }

    @Test void missingContainersKeepRawMaterialsAndTraceDistantIngredientsForEveryColour() {
        for (String color : COLORS) for (boolean collect : List.of(true, false)) for (boolean full : List.of(true, false)) {
            var bag = Map.of(color + "_dye", 1);
            var bundle = plan(color + "_bundle", 1, bag, "rabbit_hide", collect, full);
            assertEquals(PICK_UP, bundle.hint.action());
            assertEquals("rabbit_hide", bundle.hint.product());
            assertEquals(1, bundle.needs.get("string"));
            var box = plan(color + "_shulker_box", 1, bag, "oak_log", collect, full);
            assertEquals(PICK_UP, box.hint.action());
            assertEquals("oak_log", box.hint.product());
            assertEquals(2, box.needs.get("shulker_shell"));
            assertEquals(1, box.needs.get("chest"));
            var partial = plan(color + "_bundle", 1, Map.of("leather", 1), "", collect, full);
            assertEquals(1, partial.needs.get("leather"));
            assertEquals(1, partial.needs.get("string"));
            assertEquals(1, partial.needs.get(color.equals("red") ? "blue_bundle" : "red_bundle"));
        }
    }

    @Test void choosingTheDyeFirstDoesNotUnmarkThePlainContainerIngredients() {
        var a = plan("red_bundle", 1, Map.of("poppy", 1, "string", 1, "leather", 1), "", true, true);
        assertEquals(1, a.needs.get("poppy"));
        assertEquals(1, a.needs.get("string"));
        assertEquals(1, a.needs.get("leather"));
        var b = plan("purple_shulker_box", 2, Map.of("red_dye", 1, "blue_dye", 1, "crafting_table", 1,
                "shulker_shell", 2, "chest", 1, "white_shulker_box", 1), "", true, true);
        assertEquals(1, b.needs.get("white_shulker_box"));
        assertEquals(2, b.needs.get("shulker_shell"));
        assertEquals(1, b.needs.get("chest"));
        assertEquals(1, b.needs.get("red_dye"));
        assertEquals(1, b.needs.get("blue_dye"));
    }

    @Test void existingColoursAvoidRebuildingAndTheTargetNeverDyesItself() {
        for (String base : List.of("bundle", "shulker_box")) {
            String target = "red_" + base, other = "blue_" + base;
            var one = plan(target, 2, Map.of(target, 1, other, 1, "red_dye", 1), "", true, true);
            assertEquals(CRAFT, one.hint.action());
            assertEquals(other, one.hint.subject());
            assertEquals(target, one.hint.product());
            assertEquals(1, one.hint.count());
            assertFalse(one.needs.containsKey("string"));
            assertFalse(one.needs.containsKey("shulker_shell"));
            var pickup = plan(target, 1, Map.of("red_dye", 1), other, true, true);
            assertEquals(PICK_UP, pickup.hint.action());
            assertEquals(other, pickup.hint.product());
            assertFalse(pickup.needs.containsKey("string"));
            assertFalse(pickup.needs.containsKey("shulker_shell"));
            assertNull(plan(target, 1, Map.of(target, 1, "red_dye", 1), "", false, true).hint);
        }
    }

    @Test void allColourObjectivesCannotBlockEachOtherWhenAContainerIsReady() {
        for (String base : List.of("bundle", "shulker_box")) for (int n : List.of(8, 16)) {
            var targets = COLORS.subList(0, n).stream().map(c -> new Target(c + "_" + base, 1)).toList();
            var goal = new Goal(1, "", base, targets, n);
            for (String source : List.of(base, "black_" + base)) {
                var bag = new HashMap<String, Integer>();
                bag.put(source, 1);
                for (String color : COLORS) bag.put(color + "_dye", 1);
                var planner = new RunPlanner(routes, new View(bag, Map.of(), Map.of(), BlockPos.ZERO));
                var rows = new HashMap<Integer, List<Hint>>();
                rows.put(1, planner.plan(goal).choices());
                var marked = planner.finishBoard(rows);
                assertFalse(rows.get(1).isEmpty(), rows::toString);
                var step = rows.get(1).getFirst();
                assertEquals(CRAFT, step.action());
                assertEquals(source, step.subject());
                assertNotEquals(source, step.product());
                assertEquals(1, marked.get(source), marked::toString);
            }
        }
    }
}
