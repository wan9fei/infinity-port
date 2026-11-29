package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** {@link BingoPoolGuard} 的纯逻辑单测（不加载 Minecraft/Bingo 类）。 */
class BingoPoolGuardTest {

    @Test
    void difficultyArgsFormatsFiveIntegersInTierOrder() {
        assertEquals("0 0 0 0 25", BingoPoolGuard.difficultyArgs(new int[] {0, 0, 0, 0, 25}),
                "/bingo difficulty 接受 5 个整数：S A B C D");
        assertEquals("0 1 5 10 9", BingoPoolGuard.difficultyArgs(new int[] {0, 1, 5, 10, 9}));
    }

    @Test
    void difficultyArgsFallsBackToDefaultForNull() {
        assertEquals("0 0 0 0 25", BingoPoolGuard.difficultyArgs(null));
    }

    @Test
    void parseDistributionHandlesBingoFormat() {
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                new int[] {0, 0, 8, 2, 15},
                BingoPoolGuard.parseDistribution("[0, 0, 8, 2, 15]"));
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                new int[] {0, 0, 0, 0, 25},
                BingoPoolGuard.parseDistribution("[0,0,0,0,25]"));
        org.junit.jupiter.api.Assertions.assertNull(BingoPoolGuard.parseDistribution("[]x"));
        org.junit.jupiter.api.Assertions.assertNull(BingoPoolGuard.parseDistribution(null));
    }

    @Test
    void difficultyArgsFormatsFiveIntegers() {
        org.junit.jupiter.api.Assertions.assertEquals(
                "0 0 8 2 15", BingoPoolGuard.difficultyArgs(new int[] {0, 0, 8, 2, 15}));
        org.junit.jupiter.api.Assertions.assertEquals(
                "0 0 0 0 25", BingoPoolGuard.difficultyArgs(null));
    }
}
