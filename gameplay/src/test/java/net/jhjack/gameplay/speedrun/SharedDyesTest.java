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

class SharedDyesTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Goal candle = new Goal(1, "", "", List.of(new Target("red_candle", 1)), 1);
    private final Goal pane = new Goal(2, "", "", List.of(new Target("red_stained_glass_pane", 1),
            new Target("blue_banner", 1)), 2);
    private final Map<Integer, List<Hint>> actions = new HashMap<>();
    private Map<String, Integer> needs;

    SharedDyesTest() {
        for (String plant : List.of("poppy", "beetroot", "red_tulip", "rose_bush"))
            routes.add("red_dye", plant.equals("rose_bush") ? 2 : 1, CRAFT, "", 0, one(plant));
        routes.add("red_candle", 1, CRAFT, "", 0, one("candle"), one("red_dye"));
        routes.add("red_stained_glass", 8, CRAFT, "crafting_table", 0, of("glass", 8), one("red_dye"));
        routes.add("red_stained_glass_pane", 16, CRAFT, "crafting_table", 0, of("red_stained_glass", 6));
        routes.add("red_stained_glass_pane", 8, CRAFT, "crafting_table", 0, of("glass_pane", 8), one("red_dye"));
        points.put("poppy", List.of(new Point(new BlockPos(4, 0, 0), "poppy", COLLECT, "", 1)));
        bag.put("crafting_table", 1);
        bag.put("poppy", 1);
    }

    private List<Hint> plan(boolean collect, boolean full, Goal... goals) {
        actions.clear();
        var planner = new RunPlanner(routes, new View(bag, points, Map.of(), BlockPos.ZERO), collect, full);
        for (Goal goal : goals) actions.put(goal.slot(), planner.plan(goal).choices());
        needs = planner.finishBoard(actions);
        return actions.values().stream().flatMap(List::stream).sorted(planner.order()).toList();
    }

    @Test void onePoppyCannotCoverBothCardsInEitherOrder() {
        for (boolean collect : List.of(true, false)) for (boolean full : List.of(true, false)) {
            for (var order : List.of(List.of(candle, pane), List.of(pane, candle))) {
                var first = plan(collect, full, order.toArray(Goal[]::new)).getFirst();
                assertEquals(COLLECT, first.action());
                assertEquals("poppy", first.product());
                assertEquals(1, first.count());
                assertEquals("red_stained_glass_pane", first.target());
                assertEquals(2, needs.get("poppy"));
            }
        }
    }

    @Test void mixHeldFlowersAndRespectBatchYields() {
        for (String extra : List.of("red_tulip", "beetroot", "red_dye", "poppy")) {
            bag.merge(extra, 1, Integer::sum);
            assertTrue(plan(true, true, candle, pane).stream().noneMatch(h -> h.action() == COLLECT));
            assertEquals(bag.get("poppy"), needs.get("poppy"));
            assertEquals(extra.equals("red_dye") ? 2 : bag.get(extra), needs.get(extra));
            bag.clear();
            bag.put("poppy", 1);
        }
        bag.put("rose_bush", 1);
        assertTrue(plan(true, true, candle, pane).stream().noneMatch(h -> h.action() == COLLECT));
        assertEquals(1, needs.get("rose_bush"));
        assertFalse(needs.containsKey("poppy"));
        var suggestion = plan(true, false, candle, pane).getFirst();
        assertEquals(CRAFT, suggestion.action());
        assertEquals("rose_bush", suggestion.subject());
        assertEquals(2, suggestion.count());
    }

    @Test void readyProductDisabledCardOrAlternativeDoesNotCreateASecondNeed() {
        assertTrue(plan(true, true, candle).stream().noneMatch(h -> h.action() == COLLECT));
        assertTrue(plan(true, true, pane).stream().noneMatch(h -> h.action() == COLLECT));
        bag.put("red_stained_glass", 6);
        assertTrue(plan(true, true, candle, pane).stream().noneMatch(h -> h.action() == COLLECT));
        bag.remove("red_stained_glass");
        bag.put("red_candle", 1);
        assertTrue(plan(true, true, candle, pane).stream().noneMatch(h -> h.action() == COLLECT));
    }

    @Test void nearestSubstituteMayBeADropOrABox() {
        points.put("red_tulip", List.of(new Point(BlockPos.ZERO.east(), "red_tulip", PICK_UP, "", 4)));
        var first = plan(true, true, candle, pane).getFirst();
        assertEquals(PICK_UP, first.action());
        assertEquals("red_tulip", first.product());
        assertEquals(1, first.count());
        assertEquals(1, needs.get("red_tulip"));
        assertEquals(1, needs.get("poppy"));
        points.put("red_dye", List.of(new Point(BlockPos.ZERO, "shulker_box", TAKE, "", 9)));
        first = plan(true, true, candle, pane).getFirst();
        assertEquals(TAKE, first.action());
        assertEquals("red_dye", first.product());
        assertEquals(2, needs.get("red_dye"));
    }

    @Test void respectReadyCraftPreferenceAndNeverChargeBothGlassRecipes() {
        bag.putAll(Map.of("red_dye", 1, "candle", 1, "glass", 8, "glass_pane", 8));
        bag.remove("poppy");
        assertEquals(CRAFT, plan(false, true, candle, pane).getFirst().action());
        assertEquals(2, needs.get("red_dye"));
        assertEquals(COLLECT, plan(true, true, candle, pane).getFirst().action());
    }

    @Test void aDyeCanBeNestedInsideThePurpleGlassRecipe() {
        routes.add("purple_dye", 2, CRAFT, "", 0, one("blue_dye"), one("red_dye"));
        routes.add("purple_stained_glass", 8, CRAFT, "crafting_table", 0, of("glass", 8), one("purple_dye"));
        var purple = new Goal(3, "", "", List.of(new Target("purple_stained_glass", 1),
                new Target("blue_banner", 1)), 2);
        assertEquals(COLLECT, plan(true, true, candle, purple).getFirst().action());
        bag.put("purple_dye", 1);
        assertTrue(plan(true, true, candle, purple).stream().noneMatch(h -> h.action() == COLLECT));
    }

    @Test void sparePurpleDyeCoversTwoCardsWithoutChargingAnotherPoppy() {
        routes.add("purple_dye", 2, CRAFT, "", 0, one("blue_dye"), one("red_dye"));
        routes.add("purple_glass", 1, CRAFT, "", 0, one("glass"), one("purple_dye"));
        routes.add("purple_terracotta", 1, CRAFT, "", 0, one("terracotta"), one("purple_dye"));
        bag.putAll(Map.of("glass", 1, "terracotta", 1, "blue_dye", 1));
        var glass = new Goal(3, "", "", List.of(new Target("purple_glass", 1)), 1);
        var clay = new Goal(4, "", "", List.of(new Target("purple_terracotta", 1)), 1);
        var h = plan(true, true, candle, glass, clay).getFirst();
        assertEquals(COLLECT, h.action());
        assertEquals("poppy", h.product());
        assertEquals(1, h.count());
        assertEquals(2, needs.get("red_dye"));
        assertEquals(2, needs.get("poppy"));
    }
}
