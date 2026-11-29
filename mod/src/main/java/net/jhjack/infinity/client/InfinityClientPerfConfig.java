package net.jhjack.infinity.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.infinity.InfinityMod;

/**
 * Client-only performance configuration of the 20w14∞ port (M70: dense block entity renderers).
 *
 * <h2>Why a separate file</h2>
 *
 * <p>{@code InfinityConfig} ({@code config/infinity.properties}) is the server/worldgen switch
 * surface and is owned by another work item; this class deliberately owns its own file
 * <b>{@code config/infinity-client.properties}</b> so a client-only render budget can never change
 * a server's world generation (and vice versa). Resolution order for every key is the same as
 * {@code InfinityConfig}:
 *
 * <ol>
 *   <li>{@code -Dinfinity.<area>.<key>=<value>} system property (handy for one-off runs and for
 *       the acceptance script),</li>
 *   <li>{@code <game-dir>/config/infinity-client.properties} key {@code <key>},</li>
 *   <li>the documented default.</li>
 * </ol>
 *
 * <p>Values are resolved once (memoised, like {@code InfinityConfig}'s switches): the render hooks
 * call the getters on every block entity extraction, and re-reading a properties file from the
 * render thread would be far more expensive than the check itself.
 *
 * <h2>Keys</h2>
 *
 * <ul>
 *   <li>{@value #BOOK_RADIUS_KEY} (default {@value EnchantTableBookCulling#DEFAULT_RADIUS} blocks,
 *       {@code 0} = no radius limit): an enchanting table's floating book (and its client-side
 *       flip animation) only runs within this radius of the render camera. 26.3's own limit for a
 *       block entity renderer without an explicit {@code getViewDistance()} is
 *       {@value EnchantTableBookCulling#VANILLA_VIEW_DISTANCE} blocks, which is where the 0-FPS
 *       dimension came from.</li>
 *   <li>{@value #BOOK_MAX_PER_FRAME_KEY} (default
 *       {@value EnchantTableBookCulling#DEFAULT_MAX_PER_FRAME}, {@code 0} = no cap): a hard
 *       per-frame book budget; in an extremely dense area (thousands of tables inside the radius)
 *       only the first N books of the frame's extraction pass are rendered. Set to {@code 0} for
 *       the literal radius-only behaviour, or raise it if a large enchanting hall should stay
 *       fully visible beyond the radius.</li>
 *   <li>{@value #DEBUG_KEY} (default {@code false}): the same switch as
 *       {@code -Dinfinity.debug.clientperf=true}. When on, one {@code [clientperf]} line is logged
 *       every {@value #DEBUG_LOG_INTERVAL_FRAMES} frames with the frame's admitted/skipped book
 *       counts and the nearest book distance.</li>
 * </ul>
 *
 * <p>This class never touches the world/server state; it only answers what the client should skip.
 * The same numbers are printed once at startup (normal INFO, one line) so a log file alone shows
 * which budget was active.
 */
@Environment(EnvType.CLIENT)
public final class InfinityClientPerfConfig {

    /** File under the game directory's {@code config/} folder. */
    public static final String FILE_NAME = "infinity-client.properties";

    /** Config key / system property suffix for the enchanting-table book radius. */
    public static final String BOOK_RADIUS_KEY = "enchantTableBookRadius";

    /** Full system property name: {@code -Dinfinity.clientperf.enchantTableBookRadius=8}. */
    public static final String BOOK_RADIUS_PROPERTY = "infinity.clientperf." + BOOK_RADIUS_KEY;

    /** Config key / system property suffix for the per-frame book budget. */
    public static final String BOOK_MAX_PER_FRAME_KEY = "enchantTableBookMaxPerFrame";

    /** Full system property name: {@code -Dinfinity.clientperf.enchantTableBookMaxPerFrame=64}. */
    public static final String BOOK_MAX_PER_FRAME_PROPERTY = "infinity.clientperf." + BOOK_MAX_PER_FRAME_KEY;

    /** Config key of the verbose client-perf diagnostics (default off). */
    public static final String DEBUG_KEY = "debugClientPerf";

    /** Full system property name: {@code -Dinfinity.debug.clientperf=true}. */
    public static final String DEBUG_PROPERTY = "infinity.debug.clientperf";

    /** How many frames between two {@code [clientperf]} diagnostic lines. */
    public static final long DEBUG_LOG_INTERVAL_FRAMES = 200L;

    /** Smallest radius: {@code 0} disables the radius stage. */
    public static final int MIN_RADIUS = 0;

    /** Largest radius accepted from the file, so a typo cannot trigger a whole-level scan. */
    public static final int MAX_RADIUS = EnchantTableBookCulling.MAX_RADIUS;

    /** Smallest per-frame cap: {@code 0} disables the cap. */
    public static final int MIN_BOOKS_PER_FRAME = 0;

    /** Largest per-frame cap accepted from the file. */
    public static final int MAX_BOOKS_PER_FRAME = EnchantTableBookCulling.MAX_BOOKS_PER_FRAME;

    /** Default for {@value #DEBUG_KEY}; also the default when neither source mentions it. */
    public static final boolean DEFAULT_DEBUG = false;

    private static final String COMMENT = """
            # 20w14infinite client rendering performance (M70)
            # Client-only; never read by a dedicated server, never affects world generation.
            #
            # enchantTableBookRadius: an enchanting table's floating book (and its client-side flip
            #   animation tick) is only rendered within this radius (blocks) of the camera.
            #   26.3's own block-entity view distance is 64, which is what makes a random dimension
            #   that draws thousands of enchanting_table blocks drop to 0 FPS: every book inside the
            #   64-block sphere is re-tessellated (168 vertices, 36 bytes/vertex) every frame.
            #   0 = no radius limit (vanilla 64-block behaviour). Default: 8.
            # enchantTableBookMaxPerFrame: hard per-frame book budget. Only the first N books of the
            #   frame's block-entity extraction pass are rendered; the rest are skipped before their
            #   render state is allocated. This bounds an extreme dense area even inside the radius.
            #   0 = no cap. Default: 64.
            # debugClientPerf: false (default). true = also available as
            #   -Dinfinity.debug.clientperf=true; logs one [clientperf] line every 200 frames with
            #   admitted/skipped book counts and the nearest book distance.
            """;

    private static volatile Settings settings;

    private InfinityClientPerfConfig() {}

    /**
     * The resolved, immutable settings. This starts with a plain volatile read, so the hot path
     * (one call per block entity extraction) pays a single field read plus three primitive record
     * component reads.
     */
    public static Settings settings() {
        Settings cached = settings;
        if (cached != null) {
            return cached;
        }
        synchronized (InfinityClientPerfConfig.class) {
            cached = settings;
            if (cached == null) {
                cached = resolve();
                settings = cached;
            }
            return cached;
        }
    }

    /** The effective enchanting-table book radius in blocks; {@code 0} disables the radius stage. */
    public static int enchantTableBookRadius() {
        return settings().enchantTableBookRadius();
    }

    /** The effective per-frame book cap; {@code 0} disables the cap. */
    public static int enchantTableBookMaxPerFrame() {
        return settings().enchantTableBookMaxPerFrame();
    }

    /** Whether the verbose {@code [clientperf]} diagnostics are on ({@code -Dinfinity.debug.clientperf}). */
    public static boolean debugClientPerf() {
        return settings().debugClientPerf();
    }

    /** {@code <config-dir>/infinity-client.properties}; the file is created on first use. */
    public static Path configFile() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    /** True when either stage is configured and the hooks are not a no-op. */
    public static boolean enabled() {
        return settings().enabled();
    }

    private static Settings resolve() {
        Path file = null;
        Properties properties = new Properties();
        try {
            file = configFile();
            if (Files.isRegularFile(file)) {
                try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    properties.load(reader);
                }
            } else {
                writeDefaultFile(file);
            }
        } catch (Exception e) {
            // Deliberately broad: it also covers "no Fabric loader in this JVM" (a test or a
            // tools/ program that happens to load this class), where the documented defaults apply.
            InfinityMod.LOGGER.warn("[clientperf] could not read {} ({}); using the defaults",
                    file == null ? "config/" + FILE_NAME : file, e.toString());
        }

        int radius = integerSetting(BOOK_RADIUS_KEY, BOOK_RADIUS_PROPERTY, properties,
                EnchantTableBookCulling.DEFAULT_RADIUS, MIN_RADIUS, MAX_RADIUS);
        int maxPerFrame = integerSetting(BOOK_MAX_PER_FRAME_KEY, BOOK_MAX_PER_FRAME_PROPERTY, properties,
                EnchantTableBookCulling.DEFAULT_MAX_PER_FRAME, MIN_BOOKS_PER_FRAME, MAX_BOOKS_PER_FRAME);
        boolean debug = booleanSetting(DEBUG_KEY, DEBUG_PROPERTY, properties, DEFAULT_DEBUG);

        Settings resolved = new Settings(radius, maxPerFrame, debug);
        InfinityMod.LOGGER.info(
                "[clientperf] enchant-table books: radius={} blocks (0=off), maxPerFrame={} (0=off), "
                        + "debug={} [config/{}, -D{} / -D{}]",
                radius, maxPerFrame, debug, FILE_NAME, BOOK_RADIUS_PROPERTY, BOOK_MAX_PER_FRAME_PROPERTY);
        return resolved;
    }

    /**
     * One integer setting: system property first, then the config file, then {@code defaultValue},
     * clamped to {@code min}..{@code max}. A malformed value falls through to the next source, so a
     * typo can never silently disable the hook.
     */
    private static int integerSetting(String key, String property, Properties fileProperties,
                                      int defaultValue, int min, int max) {
        Integer fromProperty = parseInt(key, System.getProperty(property));
        if (fromProperty != null) {
            return clampInt(key, fromProperty, "system property " + property, min, max);
        }
        Integer fromFile = parseInt(key, fileProperties.getProperty(key));
        if (fromFile != null) {
            return clampInt(key, fromFile, "config/" + FILE_NAME, min, max);
        }
        return defaultValue;
    }

    private static boolean booleanSetting(String key, String property, Properties fileProperties,
                                          boolean defaultValue) {
        Boolean fromProperty = parseBoolean(key, System.getProperty(property));
        if (fromProperty != null) {
            return fromProperty;
        }
        Boolean fromFile = parseBoolean(key, fileProperties.getProperty(key));
        return fromFile == null ? defaultValue : fromFile;
    }

    private static int clampInt(String key, int value, String source, int min, int max) {
        int clamped = Math.max(min, Math.min(max, value));
        if (clamped != value) {
            InfinityMod.LOGGER.warn("[clientperf] {} gave {}={}; clamping to {}",
                    source, key, value, clamped);
        }
        return clamped;
    }

    private static Integer parseInt(String key, String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.strip();
        if (value.isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException notANumber) {
            InfinityMod.LOGGER.warn("[clientperf] ignoring non-integer {}='{}'", key, raw);
            return null;
        }
    }

    private static Boolean parseBoolean(String key, String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.strip();
        if (value.isEmpty()) {
            return null;
        }
        if ("true".equalsIgnoreCase(value)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(value)) {
            return Boolean.FALSE;
        }
        InfinityMod.LOGGER.warn("[clientperf] ignoring non-boolean {}='{}'", key, raw);
        return null;
    }

    private static void writeDefaultFile(Path file) {
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file,
                    COMMENT
                            + BOOK_RADIUS_KEY + "=" + EnchantTableBookCulling.DEFAULT_RADIUS
                            + System.lineSeparator()
                            + BOOK_MAX_PER_FRAME_KEY + "="
                            + EnchantTableBookCulling.DEFAULT_MAX_PER_FRAME + System.lineSeparator()
                            + DEBUG_KEY + "=" + DEFAULT_DEBUG + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            InfinityMod.LOGGER.info("[clientperf] wrote default config {}", file);
        } catch (Exception e) {
            InfinityMod.LOGGER.warn("[clientperf] could not create {} ({}); using the defaults",
                    file, e.toString());
        }
    }

    /** One immutable snapshot of the resolved keys; see {@link #settings()}. */
    public record Settings(int enchantTableBookRadius, int enchantTableBookMaxPerFrame,
                           boolean debugClientPerf) {

        /** True when the radius or the per-frame cap is configured (the hooks do real work). */
        public boolean enabled() {
            return enchantTableBookRadius > 0 || enchantTableBookMaxPerFrame > 0;
        }
    }
}
