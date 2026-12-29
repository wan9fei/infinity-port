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

final class RunPlannerTest {
    private final Routes book = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, BlockPos> blocks = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();

    private RunPlanner planner() { return new RunPlanner(book, new View(bag, points, blocks, BlockPos.ZERO)); }
    private static BlockPos pos(int x) { return new BlockPos(x, 0, 0); }
    private void near(String id, int x) {
        points.put(id, List.of(new Point(pos(x), id, COLLECT, "", 1)));
        blocks.put(id, pos(x));
    }
    private Plan route(String target) {
        return planner().plan(new Goal(4, "", target, List.of(new Target(target, 1)), 1));
    }
    private Goal goal(int slot, String item, int count) {
        return new Goal(slot, "", item, List.of(new Target(item, count)), 1);
    }
    private Hint first(String target, Action action, String item) {
        var plan = route(target);
        Hint best = plan.best();
        assertNotNull(best, target);
        assertEquals(action, best.action(), plan::toString);
        assertEquals(item, best.product(), plan::toString);
        return best;
    }

    @Test void noStoneWithEmptyHandsAndNearestLogStartsToolChain() {
        points.put("cobblestone", List.of(new Point(pos(1), "stone", MINE, "$plain0", 1)));
        points.put("$log", List.of(new Point(pos(7), "birch_log", COLLECT, "", 1),
                new Point(pos(-3), "oak_log", COLLECT, "", 1)));
        assertTrue(route("cobblestone").choices().stream().noneMatch(h -> h.action() == MINE));
        assertEquals(pos(-3), planner().starter().pos());
        bag.put("oak_log", 1);
        bag.put("$log", 1);
        assertEquals("oak_planks", planner().starter().product());
        bag.clear();
        bag.put("$planks", 4);
        assertEquals("crafting_table", planner().starter().product());
        bag.put("crafting_table", 1);
        assertEquals("stick", planner().starter().product());
        bag.put("stick", 4);
        assertEquals("wooden_pickaxe", planner().starter().product());
        bag.put("$pick0", 1);
        assertNull(planner().starter());
    }

    @Test void ironToDiamondToDebrisNeedsThreeThenTheNextPick() {
        book.requires("ancient_debris", "$pick3");
        book.add("diamond_pickaxe", 1, CRAFT, "crafting_table", 0, of("diamond", 3), of("stick", 2));
        points.put("diamond", List.of(new Point(pos(-4), "diamond_ore", MINE, "$plain2", 1),
                new Point(pos(2), "deepslate_diamond_ore", MINE, "$plain2", 1)));
        points.put("ancient_debris", List.of(new Point(pos(5), "ancient_debris", MINE, "$pick3", 1)));
        bag.put("$pick2", 1);
        assertTrue(route("ancient_debris").choices().stream().noneMatch(h -> h.action() == MINE));
        bag.put("$plain2", 1);
        var first = first("ancient_debris", MINE, "diamond");
        assertEquals(3, first.count());
        assertEquals(pos(2), first.pos());
        bag.put("diamond", 2);
        assertEquals(1, first("ancient_debris", MINE, "diamond").count());
        bag.put("diamond", 3);
        first("ancient_debris", PREPARE, "diamond_pickaxe");
        bag.put("stick", 2);
        blocks.put("crafting_table", pos(2));
        assertEquals(pos(2), first("ancient_debris", CRAFT, "diamond_pickaxe").pos());
        bag.put("$pick3", 1);
        assertEquals(pos(5), first("ancient_debris", MINE, "ancient_debris").pos());
    }

    @Test void liveSilkMaterialMossCarpetBranchesOnInventory() {
        book.requires("dead_horn_coral_fan", "$silk0");
        book.add(SILK_BOOK, 1, CRAFT, "", 0, one("book"), one("moss_carpet"));
        book.add("moss_carpet", 3, CRAFT, "", 0, of("moss_block", 2));
        book.add("moss_carpet", 1, GROW, "", 2, one("moss_block"), one("bone_meal"));
        book.add("bone_meal", 3, CRAFT, "", 0, one("bone"));
        book.add("bone_meal", 9, CRAFT, "", 0, one("bone_block"));
        near("moss_block", 3);
        first("dead_horn_coral_fan", COLLECT, "moss_block");
        for (String key : List.of("bone", "bone_block")) {
            bag.put(key, 1);
            assertEquals(key, first("dead_horn_coral_fan", CRAFT, "bone_meal").subject());
            bag.clear();
        }
        bag.put("bone_meal", 1);
        assertEquals(pos(3), first("dead_horn_coral_fan", GROW, "moss_carpet").pos());
        bag.put("moss_carpet", 1);
        bag.put("book", 1);
        first("dead_horn_coral_fan", CRAFT, SILK_BOOK);
        bag.put(SILK_BOOK, 1);
        bag.put("$pick0", 1);
        bag.put("$xp", 8);
        bag.put("$silkFee0", 4);
        blocks.put("anvil", pos(4));
        first("dead_horn_coral_fan", ENCHANT, SILK);
    }

    @Test void dyePathUsesFiveMoreWoolInEitherRecipeOrder() {
        for (boolean dyeFirst : List.of(true, false)) {
            Routes r = new Routes();
            var stairs = new Rule("lime_wool_stairs", 4, CRAFT, List.of(of("lime_wool", 6)), "crafting_table", 0);
            var dye = new Rule("lime_wool_stairs", 1, CRAFT, List.of(one("lime_dye"),
                    new Input(List.of("blue_wool_stairs","orange_wool_stairs"),1,false)), "", 0);
            r.add(dyeFirst ? dye : stairs);
            r.add(dyeFirst ? stairs : dye);
            r.add("blue_wool_stairs", 4, CRAFT, "crafting_table", 0, of("blue_wool", 6));
            r.add("lime_wool", 1, CRAFT, "", 0, one("lime_dye"),
                    new Input(List.of("orange_wool", "blue_wool", "pink_wool"), 1, false));
            bag.put("orange_wool", 1);
            bag.put("bone_block", 1);
            near("blue_wool", 2);
            var best = new RunPlanner(r, new View(bag, points, blocks, BlockPos.ZERO))
                    .plan(new Goal(1, "", "", List.of(new Target("lime_wool_stairs", 1)), 1)).best();
            assertEquals("blue_wool", best.product());
            assertEquals(5, best.count());
        }
    }

    private void dyeAndStairAlternatives() {
        book.add("lime_wool_stairs", 1, CRAFT, "", 0, one("lime_dye"),
                new Input(List.of("gray_wool_stairs", "blue_wool_stairs", "orange_wool_stairs"), 1, false));
        for (String colour : List.of("lime", "gray", "blue", "orange"))
            book.add(colour + "_wool_stairs", 4, CRAFT, "crafting_table", 0, of(colour + "_wool", 6));
        book.add("lime_wool", 1, CRAFT, "", 0, one("lime_dye"),
                new Input(List.of("gray_wool", "blue_wool", "orange_wool"), 1, false));
        book.add("lime_dye", 2, CRAFT, "", 0, one("white_dye"), one("green_dye"));
        book.add("lime_dye", 1, COOK, "furnace", 0, one("sea_pickle"));
        book.add("green_dye", 1, COOK, "furnace", 0, one("cactus"));
        book.add("white_dye", 1, CRAFT, "", 0, one("bone_meal"));
        bag.putAll(Map.of("crafting_table", 1, "furnace", 1, "$fuel", 1));
        near("gray_wool", 18);
    }

    @Test void fullMixedWoolBatchStopsAskingForAnotherSixOfAThirdColour() {
        dyeAndStairAlternatives();
        bag.put("orange_wool", 1);
        near("blue_wool", 3);
        assertEquals(5, first("lime_wool_stairs", COLLECT, "blue_wool").count());
        bag.put("blue_wool", 5);
        near("cactus", 2);
        first("lime_wool_stairs", COLLECT, "cactus");
        bag.put("bone_meal", 8);
        assertTrue(route("lime_wool_stairs").choices().stream().noneMatch(h ->
                h.action() == COLLECT && h.product().endsWith("_wool")));
        bag.put("lime_dye", 2);
        near("sea_pickle", 4);
        // Two smelts plus a quick dye mix beat four smelts. Both routes
        // must still credit the full mixed batch of six wool.
        assertEquals(2, first("lime_wool_stairs", COLLECT, "cactus").count());
        assertTrue(route("lime_wool_stairs").choices().stream().anyMatch(h ->
                h.action() == COLLECT && h.product().equals("sea_pickle") && h.count() == 4));
        assertFalse(route("lime_wool_stairs").choices().stream().anyMatch(h ->
                h.action() == COLLECT && h.product().endsWith("_wool")));
        bag.put("lime_dye", 6);
        assertEquals(6, first("lime_wool_stairs", CRAFT, "lime_wool").count());
    }

    @Test void finishedStairsAndAlreadyCraftableVariantsRemainUseful() {
        dyeAndStairAlternatives();
        bag.put("lime_dye", 1);
        bag.put("blue_wool", 6);
        assertTrue(route("lime_wool_stairs").choices().stream().anyMatch(h ->
                h.action() == CRAFT && h.product().equals("blue_wool_stairs")));
        near("orange_wool_stairs", 2);
        first("lime_wool_stairs", COLLECT, "orange_wool_stairs");
        assertFalse(route("lime_wool_stairs").choices().stream().anyMatch(h -> h.product().equals("gray_wool")));
        bag.put("orange_wool_stairs", 1);
        first("lime_wool_stairs", CRAFT, "lime_wool_stairs");
    }

    @Test void doNotDyeWoolGreenWhileMakingLimeDye() {
        book.add("lime_wool_stairs", 4, CRAFT, "crafting_table", 0, of("lime_wool", 6));
        book.add("lime_wool", 1, CRAFT, "", 0, one("lime_dye"),
                new Input(List.of("blue_wool","green_wool","orange_wool"),1,false));
        book.add("green_wool", 1, CRAFT, "", 0, one("green_dye"),
                new Input(List.of("blue_wool","lime_wool","orange_wool"),1,false));
        book.add("lime_dye", 2, CRAFT, "", 0, one("white_dye"), one("green_dye"));
        book.add("white_dye", 1, CRAFT, "", 0, one("bone_meal"));
        book.add("bone_meal", 9, CRAFT, "", 0, one("bone_block"));
        book.add("lime_dye", 1, COOK, "furnace", 0, one("sea_pickle"));
        bag.putAll(Map.of("blue_wool",5,"orange_wool",1,"green_dye",1,"bone_block",1));
        // Only two of six dyes and no table: defer the intermediate conversion.
        assertTrue(route("lime_wool_stairs").choices().stream().noneMatch(h -> h.action() == CRAFT));
        var partial = new RunPlanner(book, new View(bag, points, blocks, BlockPos.ZERO), true, false);
        assertEquals("bone_meal", partial.plan(goal(4, "lime_wool_stairs", 1)).best().product());
        assertFalse(route("lime_wool_stairs").choices().stream().anyMatch(h -> h.product().equals("green_wool")));
        bag.remove("green_dye");
        bag.put("lime_dye",2);
        near("sea_pickle",3);
        assertEquals(4, first("lime_wool_stairs", COLLECT, "sea_pickle").count());
        bag.putAll(Map.of("sea_pickle",4,"furnace",1,"$fuel",1));
        first("lime_wool_stairs", COOK, "lime_dye");
        bag.put("lime_dye",6);
        blocks.put("crafting_table", pos(1));
        assertEquals(6, first("lime_wool_stairs", CRAFT, "lime_wool").count());
    }

    @Test void collectCactusOrPickleThenSmeltOnlyWithFuelAndStation() {
        book.add("lime_dye", 1, COOK, "furnace", 0, one("sea_pickle"));
        book.add("lime_dye", 2, CRAFT, "", 0, one("green_dye"), one("white_dye"));
        book.add("green_dye", 1, COOK, "furnace", 0, one("cactus"));
        for (String plant : List.of("cactus", "sea_pickle")) {
            near(plant, 2);
            first("lime_dye", COLLECT, plant);
            bag.put(plant, 1);
            String dye = plant.equals("cactus") ? "green_dye" : "lime_dye";
            first("lime_dye", PREPARE, dye);
            bag.put("$fuel", 1);
            bag.put("furnace", 1);
            first("lime_dye", COOK, dye);
            bag.clear();
            points.clear();
            blocks.clear();
        }
    }

    @Test void closestDirectChildBeatsExpensiveCraftAndRemoteChild() {
        near("oak_log", 2);
        near("pumpkin", 8);
        bag.put("stick", 3);
        book.add("expensive", 1, CRAFT, "", 0, one("stick"));
        var best = planner().plan(new Goal(9, "", "chest", List.of(new Target("pumpkin", 1),
                new Target("expensive", 1), new Target("oak_log", 1)), 1)).best();
        assertEquals("oak_log", best.subject());
        assertEquals(9, best.slot());
    }

    @Test void partialBatchDoesNotOverstateAvailableResult() {
        bag.put("oak_log", 1);
        book.add("oak_planks", 4, CRAFT, "", 0, one("oak_log"));
        var target = goal(1, "oak_planks", 16);
        assertNull(planner().plan(target).best());
        var partial = new RunPlanner(book, new View(bag, points, blocks, BlockPos.ZERO), true, false);
        var best = partial.plan(target).best();
        assertEquals(4, best.count());
        assertEquals(CRAFT, best.action());
    }

    @Test void followOwnFurnaceWithoutCountingUncollectedDyeAsInventory() {
        book.add("lime_dye", 1, COOK, "furnace", 0, one("sea_pickle"));
        near("sea_pickle", 3);
        var cooking = new Point(pos(8), "furnace", SMELTING, "", 4);
        points.put("lime_dye", List.of(cooking));
        assertEquals(pos(8), first("lime_dye", SMELTING, "lime_dye").pos());
        var goal = new Goal(4, "", "", List.of(new Target("lime_dye", 6)), 1);
        var more = planner().plan(goal).best();
        assertEquals("sea_pickle", more.product());
        assertEquals(2, more.count());
        bag.put("$fuel", 1);
        points.put("lime_dye", List.of(new Point(pos(8), "furnace", REFUEL, "", 4)));
        first("lime_dye", REFUEL, "lime_dye");
        points.put("lime_dye", List.of(cooking, new Point(pos(8), "furnace", TAKE, "", 2)));
        assertEquals(2, planner().plan(goal).best().count());
        first("lime_dye", TAKE, "lime_dye");
        assertFalse(bag.containsKey("lime_dye"));
    }

    @Test void multipleDropsAndUnlocatedTerrain() {
        var clue = new Material("redstone_ore", "$plain2");
        var snapshot = new View(bag, points, blocks, BlockPos.ZERO, Map.of("redstone", List.of(clue)));
        var goal = new Goal(1, "", "", List.of(new Target("redstone", 12)), 1);
        assertNull(new RunPlanner(book, snapshot).plan(goal).best());
        bag.put("$plain2", 1);
        var noPosition = new RunPlanner(book, snapshot).plan(goal).best();
        assertEquals(EXPLORE, noPosition.action());
        assertNull(noPosition.pos());
        points.put("redstone", List.of(new Point(pos(2), "redstone_ore", MINE, "$plain2", 4)));
        var hit = new RunPlanner(book, snapshot).plan(goal).best();
        assertEquals(3, hit.count());
        assertEquals(MINE, hit.action());
        bag.put("redstone", 5);
        assertEquals(2, new RunPlanner(book, snapshot).plan(goal).best().count());
    }

    @Test void progressRequiresBrewingEvenIfRunnerAlreadyHasThePotion() {
        book.activity("brew", new Activity(List.of(), List.of(), "potion#strength"));
        book.add("potion#strength", 1, BREW, "brewing_stand", 5,
                one("potion#awkward"), one("blaze_powder"), tool("blaze_powder"));
        String progress = "^infinity_bingo:bac/brew";
        bag.putAll(Map.of("potion#strength", 1, "potion#awkward", 1, "blaze_powder", 1));
        blocks.put("brewing_stand", pos(5));
        first(progress, PREPARE, "potion#strength");
        bag.put("blaze_powder", 2);
        assertEquals(pos(5), first(progress, BREW, "potion#strength").pos());
    }

    @Test void pinnedChildCanOverrideCloserSiblingAndExpiresOnCredit() {
        near("oak_log", 1);
        near("pumpkin", 6);
        var a = new Target("oak_log", 1);
        var b = new Target("pumpkin", 1);
        var goal = new Goal(12, "pair", "chest", List.of(a, b), 2);
        assertEquals("oak_log", planner().plan(goal).best().target());
        assertEquals("pumpkin", planner().plan(goal.child("pumpkin")).best().target());
        var pending = new Goal(12, "pair", "chest", List.of(a), 1);
        assertSame(pending, pending.child("pumpkin"));
        assertSame(goal, goal.child("not_a_member"));
        assertSame(goal, goal.child(""));
    }

    @Test void restrictSelectionToTheServerSnapshot() {
        var t = new SpeedWire.Tile(4, "", "chest", 2, List.of(), List.of(
                new SpeedWire.Need("oak_log", 1, 0), new SpeedWire.Need("pumpkin", 1, 0)));
        assertTrue(SpeedWire.Pick.valid(t, -1));
        assertTrue(SpeedWire.Pick.valid(t, SpeedWire.Pick.need(0)));
        assertTrue(SpeedWire.Pick.valid(t, SpeedWire.Pick.need(1)));
        assertFalse(SpeedWire.Pick.valid(t, SpeedWire.Pick.need(2)));
        assertFalse(SpeedWire.Pick.valid(t, 0));
        assertFalse(SpeedWire.Pick.valid(t, Integer.MIN_VALUE));
        assertFalse(SpeedWire.Pick.valid(t, Integer.MAX_VALUE));
    }

    @Test void directDyeDoesNotDemandTheGoldAndSilkBookForUpgradingTheSameFlower() {
        book.add("yellow_dye", 1, CRAFT, "", 0, one("dandelion"));
        book.add("yellow_dye", 1, CRAFT, "", 0, one("golden_dandelion"));
        book.add("golden_dandelion", 1, CRAFT, "crafting_table", 0, of("gold_nugget", 8), one("dandelion"));
        near("gold_nugget", 2);
        assertNull(route("yellow_dye").best());
        // The flower itself remains a legitimate goal, and existing upgraded flowers can be used.
        first("golden_dandelion", COLLECT, "gold_nugget");
        near("golden_dandelion", 4);
        first("yellow_dye", COLLECT, "golden_dandelion");
        points.clear();
        bag.put("golden_dandelion", 1);
        first("yellow_dye", CRAFT, "yellow_dye");
    }

    @Test void avoidMakingBoneMealForDuplicatingAFlowerThatIsStillMissing() {
        book.add("yellow_dye", 2, CRAFT, "", 0, one("sunflower"));
        book.add("sunflower", 1, GROW, "", 3, tool("sunflower"), one("bone_meal"));
        book.add("bone_meal", 3, CRAFT, "", 0, one("bone"));
        bag.put("bone",1);
        assertNull(route("yellow_dye").best());
        blocks.put("sunflower",pos(3));
        first("yellow_dye", CRAFT, "bone_meal");
    }

    @Test void noSilkBookDetourToSmeltAnIngotFromRawOre() {
        book.add("gold_ingot", 1, COOK, "furnace", 0, one("gold_ore"));
        book.add("gold_ingot", 1, COOK, "furnace", 0, one("raw_gold"));
        book.add(SILK_BOOK, 1, CRAFT, "", 0, one("book"));
        book.add("book", 1, CRAFT, "", 0, one("leather"),of("paper",3));
        book.requires("gold_ore", "$silk2");
        points.put("leather", List.of(new Point(pos(2), "!cow", HUNT, "", 1)));
        assertNull(route("gold_ingot").best());
        first("gold_ore", HUNT, "leather");
        bag.putAll(Map.of("gold_ore",1, "furnace",1,"$fuel",1));
        first("gold_ingot", COOK, "gold_ingot");
    }

    @Test void lapisOreForBlueDyeDoesNotSendPlayerHuntingCows() {
        book.add("blue_dye", 1, CRAFT, "", 0, one("lapis_lazuli"));
        book.add("lapis_lazuli", 1, COOK, "furnace", 0, one("lapis_ore"));
        book.add(SILK_BOOK, 1, CRAFT, "", 0, one("book"));
        book.add("book", 1, CRAFT, "", 0, one("leather"),of("paper",3));
        book.requires("lapis_ore", "$silk1");
        points.put("leather", List.of(new Point(pos(2), "!cow", HUNT, "", 1)));
        points.put("lapis_ore", List.of(new Point(pos(4), "lapis_ore", MINE, "$silk1", 1)));
        points.put("lapis_lazuli", List.of(new Point(pos(4), "lapis_ore", MINE, "$plain1", 4)));
        assertNull(route("blue_dye").best());
        first("lapis_ore", HUNT, "leather");
        bag.put("$plain1", 1);
        first("blue_dye", MINE, "lapis_lazuli");
    }

    @Test void onlyPrepareAnIntermediateMiningToolWithEvidenceForItsBlock() {
        book.add("part", 1, CRAFT, "", 0, one("material"));
        book.requires("material", "$pick3");
        book.add("diamond_pickaxe", 1, CRAFT, "crafting_table", 0, of("diamond",3), of("stick",2));
        near("diamond", 2);
        assertNull(route("part").best());
        points.put("material", List.of(new Point(pos(3), "material", MINE, "$pick3", 1)));
        first("part", COLLECT, "diamond");
    }

    @Test void noManufacturingEquipmentForRecyclingNuggets() {
        book.recipe("iron_nugget", 1, COOK, "furnace", List.of(List.of("iron_pickaxe","iron_shovel")));
        book.add("iron_shovel", 1, CRAFT, "crafting_table", 0, one("iron_ingot"),of("stick",2));
        near("stick",1);
        assertNull(route("iron_nugget").best());
        bag.putAll(Map.of("iron_shovel",1, "$fuel",1, "furnace",1));
        first("iron_nugget", COOK, "iron_nugget");
    }

    @Test void keepMoreEfficientMultiYieldAlternatives() {
        book.add("out", 1, CRAFT, "", 0, one("raw"));
        book.add("out", 3, CRAFT, "", 0, one("upgraded"));
        book.add("upgraded", 1, CRAFT, "crafting_table", 0, one("raw"),one("additive"));
        near("additive",1);
        first("out", COLLECT, "additive");
    }

    @Test void cyclesAndHugeIngredientListsHaveHardBounds() {
        book.add("a", 1, CRAFT, "", 0, of("b", 2));
        book.add("b", 1, CRAFT, "", 0, of("a", 3));
        assertEquals(2, route("a").visits());
        for (int i = 0; i < 1000; i++) {
            book.add("deep", 1, CRAFT, "", 0, one("input" + i));
            book.add("input" + i, 1, CRAFT, "", 0, one("deep"));
        }
        assertTrue(route("deep").visits() <= MAX_VISITS);
        for (int i = 0; i < 100; i++) book.add("level" + i, 1, CRAFT, "", 0, one("level" + (i+1)));
        near("level25", 1);
        assertNull(route("level0").best());
    }

    // Actual 26.3 recipes. A stonecutter accepts any of the three source blocks.
    private Goal blackstoneStairs() {
        String stairs = "polished_blackstone_brick_stairs", bricks = "polished_blackstone_bricks";
        book.add(stairs, 4, CRAFT, "crafting_table", 0, of(bricks, 6));
        book.add(bricks, 4, CRAFT, "", 0, of("polished_blackstone", 4));
        book.add("polished_blackstone", 4, CRAFT, "", 0, of("blackstone", 4));
        for (String source : List.of("blackstone", "polished_blackstone", bricks))
            book.add(stairs, 1, CUT, "stonecutter", 0, one(source));
        for (String source : List.of("blackstone", "polished_blackstone"))
            book.add(bricks, 1, CUT, "stonecutter", 0, one(source));
        book.add("polished_blackstone", 1, CUT, "stonecutter", 0, one("blackstone"));
        bag.put("$pick0", 1);
        bag.put("crafting_table", 1);
        points.put("blackstone", List.of(new Point(pos(1), "blackstone", MINE, "$pick0", 1)));
        return goal(3, stairs, 62);
    }

    @Test void workbenchCreditsAllIntermediateBlackstoneAndRoundsAtEachStep() {
        var goal = blackstoneStairs();
        bag.put("polished_blackstone", 64);
        var planner = planner();
        var result = planner.plan(goal);
        assertEquals(MINE, result.best().action(), result::toString);
        assertEquals(32, result.best().count(), result::toString);
        assertEquals(32, planner.useful().get("blackstone"));
        assertEquals(96, planner.useful().get("polished_blackstone"));
        bag.put("polished_blackstone_bricks", 8);
        bag.put("blackstone", 5);
        assertEquals(19, planner().plan(goal).best().count());
        bag.put(goal.icon(), 2);
        // 60 stairs take 90 bricks. 8 bricks + 64 polished leaves 18 more,
        // rounded up to 5 batches, minus 5 raw blocks.
        assertEquals(15, planner().plan(goal).best().count());
        bag.put("blackstone", 20);
        assertTrue(planner().plan(goal).choices().stream().noneMatch(h -> h.action() == MINE));
    }

    @Test void cutterUsesExistingPolishedAndMixedStockWithoutDuplicatingInputs() {
        var goal = blackstoneStairs();
        blocks.put("stonecutter", pos(2));
        bag.put("polished_blackstone", 64);
        var all = planner().plan(goal);
        assertEquals(CUT, all.best().action());
        assertEquals("polished_blackstone", all.best().subject());
        assertEquals(62, all.best().count());
        bag.put("polished_blackstone", 32);
        bag.put("polished_blackstone_bricks", 16);
        assertEquals(14, planner().plan(goal).best().count());
        bag.put("blackstone", 14);
        var split = planner();
        var plan = split.plan(goal);
        assertEquals(CUT, plan.best().action());
        assertEquals(32, plan.best().count());
        assertTrue(plan.choices().stream().noneMatch(h -> h.action() == MINE));
        assertEquals(14, split.useful().get("blackstone"));
        assertEquals(16, split.useful().get("polished_blackstone_bricks"));
    }

    @Test void craftCutterWhenItAvoidsExtraMiningAndCanBeMadeNow() {
        var goal = blackstoneStairs();
        book.add("stonecutter", 1, CRAFT, "crafting_table", 0, one("iron_ingot"), of("stone", 3));
        bag.putAll(Map.of("polished_blackstone", 64, "iron_ingot", 1, "stone", 3));
        var planner = planner();
        var plan = planner.plan(goal);
        assertEquals(CRAFT, plan.best().action());
        assertEquals("stonecutter", plan.best().product());
        assertTrue(plan.choices().stream().noneMatch(h -> h.action() == MINE));
        assertEquals(62, planner.useful().get("polished_blackstone"));
        assertEquals(3, planner.useful().get("stone"));
        bag.remove("iron_ingot");
        assertEquals(32, planner().plan(goal).best().count());
    }

    @Test void findMissingCopperBeforeSmeltingBeaconGlass() {
        book.add("beacon", 1, CRAFT, "crafting_table", 0, of("glass",5), of("obsidian",3), one("nether_star"));
        book.add("glass", 1, COOK, "furnace", 0, one("sand"));
        book.add("copper_pickaxe", 1, CRAFT, "crafting_table", 0, of("copper_ingot",3), of("stick",2));
        book.add("copper_hoe", 1, CRAFT, "crafting_table", 0, of("copper_ingot",2), of("stick",2));
        book.add("copper_ingot", 9, CRAFT, "", 0, one("copper_block"));
        book.add("copper_block", 1, CRAFT, "crafting_table", 0, of("copper_ingot",9));
        points.put("copper_block", List.of(new Point(pos(9), "copper_block", MINE, "$pick1", 1)));
        bag.putAll(Map.of("furnace",1,"crafting_table",1,"$fuel",1,"sand",5,"stick",4,"$pick1",1));
        var planner = planner();
        var glass = planner.plan(goal(2, "beacon", 1)).best();
        assertEquals(COOK, glass.action());
        for (String tool : List.of("copper_pickaxe", "copper_hoe")) {
            var next = planner.plan(goal(tool.endsWith("hoe") ? 4 : 3, tool, 1)).best();
            assertEquals(MINE, next.action());
            assertEquals("copper_block", next.product());
            assertEquals(1, next.count());
            assertTrue(planner.order().compare(next, glass) < 0);
        }
        assertEquals(5, planner.useful().get("copper_ingot"));
        assertEquals(1, planner.useful().get("copper_block"));
        assertEquals(4, planner.useful().get("stick"));
        bag.put("copper_block", 1);
        var later = planner();
        var unpack = later.plan(goal(3, "copper_pickaxe", 1)).best();
        assertEquals(CRAFT, unpack.action());
        assertEquals("copper_ingot", unpack.product());
        assertTrue(later.order().compare(unpack, glass) < 0);
    }

    @Test void compactSourceBeatsCookingEvenForSameIngot() {
        book.add("copper_ingot", 1, COOK, "furnace", 0, one("raw_copper"));
        book.add("copper_ingot", 9, CRAFT, "", 0, one("copper_block"));
        bag.putAll(Map.of("raw_copper",3,"furnace",1,"$fuel",1,"$pick1",1));
        points.put("copper_block", List.of(new Point(pos(4), "copper_block", MINE, "$pick1", 1)));
        var goal = goal(8, "copper_ingot", 3);
        assertEquals("copper_block", planner().plan(goal).best().subject());
        points.clear();
        assertEquals(COOK, planner().plan(goal).best().action());
    }

    @Test void closerTopUpBeatsFreshIngredientsAndReadyCookStillBeatsSpeculation() {
        bag.put("blue_wool", 2);
        near("blue_wool", 1);
        near("moss_block", 6);
        book.add("glass", 1, COOK, "furnace", 0, one("sand"));
        bag.putAll(Map.of("sand",1, "furnace",1, "$fuel",1));
        var plan = planner().plan(new Goal(8, "", "", List.of(new Target("blue_wool", 3),
                new Target("moss_block", 1), new Target("glass", 1)), 1));
        assertEquals(List.of("blue_wool","moss_block","glass"), plan.choices().stream().map(Hint::product).toList());
        assertTrue(planner().order().compare(plan.choices().getLast(),
                new Hint(3,"ore",FIND,"ore","ore",1,"",null,300,1)) < 0);
    }

    @Test void usefulMaterialsIncludePickAndDyeableWoolButRespectColourTotals() {
        book.add("magenta_wool_stairs", 4, CRAFT,"crafting_table",0,of("magenta_wool",6));
        book.add("magenta_wool",1,CRAFT,"",0,one("magenta_dye"),
                new Input(List.of("blue_wool","white_wool","pink_wool"),1,false));
        book.harvestedWith("diamond", "$plain2");
        bag.putAll(Map.of("white_wool",1,"blue_wool",4,"iron_pickaxe",1,"$plain2",1,"$pick2",1));
        var p = planner();
        p.plan(goal(1,"diamond",2));
        p.plan(goal(2,"magenta_wool_stairs",1));
        var needs = p.useful();
        assertEquals(1, needs.get("$plain2"));
        assertEquals(2, needs.get("diamond"));
        assertEquals(2, needs.get("white_wool"));
        assertEquals(5, needs.get("blue_wool"));
        assertEquals(1, needs.get("pink_wool"));
        assertEquals(6, needs.get("magenta_dye"));
        p.plan(goal(4,"magenta_wool_stairs",4));
        var combined = p.useful();
        assertEquals(8, combined.get("white_wool"));
        assertEquals(11, combined.get("blue_wool"));
        assertEquals(7, combined.get("pink_wool"));
        bag.put("blue_wool",5);
        var complete = planner();
        complete.plan(goal(2,"magenta_wool_stairs",1));
        assertEquals(1, complete.useful().get("white_wool"));
        assertEquals(5, complete.useful().get("blue_wool"));
        assertFalse(complete.useful().containsKey("pink_wool"));
        assertFalse(complete.useful().containsKey("$plain2"));
        bag.put("magenta_wool",6);
        var supplied = planner();
        supplied.plan(goal(2,"magenta_wool_stairs",1));
        assertFalse(supplied.useful().containsKey("white_wool"));
        assertFalse(supplied.useful().containsKey("magenta_dye"));
    }
}
