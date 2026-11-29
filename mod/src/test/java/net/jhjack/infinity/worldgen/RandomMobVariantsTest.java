package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.worldgen.RandomMobVariants.Climate;
import net.jhjack.infinity.worldgen.RandomMobVariants.Group;
import net.jhjack.infinity.worldgen.RandomMobVariants.Mode;
import net.jhjack.infinity.worldgen.RandomMobVariants.Strategy;
import net.jhjack.infinity.worldgen.RandomMobVariants.Value;
import net.jhjack.infinity.worldgen.RandomMobVariants.VariantTable;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * M35: the generic, data-driven mob variant table and its deterministic formula.
 *
 * <p>The table itself ({@link RandomMobVariants#RESOURCE}) is the contract: every group names a real
 * 26.3 entity, a legal strategy and values that exist (an entity type in
 * {@code BuiltInRegistries.ENTITY_TYPE}, an entry of the corresponding datapack registry, or an enum
 * constant / method of the target entity). Those checks need the vanilla registries, hence the
 * {@code Bootstrap} in {@link #setUp}; the formula/selection checks are pure functions.
 */
class RandomMobVariantsTest {

    /** Vanilla datapack variant registries this table may reference (26.3). */
    private static final Map<String, ResourceKey<?>> KNOWN_VARIANT_REGISTRIES = Map.of(
            "minecraft:pig_variant", Registries.PIG_VARIANT,
            "minecraft:cow_variant", Registries.COW_VARIANT,
            "minecraft:chicken_variant", Registries.CHICKEN_VARIANT,
            "minecraft:wolf_variant", Registries.WOLF_VARIANT,
            "minecraft:cat_variant", Registries.CAT_VARIANT,
            "minecraft:frog_variant", Registries.FROG_VARIANT,
            "minecraft:zombie_nautilus_variant", Registries.ZOMBIE_NAUTILUS_VARIANT);

    /** Entities the user explicitly asked for (docs/research/63). */
    private static final Set<String> REQUIRED_ENTITIES = Set.of(
            "minecraft:creeper", "minecraft:skeleton_horse", "minecraft:zombie",
            "minecraft:skeleton", "minecraft:pig", "minecraft:cow", "minecraft:chicken",
            "minecraft:wolf", "minecraft:cat", "minecraft:frog", "minecraft:zombie_nautilus",
            "minecraft:happy_ghast", "minecraft:horse", "minecraft:llama", "minecraft:parrot",
            "minecraft:rabbit", "minecraft:fox", "minecraft:panda", "minecraft:mooshroom",
            "minecraft:sheep", "minecraft:axolotl", "minecraft:tropical_fish",
            "minecraft:salmon", "minecraft:slime", "minecraft:magma_cube", "minecraft:phantom",
            "minecraft:camel", "minecraft:nautilus", "minecraft:goat");

    private static boolean bootstrapped;
    private static VariantTable table;

    @BeforeAll
    static void setUp() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
        table = RandomMobVariants.table();
    }

    // ---------------------------------------------------------------------------------------
    // Table integrity
    // ---------------------------------------------------------------------------------------

    @Test
    void tableLoadsFromTheJarAndHasEnoughGroups() {
        assertNotNull(table, "the variant table must load");
        assertEquals(RandomMobVariants.RESOURCE, table.source());
        assertTrue(table.size() >= 25,
                "the table must describe at least 25 groups, got " + table.size());
        assertFalse(RandomMobVariants.formula().isBlank());
    }

    @Test
    void everyGroupIsWellFormedAndDocumented() {
        Set<String> ids = new HashSet<>();
        for (Group group : table.groups()) {
            assertTrue(ids.add(group.id()), "duplicate group id " + group.id());
            assertNotNull(group.strategy(), "group " + group.id() + " has no strategy");
            assertTrue(group.values().size() >= 1, "group " + group.id() + " has no values");
            assertNotNull(group.entity());
            assertTrue(group.entity().contains(":"), "entity id " + group.entity());
            assertFalse(group.vanilla().isBlank(),
                    "group " + group.id() + " must document the vanilla acquisition");
            for (Value value : group.values()) {
                assertTrue(value.weight() > 0,
                        "group " + group.id() + " value " + value.id() + " has weight <= 0");
                assertNotNull(value.id());
            }
            switch (group.strategy()) {
                case DATA_VARIANT -> {
                    assertNotNull(group.registry(),
                            "data_variant group " + group.id() + " needs a registry");
                    assertNotNull(group.field(),
                            "data_variant group " + group.id() + " needs a field");
                }
                case SYNCED_FLAG -> assertNotNull(group.field(),
                        "synced_flag group " + group.id() + " needs a field");
                case SETTER -> {
                    assertNotNull(group.method(), "setter group " + group.id() + " needs a method");
                    assertFalse(group.readback().isEmpty(),
                            "setter group " + group.id() + " needs readback getters");
                    assertTrue(group.values().stream().anyMatch(v -> !v.args().isEmpty()),
                            "setter group " + group.id() + " needs value args");
                }
                case ENTITY_REPLACE, BABY -> {
                    // entity ids / the single "baby" value are validated below.
                }
            }
        }
    }

    @Test
    void everyMentionedEntityExistsInTheRegistry() {
        for (Group group : table.groups()) {
            Identifier id = Identifier.parse(group.entity());
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(id);
            assertNotNull(type, "group " + group.id() + " names unknown entity " + id);
            if (group.strategy() == Strategy.ENTITY_REPLACE) {
                for (Value value : group.values()) {
                    Identifier target = Identifier.parse(value.id());
                    assertNotNull(BuiltInRegistries.ENTITY_TYPE.getValue(target),
                            "group " + group.id() + " replaces with unknown entity " + target);
                }
            }
        }
    }

    @Test
    void everyDataVariantValueExistsInItsRegistry() {
        for (Group group : table.groups()) {
            if (group.strategy() != Strategy.DATA_VARIANT) {
                continue;
            }
            ResourceKey<?> expected = KNOWN_VARIANT_REGISTRIES.get(group.registry());
            assertNotNull(expected,
                    "group " + group.id() + " uses unknown datapack registry " + group.registry());
            assertEquals(expected,
                    ResourceKey.createRegistryKey(Identifier.parse(group.registry())),
                    "group " + group.id() + " registry key mismatch for " + group.registry());
            for (Value value : group.values()) {
                Identifier id = Identifier.parse(value.id());
                // The registry entries are datapack JSON (data/<ns>/<registry>/<path>.json), which the
                // game jar carries; a missing resource means the id does not exist in 26.3.
                String resource = "/data/" + id.getNamespace() + "/"
                        + Identifier.parse(group.registry()).getPath() + "/" + id.getPath()
                        + ".json";
                try (InputStream in = RandomMobVariantsTest.class.getResourceAsStream(resource)) {
                    assertNotNull(in, "group " + group.id() + " references missing registry entry "
                            + value.id() + " (no " + resource + ")");
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
            }
        }
    }

    @Test
    void requiredEntitiesAndTheirVariantsAreCovered() {
        Set<String> covered = new HashSet<>();
        for (Group group : table.groups()) {
            covered.add(group.entity());
        }
        for (String entity : REQUIRED_ENTITIES) {
            assertTrue(covered.contains(entity), "missing variant group for " + entity);
        }
        // The user's worked examples must be expressible by this table.
        assertEquals(List.of("minecraft:husk", "minecraft:drowned", "minecraft:zombie_villager"),
                idsOf(table.groupsFor("minecraft:zombie").stream()
                        .filter(Group::replacesEntity).findFirst().orElseThrow()));
        assertEquals(List.of("minecraft:stray", "minecraft:bogged", "minecraft:parched"),
                idsOf(table.groupsFor("minecraft:skeleton").get(0)));
        assertEquals(List.of("minecraft:cold", "minecraft:temperate", "minecraft:warm"),
                idsOf(table.groupsFor("minecraft:pig").get(0)));
        for (String entity : List.of("minecraft:pig", "minecraft:cow", "minecraft:chicken",
                "minecraft:frog")) {
            Group group = table.groupsFor(entity).get(0);
            assertEquals(Strategy.DATA_VARIANT, group.strategy());
            Set<Climate> climates = new HashSet<>();
            for (Value value : group.values()) {
                assertNotNull(value.climate(),
                        "the temperature variant of " + entity + " must be climate tagged");
                climates.add(value.climate());
            }
            assertEquals(Set.of(Climate.COLD, Climate.TEMPERATE, Climate.WARM), climates);
        }
        assertEquals(Strategy.BABY, table.groupsFor("minecraft:happy_ghast").get(0).strategy());
        assertTrue(table.groupsFor("minecraft:axolotl").get(0).values().size() >= 5,
                "the axolotl has 5 vanilla variants");
        assertTrue(table.groupsFor("minecraft:horse").get(0).values().size() >= 7,
                "the horse has 7 vanilla colours");
    }

    // ---------------------------------------------------------------------------------------
    // Formula
    // ---------------------------------------------------------------------------------------

    @Test
    void slotMappingMatchesTheDocumentedTable() {
        assertEquals(Mode.BASE, RandomMobVariants.modeForSlot(0));
        assertEquals(Mode.BASE, RandomMobVariants.modeForSlot(1));
        assertEquals(Mode.BASE, RandomMobVariants.modeForSlot(2));
        assertEquals(Mode.ALWAYS, RandomMobVariants.modeForSlot(3));
        assertEquals(Mode.ALWAYS, RandomMobVariants.modeForSlot(4));
        assertEquals(Mode.MIXED, RandomMobVariants.modeForSlot(5));
        assertEquals(Mode.MIXED, RandomMobVariants.modeForSlot(6));
        assertEquals(Mode.BASE, RandomMobVariants.modeForSlot(7));
        assertEquals(8, RandomMobVariants.SLOT_COUNT);
        assertEquals(RandomMobVariants.SLOT_COUNT,
                RandomMobVariants.BASE_SLOTS + 1 + RandomMobVariants.ALWAYS_SLOTS
                        + RandomMobVariants.MIXED_SLOTS, "one BASE slot comes after MIXED");
        assertThrows(IllegalArgumentException.class, () -> RandomMobVariants.modeForSlot(-1));
        assertThrows(IllegalArgumentException.class, () -> RandomMobVariants.modeForSlot(8));
    }

    @Test
    void groupSaltIsStableAndDistinct() {
        // FNV-1a 64 reference vectors.
        assertEquals(0xaf63dc4c8601ec8cL, RandomMobVariants.groupSalt("a"));
        assertEquals(0x85944171f73967e8L, RandomMobVariants.groupSalt("foobar"));
        assertEquals(RandomMobVariants.groupSalt("pig"), RandomMobVariants.groupSalt("pig"));
        Set<Long> salts = new HashSet<>();
        for (Group group : table.groups()) {
            assertEquals(RandomMobVariants.groupSalt(group.id()), group.salt());
            assertTrue(salts.add(group.salt()),
                    "two groups share the salt of " + group.id() + ": " + group.salt());
        }
    }

    @Test
    void modeAndSeedArePureFunctionsOfTheTriple() {
        for (int id : new int[] {0, 1, 7, 42, 4242, 123456789}) {
            for (int oldId : new int[] {0, 1, 5, 947, -1, Integer.MIN_VALUE + 1}) {
                for (Group group : table.groups()) {
                    assertEquals(RandomMobVariants.modeFor(id, oldId, group),
                            RandomMobVariants.modeFor(id, oldId, group));
                    int slot = RandomMobVariants.slotFor(id, oldId, group);
                    assertEquals(Math.floorMod(RandomMobVariants.seedFor(id, oldId, group), 8L),
                            slot);
                    assertEquals(RandomMobVariants.modeForSlot(slot),
                            RandomMobVariants.modeFor(id, oldId, group));
                    assertEquals(RandomMobVariants.climateFor(id, oldId),
                            RandomMobVariants.climateOfBucket(
                                    RandomMobVariants.climateBucket(id, oldId)));
                    Value value = RandomMobVariants.selectValue(id, oldId, group);
                    assertEquals(value, RandomMobVariants.selectValue(id, oldId, group),
                            "value selection must be deterministic for " + group.id());
                    assertTrue(group.values().contains(value),
                            "selected value must come from the group " + group.id());
                }
            }
        }
    }

    @Test
    void climateBucketsSplitColdTemperateAndWarm() {
        assertEquals(Climate.COLD, RandomMobVariants.climateOfBucket(0));
        assertEquals(Climate.COLD, RandomMobVariants.climateOfBucket(4));
        assertEquals(Climate.TEMPERATE, RandomMobVariants.climateOfBucket(5));
        assertEquals(Climate.TEMPERATE, RandomMobVariants.climateOfBucket(10));
        assertEquals(Climate.WARM, RandomMobVariants.climateOfBucket(11));
        assertEquals(Climate.WARM, RandomMobVariants.climateOfBucket(15));
        assertThrows(IllegalArgumentException.class, () -> RandomMobVariants.climateOfBucket(-1));
        assertThrows(IllegalArgumentException.class, () -> RandomMobVariants.climateOfBucket(16));
        assertEquals(16, RandomMobVariants.CLIMATE_BUCKETS);
        assertEquals(5, RandomMobVariants.COLD_BUCKETS);
        assertEquals(6, RandomMobVariants.TEMPERATE_BUCKETS);

        // 0-4 cold (5/16), 5-10 temperate (6/16), 11-15 warm (5/16).
        Map<Climate, Integer> counts = new EnumMap<>(Climate.class);
        Group group = table.groupsFor("minecraft:pig").get(0);
        int samples = 0;
        for (int dim = 0; dim < 256; dim++) {
            for (int oldId = 0; oldId < 16; oldId++) {
                counts.merge(RandomMobVariants.climateFor(dim, oldId), 1, Integer::sum);
                samples++;
                int bucket = RandomMobVariants.climateBucket(dim, oldId);
                assertTrue(bucket >= 0 && bucket < 16, "bucket " + bucket);
            }
        }
        double cold = counts.getOrDefault(Climate.COLD, 0) / (double) samples;
        double temperate = counts.getOrDefault(Climate.TEMPERATE, 0) / (double) samples;
        double warm = counts.getOrDefault(Climate.WARM, 0) / (double) samples;
        assertTrue(cold > 0.25 && cold < 0.38, "cold share " + cold);
        assertTrue(temperate > 0.30 && temperate < 0.45, "temperate share " + temperate);
        assertTrue(warm > 0.25 && warm < 0.38, "warm share " + warm);
        assertEquals(1.0, cold + temperate + warm, 1e-9);
    }

    @Test
    void climateTaggedGroupsOnlySelectTheMatchingValue() {
        for (String entity : List.of("minecraft:pig", "minecraft:cow", "minecraft:chicken",
                "minecraft:frog", "minecraft:zombie_nautilus")) {
            Group group = table.groupsFor(entity).get(0);
            for (int dim = 0; dim < 64; dim++) {
                for (int oldId = 0; oldId < 16; oldId++) {
                    Climate climate = RandomMobVariants.climateFor(dim, oldId);
                    Value value = RandomMobVariants.selectValue(dim, oldId, group);
                    boolean matchingValueExists = group.values().stream()
                            .anyMatch(candidate -> candidate.climate() == climate);
                    if (matchingValueExists && value.climate() != null) {
                        // A value was available for this bucket: the pick must use it.
                        assertEquals(climate, value.climate(),
                                entity + " picked " + value.id() + " in a " + climate + " biome");
                    } else if (value.climate() != null) {
                        // No value is tagged for this bucket (the zombie nautilus has no cold
                        // variant): the documented fallback keeps every value eligible.
                        assertFalse(matchingValueExists);
                    }
                }
            }
        }
        // The climate is a property of the biome: every temperature group of the same (dimension,
        // biome) picks the same bucket, which is what "a cold biome has cold pigs, cows and frogs"
        // means (and what the vanilla biome tags #spawns_cold_variant_farm_animals do).
        List<String> temperatureGroups = List.of("minecraft:pig", "minecraft:cow",
                "minecraft:chicken", "minecraft:frog");
        for (int dim = 0; dim < 64; dim++) {
            for (int oldId = 0; oldId < 16; oldId++) {
                Climate expected = RandomMobVariants.climateFor(dim, oldId);
                for (String entity : temperatureGroups) {
                    Group group = table.groupsFor(entity).get(0);
                    Value value = RandomMobVariants.selectValue(dim, oldId, group);
                    assertEquals(expected, value.climate(),
                            entity + " in dim " + dim + " biome " + oldId);
                }
            }
        }
        // A group without climate tags keeps all values eligible.
        Group horse = table.groupsFor("minecraft:horse").get(0);
        Set<String> seen = new HashSet<>();
        for (int dim = 0; dim < 128; dim++) {
            seen.add(RandomMobVariants.selectValue(dim, 3, horse).id());
        }
        assertTrue(seen.size() >= 4, "the horse colour selection should use all colours, got "
                + seen);
    }

    @Test
    void modesCoverAllThreeValuesWithTheDocumentedDistribution() {
        Map<Mode, Integer> counts = new EnumMap<>(Mode.class);
        for (int id = 0; id < 400; id++) {
            int oldId = id % 31;
            for (Group group : table.groups()) {
                counts.merge(RandomMobVariants.modeFor(id, oldId, group), 1, Integer::sum);
            }
        }
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        double base = counts.getOrDefault(Mode.BASE, 0) / (double) total;
        double always = counts.getOrDefault(Mode.ALWAYS, 0) / (double) total;
        double mixed = counts.getOrDefault(Mode.MIXED, 0) / (double) total;
        assertTrue(base > 0.45 && base < 0.55, "BASE share " + base);
        assertTrue(always > 0.20 && always < 0.30, "ALWAYS share " + always);
        assertTrue(mixed > 0.20 && mixed < 0.30, "MIXED share " + mixed);
    }

    @Test
    void oneBiomeMixesBaseAndForcedGroups() {
        for (int dim : new int[] {7, 42, 4242}) {
            int forced = 0;
            Set<Mode> modes = new HashSet<>();
            for (Group group : table.groups()) {
                Mode mode = RandomMobVariants.modeFor(dim, 3, group);
                modes.add(mode);
                if (mode != Mode.BASE) {
                    forced++;
                }
            }
            assertEquals(3, modes.size(), "dimension " + dim + " should show all three modes");
            assertTrue(forced >= 2 && forced < table.size(),
                    "dimension " + dim + " should force some but not all groups, got " + forced);
        }
    }

    @Test
    void differentGroupsUseDifferentStreams() {
        boolean separated = false;
        for (int id = 0; id < 64 && !separated; id++) {
            for (int oldId = 0; oldId < 8 && !separated; oldId++) {
                Set<Mode> modes = new HashSet<>();
                for (Group group : table.groups()) {
                    modes.add(RandomMobVariants.modeFor(id, oldId, group));
                }
                separated = modes.size() > 1;
            }
        }
        assertTrue(separated, "the per-group salts must separate the random streams");
    }

    // ---------------------------------------------------------------------------------------
    // Mode semantics / failure policy
    // ---------------------------------------------------------------------------------------

    @Test
    void baseNeverForcesAndAlwaysAlwaysForces() {
        RandomSource random = RandomSource.create(7L);
        for (int i = 0; i < 100; i++) {
            assertFalse(Mode.BASE.forces(random, RandomMobVariants.MIXED_FORCE_CHANCE));
            assertTrue(Mode.ALWAYS.forces(random, RandomMobVariants.MIXED_FORCE_CHANCE));
        }
        assertFalse(Mode.BASE.forces(null, RandomMobVariants.MIXED_FORCE_CHANCE));
        assertTrue(Mode.ALWAYS.forces(null, RandomMobVariants.MIXED_FORCE_CHANCE));
        assertFalse(Mode.MIXED.forces(null, RandomMobVariants.MIXED_FORCE_CHANCE));
    }

    @Test
    void mixedModeForcesAboutHalfOfTheSpawns() {
        RandomSource random = RandomSource.create(424242L);
        int forced = 0;
        int rolls = 4000;
        for (int i = 0; i < rolls; i++) {
            if (Mode.MIXED.forces(random, RandomMobVariants.MIXED_FORCE_CHANCE)) {
                forced++;
            }
        }
        double share = forced / (double) rolls;
        assertTrue(share > 0.46 && share < 0.54, "MIXED should force ~50% but was " + share);
    }

    @Test
    void aBrokenGroupIsDisabledWithoutFailingTheTable() {
        String json = """
                {"schema":1,"groups":[
                  {"id":"good","entity":"minecraft:pig","strategy":"data_variant",
                   "registry":"minecraft:pig_variant","vanilla":"x",
                   "values":[{"id":"minecraft:cold","weight":1}]},
                  {"id":"bad_strategy","entity":"minecraft:pig","strategy":"nope","vanilla":"x",
                   "values":[{"id":"minecraft:cold"}]},
                  {"id":"bad_entity","entity":"not a valid id","strategy":"baby","vanilla":"x",
                   "values":[{"id":"baby"}]},
                  {"id":"bad_registry","entity":"minecraft:pig","strategy":"data_variant",
                   "vanilla":"x","values":[{"id":"minecraft:cold"}]},
                  {"id":"bad_climate","entity":"minecraft:pig","strategy":"data_variant",
                   "registry":"minecraft:pig_variant","vanilla":"x",
                   "values":[{"id":"minecraft:cold","climate":"arctic"}]},
                  {"id":"bad_weight","entity":"minecraft:pig","strategy":"baby","vanilla":"x",
                   "values":[{"id":"baby","weight":0}]}
                ]}""";
        VariantTable parsed = RandomMobVariants.parse(json, "test:broken");
        assertEquals(1, parsed.size(), "only the valid group may survive: "
                + parsed.groups().stream().map(Group::id).toList());
        assertEquals("good", parsed.groups().get(0).id());
    }

    @Test
    void duplicateGroupIdsAreRejected() {
        String json = """
                {"groups":[
                  {"id":"dup","entity":"minecraft:pig","strategy":"baby","vanilla":"x",
                   "values":[{"id":"baby"}]},
                  {"id":"dup","entity":"minecraft:cow","strategy":"baby","vanilla":"x",
                   "values":[{"id":"baby"}]}
                ]}""";
        VariantTable parsed = RandomMobVariants.parse(json, "test:dup");
        assertEquals(1, parsed.size(), "the duplicate id must disable the second group");
    }

    @Test
    void malformedRootFailsLoudly() {
        assertThrows(IllegalArgumentException.class,
                () -> RandomMobVariants.parse("{}", "test:no-groups"));
        assertThrows(IllegalArgumentException.class,
                () -> RandomMobVariants.parse("[]", "test:array"));
    }

    @Test
    void entitiesWithoutAGroupReturnAnEmptyList() {
        assertTrue(RandomMobVariants.groupsFor(net.minecraft.world.entity.EntityTypes.BAT).isEmpty());
        assertTrue(RandomMobVariants.table().groupsFor("minecraft:not_an_entity").isEmpty());
        assertFalse(RandomMobVariants.groupsFor(
                net.minecraft.world.entity.EntityTypes.ZOMBIE).isEmpty());
    }

    @Test
    void describeListsCountsClimateAndASample() {
        String described = RandomMobVariants.describe(4242, 7);
        assertTrue(described.contains("groups=" + table.size()), described);
        assertTrue(described.contains("base="), described);
        assertTrue(described.contains("always="), described);
        assertTrue(described.contains("mixed="), described);
        assertTrue(described.contains("climate="), described);
        assertEquals(described, RandomMobVariants.describe(4242, 7));
        String other = RandomMobVariants.describe(4242, 8);
        assertTrue(other.contains("groups=" + table.size()), other);
    }

    @Test
    void formulaDocumentsTheComponents() {
        String formula = RandomMobVariants.formula();
        assertTrue(formula.contains("FNV1a64"), formula);
        assertTrue(formula.contains("floorMod(seed,8)"), formula);
        assertTrue(formula.contains("0-4 cold"), formula);
        assertTrue(formula.contains("MIXED"), formula);
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private static List<String> idsOf(Group group) {
        List<String> ids = new ArrayList<>();
        for (Value value : group.values()) {
            ids.add(value.id());
        }
        return List.copyOf(new LinkedHashSet<>(ids));
    }
}
