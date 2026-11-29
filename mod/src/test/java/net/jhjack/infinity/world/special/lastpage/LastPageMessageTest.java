package net.jhjack.infinity.world.special.lastpage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.core.DimHash;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link LastPageMessage}: the AES/PBKDF2 payload of 20w14's LastPage dimension.
 *
 * <p>The ciphertext and IV are the snapshot's own constants, the passphrase is the canonical trigger,
 * and the decrypted text is what a player saw in the original. The wrong-passphrase branch is the
 * original's {@code catch}-block behaviour and is tested too.
 */
class LastPageMessageTest {

    @Test
    @DisplayName("the passphrase is the canonical trigger and hashes to the LastPage id")
    void passphraseIsTheTrigger() {
        assertEquals(DimHash.LAST_PAGE_TRIGGER, LastPageMessage.PASSPHRASE);
        assertEquals(DimHash.LAST_PAGE_HASH, DimHash.hash(LastPageMessage.PASSPHRASE));
        assertEquals(SpecialDimensionIds.LAST_PAGE, DimHash.hash(LastPageMessage.PASSPHRASE));
    }

    @Test
    @DisplayName("the payload is the original's 416-byte ciphertext")
    void payloadSize() {
        assertEquals(416, LastPageMessage.ciphertextLength());
    }

    @Test
    @DisplayName("the canonical phrase decrypts the hidden message")
    void decodesTheMessage() {
        String[] lines = LastPageMessage.decode(LastPageMessage.PASSPHRASE);
        assertNotNull(lines, "the canonical phrase must decrypt the payload");
        assertEquals(10, lines.length);
        assertEquals("Hello!", lines[0]);
        assertEquals("", lines[1]);
        assertTrue(lines[2].startsWith("Only purpose of this message was to troll completionists"),
                lines[2]);
        assertEquals(105, lines[2].length());
        assertTrue(lines[3].startsWith("I hope it wasn't cracked by accident"), lines[3]);
        assertEquals("", lines[4]);
        assertTrue(lines[5].startsWith("Written during time of plague by boq"), lines[5]);
        assertEquals("", lines[6]);
        assertTrue(lines[7].contains("All these worlds are yours, except Europa"), lines[7]);
        assertTrue(lines[7].contains("Use them together. Use them in peace."), lines[7]);
        assertEquals("", lines[8]);
        // The message's only non-ASCII character is the trade mark sign after "Europa" in its last
        // line ("Europa(TM) the Moon sold separately", the joke the asterisk in line 7 points at).
        assertEquals("* Europa\u2122 the Moon sold separately.", lines[9]);
        assertTrue(LastPageFont.hasGlyph(lines[9].charAt(8)), "the trade mark has a glyph");
        assertEquals('\u2122', lines[9].charAt(8));
        // 402 characters of text in 10 lines (line 2 is the longest at 105).
        assertEquals(402, totalLength(lines));
    }

    @Test
    @DisplayName("the class-level message is decoded once and is the same text")
    void staticMessage() {
        assertTrue(LastPageMessage.isDecoded());
        assertEquals(10, LastPageMessage.lineCount());
        assertEquals("Hello!", LastPageMessage.line(0));
        assertNull(LastPageMessage.line(-1));
        assertNull(LastPageMessage.line(10));
        assertEquals('H', LastPageMessage.charAt(0, 0));
        assertEquals('e', LastPageMessage.charAt(0, 1));
        assertEquals(0, LastPageMessage.charAt(0, 99), "out of range is 0, not an exception");
        assertEquals(0, LastPageMessage.charAt(-1, 0));

        // lines() hands out a copy: mutating it must not change the class-level message.
        String[] copy = LastPageMessage.lines();
        copy[0] = "tampered";
        assertEquals("Hello!", LastPageMessage.line(0));
    }

    @Test
    @DisplayName("a wrong passphrase fails the cipher and prints the Jurassic Park line")
    void wrongPassphrase() {
        assertNull(LastPageMessage.decode("wrong"),
                "AES/CBC with a wrong key must not decrypt the payload");
        assertNull(LastPageMessage.decode(
                "this_is_a_very_long_phrase_that_hopefully_is_not_in_any_dictionary "));

        String[] error = LastPageMessage.decodeOrError("nope");
        assertEquals(1, error.length);
        assertEquals(LastPageMessage.WRONG_PASSPHRASE, error[0]);
        assertEquals("Uh uh uh! You didn't say the magic word!", error[0]);

        // The canonical phrase never takes the error branch.
        String[] decoded = LastPageMessage.decodeOrError(LastPageMessage.PASSPHRASE);
        assertEquals(10, decoded.length);
        assertFalse(decoded[0].equals(LastPageMessage.WRONG_PASSPHRASE));
    }

    @Test
    @DisplayName("the spawn point is the first grass block of the message, one block above it")
    void spawnPointIsOnTheMessage() {
        BlockPos spawn = LastPageMessage.spawnPoint();
        assertNotNull(spawn, "the message has pixels");
        assertEquals(0, spawn.getX());
        assertEquals(LastPageMessage.TEXT_Y + 1, spawn.getY());
        assertEquals(0, spawn.getZ());

        // 'H' of "Hello!" starts at (0, 20, 0) and row 0 = 0x88, so the block below the spawn point is
        // the first glyph pixel.
        assertEquals(0x88, LastPageFont.glyph('H')[0]);
        assertTrue(LastPageFont.pixel('H', 0, 0));

        // The message floor is y=20, the spawn is one above it, and the original's spawn height is 30.
        assertEquals(20, LastPageMessage.TEXT_Y);
        assertEquals(30, LastPageMessage.ORIGINAL_SPAWN_HEIGHT);
        assertEquals(8, LastPageMessage.CELL);
    }

    @Test
    @DisplayName("the summary mentions the first line")
    void summary() {
        assertTrue(LastPageMessage.summary().startsWith("10 line(s)"), LastPageMessage.summary());
        assertTrue(LastPageMessage.summary().contains("Hello!"));
    }

    private static int totalLength(String[] lines) {
        int total = 0;
        for (String line : lines) {
            total += line.length();
        }
        return total;
    }
}
