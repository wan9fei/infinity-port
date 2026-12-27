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

class CultivationTest {
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Map<String, BlockPos> sites = new HashMap<>();
    private final BlockPos pos = new BlockPos(1, 0, 0);

    CultivationTest() {
        routes.add("poisonous_potato", 1, CRAFT, "crafting_table", 0, of("potato", 9));
        routes.add("bone_meal", 3, CRAFT, "", 0, one("bone"));
        routes.add("bone_meal", 9, CRAFT, "", 0, one("bone_block"));
        routes.add("bone_block", 1, CRAFT, "crafting_table", 0, of("bone_meal", 9));
        for (String flower : TALL_FLOWERS)
            routes.add(flower, 1, GROW, "", 3, tool(flower), one("bone_meal"));
        for (String moss : List.of("moss", "pale_moss"))
            routes.add(moss + "_carpet", 1, GROW, "", 2, one(moss + "_block"), one("bone_meal"));
        bag.put("crafting_table", 1);
    }

    private static Goal goal(String item, int count) {
        return new Goal(1, "", item, List.of(new Target(item, count)), 1);
    }

    private RunPlanner planner(boolean collect, boolean full) {
        return new RunPlanner(routes, new View(bag, points, sites, BlockPos.ZERO), collect, full);
    }

    private Hint next(String item, int count) {
        return planner(true, true).plan(goal(item, count)).best();
    }

    private Hint poison() { return next("poisonous_potato", 1); }

    @Test void oneStarterAndOneBoneAreUsefulEvenWithFullCraft() {
        bag.putAll(Map.of("potato", 1, "dirt", 1, "$hoe", 1, "bone", 1));
        sites.put(FarmSites.PLACE, pos);
        sites.put(FarmSites.PLACE + "/stone", pos);
        for (boolean collect : List.of(true, false)) for (boolean full : List.of(true, false)) {
            var p = planner(collect, full);
            var h = p.plan(goal("poisonous_potato", 1)).best();
            assertEquals(CRAFT, h.action());
            assertEquals("bone_meal", h.product());
            assertEquals(3, h.count());
            assertEquals(9, p.useful().get("potato"));
            for (String key : List.of("bone", "dirt", "$hoe")) assertEquals(1, p.useful().get(key), key);
        }
        bag.remove("bone");
        bag.put("bone_meal", 3);
        assertEquals("stone", poison().subject());
        assertEquals("dirt", poison().station());
        sites.put(FarmSites.till("dirt"), pos.above());
        assertEquals("$hoe", poison().station());
        assertEquals(pos.above(), poison().pos());
    }

    @Test void recheckEachClickAndNeverCountUnharvestedProduce() {
        bag.putAll(Map.of("potato", 1, "bone_meal", 1));
        sites.put(FarmSites.PLANT, pos);
        assertEquals("farmland", poison().subject());
        assertEquals("potato", poison().station());
        sites.clear();
        bag.remove("potato");
        sites.put(FarmSites.grow("potatoes"), pos.above());
        points.put("potato", List.of(new Point(pos.above(), "potatoes", COLLECT, "", 1)));
        assertEquals(GROW, poison().action());
        var ripe = pos.east();
        sites.put(FarmSites.harvest("potatoes"), ripe);
        points.put("potato", List.of(new Point(ripe, "potatoes", COLLECT, "", 2)));
        assertEquals(COLLECT, poison().action());
        assertEquals(ripe, poison().pos());
        assertEquals(1, poison().count());
        sites.clear();
        points.clear();
        bag.put("potato", 8);
        sites.put(FarmSites.PLANT, pos);
        assertEquals(USE, poison().action());
        bag.put("potato", 9);
        assertEquals(CRAFT, poison().action());
        assertEquals("poisonous_potato", poison().product());
    }

    @Test void doNotProposePlantingWithoutAUsableSiteHoeOrSeed() {
        bag.putAll(Map.of("potato", 1, "bone_meal", 3));
        sites.put("farmland", pos); // unlit or obstructed
        assertNull(Cultivation.farm(new View(bag, points, sites, pos), "potato"));
        sites.put(FarmSites.till("grass_block"), pos);
        assertNull(Cultivation.farm(new View(bag, points, sites, pos), "potato"));
        bag.remove("potato");
        sites.put(FarmSites.PLANT, pos);
        assertNull(Cultivation.farm(new View(bag, points, sites, pos), "potato"));
    }

    @Test void requireCorrectSeedButNotAHoeOnExistingFarmland() {
        bag.put("bone_meal", 1);
        for (var entry : Map.of("potato", "potato", "carrot", "carrot", "beetroot", "beetroot_seeds",
                "wheat", "wheat_seeds").entrySet()) {
            bag.put(entry.getValue(), 1);
            sites.put(FarmSites.PLANT, pos);
            var h = next(entry.getKey(), 12);
            assertEquals(USE, h.action());
            assertEquals(entry.getValue(), h.station());
            bag.remove(entry.getValue());
        }
    }

    @Test void nearbyFertilizerAndExistingProduceBeatUprooting() {
        sites.put(FarmSites.grow("potatoes"), pos);
        points.put("potato", List.of(new Point(pos, "potatoes", COLLECT, "", 1)));
        for (String key : List.of("bone_meal", "bone", "bone_block")) {
            points.put(key, List.of(new Point(pos.east(), "shulker_box", TAKE, "", 5)));
            assertEquals(TAKE, poison().action(), key);
            assertEquals(key, poison().product());
            points.remove(key);
        }
        bag.put("bone_meal", 1);
        points.put("potato", List.of(new Point(pos.east(), "potato", PICK_UP, "", 4)));
        assertEquals(PICK_UP, poison().action());
    }

    @Test void aSelectedBoxOfMealDoesNotMarkAnUnusedBone() {
        sites.put(FarmSites.PLANT, pos);
        bag.putAll(Map.of("potato", 1, "bone", 1));
        points.put("bone_meal", List.of(new Point(pos.east(), "shulker_box", TAKE, "", 7)));
        var p = planner(true, true);
        var h = p.plan(goal("poisonous_potato", 1)).best();
        assertEquals(TAKE, h.action());
        assertEquals("bone_meal", h.product());
        assertFalse(p.useful().containsKey("bone"));
        p.plan(goal("bone", 1));
        assertEquals(1, p.useful().get("bone"));
    }

    @Test void growAllFourDoubleFlowersUnlessOneIsEnough() {
        bag.put("bone_meal", 1);
        for (String flower : TALL_FLOWERS) {
            sites.put(flower, pos);
            points.put(flower, List.of(new Point(pos, flower, COLLECT, "", 1)));
            assertEquals(GROW, next(flower, 16).action());
            assertEquals(COLLECT, next(flower, 1).action());
        }
    }

    @Test void mossNeedsHeadroomAndOnlyOneStarterApplication() {
        for (String moss : List.of("moss", "pale_moss")) {
            String base = moss + "_block", item = moss + "_carpet";
            sites.put(base, pos);
            sites.put(FarmSites.blocked(base), pos);
            bag.put("bone_meal", 1);
            assertTrue(planner(true, true).plan(goal(item, 16)).choices().stream().noneMatch(h -> h.action() == GROW));
            sites.put(FarmSites.grow(base), pos.east());
            assertEquals(pos.east(), next(item, 16).pos());
            assertEquals(GROW, next(item, 16).action());
            bag.remove("bone_meal");
            bag.put("bone_block", 1);
            var h = next(item, 16);
            assertEquals("bone_meal", h.product());
            assertEquals(9, h.count());
        }
    }
}
