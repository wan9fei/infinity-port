package net.jhjack.infinity.world.special.g15;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Registration test for batch D: after {@link SpecialDimensions#bootstrap()} the six batch-D ids
 * (G14's three colours + G15/G16/G17/G18/G22) resolve to their implementations.
 *
 * <p>The test does not clear the registry (other suites share this JVM); it bootstraps only when the
 * batch-D ids are not registered yet, which keeps it independent of the test execution order.
 */
class BatchDRegistrationTest {

    @Test
    @DisplayName("all six batch-D ids are registered with the canonical names")
    void batchDDimensionsAreRegistered() {
        if (SpecialDimensions.forId(SpecialDimensionIds.G15) == null) {
            SpecialDimensions.resetBootstrapForTests();
            SpecialDimensions.bootstrap();
        }
        assertRegistered(SpecialDimensionIds.G14_RED, "red");
        assertRegistered(SpecialDimensionIds.G14_GREEN, "green");
        assertRegistered(SpecialDimensionIds.G14_BLUE, "blue");
        assertRegistered(SpecialDimensionIds.G15, "missing");
        assertRegistered(SpecialDimensionIds.G16, "library");
        assertRegistered(SpecialDimensionIds.G17, "perfection");
        assertRegistered(SpecialDimensionIds.G18, "content");
        assertRegistered(SpecialDimensionIds.G22, "isolation");
    }

    @Test
    @DisplayName("the batch-D classes are the implementations named in the framework table")
    void implementationsMatchTheTable() {
        if (SpecialDimensions.forId(SpecialDimensionIds.G15) == null) {
            SpecialDimensions.resetBootstrapForTests();
            SpecialDimensions.bootstrap();
        }
        assertEquals("net.jhjack.infinity.world.special.g15.G15Dimension",
                SpecialDimensions.forId(SpecialDimensionIds.G15).getClass().getName());
        assertEquals("net.jhjack.infinity.world.special.g16.G16Dimension",
                SpecialDimensions.forId(SpecialDimensionIds.G16).getClass().getName());
        assertEquals("net.jhjack.infinity.world.special.g17.G17Dimension",
                SpecialDimensions.forId(SpecialDimensionIds.G17).getClass().getName());
        assertEquals("net.jhjack.infinity.world.special.g18.G18Dimension",
                SpecialDimensions.forId(SpecialDimensionIds.G18).getClass().getName());
        assertEquals("net.jhjack.infinity.world.special.g22.G22Dimension",
                SpecialDimensions.forId(SpecialDimensionIds.G22).getClass().getName());
        assertEquals(SpecialDimensions.forId(SpecialDimensionIds.G14_RED).getClass(),
                SpecialDimensions.forId(SpecialDimensionIds.G14_BLUE).getClass(),
                "the three colours still share one class");
    }

    @Test
    @DisplayName("every batch-D class implements the framework interface and reports itself")
    void describeIsTheCanonicalForm() {
        if (SpecialDimensions.forId(SpecialDimensionIds.G15) == null) {
            SpecialDimensions.resetBootstrapForTests();
            SpecialDimensions.bootstrap();
        }
        for (int id : new int[] {SpecialDimensionIds.G14_RED, SpecialDimensionIds.G14_GREEN,
                SpecialDimensionIds.G14_BLUE, SpecialDimensionIds.G15, SpecialDimensionIds.G16,
                SpecialDimensionIds.G17, SpecialDimensionIds.G18, SpecialDimensionIds.G22}) {
            SpecialDimension dimension = SpecialDimensions.forId(id);
            assertNotNull(dimension, "id " + id + " must be registered");
            assertTrue(dimension instanceof SpecialDimension);
            assertEquals(dimension.name() + " (" + id + ")", dimension.describe());
        }
    }

    private static void assertRegistered(int id, String name) {
        SpecialDimension dimension = SpecialDimensions.forId(id);
        assertNotNull(dimension, "id " + id + " (" + name + ") must be registered");
        assertEquals(id, dimension.id(), "id() must match the table id");
        assertEquals(name, dimension.name(), "name() must match the canonical name");
        assertEquals(name, SpecialDimensions.name(id), "the registry name must match");
    }
}
