package net.jhjack.infinity.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.worldgen.ReliefParams;
import org.junit.jupiter.api.Test;

class TestOptionsTest {

    @Test
    void namedOffsetsMatchTheDocumentedBands() {
        assertEquals(0.0D, TestOptions.parseOffset("normal"), 1.0e-9);
        assertEquals(0.0D, TestOptions.parseOffset("vanilla"), 1.0e-9);
        assertEquals(-0.01D, TestOptions.parseOffset("smooth"), 1.0e-9);
        assertEquals(0.01D, TestOptions.parseOffset("steep"), 1.0e-9);
        assertEquals(0.02D, TestOptions.parseOffset("extreme"), 1.0e-9);
    }

    @Test
    void outOfRangeOffsetIsRejectedInsteadOfSilentlyClamped() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> TestOptions.parseOffset("133"));
        assertTrue(error.getMessage().contains("outside"), error.getMessage());
        assertTrue(error.getMessage().contains("density bias"), error.getMessage());
        assertThrows(IllegalArgumentException.class, () -> TestOptions.parseOffset("0.06"));
        assertThrows(IllegalArgumentException.class, () -> TestOptions.parseOffset("-0.0501"));
    }

    @Test
    void flatEnablesNoiseCavesByDefault() {
        TestOptions options = TestOptions.parse("flat", null, null);
        assertTrue(options.caves());
        assertEquals(TestOptions.DEFAULT_CAVE_AMP_FLAT, options.caveAmp(), 1.0e-9);
        assertFalse(options.shelf());
        assertFalse(options.rough());
        assertEquals("_c100", options.tag());
    }

    @Test
    void plainDisablesTheFlatCaveDefault() {
        TestOptions options = TestOptions.parse("flat", "0.01", "plain");
        assertTrue(options.isPlain());
        assertEquals(0.01D, options.offset(), 1.0e-9);
        assertEquals("", options.tag());
    }

    @Test
    void modifiersAcceptPerModifierValues() {
        TestOptions options = TestOptions.parse("overworld", "0.02",
                "caves=1.8,rough=0.04,shelf=0.12");
        assertTrue(options.caves());
        assertEquals(1.8D, options.caveAmp(), 1.0e-9);
        assertTrue(options.shelf());
        assertEquals(0.12D, options.shelfAmp(), 1.0e-9);
        assertTrue(options.rough());
        assertEquals(0.04D, options.roughAmp(), 1.0e-9);
        assertEquals("_c180_s120_r40", options.tag());
    }

    @Test
    void allUsesTheConservativeDefaults() {
        TestOptions options = TestOptions.parse("overworld", "normal", "all");
        assertTrue(options.caves());
        assertTrue(options.shelf());
        assertTrue(options.rough());
        assertEquals(TestOptions.DEFAULT_CAVE_AMP_OVERWORLD, options.caveAmp(), 1.0e-9);
        assertEquals(TestOptions.DEFAULT_SHELF_AMP, options.shelfAmp(), 1.0e-9);
        assertEquals(TestOptions.DEFAULT_ROUGH_AMP, options.roughAmp(), 1.0e-9);
    }

    @Test
    void caveAndRoughScalesAreEncodedInTheKey() {
        TestOptions options = TestOptions.parse("overworld", "0.02",
                "caves=1.2:0.08,rough=0.05:0.12");
        assertEquals(0.08D, options.caveScale(), 1.0e-9);
        assertEquals(0.12D, options.roughScale(), 1.0e-9);
        assertEquals("_c120x80_r50x120", options.tag());

        TestOptions smooth = TestOptions.parse("overworld", null, "smooth");
        assertFalse(smooth.caves(), "smooth now keeps vanilla caves and adds no custom carve");
        assertFalse(smooth.rough(), "smooth is a density rebuild, not extra high-frequency noise");
        assertEquals(0.0D, smooth.gentle(), 1.0e-9);
        assertEquals(ReliefParams.SMOOTH, smooth.relief());

        TestOptions gentle = TestOptions.parse("overworld", "0.05", "gentle=0.004");
        assertEquals(0.004D, gentle.gentle(), 1.0e-9);
        assertEquals("_g4", gentle.tag());
        assertFalse(gentle.isPlain());

        TestOptions spiky = TestOptions.parse("overworld", null, "spiky");
        assertEquals(0.100D, spiky.caveScale(), 1.0e-9);
        assertEquals(0.120D, spiky.roughScale(), 1.0e-9);
    }

    @Test
    void zeroValueDisablesAModifier() {
        TestOptions options = TestOptions.parse("flat", null, "caves=0");
        assertFalse(options.caves());
        assertTrue(options.isPlain());
    }

    @Test
    void plainCannotBeCombinedWithOtherModifiers() {
        assertThrows(IllegalArgumentException.class,
                () -> TestOptions.parse("flat", null, "plain,caves"));
    }

    @Test
    void voidRejectsTerrainModifiersAndNonZeroOffset() {
        assertThrows(IllegalArgumentException.class,
                () -> TestOptions.parse("void", null, "caves"));
        assertThrows(IllegalArgumentException.class,
                () -> TestOptions.parse("void", "0.01", null));
    }

    @Test
    void commandShorthandMergesModifierArguments() {
        TestOptions options = TestOptions.parseCommand("flat", "caves", "shelf");
        assertTrue(options.caves());
        assertTrue(options.shelf());
        assertTrue(TestOptions.parseCommand("overworld", "caves", null).caves());
        assertEquals(0.01D,
                TestOptions.parseCommand("overworld", "0.01", "rough").offset(), 1.0e-9);
    }

    @Test
    void modifierExpressionRecognisesNamesButNotNumbers() {
        assertTrue(TestOptions.isModifierExpression("caves"));
        assertTrue(TestOptions.isModifierExpression("shelf=0.1"));
        assertTrue(TestOptions.isModifierExpression("PLAIN"));
        assertFalse(TestOptions.isModifierExpression("0.01"));
        assertFalse(TestOptions.isModifierExpression("normal"));
        assertFalse(TestOptions.isModifierExpression("cave"));
    }

    @Test
    void keyFragmentsAreStableAndReadable() {
        TestOptions positive = TestOptions.parse("overworld", "0.05", "caves");
        assertEquals("5000", positive.offsetTag());
        assertEquals("_c100", positive.tag());
        TestOptions negative = TestOptions.parse("nether", "-0.005", null);
        assertEquals("-500", negative.offsetTag());
        assertEquals("", negative.tag());
    }

    @Test
    void describeIncludesOffsetAndActiveModifiers() {
        TestOptions options = TestOptions.parse("overworld", "0.05", "shelf");
        String text = options.describe();
        assertTrue(text.contains("offset=+0.05000"), text);
        assertTrue(text.contains("shelf=0.120"), text);
        assertFalse(text.contains("caves"), text);
    }
}

