package net.jhjack.infinity.world.special.g19;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Set;
import net.jhjack.infinity.world.special.SpecialDimension;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.jhjack.infinity.world.special.SpecialDimensionRegistry;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The bridge layout of 20w14inf's {@code G19}: 32 legs of 4 blocks (= 128), the centre on top, and
 * the four arm booleans of {@code WorldgenRandom.setBaseChunkSeed} ({@code G19.java:96-145}).
 *
 * <p>The arm vectors below are frozen from the reference RNG ({@code java.util.Random} seeded with
 * {@code x*341873128712 + z*132897987541}), which is what 1.16's {@code WorldgenRandom} is; they are
 * the port's contract, not an implementation detail.
 */
class BridgePlanTest {

    @Test
    @DisplayName("32 legs at 4 blocks = y 0..124, centre at 128, deck at 130")
    void verticalLayout() {
        assertEquals(32, BridgePlan.LEGS);
        assertEquals(4, BridgePlan.LEG_STEP_Y);
        assertEquals(128, BridgePlan.CENTRE_Y);
        assertEquals(2, BridgePlan.DECK_OFFSET_Y);
        assertEquals(130, BridgePlan.DECK_Y);
        assertEquals(0, BridgePlan.legY(0));
        assertEquals(4, BridgePlan.legY(1));
        assertEquals(124, BridgePlan.legY(BridgePlan.LEGS - 1));
        // the last leg ends at 127, the centre occupies 128..132
        assertEquals(BridgePlan.CENTRE_Y, BridgePlan.legY(BridgePlan.LEGS));
        assertEquals(5, BridgePlan.ANCHOR_OFFSET);
    }

    @Test
    @DisplayName("setBaseChunkSeed is x*341873128712 + z*132897987541")
    void baseSeed() {
        assertEquals(0L, BridgePlan.baseSeed(0, 0));
        assertEquals(341873128712L, BridgePlan.baseSeed(1, 0));
        assertEquals(132897987541L, BridgePlan.baseSeed(0, 1));
        assertEquals(-341873128712L, BridgePlan.baseSeed(-1, 0));
        assertEquals(1082440220047L, BridgePlan.baseSeed(2, 3));
    }

    @Test
    @DisplayName("the four arms of a chunk follow the original's four boolean draws")
    void armGoldenVectors() {
        assertArms(0, 0, BridgePlan.Arm.POSITIVE_X, BridgePlan.Arm.NEGATIVE_X);
        assertArms(1, 0, BridgePlan.Arm.NEGATIVE_Z);
        assertArms(0, 1, BridgePlan.Arm.NEGATIVE_Z);
        assertArms(2, 3, BridgePlan.Arm.POSITIVE_X, BridgePlan.Arm.POSITIVE_Z,
                BridgePlan.Arm.NEGATIVE_Z);
        assertArms(-1, -1, BridgePlan.Arm.POSITIVE_Z, BridgePlan.Arm.NEGATIVE_X);
        assertArms(-3, 5, BridgePlan.Arm.POSITIVE_Z, BridgePlan.Arm.NEGATIVE_X);
        assertArms(7, 7, BridgePlan.Arm.POSITIVE_X, BridgePlan.Arm.NEGATIVE_X,
                BridgePlan.Arm.NEGATIVE_Z);
    }

    @Test
    @DisplayName("one arm = one boolean from RandomSource.create(baseSeed(2i+dx, 2j+dz))")
    void armSeeds() {
        assertEquals(0, BridgePlan.Arm.POSITIVE_X.seedX(0));
        assertEquals(-1, BridgePlan.Arm.POSITIVE_X.seedZ(0));
        assertEquals(0, BridgePlan.Arm.POSITIVE_Z.seedX(0));
        assertEquals(1, BridgePlan.Arm.POSITIVE_Z.seedZ(0));
        assertEquals(-1, BridgePlan.Arm.NEGATIVE_X.seedX(0));
        assertEquals(1, BridgePlan.Arm.NEGATIVE_Z.seedX(0));

        for (BridgePlan.Arm arm : BridgePlan.Arm.values()) {
            for (int chunkX = -3; chunkX <= 3; chunkX++) {
                for (int chunkZ = -3; chunkZ <= 3; chunkZ++) {
                    boolean expected = RandomSource.create(
                            BridgePlan.baseSeed(arm.seedX(chunkX), arm.seedZ(chunkZ)))
                            .nextBoolean();
                    assertEquals(expected,
                            BridgePlan.drawsArm(arm.seedX(chunkX), arm.seedZ(chunkZ)));
                }
            }
        }
    }

    @Test
    @DisplayName("arm anchors and rotations are the original's coordinates")
    void armPositions() {
        assertEquals(16 * 1 + 10, BridgePlan.Arm.POSITIVE_X.blockX(1));
        assertEquals(16 * 2 + 4, BridgePlan.Arm.POSITIVE_X.blockZ(2));
        assertEquals(16 * 1 + 5, BridgePlan.Arm.POSITIVE_Z.blockX(1));
        assertEquals(16 * 2 + 11, BridgePlan.Arm.POSITIVE_Z.blockZ(2));
        assertEquals(16 * 1 + 4, BridgePlan.Arm.NEGATIVE_X.blockX(1));
        assertEquals(16 * 1 + 11, BridgePlan.Arm.NEGATIVE_Z.blockX(1));
        assertEquals(16 * 2 + 10, BridgePlan.Arm.NEGATIVE_Z.blockZ(2));

        assertEquals(Rotation.CLOCKWISE_180, BridgePlan.Arm.POSITIVE_X.rotation());
        assertEquals(Rotation.NONE, BridgePlan.Arm.POSITIVE_Z.rotation());
        assertEquals(Rotation.CLOCKWISE_90, BridgePlan.Arm.NEGATIVE_X.rotation());
        assertEquals(Rotation.COUNTERCLOCKWISE_90, BridgePlan.Arm.NEGATIVE_Z.rotation());
    }

    @Test
    @DisplayName("arms are deterministic, distinct and a subset of the four")
    void armsAreDeterministic() {
        for (int chunkX = -20; chunkX <= 20; chunkX++) {
            for (int chunkZ = -20; chunkZ <= 20; chunkZ++) {
                Set<BridgePlan.Arm> first = BridgePlan.arms(chunkX, chunkZ);
                Set<BridgePlan.Arm> second = BridgePlan.arms(chunkX, chunkZ);
                assertEquals(first, second);
                assertTrue(EnumSet.allOf(BridgePlan.Arm.class).containsAll(first));
                assertFalse(first.size() > 4);
            }
        }
        // Over a large area all four arms appear, and some chunks are open (0 arms).
        EnumSet<BridgePlan.Arm> seen = EnumSet.noneOf(BridgePlan.Arm.class);
        int empty = 0;
        int full = 0;
        for (int chunkX = -30; chunkX <= 30; chunkX++) {
            for (int chunkZ = -30; chunkZ <= 30; chunkZ++) {
                Set<BridgePlan.Arm> arms = BridgePlan.arms(chunkX, chunkZ);
                seen.addAll(arms);
                if (arms.isEmpty()) {
                    empty++;
                }
                if (arms.size() == 4) {
                    full++;
                }
            }
        }
        assertEquals(4, seen.size());
        assertTrue(empty > 0, "independent booleans must sometimes all be false");
        assertTrue(full > 0, "independent booleans must sometimes all be true");
    }

    @Test
    @DisplayName("G19 registers as 'bridges' and spawns on the deck of chunk (0,0)")
    void registersAsBridges() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
        SpecialDimensions.bootstrap();

        SpecialDimension bridges = SpecialDimensions.forId(SpecialDimensionIds.G19);
        assertNotNull(bridges, "g19.G19Dimension must be found by the bootstrap");
        assertEquals("bridges", bridges.name());
        assertEquals(BridgePlan.DECK_Y + 1, G19Dimension.SPAWN.getY());
        assertEquals(7, G19Dimension.SPAWN.getX());
        assertEquals(7, G19Dimension.SPAWN.getZ());
        assertFalse(bridges.usesGeneratedBiomes());
    }

    private static void assertArms(int chunkX, int chunkZ, BridgePlan.Arm... expected) {
        EnumSet<BridgePlan.Arm> expectedSet = expected.length == 0
                ? EnumSet.noneOf(BridgePlan.Arm.class)
                : EnumSet.copyOf(java.util.List.of(expected));
        assertEquals(expectedSet, BridgePlan.arms(chunkX, chunkZ),
                "arms of chunk [" + chunkX + ", " + chunkZ + "]");
    }
}
