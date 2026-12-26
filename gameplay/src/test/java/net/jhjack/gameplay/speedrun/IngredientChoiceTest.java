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

final class IngredientChoiceTest {
    private final Routes recipes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();

    IngredientChoiceTest() {
        recipes.add("stick", 4, CRAFT, "", 0, new Input(List.of("oak_planks", "spruce_planks"), 2, false));
        recipes.add("stick", 1, CRAFT, "", 0, of("bamboo", 2));
        for (String wood : List.of("oak", "spruce")) {
            recipes.add(wood + "_planks", 4, CRAFT, "", 0,
                    new Input(List.of(wood + "_wood", wood + "_log", "stripped_" + wood + "_log"), 1, false));
            recipes.add(wood + "_wood", 3, CRAFT, "crafting_table", 0, of(wood + "_log", 4));
        }
        recipes.add("oak_door", 3, CRAFT, "crafting_table", 0, of("oak_planks", 6));
    }

    private RunPlanner planner(boolean collect) {
        return new RunPlanner(recipes, new View(bag, Map.of(), Map.of("crafting_table", BlockPos.ZERO), BlockPos.ZERO), collect);
    }

    private static Goal goal(int slot, String key, int count) {
        return new Goal(slot, "", key, List.of(new Target(key, count)), 1);
    }

    @Test void oneSufficientPathIsAlsoTheOnlyChestThreshold() {
        bag.putAll(Map.of("spruce_log", 8, "oak_log", 3));
        for (boolean collect : List.of(true, false)) {
            var planner = planner(collect);
            var plan = planner.plan(goal(1, "stick", 64));
            assertEquals("spruce_log", plan.best().subject());
            assertEquals(32, plan.best().count());
            assertEquals(Map.of("stick", 64, "spruce_log", 8), planner.useful());
            assertEquals(planner.useful(), planner.useful());
        }
    }

    @Test void singleKindBeatsSeveralSubstitutesAndPartialBamboo() {
        bag.putAll(Map.of("spruce_log", 8, "oak_log", 6, "oak_wood", 4, "bamboo", 2, "oak_planks", 16));
        var planner = planner(false);
        var plan = planner.plan(goal(1, "stick", 64));
        assertEquals("spruce_log", plan.best().subject());
        assertEquals(32, plan.best().count());
        assertEquals(Map.of("stick", 64, "spruce_log", 8), planner.useful());
    }

    @Test void mixedLogsMakeExactlyTheBoardsNeededWithoutCraftingWood() {
        for (int spruce = 1; spruce < 8; spruce++) {
            bag.clear();
            bag.put("spruce_log", spruce);
            bag.put("oak_log", 8 - spruce);
            for (int step = 0; step < 3; step++) {
                var planner = planner(true);
                var hint = planner.plan(goal(1, "stick", 64)).best();
                assertEquals(CRAFT, hint.action());
                if (step == 0) {
                    assertEquals(spruce, planner.useful().get("spruce_log"));
                    assertEquals(8 - spruce, planner.useful().get("oak_log"));
                }
                if (step < 2) {
                    assertTrue(hint.product().endsWith("_planks"), hint::toString);
                    assertEquals(4 * bag.remove(hint.subject()), hint.count());
                    bag.put(hint.product(), hint.count());
                } else {
                    assertEquals("stick", hint.product());
                    assertEquals(64, hint.count());
                }
            }
        }
    }

    @Test void specificWoodIsReservedBeforeFlexibleSlotsInEitherOrder() {
        bag.putAll(Map.of("oak_log", 8, "spruce_log", 8));
        for (boolean reversed : List.of(false, true)) {
            var planner = planner(true);
            var door = goal(1, "oak_door", 6);
            var sticks = goal(2, "stick", 64);
            planner.plan(reversed ? door : sticks);
            planner.plan(reversed ? sticks : door);
            assertEquals(3, planner.useful().get("oak_log"));
            assertEquals(8, planner.useful().get("spruce_log"));
        }
    }

    @Test void onlyMissingSharedSuppliesNeedASecondSource() {
        bag.putAll(Map.of("spruce_log", 8, "oak_log", 3));
        var planner = planner(true);
        planner.plan(goal(1, "stick", 64));
        planner.plan(goal(2, "stick", 24));
        assertEquals(Map.of("stick", 88, "spruce_log", 8, "oak_log", 3), planner.useful());
        bag.put("stick", 56);
        var stocked = planner(true);
        stocked.plan(goal(1, "stick", 64));
        stocked.plan(goal(2, "stick", 24));
        assertEquals(Map.of("stick", 88, "spruce_log", 4), stocked.useful());
    }

    @Test void aSmeltDoesNotMarkButtonsAndFinishedIngredientsRemainIndependent() {
        recipes.add("glass", 1, COOK, "furnace", 0, new Input(List.of("red_sand", "sand"), 1, false));
        recipes.add("red_stained_glass", 8, CRAFT, "crafting_table", 0, of("glass", 8), one("red_dye"));
        bag.putAll(Map.of("sand", 8, "red_sand", 2, "spruce_button", 1, "red_dye", 1, "furnace", 1,
                "coal", 4, "$fuel", 5));
        var planner = planner(true);
        planner.plan(goal(1, "red_stained_glass", 1));
        var items = planner.useful();
        assertEquals(8, items.get("sand"));
        assertTrue(items.containsKey("coal"));
        assertFalse(items.containsKey("red_sand") || items.containsKey("$fuel") || items.containsKey("spruce_button"));
        planner.plan(goal(2, "spruce_button", 1));
        assertEquals(1, planner.useful().get("spruce_button"));
    }

    @Test void sharedIngotShortagePrefersUnpackingBeforeSmelting() {
        recipes.add("iron_pickaxe", 1, CRAFT, "crafting_table", 0, of("iron_ingot", 3), of("stick", 2));
        recipes.add("iron_axe", 1, CRAFT, "crafting_table", 0, of("iron_ingot", 3), of("stick", 2));
        recipes.add("iron_ingot", 1, COOK, "blast_furnace", 0, one("raw_iron"));
        recipes.add("iron_ingot", 1, COOK, "furnace", 0, one("raw_iron"));
        recipes.add("iron_ingot", 9, CRAFT, "", 0, one("iron_block"));
        recipes.add("iron_block", 1, CRAFT, "crafting_table", 0, of("iron_ingot", 9));
        bag.putAll(Map.of("iron_ingot", 3, "stick", 4, "iron_block", 1, "raw_iron", 3, "furnace", 1));
        var planner = planner(true);
        planner.plan(goal(1, "iron_pickaxe", 1));
        planner.plan(goal(2, "iron_axe", 1));
        var needs = planner.useful();
        assertEquals(1, needs.get("iron_block"));
        assertFalse(needs.containsKey("blast_furnace") || needs.containsKey("raw_iron"));
    }

    @Test void completeRecipesWithDifferentInputsFollowTheActualHint() {
        recipes.add("light_blue_dye", 1, CRAFT, "", 0, one("blue_orchid"));
        recipes.add("light_blue_dye", 2, CRAFT, "", 0, one("blue_dye"), one("white_dye"));
        bag.putAll(Map.of("blue_orchid", 8, "blue_dye", 4, "white_dye", 4));
        for (boolean collect : List.of(true, false)) {
            var planner = planner(collect);
            var hint = planner.plan(goal(1, "light_blue_dye", 8)).best();
            var needs = planner.useful();
            assertTrue(needs.containsKey(hint.subject()));
            assertNotEquals(needs.containsKey("blue_orchid"), needs.containsKey("blue_dye"));
            assertEquals(needs.containsKey("blue_dye"), needs.containsKey("white_dye"));
        }
    }
}
