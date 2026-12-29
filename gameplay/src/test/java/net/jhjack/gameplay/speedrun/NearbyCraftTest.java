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

class NearbyCraftTest {
    private static final String SLAB = "nether_brick_slab", BRICKS = "chiseled_nether_bricks";
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> nearby = new HashMap<>();
    private final Goal lantern = new Goal(13, "", "", List.of(new Target("weathered_copper_lantern", 1)), 1);

    NearbyCraftTest() {
        routes.add(BRICKS, 1, CRAFT, "", 0, of(SLAB, 2));
        routes.add("weathered_copper_lantern", 1, SCRAPE, "", 2,
                one("waxed_weathered_copper_lantern"), tool("$axe"));
        bag.putAll(Map.of("$pick0", 1, "waxed_weathered_copper_lantern", 1, "$axe", 1));
        slabAt(1);
    }

    private void slabAt(int distance) {
        nearby.put(SLAB, List.of(new Point(BlockPos.ZERO.north(distance), SLAB, MINE, "$pick0", 1)));
    }

    private Goal group(int remaining, boolean completed) {
        var targets = new java.util.ArrayList<Target>();
        for (String key : List.of("nether_brick", "brick", "nether_brick_wall", SLAB, "nether_brick_fence", BRICKS))
            if (!completed || !key.equals(SLAB)) targets.add(new Target(key, 1));
        return new Goal(9, "", "", targets, remaining);
    }

    private RunPlanner planner(boolean collect, boolean full) {
        return new RunPlanner(routes, new View(bag, nearby, Map.of(), BlockPos.ZERO), collect, full);
    }

    private Hint best(RunPlanner planner, Goal... goals) {
        var actions = new LinkedHashMap<Integer, List<Hint>>();
        for (var g : goals) actions.put(g.slot(), planner.plan(g).choices());
        planner.finishBoard(actions);
        return actions.values().stream().filter(row -> !row.isEmpty()).map(List::getFirst)
                .min(planner.order()).orElseThrow();
    }

    @Test void optionalGroupSharesTheSlabsWithoutChargingForTheMilestone() {
        assertEquals(2, planner(false, true).plan(group(3, false)).best().count());
        assertEquals(1, planner(false, true).plan(group(1, false)).best().count());
        assertEquals(1, planner(false, true).plan(group(3, false).child(SLAB)).best().count());
        assertEquals(2, planner(false, true).plan(group(3, false).child(BRICKS)).best().count());
        bag.put(BRICKS, 1);
        assertEquals(1, planner(false, true).plan(group(3, false)).best().count());
    }

    @Test void nearbyLastSlabBeatsScrapingAndThenBecomesTheCraft() {
        for (boolean collect : List.of(false, true)) for (boolean full : List.of(false, true)) {
            bag.put(SLAB, 1);
            var hint = best(planner(collect, full), group(2, true), lantern);
            assertEquals(MINE, hint.action(), hint::toString);
            assertEquals(BRICKS, hint.target());
            assertEquals(1, hint.count());
            assertEquals(BlockPos.ZERO.north(), hint.pos());
            bag.put(SLAB, 2);
            var next = best(planner(collect, full), lantern, group(2, true));
            assertEquals(CRAFT, next.action());
            assertEquals(BRICKS, next.product());
        }
    }

    @Test void distantOrInsufficientStockDoesNotOverrideOtherTasks() {
        bag.put(SLAB, 1);
        slabAt(10);
        assertEquals(SCRAPE, best(planner(false, true), group(2, true), lantern).action());
        slabAt(1);
        var two = new Goal(9, "", "", List.of(new Target(BRICKS, 2)), 1);
        assertEquals(SCRAPE, best(planner(false, true), two, lantern).action());
        bag.remove("$pick0");
        assertEquals(SCRAPE, best(planner(false, true), group(2, true), lantern).action());
    }

    @Test void otherIngredientsAndWorkbenchMustAlsoBeReady() {
        routes.add("panel", 1, CRAFT, "crafting_table", 0, of(SLAB, 2), one("iron_ingot"));
        var goal = new Goal(9, "", "", List.of(new Target(SLAB, 1), new Target("panel", 1),
                new Target("brick", 1)), 2);
        assertEquals(1, planner(true, true).plan(goal).best().count());
        bag.put("crafting_table", 1);
        assertEquals(1, planner(true, true).plan(goal).best().count());
        bag.put(SLAB, 1);
        assertEquals(SCRAPE, best(planner(true, true), goal, lantern).action());
        bag.put("iron_ingot", 1);
        assertEquals(MINE, best(planner(true, true), goal, lantern).action());
        bag.remove("crafting_table");
        assertEquals(SCRAPE, best(planner(true, true), goal, lantern).action());
    }

    @Test void completeCardCraftAndNewDirectObjectiveKeepPriority() {
        bag.put(SLAB, 1);
        routes.add("blue_dye", 1, CRAFT, "", 0, one("lapis_lazuli"));
        bag.put("lapis_lazuli", 1);
        var dye = new Goal(1, "", "", List.of(new Target("blue_dye", 1)), 1);
        assertEquals(CRAFT, best(planner(false, true), group(2, true), dye).action());
        nearby.put("apple", List.of(new Point(BlockPos.ZERO.east(2), "apple", PICK_UP, "", 1)));
        var apple = new Goal(2, "", "", List.of(new Target("apple", 1)), 1);
        assertEquals(PICK_UP, best(planner(true, true), group(2, true), apple).action());
    }
}
