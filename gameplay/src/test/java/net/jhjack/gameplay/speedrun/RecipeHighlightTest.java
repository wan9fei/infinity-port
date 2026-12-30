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

class RecipeHighlightTest {
    private static final Goal BED = new Goal(3, "", "", List.of(new Target("black_bed", 1)), 1);
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();

    private void beds(boolean dyeFirst) {
        Rule shape = new Rule("black_bed", 1, CRAFT, List.of(of("black_wool", 3),
                new Input(List.of("pale_oak_planks", "oak_planks"), 3, false)), "crafting_table", 0);
        Rule dye = new Rule("black_bed", 1, CRAFT, List.of(one("black_dye"),
                new Input(List.of("white_bed", "blue_bed", "red_bed"), 1, false)), "", 0);
        routes.add(dyeFirst ? dye : shape);
        routes.add(dyeFirst ? shape : dye);
        routes.add("black_wool", 1, CRAFT, "", 0, one("black_dye"),
                new Input(List.of("blue_wool", "red_wool"), 1, false));
        bag.putAll(Map.of("crafting_table", 1, "pale_oak_planks", 9, "blue_wool", 6, "lapis_lazuli", 9));
    }

    private void nearby(String item, Action action, int distance) {
        points.put(item, List.of(new Point(BlockPos.ZERO.east(distance), item, action, "", 1)));
    }

    private RunPlanner planner() {
        return new RunPlanner(routes, new View(bag, points, Map.of(), BlockPos.ZERO), false, true);
    }

    private Map<String, Integer> plan(Goal goal, Action action, String subject) {
        var planner = planner();
        var plan = planner.plan(goal);
        assertNotNull(plan.best());
        assertEquals(action, plan.best().action(), plan::toString);
        assertEquals(subject, plan.best().subject(), plan::toString);
        var rows = new HashMap<Integer, List<Hint>>();
        rows.put(goal.slot(), plan.choices());
        return planner.markCollection(plan.best(), planner.finishBoard(rows));
    }

    @Test void pickedUpBedStaysSelectedThroughPreparationAndDyeing() {
        for (boolean dyeFirst : List.of(true, false)) {
            var scene = new RecipeHighlightTest();
            scene.beds(dyeFirst);
            scene.nearby("oak_planks", COLLECT, 5);
            for (Action a : List.of(COLLECT, PICK_UP)) {
                scene.nearby("blue_bed", a, 1);
                assertEquals(1, scene.plan(BED, a, "blue_bed").get("blue_bed"));
            }
            scene.points.remove("blue_bed");
            scene.bag.put("blue_bed", 1);
            var needs = scene.plan(BED, PREPARE, "black_dye");
            assertEquals(1, needs.get("blue_bed"), needs::toString);
            assertEquals(1, needs.get("black_dye"));
            assertFalse(needs.containsKey("pale_oak_planks"));
            assertFalse(needs.containsKey("blue_wool"));
            scene.bag.put("black_dye", 1);
            assertEquals(1, scene.plan(BED, CRAFT, "black_dye").get("blue_bed"));
            scene.bag.put("black_bed", 1);
            var done = scene.planner();
            done.plan(BED);
            assertFalse(done.useful().containsKey("blue_bed"));
        }
    }

    @Test void selectedPrepareIdentifiesTheRecipeEvenWithTheSameStationAndFirstInput() {
        routes.add("output", 1, CRAFT, "", 0, one("shared"), one("red"), one("z"));
        routes.add("output", 1, CRAFT, "", 0, one("shared"), one("blue"), one("a"));
        bag.putAll(Map.of("shared", 1, "red", 1, "blue", 1));
        nearby("red", COLLECT, 8);
        var needs = plan(new Goal(1, "", "", List.of(new Target("output", 1)), 1), PREPARE, "a");
        assertEquals(1, needs.get("blue"), needs::toString);
        assertFalse(needs.containsKey("red"));
    }

    @Test void nestedRecipeKeepsAnExistingVariantWhenAnotherIngredientTakesOver() {
        beds(false);
        routes.add("goal", 1, CRAFT, "", 0, one("black_bed"), one("book"));
        nearby("book", PICK_UP, 4);
        nearby("oak_planks", COLLECT, 8);
        nearby("blue_bed", PICK_UP, 1);
        var goal = new Goal(6, "", "", List.of(new Target("goal", 1)), 1);
        assertEquals(1, plan(goal, PICK_UP, "blue_bed").get("blue_bed"));
        points.remove("blue_bed");
        bag.put("blue_bed", 1);
        var needs = plan(goal, PICK_UP, "book");
        assertEquals(1, needs.get("blue_bed"), needs::toString);
        assertFalse(needs.containsKey("pale_oak_planks"));
        bag.put("black_wool", 3);
        assertFalse(plan(goal, PICK_UP, "book").containsKey("blue_bed"));
    }

    @Test void explicitRecipeUsesItsOwnMaterialsWithoutChangingMenuOrder() {
        beds(false);
        bag.put("blue_bed", 1);
        var auto = planner();
        var choices = auto.plan(BED).choices();
        assertEquals(1, auto.useful().get("blue_bed"));
        var manual = planner();
        var options = manual.plan(BED, h -> h.subject().equals("black_wool")).choices();
        assertEquals(choices, options);
        assertEquals(3, manual.useful().get("pale_oak_planks"));
        assertFalse(manual.useful().containsKey("blue_bed"));
        var stale = planner();
        stale.plan(BED, h -> h.subject().equals("missing"));
        assertEquals(auto.useful(), stale.useful());
    }

    @Test void enoughForAnOldQuotaDoesNotHideTheNextRequestedPickup() {
        bag.put("blue_bed", 1);
        var step = new Hint(3, "black_bed", PICK_UP, "blue_bed", "blue_bed", 1, "", BlockPos.ZERO, 0, 1);
        assertEquals(2, planner().markCollection(step, Map.of("blue_bed", 1)).get("blue_bed"));
    }
}
