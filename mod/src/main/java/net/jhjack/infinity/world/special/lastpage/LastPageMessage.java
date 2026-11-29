package net.jhjack.infinity.world.special.lastpage;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.spec.KeySpec;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import net.minecraft.core.BlockPos;

/**
 * 20w14inf's hidden "last page" message — the payload of the {@code LastPage} dimension
 * (id 1791460938) and the code that unlocks it.
 *
 * <h2>Original (1.16, deobfuscated {@code LastPage.Generator})</h2>
 * <pre>
 * SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
 * KeySpec s = new PBEKeySpec(passphrase.toCharArray(), "pinch_of_salt".getBytes(UTF_8), 65536, 128);
 * Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
 * c.init(DECRYPT_MODE, new SecretKeySpec(f.generateSecret(s).getEncoded(), "AES"),
 *        new IvParameterSpec(IVS));
 * String[] lines = UTF_8.decode(ByteBuffer.wrap(c.doFinal(DATA))).toString().split("\n");
 * // any exception: LOGGER.warn("No."); return {"Uh uh uh! You didn't say the magic word!"};
 * </pre>
 *
 * <p>The passphrase was the <b>text the player typed</b> (the last {@code /warp} argument, or the
 * text of the book burnt in a portal); the canonical trigger
 * {@code this_is_a_very_long_phrase_that_hopefully_is_not_in_any_dictionary} hashes to this
 * dimension's id and decrypts the 416-byte payload. 26.3's G-series framework routes dimensions by id
 * only ({@code SpecialDimension#createGenerator} gets a {@code DimensionSpec}, not the text), so the
 * port always decrypts with that canonical phrase — which is exactly what a player sees after typing
 * it — and keeps {@link #decode(String)} public so the wrong-passphrase branch (the Jurassic Park
 * glyphs) stays testable and reachable.
 *
 * <p>The decrypted text (10 lines, 402 characters) is the boq message quoted by the wiki:
 * <i>"All these worlds are yours, except Europa*…"</i> plus the explanation that it was written during
 * the plague.
 */
public final class LastPageMessage {

    /** The canonical trigger text: hashes to 1791460938 and decrypts {@link #CIPHERTEXT}. */
    public static final String PASSPHRASE =
            "this_is_a_very_long_phrase_that_hopefully_is_not_in_any_dictionary";

    /** PBKDF2 salt ({@code "pinch_of_salt"}). */
    public static final String SALT = "pinch_of_salt";
    /** {@code PBEKeySpec(..., 65536, 128)}. */
    public static final int ITERATIONS = 65536;
    /** Key length in bits ({@code 128}). */
    public static final int KEY_BITS = 128;

    /** The original {@code DATA} array, as hex (416 bytes). */
    private static final String CIPHERTEXT_HEX =
            "48b9218c3d19973d45de16a053d704643188b4e0e86999399b9b72272dd0c66aad48889e0e6fb726"
            + "d5e3efc0d0ebc1f207bf8d3dc2876cfe1854c2757334a8121e732c8f85584d860ff37b558af4e207"
            + "68b5acc7848fda543406a2434c3b69525cbfcce6d22d5e2f0af2aaf4016f95898d20c4a46bfe496d"
            + "8095ccf9fa7e62b9a40cd753840ecdf104fdbfdc633f77402e150a1ee9f6a6dcfc969a54ef3a3bb4"
            + "99e4a104701203b27db10b78c5c0dbd113eb5af7bf6d46adfc2229931bec1d3c6d8b4a90c64c6009"
            + "bf563f3e70a860dd40392359e8d8796a9a99e8b767923861ae37cb9c16bc68086288bfe22672c51e"
            + "42893ba36bce7328504dc39ac292b0ab137b8846890b3f1e5c4951edf27a9994268c9c3287f9833d"
            + "d4da8b100e9b4fa0590c54dc2aeb93f9754026129fc649022946ab4b067b4cbe35d719f298ed43e4"
            + "f7913b9323396c6428749680026db5031357883becf14ad86afd8613a23599c4dc02341f3f11e0c3"
            + "8c050975b8e48363ca8260151d26235ae059306c0acc8b02b686eb777e928d3989cb2b800a617a7e"
            + "9167715a652c09056658e894f82a412e";

    /** The original {@code IVS} array (16 bytes). */
    private static final String IV_HEX = "8e7bdc2406021f74b483c2c3d7875296";

    /** The glyphs printed when the passphrase is wrong (the original's catch-block return value). */
    public static final String WRONG_PASSPHRASE = "Uh uh uh! You didn't say the magic word!";

    /** {@code new BlockPos(8 * k, 20, 8 * l)}: the y of the message floor. */
    public static final int TEXT_Y = 20;
    /** {@code LastPage.Generator#getSpawnHeight()} in the original. */
    public static final int ORIGINAL_SPAWN_HEIGHT = 30;
    /** The original prints one character per 8×8 block cell. */
    public static final int CELL = LastPageFont.WIDTH;

    /** The message, decoded once with {@link #PASSPHRASE}. */
    private static final String[] LINES = decodeOrError(PASSPHRASE);

    private LastPageMessage() {}

    // ---------------------------------------------------------------------------------------
    // Accessors
    // ---------------------------------------------------------------------------------------

    /** The decoded message (10 lines), or {@code {WRONG_PASSPHRASE}} if the cipher fails. */
    public static String[] lines() {
        return LINES.clone();
    }

    public static int lineCount() {
        return LINES.length;
    }

    /** The line at {@code index}, or {@code null} outside the message. */
    public static String line(int index) {
        return index < 0 || index >= LINES.length ? null : LINES[index];
    }

    /** The character at {@code line, column}, or {@code 0} outside the message. */
    public static char charAt(int line, int column) {
        String text = line(line);
        if (text == null || column < 0 || column >= text.length()) {
            return 0;
        }
        return text.charAt(column);
    }

    /** True when the message was decoded (false means only the wrong-passphrase line is available). */
    public static boolean isDecoded() {
        return LINES.length != 1 || !WRONG_PASSPHRASE.equals(LINES[0]);
    }

    // ---------------------------------------------------------------------------------------
    // Decryption
    // ---------------------------------------------------------------------------------------

    /** {@link #decode(String)}, falling back to the single wrong-passphrase line. */
    public static String[] decodeOrError(String passphrase) {
        String[] decoded = decode(passphrase);
        return decoded != null ? decoded : new String[] {WRONG_PASSPHRASE};
    }

    /**
     * The original's {@code decodeMessage}: PBKDF2-HMAC-SHA256 (65536 iterations, 128-bit key, salt
     * {@value #SALT}) then AES/CBC/PKCS5 with the fixed IV, UTF-8, split on {@code \n}.
     *
     * @return the message lines, or {@code null} when the passphrase does not decrypt the payload
     *         (the original's {@code catch (Exception)} path); the caller prints the glyphs instead
     */
    public static String[] decode(String passphrase) {
        try {
            byte[] ciphertext = HexFormat.of().parseHex(CIPHERTEXT_HEX);
            byte[] iv = HexFormat.of().parseHex(IV_HEX);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            KeySpec spec = new PBEKeySpec(passphrase.toCharArray(),
                    SALT.getBytes(StandardCharsets.UTF_8), ITERATIONS, KEY_BITS);
            SecretKey secret = factory.generateSecret(spec);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(secret.getEncoded(), "AES"),
                    new IvParameterSpec(iv));
            byte[] plain = cipher.doFinal(ciphertext);
            return StandardCharsets.UTF_8.decode(ByteBuffer.wrap(plain)).toString().split("\n");
        } catch (Exception e) {
            // The original logs "No." and prints the glyphs; the port keeps the branch silent (the
            // canonical phrase always decrypts) and answers null so tests can assert the failure.
            return null;
        }
    }

    /** The ciphertext length in bytes ({@code DATA.length}), for diagnostics and tests. */
    public static int ciphertextLength() {
        return HexFormat.of().parseHex(CIPHERTEXT_HEX).length;
    }

    // ---------------------------------------------------------------------------------------
    // Layout
    // ---------------------------------------------------------------------------------------

    /**
     * The first block of the message: the first set pixel of the first character, in reading order.
     *
     * <p>The original prints character {@code (line, column)} at world {@code (8 * column, 20, 8 * line)}
     * with the glyph's rows running +z and its columns +x, so a pixel {@code (column, row)} of a glyph is
     * the block {@code (8 * column + column, 20, 8 * line + row)}.
     *
     * @return the block <b>above</b> that pixel ({@code y = 21}) for a safe arrival, or {@code null}
     *         when the message has no pixel at all (the caller then uses the original spawn height and a
     *         platform)
     */
    public static BlockPos spawnPoint() {
        for (int line = 0; line < LINES.length; line++) {
            String text = LINES[line];
            for (int column = 0; column < text.length(); column++) {
                char c = text.charAt(column);
                for (int row = 0; row < LastPageFont.HEIGHT; row++) {
                    for (int glyphColumn = 0; glyphColumn < LastPageFont.WIDTH; glyphColumn++) {
                        if (LastPageFont.pixel(c, glyphColumn, row)) {
                            return new BlockPos(CELL * column + glyphColumn, TEXT_Y + 1,
                                    CELL * line + row);
                        }
                    }
                }
            }
        }
        return null;
    }

    /** The first line of the message, for logs ({@code Hello!}). */
    public static String summary() {
        String first = line(0);
        if (first == null) {
            return "<none>";
        }
        return String.format(Locale.ROOT, "%d line(s), first=\"%s%s\"", LINES.length, first,
                first.length() > 40 ? "…" : "");
    }
}
