package net.jhjack.infinity.client;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.infinity.InfinityMod;

/**
 * Opt-in evidence for the M5b/M5c render hooks, plus the one compatibility report that is worth
 * printing even without a debug flag.
 *
 * <p>Everything except {@link #warnIfRenderersReplaced()} is gated on the system property
 * {@code -Dinfinity.debug.render=true}; without it the whole class reduces to a single boolean read
 * at class-initialisation time, so the per-quad hooks pay nothing.
 *
 * <p>Logging is keyed, not timed: {@link #once} logs the first time a key is seen and
 * {@link #oncePerDimension} the first time a dimension id is seen. That makes the lines
 * <b>per dimension</b> instead of per frame/per quad, which is exactly the granularity needed to
 * answer "did this dimension get a tint table, and did the hook see it?" from {@code latest.log}.
 */
@Environment(EnvType.CLIENT)
public final class RenderDiagnostics {

    /** {@code -Dinfinity.debug.render=true}: print one line per dimension and per hook. */
    public static final boolean ENABLED = Boolean.getBoolean("infinity.debug.render");

    private static final Set<String> SEEN_KEYS = ConcurrentHashMap.newKeySet();
    private static final Set<String> SEEN_DIMENSIONS = ConcurrentHashMap.newKeySet();

    private RenderDiagnostics() {}

    /** {@code "#ff910420"} (ARGB hex), or {@code "none"} for {@code -1}. */
    public static String hex(int argb) {
        return argb == -1 ? "none" : String.format(java.util.Locale.ROOT, "#%08x", argb);
    }

    /**
     * {@code "#ff910420"} (ARGB hex) for <b>any</b> colour, including {@code -1}.
     *
     * <p>{@link #hex(int)} deliberately renders {@code -1} as {@code "none"} because that is the
     * "no tint" sentinel of a <em>tint</em> value. A quad/vertex colour uses {@code -1} for plain
     * opaque white, which is a perfectly normal "before" colour in the tint evidence lines (Sodium's
     * {@code MutableQuadViewImpl#baseColor(int)} is {@code -1} for most terrain quads), so those
     * lines must not print {@code none} for it.
     *
     * @param argb any ARGB value, including {@code -1}
     * @return {@code "#%08x"}, never {@code "none"}
     */
    public static String hexColour(int argb) {
        return String.format(java.util.Locale.ROOT, "#%08x", argb);
    }

    /**
     * Logs {@code message} the first time {@code key} is used.
     *
     * @param key     identity of the line, e.g. {@code "spec"} or {@code "indigo"}
     * @param message a {@code {}} format string
     * @param args    format arguments
     */
    public static void once(String key, String message, Object... args) {
        if (!ENABLED || !SEEN_KEYS.add(key)) {
            return;
        }
        InfinityMod.LOGGER.info(message, args);
    }

    /**
     * Logs {@code message} the first time a dimension id is reported by one hook.
     *
     * <p>Chunk meshing runs on many worker threads; the concurrent set keeps this to one line per
     * dimension even when thirty workers reach the hook at the same time.
     *
     * @param dimensionId the 20w14 dimension id
     * @param hook        hook name, so the block and entity paths can be told apart
     * @param message     a {@code {}} format string
     * @param args        format arguments
     */
    public static void oncePerDimension(int dimensionId, String hook, String message, Object... args) {
        if (!ENABLED || !SEEN_DIMENSIONS.add(dimensionId + ":" + hook)) {
            return;
        }
        InfinityMod.LOGGER.info(message, args);
    }

    /**
     * Reports which block-tint path the installed renderer leaves active.
     *
     * <p>Sodium and Embeddium replace the chunk mesher ({@code ModelBlockRenderer} / Indigo's
     * {@code AltModelBlockRendererImpl}) with their own {@code BlockRenderer}, so the M5c
     * {@code tintVariants} multiplication in the vanilla/Indigo mixins never runs there. Sodium is
     * <b>covered</b>: {@code SodiumBlockRendererMixin} multiplies the quad colour in Sodium's
     * {@code BlockRenderer#bufferQuad}, so on Sodium this method logs an INFO that the bridge is
     * active instead of the old "tint is lost" warning. Embeddium is a different mesher and is not
     * bridged, so it keeps its warning. Both keep per-face shade and the lightmap noise because
     * their light pipelines still call vanilla {@code CardinalLighting#byFace} and they still bind
     * the vanilla {@code Lightmap} texture.
     *
     * <p>Iris runs a shader pack that computes its own lighting and usually samples its own
     * lightmap, so the block tint and the lightmap noise may be invisible while a pack is active,
     * even though Sodium's mesher (and therefore the tint bridge) still runs.
     *
     * <p>This is a report, not a refusal to load: everything else still works.
     */
    public static void warnIfRenderersReplaced() {
        if (isLoaded("sodium") || isLoaded("sodium-fabric")) {
            InfinityMod.LOGGER.info(
                    "[client] Sodium is installed: the per-dimension block tint (tintVariants) is "
                            + "applied through the Sodium tint bridge in Sodium's BlockRenderer "
                            + "(infinity.sodium.mixins.json, wired up by ClientSpecCache); per-face "
                            + "shade and the lightmap noise work as before. Informational only: "
                            + "block tint is supported under Sodium.");
        }
        if (isLoaded("embeddium")) {
            InfinityMod.LOGGER.warn(
                    "[client] Embeddium is installed: it replaces the chunk renderer, so the per-dimension "
                            + "block tint (tintVariants) cannot be applied — blocks will look vanilla. "
                            + "Per-face shade and the lightmap noise still work. Remove Embeddium to see "
                            + "block tints.");
        }
        if (isLoaded("iris") || isLoaded("iris-fabric")) {
            InfinityMod.LOGGER.warn(
                    "[client] Iris is installed: while a shader pack is active it supplies its own "
                            + "lighting/lightmap, so both the per-dimension block tint (tintVariants, "
                            + "which the Sodium tint bridge still applies to the vertex colours) and "
                            + "the 20w14 lightmap noise are likely invisible. Disable the shader pack or "
                            + "remove Iris to see them.");
        }
        if (ENABLED && !anyRendererReplacerLoaded()) {
            InfinityMod.LOGGER.info(
                    "[client] renderer check: no Sodium/Iris/Embeddium; vanilla/Indigo renderer path is active");
        }
    }

    /** True when at least one known renderer-replacing mod is present. */
    public static boolean anyRendererReplacerLoaded() {
        return isLoaded("sodium") || isLoaded("sodium-fabric")
                || isLoaded("iris") || isLoaded("iris-fabric")
                || isLoaded("embeddium");
    }

    private static boolean isLoaded(String modId) {
        try {
            return FabricLoader.getInstance().isModLoaded(modId);
        } catch (Throwable t) {
            // Loader not ready (or a non-Fabric environment): treat as absent instead of failing.
            return false;
        }
    }
}
