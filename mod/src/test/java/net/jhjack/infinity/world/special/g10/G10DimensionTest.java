package net.jhjack.infinity.world.special.g10;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Registration and overworld-terrain contract of G10 ({@code /warp blacklight}).
 *
 * <p>The lightmap inversion formula is covered by {@code G10BlacklightTest}; this class pins the
 * dimension-level contract: {@code NormalDimension} terrain (real overworld generator with real caves
 * to light up, no {@code _generated} biomes) and a {@code SpawnFinder} arrival.
 */
class G10DimensionTest {

    @Test
    @DisplayName("G10 is 'blacklight (1174283440)' and is rooted in the real overworld generator")
    void overworldContract() {
        G10Dimension blacklight = G10Dimension.instance();
        assertEquals(1174283440, blacklight.id());
        assertEquals(SpecialDimensionIds.G10, blacklight.id());
        assertEquals("blacklight", blacklight.name());
        assertEquals("blacklight (1174283440)", blacklight.describe());
        assertEquals("G10Dimension[blacklight (lightmap inverted: 1 - c), id=1174283440]",
                blacklight.toString());

        assertFalse(blacklight.usesGeneratedBiomes(),
                "the real overworld generator carries its own vanilla biomes");
        assertNull(blacklight.spawn(), "G10 uses SpawnFinder");
        assertFalse(blacklight.platformAtSpawn());
        assertFalse(blacklight.holes(), "G10 is not the holes dimension");
        assertEquals(0.0F, G10Dimension.AMBIENT_LIGHT, 0.0F, "NormalDimension ambient light");
    }

    @Test
    @DisplayName("the render hook inverts the finished lightmap texel")
    void tintIsTheLightmapInversion() {
        // BatchCBlacklightMixin applies G10Blacklight.invertArgb to every texel of the lightmap.
        assertEquals(0xFFFFFFFF, G10Blacklight.invertArgb(0xFF000000));
        assertEquals(0xFF000000, G10Blacklight.invertArgb(0xFFFFFFFF));
        assertEquals(0xFF7F7F7F, G10Blacklight.invertArgb(0xFF808080));
    }
}
