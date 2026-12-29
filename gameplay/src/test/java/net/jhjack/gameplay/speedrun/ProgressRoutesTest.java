package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.ProgressRoutes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jhjack.gameplay.VanillaTestItems;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ProgressRoutesTest {
    private static final String AIM = "^minecraft:adventure/shoot_arrow";
    private static final String PRIVATE_AIM = "^infinity_bingo:bac/vanilla/adventure/shoot_arrow";
    private final Routes routes = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> points = new HashMap<>();
    private final Map<String, BlockPos> nearby = new HashMap<>();

    @BeforeAll static void init() { VanillaTestItems.bootstrap(); }

    ProgressRoutesTest() {
        shooting(routes);
        routes.add("arrow", 4, CRAFT, "crafting_table", 0, one("flint"), one("stick"), one("feather"));
        routes.add("crafting_table", 1, CRAFT, "", 0, of("spruce_planks", 4));
    }

    private RunPlanner planner() {
        return new RunPlanner(routes, new View(bag, points, nearby, BlockPos.ZERO));
    }

    private Goal goal(String key) {
        return new Goal(3, "", "", List.of(new Target(key, 1)), 1);
    }

    private Hint step(String key) { return planner().plan(goal(key)).best(); }

    @Test void everyActivityAndEveryVanillaFallbackHasARoute() throws Exception {
        install(routes);
        try (var input = getClass().getResourceAsStream("/infinity/bingo_bac_goals.json")) {
            var goals = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("goals");
            int matched = 0;
            for (var goal : goals) {
                String id = goal.getAsJsonObject().get("id").getAsString();
                if (id.startsWith("structure:")) continue;
                String key = "^infinity_bingo:bac/" + id.replace("minecraft:", "vanilla/").replace("blazeandcave:", "");
                assertNotNull(routes.activity(key), key);
                ++matched;
            }
            assertEquals(58, matched);
        }
        String path = "/data/infinity_bingo/yet-another-minecraft-bingo/tierlists/infinity_base_goals.tierlist.json";
        try (var input = getClass().getResourceAsStream(path)) {
            var goals = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("C");
            assertEquals(12, goals.size());
            for (var goal : goals) assertNotNull(routes.activity("^" + goal.getAsString()), goal::getAsString);
        }
    }

    @Test void arrowRequirementBeatsAnUnusableTableAndOtherCrafts() {
        bag.putAll(Map.of("bow", 1, "spruce_planks", 4, "flint", 4, "stick", 1));
        for (String key : List.of(AIM, PRIVATE_AIM, TWO_BIRDS, PILLAGER)) {
            var step = step(key);
            assertEquals(FIND, step.action(), key);
            assertEquals("arrow", step.subject(), key);
        }
    }

    @Test void readyArrowsMarkTheIngredientsForOneBatch() {
        bag.putAll(Map.of("bow", 1, "crafting_table", 1, "flint", 1, "stick", 1, "feather", 1));
        var planner = planner();
        var hint = planner.plan(goal(AIM)).best();
        assertEquals(CRAFT, hint.action());
        assertEquals("arrow", hint.product());
        assertEquals(4, hint.count());
        for (String id : bag.keySet()) assertEquals(1, planner.useful().get(id), id);
    }

    @Test void gainingExperienceMustNotConsumeTheOnlyEnchantableItem() {
        install(routes);
        routes.add("experience_bottle", 1, CRAFT, "", 0, one("iron_nugget"));
        routes.add("iron_nugget", 1, COOK, "blast_furnace", 0, one("iron_sword"));
        bag.putAll(Map.of("$enchantable", 1, "iron_sword", 1, "lapis_lazuli", 1, "enchanting_table", 1));
        var planner = planner();
        var plan = planner.plan(goal("^minecraft:story/enchant_item"));
        assertEquals("$xp", plan.best().subject());
        assertTrue(plan.choices().stream().noneMatch(h -> h.product().equals("iron_nugget")));
        assertEquals(1, planner.useful().get("enchanting_table"));
        bag.put("$xp", 1);
        assertEquals(PROGRESS, step("^minecraft:story/enchant_item").action());
    }

    @Test void activeConduitSkipsMaterialsAndAFrameCanMixBlockTypes() {
        install(routes);
        String id = "^infinity_bingo:bac/biomes/moskstraumen";
        bag.putAll(Map.of("conduit", 1, "prismarine", 12, "sea_lantern", 3));
        assertEquals("prismarine", step(id).subject());
        bag.put("dark_prismarine", 1);
        assertEquals("water", step(id).subject());
        nearby.put("$active_conduit", BlockPos.ZERO);
        bag.clear();
        assertEquals(PROGRESS, step(id).action());
    }

    @Test void aLoadedCrossbowIsAlreadyAWeaponAndAnArrow() {
        bag.putAll(Map.of("crossbow", 1, "$charged_arrow", 1, "$plain_crossbow", 1));
        assertEquals(PROGRESS, step(AIM).action());
        assertEquals("!pillager", step(PILLAGER).subject());
        bag.put("$piercing", 1); // another bow, not loaded
        assertEquals("arrow", step(TWO_BIRDS).subject());
        bag.put("$charged_piercing", 1);
        assertEquals("$pair_phantom", step(TWO_BIRDS).subject());
        nearby.put("$pair_phantom", BlockPos.ZERO);
        assertEquals("!phantom", step(TWO_BIRDS).subject());
    }

    @Test void allArrowTypesAreValidButAnOrdinaryBowCannotPierce() {
        for (var arrow : ARROWS.options()) {
            bag.clear();
            bag.putAll(Map.of("bow", 1, arrow, 1));
            assertEquals(PROGRESS, step(AIM).action());
            assertEquals("crossbow", step(TWO_BIRDS).subject());
            bag.putAll(Map.of("crossbow", 1, "$plain_crossbow", 1));
            assertEquals("$piercing_book", step(TWO_BIRDS).subject());
            bag.putAll(Map.of("$piercing_book", 1, "anvil", 1, "$xp", 1));
            assertEquals(ENCHANT, step(TWO_BIRDS).action());
        }
    }

    @Test void existingSourcesWinAndKeepTheirPhysicalIdentity() {
        var pos = BlockPos.ZERO.east();
        bag.put("bow", 1);
        points.put("arrow", List.of(new Point(pos, "!skeleton", HUNT, "", 1)));
        assertEquals(HUNT, step(AIM).action());
        points.put("tipped_arrow", List.of(new Point(pos, "tipped_arrow#poison", PICK_UP, "", 1, "tipped_arrow#poison")));
        assertEquals(PICK_UP, step(AIM).action());
        assertEquals("tipped_arrow#poison", step(AIM).subject());
        points.put("arrow", List.of(new Point(BlockPos.ZERO, "shulker_box", TAKE, "", 5)));
        assertEquals(TAKE, step(AIM).action());
        assertEquals(1, step(AIM).count());
    }
}
