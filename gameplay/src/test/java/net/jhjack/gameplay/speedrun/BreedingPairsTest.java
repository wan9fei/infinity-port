package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class BreedingPairsTest {
    private static final String ANY = "^minecraft:husbandry/breed_an_animal";
    private static final String SHEEP = "^infinity_bingo:bac/animal/mary_had_a_little_lamb";
    private static final BlockPos NEAR = BlockPos.ZERO.east();
    private static final BlockPos FAR = NEAR.east(3);
    private final BreedingPairs pairs = new BreedingPairs();
    private final Map<BlockPos, Integer> ids = new IdentityHashMap<>();
    private final Map<String, BlockPos> blocks = new HashMap<>();
    private final Routes routes = new Routes();

    BreedingPairsTest() {
        routes.activity("minecraft:husbandry/breed_an_animal",
                new Activity(List.of("$pair_cow"), List.of(Input.of("wheat", 2)), ""));
        routes.activity("animal/mary_had_a_little_lamb",
                new Activity(List.of("$pair_sheep"), List.of(Input.of("wheat", 2)), ""));
    }

    private void ready(String mob, int id, BlockPos pos) {
        pairs.observe(mob, SceneScan.entityPosition(ids, pos, id), id, pos.distSqr(BlockPos.ZERO), 0, true, false);
    }

    private Hint plan(String goal, Map<String, Integer> bag) {
        var planner = new RunPlanner(routes, new View(bag, Map.of(), blocks, BlockPos.ZERO));
        return planner.plan(new Goal(4, "", "", List.of(new Target(goal, 1)), 1)).best();
    }

    @Test void chooseTwoNearestOfTheSpeciesWithMatchingFood() {
        ready("!pig", 15, FAR.east());
        ready("!pig", 16, FAR);
        ready("!pig", 17, NEAR);
        ready("!cow", 18, NEAR);
        ready("!cow", 19, FAR);
        pairs.finish(blocks);
        var main = plan(ANY, Map.of("potato", 1, "carrot", 1));
        var other = pairs.partner(main);
        assertEquals("$pair_pig", main.subject());
        assertEquals(17, ids.get(main.pos()));
        assertEquals(16, ids.get(other.pos()));
        assertEquals("!pig", other.subject());
        assertEquals(Action.PROGRESS, other.action());
        assertEquals(main.target(), other.target());
        assertEquals(main.slot(), other.slot());
    }

    @Test void distinctIdsSurviveEvenWhenSharingTheSameBlockPositionObject() {
        ready("!sheep", 92, NEAR);
        ready("!sheep", 91, NEAR);
        pairs.finish(blocks);
        var main = plan(SHEEP, Map.of("wheat", 2));
        var other = pairs.partner(main);
        assertEquals(main.pos(), other.pos());
        assertNotSame(main.pos(), other.pos());
        assertEquals(91, ids.get(main.pos()));
        assertEquals(92, ids.get(other.pos()));
        assertEquals("!sheep", other.subject());
    }

    @Test void noPairForASingleAdultWithBabiesCooldownOrOtherSpecies() {
        ready("!cow", 1, NEAR);
        ready("!cow", 1, FAR);
        ready("!sheep", 2, FAR);
        pairs.observe("!cow", NEAR, 3, 1, -10, true, false);
        pairs.observe("!cow", NEAR, 4, 1, 6000, true, false);
        pairs.observe("!cow", NEAR, 5, 1, 0, false, false);
        pairs.finish(blocks);
        assertFalse(blocks.containsKey("$pair_cow"));
        var main = plan(ANY, Map.of("wheat", 2));
        assertEquals(Action.FIND, main.action());
        assertNull(pairs.partner(main));
    }

    @Test void firstFeedingKeepsBothTargetsAndOnlyOnePortionOfFood() {
        ready("!sheep", 1, NEAR);
        ready("!sheep", 2, NEAR.east());
        pairs.observe("!sheep", FAR, 3, 16, 0, false, true);
        pairs.finish(blocks);
        for (var goal : List.of(ANY, SHEEP)) {
            var main = plan(goal, Map.of("wheat", 1));
            assertEquals(Action.PROGRESS, main.action());
            assertSame(NEAR, main.pos());
            assertSame(FAR, pairs.partner(main).pos());
            var missing = plan(goal, Map.of());
            assertEquals(Action.FIND, missing.action());
            assertEquals(1, missing.count());
            assertNull(pairs.partner(missing));
        }
    }

    @Test void twoFedAnimalsNeedNoMoreFoodAndUnrelatedActionsGetNoPartner() {
        pairs.observe("!cow", NEAR, 1, 1, 0, false, true);
        pairs.observe("!cow", FAR, 2, 16, 0, false, true);
        pairs.finish(blocks);
        var main = plan(ANY, Map.of());
        assertSame(FAR, pairs.partner(main).pos());
        assertNull(pairs.partner(null));
        assertNull(pairs.partner(new Hint(4, ANY, Action.FIND, "$pair_cow", ANY, 1, "", NEAR, 1, 0)));
        assertNull(pairs.partner(new Hint(4, ANY, Action.PROGRESS, "$pair_cow", ANY, 1, "", FAR, 1, 0)));
        assertNull(pairs.partner(new Hint(4, ANY, Action.PROGRESS, "!cow", ANY, 1, "", NEAR, 1, 0)));
        assertNull(pairs.partner(new Hint(4, ProgressRoutes.TWO_BIRDS, Action.PROGRESS,
                "$pair_phantom", ProgressRoutes.TWO_BIRDS, 1, "", NEAR, 1, 0)));
    }
}
