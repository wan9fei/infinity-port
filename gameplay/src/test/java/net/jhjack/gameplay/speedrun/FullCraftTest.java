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

class FullCraftTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Map<String, BlockPos> blocks = new HashMap<>();
    private final Input planks = new Input(List.of("oak_planks", "spruce_planks"), 2, false);
    private final Goal sticks = goal("stick", 64);

    FullCraftTest() {
        routes.add("stick", 4, CRAFT, "", 0, planks);
        routes.add("stick", 1, CRAFT, "", 0, of("bamboo", 2));
        routes.add("oak_planks", 4, CRAFT, "", 0, one("oak_log"));
        routes.add("spruce_planks", 4, CRAFT, "", 0, one("spruce_log"));
        routes.add("crafting_table", 1, CRAFT, "", 0, new Input(planks.options(), 4, false));
        routes.add("chest", 1, CRAFT, "crafting_table", 0, new Input(planks.options(), 8, false));
    }

    private static Goal goal(String item, int count) {
        return new Goal(1, "", item, List.of(new Target(item, count)), 1);
    }

    private RunPlanner planner(boolean collect, boolean full) {
        return new RunPlanner(routes, new View(bag, points, blocks, BlockPos.ZERO), collect, full);
    }

    private static void deferred(Plan plan) {
        assertTrue(plan.choices().stream().noneMatch(h -> h.action() == CRAFT || h.action() == CUT), plan::toString);
    }

    private void shearing() {
        routes.add("iron_ingot", 9, CRAFT, "", 0, one("iron_block"));
        routes.add("iron_block", 1, CRAFT, "crafting_table", 0, of("iron_ingot", 9));
        routes.add("shears", 1, CRAFT, "", 0, of("iron_ingot", 2));
        routes.add("honeycomb", 3, SHEAR, "", 8, tool("bee_nest#full"), tool("shears"));
        routes.add("carved_pumpkin", 1, SHEAR, "", 0, one("pumpkin"), tool("shears"));
        bag.putAll(Map.of("iron_block", 1, "crafting_table", 1));
    }

    @Test void shearsWaitForAnActualSubstrateButRemainAvailableAsAnObjective() {
        shearing();
        for (boolean collect : List.of(false, true)) {
            blocks.clear();
            var p = planner(collect, true);
            deferred(p.plan(goal("honeycomb", 1)));
            deferred(p.plan(goal("carved_pumpkin", 1)));
            assertFalse(p.useful().containsKey("shears"));
            assertFalse(p.useful().containsKey("iron_block"));
            assertEquals("iron_ingot", p.plan(goal("shears", 1)).best().product());
            assertEquals("iron_ingot", planner(collect, false).plan(goal("honeycomb", 1)).best().product());
            bag.put("shears", 1);
            var unused = planner(collect, true);
            unused.plan(goal("honeycomb", 1));
            assertFalse(unused.useful().containsKey("shears"));
            bag.remove("shears");
            blocks.put("pumpkin", BlockPos.ZERO.east());
            assertEquals("iron_ingot", p.plan(goal("carved_pumpkin", 1)).best().product());
            blocks.clear();
            bag.put("pumpkin", 1);
            assertEquals("iron_ingot", p.plan(goal("carved_pumpkin", 1)).best().product());
            bag.remove("pumpkin");
        }
    }

    @Test void fullNestAloneDoesNotMakeAWaxedLanternAffordable() {
        shearing();
        var lantern = goal("waxed_copper_lantern", 1);
        routes.add("waxed_copper_lantern", 1, CRAFT, "", 0, one("copper_lantern"), one("honeycomb"));
        routes.add("waxed_copper_lantern", 1, WAX, "", 1, one("copper_lantern"), one("honeycomb"));
        blocks.put("bee_nest#full", BlockPos.ZERO.east());
        deferred(planner(true, true).plan(lantern));
        bag.put("copper_lantern", 1);
        var split = planner(true, true).plan(lantern).best();
        assertEquals("iron_ingot", split.product());
        assertEquals(9, split.count());
        bag.remove("iron_block");
        bag.put("iron_ingot", 9);
        blocks.clear();
        deferred(planner(true, true).plan(lantern));
        blocks.put("bee_nest#full", BlockPos.ZERO.east());
        assertEquals("shears", planner(true, true).plan(lantern).best().product());
        bag.put("shears", 1);
        assertEquals(SHEAR, planner(true, true).plan(lantern).best().action());
    }

    @Test void oneHarvestCannotSupplyTwoButTwoHarvestsCanFinishTheBatch() {
        shearing();
        var carved = goal("carved_pumpkin", 2);
        var jack = goal("jack_o_lantern", 2);
        routes.add("jack_o_lantern", 1, CRAFT, "", 0, one("carved_pumpkin"), one("torch"));
        bag.put("pumpkin", 1);
        bag.put("torch", 2);
        deferred(planner(false, true).plan(carved));
        deferred(planner(true, true).plan(jack));
        blocks.put("pumpkin", BlockPos.ZERO.west());
        assertEquals("iron_ingot", planner(false, true).plan(carved).best().product());
        assertEquals("iron_ingot", planner(true, true).plan(jack).best().product());
        blocks.clear();
        bag.put("pumpkin", 2);
        assertEquals("iron_ingot", planner(true, true).plan(jack).best().product());
        bag.put("torch", 1);
        deferred(planner(true, true).plan(jack));
    }

    @Test void oneHiveOnlySuppliesThreeAndNeverCreditsTheInventory() {
        shearing();
        var honey = goal("honeycomb", 4);
        blocks.put("bee_nest#full", BlockPos.ZERO.east());
        deferred(planner(true, true).plan(honey));
        var two = new View(bag, points, blocks, BlockPos.ZERO, Map.of(), true,
                net.minecraft.world.phys.Vec3.ZERO, Map.of("bee_nest#full", 2));
        assertEquals("iron_ingot", new RunPlanner(routes, two).plan(honey).best().product());
        bag.put("shears", 1);
        var harvest = planner(true, true).plan(honey).best();
        assertEquals(SHEAR, harvest.action());
        assertEquals(3, harvest.count());
        assertFalse(bag.containsKey("honeycomb"));
    }

    @Test void neverWaxABlockToUnpackItOrImmediatelyScrapeIt() {
        shearing();
        routes.add("copper_leggings", 1, CRAFT, "crafting_table", 0, of("copper_ingot", 7));
        routes.add("copper_ingot", 9, CRAFT, "", 0, one("copper_block"));
        routes.add("copper_ingot", 9, CRAFT, "", 0, one("waxed_copper_block"));
        routes.add("waxed_copper_block", 1, CRAFT, "", 0, one("honeycomb"), one("copper_block"));
        routes.add("waxed_copper_block", 1, WAX, "", 1, one("copper_block"), one("honeycomb"));
        routes.add("copper_block", 1, SCRAPE, "", 2, one("waxed_copper_block"), tool("$axe"));
        bag.put("$axe", 1);
        blocks.put("bee_nest#full", BlockPos.ZERO.east());
        var leggings = goal("copper_leggings", 1);
        for (boolean full : List.of(false, true)) {
            for (int have : List.of(0, 1)) {
                bag.put("shears", have);
                var p = planner(false, full);
                var result = p.plan(leggings);
                assertTrue(result.choices().stream().noneMatch(h -> h.action() == SHEAR || h.action() == CRAFT), result::toString);
                assertFalse(p.useful().containsKey("honeycomb"));
                assertFalse(p.useful().containsKey("shears"));
            }
        }
        points.put("waxed_copper_block", List.of(new Point(BlockPos.ZERO.east(), "waxed_copper_block", MINE, "", 1)));
        assertEquals(MINE, planner(false, true).plan(leggings).best().action());
        points.clear();
        bag.put("waxed_copper_block", 1);
        assertEquals("copper_ingot", planner(false, true).plan(leggings).best().product());
    }

    @Test void silkRecipeRequiresTheWholeBookBeforeMakingBlueDye() {
        routes.requires("sculk", "$silk0");
        routes.add(SILK_BOOK, 1, CRAFT, "crafting_table", 0, one("book"), one("cyan_bed"),
                one("granite_wall"), one("oak_button"), one("golden_boots"));
        routes.add("cyan_bed", 1, CRAFT, "", 0, one("cyan_dye"),
                new Input(List.of("yellow_bed", "white_bed"), 1, false));
        routes.add("cyan_dye", 2, CRAFT, "", 0, one("blue_dye"), one("green_dye"));
        routes.add("blue_dye", 1, CRAFT, "", 0, one("lapis_lazuli"));
        var sculk = goal("sculk", 43);
        for (boolean collect : List.of(false, true)) {
            bag.clear();
            bag.putAll(Map.of("crafting_table", 1, "$pick0", 1, "lapis_lazuli", 15,
                    "yellow_bed", 1, "oak_button", 1));
            var partial = planner(collect, false).plan(sculk).best();
            assertEquals("blue_dye", partial.product());
            assertEquals(1, partial.count());
            deferred(planner(collect, true).plan(sculk));
            bag.putAll(Map.of("book", 1, "granite_wall", 1, "green_dye", 1));
            deferred(planner(collect, true).plan(sculk));
            bag.put("golden_boots", 1);
            var ready = planner(collect, true).plan(sculk).best();
            assertEquals("blue_dye", ready.product());
            assertEquals("sculk", ready.target());
            assertEquals(1, ready.count());
        }
    }

    @Test void fullBatchAlsoAppliesToComponentsOfOtherDynamicRecipes() {
        routes.requires("sculk", "$silk0");
        routes.add("experience_bottle", 1, CRAFT, "crafting_table", 0, one("glass_bottle"),
                one("jungle_door"), one("cod_bucket"), one("pufferfish_bucket"));
        routes.add("jungle_door", 3, CRAFT, "crafting_table", 0, of("jungle_planks", 6));
        bag.putAll(Map.of("$pick0", 1, SILK_BOOK, 1, "$silkFee0", 4, "anvil", 1,
                "crafting_table", 1, "jungle_planks", 6));
        var bottle = goal("experience_bottle", 1);
        deferred(planner(false, true).plan(bottle));
        assertEquals("jungle_door", planner(false, false).plan(bottle).best().product());
        bag.putAll(Map.of("glass_bottle", 1, "cod_bucket", 1, "pufferfish_bucket", 1));
        assertEquals("jungle_door", planner(false, true).plan(bottle).best().product());
        var sculk = goal("sculk", 43);
        for (boolean full : List.of(false, true)) {
            var p = planner(false, full);
            var hint = p.plan(sculk).best();
            assertEquals(FIND, hint.action());
            assertEquals("$xp", hint.subject());
            assertFalse(p.useful().containsKey("experience_bottle"));
            assertFalse(p.useful().containsKey("glass_bottle"));
        }
    }

    @Test void threeLogsWaitOrMakeTwelveThenTwentyFourPerPlayer() {
        for (boolean collect : List.of(false, true)) {
            bag.clear();
            bag.putAll(Map.of("oak_log", 3, "$log", 3));
            var waiting = planner(collect, true);
            deferred(waiting.plan(sticks));
            assertNull(waiting.starter());
            assertEquals(3, waiting.useful().get("oak_log"));
            var partial = planner(collect, false);
            var boards = partial.plan(sticks).best();
            assertNull(partial.starter());
            assertEquals("oak_planks", boards.product());
            assertEquals(12, boards.count());
            bag.clear();
            bag.putAll(Map.of("oak_planks", 12, "$planks", 12));
            var next = planner(collect, true);
            deferred(next.plan(sticks));
            assertNull(next.starter());
            var craft = planner(collect, false).plan(sticks).best();
            assertEquals("stick", craft.product());
            assertEquals(24, craft.count());
        }
    }

    @Test void creditFinishedSticksAndRoundUpOncePerLayer() {
        for (int i = 0; i <= 8; ++i) {
            bag.put("oak_log", i);
            for (int n = 0; n < 64; ++n) {
                bag.put("stick", n);
                var plan = planner(true, true).plan(sticks);
                if (8 * i + n < 64) deferred(plan);
                else {
                    assertEquals("oak_planks", plan.best().product());
                    assertEquals(Math.ceilDiv(64 - n, 8) * 4, plan.best().count());
                }
            }
        }
    }

    @Test void combineKindsButNeverCountNearbyWoodAsOwned() {
        bag.putAll(Map.of("oak_log", 3, "spruce_log", 4));
        points.put("spruce_log", List.of(new Point(BlockPos.ZERO, "spruce_log", COLLECT, "", 1)));
        var shortfall = planner(true, true).plan(sticks);
        deferred(shortfall);
        assertEquals(COLLECT, shortfall.best().action());
        assertEquals(1, shortfall.best().count());
        bag.put("spruce_log", 5);
        assertEquals(20, planner(true, true).plan(sticks).best().count());
        bag.remove("spruce_log");
        bag.put("spruce_planks", 20);
        assertEquals(12, planner(true, true).plan(sticks).best().count());
    }

    @Test void materialForAWorkbenchCannotBeSpentTwice() {
        var goal = goal("chest", 4);
        bag.put("oak_log", 8);
        deferred(planner(false, true).plan(goal));
        bag.put("oak_log", 9);
        assertEquals(CRAFT, planner(false, true).plan(goal).best().action());
        bag.put("oak_log", 8);
        blocks.put("crafting_table", BlockPos.ZERO);
        assertEquals(32, planner(false, true).plan(goal).best().count());
    }

    @Test void eachRecipeIngredientMustCoverAllBatches() {
        routes.add("torch", 4, CRAFT, "", 0, one("coal"), one("stick"));
        bag.putAll(Map.of("oak_log", 2, "coal", 15));
        deferred(planner(false, true).plan(goal("torch", 64)));
        bag.put("coal", 16);
        assertEquals(8, planner(false, true).plan(goal("torch", 64)).best().count());
        bag.clear();
        bag.putAll(Map.of("oak_planks", 31, "bamboo", 2));
        deferred(planner(false, true).plan(sticks));
        bag.put("bamboo", 8);
        assertEquals(CRAFT, planner(false, true).plan(sticks).best().action());
    }

    @Test void skipInfeasibleCraftWithoutLosingAnotherCardOrHint() {
        routes.add("bone_meal", 3, CRAFT, "", 0, one("bone"));
        bag.putAll(Map.of("oak_log", 3, "bone", 1));
        var all = planner(true, true);
        deferred(all.plan(sticks));
        assertEquals("bone_meal", all.plan(goal("bone_meal", 3)).best().product());
        var composite = new Goal(2, "", "", List.of(new Target("stick", 64), new Target("bone_meal", 3)), 2);
        var plan = all.plan(composite);
        assertEquals("bone_meal", plan.best().target());
        assertFalse(plan.choices().stream().anyMatch(h -> h.target().equals("stick") && h.action() == CRAFT));
    }

    @Test void aRoundTripThroughTheCutterAndFurnaceDoesNotStartAToolChain() {
        routes.add("lever", 1, CRAFT, "", 0, one("stick"), one("cobblestone"));
        routes.add("cobblestone", 1, CUT, "stonecutter", 0, one("stone"));
        routes.add("stone", 1, COOK, "furnace", 0, one("cobblestone"));
        routes.add("furnace", 1, CRAFT, "crafting_table", 0, of("cobblestone", 8));
        bag.putAll(Map.of("oak_log", 4, "oak_planks", 7, "stick", 1, "cobblestone", 14, "$fuel", 9));
        deferred(planner(false, true).plan(goal("lever", 16)));
        blocks.put("crafting_table", BlockPos.ZERO);
        deferred(planner(false, true).plan(goal("lever", 16)));
        assertEquals("furnace", planner(false, false).plan(goal("stone", 3)).best().product());
    }

    @Test void bottleReturnsAndRepackingCanCompleteTheFinalBatch() {
        routes.add("sugar", 3, CRAFT, "", 0, one("honey_bottle"));
        routes.add("honey_bottle", 4, CRAFT, "crafting_table", 0, one("honey_block"), of("glass_bottle", 4));
        blocks.put("crafting_table", BlockPos.ZERO);
        bag.putAll(Map.of("honey_block", 1, "honey_bottle", 9));
        deferred(planner(true, true).plan(goal("sugar", 40)));
        assertEquals(27, planner(true, true).plan(goal("sugar", 32)).best().count());

        routes.add("pillar", 1, CRAFT, "", 0, of("slab", 2));
        routes.add("slab", 6, CRAFT, "crafting_table", 0, new Input(List.of("block", "pillar"), 3, false));
        bag.clear();
        bag.put("block", 4);
        assertEquals("slab", planner(true, true).plan(goal("pillar", 4)).best().product());
        deferred(planner(true, true).plan(goal("pillar", 5)));
    }
}
