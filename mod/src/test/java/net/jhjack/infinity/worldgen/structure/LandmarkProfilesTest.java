package net.jhjack.infinity.worldgen.structure;

import static net.jhjack.infinity.worldgen.structure.LandmarkProfiles.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.worldgen.RandomStructureSelection;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class LandmarkProfilesTest {
    @AfterEach void reset() { TuningSupport.clearOverrides(); }

    @Test void coversEveryVanillaKeyWithStableSharedVariantGrids() throws IllegalAccessException {
        var expected = new HashSet<String>();
        for (var field : BuiltinStructures.class.getFields()) {
            if (field.getType() == ResourceKey.class) {
                var key = (ResourceKey<?>) field.get(null);
                expected.add(key.identifier().getPath());
            }
        }
        assertEquals(52, expected.size());
        assertEquals(expected.stream().sorted().toList(), TYPES);
        assertEquals(22, TYPES.stream().map(LandmarkProfiles::salt).distinct().count());
        for (String type : TYPES) {
            assertTrue(salt(type) > 0);
            assertTrue(separation(type) > 0 && separation(type) < spacing(type), type);
        }
        for (String prefix : List.of("abandoned_camp_", "village_", "ruined_portal",
                "shipwreck", "ocean_ruin_", "mineshaft")) {
            var family = TYPES.stream().filter(type -> type.startsWith(prefix)).toList();
            assertTrue(family.size() >= 2);
            assertEquals(1, family.stream().map(LandmarkProfiles::salt).distinct().count());
            assertEquals(1, family.stream().map(LandmarkProfiles::spacing).distinct().count());
            assertEquals(1, family.stream().map(LandmarkProfiles::separation).distinct().count());
        }
        assertEquals(4, spacing("abandoned_camp_forest"));
        assertTrue((separation("village_taiga") + 1) * 16 >= 2 * (80 + 8));
        assertTrue((separation("trial_chambers") + 1) * 16 >= 2 * (116 + 8));
        assertThrows(IllegalArgumentException.class, () -> spacing("infinity:ship"));
    }

    @Test void preservesGeneratedBiomeDrawAndDoesNotTreatVanillaKeysAsGeneratedIds() {
        for (int id = -256; id < 256; id++) {
            var expected = RandomStructureSelection.allStructures(id).stream()
                    .filter(type -> !type.equals(RandomStructureSelection.SHIP_MODERN_ID)).toList();
            for (long seed : new long[]{-17L, 5600263L}) {
                var actual = rules(seed, "_generated:" + id);
                assertEquals(expected, actual.stream().map(Rule::type).toList());
                assertEquals(actual.size(), actual.stream().map(Rule::type).distinct().count());
            }
        }
        var plains = new HashSet<List<Rule>>();
        var cherry = new HashSet<List<Rule>>();
        for (long seed = 0; seed < 32; seed++) {
            plains.add(rules(seed, "minecraft:plains"));
            cherry.add(rules(seed, "minecraft:cherry_grove"));
        }
        assertTrue(plains.size() > 16);
        assertTrue(cherry.size() > 16);
        assertNotEquals(plains, cherry);
        for (String key : List.of("_generated:202", "minecraft:plains", "minecraft:cherry_grove")) {
            assertEquals(rules(43, key), rules(43, key));
            assertThrows(UnsupportedOperationException.class, () -> rules(43, key).clear());
        }
        TuningSupport.override("structure.all.count.max", 0);
        assertTrue(rules(43, "_generated:202").isEmpty());
        assertTrue(rules(43, "minecraft:plains").isEmpty());
    }

    @Test void allThreeModesReachEveryStructureAndDenseCampsStayPossible() {
        // Exercise more families per seed without changing the family/variant selection algorithm.
        TuningSupport.override("structure.all.count.min", 22);
        TuningSupport.override("structure.all.count.max", 22);
        var modes = new HashMap<String, EnumSet<LandmarkMode>>();
        var campChances = new HashSet<Integer>();
        for (int id = 0; id < 4096; id++) {
            for (Rule rule : rules(5600263L, "_generated:" + id)) {
                modes.computeIfAbsent(rule.type(), k -> EnumSet.noneOf(LandmarkMode.class)).add(rule.mode());
                assertTrue(rule.chance() > 0 && rule.chance() <= 100);
                if (rule.type().startsWith("abandoned_camp_")) campChances.add(rule.chance());
                if (spacing(rule.type()) >= 18) assertTrue(rule.chance() <= 72);
            }
        }
        assertEquals(Set.copyOf(TYPES), modes.keySet());
        modes.forEach((type, selected) -> assertEquals(EnumSet.allOf(LandmarkMode.class), selected, type));
        assertTrue(campChances.stream().anyMatch(chance -> chance <= 30));
        assertTrue(campChances.stream().anyMatch(chance -> chance >= 90));
    }

    @Test void denseProfilesAreRareDeterministicAndHaveOneFamilyWithinTheExistingBudget() {
        var counts = new HashMap<Integer, Integer>();
        int featured = 0;
        for (int id = 0; id < 10000; id++) {
            String key = "_generated:" + id;
            var draw = rules(5600263L, key);
            var actual = regionalRules(5600263L, key);
            assertTrue(actual.size() <= draw.size());
            var dense = actual.stream().filter(Rule::dense).toList();
            if (dense.isEmpty()) {
                assertEquals(draw, actual);
                continue;
            }
            assertEquals(1, dense.size());
            var rule = dense.getFirst();
            int family = salt(rule.type());
            assertEquals(1, actual.stream().filter(r -> salt(r.type()) == family).count());
            assertEquals(actual, regionalRules(5600263L, key));
            assertNotEquals(RegionalLandmarks.setName(rule.type(), rule.mode(), false),
                    RegionalLandmarks.setName(rule.type(), rule.mode(), true));
            counts.merge(family, 1, Integer::sum);
            featured++;
        }
        assertTrue(featured >= 900 && featured <= 1200, counts.toString());
        assertEquals(4, counts.size());
        assertTrue(counts.values().stream().allMatch(n -> n >= 200 && n <= 340), counts.toString());
    }

    @Test void denseGridsAreSeparateFromOrdinaryStructuresAndHonourDisabledContent() {
        // Real generator seeds and single-biome keys from four illustrative dimension plans.
        var samples = List.of(
                new Rule("abandoned_camp_dappled_forest", LandmarkMode.SURFACE, 100, true),
                new Rule("ruined_portal_mountain", LandmarkMode.SURFACE, 100, true),
                new Rule("village_taiga", LandmarkMode.SURFACE, 85, true),
                new Rule("desert_pyramid", LandmarkMode.FLOATING, 100, true));
        long[] seeds = {-1206893942L, -1395100400L, -504110837L, -1720034010L};
        String[] keys = {"_generated:1439139957", "minecraft:stony_peaks", "_generated:552584379",
                "_generated:1943820550"};
        for (int i = 0; i < samples.size(); i++) {
            var sample = samples.get(i);
            assertTrue(regionalRules(seeds[i], keys[i]).contains(sample), sample.type());
            assertTrue(sample.spacing() < spacing(sample.type()));
            int accepted = 0;
            for (int x = -16; x < 16; x += sample.spacing()) {
                for (int z = -16; z < 16; z += sample.spacing()) {
                    if (sample.accepts(seeds[i], x, z)) accepted++;
                }
            }
            if (sample.type().startsWith("village_")) {
                assertTrue(accepted > 800 && accepted <= 935, Integer.toString(accepted));
            } else {
                assertEquals(256, accepted);
            }
        }
        assertThrows(IllegalArgumentException.class, () ->
                new Rule("ancient_city", LandmarkMode.SURFACE, 100, true));
        TuningSupport.override("structure.weight.ruinedPortal", 0);
        assertFalse(regionalRules(seeds[1], keys[1]).contains(samples.get(1)));
        TuningSupport.override("structure.all.count.max", 0);
        for (int i = 0; i < samples.size(); i++) assertTrue(regionalRules(seeds[i], keys[i]).isEmpty());
    }

    @Test void candidateAcceptanceIsRepeatableAndIndependentOfChunkVisitOrder() {
        String type = "abandoned_camp_bamboo_jungle";
        var mode = LandmarkMode.FLOATING;
        assertThrows(IllegalArgumentException.class, () -> new Rule(type, mode, -1));
        assertThrows(IllegalArgumentException.class, () -> new Rule(type, mode, 101));
        var never = new Rule(type, mode, 0);
        var half = new Rule(type, mode, 50);
        var always = new Rule(type, mode, 100);
        int hits = 0, different = 0;
        for (int x = -32; x < 32; x++) for (int z = -32; z < 32; z++) {
            assertFalse(never.accepts(-11, x, z));
            assertTrue(always.accepts(-11, x, z));
            boolean accepted = half.accepts(-11, x, z);
            if (accepted) hits++;
            if (half.accepts(11, x, z) != accepted) different++;
            assertEquals(accepted, half.accepts(-11, x, z));
        }
        assertTrue(hits > 1800 && hits < 2300);
        assertTrue(different > 1800 && different < 2300);
    }
}
