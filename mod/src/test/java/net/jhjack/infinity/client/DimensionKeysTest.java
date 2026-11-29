package net.jhjack.infinity.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the M5a client cache.
 *
 * <p>No Minecraft / Fabric class is touched: {@link DimensionKeys} and {@link CachedSpec} only
 * depend on {@link DimensionSpec}, so these tests run in the same plain-JVM suite as the golden
 * vector tests.
 */
class DimensionKeysTest {

    // ---------------------------------------------------------------------------------------
    // Key parsing
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("infinity:dim_<id> parses the id")
    void parsesGeneratedDimension() {
        assertEquals(7, DimensionKeys.parseId("infinity", "dim_7"));
        assertEquals(4242, DimensionKeys.parseId("infinity", "dim_4242"));
        assertEquals(2147483646, DimensionKeys.parseId("infinity", "dim_2147483646"));
        assertEquals(0, DimensionKeys.parseId("infinity", "dim_0"));
    }

    @Test
    @DisplayName("negative ids parse too (20w14 ids are arbitrary 31-bit ints)")
    void parsesNegativeId() {
        assertEquals(-5, DimensionKeys.parseId("infinity", "dim_-5"));
        assertEquals(-2147483648, DimensionKeys.parseId("infinity", "dim_-2147483648"));
    }

    @Test
    @DisplayName("non-infinity dimensions are ignored")
    void rejectsOtherNamespaces() {
        assertNull(DimensionKeys.parseId("minecraft", "overworld"));
        assertNull(DimensionKeys.parseId("minecraft", "dim_7"));
        assertNull(DimensionKeys.parseId("Infinity", "dim_7"), "namespace is case sensitive");
        assertNull(DimensionKeys.parseId("infinity_port", "dim_7"));
        assertNull(DimensionKeys.parseId(null, "dim_7"));
    }

    @Test
    @DisplayName("paths that are not exactly dim_<decimal int> are ignored")
    void rejectsMalformedPaths() {
        assertNull(DimensionKeys.parseId("infinity", "dim_"), "empty suffix");
        assertNull(DimensionKeys.parseId("infinity", "dim_abc"));
        assertNull(DimensionKeys.parseId("infinity", "dim_7x"));
        assertNull(DimensionKeys.parseId("infinity", "dim_7_extra"));
        assertNull(DimensionKeys.parseId("infinity", "dim_+7"), "explicit plus is not generated");
        assertNull(DimensionKeys.parseId("infinity", "dim_ 7"));
        assertNull(DimensionKeys.parseId("infinity", "dim__7"));
        assertNull(DimensionKeys.parseId("infinity", "overworld"));
        assertNull(DimensionKeys.parseId("infinity", ""));
        assertNull(DimensionKeys.parseId("infinity", null));
        assertNull(DimensionKeys.parseId("infinity", "dim_2147483648"), "int overflow");
        assertNull(DimensionKeys.parseId("infinity", "dim_99999999999999999999"));
    }

    // ---------------------------------------------------------------------------------------
    // Spec cache
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("resolve() snapshots the DimensionSpec for a generated dimension")
    void resolveBuildsCachedSpec() {
        CachedSpec spec = DimensionKeys.resolve("infinity", "dim_4242");
        assertNotNull(spec);
        assertEquals(4242, spec.id());
        assertEquals(DimensionSpec.from(4242).sunSize(), spec.sunSize());
        assertEquals(DimensionSpec.from(4242).moonSize(), spec.moonSize());
    }

    @Test
    @DisplayName("resolve() returns null for everything that must stay vanilla")
    void resolveRejectsEverythingElse() {
        assertNull(DimensionKeys.resolve("minecraft", "overworld"));
        assertNull(DimensionKeys.resolve("minecraft", "the_nether"));
        assertNull(DimensionKeys.resolve("infinity", "dim_"));
        assertNull(DimensionKeys.resolve("infinity", "neither_portal"));
    }

    @Test
    @DisplayName("cached size/tint floats mirror DimensionSpec for normal and extreme ids")
    void cachedSpecMirrorsDimensionSpec() {
        for (int id : new int[] {0, 1, 7, 31, 4242, 628381, 3770251, 2147483646, -5}) {
            DimensionSpec spec = DimensionSpec.from(id);
            CachedSpec cached = CachedSpec.forId(id);
            double[] sun = spec.sunTint();
            double[] moon = spec.moonTint();

            assertEquals(id, cached.id(), "id");
            assertEquals(spec.sunSize(), cached.sunSize(), 0.0f, "sunSize id " + id);
            assertEquals(spec.moonSize(), cached.moonSize(), 0.0f, "moonSize id " + id);
            assertEquals((float) sun[0], cached.sunRed(), 0.0f, "sunR id " + id);
            assertEquals((float) sun[1], cached.sunGreen(), 0.0f, "sunG id " + id);
            assertEquals((float) sun[2], cached.sunBlue(), 0.0f, "sunB id " + id);
            assertEquals((float) moon[0], cached.moonRed(), 0.0f, "moonR id " + id);
            assertEquals((float) moon[1], cached.moonGreen(), 0.0f, "moonG id " + id);
            assertEquals((float) moon[2], cached.moonBlue(), 0.0f, "moonB id " + id);
        }
    }

    @Test
    @DisplayName("documented extremes: id 628381 is a huge sun, id 1/31 tiny, id 4242 a huge moon")
    void documentedExtremes() {
        // Spot values cross-checked against docs/research/06-golden-vectors.jsonl; the acceptance
        // screenshots use these very ids.
        CachedSpec hugeSun = CachedSpec.forId(628381);
        assertEquals((float) 311.94732666015625, hugeSun.sunSize(), 1e-3f, "id 628381 sunSize");

        CachedSpec tinySun = CachedSpec.forId(31);
        assertEquals(5.0f, tinySun.sunSize(), 0.0f, "id 31 sunSize (clamped floor)");

        CachedSpec tintedTinySun = CachedSpec.forId(1);
        assertEquals(5.0f, tintedTinySun.sunSize(), 0.0f, "id 1 sunSize");
        assertEquals((float) 0.27356183528900146, tintedTinySun.sunRed(), 1e-6f, "id 1 sun tint R");
        assertEquals((float) 0.3031110167503357, tintedTinySun.sunGreen(), 1e-6f, "id 1 sun tint G");
        assertEquals((float) 0.4146467447280884, tintedTinySun.sunBlue(), 1e-6f, "id 1 sun tint B");

        CachedSpec hugeMoon = CachedSpec.forId(4242);
        assertEquals((float) 115.27535247802734, hugeMoon.moonSize(), 1e-3f, "id 4242 moonSize");
    }

    @Test
    @DisplayName("size floors and tint ranges hold for a broad id sweep")
    void invariantsAcrossIdSweep() {
        for (int id = 0; id < 500; id += 7) {
            CachedSpec spec = CachedSpec.forId(id);
            assertTrue(spec.sunSize() >= 5.0f, "sunSize floor id " + id);
            assertTrue(spec.moonSize() >= 5.0f, "moonSize floor id " + id);
            for (float channel : new float[] {
                    spec.sunRed(), spec.sunGreen(), spec.sunBlue(),
                    spec.moonRed(), spec.moonGreen(), spec.moonBlue()}) {
                assertTrue(channel >= 0.0f && channel <= 1.0f,
                        "tint channel out of range for id " + id + ": " + channel);
            }
        }
    }
}
