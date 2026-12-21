package net.jhjack.infinity.world;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.worldgen.RandomBiomeRegistry;
import net.jhjack.infinity.worldgen.RandomStructureSelection;
import org.junit.jupiter.api.Test;

class MegastructureSampleBiomesTest {
    @Test void sampleAddsStableStructureBearingRegionsWithoutChangingNumericWorlds() {
        var spec = DimensionSpec.from(DimHash.hash("test_dimension:megastructure"));
        var base = DimensionManager.biomePlan(spec);
        var biomePlan = DimensionManager.megastructureSampleBiomes(base);
        assertEquals(base, DimensionManager.biomePlan(spec));
        assertEquals(base.keys().size() + 3, new HashSet<>(biomePlan.keys()).size());
        assertEquals(biomePlan, DimensionManager.megastructureSampleBiomes(base));
        assertEquals(biomePlan, DimensionManager.megastructureSampleBiomes(biomePlan));
        assertEquals(biomePlan.keys().size(), biomePlan.oldIds().size());
        for (int i = 0; i < biomePlan.keys().size(); i++) {
            assertEquals(biomePlan.keys().get(i), DimensionManager.planKeyFor(biomePlan.oldIds().get(i)));
        }
        assertTrue(biomePlan.generatedOldIds().stream()
                .anyMatch(id -> !RandomStructureSelection.structuresFor(id, true).isEmpty()));
        String old = System.setProperty(RandomBiomeRegistry.PROPERTY_ENABLED, "false");
        try {
            var disabled = DimensionManager.biomePlan(spec);
            assertSame(disabled, DimensionManager.megastructureSampleBiomes(disabled));
        } finally {
            if (old == null) System.clearProperty(RandomBiomeRegistry.PROPERTY_ENABLED);
            else System.setProperty(RandomBiomeRegistry.PROPERTY_ENABLED, old);
        }
    }
}
