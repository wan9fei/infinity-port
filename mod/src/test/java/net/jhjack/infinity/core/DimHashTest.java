package net.jhjack.infinity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden tests for {@link DimHash}.
 *
 * <p>The expected values come from two independent sources:
 *
 * <ol>
 *   <li>the 43 canonical easter-egg entries in {@code docs/research/04-easter-eggs-canonical.json}
 *       (each entry's {@code hash} field), and
 *   <li>a from-scratch Python {@code hashlib.sha256} re-implementation of the documented algorithm
 *       for the strings that the canonical file does not carry ("the hollow mountain", the empty
 *       string, and the literal {@code "last page"}).
 * </ol>
 *
 * <p>Every value below is asserted verbatim; nothing is recomputed with the code under test.
 */
class DimHashTest {

    /**
     * The 43 canonical entries, {@code name=hash}, copied from
     * {@code docs/research/04-easter-eggs-canonical.json}.
     *
     * <p>Note: for {@code last page} the canonical file records the hash of the <b>trigger
     * string</b> ({@code LastPage}), not the hash of the literal name; {@link
     * #lastPageUsesTheTriggerString()} pins that distinction down.
     */
    private static final String CANONICAL_ENTRIES =
            """
            checkerboard=741472677
            basic=236157810
            fleet=1896587401
            ant=726931095
            sponge=233542201
            shapes=669175628
            credits=1929426645
            colors=378547252
            chess=94341406
            blacklight=1174283440
            darkness=1210674279
            brand=344885676
            llama=31674686
            red=2114493792
            green=1143264807
            blue=1049823113
            missing=1011847535
            library=1902968744
            perfection=264458659
            content=1201319931
            bridges=1113696725
            retro=1384344230
            terminal=214387762
            isolation=1098962767
            skygrid=927632079
            gallery=307219718
            wall=545072168
            notes=1834117187
            patterns=661885389
            nothing=1036032341
            custom=484336196
            slime=1059552697
            spiral=907661935
            tunnels=1141490659
            busy=1028465021
            message=2003598857
            rooms=985130845
            origin=107712651
            pillars=251137100
            decay=1537997313
            zones=1916276638
            holes=894945615
            last page=1791460938
            """;

    private static Map<String, Integer> canonicalEntries() {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (String line : CANONICAL_ENTRIES.strip().split("\n")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            int split = trimmed.lastIndexOf('=');
            map.put(trimmed.substring(0, split), Integer.parseInt(trimmed.substring(split + 1)));
        }
        return map;
    }

    @Test
    @DisplayName("all 43 canonical easter-egg entries hash to their recorded values")
    void canonicalEasterEggs() {
        Map<String, Integer> entries = canonicalEntries();
        assertEquals(43, entries.size(), "the canonical table must hold 43 entries");
        entries.forEach((name, expected) -> {
            if (name.equals("last page")) {
                // The canonical file records the LastPage *trigger* hash for this row, not the hash
                // of the two-word name; lastPageUsesTheTriggerString() pins that down separately.
                return;
            }
            assertEquals(expected, DimHash.hash(name), "hash of easter egg \"" + name + "\"");
        });
        // 42 of the 43 rows are plain name hashes; the 43rd is the trigger string.
        assertEquals(42, entries.entrySet().stream()
                .filter(e -> !e.getKey().equals("last page"))
                .count());
    }

    @Test
    @DisplayName("LastPage: the trigger string hashes to 1791460938, the literal name does not")
    void lastPageUsesTheTriggerString() {
        assertEquals(1791460938, DimHash.hash(DimHash.LAST_PAGE_TRIGGER));
        assertEquals(DimHash.LAST_PAGE_HASH, DimHash.hash(DimHash.LAST_PAGE_TRIGGER));
        // The literal two-word name is a different string, so it must not collide with the trigger.
        assertEquals(1760820202, DimHash.hash("last page"));
        assertNotEquals(DimHash.LAST_PAGE_HASH, DimHash.hash("last page"));
    }

    @Test
    @DisplayName("\"the hollow mountain\" is a stable, documented test vector")
    void theHollowMountain() {
        assertEquals(1603202742, DimHash.hash("the hollow mountain"));
    }

    @Test
    @DisplayName("the empty string still hashes deterministically to a non-negative id")
    void emptyString() {
        assertEquals(1319291256, DimHash.hash(""));
        assertEquals(DimHash.hash(""), DimHash.hash(""));
        assertTrue(DimHash.hash("") >= 0);
    }

    @Test
    @DisplayName("the result is always in [0, 2^31) for arbitrary input")
    void resultIsAlwaysNonNegative() {
        String[] samples = {
            "gallery", "a", "zzzzzzzzzzzzzzzzzzzz", "\u00e9\u00e8\u00ea", "\u4f60\u597d\u4e16\u754c",
            "line1\nline2\ttab", "\uD83D\uDE00", "x".repeat(4096)
        };
        for (String sample : samples) {
            int h = DimHash.hash(sample);
            assertTrue(h >= 0, () -> "hash(" + sample + ") = " + h + " is negative");
        }
    }

    @Test
    @DisplayName("the salt is really being mixed in (and the hash is not identity-like)")
    void saltIsApplied() {
        assertEquals(":why_so_salty#LazyCrypto", DimHash.SALT);
        // Swapping one character for another must change the digest completely.
        assertNotEquals(DimHash.hash("gallery"), DimHash.hash("gallery "));
        assertNotEquals(DimHash.hash("a"), DimHash.hash("b"));
        // Case sensitivity: the original is byte-exact.
        assertNotEquals(DimHash.hash("Ant"), DimHash.hash("ant"));
    }

    @Test
    @DisplayName("null input is a programming error, not a silent 0")
    void nullRejected() {
        assertThrows(NullPointerException.class, () -> DimHash.hash(null));
    }
}
