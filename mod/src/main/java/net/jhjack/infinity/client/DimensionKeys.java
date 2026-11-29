package net.jhjack.infinity.client;

/**
 * Pure-Java parsing of an {@code infinity} dimension key.
 *
 * <p>A 20w14 dimension is named {@code infinity:dim_<id>} where {@code <id>} is the same 31-bit
 * integer that seeds {@link net.jhjack.infinity.core.DimensionSpec#from(int)}. This class contains
 * no Minecraft types on purpose: the key format is the one piece of client-side logic that can be
 * unit-tested without booting the game (see {@code DimensionKeysTest}).
 *
 * <p>Accepted: {@code infinity:dim_1}, {@code infinity:dim_-5}, {@code infinity:dim_2147483646}.
 * Rejected: any other namespace, empty suffix, non-digits, {@code +7}, out-of-range values.
 */
public final class DimensionKeys {

    /** The namespace every generated dimension lives in. */
    public static final String INFINITY_NAMESPACE = "infinity";

    /** Path prefix of a generated dimension: {@code dim_}. */
    public static final String DIMENSION_PREFIX = "dim_";

    private DimensionKeys() {}

    /**
     * Extracts the dimension id from a resource identifier.
     *
     * @param namespace the identifier namespace ({@code infinity} for generated dimensions)
     * @param path      the identifier path ({@code dim_<id>})
     * @return the id, or {@code null} when this is not a generated infinity dimension
     */
    public static Integer parseId(String namespace, String path) {
        if (!INFINITY_NAMESPACE.equals(namespace) || path == null || !path.startsWith(DIMENSION_PREFIX)) {
            return null;
        }
        String digits = path.substring(DIMENSION_PREFIX.length());
        if (!isDecimalInteger(digits)) {
            return null;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException overflow) {
            // More than 10 digits / outside the int range: not a key this mod ever creates.
            return null;
        }
    }

    /**
     * Fully resolves an identifier to its cached celestial-body spec.
     *
     * @return the spec, or {@code null} for every non-infinity / malformed dimension
     */
    public static CachedSpec resolve(String namespace, String path) {
        Integer id = parseId(namespace, path);
        return id == null ? null : CachedSpec.forId(id);
    }

    private static boolean isDecimalInteger(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        int start = value.charAt(0) == '-' ? 1 : 0;
        if (start >= value.length()) {
            return false;
        }
        for (int i = start; i < value.length(); i++) {
            if (value.charAt(i) < '0' || value.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }
}
