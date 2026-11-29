package net.jhjack.infinity.core;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Parsing of the {@code infinity:dim_<id>} dimension keys, on the <b>game</b> side.
 *
 * <p>The server needs to answer "which 20w14 id is this level?" in a few hot paths (the
 * post-decoration hook, the return-portal rule). {@code client.DimensionKeys} used to be the only
 * parser; it is client-side by package and it also drags in {@code CachedSpec}. This class keeps the
 * pure format knowledge in {@code core} and is what both sides use now.
 */
public final class DimensionIds {

    /** The namespace every generated dimension lives in. */
    public static final String NAMESPACE = "infinity";

    /** Path prefix of a generated dimension: {@code dim_}. */
    public static final String PATH_PREFIX = "dim_";

    private DimensionIds() {}

    /** The dimension key of a 20w14 id ({@code infinity:dim_<id>}). */
    public static ResourceKey<Level> keyOf(int id) {
        return ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                net.minecraft.resources.Identifier.fromNamespaceAndPath(NAMESPACE, PATH_PREFIX + id));
    }

    /** @return the id, or {@code null} when this is not a generated infinity dimension */
    public static Integer parse(String namespace, String path) {
        if (!NAMESPACE.equals(namespace) || path == null || !path.startsWith(PATH_PREFIX)) {
            return null;
        }
        String digits = path.substring(PATH_PREFIX.length());
        if (!isDecimalInteger(digits)) {
            return null;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException overflow) {
            return null;
        }
    }

    /** @return the id of {@code key}, or {@code null} for vanilla / foreign dimensions */
    public static Integer of(ResourceKey<Level> key) {
        return parse(key.identifier().getNamespace(), key.identifier().getPath());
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
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
