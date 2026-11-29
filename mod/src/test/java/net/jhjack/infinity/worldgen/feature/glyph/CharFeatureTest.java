package net.jhjack.infinity.worldgen.feature.glyph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.jhjack.infinity.worldgen.RandomFeatureFactory;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The 20w14 {@code char} bitmap: data source, orientation axes and palette reachability. */
class CharFeatureTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void glyphBitmapIsLoadedFromCharsBin() {
        assertTrue(CharFeature.glyphCount() > 800,
                "chars.bin should contain the 821 distinct code points, got "
                        + CharFeature.glyphCount());
        byte[] hash = CharFeature.bitmap('#');
        assertNotNull(hash);
        assertEquals(8, hash.length);
        // '#' has ink in its top row (the two vertical strokes): 0b00011000 in the low bits area.
        assertTrue((hash[0] & 0xFF) != 0, "'#' top row must contain pixels");
        // The glyph lookup is the same object on repeated calls (no per-call parsing).
        assertSame(hash, CharFeature.bitmap('#'));
    }

    @Test
    void orientationsGiveEightDistinctAxes() {
        assertEquals(8, CharFeature.ORIENTATIONS);
        java.util.Set<String> axes = new java.util.HashSet<>();
        for (int orientation = 0; orientation < CharFeature.ORIENTATIONS; orientation++) {
            int[] right = CharFeature.direction(orientation, true);
            int[] down = CharFeature.direction(orientation, false);
            assertEquals(1, Math.abs(right[0]) + Math.abs(right[1]) + Math.abs(right[2]));
            assertEquals(1, Math.abs(down[0]) + Math.abs(down[1]) + Math.abs(down[2]));
            axes.add(java.util.Arrays.toString(right) + java.util.Arrays.toString(down));
        }
        assertEquals(8, axes.size(), "every orientation must map to a distinct (right, down) pair");
    }

    @Test
    void randomGlyphIsDeterministicAndNonEmpty() {
        char first = CharFeature.randomGlyph(RandomSource.create(42L));
        char second = CharFeature.randomGlyph(RandomSource.create(42L));
        assertEquals(first, second);
        assertTrue(CharFeature.glyphKeys().contains(first));
    }

    @Test
    @DisplayName("M36.6: a glyph never writes outside the 3x3 write zone of its own chunk")
    void glyphWritesStayInsideTheWriteZone() {
        net.minecraft.core.BlockPos origin = new net.minecraft.core.BlockPos(5, 64, 5);
        // same chunk and the 8 neighbours are allowed
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = 5 + dx * 16;
                int z = 5 + dz * 16;
                assertTrue(CharFeature.withinWriteZone(origin, x, z),
                        "dx=" + dx + " dz=" + dz + " must be writable");
            }
        }
        // two chunks away in either axis is not
        assertFalse(CharFeature.withinWriteZone(origin, 5 + 32, 5));
        assertFalse(CharFeature.withinWriteZone(origin, 5 - 32, 5));
        assertFalse(CharFeature.withinWriteZone(origin, 5, 5 + 32));
        assertFalse(CharFeature.withinWriteZone(origin, 5, 5 - 32));
        // negative coordinates use the same floor division
        net.minecraft.core.BlockPos negative = new net.minecraft.core.BlockPos(-3, 64, -3);
        assertTrue(CharFeature.withinWriteZone(negative, -20, -20));
        assertFalse(CharFeature.withinWriteZone(negative, -36, -3));
        // a 72-block watermark ("Infinity") is mostly outside a single write zone
        int inside = 0;
        for (int i = 0; i < 72; i++) {
            if (CharFeature.withinWriteZone(origin, 5 + i, 5)) {
                inside++;
            }
        }
        assertTrue(inside > 0 && inside < 72,
                "the watermark must be clipped, not dropped or fully written: " + inside);
    }

    @Test
    void paletteContainsTheCharFeature() {
        boolean found = false;
        for (int oldId = 0; oldId < 2_000 && !found; oldId++) {
            for (PlacedFeature feature : RandomFeatureFactory.featuresFor(oldId)) {
                Feature raw = feature.feature().value();
                if (raw instanceof CharFeature) {
                    found = true;
                    break;
                }
            }
        }
        assertTrue(found, "no biome id in 0..1999 produced a CharFeature");
        List<Character> keys = CharFeature.glyphKeys();
        assertEquals(CharFeature.glyphCount(), keys.size());
    }
}
