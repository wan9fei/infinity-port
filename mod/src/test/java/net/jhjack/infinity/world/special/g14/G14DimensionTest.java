package net.jhjack.infinity.world.special.g14;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The three-id contract of G14 ({@code red} / {@code green} / {@code blue}) after the overworld-terrain
 * pass.
 *
 * <p>{@code G14ChannelFilterTest} covers the arithmetic of the filter; this class pins what
 * {@code DimensionManager} and the client hooks select by id: three distinct ids mapping to one class,
 * the R/G/B tint of each, and the {@code NormalDimension} terrain flags (real overworld generator,
 * no {@code _generated} biomes, {@code SpawnFinder} arrival).
 */
class G14DimensionTest {

    private static final G14Dimension[] COLOURS = {
            G14Dimension.RED, G14Dimension.GREEN, G14Dimension.BLUE};

    @Test
    @DisplayName("the three ids map to the three colours through one class")
    void idsMapToTheThreeColours() {
        assertSame(G14Dimension.RED, G14Dimension.forId(SpecialDimensionIds.G14_RED));
        assertSame(G14Dimension.GREEN, G14Dimension.forId(SpecialDimensionIds.G14_GREEN));
        assertSame(G14Dimension.BLUE, G14Dimension.forId(SpecialDimensionIds.G14_BLUE));
        assertNull(G14Dimension.forId(SpecialDimensionIds.G13));
        assertNull(G14Dimension.forId(SpecialDimensionIds.G40_HOLES));

        assertSame(G14Dimension.RED.getClass(), G14Dimension.BLUE.getClass(),
                "one class serves all three ids");

        assertEquals(SpecialDimensionIds.G14_RED, G14Dimension.RED.id());
        assertEquals(SpecialDimensionIds.G14_GREEN, G14Dimension.GREEN.id());
        assertEquals(SpecialDimensionIds.G14_BLUE, G14Dimension.BLUE.id());
        assertEquals("red", G14Dimension.RED.name());
        assertEquals("green", G14Dimension.GREEN.name());
        assertEquals("blue", G14Dimension.BLUE.name());
        assertEquals("red (2114493792)", G14Dimension.RED.describe());
        assertEquals("green (1143264807)", G14Dimension.GREEN.describe());
        assertEquals("blue (1049823113)", G14Dimension.BLUE.describe());
    }

    @Test
    @DisplayName("each colour keeps exactly its own channel")
    void tintsAreTheChannelMasks() {
        assertArrayEquals(new float[] {1.0F, 0.0F, 0.0F}, G14Dimension.RED.tint(), 0.0F);
        assertArrayEquals(new float[] {0.0F, 1.0F, 0.0F}, G14Dimension.GREEN.tint(), 0.0F);
        assertArrayEquals(new float[] {0.0F, 0.0F, 1.0F}, G14Dimension.BLUE.tint(), 0.0F);
        // The client selects by id (G14TintState -> G14ChannelFilter.selector).
        assertArrayEquals(G14Dimension.RED.tint(),
                G14ChannelFilter.selector(SpecialDimensionIds.G14_RED), 0.0F);
        assertArrayEquals(G14Dimension.GREEN.tint(),
                G14ChannelFilter.selector(SpecialDimensionIds.G14_GREEN), 0.0F);
        assertArrayEquals(G14Dimension.BLUE.tint(),
                G14ChannelFilter.selector(SpecialDimensionIds.G14_BLUE), 0.0F);
        assertNull(G14ChannelFilter.selector(SpecialDimensionIds.G08));
        assertEquals("G14Dimension[red, id=2114493792, tint=[1.0, 0.0, 0.0]]",
                G14Dimension.RED.toString());
        assertEquals("G14Dimension[blue, id=1049823113, tint=[0.0, 0.0, 1.0]]",
                G14Dimension.BLUE.toString());
    }

    @Test
    @DisplayName("all three colours are NormalDimensions on the real overworld generator")
    void allThreeAreOverworldShaped() {
        for (G14Dimension colour : COLOURS) {
            assertFalse(colour.usesGeneratedBiomes(),
                    colour.name() + ": the real overworld generator carries its own vanilla biomes");
            assertNull(colour.spawn(), colour.name() + " uses SpawnFinder");
            assertFalse(colour.platformAtSpawn(), colour.name());
            assertFalse(colour.holes(), colour.name() + " is not the holes dimension");
        }
    }
}
