package net.jhjack.infinity.client;

import java.util.Arrays;
import java.util.Objects;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Tracks which {@code infinity:dim_<id>} the client is currently in and caches its render spec
 * ({@link CachedSpec}).
 *
 * <p>The cache is independent of the individual hooks: {@link #refresh} snapshots the spec once per
 * dimension change, and every render path asks for a feature-specific view:
 *
 * <ul>
 *   <li>{@link #current()} - sun/moon size and tint (M5a, gated by {@code renderSunMoon});</li>
 *   <li>{@link #fogSpec()} - brightness-dependent fog colour (M5b, gated by {@code renderFog});</li>
 *   <li>{@link #shadeOverride()} - per-face block shade (M5b, gated by {@code renderShade});</li>
 *   <li>{@link #lightmapSpec()} / {@link #lightmapNoise()} - 16x16 lightmap noise (M5b/M5c,
 *       gated by {@code renderLightmap});</li>
 *   <li>{@link #tintVariants()} - extra block/entity tint (M5c, gated by {@code renderTint});</li>
 *   <li>{@link #inGeneratedDimension()} - the M12 boolean gate used by the sky and particle hooks
 *       (the spec id cannot carry it: 20w14 ids may be negative).</li>
 * </ul>
 *
 * <p>{@link #shadeOverride()} and {@link #tintVariants()} are called from chunk-meshing worker
 * threads (once per quad), so they are plain volatile array reads with no {@code Minecraft} access.
 * The arrays are replaced as a whole by {@link #refresh}, which runs on the render thread (and on
 * client ticks), so a worker either sees the old table or the new one. The 768-float lightmap noise
 * table ({@link #lightmapNoise()}) is generated once per dimension change here, never per tick.
 *
 * <p>Every spec getter returns {@code null} for non-infinity dimensions, for {@code infinity} keys
 * that do not match {@code dim_<id>}, and when the corresponding hook is disabled;
 * {@link #inGeneratedDimension()} answers the dimension question as a boolean. In all of those cases
 * the mixins leave 26.3 completely untouched.
 */
@Environment(EnvType.CLIENT)
public final class ClientSpecCache {

    @org.jspecify.annotations.Nullable
    private static ResourceKey<Level> cachedKey;

    /** The raw snapshot for the current key, independent of the per-hook switches. */
    @org.jspecify.annotations.Nullable
    private static CachedSpec cachedSpec;

    /**
     * The current dimension's spec id, or {@code -1}. Written by {@link #refresh} on the render
     * thread and read by the meshing hooks for the one-line {@code -Dinfinity.debug.render} log, so
     * that a worker thread can name its dimension without touching {@code Minecraft}.
     *
     * <p><b>Do not use {@code id >= 0} as "is an infinity dimension"</b>: 20w14 ids are arbitrary
     * 31-bit ints, so {@code infinity:dim_-5} is valid and has a negative id. Use
     * {@link #inGeneratedDimension()} instead.
     */
    private static volatile int cachedSpecId = -1;

    /**
     * True only for a random {@code infinity:dim_<id>} dimension (never for vanilla, malformed keys
     * or the 43 hard-coded dimensions). Volatile because the render/meshing hooks read it without
     * touching {@code Minecraft}; it is recomputed only on a dimension change.
     */
    private static volatile boolean generatedDimension;

    /** The current dimension key as a string (debug/evidence only), or {@code null}. */
    @org.jspecify.annotations.Nullable
    private static volatile String cachedDimensionName;

    /**
     * Hot-path view of {@link CachedSpec#customShade()} for {@code CardinalLighting#byFace}: the
     * six face values when the current dimension overrides them and {@code renderShade} is on,
     * otherwise {@code null}. Volatile because chunk meshing is multi-threaded.
     */
    @org.jspecify.annotations.Nullable
    private static volatile float[] shadeOverride;

    /**
     * M5c hot-path view of {@link CachedSpec#tintVariants()} for block meshing and entity rendering:
     * the flattened RGB variants when the current dimension has them and {@code renderTint} is on,
     * otherwise {@code null}. Volatile for the same worker-thread reason as {@link #shadeOverride}.
     */
    @org.jspecify.annotations.Nullable
    private static volatile float[] tintVariants;

    /**
     * M5c 16x16x3 noise for {@code LightmapMixin}, generated once per dimension change
     * ({@link LightmapNoise#table(int)}), or {@code null} when the dimension has no lightmap noise.
     */
    @org.jspecify.annotations.Nullable
    private static volatile float[] lightmapNoiseTable;

    private static boolean installed;
    private static boolean seenAnyLevel;

    private ClientSpecCache() {}

    /** Subscribes the cache to level changes. Safe to call more than once. */
    public static void init() {
        if (installed) {
            return;
        }
        installed = true;
        ClientPlayConnectionEvents.JOIN.register(
                (handler, sender, client) -> refresh(client, "join"));
        ClientTickEvents.END_CLIENT_TICK.register(
                client -> refresh(client, "tick"));
        RenderDiagnostics.warnIfRenderersReplaced();
        InfinityMod.LOGGER.info("[client] render spec cache installed (m5a sun/moon + m5b fog/shade/lightmap)");
    }

    /**
     * The spec for the sun/moon hook.
     *
     * @return the cached spec, or {@code null} to use 26.3's vanilla sun/moon
     */
    @org.jspecify.annotations.Nullable
    public static CachedSpec current() {
        refresh(Minecraft.getInstance(), "render");
        return InfinityConfig.renderSunMoon() ? cachedSpec : null;
    }

    /**
     * The spec for the brightness-dependent fog colour.
     *
     * @return the cached spec, or {@code null} to keep 26.3's {@code visual/fog_color}
     */
    @org.jspecify.annotations.Nullable
    public static CachedSpec fogSpec() {
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return null;
        }
        refresh(client, "render");
        return InfinityConfig.renderFog() ? cachedSpec : null;
    }

    /**
     * The per-face shade table, or {@code null} for "use 26.3's {@code CardinalLighting}".
     *
     * <p>Called once per rendered quad from {@code CardinalLighting#byFace}; deliberately does not
     * touch {@code Minecraft} - {@link #refresh} keeps it current on ticks and render frames.
     */
    @org.jspecify.annotations.Nullable
    public static float[] shadeOverride() {
        return shadeOverride;
    }

    /**
     * The extra block/entity tint table, or {@code null} for "no extra tint".
     *
     * <p>Called once per rendered block quad (chunk meshing workers) and once per living entity;
     * deliberately does not touch {@code Minecraft} - {@link #refresh} keeps it current on ticks and
     * render frames.
     */
    @org.jspecify.annotations.Nullable
    public static float[] tintVariants() {
        return tintVariants;
    }

    /** The cached 16x16x3 lightmap noise for the current dimension, or {@code null}. */
    @org.jspecify.annotations.Nullable
    public static float[] lightmapNoise() {
        return lightmapNoiseTable;
    }

    /**
     * The spec for the lightmap-noise hook.
     *
     * @return the cached spec when this dimension has {@code lightmapNoise}, else {@code null}
     */
    @org.jspecify.annotations.Nullable
    public static CachedSpec lightmapSpec() {
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return null;
        }
        refresh(client, "render");
        CachedSpec spec = cachedSpec;
        if (spec == null || !spec.lightmapNoise() || !InfinityConfig.renderLightmap()) {
            return null;
        }
        return spec;
    }

    /** Recomputes the cache when (and only when) the client level or dimension key changed. */
    private static void refresh(Minecraft client, String reason) {
        ClientLevel level = client == null ? null : client.level;
        ResourceKey<Level> key = level == null ? null : level.dimension();
        if (seenAnyLevel && Objects.equals(key, cachedKey)) {
            return;
        }
        seenAnyLevel = true;
        cachedKey = key;

        if (key == null) {
            cachedSpec = null;
            cachedSpecId = -1;
            generatedDimension = false;
            cachedDimensionName = null;
            shadeOverride = null;
            tintVariants = null;
            lightmapNoiseTable = null;
            return;
        }

        Identifier identifier = key.identifier();
        cachedDimensionName = identifier.toString();
        // 20w14's hard-coded dimensions (shapes/holes/…) are not GeneratedDimensions: they have fixed
        // fog/sky and no random shade/tint/lightmap. Returning null here switches every M5a/M5b/M5c
        // hook off for them at once (otherwise G06 would show the green fog of its unused spec).
        if (SpecialDimensionKeys.isSpecial(identifier)) {
            cachedSpec = null;
            cachedSpecId = -1;
            generatedDimension = false;
            shadeOverride = null;
            tintVariants = null;
            lightmapNoiseTable = null;
            InfinityMod.LOGGER.info(
                    "[client] render spec: {} is a 20w14 hard-coded dimension; keeping its constant look ({})",
                    identifier, reason);
            return;
        }
        CachedSpec spec = DimensionKeys.resolve(identifier.getNamespace(), identifier.getPath());
        cachedSpec = spec;
        cachedSpecId = spec == null ? -1 : spec.id();
        generatedDimension = spec != null;

        // The three hot-path tables are only rebuilt here, so the per-quad reads stay single loads.
        shadeOverride = spec != null && spec.hasCustomShade() && InfinityConfig.renderShade()
                ? spec.customShade()
                : null;
        tintVariants = spec != null && spec.hasTintVariants() && InfinityConfig.renderTint()
                ? spec.tintVariants()
                : null;
        // 16x16x3 floats, generated once per dimension change; reused by every lightmap rebuild.
        lightmapNoiseTable = spec != null && spec.lightmapNoise() && InfinityConfig.renderLightmap()
                ? LightmapNoise.table(spec.id())
                : null;

        if (spec == null) {
            InfinityMod.LOGGER.info(
                    "[client] render spec: {} is not infinity:dim_<id>, using vanilla rendering ({})",
                    identifier, reason);
            return;
        }
        InfinityMod.LOGGER.info(
                "[client] render spec: {} id={} sunSize={} moonSize={} "
                        + "sunTint=({}, {}, {}) moonTint=({}, {}, {}) "
                        + "fogA={} fogB={} foggy={} customShade={} lightmapNoise={} "
                        + "tintVariants={} ({})",
                identifier, spec.id(), spec.sunSize(), spec.moonSize(),
                spec.sunRed(), spec.sunGreen(), spec.sunBlue(),
                spec.moonRed(), spec.moonGreen(), spec.moonBlue(),
                Arrays.toString(spec.fogA()), Arrays.toString(spec.fogB()), spec.foggy(),
                spec.customShade() == null ? "null" : Arrays.toString(spec.customShade()),
                spec.lightmapNoise(),
                spec.hasTintVariants()
                        ? spec.tintVariantCount() + " variants"
                        : "null",
                reason);

        // Opt-in, one line per dimension change: the exact state the three hot-path hooks will see.
        // `refresh` already runs only when the dimension changed, so this needs no further throttle.
        if (RenderDiagnostics.ENABLED) {
            float[] tint = tintVariants;
            float[] shade = shadeOverride;
            float[] noise = lightmapNoiseTable;
            InfinityMod.LOGGER.info(
                    "[render-debug] dim={} id={} tintVariants={} firstVariant={} shadeTable={} "
                            + "lightmapNoise={} noiseTable={} switches(tint={}, shade={}, lightmap={}) ({})",
                    identifier, spec.id(),
                    tint == null ? "null" : TintTable.variantCount(tint) + " variants",
                    tint == null ? "none" : RenderDiagnostics.hex(TintTable.argb(tint, 0)),
                    shade == null ? "vanilla" : Arrays.toString(shade),
                    spec.lightmapNoise(),
                    noise == null ? "not generated" : noise.length + " floats",
                    InfinityConfig.renderTint(), InfinityConfig.renderShade(),
                    InfinityConfig.renderLightmap(), reason);
        }
    }

    /**
     * The current dimension key as a string, for {@code -Dinfinity.debug.render} evidence lines
     * emitted from chunk-meshing workers (which must not touch {@code Minecraft}).
     *
     * @return e.g. {@code "infinity:dim_0"}, or {@code null} outside a level
     */
    @org.jspecify.annotations.Nullable
    public static String currentDimensionName() {
        return cachedDimensionName;
    }

    /**
     * The current dimension's spec id, for the debug evidence lines.
     *
     * <p>Careful: this is a 20w14 id and may be negative ({@code infinity:dim_-5}); {@code -1} is
     * also the "no spec" sentinel. For a boolean test use {@link #inGeneratedDimension()}.
     *
     * @return the 20w14 id, or {@code -1} outside an {@code infinity:dim_<id>} dimension
     */
    public static int currentSpecId() {
        return cachedSpecId;
    }

    /**
     * True only in a random {@code infinity:dim_<id>} dimension.
     *
     * <p>This is the reliable dimension gate for the M12 sky and particle hooks: the spec id can be
     * negative, so {@code currentSpecId() >= 0} is not a valid test. The flag is refreshed together
     * with the spec (once per dimension change) and is a volatile boolean read, safe for the render
     * thread and the particle-spawn path.
     */
    public static boolean inGeneratedDimension() {
        return generatedDimension;
    }
}
