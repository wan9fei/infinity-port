package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.ProgressRoutes.*;
import static net.jhjack.gameplay.speedrun.Routes.Action.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

final class BoggedRouteTest {
    private static final String DART = "^infinity_bingo:bac/monsters/poison_dart";
    private static final Point MOB = new Point(new BlockPos(4, 0, 0), BOGGED, HUNT, "", 1);
    private final Routes book = new Routes();
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, List<Point>> nearby = new HashMap<>();
    private boolean mobDrops = true;

    BoggedRouteTest() { poisonDart(book); }

    private Plan plan() {
        var view = new View(bag, nearby, Map.of(), BlockPos.ZERO, Map.of(), mobDrops);
        return new RunPlanner(book, view).plan(new Goal(1, "", "tipped_arrow", List.of(new Target(DART, 1)), 1));
    }

    @Test void onlyBoggedCanSupplyThePoisonArrow() {
        assertTrue(SceneScan.possibleLoot(BOGGED).contains(POISON_ARROW));
        assertFalse(SceneScan.possibleLoot("!skeleton").contains(POISON_ARROW));
        assertFalse(SceneScan.possibleLoot("!stray").contains(POISON_ARROW));
        bag.put("bow", 1);
        nearby.put(POISON_ARROW, List.of(MOB));
        nearby.put("arrow", List.of(new Point(BlockPos.ZERO, "arrow", PICK_UP, "", 1)));
        var best = plan().best();
        assertEquals(HUNT, best.action());
        assertEquals(BOGGED, best.subject());
        assertEquals(POISON_ARROW, best.product());
        assertEquals(MOB.pos(), best.pos());
    }

    @Test void missingSourceIsAFallbackAndRespectsGameRule() {
        var hint = plan().best();
        assertEquals(FIND, hint.action());
        assertEquals(BOGGED, hint.subject());
        assertNull(hint.pos());
        bag.put("bow", 1);
        bag.put("brewing_stand", 1);
        bag.put("dragon_breath", 1);
        bag.put("splash_potion#poison", 1);
        bag.put("blaze_powder", 1);
        book.add("lingering_potion#poison", 1, BREW, "brewing_stand", 5,
                one("splash_potion#poison"), one("dragon_breath"), tool("blaze_powder"));
        assertEquals(BREW, plan().best().action());
        mobDrops = false;
        assertTrue(plan().choices().stream().noneMatch(h -> h.subject().equals(BOGGED)));
    }

    @Test void preferRealDropsAndAcceptAllValidProjectileVariants() {
        nearby.put(POISON_ARROW, List.of(MOB, new Point(new BlockPos(8, 0, 0), POISON_ARROW, PICK_UP, "", 1)));
        String arrow = "tipped_arrow#long_poison";
        nearby.put(arrow, List.of(new Point(new BlockPos(2, 0, 0), arrow, PICK_UP, "", 1)));
        assertEquals(PICK_UP, plan().best().action());
        assertEquals(arrow, plan().best().product());
        for (String variant : POISON_ARROWS.options()) {
            bag.clear();
            bag.put(variant, 1);
            assertEquals("bow", plan().best().subject());
            for (String weapon : List.of("bow", "crossbow")) {
                bag.put(weapon, 1);
                assertEquals(PROGRESS, plan().best().action());
                bag.remove(weapon);
            }
        }
    }

    @Test void aReadyBatchDoesNotRequireAnUncertainKill() {
        nearby.put(POISON_ARROW, List.of(MOB));
        bag.putAll(Map.of("bow", 1, "crafting_table", 1, "arrow", 8, "lingering_potion#strong_poison", 1));
        var best = plan().best();
        assertEquals(CRAFT, best.action());
        assertEquals("tipped_arrow#strong_poison", best.product());
    }
}
