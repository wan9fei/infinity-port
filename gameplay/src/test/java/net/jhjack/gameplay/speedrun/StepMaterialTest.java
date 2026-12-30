package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.VanillaTestItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class StepMaterialTest {
    private final Routes book = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();

    private View view(boolean drops) {
        return new View(bag, points, Map.of(), BlockPos.ZERO, Map.of(), drops);
    }

    private static Goal goal(String key) {
        return new Goal(1, "", key, List.of(new Target(key, 1)), 1);
    }

    @Test void missingLevelsUseOneNearbyMobThenResumeTheAnvil() {
        book.requires("sculk", "$silk0");
        book.add("experience_bottle", 1, CRAFT, "", 0, one("glass_bottle"));
        bag.putAll(Map.of("$pick0", 1, SILK_BOOK, 1, "$silkFee0", 4, "$xp", 3, "anvil", 1,
                "experience_bottle", 1, "glass_bottle", 1));
        var near = new BlockPos(2, 0, 1);
        points.put("$xp", List.of(new Point(new BlockPos(10, 0, 0), "!skeleton", KILL, "", 1),
                new Point(near, "!zombie", KILL, "", 1)));
        var target = goal("sculk");
        var p = new RunPlanner(book, view(true));
        var next = p.plan(target).best();
        assertEquals(KILL, next.action());
        assertEquals("!zombie", next.subject());
        assertEquals(near, next.pos());
        assertEquals("$xp", next.product());
        assertEquals(1, next.count());
        assertFalse(p.useful().containsKey("experience_bottle"));
        assertFalse(p.useful().containsKey("glass_bottle"));
        var disabled = new RunPlanner(book, view(false)).plan(target).best();
        assertEquals(FIND, disabled.action());
        assertEquals("$noMobDrops", disabled.station());
        bag.put("$xp", 4);
        assertEquals(ENCHANT, new RunPlanner(book, view(true)).plan(target).best().action());
    }

    @Test void progressAlsoUsesKillsAndStopsOnceTheLevelIsPresent() {
        book.activity("test_xp", new Activity(List.of(), List.of(tool("$xp")), ""));
        points.put("$xp", List.of(new Point(BlockPos.ZERO, "!skeleton", KILL, "", 1)));
        var task = goal("^infinity_bingo:bac/test_xp");
        assertEquals(KILL, new RunPlanner(book, view(true)).plan(task).best().action());
        bag.put("$xp", 1);
        assertEquals(PROGRESS, new RunPlanner(book, view(true)).plan(task).best().action());
    }

    @Test void chooseTheEmittedRecipeEvenWhenAnotherSharesItsFirstSlot() {
        VanillaTestItems.bootstrap();
        book.add("magenta_dye", 3, CRAFT, "", 0, one("blue_dye"), one("red_dye"), one("pink_dye"));
        book.add("magenta_dye", 4, CRAFT, "", 0, one("blue_dye"), of("red_dye", 2), one("white_dye"));
        bag.putAll(Map.of("blue_dye", 1, "red_dye", 2, "pink_dye", 1, "white_dye", 1));
        var p = new RunPlanner(book, view(true), false);
        var h = p.plan(new Goal(1, "", "", List.of(new Target("magenta_dye", 4)), 1)).best();
        assertEquals(4, h.count());
        p.plan(goal("iron_ingot"));
        var expected = Map.of("blue_dye", 1, "white_dye", 1, "red_dye", 2);
        assertEquals(expected, p.markAction(h, Map.of()));
        var packed = new RunItems.Bag(bag, expected,
                List.of(packedDye("pink_dye")));
        assertSame(h, PackedSteps.before(h, packed, book, view(true), p.inputsFor(h, Map.of())));
        var needed = new RunItems.Bag(bag, Map.of("blue_dye", 1, "pink_dye", 1, "red_dye", 2),
                List.of(packedDye("white_dye")));
        var take = PackedSteps.before(h, needed, book, view(true), p.inputsFor(h, Map.of()));
        assertEquals(TAKE, take.action());
        assertEquals("white_dye", take.product());
        assertEquals(1, p.markAction(take, Map.of()).get("white_dye"));
    }

    private static RunItems.Packed packedDye(String id) {
        var item = BuiltInRegistries.ITEM.getOptional(Identifier.withDefaultNamespace(id)).orElseThrow();
        return new RunItems.Packed("bundle", item.getDefaultInstance());
    }

    @Test void aBedChosenForRecolouringKeepsItsOwnWoolAndPlanks() {
        book.add("blue_bed", 1, CRAFT, "", 0, new Input(List.of("white_bed", "red_bed"), 1, false),
                one("blue_dye"));
        book.add("white_bed", 1, CRAFT, "crafting_table", 0, of("white_wool", 3), of("oak_planks", 3));
        bag.putAll(Map.of("blue_dye", 1, "white_wool", 3, "oak_planks", 3, "crafting_table", 1));
        var p = new RunPlanner(book, view(true));
        var h = p.plan(goal("blue_bed")).best();
        assertEquals("white_bed", h.product());
        var needs = p.useful();
        assertEquals(3, needs.get("white_wool"));
        assertEquals(3, needs.get("oak_planks"));
        assertFalse(needs.containsKey("red_bed"));
    }

    @Test void brewingDoesNotRequestASecondInterchangeableReagent() {
        for (String ingredient : List.of("blaze_powder", "stone", "sugar"))
            book.add("potion#mundane", 1, BREW, "brewing_stand", 5,
                    one("potion#water"), one(ingredient), tool("blaze_powder"));
        points.put("sugar", List.of(new Point(BlockPos.ZERO, "sugar", PICK_UP, "", 1)));
        bag.putAll(Map.of("brewing_stand", 1, "blaze_powder", 1, "stone", 4));
        var target = goal("potion#mundane");
        var p = new RunPlanner(book, view(true));
        assertTrue(p.plan(target).choices().stream().noneMatch(h -> h.subject().equals("sugar")));
        assertEquals(1, p.useful().get("stone"));
        bag.remove("stone");
        assertEquals(PICK_UP, new RunPlanner(book, view(true)).plan(target).best().action());
    }

    @Test void aToolFreeRecipeAvoidsStrayShearsWhenNoPumpkinIsPlaced() {
        book.add("pumpkin_seeds", 4, CRAFT, "", 0, one("pumpkin"));
        book.add("pumpkin_seeds", 4, SHEAR, "", 2, one("pumpkin"), tool("shears"));
        points.put("shears", List.of(new Point(BlockPos.ZERO, "shears", PICK_UP, "", 1)));
        var target = goal("pumpkin_seeds");
        for (boolean collect : List.of(false, true)) for (boolean full : List.of(false, true)) {
            bag.clear();
            var p = new RunPlanner(book, view(true), collect, full);
            assertTrue(p.plan(target).choices().stream().noneMatch(h -> h.subject().equals("shears")));
            assertFalse(p.useful().containsKey("shears"));
            bag.put("shears", 1);
            var near = new View(bag, Map.of(), Map.of("pumpkin", BlockPos.ZERO), BlockPos.ZERO);
            assertEquals(SHEAR, new RunPlanner(book, near, collect, full).plan(target).best().action());
        }
    }

    @Test void fuelIsReservedSeparatelyFromTheReagent() {
        book.add("potion#strength", 1, BREW, "brewing_stand", 5,
                one("potion#awkward"), one("blaze_powder"), tool("blaze_powder"));
        bag.putAll(Map.of("brewing_stand", 1, "blaze_powder", 2, "potion#awkward", 1));
        var p = new RunPlanner(book, view(true));
        var h = p.plan(goal("potion#strength")).best();
        assertEquals(BREW, h.action());
        assertEquals(2, p.useful().get("blaze_powder"));
        assertEquals(2, p.inputsFor(h, Map.of()).get("blaze_powder"));
        assertEquals(2, p.markAction(h, p.useful()).get("blaze_powder"));
    }
}
