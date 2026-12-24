package net.jhjack.gameplay.bingo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompositeTooltipTest {
    @Test
    void keepsBothPanelsOnScreenAtEveryCorner() {
        for (int x : new int[]{0, 160, 319}) {
            for (int y : new int[]{0, 120, 239}) {
                for (int[] panel : new int[][]{{114, 34}, {154, 74}, {214, 114}}) {
                    var anchor = CompositeTooltip.anchor(320, 240, x, y, 136, 108, panel[0], panel[1]);
                    int left = anchor.x() - 4;
                    int top = anchor.y() - panel[1] - 6;
                    assertTrue(top > 0, "YAMB would move the icons below the details");
                    assertTrue(left >= 0 && left + panel[0] <= 320);
                    assertTrue(anchor.x() + 136 + 4 <= 320);
                    assertTrue(anchor.y() + 108 + 6 <= 240);
                }
            }
        }
    }

    @Test
    void respectsTheWiderPanelWhenChoosingASide() {
        var anchor = CompositeTooltip.anchor(360, 250, 204, 130, 85, 70, 174, 74);
        assertTrue(anchor.x() - 4 + 174 < 204);
    }

    @Test
    void noImagesReserveNoPanelSpace() {
        assertEquals(4, CompositeTooltip.anchor(320, 240, 30, 5, 120, 170, 0, 0).y());
    }
}
