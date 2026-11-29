package net.jhjack.infinity.world.special.g09;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Registration and overworld-terrain contract of G09 ({@code /warp chess}).
 *
 * <p>The checkerboard arithmetic itself is covered by {@code G09ChessTest}; this class pins the
 * dimension-level contract: {@code NormalDimension} terrain (real overworld generator, no
 * {@code _generated} biomes) and a {@code SpawnFinder} arrival.
 */
class G09DimensionTest {

    @Test
    @DisplayName("G09 is 'chess (94341406)' and is rooted in the real overworld generator")
    void overworldContract() {
        G09Dimension chess = G09Dimension.instance();
        assertEquals(94341406, chess.id());
        assertEquals(SpecialDimensionIds.G09, chess.id());
        assertEquals("chess", chess.name());
        assertEquals("chess (94341406)", chess.describe());
        assertEquals("G09Dimension[chess, id=94341406]", chess.toString());

        assertFalse(chess.usesGeneratedBiomes(),
                "the real overworld generator carries its own vanilla biomes");
        assertNull(chess.spawn(), "G09 uses SpawnFinder");
        assertFalse(chess.platformAtSpawn());
        assertFalse(chess.holes(), "G09 is not the holes dimension");
        assertEquals(0.0F, G09Dimension.AMBIENT_LIGHT, 0.0F, "NormalDimension ambient light");
    }

    @Test
    @DisplayName("the tint the client applies is the (x^y^z)&1 checkerboard")
    void tintIsTheCheckerboard() {
        // The batch-C hooks call G09Chess.argb(x, y, z) while inside this dimension.
        assertEquals(G09Chess.BLACK, G09Chess.argb(1, 0, 0));
        assertEquals(G09Chess.WHITE, G09Chess.argb(1, 1, 0));
        assertEquals(G09Chess.WHITE, G09Chess.argb(0, 0, 0));
        assertEquals(G09Chess.BLACK, G09Chess.argb(-1, -1, -1));
    }
}
