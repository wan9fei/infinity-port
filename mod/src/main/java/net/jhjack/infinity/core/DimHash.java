package net.jhjack.infinity.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Text to dimension id, exactly like 20w14inf's {@code DimHash}.
 *
 * <pre>
 * id = asInt(sha256(text + ":why_so_salty#LazyCrypto")) &amp; 0x7FFFFFFF
 * </pre>
 *
 * <p>{@code asInt} of a Guava {@code HashCode} reads the first four bytes little-endian and
 * interprets them as a signed 32-bit int; the result is then masked to the non-negative range.
 * This class is deliberately free of any Minecraft dependency so it can be unit tested on a bare
 * JVM.
 */
public final class DimHash {

    /** Salt appended to the text before hashing (verbatim from the original code). */
    public static final String SALT = ":why_so_salty#LazyCrypto";

    /** Hash of the {@code LastPage} trigger string (documented golden value). */
    public static final int LAST_PAGE_HASH = 1791460938;

    /**
     * The text that makes the {@code LastPage} easter egg fire. Its {@link #hash(String)} is
     * {@link #LAST_PAGE_HASH}.
     */
    public static final String LAST_PAGE_TRIGGER =
            "this_is_a_very_long_phrase_that_hopefully_is_not_in_any_dictionary";

    private DimHash() {}

    /**
     * @param text book/page text, never {@code null} (an empty string is allowed and hashes to a
     *             well-defined value)
     * @return a non-negative 31-bit dimension id
     */
    public static int hash(String text) {
        if (text == null) {
            throw new NullPointerException("text");
        }
        byte[] digest = sha256((text + SALT).getBytes(StandardCharsets.UTF_8));
        int raw = (digest[0] & 0xFF)
                | (digest[1] & 0xFF) << 8
                | (digest[2] & 0xFF) << 16
                | (digest[3] & 0xFF) << 24;
        return raw & 0x7FFFFFFF;
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException e) {
            // Every conformant JRE ships SHA-256; this is unreachable.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
