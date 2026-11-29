package net.jhjack.infinity.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.core.DimensionSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the M5c extra-tint table ({@code getExtraTint} / {@code getEntityExtraTint}).
 *
 * <p>No Minecraft / Fabric class is touched: {@link TintTable} and {@link CachedSpec} only depend on
 * {@link DimensionSpec}, so these run in the plain-JVM suite.
 */
class TintTableTest {

    private static final float[] FOUR_VARIANTS = {
            1.0f, 0.0f, 0.0f,
            0.0f, 1.0f, 0.0f,
            0.0f, 0.0f, 1.0f,
            0.5f, 0.5f, 0.5f};

    // ---------------------------------------------------------------------------------------
    // Table shape / indices
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("variantCount is len/3 and 0 for absent/short tables")
    void variantCount() {
        assertEquals(4, TintTable.variantCount(FOUR_VARIANTS));
        assertEquals(2, TintTable.variantCount(new float[] {0, 0, 0, 1, 1, 1}));
        assertEquals(0, TintTable.variantCount(null));
        assertEquals(0, TintTable.variantCount(new float[0]));
        assertEquals(0, TintTable.variantCount(new float[] {1.0f, 0.5f}));
    }

    @Test
    @DisplayName("registry id maps with modulo, including negative ids (20w14 used 1.16 ids)")
    void variantIndex() {
        assertEquals(0, TintTable.variantIndex(0, 4));
        assertEquals(3, TintTable.variantIndex(7, 4));
        assertEquals(1, TintTable.variantIndex(-7, 4), "Java's % would give -3 here");
        assertEquals(0, TintTable.variantIndex(Integer.MIN_VALUE, 4));
        assertEquals(-1, TintTable.variantIndex(5, 0));
        assertEquals(-1, TintTable.variantIndex(5, -1));
    }

    @Test
    @DisplayName("argb() picks the variant, uses opaque alpha and rounds channels")
    void argbPicksVariant() {
        assertEquals(0xFFFF0000, TintTable.argb(FOUR_VARIANTS, 0));
        assertEquals(0xFF00FF00, TintTable.argb(FOUR_VARIANTS, 1));
        assertEquals(0xFF0000FF, TintTable.argb(FOUR_VARIANTS, 2));
        assertEquals(0xFF808080, TintTable.argb(FOUR_VARIANTS, 3));
        assertEquals(0xFFFF0000, TintTable.argb(FOUR_VARIANTS, 4), "wraps modulo 4");
        assertEquals(TintTable.NO_TINT, TintTable.argb(null, 0));
        assertEquals(TintTable.NO_TINT, TintTable.argb(new float[0], 0));
    }

    @Test
    @DisplayName("channels are clamped to 0..1 when packing")
    void argbClampsChannels() {
        float[] outOfRange = {1.5f, -0.5f, 0.5f};
        assertEquals(0xFFFF0080, TintTable.argb(outOfRange, 0));
    }

    // ---------------------------------------------------------------------------------------
    // Multiplication semantics (the part both render mixins rely on)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("apply() leaves vanilla colours alone when the dimension has no variants")
    void applyWithoutVariants() {
        assertEquals(0xFF123456, TintTable.apply(0xFF123456, null, 0));
        assertEquals(0xFF123456, TintTable.apply(0xFF123456, new float[0], 0));
    }

    @Test
    @DisplayName("apply() multiplies opaque colours like ARGB.multiply")
    void applyMultiplies() {
        // id 3 -> (0.5, 0.5, 0.5): 0x80 * 0x80 / 255 = 0x40
        assertEquals(0xFF404040, TintTable.apply(0xFF808080, FOUR_VARIANTS, 3));
        // -1 is the "no colour" fast path: the tint comes through unchanged.
        assertEquals(0xFFFF0000, TintTable.apply(-1, FOUR_VARIANTS, 0));
        // the extra tint is opaque, so a translucent base keeps its alpha.
        int translucent = 0x80FFFFFF;
        int tinted = TintTable.apply(translucent, FOUR_VARIANTS, 3);
        assertEquals(0x80, tinted >>> 24, "opaque tint leaves the base alpha alone");
    }

    // ---------------------------------------------------------------------------------------
    // Sodium per-vertex multiplication (the part SodiumBlockRendererMixin relies on)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("multiplyArgb() is channel-wise ×tint/255 with the base alpha preserved")
    void multiplyArgbMultipliesRgb() {
        // Same arithmetic as ARGB.multiply for opaque colours.
        assertEquals(0xFF404040, TintTable.multiplyArgb(0xFF808080, 0xFF808080));
        assertEquals(0xFFFF0000, TintTable.multiplyArgb(0xFFFFFFFF, 0xFFFF0000));
        assertEquals(0xFF008000, TintTable.multiplyArgb(0xFF00FF00, 0xFF808080));
        // 0xFF * 0xFF / 255 == 0xFF: a white tint is the identity.
        assertEquals(0xFF123456, TintTable.multiplyArgb(0xFF123456, 0xFFFFFFFF));
        // 0x80 * 0xFF / 255 == 0x80: a full channel is also the identity.
        assertEquals(0xFF808080, TintTable.multiplyArgb(0xFF808080, 0xFFFFFFFF));
    }

    @Test
    @DisplayName("multiplyArgb() keeps the base alpha even for a translucent base or tint")
    void multiplyArgbPreservesAlpha() {
        // Sodium's baseColor may be translucent (cutout overlays): 20w14 never scaled opacity.
        assertEquals(0x7F00FF00, TintTable.multiplyArgb(0x7FFFFFFF, 0xFF00FF00));
        assertEquals(0x40FF0000, TintTable.multiplyArgb(0x40FF0000, 0x80FFFFFF),
                "the tint's alpha must not darken the quad's alpha");
        assertEquals(0x00112233, TintTable.multiplyArgb(0x00FFFFFF, 0xFF112233),
                "a fully transparent base keeps alpha 0 (only the RGB channels are scaled)");
        assertEquals(0x00FFFFFF, TintTable.multiplyArgb(0x00FFFFFF, 0xFFFFFFFF),
                "a white tint leaves even a transparent base untouched");
    }

    @Test
    @DisplayName("multiplyArgb() returns the base colour unchanged for NO_TINT")
    void multiplyArgbNoTint() {
        assertEquals(0xFF123456, TintTable.multiplyArgb(0xFF123456, TintTable.NO_TINT));
        assertEquals(0x7FABCDEF, TintTable.multiplyArgb(0x7FABCDEF, TintTable.NO_TINT));
        // -1 is opaque white, so it is the identity of the multiplication as well.
        assertEquals(0xFFFF0000, TintTable.multiplyArgb(-1, 0xFFFF0000));
        // ... and combining it with argb() reproduces apply() for opaque bases:
        for (int stateId = 0; stateId < 8; stateId++) {
            int opaqueBase = 0xFF3C6E9A;
            assertEquals(
                    TintTable.apply(opaqueBase, FOUR_VARIANTS, stateId),
                    TintTable.multiplyArgb(opaqueBase, TintTable.argb(FOUR_VARIANTS, stateId)),
                    "stateId " + stateId);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Spec snapshot
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("snapshot() clamps doubles into the float table")
    void snapshotClamps() {
        float[] snapped = TintTable.snapshot(new double[] {1.5, -0.25, 0.5});
        assertNotNull(snapped);
        assertEquals(1.0f, snapped[0], 0.0f);
        assertEquals(0.0f, snapped[1], 0.0f);
        assertEquals(0.5f, snapped[2], 0.0f);
        assertNull(TintTable.snapshot(null));
    }

    @Test
    @DisplayName("CachedSpec mirrors DimensionSpec.tintVariants (id 0 has 4 variants, id 7 none)")
    void cachedSpecMirrorsTintVariants() {
        DimensionSpec plain = DimensionSpec.from(0);
        CachedSpec cached = CachedSpec.forId(0);
        assertNotNull(plain.tintVariants(), "id 0 is a tint-variant dimension per the golden vectors");
        assertTrue(cached.hasTintVariants());
        assertEquals(plain.tintVariants().length / 3, cached.tintVariantCount());
        for (int i = 0; i < plain.tintVariants().length; i++) {
            assertEquals((float) plain.tintVariants()[i], cached.tintVariants()[i], 0.0f,
                    "tintVariants[" + i + "]");
        }

        CachedSpec noTint = CachedSpec.forId(7);
        assertFalse(noTint.hasTintVariants());
        assertEquals(0, noTint.tintVariantCount());
        assertNull(noTint.tintVariants());
    }

    @Test
    @DisplayName("extra-tint dimensions appear at the documented rate over a broad sweep")
    void variantsAppearAtDocumentedRate() {
        int withTint = 0;
        for (int id = 0; id < 300; id++) {
            if (CachedSpec.forId(id).hasTintVariants()) {
                withTint++;
            }
        }
        // 20w14: nextInt(3) == 0 -> expected ~1/3, allow a wide band for a 300-id sample.
        assertTrue(withTint > 60 && withTint < 140, "unexpected tint-variant rate: " + withTint + "/300");
    }
}
