package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The structure draw of a generated biome must be a pure, stable function of the biome id — the
 * client never receives the list, it recomputes the draw when the generator is rebuilt from its
 * codec, so a drift here only shows up much later as "different structures on the client".
 *
 * <p>The replay includes the carver and spawner draws that precede the structure draw in 20w14 (their
 * per-element draws move the stream forward), which is what the golden vectors pin down.
 */
class RandomStructureSelectionTest {

    @Test
    void drawIsDeterministic() {
        for (int id = 0; id < 200; id++) {
            assertEquals(RandomStructureSelection.draw(id), RandomStructureSelection.draw(id),
                    "draw must not depend on anything but the id (" + id + ")");
        }
    }

    @Test
    void countAndUniquenessMatchRandomObjectStream() {
        for (int id = -500; id < 2000; id++) {
            List<Integer> drawn = RandomStructureSelection.draw(id);
            assertTrue(drawn.size() <= RandomStructureSelection.MAX_STRUCTURES,
                    "nextInt(5) yields at most 4 distinct types, got " + drawn.size() + " for " + id);
            assertEquals(drawn.size(), new HashSet<>(drawn).size(), "duplicate type for " + id);
            for (int index : drawn) {
                assertTrue(index >= 0 && index < RandomStructureSelection.STRUCTURE_COUNT,
                        "index " + index + " outside the 1.16 registry for " + id);
            }
        }
    }

    @Test
    void emptyDrawsHappenAndFullDrawsHappen() {
        int empty = 0;
        int full = 0;
        int total = 0;
        int sum = 0;
        for (int id = 0; id < 1500; id++) {
            int size = RandomStructureSelection.draw(id).size();
            total++;
            sum += size;
            if (size == 0) {
                empty++;
            }
            if (size == RandomStructureSelection.MAX_STRUCTURES) {
                full++;
            }
        }
        // nextInt(5) -> 0..4 roughly uniform: ~20% empty, ~20% full, mean ~2.
        assertTrue(empty > total * 0.10 && empty < total * 0.30, "empty ratio " + empty + "/" + total);
        assertTrue(full > total * 0.10 && full < total * 0.30, "full ratio " + full + "/" + total);
        double mean = (double) sum / total;
        assertTrue(mean > 1.6 && mean < 2.4, "mean draw count " + mean);
    }

    @Test
    void mappingTableIsCompleteExceptTheShip() {
        assertEquals(17, RandomStructureSelection.OLD_NAMES.size());
        for (int index = 0; index < RandomStructureSelection.OLD_NAMES.size(); index++) {
            String modern = RandomStructureSelection.modernId(index);
            if (index == 16) {
                assertNull(modern, "20w14's 'ship' has no 26.3 counterpart");
            } else {
                assertNotNull(modern, "missing 26.3 id for " + RandomStructureSelection.oldName(index));
                assertFalse(modern.isEmpty());
            }
        }
        assertEquals("mineshaft", RandomStructureSelection.modernId(0));
        assertEquals("mineshaft", RandomStructureSelection.oldName(0));
        assertEquals("village", RandomStructureSelection.oldName(14));
        assertEquals("village_plains", RandomStructureSelection.modernId(14));
        assertEquals("monument", RandomStructureSelection.modernId(9));
        assertEquals("mansion", RandomStructureSelection.modernId(11));
        assertEquals("jungle_pyramid", RandomStructureSelection.modernId(4));
        assertEquals("ship", RandomStructureSelection.oldName(16));
    }

    @Test
    void unknownIndexesDegradeGracefully() {
        assertNull(RandomStructureSelection.modernId(-1));
        assertNull(RandomStructureSelection.modernId(99));
        assertTrue(RandomStructureSelection.oldName(99).startsWith("unknown("));
    }

    @Test
    void goldenVectorsForKnownBiomeIds() {
        // Frozen from the reference implementation: the 1.16 STRUCTURE_FEATURE indices the original
        // stream produces after replaying the biome/carver/spawner draws. They exist to catch an
        // accidental change of the replay order, which would silently re-roll every existing biome.
        assertAll(
                () -> assertEquals(List.of(13), RandomStructureSelection.draw(0)),
                () -> assertEquals(List.of(15), RandomStructureSelection.draw(1)),
                () -> assertEquals(List.of(), RandomStructureSelection.draw(4242)),
                () -> assertEquals(List.of(3, 0, 11, 1), RandomStructureSelection.draw(3)),
                () -> assertEquals(List.of(13), RandomStructureSelection.draw(1852123009)),
                // 16 = 20w14's 'ship': drawn, but has no 26.3 counterpart (skipped at registration).
                () -> assertEquals(List.of(6, 11, 16), RandomStructureSelection.draw(15)));
    }

    @Test
    void everyStructureTypeIsReachable() {
        Set<Integer> seen = new HashSet<>();
        int draws = 0;
        for (int id = 0; id < 500; id++) {
            for (int index : RandomStructureSelection.draw(id)) {
                seen.add(index);
                draws++;
            }
        }
        // Over 500 biomes every one of the 17 types should show up at least once; if the replay were
        // wrong (e.g. the carver/spawner draws skipped), the distribution would collapse.
        assertEquals(RandomStructureSelection.STRUCTURE_COUNT, seen.size(),
                "not every structure type was drawn over 500 biomes: " + seen);
        assertTrue(draws > 700, "unexpectedly few draws: " + draws);
    }

    // ---------------------------------------------------------------------------------------
    // M65: modern-only supplement
    // ---------------------------------------------------------------------------------------

    @Test
    void modernOnlyIsDeterministicDistinctAndResolved() {
        Set<String> allowedFamilies = new HashSet<>(RandomStructureSelection.MODERN_CANDIDATES);
        Set<String> allowedIds = new HashSet<>(allowedFamilies);
        allowedIds.addAll(RandomStructureSelection.RUINED_PORTAL_VARIANTS);
        allowedIds.addAll(RandomStructureSelection.ABANDONED_CAMP_VARIANTS);

        for (int id = -500; id < 2000; id++) {
            List<String> first = RandomStructureSelection.modernOnly(id);
            assertEquals(first, RandomStructureSelection.modernOnly(id),
                    "modernOnly must be a pure function of the biome id (" + id + ")");
            assertTrue(first.size() <= RandomStructureSelection.MAX_MODERN_STRUCTURES,
                    "at most " + RandomStructureSelection.MAX_MODERN_STRUCTURES + " ids, got " + first);
            assertEquals(first.size(), new HashSet<>(first).size(), "duplicate id for " + id);
            for (String modern : first) {
                assertTrue(allowedIds.contains(modern), id + " produced an unknown id " + modern);
                if (modern.startsWith("ruined_portal")) {
                    assertTrue(RandomStructureSelection.RUINED_PORTAL_VARIANTS.contains(modern),
                            id + " ruined portal variant not in the reviewed list: " + modern);
                }
                if (modern.startsWith("abandoned_camp")) {
                    assertTrue(RandomStructureSelection.ABANDONED_CAMP_VARIANTS.contains(modern),
                            id + " produced an unknown abandoned camp look " + modern);
                }
            }
        }
    }

    @Test
    void modernOnlySpreadsOverTheSixCandidatesAndTheirVariants() {
        int[] sizes = new int[RandomStructureSelection.MAX_MODERN_STRUCTURES + 1];
        Set<String> families = new java.util.TreeSet<>();
        Set<String> portalVariants = new java.util.TreeSet<>();
        Set<String> campVariants = new java.util.TreeSet<>();
        int ids = 3000;
        for (int id = 0; id < ids; id++) {
            List<String> modern = RandomStructureSelection.modernOnly(id);
            sizes[modern.size()]++;
            for (String drawn : modern) {
                if (drawn.startsWith("ruined_portal")) {
                    families.add("ruined_portal");
                    portalVariants.add(drawn);
                } else if (drawn.startsWith("abandoned_camp")) {
                    families.add("abandoned_camp");
                    campVariants.add(drawn);
                } else {
                    families.add(drawn);
                }
            }
        }
        System.out.println("[modernstruct-test] sizes=" + java.util.Arrays.toString(sizes)
                + " families=" + families + " portalVariants=" + portalVariants
                + " campVariants=" + campVariants);
        // 0/1/2 are roughly uniform (a third each); with 3000 ids none of them may be a corner case.
        for (int size = 0; size < sizes.length; size++) {
            assertTrue(sizes[size] > ids / 5,
                    "count " + size + " occurred only " + sizes[size] + "/" + ids);
        }
        assertEquals(ids, sizes[0] + sizes[1] + sizes[2]);
        // Every candidate family and every resolved variant is reachable over a few thousand biomes.
        // `ruined_portal_nether` is one of the seven portal looks, not a separate family.
        java.util.Set<String> expectedFamilies =
                new java.util.HashSet<>(RandomStructureSelection.MODERN_CANDIDATES);
        expectedFamilies.remove("ruined_portal_nether");
        assertEquals(expectedFamilies, families);
        assertEquals(new java.util.HashSet<>(RandomStructureSelection.RUINED_PORTAL_VARIANTS),
                portalVariants, "not every ruined-portal look is reachable");
        assertEquals(new java.util.HashSet<>(RandomStructureSelection.ABANDONED_CAMP_VARIANTS),
                campVariants, "not every abandoned-camp look is reachable");
    }

    @Test
    void modernStructureSeedIsIndependentPerIdAndSlot() {
        // A tiny sanity net: adjacent ids/slots must not share a stream (that would make the
        // supplement repeat between neighbouring biomes) and the stream must be stable.
        Set<Long> seeds = new HashSet<>();
        for (int id = 0; id < 100; id++) {
            for (int slot = 0; slot < 10; slot++) {
                long seed = RandomStructureSelection.modernStructureSeed(id, slot);
                seeds.add(seed);
                assertEquals(seed, RandomStructureSelection.modernStructureSeed(id, slot));
            }
        }
        assertEquals(1000, seeds.size(), "the modern structure stream must be collision-free here");
        // The salt is "MODERNSTRUCT" (first eight ASCII bytes), i.e. distinct from the other coins.
        assertEquals(0x4D4F4445524E5354L, RandomStructureSelection.MODERN_STRUCTURE_SALT);
        assertNotEquals(RandomStructureSelection.MODERN_STRUCTURE_SALT,
                net.jhjack.infinity.worldgen.random.ModernFeatures.MODERN_SALT);
    }

    @Test
    void modernSupplementKeepsTheLegacyDrawUnchanged() {
        // The supplement has its own stream; these are the frozen pre-M65 values (the same list the
        // golden test asserts). If the supplement ever consumed the legacy Random, this fails first.
        assertAll(
                () -> assertEquals(List.of(13), RandomStructureSelection.draw(0)),
                () -> assertEquals(List.of(15), RandomStructureSelection.draw(1)),
                () -> assertEquals(List.of(), RandomStructureSelection.draw(4242)),
                () -> assertEquals(List.of(3, 0, 11, 1), RandomStructureSelection.draw(3)),
                () -> assertEquals(List.of(13), RandomStructureSelection.draw(1852123009)),
                () -> assertEquals(List.of(6, 11, 16), RandomStructureSelection.draw(15)));
    }
}
