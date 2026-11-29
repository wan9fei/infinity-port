package net.jhjack.infinity.world.special.g05;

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
 * The Menger-sponge predicate of 20w14inf's {@code G05}, ported verbatim from
 * {@code G05.Generator#isInSponge} ({@code G05.java:81-96}).
 *
 * <p>The cube counts {@code 20, 400, 8000, 160000} are the classic Menger sequence and are the real
 * contract: a wrong "two of three middle thirds" test produces one of the neighbourhoods of the true
 * sponge but almost never the exact sequence.
 */
class MengerSpongeTest {

    @Test
    @DisplayName("power-of-three cubes contain 1, 20, 400, 8000, 160000 sponge blocks")
    void mengerSequence() {
        assertEquals(1, MengerSponge.countInBox(1, 1, 1));
        assertEquals(20, MengerSponge.countInBox(3, 3, 3));
        assertEquals(400, MengerSponge.countInBox(9, 9, 9));
        assertEquals(8000, MengerSponge.countInBox(27, 27, 27));
        assertEquals(160_000, MengerSponge.countInBox(81, 81, 81));
    }

    @Test
    @DisplayName("two coordinates in the middle third at any level means 'removed'")
    void predicate() {
        assertTrue(MengerSponge.isSponge(0, 0, 0));
        // level 1: the centre and the six face-centre bars are removed
        assertFalse(MengerSponge.isSponge(1, 1, 1));
        assertFalse(MengerSponge.isSponge(1, 1, 0));
        assertFalse(MengerSponge.isSponge(1, 0, 1));
        assertFalse(MengerSponge.isSponge(0, 1, 1));
        // ... but a single middle coordinate is kept
        assertTrue(MengerSponge.isSponge(1, 0, 0));
        assertTrue(MengerSponge.isSponge(0, 1, 0));
        assertTrue(MengerSponge.isSponge(0, 0, 1));
        // level 2: (4,4,4) is the middle of the middle -> removed; (4,4,0) has two middles -> removed
        assertFalse(MengerSponge.isSponge(4, 4, 4));
        assertFalse(MengerSponge.isSponge(4, 4, 0));
        assertTrue(MengerSponge.isSponge(4, 0, 0));
        // a coordinate of the next level deep inside a kept cube
        assertTrue(MengerSponge.isSponge(0, 0, 9));
        assertFalse(MengerSponge.isSponge(3, 3, 3));
    }

    @Test
    @DisplayName("only the +X/+Z quadrant is generated")
    void quadrant() {
        assertTrue(MengerSponge.isGeneratedChunk(0, 0));
        assertTrue(MengerSponge.isGeneratedChunk(3, 7));
        assertFalse(MengerSponge.isGeneratedChunk(-1, 0));
        assertFalse(MengerSponge.isGeneratedChunk(0, -1));
        assertFalse(MengerSponge.isGeneratedChunk(-1, -1));
        assertEquals(0, MengerSponge.QUADRANT_MIN_CHUNK);
    }

    @Test
    @DisplayName("the y loop stops at 256 (highest block y=255)")
    void heightLimit() {
        assertEquals(256, MengerSponge.Y_LIMIT);
        assertEquals(G05Dimension.HEIGHT, MengerSponge.Y_LIMIT);
        assertEquals(256, G05Dimension.HEIGHT);
    }

    @Test
    @DisplayName("the spawn stands on sponge: solid at (0,2,3), air at (0,3,3)")
    void spawnIsSupported() {
        assertTrue(MengerSponge.isSponge(0, 2, 3));
        assertFalse(MengerSponge.isSponge(0, 3, 3));
        assertFalse(MengerSponge.isSponge(0, 4, 3));
        assertEquals(3, G05Dimension.SPAWN.getY());
        assertTrue(MengerSponge.isSponge(G05Dimension.SPAWN.getX(),
                G05Dimension.SPAWN.getY() - 1, G05Dimension.SPAWN.getZ()));
    }

    @Test
    @DisplayName("G05 registers as 'sponge' after the framework bootstrap")
    void registersAsSponge() {
        SpecialDimensionRegistry.clear();
        SpecialDimensions.resetBootstrapForTests();
        SpecialDimensions.bootstrap();

        SpecialDimension sponge = SpecialDimensions.forId(SpecialDimensionIds.G05);
        assertNotNull(sponge, "g05.G05Dimension must be found by the bootstrap");
        assertEquals("sponge", sponge.name());
        assertFalse(sponge.usesGeneratedBiomes());
    }
}
