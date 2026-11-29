package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The registry-independent half of M4c: which 26.3 structures a biome id maps to, and the key format
 * the wrappers/sets are registered under.
 *
 * <p>The keys are part of the save format (chunk NBT references structures by key), so they must be
 * stable and derived from the biome id alone — never from the dimension id, never from visit order.
 */
class GeneratedStructureRegistryTest {

    @AfterEach
    void clearProperty() {
        System.clearProperty(GeneratedStructureRegistry.PROPERTY_ENABLED);
    }

    @Test
    void wrapperAndSetKeysAreDerivedFromTheBiomeIdOnly() {
        assertEquals("infinity:gen_123_mineshaft",
                GeneratedStructureRegistry.wrapperKey(123, "mineshaft").identifier().toString());
        assertEquals("infinity:gen_123_mineshaft_set",
                GeneratedStructureRegistry.setKey(123, "mineshaft").identifier().toString());
        assertEquals("infinity:gen_1852123009_village_plains",
                GeneratedStructureRegistry.wrapperKey(1852123009, "village_plains")
                        .identifier().toString());
        // Same biome id => same key, whatever the dimension is.
        assertEquals(GeneratedStructureRegistry.wrapperKey(42, "igloo"),
                GeneratedStructureRegistry.wrapperKey(42, "igloo"));
    }

    @Test
    void legacyStructureIdsKeepTheDrawOrderAndMapShipToThePortStructure() {
        // 15 draws [6, 11, 16] (desert_pyramid, mansion, ship); ship maps to the port's id.
        assertEquals(List.of("desert_pyramid", "mansion", "infinity:ship"),
                GeneratedStructureRegistry.legacyStructureIds(15));
        // 3 draws [3, 0, 11, 1] -> stronghold, mineshaft, mansion, pillager_outpost
        assertEquals(List.of("stronghold", "mineshaft", "mansion", "pillager_outpost"),
                GeneratedStructureRegistry.legacyStructureIds(3));
        assertEquals(List.of("shipwreck"), GeneratedStructureRegistry.legacyStructureIds(0));
    }

    @Test
    void allStructureIdsAreDeterministicUniqueAndZeroToSix() {
        for (int id = 0; id < 300; id++) {
            List<String> ids = GeneratedStructureRegistry.structureIds(id, true);
            assertEquals(ids, GeneratedStructureRegistry.structureIds(id, true));
            assertEquals(ids.size(), new HashSet<>(ids).size(), "duplicate structure id for " + id);
            assertTrue(ids.size() <= RandomStructureSelection.MAX_ALL_STRUCTURES,
                    "biome " + id + " got " + ids.size() + " structures: " + ids);
        }
        // The legacy mode is the faithful 0-4 draw.
        for (int id = 0; id < 300; id++) {
            List<String> ids = GeneratedStructureRegistry.structureIds(id, false);
            assertEquals(ids, GeneratedStructureRegistry.structureIds(id, false));
            assertEquals(ids.size(), new HashSet<>(ids).size(), "duplicate legacy id for " + id);
            assertTrue(ids.size() <= RandomStructureSelection.MAX_STRUCTURES,
                    "legacy biome " + id + " got " + ids.size() + " structures: " + ids);
        }
    }

    @Test
    void everyMappedStructureIdExistsInOneOfTheVanillaIds() {
        // Catch a typo in the table: every modern id must be one this 26.3 ships. The list is the
        // hard-coded expectation, so a rename in a future MC version fails here instead of silently
        // disabling a structure type. It now also covers the M65 modern-only supplement.
        Set<String> known = Set.of(
                // the sixteen 1.16 types that have a 26.3 counterpart
                "mineshaft", "pillager_outpost", "fortress", "stronghold", "jungle_pyramid",
                "ocean_ruin_cold", "desert_pyramid", "igloo", "swamp_hut", "monument", "end_city",
                "mansion", "buried_treasure", "shipwreck", "village_plains", "nether_fossil",
                // M65 modern supplement: four single types + the two variant families the port picks
                // one concrete member of (six ruined-portal looks, six abandoned-camp looks).
                "bastion_remnant", "ancient_city", "trail_ruins", "trial_chambers",
                "ruined_portal", "ruined_portal_desert", "ruined_portal_jungle",
                "ruined_portal_swamp", "ruined_portal_mountain", "ruined_portal_ocean",
                "abandoned_camp_snowy_taiga", "abandoned_camp_taiga",
                "abandoned_camp_old_growth_pine_taiga", "abandoned_camp_old_growth_spruce_taiga",
                "abandoned_camp_pale_garden", "abandoned_camp_birch_forest",
                "abandoned_camp_forest", "abandoned_camp_flower_forest",
                "abandoned_camp_meadow", "abandoned_camp_old_growth_birch_forest",
                "abandoned_camp_dappled_forest", "abandoned_camp_windswept_forest",
                "abandoned_camp_swamp", "abandoned_camp_cherry_grove",
                "abandoned_camp_savanna", "abandoned_camp_bamboo_jungle",
                "abandoned_camp_sparse_jungle", "abandoned_camp_wooded_badlands",
                // M36.2: the remaining 26.3 structure keys (variants of the legacy types).
                "mineshaft_mesa", "shipwreck_beached", "ocean_ruin_warm",
                "village_desert", "village_savanna", "village_snowy", "village_taiga",
                "ruined_portal_nether", "infinity:ship");
        Set<String> seen = new HashSet<>();
        for (int id = 0; id < 5000; id++) {
            seen.addAll(GeneratedStructureRegistry.modernStructureIds(id));
        }
        assertEquals(known, seen, "the tables must cover exactly the 53 mapped ids");
        assertEquals(known.size(), 53);
    }

    @Test
    void everyAllPoolStructureIsReachableAndHasAPlacement() {
        Set<String> seen = new HashSet<>();
        for (int id = 0; id < 3000; id++) {
            for (String modern : GeneratedStructureRegistry.structureIds(id, true)) {
                seen.add(modern);
                assertTrue(GeneratedStructureRegistry.placementSource(modern)
                                != GeneratedStructureRegistry.PlacementSource.NONE,
                        modern + " must have a placement source");
            }
        }
        assertEquals(53, seen.size(), "every all-pool id must be reachable: " + seen);
    }

    @Test
    void enabledSwitchDefaultsToOnAndCanBeTurnedOff() {
        assertTrue(GeneratedStructureRegistry.enabled());
        System.setProperty(GeneratedStructureRegistry.PROPERTY_ENABLED, "false");
        assertFalse(GeneratedStructureRegistry.enabled());
        System.setProperty(GeneratedStructureRegistry.PROPERTY_ENABLED, "true");
        assertTrue(GeneratedStructureRegistry.enabled());
    }
}
