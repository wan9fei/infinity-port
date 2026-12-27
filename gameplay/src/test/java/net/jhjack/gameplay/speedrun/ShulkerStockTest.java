package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.VanillaTestItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ShulkerStockTest {
    private static final BlockPos POS = new BlockPos(3, 0, -2);
    private static final String BOX = "shulker_box";

    @BeforeAll static void bootstrap() {
        VanillaTestItems.bootstrap();
    }

    private static ShulkerBoxBlockEntity box() {
        return new ShulkerBoxBlockEntity(POS, Blocks.SHULKER_BOX.defaultBlockState());
    }

    private static Map<String, List<Point>> read(ShulkerBoxBlockEntity box, int budget) {
        var stock = new ShulkerStock();
        stock.read(box, budget);
        var nearby = new HashMap<String, List<Point>>();
        stock.offer((key, item, count) -> nearby.put(key, List.of(new Point(POS, BOX, TAKE, "", count, item))));
        return nearby;
    }

    private static Goal sticks() {
        return new Goal(1, "", "stick", List.of(new Target("stick", 64)), 1);
    }

    @Test void aggregatesSlotsAndNestedBundlesWithoutCreditingTheBag() {
        var box = box();
        var bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.STICK, 7))));
        box.setItem(0, new ItemStack(Items.STICK, 9));
        box.setItem(4, bundle);
        box.setItem(26, new ItemStack(Items.STICK, 3));
        var bag = Map.of("stick", 50);
        var scene = new View(bag, read(box, 128), Map.of(), BlockPos.ZERO);
        assertEquals(50, scene.count("stick"));
        assertEquals(19, scene.sources("stick").getFirst().yield());
        var hint = new RunPlanner(new Routes(), scene).plan(sticks()).best();
        assertEquals(TAKE, hint.action());
        assertEquals(POS, hint.pos());
        assertEquals(BOX, hint.subject());
        assertEquals("stick", hint.product());
        assertEquals(14, hint.count());
        assertEquals(9, read(box, 2).get("stick").getFirst().yield());
        box.setItem(4, ItemStack.EMPTY);
        assertEquals(12, read(box, 128).get("stick").getFirst().yield());
        box.clearContent();
        assertTrue(read(box, 128).isEmpty());
    }

    @Test void neverReadsRemovedLockedOrUnrolledBoxes() {
        var loot = box();
        loot.setLootTable(BuiltInLootTables.DESERT_PYRAMID);
        assertFalse(ShulkerStock.readable(loot));
        assertTrue(read(loot, 128).isEmpty());
        assertEquals(BuiltInLootTables.DESERT_PYRAMID, loot.getLootTable());
        var locked = new ShulkerBoxBlockEntity(POS, Blocks.SHULKER_BOX.defaultBlockState()) {
            @Override public boolean isLocked() { return true; }
            @Override public ItemStack getItem(int slot) { throw new AssertionError("locked slot"); }
        };
        assertTrue(read(locked, 128).isEmpty());
        var removed = box();
        removed.setItem(0, new ItemStack(Items.STICK));
        removed.setRemoved();
        assertTrue(read(removed, 128).isEmpty());
    }

    @Test void unfinishedScansDiscardEvenInPlaceOrNestedContentsChanges() {
        var box = box();
        box.setItem(0, new ItemStack(Items.DIAMOND, 8));
        box.setItem(1, new ItemStack(Items.BUNDLE));
        var stock = new ShulkerStock();
        stock.read(box, 128);
        assertTrue(stock.current(box));
        box.getItem(0).shrink(1);
        assertFalse(stock.current(box));
        box.getItem(0).grow(1);
        assertTrue(stock.current(box));
        box.getItem(1).set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
                new ItemStackTemplate(Items.GOLD_INGOT, 1))));
        assertFalse(stock.current(box));
    }

    @Test void lidUsesTheFacingSideAndHalfABlockOfClearance() {
        for (Direction facing : Direction.values()) {
            var lid = ShulkerStock.lid(POS, facing);
            assertFalse(lid.intersects(new AABB(POS)));
            for (Direction side : Direction.values())
                assertEquals(side == facing, lid.intersects(new AABB(POS.relative(side))));
            assertEquals(0.5, facing.getAxis().choose(lid.getXsize(), lid.getYsize(), lid.getZsize()), 0.00001);
        }
    }

    @Test void fuelAliasNamesOnlyOneRealStockAndIgnoresBurnableButtons() {
        var box = box();
        box.setItem(0, new ItemStack(Items.SPRUCE_BUTTON, 12));
        assertFalse(read(box, 128).containsKey("$fuel"));
        box.setItem(1, new ItemStack(Items.CHARCOAL, 4));
        box.setItem(2, new ItemStack(Items.COAL, 7));
        var fuel = read(box, 128).get("$fuel").getFirst();
        assertEquals("coal", fuel.product("$fuel"));
        assertEquals(7, fuel.yield());
        box.setItem(3, new ItemStack(Items.CHARCOAL, 5));
        fuel = read(box, 128).get("$fuel").getFirst();
        assertEquals("charcoal", fuel.product("$fuel"));
        assertEquals(9, fuel.yield());
    }

    @Test void requestOnlyTheShortfallAndStopAfterWithdrawalForBothWoodTypes() {
        var routes = new Routes();
        routes.add("stick", 4, CRAFT, "", 0, new Routes.Input(List.of("oak_planks", "spruce_planks"), 2, false));
        for (String wood : List.of("oak", "spruce"))
            routes.add(wood + "_planks", 4, CRAFT, "", 0, Routes.Input.one(wood + "_log"));
        for (var type : List.of(Items.OAK_LOG, Items.SPRUCE_LOG)) {
            var box = box();
            box.setItem(0, new ItemStack(type, 8));
            var bag = new HashMap<>(Map.of("oak_log", 3));
            var view = new View(bag, read(box, 128), Map.of(), BlockPos.ZERO);
            var hint = new RunPlanner(routes, view).plan(sticks()).best();
            assertEquals(TAKE, hint.action());
            assertEquals(RunItems.id(type), hint.product());
            assertEquals(5, hint.count());
            bag.merge(RunItems.id(type), box.removeItem(0, 5).getCount(), Integer::sum);
            var after = new View(bag, read(box, 128), Map.of(), BlockPos.ZERO);
            var plan = new RunPlanner(routes, after).plan(sticks());
            assertEquals(CRAFT, plan.best().action());
            assertTrue(plan.choices().stream().noneMatch(h -> h.action() == TAKE));
        }
    }

    @Test void toolAliasReportsTheActualPickAndNeverAWorkstation() {
        var tool = new Point(POS, BOX, TAKE, "", 1, "diamond_pickaxe");
        var ore = new Point(POS.above(), "diamond_ore", MINE, "$plain2", 1);
        var view = new View(Map.of(), Map.of("$pick0", List.of(tool), "$plain2", List.of(tool),
                "diamond", List.of(ore)), Map.of(), BlockPos.ZERO);
        var planner = new RunPlanner(new Routes(), view);
        var next = planner.plan(new Goal(2, "", "diamond", List.of(new Target("diamond", 1)), 1)).best();
        assertEquals(TAKE, next.action());
        assertEquals("diamond_pickaxe", next.product());
        assertEquals("$plain2", next.station());
        var opening = planner.starter();
        assertEquals(TAKE, opening.action());
        assertEquals("diamond_pickaxe", opening.product());
        assertEquals("", opening.station());
    }

    @Test void preferAvailablePoisonArrowToHuntingButAcceptANearerDrop() {
        var routes = new Routes();
        ProgressRoutes.poisonDart(routes);
        var arrow = ProgressRoutes.POISON_ARROW;
        var nearby = new HashMap<String, List<Point>>();
        var take = new Point(POS, BOX, TAKE, "", 4, arrow);
        var hunt = new Point(BlockPos.ZERO, ProgressRoutes.BOGGED, HUNT, "", 1);
        nearby.put(arrow, List.of(take, hunt));
        var planner = new RunPlanner(routes, new View(Map.of("bow", 1), nearby, Map.of(), BlockPos.ZERO));
        var task = new Goal(2, "", "tipped_arrow", List.of(new Target("^infinity_bingo:bac/monsters/poison_dart", 1)), 1);
        var next = planner.plan(task).best();
        assertEquals(TAKE, next.action());
        assertEquals(arrow, next.product());
        assertEquals(1, next.count());
        nearby.put(arrow, List.of(take, hunt, new Point(BlockPos.ZERO, arrow, PICK_UP, "", 2)));
        assertEquals(PICK_UP, planner.plan(task).best().action());
    }
}
