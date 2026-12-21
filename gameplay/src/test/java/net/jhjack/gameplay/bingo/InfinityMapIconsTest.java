package net.jhjack.gameplay.bingo;

import java.io.IOException;
import java.util.HashSet;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InfinityMapIconsTest {
    @Test
    void allSevenFallbacksResolveFromTheRealModResourcesAndOpenIndependently() throws IOException {
        for (String item : new String[]{"ant", "book_box", "cursor", "fine_item", "footprint", "zone", "netherite_stairs"}) {
            String key = "infinity:" + item;
            try (var a = InfinityMapIcons.fallback(key); var b = InfinityMapIcons.fallback(key)) {
                assertNotNull(a, key);
                assertNotSame(a, b);
                var icon = ImageIO.read(a);
                assertEquals(16, icon.getWidth());
                assertEquals(16, icon.getHeight());
                var colors = new HashSet<Integer>();
                int visible = 0;
                for (int color : icon.getRGB(0, 0, 16, 16, null, 0, 16)) {
                    colors.add(color);
                    if ((color >>> 24) > 0) visible++;
                }
                assertTrue(visible > 0 && colors.size() > 1, key + " empty");
                assertEquals(137, b.read());
            }
        }
    }

    @Test
    void noFallbackForUnknownIdsOrPathFragments() {
        assertNull(InfinityMapIcons.fallback(null));
        assertNull(InfinityMapIcons.fallback("minecraft:barrier"));
        assertNull(InfinityMapIcons.fallback("infinity:../cursor"));
        assertNull(InfinityMapIcons.fallback("custom:footprint"));
    }
}
