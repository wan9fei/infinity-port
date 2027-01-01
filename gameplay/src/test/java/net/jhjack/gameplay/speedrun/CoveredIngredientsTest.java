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

class CoveredIngredientsTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>(Map.of("crafting_table", 1));
    private final Map<String, List<Point>> nearby = new HashMap<>();

    private void ground(String key) {
        nearby.put(key, List.of(new Point(BlockPos.ZERO, key, COLLECT, "", 1)));
    }

    private Point box(int x, String key, int n) {
        return new Point(new BlockPos(x, 0, 0), "blue_shulker_box", TAKE, "", n, key);
    }

    private Plan plan(String key, int n, boolean full) {
        var view = new View(bag, nearby, Map.of(), BlockPos.ZERO);
        return new RunPlanner(routes, view, true, full).plan(
                new Goal(1, key, key, List.of(new Target(key, n)), 1));
    }

    private void hopper() {
        routes.add("oak_planks", 4, CRAFT, "", 0, Input.one("oak_log"));
        routes.add("chest", 1, CRAFT, "crafting_table", 0,
                new Input(List.of("oak_planks", "birch_planks"), 8, false));
        routes.add("hopper", 1, CRAFT, "crafting_table", 0, Input.one("chest"), Input.of("iron_ingot", 5));
        ground("chest");
        bag.put("oak_log", 2);
    }

    @Test void coveredChestDoesNotHideMissingIronOrBypassFullCraft() {
        hopper();
        ground("iron_ingot");
        var partial = plan("hopper", 1, true);
        assertEquals("iron_ingot", partial.best().product());
        assertFalse(partial.choices().stream().anyMatch(h -> h.product().equals("chest") || h.action() == CRAFT));
        nearby.remove("iron_ingot");
        assertEquals("oak_planks", plan("hopper", 1, false).best().product());
        bag.put("iron_ingot", 5);
        var ready = plan("hopper", 1, true).best();
        assertEquals(CRAFT, ready.action());
        assertEquals("oak_planks", ready.product());
        assertEquals(8, ready.count());
        bag.put("oak_log", 1);
        assertEquals("chest", plan("hopper", 1, true).best().product());
    }

    @Test void boxStockRequiresWithdrawalAndDoesNotCreditFurnacesOrGroundDrops() {
        hopper();
        bag.put("oak_log", 1);
        bag.put("iron_ingot", 5);
        for (Action action : List.of(TAKE, PICK_UP, SMELTING)) {
            nearby.put("oak_log", List.of(new Point(new BlockPos(4, 0, 0), "furnace", action, "", 1, "oak_log")));
            assertTrue(plan("hopper", 1, true).choices().stream().anyMatch(h -> h.product().equals("chest")));
        }
        nearby.put("oak_log", List.of(box(3, "oak_log", 12)));
        var hint = plan("hopper", 1, true).best();
        assertEquals(TAKE, hint.action());
        assertEquals("oak_log", hint.product());
        assertEquals(1, hint.count());
    }

    @Test void reserveDirectSiblingsBeforeCreditingTagConversion() {
        routes.add("barrel", 1, CRAFT, "crafting_table", 0,
                new Input(List.of("birch_slab", "oak_slab"), 2, false),
                new Input(List.of("birch_planks", "oak_planks"), 6, false));
        routes.add("oak_slab", 6, CRAFT, "crafting_table", 0, Input.of("oak_planks", 3));
        ground("birch_slab");
        bag.put("oak_planks", 9);
        assertEquals("oak_slab", plan("barrel", 1, true).best().product());
        bag.put("oak_planks", 8);
        assertEquals("birch_slab", plan("barrel", 1, true).best().product());
    }

    @Test void torchCannotSpendTheRedstoneReservedForTheRepeater() {
        routes.add("redstone_torch", 1, CRAFT, "", 0, Input.one("redstone"), Input.one("stick"));
        routes.add("repeater", 1, CRAFT, "crafting_table", 0,
                Input.of("redstone_torch", 2), Input.one("redstone"), Input.of("stone", 3));
        bag.putAll(Map.of("stick", 2, "stone", 3, "redstone", 2));
        ground("redstone_torch");
        assertEquals(COLLECT, plan("repeater", 1, true).best().action());
        bag.put("redstone", 3);
        assertEquals(CRAFT, plan("repeater", 1, true).best().action());
    }

    @Test void makeSticksFromSpareBoardsForASignEvenIfTheNamedStackIsLarger() {
        routes.add("acacia_sign", 3, CRAFT, "crafting_table", 0, Input.of("acacia_planks", 6), Input.one("stick"));
        routes.add("stick", 4, CRAFT, "", 0, new Input(List.of("acacia_planks", "oak_planks"), 2, false));
        bag.putAll(Map.of("acacia_planks", 6, "oak_planks", 2));
        nearby.put("stick", List.of(new Point(BlockPos.ZERO, "stick", PICK_UP, "", 1)));
        var hint = plan("acacia_sign", 3, true).best();
        assertEquals(CRAFT, hint.action());
        assertEquals("oak_planks", hint.subject());
    }

    @Test void shortCutWinsBeforeAnUnaffordableWorkbenchRecipeClaimsTheSameKey() {
        routes.add("sandstone", 1, CRAFT, "", 0, Input.of("sand", 4));
        routes.add("sandstone_stairs", 4, CRAFT, "crafting_table", 0,
                new Input(List.of("sandstone", "cut_sandstone"), 6, false));
        routes.add("sandstone_stairs", 1, CUT, "stonecutter", 0, Input.one("sandstone"));
        ground("sandstone");
        bag.put("sand", 12);
        assertEquals(COLLECT, plan("sandstone_stairs", 3, true).best().action());
        bag.put("stonecutter", 1);
        var h = plan("sandstone_stairs", 3, true).best();
        assertEquals(CRAFT, h.action());
        assertEquals(3, h.count());
    }

    @Test void timedProcessesAreNotInstantStock() {
        for (Action action : List.of(COOK, BREW)) {
            String product = "slow_" + action;
            routes.add(product, 1, action, "", 0, Input.one("raw"));
            routes.add("goal_" + action, 1, CRAFT, "", 0, Input.one(product));
            bag.put("raw", 16);
            ground(product);
            assertEquals(COLLECT, plan("goal_" + action, 1, true).best().action());
        }
    }

    @Test void takeBoxedBlockBeforeSplittingIntoIngots() {
        routes.add("iron_ingot", 9, CRAFT, "", 0, Input.one("iron_block"));
        routes.add("iron_block", 1, CRAFT, "crafting_table", 0, Input.of("iron_ingot", 9));
        routes.add("shears", 1, CRAFT, "", 0, Input.of("iron_ingot", 2));
        nearby.put("iron_block", List.of(box(3, "iron_block", 1)));
        ground("iron_ingot");
        var h = plan("shears", 1, true).best();
        assertEquals(TAKE, h.action());
        assertEquals("iron_block", h.product());
        assertEquals(1, h.count());
    }

    @Test void aDirectGoalOnTheGroundIsStillCollectible() {
        hopper();
        ground("hopper");
        bag.put("iron_ingot", 5);
        assertEquals("hopper", plan("hopper", 1, true).best().product());
    }
}
