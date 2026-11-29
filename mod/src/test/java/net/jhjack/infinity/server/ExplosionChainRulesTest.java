package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.config.TuningSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The pure TNT-chain decision ({@link ExplosionChainRules}): the mixin calls exactly this predicate,
 * so the truth table is the contract of "explosions never prime TNT by default".
 *
 * <p>Four combinations cover the two inputs (the {@code explosion.tntChain} switch and the
 * {@code tntExplodes} gamerule, see {@code ExplosionChainRules}'s javadoc). The two
 * {@code false ==} rows are the user-visible default; the {@code true/true} row is the 26.3 vanilla
 * behaviour restored by the config key; the {@code true/false} row is vanilla's own gamerule gate,
 * which must continue to win.
 */
class ExplosionChainRulesTest {

    @BeforeEach
    void clear() {
        TuningSupport.clearOverrides();
    }

    @AfterEach
    void clearAfter() {
        TuningSupport.clearOverrides();
    }

    @Test
    @DisplayName("default configuration: an explosion never primes TNT")
    void defaultDisablesTheChain() {
        assertFalse(ExplosionChainRules.allowPriming(false, true),
                "chain off + gamerule on -> no priming (the user's item 3)");
        assertFalse(ExplosionChainRules.allowPriming(false, false),
                "chain off + gamerule off -> no priming");
        // And the production wiring of the switch is the same decision:
        assertFalse(ExplosionChainRules.allowPriming(ExplosionTuning.tntChain(), true));
        assertFalse(ExplosionChainRules.allowPriming(ExplosionTuning.chainEnabled(), true));
    }

    @Test
    @DisplayName("explosion.tntChain=true restores the 26.3 priming path")
    void enablingRestoresVanilla() {
        assertTrue(ExplosionChainRules.allowPriming(true, true),
                "chain on + gamerule on -> vanilla TntBlock#wasExploded spawns a primed TNT");
        TuningSupport.override(ExplosionTuning.TNT_CHAIN_KEY, true);
        assertTrue(ExplosionChainRules.allowPriming(ExplosionTuning.tntChain(), true));
    }

    @Test
    @DisplayName("the tntExplodes gamerule still wins when the chain switch is on")
    void gameruleStillWins() {
        assertFalse(ExplosionChainRules.allowPriming(true, false),
                "/gamerule tntExplodes false also disables the priming path in 26.3");
        TuningSupport.override(ExplosionTuning.TNT_CHAIN_KEY, true);
        assertFalse(ExplosionChainRules.allowPriming(ExplosionTuning.tntChain(), false));
    }

    @Test
    @DisplayName("the predicate is monotone: turning the switch off can only remove priming")
    void switchOffIsMonotone() {
        for (boolean gamerule : new boolean[] {true, false}) {
            boolean on = ExplosionChainRules.allowPriming(true, gamerule);
            boolean off = ExplosionChainRules.allowPriming(false, gamerule);
            assertTrue(!off || on, "off must never allow what on forbids (gamerule=" + gamerule + ")");
        }
    }
}
