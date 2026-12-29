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
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class TaskPriorityTest {
    private static final double EPS = 1e-7;
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Map<String, BlockPos> blocks = new HashMap<>();

    private RunPlanner planner(boolean collectFirst) {
        return new RunPlanner(routes, new View(bag, points, blocks, BlockPos.ZERO), collectFirst, true);
    }

    private static Goal goal(String item, int count) {
        return new Goal(9, "", "", List.of(new Target(item, count)), 1);
    }

    private static double score(RunPlanner planner, String key, int count) {
        var best = planner.plan(goal(key, count)).best();
        assertNotNull(best, key);
        return planner.priority(best);
    }

    @Test void continuousFromBothSidesOfFourAndAcrossPlayerBlockBoundaries() {
        routes.add("chiseled_nether_bricks", 1, CRAFT, "", 0, of("nether_brick_slab", 2));
        bag.put("nether_brick_slab", 1);
        var source = new BlockPos(5, 0, 0);
        points.put("nether_brick_slab", List.of(new Point(source, "nether_brick_slab", MINE, "", 1)));
        for (double distance : List.of(.01, 1., 3.99, 4., 4.01, 4.49, 4.51, 9.25)) {
            var position = new Vec3(5.5 - distance, .5, .5);
            var view = new View(bag, points, blocks, BlockPos.containing(position), Map.of(), true, position);
            for (boolean collect : List.of(true, false)) {
                var planner = new RunPlanner(routes, view, collect);
                assertEquals(distance, score(planner, "chiseled_nether_bricks", 1), EPS);
            }
        }
    }

    @Test void noFirstItemBonusWithEitherPreference() {
        points.put("stone", List.of(new Point(new BlockPos(2, 3, 6), "stone", MINE, "", 1)));
        for (boolean collect : List.of(true, false)) {
            for (int held : List.of(0, 1, 62, 63)) {
                bag.put("stone", held);
                assertEquals(7 - 2, score(planner(collect), "stone", 64), EPS);
            }
        }
    }

    @Test void craftPreferenceOnlyPromotesAnImmediatelyFinishableTile() {
        routes.add("stick", 4, CRAFT, "", 0, of("planks", 2));
        routes.add("planks", 4, CRAFT, "", 0, one("log"));
        bag.put("log", 1);
        assertEquals(3, score(planner(false), "stick", 8), EPS);
        assertEquals(3, score(planner(true), "stick", 8), EPS);
        bag.clear();
        bag.put("planks", 4);
        assertEquals(-100, score(planner(false), "stick", 8), EPS);
        assertEquals(3, score(planner(true), "stick", 8), EPS);
        var two = new Goal(9, "", "", List.of(new Target("stick", 8), new Target("apple", 1)), 2);
        var p = planner(false);
        assertEquals(3, p.priority(p.plan(two).best()), EPS);
    }

    @Test void quickCraftDepthIsFreeForTwoLevelsThenCapped() {
        bag.put("stage0", 1);
        for (int i = 1; i <= 10; i++) {
            routes.add("stage" + i, 1, CRAFT, "", 0, one("stage" + (i - 1)));
            assertEquals(3 + Math.clamp(2 * (i - 3), 0, 8), score(planner(true), "stage" + i, 1), EPS);
        }
    }

    @Test void equallyScoredDetourCannotDisplaceAnImmediateCopperLantern() {
        var p = planner(false);
        var scrape = new Hint(13, "weathered_copper_lantern", SCRAPE, "waxed_weathered_copper_lantern",
                "weathered_copper_lantern", 1, "", null, 5, 0);
        var split = new Hint(13, "waxed_copper_lantern", CRAFT, "iron_block", "iron_ingot", 9, "", null, 3, 3);
        assertEquals(p.priority(scrape), p.priority(split), EPS);
        assertTrue(p.order().compare(scrape, split) < 0);
    }

    @Test void slowWorkUsesRecipeTicksForBothInputsAndProcessing() {
        routes.recipe("glass", 1, COOK, "furnace", List.of(List.of("sand")), 120);
        routes.add("pane", 1, CRAFT, "", 0, of("glass", 2));
        bag.putAll(Map.of("furnace", 1, "$fuel", 1));
        points.put("sand", List.of(new Point(BlockPos.ZERO.east(2), "sand", COLLECT, "", 1)));
        assertEquals(12 + 6 + 2, score(planner(true), "pane", 1), EPS);
        bag.put("sand", 2);
        assertEquals(700 + 3 + 12, score(planner(true), "pane", 1), EPS);
        var brew = new Rule("potion", 1, BREW, List.of(one("bottle")), "brewing_stand", 5);
        assertEquals(20, brew.seconds(1));
        assertEquals(20, brew.seconds(3));
        assertEquals(40, brew.seconds(4));
        assertEquals(60, brew.seconds(99));
        routes.add(brew);
        bag.putAll(Map.of("brewing_stand", 1, "bottle", 1));
        assertEquals(28, score(planner(true), "potion", 1), EPS);
    }

    @Test void huntingIsDiscountedByProductWithoutCreditingSpeculativeLoot() {
        var cow = new Point(BlockPos.ZERO.east(), "!cow", HUNT, "", 1);
        points.put("beef", List.of(cow));
        points.put("leather", List.of(cow));
        points.put("ender_pearl", List.of(new Point(BlockPos.ZERO.east(), "!enderman", HUNT, "", 1)));
        points.put("!cow", List.of(new Point(BlockPos.ZERO.east(), "!cow", KILL, "", 1)));
        var planner = planner(false);
        assertEquals(15, score(planner, "beef", 1), EPS);
        assertEquals(23, score(planner, "leather", 1), EPS);
        assertEquals(31, score(planner, "ender_pearl", 1), EPS);
        assertEquals(1, score(planner, "!cow", 1), EPS);
        assertTrue(bag.isEmpty());
        var pickup = new Point(new BlockPos(13, 8, 9), "beef", PICK_UP, "", 1);
        for (var list : List.of(List.of(cow, pickup), List.of(pickup, cow))) {
            points.put("beef", list);
            assertEquals(PICK_UP, planner(true).plan(goal("beef", 1)).best().action());
        }
    }

    @Test void portableWorkbenchDoesNotChargeDistanceToAnotherTable() {
        routes.add("chest", 1, CRAFT, "crafting_table", 0, of("planks", 8));
        bag.put("planks", 8);
        blocks.put("crafting_table", BlockPos.ZERO.east(12));
        assertEquals(15, score(planner(true), "chest", 1), EPS);
        bag.put("crafting_table", 1);
        assertEquals(3, score(planner(true), "chest", 1), EPS);
    }

    @Test void sparseSupplyChangesRankingButNeverQuantityOrEligibility() {
        points.put("andesite", List.of(new Point(BlockPos.ZERO.east(3), "andesite", MINE, "", 1)));
        for (int visible : List.of(0, 1, 2, 4, 8, 64)) {
            points.put("wool", List.of(new Point(BlockPos.ZERO.east(), "wool", COLLECT, "", 1, "", visible)));
            for (boolean collect : List.of(false, true)) {
                var p = planner(collect);
                var wool = p.plan(goal("wool", 13)).best();
                assertEquals(13, wool.count());
                assertEquals(BlockPos.ZERO.east(), wool.pos());
                var other = p.plan(goal("andesite", 1)).best();
                assertEquals(visible == 1 || visible == 2, p.order().compare(wool, other) > 0);
                if (visible == 0 || visible >= 8) assertEquals(-1, p.priority(wool), EPS);
                assertEquals(-1, score(p, "wool", 2), EPS);
                assertTrue(bag.isEmpty());
            }
        }
    }

    @Test void remainingDemandAndGuaranteedYieldSetScarcity() {
        bag.put("$pick0", 1);
        double last = 25;
        for (int count = 1; count <= 8; count++) {
            points.put("slab", List.of(new Point(BlockPos.ZERO.east(2), "slab", MINE, "$pick0", 2, "", count * 2)));
            double cost = score(planner(true), "slab", 64);
            assertTrue(cost < last && cost >= 0);
            last = cost;
            assertEquals(0, score(planner(true), "slab", 4 * count), EPS);
            bag.put("slab", 60);
            assertEquals(0, score(planner(true), "slab", 64), EPS);
            bag.remove("slab");
        }
        assertEquals(0, last, EPS);
    }

    @Test void sparseBlocksCannotDevalueContainersOrLooseDrops() {
        for (Action action : List.of(PICK_UP, TAKE)) {
            points.put("copper", List.of(new Point(BlockPos.ZERO.east(), "ore", MINE, "", 1, "", 1),
                    new Point(BlockPos.ZERO.east(3), "copper", action, "", 6)));
            var p = planner(true);
            var best = p.plan(goal("copper", 32)).best();
            assertEquals(action, best.action());
            assertEquals(6, best.count());
            assertEquals(1, p.priority(best), EPS);
        }
    }
}
