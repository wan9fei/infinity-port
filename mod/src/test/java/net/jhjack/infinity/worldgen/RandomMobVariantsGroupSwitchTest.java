package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.worldgen.RandomMobVariants.Group;
import net.jhjack.infinity.worldgen.RandomMobVariants.Strategy;
import net.jhjack.infinity.worldgen.RandomMobVariants.VariantTable;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M39: the {@code nautilus -> zombie_nautilus} {@code entity_replace} group is opt-in.
 *
 * <p>{@code data/infinity/mob_variants.json} has no switch field of its own, so the M39 fix adds one
 * generic field ({@code "enabledBy": "<config key>"}): a group that names a key is <b>off by
 * default</b> and is only applied when that key is true. The tests pin:
 *
 * <ol>
 *   <li>both nautilus groups still parse (the {@code zombie_nautilus} {@code data_variant} group is
 *       <i>not</i> the fix target and keeps running);</li>
 *   <li>the entity-replacement group is disabled by default and enabled by
 *       {@code randomMobs.zombieNautilusVariant=true};</li>
 *   <li>the generic field is parsed and validated (empty key = broken group, unknown key = off);</li>
 *   <li>the table summary reports the disabled group so {@code /infinity varianttest} is honest.</li>
 * </ol>
 */
class RandomMobVariantsGroupSwitchTest {

    private static final String VARIANT_KEY = "randomMobs.zombieNautilusVariant";
    private static final String NAUTILUS = "minecraft:nautilus";
    private static final String ZOMBIE_NAUTILUS = "minecraft:zombie_nautilus";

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

    @AfterEach
    void clearTuning() {
        TuningSupport.clearOverrides();
        RandomMobVariants.reload();
        table = RandomMobVariants.table();
    }

    @Test
    @DisplayName("the nautilus -> zombie_nautilus group is marked with the config switch")
    void nautilusGroupCarriesTheSwitch() {
        List<Group> groups = table.groupsFor(NAUTILUS);
        assertEquals(1, groups.size(), "the nautilus must keep exactly one group");
        Group replace = groups.get(0);
        assertEquals(Strategy.ENTITY_REPLACE, replace.strategy());
        assertEquals(VARIANT_KEY, replace.enabledBy());
        assertTrue(replace.hasSwitch());
        assertEquals(List.of(ZOMBIE_NAUTILUS), replace.values().stream()
                .map(value -> value.id()).toList());

        // The zombie_nautilus data_variant group is a different thing: it must NOT be switched off
        // (it only affects zombie nautilus entities, e.g. the vanilla Drowned-jockey path).
        List<Group> zombieGroups = table.groupsFor(ZOMBIE_NAUTILUS);
        assertEquals(1, zombieGroups.size(), "the zombie_nautilus variant group must stay");
        Group dataVariant = zombieGroups.get(0);
        assertEquals(Strategy.DATA_VARIANT, dataVariant.strategy());
        assertNull(dataVariant.enabledBy(),
                "only the nautilus -> zombie_nautilus replacement is opt-in, not the zombie's own"
                        + " temperature variants");
        assertFalse(dataVariant.hasSwitch());
    }

    @Test
    @DisplayName("the group is off by default and on with randomMobs.zombieNautilusVariant=true")
    void groupIsOffByDefaultAndOptIn() {
        Group group = table.groupsFor(NAUTILUS).get(0);
        assertFalse(RandomMobVariants.isGroupEnabled(group),
                "the entity_replace group must default to disabled");
        assertFalse(ContentTuning.zombieNautilusVariant(),
                "the config key must default to false");

        TuningSupport.override(VARIANT_KEY, true);
        assertTrue(RandomMobVariants.isGroupEnabled(group),
                "randomMobs.zombieNautilusVariant=true must enable the group");

        // Every group without a switch stays enabled in both states.
        for (Group other : table.groups()) {
            if (!other.hasSwitch()) {
                assertTrue(RandomMobVariants.isGroupEnabled(other),
                        "unswitched group must always run: " + other.id());
            }
        }
    }

    @Test
    @DisplayName("the generic enabledBy field is parsed, validated and opt-in")
    void enabledByIsGenericAndValidated() {
        String json = """
                {"groups":[
                  {"id":"switched","entity":"minecraft:pig","strategy":"baby","vanilla":"x",
                   "enabledBy":"test.switch.off","values":[{"id":"baby"}]},
                  {"id":"empty","entity":"minecraft:pig","strategy":"baby","vanilla":"x",
                   "enabledBy":"  ","values":[{"id":"baby"}]},
                  {"id":"plain","entity":"minecraft:cow","strategy":"baby","vanilla":"x",
                   "values":[{"id":"baby"}]}
                ]}""";
        VariantTable parsed = RandomMobVariants.parse(json, "test:switches");
        assertEquals(2, parsed.size(),
                "the empty enabledBy must disable that group only: "
                        + parsed.groups().stream().map(Group::id).toList());

        Group switched = parsed.groupsFor("minecraft:pig").get(0);
        assertEquals("test.switch.off", switched.enabledBy());
        assertFalse(RandomMobVariants.isGroupEnabled(switched),
                "an unknown/absent key defaults to off (opt-in)");
        TuningSupport.override("test.switch.off", true);
        assertTrue(RandomMobVariants.isGroupEnabled(switched));
        TuningSupport.override("test.switch.off", false);
        assertFalse(RandomMobVariants.isGroupEnabled(switched));

        Group plain = parsed.groupsFor("minecraft:cow").get(0);
        assertNull(plain.enabledBy());
        assertTrue(RandomMobVariants.isGroupEnabled(plain));
    }

    @Test
    @DisplayName("the variant summary reports the disabled group")
    void describeReportsDisabledGroups() {
        RandomMobVariants.reload();
        String described = RandomMobVariants.describe(4242, 7);
        assertTrue(described.contains("groups=" + RandomMobVariants.table().size()), described);
        assertTrue(described.contains("disabled=1"),
                "the off nautilus group must be reported as disabled: " + described);
        assertFalse(described.contains("nautilus="),
                "a disabled group must not show up in the forced sample: " + described);
    }

    @Test
    @DisplayName("the fix does not remove the groups: the table keeps both nautilus entries")
    void tableStillCoversBothNautilusEntities() {
        assertNotNull(table.groupsFor(NAUTILUS));
        assertNotNull(table.groupsFor(ZOMBIE_NAUTILUS));
        assertTrue(table.size() >= 25, "the table must keep its 25+ documented groups");
        assertEquals(RandomMobVariants.RESOURCE, table.source());
    }
}
