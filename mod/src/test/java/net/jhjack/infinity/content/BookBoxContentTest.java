package net.jhjack.infinity.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the {@code book_box} content generator (no Minecraft classes involved).
 *
 * <p>The golden SHA-256 values were produced by a separate literal transcription of
 * {@code BookBoxBlock#use} (1.16 snapshot) so they lock the exact RNG call order and arithmetic,
 * not merely "16 pages of something".
 */
class BookBoxContentTest {

    /** {@code facing=north, x=5, y=64, z=-3}: j=10, k=0, chunk (0,-1), seed (10<<8)+(64<<4)+0. */
    private static final String GOLDEN_A =
            "bdc9d952d6baa2305a9e25f625d6f433a17a295a39aec3ed8d03396079d6076d";

    /** {@code facing=east, x=-20, y=70, z=37}: j=10, k=1, chunk (-2,2), seed 3681. */
    private static final String GOLDEN_B =
            "f017a4263dcfbd4dfa93eb8538e9d020568b4407d8302d4f40554f8b170f0d2f";

    // ---------------------------------------------------------------------------------------
    // j / k from facing + coordinates (BookBoxBlock.java:44-61)
    // ---------------------------------------------------------------------------------------

    @Test
    void northIndexAndRow() {
        assertEquals(BookBoxContent.Facing.NORTH, BookBoxContent.Facing.valueOf("NORTH"));
        assertEquals(10, BookBoxContent.j(BookBoxContent.Facing.NORTH, 5, 999));
        assertEquals(15, BookBoxContent.j(BookBoxContent.Facing.NORTH, 0, 0));
        assertEquals(14, BookBoxContent.j(BookBoxContent.Facing.NORTH, 1, 0));
        assertEquals(15, BookBoxContent.j(BookBoxContent.Facing.NORTH, 16, 0));
        assertEquals(0, BookBoxContent.j(BookBoxContent.Facing.NORTH, -1, 0));
        assertEquals(0, BookBoxContent.k(BookBoxContent.Facing.NORTH));
    }

    @Test
    void southIndexAndRow() {
        assertEquals(0, BookBoxContent.j(BookBoxContent.Facing.SOUTH, 0, 999));
        assertEquals(1, BookBoxContent.j(BookBoxContent.Facing.SOUTH, 1, 0));
        assertEquals(15, BookBoxContent.j(BookBoxContent.Facing.SOUTH, 15, 0));
        assertEquals(0, BookBoxContent.j(BookBoxContent.Facing.SOUTH, 16, 0));
        assertEquals(15, BookBoxContent.j(BookBoxContent.Facing.SOUTH, -1, 0));
        assertEquals(2, BookBoxContent.k(BookBoxContent.Facing.SOUTH));
    }

    @Test
    void eastIndexAndRow() {
        assertEquals(10, BookBoxContent.j(BookBoxContent.Facing.EAST, 1234, 5));
        assertEquals(15, BookBoxContent.j(BookBoxContent.Facing.EAST, 0, 0));
        assertEquals(0, BookBoxContent.j(BookBoxContent.Facing.EAST, 0, -1));
        assertEquals(1, BookBoxContent.k(BookBoxContent.Facing.EAST));
    }

    @Test
    void westIndexAndRow() {
        assertEquals(5, BookBoxContent.j(BookBoxContent.Facing.WEST, 1234, 5));
        assertEquals(0, BookBoxContent.j(BookBoxContent.Facing.WEST, 0, 0));
        assertEquals(15, BookBoxContent.j(BookBoxContent.Facing.WEST, 0, -1));
        assertEquals(3, BookBoxContent.k(BookBoxContent.Facing.WEST));
    }

    @Test
    void onlyInnerFourteenColumnsProduceBooks() {
        assertFalse(BookBoxContent.producesBook(0));
        assertFalse(BookBoxContent.producesBook(-1));
        assertFalse(BookBoxContent.producesBook(15));
        assertFalse(BookBoxContent.producesBook(16));
        for (int j = 1; j < 15; j++) {
            assertTrue(BookBoxContent.producesBook(j), "j=" + j);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Pages
    // ---------------------------------------------------------------------------------------

    @Test
    void pagesAreSixteenByOneHundredTwentyEight() {
        List<String> pages = BookBoxContent.pages(0, -1, 10, 64, 0);
        assertEquals(BookBoxContent.PAGE_COUNT, pages.size());
        assertEquals(16, pages.size());
        for (String page : pages) {
            assertEquals(BookBoxContent.PAGE_LENGTH, page.length());
            assertEquals(128, page.length());
        }
    }

    @Test
    void pagesOnlyUseTheTwentyNineCharacterAlphabet() {
        Set<Character> allowed = new HashSet<>();
        for (char c : BookBoxContent.ALPHABET.toCharArray()) {
            allowed.add(c);
        }
        assertEquals(29, BookBoxContent.ALPHABET_SIZE);
        assertEquals(29, allowed.size());
        for (String page : BookBoxContent.pages(-2, 2, 10, 70, 1)) {
            for (char c : page.toCharArray()) {
                assertTrue(allowed.contains(c), "unexpected character '" + c + "'");
            }
        }
    }

    @Test
    void sameCoordinatesAlwaysProduceTheSamePages() {
        List<String> first = BookBoxContent.pages(0, -1, 10, 64, 0);
        List<String> second = BookBoxContent.pages(0, -1, 10, 64, 0);
        assertEquals(first, second);

        BookBoxContent.Book a = BookBoxContent.book(BookBoxContent.Facing.NORTH, 5, 64, -3);
        BookBoxContent.Book b = BookBoxContent.book(BookBoxContent.Facing.NORTH, 5, 64, -3);
        assertEquals(a, b);
        assertEquals(a.pages(), b.pages());
    }

    @Test
    void differentColumnsOrRowsProduceDifferentPages() {
        List<String> base = BookBoxContent.pages(0, -1, 10, 64, 0);
        assertNotEquals(base, BookBoxContent.pages(0, -1, 11, 64, 0));
        assertNotEquals(base, BookBoxContent.pages(0, -1, 10, 65, 0));
        assertNotEquals(base, BookBoxContent.pages(0, -1, 10, 64, 1));
        assertNotEquals(base, BookBoxContent.pages(1, -1, 10, 64, 0));
    }

    @Test
    void pagesMatchTheGoldenVector() throws Exception {
        String pages = String.join("", BookBoxContent.pages(0, -1, 10, 64, 0));
        assertEquals(GOLDEN_A, sha256(pages));
        assertTrue(pages.startsWith("iifnbilnctmmrek.rj  ,xdbszaylepwi"));

        String pagesB = String.join("", BookBoxContent.pages(-2, 2, 10, 70, 1));
        assertEquals(GOLDEN_B, sha256(pagesB));
    }

    /**
     * Locks the exact coordinate used by the M6a live acceptance run
     * ({@code book_box} at 5,101,4 facing north): 16 pages of 128 chars and the title
     * {@code 0/0/0/10/101}. The hash was also recomputed from the in-game NBT captured with
     * {@code /data get entity @e[type=item]}.
     */
    @Test
    void liveAcceptanceCoordinateMatchesGolden() throws Exception {
        List<String> pages = BookBoxContent.pages(0, 0, 10, 101, 0);
        assertEquals(16, pages.size());
        assertEquals("0b78829fbf9c2e35c3ab034752b484e7c3386487b750415803418b01f61cc264",
                sha256(String.join("", pages)));
        assertEquals("0/0/0/10/101", BookBoxContent.title(0, 0, 0, 10, 101));
    }

    // ---------------------------------------------------------------------------------------
    // Whole book: title / author / chunk maths
    // ---------------------------------------------------------------------------------------

    @Test
    void titleIsChunkXSlashChunkZSlashKSlashJSlashY() {
        assertEquals("0/-1/0/10/64",
                BookBoxContent.title(0, -1, 0, 10, 64));
        assertEquals("-2/2/1/10/70",
                BookBoxContent.title(-2, 2, 1, 10, 70));
        assertEquals(BookBoxContent.AUTHOR, "\u00a7kUniverse itself");
    }

    @Test
    void bookDerivesChunkCoordinatesWithArithmeticShift() {
        BookBoxContent.Book book =
                BookBoxContent.book(BookBoxContent.Facing.EAST, -20, 70, 37);
        assertEquals("-2/2/1/10/70", book.title());
        assertEquals(BookBoxContent.AUTHOR, book.author());
        assertEquals(16, book.pages().size());

        BookBoxContent.Book north =
                BookBoxContent.book(BookBoxContent.Facing.NORTH, 5, 64, -3);
        assertEquals("0/-1/0/10/64", north.title());
    }

    @Test
    void borderColumnsReturnNoBook() {
        assertNull(BookBoxContent.book(BookBoxContent.Facing.SOUTH, 0, 64, 0));
        assertNull(BookBoxContent.book(BookBoxContent.Facing.SOUTH, 15, 64, 0));
        assertNull(BookBoxContent.book(BookBoxContent.Facing.NORTH, 0, 64, 0));
        assertEquals(16,
                BookBoxContent.book(BookBoxContent.Facing.SOUTH, 1, 64, 0).pages().size());
    }

    private static String sha256(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.US_ASCII));
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(Character.forDigit((b >> 4) & 0xF, 16));
            out.append(Character.forDigit(b & 0xF, 16));
        }
        return out.toString();
    }
}
