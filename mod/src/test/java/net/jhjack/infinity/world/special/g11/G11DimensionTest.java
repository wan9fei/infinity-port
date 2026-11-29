package net.jhjack.infinity.world.special.g11;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Registration and overworld-terrain contract of G11 ({@code /warp darkness}).
 *
 * <p>The radial curve is covered by {@code G11DarknessTest}; this class pins the dimension-level
 * contract: {@code NormalDimension} terrain (real overworld generator, no {@code _generated} biomes),
 * the black fog constant and a {@code SpawnFinder} arrival.
 */
class G11DimensionTest {

    @Test
    @DisplayName("G11 is 'darkness (1210674279)' and is rooted in the real overworld generator")
    void overworldContract() {
        G11Dimension darkness = G11Dimension.instance();
        assertEquals(1210674279, darkness.id());
        assertEquals(SpecialDimensionIds.G11, darkness.id());
        assertEquals("darkness", darkness.name());
        assertEquals("darkness (1210674279)", darkness.describe());
        assertEquals("G11Dimension[darkness (lit within 50, black past 100), id=1210674279]",
                darkness.toString());

        assertFalse(darkness.usesGeneratedBiomes(),
                "the real overworld generator carries its own vanilla biomes");
        assertNull(darkness.spawn(), "G11 uses SpawnFinder");
        assertFalse(darkness.platformAtSpawn());
        assertFalse(darkness.holes(), "G11 is not the holes dimension");
        assertEquals(0.0F, G11Dimension.AMBIENT_LIGHT, 0.0F, "NormalDimension ambient light");
        assertEquals(0x000000, G11Dimension.FOG_COLOR,
                "G11.getBrightnessDependentFogColor -> Vec3.ZERO");
    }

    @Test
    @DisplayName("the multiplier is 1 within 50 blocks and 0 from 100 blocks on")
    void tintIsTheRadialDarkness() {
        // BatchCBlockTintMixin / BatchCIndigoTintMixin / BatchCEntityTintMixin apply
        // G11Darkness.argb(x, z) while inside this dimension.
        assertEquals(G11Darkness.WHITE, G11Darkness.argb(0, 0));
        assertEquals(G11Darkness.WHITE, G11Darkness.argb(49, 0));
        assertEquals(G11Darkness.BLACK, G11Darkness.argb(100, 0));
        assertEquals(G11Darkness.BLACK, G11Darkness.argb(1_000_000, -1_000_000));
        int middle = G11Darkness.argb(75, 0);
        assertTrue(middle != G11Darkness.WHITE && middle != G11Darkness.BLACK,
                "75 blocks out must be between lit and black, was " + Integer.toHexString(middle));
    }
}
