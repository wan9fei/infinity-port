package net.jhjack.infinity.world.special.g01;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.g02.G02Dimension;
import net.jhjack.infinity.world.special.g07.G07Dimension;
import net.jhjack.infinity.world.special.g12.G12Dimension;
import net.jhjack.infinity.world.special.g27.G27Dimension;
import net.jhjack.infinity.world.special.g36.G36Dimension;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Batch-A registration test: the six dimensions of this batch must register under their own ids and
 * agree with the framework table ({@link SpecialDimensionIds}) about id, name and generator setup.
 *
 * <p><b>Why it lives in {@code g01}:</b> batch A may only add test packages named {@code gNN}, and a
 * cross-dimension test has no better home. It calls the six {@code register()} methods directly
 * instead of {@code SpecialDimensions.bootstrap()}, so it does not depend on the other six batches
 * being present or compiling.
 */
class BatchARegistrationTest {

    /** The six batch-A ids in code order. */
    private static final int[] IDS = {
            SpecialDimensionIds.G01, SpecialDimensionIds.G02, SpecialDimensionIds.G07,
            SpecialDimensionIds.G12, SpecialDimensionIds.G27, SpecialDimensionIds.G36,
    };

    /** The canonical names of {@link #IDS}, in the same order. */
    private static final String[] NAMES = {
            "checkerboard", "basic", "credits", "brand", "patterns", "origin",
    };

    /** Registers the whole batch into a cleared registry. */
    private static void registerAll() {
        SpecialDimensionRegistry.clear();
        G01Dimension.register();
        G02Dimension.register();
        G07Dimension.register();
        G12Dimension.register();
        G27Dimension.register();
        G36Dimension.register();
    }

    @Test
    @DisplayName("the six batch-A ids are the ones in SpecialDimensionIds, with their canonical names")
    void idsAndNamesComeFromTheFrameworkTable() {
        registerAll();
        assertEquals(IDS.length, SpecialDimensionRegistry.size());
        assertEquals(IDS.length, NAMES.length);

        for (int index = 0; index < IDS.length; index++) {
            int id = IDS[index];
            SpecialDimension dimension = SpecialDimensionRegistry.forId(id);
            assertNotNull(dimension, "id " + id + " is not registered");
            assertEquals(NAMES[index], dimension.name(), "canonical name of " + id);
            assertEquals(id, dimension.id());
            assertEquals(NAMES[index] + " (" + id + ")", dimension.describe());
            // The static table is the source of truth: a typo in name() would otherwise be invisible.
            assertEquals(SpecialDimensionIds.name(id), dimension.name());
            assertTrue(SpecialDimensionIds.isSpecial(id));
            assertEquals(dimension.getClass(), SpecialDimensionRegistry.forId(id).getClass());
        }
        assertEquals(IDS.length, SpecialDimensionRegistry.all().size());

        Map<Integer, String> table = SpecialDimensionIds.namesTable();
        for (int id : IDS) {
            assertTrue(table.containsKey(id), id + " must be in the 43-id table");
        }
    }

    @Test
    @DisplayName("every batch-A dimension uses its own single fixed biome, none uses the G40 holes")
    void everyDimensionSuppliesItsOwnBiome() {
        registerAll();
        for (int id : IDS) {
            SpecialDimension dimension = SpecialDimensionRegistry.forId(id);
            assertNotNull(dimension);
            assertFalse(dimension.usesGeneratedBiomes(),
                    dimension.name() + " must not pull the _generated biome stream: the original "
                            + "hard-codes one biome (see the dimension class)");
            assertFalse(dimension.holes(), dimension.name() + " is not a G40 hole dimension");
        }
    }

    @Test
    @DisplayName("the arrival points are fixed except for G12, and only G27 needs a platform")
    void arrivalPoints() {
        registerAll();
        for (int id : IDS) {
            if (id == SpecialDimensionIds.G12) {
                assertNull(SpecialDimensionRegistry.forId(id).spawn(),
                        "G12 lets SpawnFinder pick the tallest of its four cells");
                continue;
            }
            assertNotNull(SpecialDimensionRegistry.forId(id).spawn(),
                    SpecialDimensionIds.name(id) + " must pin its spawn: the original "
                            + "getSpawnHeight() lands in the void or inside blocks");
        }
        assertTrue(G27Dimension.instance().platformAtSpawn(),
                "G27 arrives in a 1-wide shaft with no floor");
        for (int id : IDS) {
            if (id != SpecialDimensionIds.G27) {
                assertFalse(SpecialDimensionRegistry.forId(id).platformAtSpawn(),
                        SpecialDimensionIds.name(id) + " stands on generated blocks");
            }
        }
    }

    @Test
    @DisplayName("registering twice keeps the first instance (the framework is first-wins)")
    void registeringTwiceIsHarmless() {
        registerAll();
        SpecialDimension g01 = SpecialDimensionRegistry.forId(SpecialDimensionIds.G01);
        G01Dimension.register();
        G36Dimension.register();
        assertEquals(IDS.length, SpecialDimensionRegistry.size(),
                "register() must not grow the registry on a second call");
        assertSame(G01Dimension.instance(), SpecialDimensionRegistry.forId(SpecialDimensionIds.G01));
        assertSame(g01, SpecialDimensionRegistry.forId(SpecialDimensionIds.G01));
        // Leave the registry empty for the other suites.
        SpecialDimensionRegistry.clear();
        assertEquals(0, SpecialDimensionRegistry.size());
        for (int id : IDS) {
            assertNull(SpecialDimensionRegistry.forId(id));
        }
    }
}
