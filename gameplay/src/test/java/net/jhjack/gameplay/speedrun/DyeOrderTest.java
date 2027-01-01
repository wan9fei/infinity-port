package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class DyeOrderTest {
    private static final String TARGET = "cyan_wool_slab", DYE = "cyan_dye";
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>(Map.of("red_wool", 94, "crafting_table", 1));
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Map<String, BlockPos> stations = new HashMap<>();

    DyeOrderTest() {
        routes.add(TARGET, 1, CRAFT, "", 0, Input.one(DYE),
                new Input(List.of("red_wool_slab", "blue_wool_slab", "light_blue_wool_slab"), 1, false));
        for (var colour : List.of("cyan", "red", "blue", "light_blue"))
            routes.add(colour + "_wool_slab", 6, CRAFT, "crafting_table", 0, Input.of(colour + "_wool", 3));
        routes.add("cyan_wool", 1, CRAFT, "", 0,
                new Input(List.of("red_wool", "blue_wool", "light_blue_wool"), 1, false), Input.one(DYE));
        routes.add(DYE, 2, CRAFT, "", 0, Input.one("green_dye"), Input.one("blue_dye"));
        routes.add("blue_dye", 1, CRAFT, "", 0, Input.one("lapis_lazuli"));
        near("blue_wool_slab");
    }

    private void near(String item) {
        points.put(item, List.of(new Point(BlockPos.ZERO, item, COLLECT, "", 1)));
    }

    private RunPlanner planner() {
        return new RunPlanner(routes, new View(bag, points, stations, BlockPos.ZERO));
    }

    private Goal goal(int n) {
        return new Goal(5, "", TARGET, List.of(new Target(TARGET, n)), 1);
    }

    @Test void actualCardDiscardsExternalSlabsWithoutChangingEitherPreference() {
        bag.put("lapis_lazuli", 64);
        near("red_wool_slab");
        for (boolean collect : List.of(true, false)) for (boolean full : List.of(true, false))
            for (int dyes : List.of(0, 1, 21, 22, 23, 24, 43)) {
                bag.put(DYE, dyes);
                var p = new RunPlanner(routes, new View(bag, points, stations, BlockPos.ZERO), collect, full);
                var plan = p.plan(goal(43));
                assertTrue(plan.choices().stream().noneMatch(h -> h.action() == COLLECT), plan::toString);
                if (dyes < 22 && full) assertTrue(plan.choices().stream().noneMatch(h -> h.action() == CRAFT));
                if (dyes >= 24) {
                    assertEquals("cyan_wool", plan.best().product(), plan::toString);
                    assertEquals(24, plan.best().count());
                    assertEquals(24, p.useful().get(DYE));
                    assertEquals(24, p.useful().get("red_wool"));
                }
            }
    }

    @Test void dyeShortageFollowsSelectedBatch() {
        bag.put("lapis_lazuli", 64);
        near("green_dye");
        var plan = planner().plan(goal(42));
        assertEquals("green_dye", plan.best().product(), plan::toString);
        assertEquals(11, plan.best().count());
        bag.put(DYE, 19);
        assertEquals(1, planner().plan(goal(42)).best().count());
    }

    @Test void splitPaysEveryStepAndStopsWhenOnlyOneSlabIsLeft() {
        bag.put("red_wool", 24);
        bag.put(DYE, 22);
        var goal = goal(43);
        var p = planner();
        var first = p.plan(goal).best();
        assertEquals("cyan_wool", first.product());
        assertEquals(21, first.count());
        assertEquals(22, p.useful().get(DYE));
        assertEquals(24, p.useful().get("red_wool"));
        var guide = new InventoryGuide(routes, new InventoryGuide.Key(
                List.of(goal), bag, Map.of(), 0, Speedrun.Focus.AUTO, true, true, false));
        assertTrue(guide.work(Long.MAX_VALUE));
        var reasons = guide.details().get(DYE);
        assertEquals(2, reasons.size());
        assertEquals(List.of(21, 21, 42), reasons.getFirst().counts());
        assertEquals(List.of(1, 1), reasons.getLast().counts());
        var tree = RecipeTree.build(routes, bag, List.of(TARGET), List.of(43), 0);
        assertEquals(List.of(42, 1), tree.nodes().stream().filter(n -> n.parent() == 0)
                .map(RecipeTree.Node::count).toList());
        assertEquals(22, tree.nodes().stream().filter(n -> n.key().equals(DYE)).mapToInt(RecipeTree.Node::count).sum());
        bag.put("red_wool", 3);
        bag.put("cyan_wool", 21);
        bag.put(DYE, 1);
        var secondTree = RecipeTree.build(routes, bag, List.of(TARGET), List.of(43), 0);
        assertTrue(secondTree.nodes().stream().anyMatch(n -> n.key().equals("red_wool_slab")));
        var bulk = planner().plan(goal).best();
        assertEquals(TARGET, bulk.product());
        assertEquals(42, bulk.count());
        bag.remove("cyan_wool");
        bag.put(TARGET, 42);
        var lastBatch = planner().plan(goal).best();
        assertEquals("red_wool_slab", lastBatch.product());
        assertEquals(6, lastBatch.count());
        bag.remove("red_wool");
        bag.put("red_wool_slab", 6);
        var last = planner().plan(goal).best();
        assertEquals(TARGET, last.product());
        assertEquals(1, last.count());
    }

    @Test void partialStockOnlyAsksForTheUncoveredPiece() {
        bag.put("red_wool", 23);
        bag.put(DYE, 22);
        var step = planner().plan(goal(43)).best();
        assertEquals("blue_wool_slab", step.product());
        assertEquals(1, step.count());
        bag.put("blue_wool_slab", 1);
        for (int amount : List.of(22, 24)) {
            bag.put(DYE, amount);
            var first = planner().plan(goal(43)).best();
            assertEquals("cyan_wool", first.product());
            assertEquals(21, first.count());
        }
    }

    @Test void oneSlabIsCheaperToDyeAfterShapingEvenWithAnIdenticalSource() {
        near("red_wool_slab");
        bag.put(DYE, 1);
        var plan = planner().plan(goal(1));
        assertEquals(CRAFT, plan.best().action(), plan::toString);
        assertEquals("red_wool_slab", plan.best().product());
        assertEquals(6, plan.best().count());
        bag.put("red_wool_slab", 6);
        assertEquals(TARGET, planner().plan(goal(1)).best().product());
    }

    @Test void mixedColoursCountForDyeingButNotForShapingInOneColour() {
        bag.put("red_wool", 1);
        bag.put("blue_wool", 2);
        bag.put(DYE, 3);
        var plan = planner().plan(goal(1));
        assertEquals("cyan_wool", plan.best().product(), plan::toString);
        assertEquals(3, plan.best().count());
    }

    @Test void missingStockAndMissingTableKeepUsefulExternalAlternatives() {
        bag.put("red_wool", 2);
        assertEquals("blue_wool_slab", planner().plan(goal(6)).best().product());
        bag.put("red_wool", 3);
        bag.remove("crafting_table");
        assertEquals("blue_wool_slab", planner().plan(goal(6)).best().product());
        stations.put("crafting_table", BlockPos.ZERO);
        assertEquals(DYE, planner().plan(goal(6)).best().subject());
    }

    @Test void projectedStockKeepsTheExactLightBlueFloorOutOfBothBatchOrders() {
        points.clear();
        near("light_blue_wool_slab");
        for (int dyes : List.of(0, 22, 24, 43)) for (int carried : List.of(0, 9)) {
            bag.put("red_wool", carried);
            bag.put(DYE, dyes);
            var pos = new BlockPos(3, 0, 0);
            points.put("red_wool", List.of(new Point(pos, "shulker_box", TAKE, "", 24 - carried, "red_wool")));
            var plan = planner().plan(goal(43));
            assertTrue(plan.choices().stream().noneMatch(h -> h.action() == COLLECT), plan::toString);
            assertEquals(TAKE, plan.best().action());
            assertEquals(pos, plan.best().pos());
            assertEquals(24 - carried, plan.best().count());
        }
    }

    @Test void separateBoxesProveTheBatchButOnlyTheNearestStackCanBeTaken() {
        bag.remove("red_wool");
        bag.put(DYE, 22);
        points.put("red_wool", List.of(
                new Point(new BlockPos(4, 0, 0), "shulker_box", TAKE, "", 14, "red_wool"),
                new Point(new BlockPos(3, 0, 0), "blue_shulker_box", TAKE, "", 10, "red_wool")));
        var first = planner().plan(goal(43)).best();
        assertEquals("blue_shulker_box", first.subject());
        assertEquals(10, first.count());
    }

    @Test void projectedSplitStartsWithTheMissingTable() {
        routes.add("crafting_table", 1, CRAFT, "", 0, Input.of("oak_planks", 4));
        bag.remove("crafting_table");
        bag.put("oak_planks", 4);
        bag.put(DYE, 22);
        assertEquals("crafting_table", planner().plan(goal(43)).best().product());
    }

    @Test void partialBoxStockCreditsOnlyWholeBatches() {
        bag.put("red_wool", 9);
        bag.put(DYE, 24);
        points.clear();
        near("light_blue_wool_slab");
        points.put("red_wool", List.of(
                new Point(new BlockPos(3, 0, 0), "shulker_box", TAKE, "", 14, "red_wool")));
        var first = planner().plan(goal(43)).best();
        assertEquals("light_blue_wool_slab", first.product());
        assertEquals(1, first.count());
    }

    @Test void alreadyHeldFinishedOrTargetMaterialReducesTheCorrectDeficit() {
        bag.put(TARGET, 7);
        bag.put("cyan_wool", 5);
        bag.put(DYE, 13);
        var plan = planner().plan(goal(43));
        assertEquals("cyan_wool", plan.best().product(), plan::toString);
        assertEquals(13, plan.best().count());
        bag.put("cyan_wool", 18);
        assertEquals(36, planner().plan(goal(43)).best().count());
    }

    @Test void trueGoalInTheWorldStillRespectsCollectPreference() {
        near(TARGET);
        bag.put("cyan_wool", 24);
        assertEquals(COLLECT, planner().plan(goal(43)).best().action());
        var direct = new RunPlanner(routes, new View(bag, points, stations, BlockPos.ZERO), false, true);
        assertEquals(CRAFT, direct.plan(goal(43)).best().action());
    }

    @Test void recipeTreeDefaultsToChosenOrderButRetainsManualAlternative() {
        var tree = RecipeTree.build(routes, bag, List.of(TARGET), List.of(1), 0);
        assertEquals(2, tree.choices());
        assertTrue(tree.nodes().stream().anyMatch(n -> n.key().equals("red_wool_slab")));
        var bulk = RecipeTree.build(routes, bag, List.of(TARGET), List.of(43), 0);
        assertTrue(bulk.nodes().stream().anyMatch(n -> n.key().equals(DYE) && n.count() == 24));
        var other = RecipeTree.build(routes, bag, List.of(TARGET), List.of(43), 1);
        assertTrue(other.nodes().stream().anyMatch(n -> n.key().equals(DYE) && n.count() == 43));
    }
}
