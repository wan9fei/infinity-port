package net.jhjack.infinity.world.special.g26;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration-level assertions for batch E: the six dimensions are found by the framework table and
 * register themselves, and the {@code notes} performance clock exists.
 *
 * <p>Separate from {@link G26NotePlanTest} on purpose: that class is registry-free (it only needs the
 * pure plan), while this one needs the framework, the block registry and Fabric's event API.
 */
class G26RegistrationTest {

    @Test
    @DisplayName("batch E's six dimensions register under their ids (framework table + bootstrap)")
    void batchERegisters() {
        // Deliberately non-destructive: the registry is shared by every suite in this JVM, and other
        // batches' registration tests assert on its size. Bootstrap only if it has not run yet, and
        // fall back to a forced re-run only when a previous suite cleared the registry behind the flag.
        SpecialDimensions.bootstrap();
        if (SpecialDimensions.forId(SpecialDimensionIds.G20) == null) {
            SpecialDimensions.resetBootstrapForTests();
            SpecialDimensions.bootstrap();
        }
        int[] ids = {
                SpecialDimensionIds.G20,
                SpecialDimensionIds.G21,
                SpecialDimensionIds.G23,
                SpecialDimensionIds.G24,
                SpecialDimensionIds.G25,
                SpecialDimensionIds.G26,
        };
        for (int id : ids) {
            SpecialDimension dimension = SpecialDimensions.forId(id);
            assertTrue(dimension != null, "id " + id + " did not register");
            assertEquals(SpecialDimensionIds.name(id), dimension.name());
            assertEquals(id, dimension.id());
        }
        assertEquals("retro", SpecialDimensions.forId(SpecialDimensionIds.G20).name());
        assertEquals("terminal", SpecialDimensions.forId(SpecialDimensionIds.G21).name());
        assertEquals("skygrid", SpecialDimensions.forId(SpecialDimensionIds.G23).name());
        assertEquals("gallery", SpecialDimensions.forId(SpecialDimensionIds.G24).name());
        assertEquals("wall", SpecialDimensions.forId(SpecialDimensionIds.G25).name());
        assertEquals("notes", SpecialDimensions.forId(SpecialDimensionIds.G26).name());
    }

    @Test
    @DisplayName("the notes performance clock is registered exactly once")
    void tickerRegistered() {
        G26NoteTicker.clear();
        G26NoteTicker.register();
        G26NoteTicker.register();
        assertTrue(G26NoteTicker.isRegistered());
        assertEquals(0, G26NoteTicker.queued());
        assertTrue(G26NoteTicker.MAX_SCHEDULED > 0);
        assertTrue(G26NoteTicker.MAX_NOTES_PER_TICK > 0);
        assertNotNull(G26NotePlan.describe());
        assertFalse(G26NotePlan.describe().isEmpty());
    }
}
