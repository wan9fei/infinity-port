package net.jhjack.infinity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the game-side {@code infinity:dim_<id>} parser.
 *
 * <p>{@link DimensionIds#of(net.minecraft.resources.ResourceKey)} is what the two new portal mixins
 * use to answer "is this a generated 20w14 dimension?", so the accepted spellings matter: a false
 * positive would let fire build portals in the nether/end and send nether portals to the overworld
 * from a dimension they do not belong to.
 */
class DimensionIdsTest {

    @Test
    @DisplayName("infinity:dim_<id> parses the id")
    void parsesGeneratedDimension() {
        assertEquals(7, DimensionIds.parse("infinity", "dim_7"));
        assertEquals(4242, DimensionIds.parse("infinity", "dim_4242"));
        assertEquals(2147483646, DimensionIds.parse("infinity", "dim_2147483646"));
        assertEquals(0, DimensionIds.parse("infinity", "dim_0"));
    }

    @Test
    @DisplayName("negative ids parse too (20w14 ids are arbitrary 31-bit ints)")
    void parsesNegativeId() {
        assertEquals(-5, DimensionIds.parse("infinity", "dim_-5"));
        assertEquals(-2147483648, DimensionIds.parse("infinity", "dim_-2147483648"));
    }

    @Test
    @DisplayName("non-infinity dimensions are ignored")
    void rejectsOtherNamespaces() {
        assertNull(DimensionIds.parse("minecraft", "overworld"));
        assertNull(DimensionIds.parse("minecraft", "the_nether"));
        assertNull(DimensionIds.parse("minecraft", "dim_7"));
        assertNull(DimensionIds.parse("Infinity", "dim_7"), "namespace is case sensitive");
        assertNull(DimensionIds.parse("infinity_port", "dim_7"));
        assertNull(DimensionIds.parse(null, "dim_7"));
    }

    @Test
    @DisplayName("paths that are not exactly dim_<decimal int> are ignored")
    void rejectsMalformedPaths() {
        assertNull(DimensionIds.parse("infinity", "dim_"), "empty suffix");
        assertNull(DimensionIds.parse("infinity", "dim_abc"));
        assertNull(DimensionIds.parse("infinity", "dim_7x"));
        assertNull(DimensionIds.parse("infinity", "dim_7_extra"));
        assertNull(DimensionIds.parse("infinity", "dim_+7"), "explicit plus is not generated");
        assertNull(DimensionIds.parse("infinity", "dim_ 7"));
        assertNull(DimensionIds.parse("infinity", "dim__7"));
        assertNull(DimensionIds.parse("infinity", "overworld"));
        assertNull(DimensionIds.parse("infinity", ""));
        assertNull(DimensionIds.parse("infinity", null));
        assertNull(DimensionIds.parse("infinity", "dim_2147483648"), "int overflow");
        assertNull(DimensionIds.parse("infinity", "dim_99999999999999999999"));
    }

    @Test
    @DisplayName("keyOf/parse round-trip, including negative ids")
    void keyRoundTrip() {
        for (int id : new int[] {0, 1, 7, 4242, 2147483646, -5, -2147483648}) {
            Identifier identifier = DimensionIds.keyOf(id).identifier();
            assertEquals("infinity", identifier.getNamespace(), "namespace id " + id);
            assertEquals("dim_" + id, identifier.getPath(), "path id " + id);
            assertEquals(id, DimensionIds.parse(identifier.getNamespace(), identifier.getPath()),
                    "round trip id " + id);
            assertEquals(id, DimensionIds.of(DimensionIds.keyOf(id)), "of(keyOf(id)) id " + id);
        }
    }

    @Test
    @DisplayName("vanilla dimensions are never treated as generated")
    void vanillaDimensionsAreNotGenerated() {
        // Built from namespace/path on purpose: Level.OVERWORLD's static initialiser needs the
        // full registry bootstrap, which a plain-JVM unit test does not have.
        assertNull(DimensionIds.of(dimensionKey("minecraft", "overworld")));
        assertNull(DimensionIds.of(dimensionKey("minecraft", "the_nether")));
        assertNull(DimensionIds.of(dimensionKey("minecraft", "the_end")));
        assertNull(DimensionIds.of(dimensionKey("infinity", "neither_portal")));
        assertNull(DimensionIds.of(dimensionKey("infinity", "overworld")));
    }

    private static ResourceKey<Level> dimensionKey(String namespace, String path) {
        return ResourceKey.create(Registries.DIMENSION,
                Identifier.fromNamespaceAndPath(namespace, path));
    }
}
