package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RecipeTreeTest {
    private final Routes book = new Routes();
    private final Input planks = new Input(List.of("oak_planks", "spruce_planks"), 2, false);

    private RecipeTree tree(String item, int count, Map<String, Integer> bag) {
        return RecipeTree.build(book, bag, List.of(item), List.of(count), 0);
    }

    private static List<String> keys(RecipeTree t) {
        return t.nodes().stream().map(RecipeTree.Node::key).toList();
    }

    private static List<Integer> amounts(RecipeTree t) {
        return t.nodes().stream().map(RecipeTree.Node::count).toList();
    }

    private void wood() {
        book.add("oak_planks", 4, CRAFT, "", 0, one("oak_log"));
        book.add("spruce_planks", 4, CRAFT, "", 0, one("spruce_log"));
        book.add("stick", 4, CRAFT, "", 0, planks);
    }

    @Test void completeBatchesEvenForOwnedProductsAndIntermediates() {
        wood();
        book.add("ladder", 3, CRAFT, "crafting_table", 0, of("stick", 7));
        var t = tree("ladder", 4, Map.of("ladder", 7, "stick", 14, "spruce_log", 2));
        assertEquals(List.of("ladder", "stick", "spruce_planks", "spruce_log"), keys(t));
        assertEquals(List.of(4, 14, 8, 2), amounts(t));
        assertEquals(List.of(7, 14, 0, 2), t.nodes().stream().map(RecipeTree.Node::held).toList());
        assertEquals("crafting_table", t.nodes().getFirst().station());
        assertEquals(3, t.nodes().getFirst().yield());
        assertEquals(2, t.nodes().getFirst().batches());
        assertEquals(1, t.nodes().get(2).alternatives());
        assertEquals(FIND, t.nodes().getLast().action());
        assertFalse(t.truncated());
    }

    @Test void pinnedPathKeepsTheChosenSpeciesAndItsSiblings() {
        wood();
        book.add("stick", 1, CRAFT, "", 0, of("bamboo", 2));
        book.add("bow", 1, CRAFT, "crafting_table", 0, of("string", 3), of("stick", 3));
        var t = RecipeTree.build(book, Map.of("bamboo", 9, "oak_planks", 16),
                List.of("spruce_log", "spruce_planks", "stick", "bow"), List.of(1, 2, 3, 1), 5);
        assertEquals(List.of("bow", "stick", "spruce_planks", "spruce_log", "string"), keys(t));
        assertEquals(List.of(1, 3, 2, 1, 3), amounts(t));
        assertEquals(List.of(-1, 0, 1, 2, 0), t.nodes().stream().map(RecipeTree.Node::parent).toList());
        assertEquals(1, t.choices());
        assertEquals(0, t.choice());
        var gson = new Gson();
        assertEquals(t, gson.fromJson(gson.toJson(t), RecipeTree.class));
    }

    @Test void pinningPartOfATagSplitsTheDemand() {
        wood();
        var bag = Map.of("spruce_log", 5, "oak_log", 3);
        var t = RecipeTree.build(book, bag, List.of("spruce_log", "spruce_planks", "stick"),
                List.of(5, 20, 64), 0);
        assertEquals(List.of("stick", "spruce_planks", "spruce_log", "oak_planks", "oak_log"), keys(t));
        assertEquals(List.of(64, 20, 5, 12, 3), amounts(t));
    }

    @Test void rootRecipeChoicesFollowSuppliesAndCycleInBothDirections() {
        book.add("bricks", 4, CRAFT, "crafting_table", 0, of("stone", 4));
        book.add("bricks", 1, CUT, "stonecutter", 0, one("stone"));
        var bag = Map.of("stone", 8, "stonecutter", 1);
        var t = tree("bricks", 7, bag);
        assertEquals(2, t.choices());
        assertEquals(CUT, t.nodes().getFirst().action());
        assertEquals(7, t.nodes().getLast().count());
        var alt = RecipeTree.build(book, bag, List.of("bricks"), List.of(7), -1);
        assertEquals(1, alt.choice());
        assertEquals(CRAFT, alt.nodes().getFirst().action());
        assertEquals(8, alt.nodes().getLast().count());
        assertEquals(t, RecipeTree.build(book, bag, List.of("bricks"), List.of(7), 2));
    }

    @Test void pinsStationAndProgressToolWithoutMultiplyingIt() {
        wood();
        book.add("fishing_rod", 1, CRAFT, "crafting_table", 0, of("stick", 3), of("string", 2));
        book.activity("minecraft:fishing", new Activity(List.of(), List.of(tool("fishing_rod")), ""));
        var t = RecipeTree.build(book, Map.of(), List.of("string", "fishing_rod", "^minecraft:fishing"),
                List.of(2, 1, 3), 0);
        assertEquals(PROGRESS, t.nodes().getFirst().action());
        assertEquals("fishing_rod", t.nodes().get(1).key());
        assertTrue(t.nodes().get(1).reusable());
        assertEquals(1, t.nodes().get(1).count());
        assertEquals("string", t.nodes().get(2).key());
        var station = RecipeTree.build(book, Map.of(), List.of("crafting_table", "fishing_rod"), List.of(1, 4), 0);
        assertEquals("crafting_table", station.nodes().get(1).key());
        assertTrue(station.nodes().get(1).reusable());
        assertEquals(1, station.nodes().get(1).count());
    }

    @Test void branchesUseActiveDynamicMaterials() {
        wood();
        book.recipe(SILK_BOOK, 1, CRAFT, "crafting_table",
                List.of(List.of("book"), List.of("stick"), List.of("stick"), List.of("tuff")));
        var t = RecipeTree.build(book, Map.of(), List.of("book", SILK_BOOK), List.of(1, 1), 0);
        assertEquals(List.of(SILK_BOOK, "book", "stick", "oak_planks", "oak_log", "tuff"), keys(t));
        assertEquals(List.of(1, 1, 2, 2, 1, 1), amounts(t));
        var other = new Routes();
        other.add(SILK_BOOK, 1, CRAFT, "", 0, one("book"), one("sand"));
        assertEquals(List.of(SILK_BOOK, "book", "sand"),
                keys(RecipeTree.build(other, Map.of(), List.of(SILK_BOOK), List.of(1), 0)));
    }

    @Test void avoidReversePackingUnlessBlockAvailable() {
        book.add("diamond", 9, CRAFT, "", 0, one("diamond_block"));
        book.add("diamond_block", 1, CRAFT, "crafting_table", 0, of("diamond", 9));
        book.add("diamond", 1, COOK, "furnace", 0, one("diamond_ore"));
        book.add("diamond_pickaxe", 1, CRAFT, "crafting_table", 0, of("diamond", 3), of("stick", 2));
        assertEquals(List.of("diamond_pickaxe", "diamond", "stick"), keys(tree("diamond_pickaxe", 1, Map.of())));
        assertEquals(List.of("diamond_pickaxe", "diamond", "diamond_block", "stick"),
                keys(tree("diamond_pickaxe", 1, Map.of("diamond_block", 1))));
        assertEquals(List.of("diamond", "diamond_ore"), keys(tree("diamond", 1, Map.of("diamond_ore", 1))));
    }

    @Test void dyeingUsesPlainBaseAndAvoidsCycles() {
        book.add("bundle", 1, CRAFT, "", 0, one("string"), one("leather"));
        book.add("blue_bundle", 1, CRAFT, "", 0, new Input(List.of("bundle", "red_bundle"), 1, false), one("blue_dye"));
        book.add("red_bundle", 1, CRAFT, "", 0, new Input(List.of("bundle", "blue_bundle"), 1, false), one("red_dye"));
        assertEquals(List.of("blue_bundle", "bundle", "string", "leather", "blue_dye"),
                keys(tree("blue_bundle", 1, Map.of())));
        var recolour = tree("blue_bundle", 1, Map.of("red_bundle", 1));
        assertEquals("red_bundle", recolour.nodes().get(1).key());
        assertEquals(1, keys(recolour).stream().filter("blue_bundle"::equals).count());
        assertFalse(recolour.truncated());
    }

    @Test void explicitToolsAndUnknownEdgesAreNotInventedRecipes() {
        book.add("stripped_oak_log", 1, STRIP, "", 0, one("oak_log"), tool("$axe"));
        var t = tree("stripped_oak_log", 22, Map.of("$axe", 1));
        assertEquals(List.of(22, 22, 1), amounts(t));
        assertTrue(t.nodes().getLast().reusable());
        var unknown = RecipeTree.build(book, Map.of(), List.of("$pick3", "ancient_debris"), List.of(1, 0), 0);
        assertEquals(PREPARE, unknown.nodes().getFirst().action());
        assertTrue(unknown.nodes().getLast().reusable());
        assertEquals(0, unknown.nodes().getFirst().yield());
    }

    @Test void templateDuplicationAndPlantGrowthNeedOneSeedWithoutRecursing() {
        book.add("template", 2, CRAFT, "crafting_table", 0, one("template"), of("diamond", 7));
        book.add("peony", 1, GROW, "", 0, tool("peony"), one("bone_meal"));
        var t = tree("template", 4, Map.of());
        assertEquals(List.of("template", "template", "diamond"), keys(t));
        assertEquals(List.of(4, 1, 21), amounts(t));
        assertEquals(3, t.nodes().getFirst().batches());
        assertEquals(2, t.nodes().getFirst().yield());
        assertTrue(t.nodes().get(1).reusable());
        assertEquals(FIND, t.nodes().get(1).action());
        assertFalse(t.truncated());
        assertEquals(List.of(5, 1, 5), amounts(tree("peony", 5, Map.of())));
    }

    @Test void whiteWoolRecolourTerminatesAtTheSourceWool() {
        for (String color : List.of("red", "white", "brown", "pink")) {
            var dyes = List.of("red", "white", "brown", "pink").stream()
                    .filter(other -> !other.equals(color)).map(other -> other + "_wool").toList();
            book.add(color + "_wool", 1, CRAFT, "", 0, one(color + "_dye"), new Input(dyes, 1, false));
        }
        var t = RecipeTree.build(book, Map.of(), List.of("red_wool", "white_wool"), List.of(4, 4), 0);
        assertEquals(List.of("white_wool", "red_wool", "white_dye"), keys(t));
        assertEquals(FIND, t.nodes().get(1).action());
        assertFalse(t.truncated());
        assertEquals(PROGRESS, tree("^minecraft:unknown", 1, Map.of()).nodes().getFirst().action());
        assertEquals(FIND, tree("!zombie", 1, Map.of()).nodes().getFirst().action());
    }

    @Test void boundsBreadthDepthQuantitiesAndCycles() {
        for (int i = 0; i < 16; i++)
            book.add("layer" + i, 1, CRAFT, "", 0, of("layer" + (i + 1), 16));
        var deep = tree("layer0", Integer.MAX_VALUE, Map.of());
        assertTrue(deep.truncated());
        assertTrue(deep.nodes().size() <= 13);
        assertTrue(deep.nodes().stream().allMatch(n -> n.count() == Integer.MAX_VALUE));
        book.add("cycle", 1, CRAFT, "", 0, one("cycle"));
        assertEquals(List.of("cycle"), keys(tree("cycle", 1, Map.of())));
        book.add(new Rule("broad", 1, CRAFT, List.of(one("layer0"), one("layer1"), one("layer2"),
                one("layer3"), one("layer4"), one("layer5"), one("layer6"), one("layer7"), one("layer8")), "", 0));
        var broad = tree("broad", 1, Map.of());
        assertEquals(96, broad.nodes().size());
        assertTrue(broad.truncated());
    }
}
