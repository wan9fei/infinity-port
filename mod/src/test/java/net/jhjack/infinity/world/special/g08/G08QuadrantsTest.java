package net.jhjack.infinity.world.special.g08;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.g08.G08Quadrants.Quadrant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for 20w14inf's G08 ({@code /warp colors}) — the four-quadrant Microsoft-logo tint.
 */
class G08QuadrantsTest {

    @Test
    @DisplayName("red +X+Z, blue +X-Z, green -X+Z, yellow -X-Z (the Microsoft logo layout)")
    void quadrantsFollowTheOriginal() {
        assertEquals(Quadrant.RED, G08Quadrants.quadrant(1, 1));
        assertEquals(Quadrant.BLUE, G08Quadrants.quadrant(1, -1));
        assertEquals(Quadrant.GREEN, G08Quadrants.quadrant(-1, 1));
        assertEquals(Quadrant.YELLOW, G08Quadrants.quadrant(-1, -1));
    }

    @Test
    @DisplayName("axis ties: (0,+z)=red, (0,-z)=blue, (0,0)=blue, (-x,0)=yellow")
    void axisTiesMatchTheLessThanAndGreaterThanTests() {
        // The original tests `x < 0` and `z > 0`, so x=0 belongs to the +X half and z=0 to the -Z half.
        assertEquals(Quadrant.RED, G08Quadrants.quadrant(0, 1));
        assertEquals(Quadrant.BLUE, G08Quadrants.quadrant(0, -1));
        assertEquals(Quadrant.BLUE, G08Quadrants.quadrant(0, 0));
        assertEquals(Quadrant.YELLOW, G08Quadrants.quadrant(-1, 0));
    }

    @Test
    @DisplayName("the exact RGB triples of the 1.16 bytecode")
    void rgbMatchesTheOriginalVectors() {
        assertEquals(0xF44E24, G08Quadrants.RED, "G08.RED = (244, 78, 36)");
        assertEquals(0x01A4EF, G08Quadrants.BLUE, "G08.BLUE = (1, 164, 239)");
        assertEquals(0x81B900, G08Quadrants.GREEN, "G08.GREEN = (129, 185, 0)");
        assertEquals(0xFFB902, G08Quadrants.YELLOW, "G08.YELLOW = (255, 185, 2)");

        assertEquals(0xFFF44E24, G08Quadrants.argb(5, 5), "opaque multiplier");
        assertEquals(0xFF01A4EF, G08Quadrants.argb(5, -5));
        assertEquals(0xFF81B900, G08Quadrants.argb(-5, 5));
        assertEquals(0xFFFFB902, G08Quadrants.argb(-5, -5));
    }

    @Test
    @DisplayName("the code triples are close to, but not identical with, the brand hex of the research")
    void codeTriplesAreCloseToTheBrandHex() {
        // The documented brand colours and the bytecode multipliers differ by up to 16/255 (the blue
        // channel of the red/blue tints); the port deliberately keeps the bytecode values.
        assertClose(G08Quadrants.BRAND_RED, G08Quadrants.RED);
        assertClose(G08Quadrants.BRAND_BLUE, G08Quadrants.BLUE);
        assertClose(G08Quadrants.BRAND_GREEN, G08Quadrants.GREEN);
        assertClose(G08Quadrants.BRAND_YELLOW, G08Quadrants.YELLOW);
    }

    private static void assertClose(int brand, int code) {
        for (int shift = 0; shift <= 16; shift += 8) {
            int brandChannel = brand >> shift & 0xFF;
            int codeChannel = code >> shift & 0xFF;
            int channel = shift / 8;
            assertTrue(Math.abs(brandChannel - codeChannel) <= 20,
                    () -> String.format(java.util.Locale.ROOT,
                            "brand #%06x vs code #%06x differ by more than 20/255 in channel %d",
                            brand, code, channel));
        }
    }

    @Test
    @DisplayName("the colour depends only on the quadrant signs, not the magnitude")
    void colourIsScaleInvariant() {
        assertEquals(G08Quadrants.argb(1, 1), G08Quadrants.argb(5000, 12345));
        assertEquals(G08Quadrants.argb(-1, 1), G08Quadrants.argb(-5000, 1));
        assertEquals(G08Quadrants.argb(1, -1), G08Quadrants.argb(Integer.MAX_VALUE, -1));
        assertEquals(G08Quadrants.argb(-1, -1), G08Quadrants.argb(-Integer.MAX_VALUE, -Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("log descriptions quote the code colour")
    void describeUsesLowercaseHex() {
        assertEquals("red #f44e24", G08Quadrants.describe(Quadrant.RED));
        assertEquals("blue #01a4ef", G08Quadrants.describe(Quadrant.BLUE));
        assertEquals("green #81b900", G08Quadrants.describe(Quadrant.GREEN));
        assertEquals("yellow #ffb902", G08Quadrants.describe(Quadrant.YELLOW));
        assertEquals("red", G08Quadrants.name(Quadrant.RED));
    }
}
