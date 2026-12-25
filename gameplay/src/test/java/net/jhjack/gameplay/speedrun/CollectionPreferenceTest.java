package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

final class CollectionPreferenceTest {
    private final Routes book = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Map<String, BlockPos> stations = new HashMap<>();

    private View view() { return new View(bag, points, stations, BlockPos.ZERO); }
    private Goal goal(String key, int count) {
        return new Goal(2, "", key, List.of(new Target(key, count)), 1);
    }
    private void drop(String key) {
        points.put(key, List.of(new Point(BlockPos.ZERO, key, PICK_UP, "", 1)));
    }
    private Action first(RunPlanner planner, Goal target) {
        drop("apple");
        Hint gather = planner.plan(goal("apple", 1)).best();
        Hint craft = planner.plan(target).best();
        return craft != null && planner.order().compare(craft, gather) < 0 ? craft.action() : gather.action();
    }

    @Test void onlyPromoteWhenAllRemainingBatchesCanBeMade() {
        book.add("stairs", 4, CRAFT, "crafting_table", 0, of("stone", 6));
        Goal target = goal("stairs", 62);
        bag.put("stairs", 2);
        bag.put("stone", 90);
        assertEquals(PICK_UP, first(new RunPlanner(book, view(), false), target));
        stations.put("crafting_table", BlockPos.ZERO);
        assertEquals(PICK_UP, first(new RunPlanner(book, view()), target));
        assertEquals(CRAFT, first(new RunPlanner(book, view(), false), target));
        bag.put("stone", 89);
        assertEquals(PICK_UP, first(new RunPlanner(book, view(), false), target));
        bag.put("stone", 90);
        drop("stairs");
        assertEquals(CRAFT, new RunPlanner(book, view(), false).plan(target).best().action());
    }

    @Test void noPriorityForWorkInProgressOrIntermediateProducts() {
        book.add("planks", 4, CRAFT, "", 0, one("log"));
        book.add("crafting_table", 1, CRAFT, "", 0, of("planks", 4));
        bag.put("log", 1);
        var planner = new RunPlanner(book, view(), false);
        assertEquals(PICK_UP, first(planner, goal("crafting_table", 1)));
        var group = new Goal(2, "", "planks", List.of(new Target("planks", 1), new Target("paper", 1)), 2);
        assertEquals(PICK_UP, first(planner, group));
        assertEquals(CRAFT, first(planner, group.child("planks")));
    }

    @Test void cannotSpendTheSameItemTwiceOrConsumeCreditedOutput() {
        book.add("product", 1, CRAFT, "", 0, new Input(List.of("oak", "birch"), 1, false), one("oak"));
        bag.put("oak", 1);
        var target = goal("product", 1);
        assertEquals(PICK_UP, first(new RunPlanner(book, view(), false), target));
        bag.put("birch", 1);
        assertEquals(CRAFT, first(new RunPlanner(book, view(), false), target));
        book.add("red", 1, CRAFT, "", 0, new Input(List.of("red", "gray"), 1, false), one("dye"));
        bag.put("red", 1);
        bag.put("dye", 1);
        assertEquals(PICK_UP, first(new RunPlanner(book, view(), false), goal("red", 2)));
    }

    @Test void optionalSilkDoesNotTurnDiscardedTorchesIntoGlassPaneObjectives() {
        String torch = "redstone_torch", pane = "lime_stained_glass_pane";
        book.requires(pane, SILK);
        book.requires("glass", SILK);
        book.add(pane, 16, CRAFT, "crafting_table", 0, of("glass", 6), one("lime_dye"));
        book.add("glass", 1, COOK, "furnace", 0, one("sand"));
        book.add(SILK_BOOK, 1, CRAFT, "crafting_table", 0, one("book"), one("cyan_concrete_powder"),
                one("activator_rail"), one("tropical_fish"), one("mangrove_pressure_plate"));
        book.add("activator_rail", 6, CRAFT, "crafting_table", 0, of("iron_ingot", 6), of("stick", 2), one(torch));
        bag.put("glass", 3);
        bag.put("lime_dye", 1);
        var panes = goal(pane, 1);
        drop(torch);
        for (String key : List.of(pane, "glass"))
            points.put(key, List.of(new Point(BlockPos.ZERO, key, MINE, SILK, 1)));
        for (boolean collect : List.of(true, false)) {
            var planner = new RunPlanner(book, view(), collect);
            assertTrue(planner.plan(panes).choices().stream().noneMatch(h -> h.subject().equals(torch)));
            assertFalse(planner.useful().containsKey(torch));
        }
        bag.put(SILK, 1);
        assertEquals(MINE, new RunPlanner(book, view()).plan(panes).best().action());
        bag.remove(SILK);
        book.requires("dead_horn_coral_fan", "$silk0");
        var coral = goal("dead_horn_coral_fan", 1);
        assertEquals(torch, new RunPlanner(book, view()).plan(coral).best().subject());
        points.remove(torch);
        bag.put(torch, 1);
        var need = new RunPlanner(book, view());
        need.plan(coral);
        assertEquals(1, need.useful().get(torch));
        bag.put("activator_rail", 1);
        var stocked = new RunPlanner(book, view());
        stocked.plan(coral);
        assertFalse(stocked.useful().containsKey(torch));
    }
}
