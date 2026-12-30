package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.speedrun.SpeedWire.*;
import org.junit.jupiter.api.Test;

class InventoryGuideTest {
    private final Routes book = new Routes();
    private final Map<String, Integer> bag = new HashMap<>(Map.of("$pick0", 1, "crafting_table", 1));
    private final Map<String, Integer> boxes = new HashMap<>();
    private int disabled;
    private static Goal goal(int slot, String key, int count) {
        return new Goal(slot, "", key, List.of(new Target(key, count)), 1);
    }
    private InventoryGuide.Key key(Goal... goals) {
        return new InventoryGuide.Key(List.of(goals), bag, boxes, disabled, Speedrun.Focus.AUTO, false, true, false);
    }
    private InventoryGuide plan(Goal... goals) {
        var g = new InventoryGuide(book, key(goals));
        assertFalse(g.work(0));
        assertTrue(g.work(Long.MAX_VALUE));
        assertTrue(g.work(0));
        return g;
    }

    @Test void partialPinkDyeDoesNotDependOnNearbyBoneBlocks() {
        book.add("pink_bed", 1, CRAFT, "", 0, one("white_bed"), one("pink_dye"));
        book.add("pink_dye", 1, CRAFT, "", 0, one("cactus_flower"));
        book.add("pink_dye", 2, CRAFT, "", 0, one("red_dye"), one("white_dye"));
        book.add("red_dye", 1, CRAFT, "", 0, one("poppy"));
        bag.put("poppy", 2);
        var target = goal(20, "pink_bed", 1);
        var g = plan(target);
        assertEquals(1, g.apply(Map.of("poppy", 2)).get("poppy"));
        assertEquals(1, g.apply(Map.of("cactus_flower", 3)).get("poppy"));
        var reason = g.details().get("poppy").getFirst();
        assertEquals(20, reason.slot());
        assertEquals(List.of("poppy", "red_dye", "pink_dye", "pink_bed"), reason.path());
        assertEquals(1, reason.count());
        assertTrue(g.matches(book, key(target)));
        boxes.put("pink_dye", 1);
        assertFalse(g.matches(book, key(target)));
        assertFalse(plan(target).apply(Map.of("poppy", 1)).containsKey("poppy"));
    }

    @Test void eachCardHasItsOwnQuantityEvenWithOneSharedInput() {
        book.add("red_candle", 1, CRAFT, "", 0, one("red_dye"), one("candle"));
        book.add("red_stained_glass", 8, CRAFT, "crafting_table", 0, of("glass", 8), one("red_dye"));
        book.add("red_dye", 1, CRAFT, "", 0, one("poppy"));
        bag.put("poppy", 1);
        var a = goal(3, "red_candle", 1);
        var b = goal(17, "red_stained_glass", 16);
        var g = plan(a, b);
        assertEquals(3, g.apply(Map.of()).get("poppy"));
        var why = g.details().get("poppy");
        assertEquals(List.of(3, 17), why.stream().map(Reason::slot).toList());
        assertEquals(List.of(1, 2), why.stream().map(Reason::count).toList());
        disabled = slotBit(17);
        assertFalse(g.matches(book, key(a, b)));
        assertEquals(List.of(why.getFirst()), plan(a, b).details().get("poppy"));
    }

    @Test void showTagConversionsAndDiscardTheUnusedWoodSpecies() {
        book.add("oak_planks", 4, CRAFT, "", 0, one("oak_log"));
        book.add("spruce_planks", 4, CRAFT, "", 0, one("spruce_log"));
        book.add("stick", 4, CRAFT, "", 0, new Input(List.of("oak_planks", "spruce_planks"), 2, false));
        bag.putAll(Map.of("spruce_log", 8, "oak_log", 3));
        var g = plan(goal(1,"stick",64));
        var detail = g.details().get("spruce_log").getFirst();
        assertEquals(8, detail.count());
        assertEquals(List.of("spruce_log", "spruce_planks", "stick"), detail.path());
        assertFalse(g.apply(Map.of("oak_log", 12)).containsKey("oak_log"));
        assertFalse(g.details().containsKey("oak_log"));
    }

    @Test void gateReservesAcaciaBeforeSelectingWoodForSticks() {
        book.add("stick", 4, CRAFT, "", 0, new Input(List.of("acacia_planks", "oak_planks"), 2, false));
        book.add("acacia_fence_gate", 1, CRAFT, "crafting_table", 0, of("stick", 4), of("acacia_planks", 2));
        bag.putAll(Map.of("acacia_planks", 2, "oak_planks", 2));
        var g = plan(goal(1, "acacia_fence_gate", 1));
        assertEquals(List.of("oak_planks", "stick", "acacia_fence_gate"), g.details().get("oak_planks").getFirst().path());
        assertEquals(List.of("acacia_planks", "acacia_fence_gate"), g.details().get("acacia_planks").getFirst().path());
    }

    @Test void reusableStationIsExplainedOncePerTile() {
        book.add("paper", 3, CRAFT, "crafting_table", 0, of("sugar_cane", 3));
        book.add("book", 1, CRAFT, "crafting_table", 0, of("paper", 3), one("leather"));
        bag.putAll(Map.of("sugar_cane", 6, "leather", 1));
        var g = plan(goal(1, "book", 1), goal(2, "paper", 3));
        var reasons = g.details().get("crafting_table");
        assertEquals(List.of(1, 2), reasons.stream().map(Reason::slot).toList());
        assertEquals(List.of("crafting_table", "book"), reasons.getFirst().path());
    }

    @Test void twoFishingAdvancementsReserveOnlyOneRodInTheSharedStringTotal() {
        var fishing = new Activity(List.of(), List.of(tool("fishing_rod")), "");
        book.activity("minecraft:fishing_a", fishing);
        book.activity("minecraft:fishing_b", fishing);
        book.add("fishing_rod", 1, CRAFT, "crafting_table", 0, of("stick", 3), of("string", 2));
        book.add("bow", 1, CRAFT, "crafting_table", 0, of("stick", 3), of("string", 3));
        book.add("white_wool", 1, CRAFT, "", 0, of("string", 4));
        bag.putAll(Map.of("stick", 12, "string", 3));
        var a = goal(4, "^minecraft:fishing_a", 1);
        var b = goal(5, "^minecraft:fishing_b", 1);
        var c = goal(18, "bow", 1);
        var d = goal(20, "white_wool", 3);
        assertEquals(15, plan(c, d).apply(Map.of()).get("string"));
        assertEquals(17, plan(a, c, d).apply(Map.of()).get("string"));
        assertEquals(17, plan(a, b, c, d).apply(Map.of()).get("string"));
        bag.put("fishing_rod", 1);
        assertEquals(15, plan(a, b, c, d).apply(Map.of()).get("string"));
    }

    @Test void sharedWoolOnlyLowersTheStringBillForOneCard() {
        book.add("white_wool", 1, CRAFT, "", 0, of("string", 4));
        book.add("white_wool_slab", 6, CRAFT, "crafting_table", 0, of("white_wool", 3));
        book.add("white_bed", 1, CRAFT, "crafting_table", 0, of("white_wool", 3), of("oak_planks", 3));
        bag.putAll(Map.of("white_wool", 3, "string", 3, "oak_planks", 3));
        var g = plan(goal(12, "white_wool_slab", 62), goal(20, "white_bed", 1));
        assertEquals(132, g.apply(Map.of()).get("string"));
        var rows = g.details().get("string");
        assertEquals(132, rows.stream().mapToInt(Reason::count).sum());
        assertEquals(List.of(12, 20), rows.stream().map(Reason::slot).toList());
    }

    @Test void inventoryOnlyMarksHeldKeysAndKeepsUnownedLootQuotas() {
        bag.putAll(Map.of("blue_bed", 1, "gravel", 2));
        book.add("black_bed", 1, CRAFT, "", 0, new Input(List.of("red_bed", "blue_bed"),1,false), one("black_dye"));
        var g = plan(goal(3, "black_bed", 1));
        var result = g.apply(Map.of("gravel", 3, "black_dye", 1));
        assertEquals(1, result.get("blue_bed"));
        assertEquals(1, result.get("black_dye"));
        assertFalse(result.containsKey("gravel"));
        assertEquals(List.of("blue_bed","black_bed"), g.details().get("blue_bed").getFirst().path());
    }

    @Test void largeMenusReuseTheirSeparateExplanations() {
        var name = "x".repeat(65000);
        var tile = new Tile(1, name, "stick", 1, List.of(), List.of());
        var reason = new Reason(1, name, "stick", 1, List.of("oak_planks", "stick"));
        var f = new Frame(7, 0, null, "", List.of(tile), Map.of("oak_planks",1), 0, false, 0,
                false, 3, 0, "", Map.of("oak_planks",List.of(reason)), List.of(), false);
        var packets = SpeedWire.payloads(f);
        assertEquals(2, packets.size());
        var gson = new Gson();
        assertEquals(f, gson.fromJson(packets.getLast(), Frame.class).restored(gson.fromJson(packets.getFirst(), Frame.class)));
    }

    @Test void summariesReuseExplanationsButNotOldPositionsOrSpectatorAuthority() {
        var item = new Step(2, "stick", COLLECT, "oak_log", "oak_log", 1, "", true, 1, 2, 3);
        var side = new Step(3, "cow", PROGRESS, "!cow", "cow", 1, "", true, 2, 3, 4, 9);
        var why = Map.of("oak_log", List.of(new Reason(2, "", "stick", 1, List.of("oak_log", "oak_planks", "stick"))));
        var f = new Frame(1, 0, item, "", List.of(), Map.of("oak_log",1), 0, false, 0,
                false, 3, 0, "", why, List.of(side), false);
        var gson = new Gson();
        var compact = gson.fromJson(gson.toJson(f.spectator().summary(true)), Frame.class);
        assertTrue(compact.reasons().isEmpty());
        var restored = compact.restored(f);
        assertTrue(restored.watching());
        assertEquals(why, restored.reasons());
        assertEquals(List.of(side), restored.nearby());
        assertFalse(Speedrun.sameSummary(restored, f));
        var restricted = new Frame(1, 0, item, "", List.of(), f.useful(), 0, true, 0, false, 3, 0,
                "", why, f.nearby(), false);
        assertTrue(restricted.spectator().reasons().isEmpty());
        assertTrue(restricted.nearby().isEmpty());
        var old = gson.fromJson("{\"version\":2,\"tiles\":[]}", Frame.class);
        assertTrue(old.nearby().isEmpty());
        assertTrue(old.reasons().isEmpty());
        assertFalse(old.watching());
    }
}
