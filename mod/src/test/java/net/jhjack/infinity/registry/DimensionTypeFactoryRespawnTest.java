package net.jhjack.infinity.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.attribute.BedRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The two bed/anchor branches of a random dimension type.
 *
 * <p>20w14's {@code GeneratedDimension#mayRespawn()} is {@code false}, so a bed explodes; a charged
 * respawn anchor only works in {@code DimensionType.NETHER}, so it explodes in every generated
 * dimension too. {@code bedAndAnchorRespawn=false} must reproduce exactly that, while
 * {@code bedAndAnchorRespawn=true} swaps to the overworld bed rule
 * ({@code can_set_spawn=ALWAYS}, sleeping still needs darkness) and enables the anchor.
 *
 * <p>{@code DimensionTypeFactory#respawnRulesFor} is the pure branch both {@code create} and
 * {@code /infinity info} read, so this test pins the attribute triple without a dimension registry.
 */
class DimensionTypeFactoryRespawnTest {

    private static boolean bootstrapped;

    @BeforeAll
    static void bootstrap() {
        if (!bootstrapped) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            bootstrapped = true;
        }
    }

    @Test
    @DisplayName("bedAndAnchorRespawn=false is 20w14/1.16: bed and anchor explode")
    void faithfulModeExplodesBoth() {
        DimensionTypeFactory.RespawnRules rules = DimensionTypeFactory.respawnRulesFor(false);

        assertSame(BedRule.DESTROY_ON_USE, rules.bedRule(), "faithful bed rule");
        assertSame(BedRule.DESTROY_ON_USE, rules.strawBedRule(), "faithful straw bed rule");
        assertFalse(rules.respawnAnchorWorks(), "faithful anchor disabled");

        // The nether rule: can_set_spawn = NEVER, can_sleep = NEVER, destroy_on_use = true.
        assertEquals(BedRule.Rule.NEVER, rules.bedRule().canSetSpawn(), "no spawn from a bed");
        assertEquals(BedRule.Rule.NEVER, rules.bedRule().canSleep(), "no sleeping");
        assertTrue(rules.bedRule().destroyOnUse(), "the bed is removed and exploded");
    }

    @Test
    @DisplayName("bedAndAnchorRespawn=true is the overworld rule: bed sets spawn, anchor works")
    void optInModeAllowsSpawn() {
        DimensionTypeFactory.RespawnRules rules = DimensionTypeFactory.respawnRulesFor(true);

        assertSame(BedRule.CAN_SLEEP_WHEN_DARK, rules.bedRule(), "overworld bed rule");
        assertSame(BedRule.CAN_SLEEP_WHEN_DARK, rules.strawBedRule(), "a straw bed is a bed");
        assertTrue(rules.respawnAnchorWorks(), "anchor enabled");

        assertEquals(BedRule.Rule.ALWAYS, rules.bedRule().canSetSpawn(),
                "a bed always sets the spawn point");
        assertEquals(BedRule.Rule.WHEN_DARK, rules.bedRule().canSleep(),
                "sleeping still needs darkness");
        assertFalse(rules.bedRule().destroyOnUse(), "the bed is not destroyed");
    }

    @Test
    @DisplayName("the two modes differ in all three attributes")
    void modesAreDistinct() {
        DimensionTypeFactory.RespawnRules faithful = DimensionTypeFactory.respawnRulesFor(false);
        DimensionTypeFactory.RespawnRules optIn = DimensionTypeFactory.respawnRulesFor(true);

        assertEquals(BedRule.Rule.NEVER, faithful.bedRule().canSetSpawn());
        assertEquals(BedRule.Rule.ALWAYS, optIn.bedRule().canSetSpawn());
        assertFalse(faithful.respawnAnchorWorks());
        assertTrue(optIn.respawnAnchorWorks());
        assertFalse(faithful.bedRule().equals(optIn.bedRule()));
        assertFalse(faithful.strawBedRule().equals(optIn.strawBedRule()));
    }
}
