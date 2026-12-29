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

class CollectionHighlightTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Map<String, BlockPos> blocks = new HashMap<>();

    private RunPlanner planner() {
        return new RunPlanner(routes, new View(bag, points, blocks, BlockPos.ZERO), false, true);
    }

    private void nearby(String item, int distance) {
        var pos = BlockPos.ZERO.east(distance);
        blocks.put(item, pos);
        points.put(item, List.of(new Point(pos, item, COLLECT, "", 1)));
    }

    private void wallRecipes() {
        routes.add("mud_brick_wall", 6, CRAFT, "crafting_table", 0, of("mud_bricks", 6));
        routes.add("mud_bricks", 4, CRAFT, "", 0, of("packed_mud", 4));
        routes.add("packed_mud", 1, CRAFT, "", 0, one("mud"), one("wheat"));
        routes.add("mud", 1, USE, "", 2, one("dirt"), one("potion#water"));
        routes.add("mud", 1, USE, "", 2, one("coarse_dirt"), one("potion#water"));
        routes.add("dirt", 1, USE, "", 2, one("coarse_dirt"), tool("$hoe"));
        routes.add("coarse_dirt", 4, CRAFT, "", 0, of("dirt", 2), of("gravel", 2));
    }

    private static final Goal WALL = new Goal(11, "", "chest",
            List.of(new Target("mud_brick_wall", 1), new Target("brick_wall", 1)), 1);

    @Test void collectionKeepsTheChosenBranchAcrossSeveralRecipeLayers() {
        wallRecipes();
        nearby("gravel", 2);
        for (int held = 0; held < 4; held++) {
            bag.put("gravel", held);
            var planner = planner();
            var plan = planner.plan(WALL);
            var top = plan.best();
            assertNotNull(top);
            assertEquals("gravel", top.product());
            assertEquals(4 - held, top.count());
            var rows = new HashMap<Integer, List<Hint>>();
            rows.put(11, plan.choices());
            var needs = planner.finishBoard(rows);
            assertEquals(4, needs.get("gravel"), needs::toString);
            assertEquals(4, needs.get("dirt"), needs::toString);
        }
    }

    @Test void doNotMarkAnUnusedAlternativeOrContinueAfterTheBatch() {
        wallRecipes();
        nearby("gravel", 2);
        bag.put("gravel", 4);
        var stocked = planner();
        assertTrue(stocked.plan(WALL).choices().stream().noneMatch(h -> h.product().equals("gravel")));
        assertEquals(4, stocked.useful().get("gravel"));
        bag.put("gravel", 2);
        bag.put("mud", 8);
        var p = planner();
        assertTrue(p.plan(WALL).choices().stream().noneMatch(h -> h.product().equals("gravel")));
        assertFalse(p.useful().containsKey("gravel"));
    }

    @Test void countBothKindsOfSoilBeforeMakingAnyMore() {
        wallRecipes();
        nearby("gravel", 2);
        bag.put("gravel", 2);
        bag.put("dirt", 6);
        var mixed = planner();
        var top = mixed.plan(WALL).best();
        assertEquals("coarse_dirt", top.product());
        assertEquals(4, top.count());
        assertEquals(2, mixed.useful().get("gravel"));
        assertEquals(6, mixed.useful().get("dirt"));
        for (int plain : List.of(0, 4, 6, 8)) {
            bag.put("dirt", plain);
            bag.put("coarse_dirt", 8 - plain);
            var p = planner();
            assertTrue(p.plan(WALL).choices().stream().noneMatch(h -> h.product().equals("gravel")));
            assertFalse(p.useful().containsKey("gravel"));
        }
    }

    @Test void cannotStartADirtLoopFromGravelAlone() {
        wallRecipes();
        nearby("gravel", 2);
        var dirt = new Goal(1, "", "", List.of(new Target("dirt", 1)), 1);
        assertTrue(planner().plan(dirt).choices().stream().noneMatch(h -> h.product().equals("gravel")));
    }

    @Test void looseOrBoxedCoarseDirtDoesNotRequireACraftingRoute() {
        wallRecipes();
        for (var action : List.of(PICK_UP, TAKE)) {
            String source = action == TAKE ? "shulker_box" : "coarse_dirt";
            points.put("coarse_dirt", List.of(new Point(BlockPos.ZERO.east(), source, action, "", 8)));
            var p = planner();
            assertEquals(action, p.plan(WALL).best().action());
            assertEquals(8, p.useful().get("coarse_dirt"));
            assertFalse(p.useful().containsKey("gravel"));
        }
    }

    @Test void aSelectedNestedRecipeBeatsAnUnrelatedTiedAlternative() {
        routes.add("goal", 1, CRAFT, "", 0, one("middle"));
        routes.add("middle", 1, CRAFT, "", 0, one("left"));
        routes.add("middle", 1, CRAFT, "", 0, one("right"));
        routes.add("left", 1, CRAFT, "", 0, of("red", 3));
        routes.add("right", 1, CRAFT, "", 0, of("green", 3));
        bag.putAll(Map.of("red", 1, "green", 1));
        nearby("green", 1);
        var p = planner();
        var goal = new Goal(5, "", "", List.of(new Target("goal", 1)), 1);
        assertEquals("green", p.plan(goal).best().product());
        assertEquals(3, p.useful().get("green"));
        assertFalse(p.useful().containsKey("red"));
    }

    @Test void onlyTheSelectedDropSupplementsTheStockMap() {
        bag.put("raw_iron", 2);
        var p = planner();
        var existing = Map.of("stick", 4);
        for (Action a : List.of(PICK_UP, COLLECT, MINE)) {
            var step = new Hint(7, "iron_block", a, "iron_ore", "raw_iron", 3, "", BlockPos.ZERO, 1, 9);
            assertEquals(Map.of("stick", 4, "raw_iron", 5), p.markCollection(step, existing));
            var precise = Map.of("raw_iron", 9);
            assertSame(precise, p.markCollection(step, precise));
        }
        var other = new Hint(7, "flint", USE, "gravel", "flint", 1, "", BlockPos.ZERO, 1, 1);
        assertSame(existing, p.markCollection(other, existing));
    }
}
