package net.jhjack.infinity.world.special.g14;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the G14 channel filter: the id → selector lookup, the ARGB multiply and the
 * vector multiply that the client mixins use. No Minecraft bootstrap is needed — everything here is
 * integer/float arithmetic over the three 20w14 ids.
 */
class G14ChannelFilterTest {

    private static final int RED = SpecialDimensionIds.G14_RED;
    private static final int GREEN = SpecialDimensionIds.G14_GREEN;
    private static final int BLUE = SpecialDimensionIds.G14_BLUE;

    // ---------------------------------------------------------------------------------------
    // Selectors
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the three G14 ids map to the R/G/B channel masks")
    void selectorsAreTheChannels() {
        assertArrayEquals(new float[] {1.0F, 0.0F, 0.0F}, G14ChannelFilter.selector(RED), 0.0F);
        assertArrayEquals(new float[] {0.0F, 1.0F, 0.0F}, G14ChannelFilter.selector(GREEN), 0.0F);
        assertArrayEquals(new float[] {0.0F, 0.0F, 1.0F}, G14ChannelFilter.selector(BLUE), 0.0F);
        assertTrue(G14ChannelFilter.isG14(RED));
        assertTrue(G14ChannelFilter.isG14(GREEN));
        assertTrue(G14ChannelFilter.isG14(BLUE));
    }

    @Test
    @DisplayName("every other id has no selector")
    void otherIdsHaveNoSelector() {
        for (int id : new int[] {SpecialDimensionIds.G06_SHAPES, SpecialDimensionIds.G15,
                SpecialDimensionIds.G40_HOLES, 0, -1, Integer.MAX_VALUE}) {
            assertNull(G14ChannelFilter.selector(id), "id " + id + " must not have a selector");
            assertFalse(G14ChannelFilter.isG14(id));
        }
    }

    @Test
    @DisplayName("selector() returns a copy, not the shared tint array")
    void selectorIsACopy() {
        float[] first = G14ChannelFilter.selector(RED);
        assertNotNull(first);
        first[1] = 1.0F;
        assertArrayEquals(new float[] {1.0F, 0.0F, 0.0F}, G14ChannelFilter.selector(RED), 0.0F,
                "mutating the returned array must not change the dimension's tint");
    }

    @Test
    @DisplayName("channelOf/idForChannel round-trip and reject non-unit selectors")
    void channelHelpers() {
        assertEquals(0, G14ChannelFilter.channelOf(G14ChannelFilter.selector(RED)));
        assertEquals(1, G14ChannelFilter.channelOf(G14ChannelFilter.selector(GREEN)));
        assertEquals(2, G14ChannelFilter.channelOf(G14ChannelFilter.selector(BLUE)));
        assertEquals(RED, G14ChannelFilter.idForChannel(0));
        assertEquals(GREEN, G14ChannelFilter.idForChannel(1));
        assertEquals(BLUE, G14ChannelFilter.idForChannel(2));
        assertEquals(-1, G14ChannelFilter.idForChannel(3));
        assertEquals(-1, G14ChannelFilter.idForChannel(-1));
        assertEquals(-1, G14ChannelFilter.channelOf(null));
        assertEquals(-1, G14ChannelFilter.channelOf(new float[] {0.5F, 0.5F, 0.5F}));
    }

    // ---------------------------------------------------------------------------------------
    // ARGB multiply
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("argb() is the opaque channel colour")
    void argbPacking() {
        assertEquals(0xFFFF0000, G14ChannelFilter.argb(G14ChannelFilter.selector(RED)));
        assertEquals(0xFF00FF00, G14ChannelFilter.argb(G14ChannelFilter.selector(GREEN)));
        assertEquals(0xFF0000FF, G14ChannelFilter.argb(G14ChannelFilter.selector(BLUE)));
        assertEquals(G14ChannelFilter.NO_FILTER, G14ChannelFilter.argb(null));
    }

    @Test
    @DisplayName("apply() keeps the selected channel and drops the other two")
    void applyKeepsOneChannel() {
        int white = 0xFFFFFFFF;
        assertEquals(0xFFFF0000, G14ChannelFilter.apply(white, G14ChannelFilter.selector(RED)));
        assertEquals(0xFF00FF00, G14ChannelFilter.apply(white, G14ChannelFilter.selector(GREEN)));
        assertEquals(0xFF0000FF, G14ChannelFilter.apply(white, G14ChannelFilter.selector(BLUE)));

        // An arbitrary texture colour: only the red byte survives.
        assertEquals(0xFF120000, G14ChannelFilter.apply(0xFF123456, G14ChannelFilter.selector(RED)));
        assertEquals(0xFF003400, G14ChannelFilter.apply(0xFF123456, G14ChannelFilter.selector(GREEN)));
        assertEquals(0xFF000056, G14ChannelFilter.apply(0xFF123456, G14ChannelFilter.selector(BLUE)));
    }

    @Test
    @DisplayName("apply() preserves alpha, including a fully transparent colour")
    void applyPreservesAlpha() {
        assertEquals(0x00FF0000, G14ChannelFilter.apply(0x00FFFFFF, G14ChannelFilter.selector(RED)));
        assertEquals(0x7FFF0000, G14ChannelFilter.apply(0x7FFFFFFF, G14ChannelFilter.selector(RED)));
        assertEquals(0xFF000000, G14ChannelFilter.apply(0xFF000000, G14ChannelFilter.selector(BLUE)));
    }

    @Test
    @DisplayName("apply(null) is the identity")
    void applyWithoutSelectorIsIdentity() {
        assertEquals(0xFF123456, G14ChannelFilter.apply(0xFF123456, null));
        assertEquals(0xFF123456, G14ChannelFilter.apply(0xFF123456, new float[0]));
    }

    @Test
    @DisplayName("the filter is idempotent (selector channels are 0/1)")
    void filterIsIdempotent() {
        for (int id : new int[] {RED, GREEN, BLUE}) {
            float[] selector = G14ChannelFilter.selector(id);
            int once = G14ChannelFilter.apply(0xFF89ABCD, selector);
            int twice = G14ChannelFilter.apply(once, selector);
            assertEquals(once, twice, "applying the G14 filter twice must not change the colour");
        }
    }

    // ---------------------------------------------------------------------------------------
    // Vector multiply (lightmap / sun tint)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("multiply() applies the selector to a float RGB triple")
    void multiplyVector() {
        assertArrayEquals(new float[] {0.4F, 0.0F, 0.0F},
                G14ChannelFilter.multiply(new float[] {0.4F, 0.8F, 1.0F},
                        G14ChannelFilter.selector(RED)), 1e-6F);
        assertArrayEquals(new float[] {0.0F, 0.8F, 0.0F},
                G14ChannelFilter.multiply(new float[] {0.4F, 0.8F, 1.0F},
                        G14ChannelFilter.selector(GREEN)), 1e-6F);
        assertArrayEquals(new float[] {0.4F, 0.8F, 1.0F},
                G14ChannelFilter.multiply(new float[] {0.4F, 0.8F, 1.0F}, null), 1e-6F);
    }

    @Test
    @DisplayName("the filter's selectors equal the dimension's tint()")
    void selectorsMatchTheDimensionTint() {
        assertArrayEquals(G14Dimension.RED.tint(), G14ChannelFilter.selector(RED), 0.0F);
        assertArrayEquals(G14Dimension.GREEN.tint(), G14ChannelFilter.selector(GREEN), 0.0F);
        assertArrayEquals(G14Dimension.BLUE.tint(), G14ChannelFilter.selector(BLUE), 0.0F);
    }
}
