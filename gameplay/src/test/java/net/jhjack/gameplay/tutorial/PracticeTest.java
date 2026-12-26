package net.jhjack.gameplay.tutorial;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class PracticeTest {
    @Test void onlyTheFiveDisplayedBlocksAreStations() {
        for (int x = -11; x <= 11; x++) {
            assertEquals(-1, Practice.station(x, -1));
            assertEquals(-1, Practice.station(x, 1));
            assertEquals(x % 4 == 0 ? x / 4 + 2 : -1, Practice.station(x, 0));
        }
        assertEquals(-1, Practice.station(12, 0));
    }

    @Test void fullRowHasOneFiveSecondHandoff() {
        Practice run = new Practice();
        assertFalse(run.tap(-1));
        assertFalse(run.tap(1));
        assertTrue(run.tap(0));
        assertFalse(run.tap(0));
        assertTrue(run.tap(1));
        assertTrue(run.tap(2));
        for (int i = 0; i < 100; i++) {
            assertEquals(5 - i / 20, run.seconds());
            assertFalse(run.tap(3));
            assertEquals(i == 99, run.tick());
        }
        assertEquals(0, run.seconds());
        assertFalse(run.tick());
        assertTrue(run.tap(3));
        assertTrue(run.tap(4));
        assertEquals(Practice.GOALS.size(), run.stage());
        assertFalse(run.tap(5));
        assertTrue(run.hint().contains("/tutorial leave"));
    }

    @Test void everyVisitorStartsWithTheirOwnRow() {
        Practice a = new Practice(), b = new Practice();
        assertTrue(a.tap(0));
        assertTrue(a.tap(1));
        assertTrue(a.tap(2));
        assertEquals(0, b.stage());
        assertEquals(0, b.seconds());
        assertTrue(b.tap(0));
        assertEquals(3, a.stage());
        assertEquals(Practice.GOALS.size() + 1, Practice.STOCK.size());
    }
}
