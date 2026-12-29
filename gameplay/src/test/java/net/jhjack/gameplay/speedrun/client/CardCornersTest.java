package net.jhjack.gameplay.speedrun.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CardCornersTest {
    private static int[][] render(int size, boolean teamBorder) {
        return render(size, teamBorder, false);
    }

    private static int[][] render(int size, boolean teamBorder, boolean numbered) {
        var pixels = new int[size][size];
        CardCorners.paint((x0, y0, x1, y1, color) -> {
            assertTrue(x0 < x1 && y0 < y1);
            for (int x = x0; x < x1; x++) for (int y = y0; y < y1; y++)
                pixels[x - 11][y - 21] = color;
        }, 11, 21, size, size, teamBorder, numbered);
        return pixels;
    }

    @Test void bracketsLeaveTheItemAndProgressVisibleAcrossMenuScales() {
        for (int size = 17; size <= 32; size++) {
            var pixels = render(size, false);
            assertNotEquals(0, pixels[0][0]);
            assertNotEquals(pixels[0][0], pixels[1][1]);
            for (int x = 0; x < size; x++) for (int y = 0; y < size; y++) {
                assertEquals(pixels[x][y], pixels[size - 1 - x][y]);
                assertEquals(pixels[x][y], pixels[x][size - 1 - y]);
                if (x >= 2 && y >= 2 && x < size - 2 && y < size - 2) assertEquals(0, pixels[x][y]);
            }
        }
    }

    @Test void opponentsKeepBothPixelsOfTheirOriginalBorder() {
        var pixels = render(20, true);
        assertEquals(render(20, false)[1][1], pixels[2][2]);
        assertNotEquals(0, pixels[17][17]);
        for (int x = 0; x < 20; x++) for (int y = 0; y < 20; y++) {
            if (x < 2 || y < 2 || x >= 18 || y >= 18 || x == 10 || y == 10)
                assertEquals(0, pixels[x][y]);
        }
    }

    @Test void countAndItsShadowRemainIntactWithEitherBorder() {
        var plain = render(20, false, true);
        var team = render(20, true, true);
        for (int x = 7; x <= 18; x++) for (int y = 11; y <= 18; y++) {
            assertEquals(0, plain[x][y]);
            assertEquals(0, team[x][y]);
        }
        assertNotEquals(0, plain[19][19]);
        assertEquals(0, team[19][19]);
    }
}
