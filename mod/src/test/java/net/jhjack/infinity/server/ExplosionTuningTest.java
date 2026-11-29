package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.config.TuningSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M42 explosion tuning key ({@link ExplosionTuning}): the default must be "no TNT chain" (the
 * user's item 3), it must resolve through the memoised {@link TuningSupport} layer, be overridable
 * and be listed in the config file's discoverable comment block.
 *
 * <p>The hot-path contract of docs/research/84 section 5 also applies here: {@code wasExploded} runs
 * once per destroyed TNT block, so the getter must be a cache lookup after the first read. That is
 * why every assertion goes through the public getter (which is exactly the production call).
 */
class ExplosionTuningTest {

    @BeforeEach
    void clear() {
        TuningSupport.clearOverrides();
    }

    @AfterEach
    void clearAfter() {
        TuningSupport.clearOverrides();
        System.clearProperty(TuningSupport.PROPERTY_PREFIX + ExplosionTuning.TNT_CHAIN_KEY);
        TuningSupport.invalidate(ExplosionTuning.TNT_CHAIN_KEY);
    }

    @Test
    @DisplayName("explosion.tntChain defaults to false: no explosion-primed TNT")
    void defaultsToNoChain() {
        assertFalse(ExplosionTuning.DEFAULT_TNT_CHAIN, "the documented default is false");
        assertFalse(ExplosionTuning.tntChain(), "a fresh JVM must resolve the default");
        assertFalse(ExplosionTuning.chainEnabled(), "the rule alias must agree");
    }

    @Test
    @DisplayName("the switch is a plain boolean: true restores the 26.3 chain")
    void overrideRestoresVanilla() {
        TuningSupport.override(ExplosionTuning.TNT_CHAIN_KEY, true);
        assertTrue(ExplosionTuning.tntChain());
        assertTrue(ExplosionTuning.chainEnabled());
        TuningSupport.override(ExplosionTuning.TNT_CHAIN_KEY, false);
        assertFalse(ExplosionTuning.tntChain());
    }

    @Test
    @DisplayName("the switch resolves through the real system-property path")
    void resolvesFromSystemProperty() {
        System.setProperty(TuningSupport.PROPERTY_PREFIX + ExplosionTuning.TNT_CHAIN_KEY, "true");
        TuningSupport.invalidate(ExplosionTuning.TNT_CHAIN_KEY);
        assertTrue(ExplosionTuning.tntChain(), "-Dinfinity.explosion.tntChain=true");
        System.setProperty(TuningSupport.PROPERTY_PREFIX + ExplosionTuning.TNT_CHAIN_KEY, "true ");
        TuningSupport.invalidate(ExplosionTuning.TNT_CHAIN_KEY);
        assertTrue(ExplosionTuning.tntChain(), "the value is trimmed");
        System.setProperty(TuningSupport.PROPERTY_PREFIX + ExplosionTuning.TNT_CHAIN_KEY, "banana");
        TuningSupport.invalidate(ExplosionTuning.TNT_CHAIN_KEY);
        assertFalse(ExplosionTuning.tntChain(), "an unparseable value falls back to the default");
    }

    @Test
    @DisplayName("describe() names the key and the current value")
    void describeIsDiagnostic() {
        String line = ExplosionTuning.describe();
        assertTrue(line.contains(ExplosionTuning.TNT_CHAIN_KEY), line);
        assertTrue(line.contains("false"), line);
        TuningSupport.override(ExplosionTuning.TNT_CHAIN_KEY, true);
        assertTrue(ExplosionTuning.describe().contains("true"));
    }

    @Test
    @DisplayName("the key is registered with its documented default for the config file")
    void keyIsRegisteredForMaterialisation() {
        // define() is idempotent and runs in the class initialiser; reading the getter proves the
        // class has loaded. TuningSupport#describeAll lists the definition with its documented
        // default (the value materialised into config/infinity.properties) when the key was not read
        // yet, so this asserts the registration content without touching the private map.
        TuningSupport.override(ExplosionTuning.TNT_CHAIN_KEY, true);
        String line = TuningSupport.describeAll();
        assertTrue(line.contains(ExplosionTuning.TNT_CHAIN_KEY + "=true"), line);
        TuningSupport.clearOverrides();
        TuningSupport.invalidate(ExplosionTuning.TNT_CHAIN_KEY);
        String defaults = TuningSupport.describeAll();
        assertTrue(defaults.contains(ExplosionTuning.TNT_CHAIN_KEY), defaults);
    }
}
