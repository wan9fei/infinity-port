package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The pure part of {@link RandomDimensions}: the namespace gate.
 *
 * <p>The level-dependent halves ({@code instanceof RandomNoiseChunkGenerator}) need a live server and
 * are covered by the in-game smoke tests instead; the namespace test is what keeps {@code
 * minecraft:overworld}, the nether/end and the {@code _generated:<id>} biome keys out of every random
 * dimension policy.
 */
class RandomDimensionsTest {

    @Test
    void infinityNamespaceIsThePortNamespace() {
        assertTrue(RandomDimensions.isInfinityNamespace("infinity"));
    }

    @Test
    void otherNamespacesAreRejected() {
        assertFalse(RandomDimensions.isInfinityNamespace("minecraft"));
        assertFalse(RandomDimensions.isInfinityNamespace("_generated"));
        assertFalse(RandomDimensions.isInfinityNamespace("Infinity"));
        assertFalse(RandomDimensions.isInfinityNamespace(""));
        assertFalse(RandomDimensions.isInfinityNamespace(null));
    }

    @Test
    void nullLevelIsNotARandomDimension() {
        assertFalse(RandomDimensions.isRandomDimension((net.minecraft.server.level.ServerLevel) null));
    }
}
