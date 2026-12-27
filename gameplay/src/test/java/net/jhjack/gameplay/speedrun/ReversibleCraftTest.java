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

final class ReversibleCraftTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> nearby = new HashMap<>();

    ReversibleCraftTest() {
        pair("iron_ingot", "iron_nugget", 9);
        pair("iron_block", "iron_ingot", 9);
        routes.add("iron_ingot", 1, COOK, "furnace", 0, one("raw_iron"));
        routes.add("iron_chain", 1, CRAFT, "crafting_table", 0, of("iron_nugget", 2), one("iron_ingot"));
        routes.add("crafter", 1, CRAFT, "crafting_table", 0, of("iron_ingot", 5), one("crafting_table"),
                of("redstone", 2), one("dropper"));
        bag.putAll(Map.of("crafting_table", 1, "redstone", 3, "dropper", 1, "furnace", 1, "$fuel", 1));
    }

    private void pair(String large, String small, int ratio) {
        routes.add(small, ratio, CRAFT, "", 0, one(large));
        routes.add(large, 1, CRAFT, "crafting_table", 0, of(small, ratio));
    }

    private Plan plan(String key, int count, boolean collectFirst) {
        var planner = new RunPlanner(routes, new View(bag, nearby, Map.of(), BlockPos.ZERO), collectFirst);
        return planner.plan(new Goal(4, key, key, List.of(new Target(key, count)), 1));
    }

    private static void expect(Plan plan, Action action, String product, int count) {
        assertNotNull(plan.best(), plan::toString);
        assertEquals(action, plan.best().action(), plan::toString);
        assertEquals(product, plan.best().product(), plan::toString);
        assertEquals(count, plan.best().count(), plan::toString);
    }

    private static void noCraft(Plan plan) {
        assertTrue(plan.choices().stream().noneMatch(h -> h.action() == CRAFT), plan::toString);
    }

    @Test void silkBookWithCrafterKeepsFiveIngotDeficitConsistent() {
        routes.requires("diamond_ore", "$silk2");
        routes.add(SILK_BOOK, 1, CRAFT, "crafting_table", 0, one("book"), one("cherry_pressure_plate"),
                one("crafter"), one("white_wool"), one("blue_stained_glass"));
        routes.add("blue_stained_glass", 8, CRAFT, "crafting_table", 0, of("glass", 8), one("blue_dye"));
        routes.add("glass", 1, COOK, "furnace", 0, one("sand"));
        bag.putAll(Map.of("$pick2", 1, "$silk", 1, "white_wool", 1, "book", 3, "sand", 8, "blue_dye", 1));
        for (boolean collectFirst : List.of(true, false)) {
            for (int ingots = 0; ingots <= 2; ingots++) {
                bag.put("iron_nugget", 18 - 9 * ingots);
                bag.put("iron_ingot", ingots);
                nearby.clear();
                var idle = plan("diamond_ore", 1, collectFirst);
                expect(idle, COOK, "glass", 8);
                noCraft(idle);
                nearby.put("raw_iron", List.of(new Point(BlockPos.ZERO, "iron_ore", MINE, "", 1)));
                var ore = plan("diamond_ore", 1, collectFirst);
                expect(ore, MINE, "raw_iron", 3);
                noCraft(ore);
            }
        }
    }

    @Test void cannotUndoHeldIronEvenWhenReverseCouldFillTheEntireShortfall() {
        for (int ingots = 1; ingots < 5; ingots++) {
            bag.put("iron_ingot", ingots);
            noCraft(plan("crafter", 1, true));
            noCraft(plan("iron_ingot", 5, true));
        }
        bag.put("iron_ingot", 2);
        bag.put("iron_nugget", 20);
        nearby.put("iron_nugget", List.of(new Point(BlockPos.ZERO, "iron_nugget", PICK_UP, "", 64)));
        expect(plan("crafter", 1, true), PICK_UP, "iron_nugget", 7);
    }

    @Test void chainNeedsBothFormsAtTheSameTime() {
        for (int i = 0; i < 2; i++) {
            bag.put("iron_ingot", i);
            bag.put("iron_nugget", 10 - 9 * i);
            noCraft(plan("iron_chain", 1, true));
        }
        bag.put("iron_nugget", 0);
        bag.put("iron_ingot", 2);
        expect(plan("iron_chain", 1, true), CRAFT, "iron_nugget", 9);
        bag.put("iron_ingot", 0);
        bag.put("iron_nugget", 11);
        expect(plan("iron_chain", 1, true), CRAFT, "iron_ingot", 1);
        bag.put("iron_ingot", 1);
        bag.put("iron_nugget", 2);
        expect(plan("iron_chain", 1, true), CRAFT, "iron_chain", 1);
    }

    @Test void legitimatePackingAndUnpackingRemainAvailable() {
        bag.put("iron_block", 1);
        expect(plan("crafter", 1, true), CRAFT, "iron_ingot", 9);
        bag.remove("iron_block");
        bag.put("iron_nugget", 18);
        bag.put("iron_ingot", 3);
        expect(plan("crafter", 1, true), CRAFT, "iron_ingot", 2);
        bag.remove("iron_nugget");
        expect(plan("iron_nugget", 18, true), CRAFT, "iron_nugget", 18);
        bag.put("iron_ingot", 5);
        expect(plan("crafter", 1, true), CRAFT, "crafter", 1);
    }

    @Test void oppositeGoalsWaitForRealProgressAndKeepTheUsefulDirection() {
        routes.add("lantern", 1, CRAFT, "crafting_table", 0, of("iron_nugget", 8), one("torch"));
        routes.add("shield", 1, CRAFT, "crafting_table", 0, of("oak_planks", 6), one("iron_ingot"));
        for (boolean preference : List.of(false, true)) {
            bag.put("iron_ingot", 1);
            bag.remove("iron_nugget");
            bag.remove("torch");
            noCraft(plan("lantern", 1, preference));
            bag.put("torch", 1);
            expect(plan("lantern", 1, preference), CRAFT, "iron_nugget", 9);
            bag.remove("iron_ingot");
            bag.put("iron_nugget", 9);
            noCraft(plan("shield", 1, preference));
            expect(plan("lantern", 1, preference), CRAFT, "lantern", 1);
        }
    }

    @Test void copperNuggetsAlsoSupplyTheTorchInsideALantern() {
        pair("copper_ingot", "copper_nugget", 9);
        routes.add("copper_torch", 4, CRAFT, "crafting_table", 0,
                one("copper_nugget"), one("coal"), one("stick"));
        routes.add("copper_lantern", 1, CRAFT, "crafting_table", 0, of("copper_nugget", 8), one("copper_torch"));
        bag.putAll(Map.of("copper_ingot", 1, "stick", 1, "coal", 1));
        expect(plan("copper_lantern", 1, true), CRAFT, "copper_nugget", 9);
        bag.remove("copper_ingot");
        bag.put("copper_nugget", 9);
        expect(plan("copper_lantern", 1, true), CRAFT, "copper_torch", 4);
    }

    @Test void noAnvilCanStealReservedChainNuggetsEvenAcrossMultipleBatches() {
        routes.add("anvil", 1, CRAFT, "crafting_table", 0, of("iron_block", 3), of("iron_ingot", 4));
        routes.add("oak_hanging_sign", 6, CRAFT, "crafting_table", 0, of("iron_chain", 2), of("stripped_oak_log", 6));
        bag.putAll(Map.of("iron_ingot", 7, "iron_nugget", 9, "iron_block", 4, "stripped_oak_log", 6));
        var shortOnBlocks = plan("anvil", 2, true);
        noCraft(shortOnBlocks);
        var partial = new RunPlanner(routes, new View(bag, nearby, Map.of(), BlockPos.ZERO), true, false);
        expect(partial.plan(new Goal(4, "", "", List.of(new Target("anvil", 2)), 1)), CRAFT, "anvil", 1);
        assertTrue(shortOnBlocks.choices().stream().noneMatch(h -> h.product().equals("iron_ingot")));
        expect(plan("oak_hanging_sign", 1, true), CRAFT, "iron_chain", 2);
        bag.put("iron_block", 6);
        expect(plan("anvil", 2, true), CRAFT, "iron_ingot", 1);
    }

    @Test void noHoneyBlockLoopEvenWithSpareBlocksAndReturnedBottles() {
        routes.add("honey_block", 1, CRAFT, "", 0, of("honey_bottle", 4));
        routes.add("honey_bottle", 4, CRAFT, "crafting_table", 0, one("honey_block"), of("glass_bottle", 4));
        bag.putAll(Map.of("honey_block", 1, "honey_bottle", 4));
        noCraft(plan("honey_bottle", 9, true));
        bag.remove("honey_bottle");
        bag.put("glass_bottle", 4);
        noCraft(plan("honey_bottle", 5, true));
        expect(plan("honey_bottle", 4, true), CRAFT, "honey_bottle", 4);
    }

    @Test void taggedInputsMaySpendFinishedMaterialOnlyWithANetGain() {
        routes.add("purpur_pillar", 1, CRAFT, "", 0, of("purpur_slab", 2));
        routes.add("purpur_slab", 6, CRAFT, "crafting_table", 0,
                new Input(List.of("purpur_block", "purpur_pillar"), 3, false));
        bag.put("purpur_slab", 7);
        noCraft(plan("purpur_slab", 8, true));
        bag.put("purpur_slab", 4);
        bag.put("purpur_pillar", 1);
        expect(plan("purpur_slab", 6, true), CRAFT, "purpur_pillar", 2);
        bag.remove("purpur_slab");
        bag.put("purpur_pillar", 3);
        noCraft(plan("purpur_slab", 8, true));
        bag.put("purpur_pillar", 4);
        expect(plan("purpur_slab", 8, true), CRAFT, "purpur_slab", 6);
        bag.put("purpur_pillar", 3);
        bag.put("purpur_block", 1);
        assertEquals("purpur_block", plan("purpur_pillar", 4, true).best().subject());
    }

    @Test void findUsesOnlyTheDeficitAndSkipsAlreadyCarriedChoices() {
        bag.putAll(Map.of("iron_nugget", 18, "sugar", 27, "quartz", 1));
        var planner = new RunPlanner(routes, new View(bag, nearby, Map.of(), BlockPos.ZERO));
        var first = new Target("quartz", 1);
        assertNull(planner.search(new Goal(1, "", "", List.of(first), 1)));
        assertEquals(5, planner.search(new Goal(1, "", "", List.of(first, new Target("sugar", 32)), 1)).count());
        assertEquals(3, planner.search(new Goal(1, "", "", List.of(new Target("iron_ingot", 5)), 1)).count());
    }

    @Test void otherMaterialsAndRatiosAlsoPreservePartialStock() {
        for (String key : List.of("gold_ingot", "copper_ingot", "redstone", "bone_meal", "coal", "quartz_test")) {
            int ratio = key.equals("quartz_test") ? 4 : 9;
            String large = key + "_packed";
            pair(large, key, ratio);
            bag.put(key, ratio + 2);
            noCraft(plan(large, 2, true));
            nearby.put(key, List.of(new Point(BlockPos.ZERO, key, TAKE, "", 64)));
            expect(plan(large, 2, true), TAKE, key, ratio - 2);
            nearby.clear();
            bag.put(key, ratio * 2);
            expect(plan(large, 2, true), CRAFT, large, 2);
            bag.put(key, 0);
            bag.put(large, 1);
            noCraft(plan(key, ratio * 2, true));
            expect(plan(key, ratio, true), CRAFT, key, ratio);
        }
    }
}
