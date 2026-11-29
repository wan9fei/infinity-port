package net.jhjack.infinity.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.jhjack.infinity.InfinityMod;

/**
 * The M39 generic tuning layer: every new tuning knob of the random-dimension generator (plan
 * weights, content densities, guard thresholds, loot-chest odds, ...) is one key of
 * {@code config/infinity.properties}, resolved through this class.
 *
 * <h2>Why a separate layer instead of more {@code InfinityConfig} fields</h2>
 *
 * <p>{@link net.jhjack.infinity.InfinityConfig} grew one hand-written field + getter + config-file
 * appender per knob, and that layout is fine for a dozen switches. The M39 work adds dozens of knobs
 * across four independent areas (worldgen plan, decoration, guard, loot); keeping one owner per area
 * avoids concurrent edits of the 160 KB config class, and this class makes each knob a one-liner:
 *
 * <pre>{@code
 * private static final String KILL = "guard.fallingBurstKill";
 * static { Tuning.define(KILL, "true", "kill a falling-block burst instead of waiting for the lag"); }
 * public static boolean fallingBurstKill() { return Tuning.flag(KILL, true); }
 * }</pre>
 *
 * <h2>Semantics (deliberately the same as the existing settings)</h2>
 *
 * <ol>
 *   <li>resolution order: test override (unit tests only) → system property {@code infinity.<key>}
 *       → {@code config/infinity.properties} → the default passed by the getter,</li>
 *   <li><b>memoised</b>: the first read of a key caches the answer for the JVM's lifetime. The
 *       existing {@code integerSetting} re-reads the file on every call, which is exactly the bug
 *       that once turned chunk promotion into 5 s per chunk (docs/research/84 §5); nothing here may
 *       be re-read from a hot path,</li>
 *   <li>a malformed value is a WARN and the next source (finally the default) wins; an out-of-range
 *       number is clamped with a WARN,</li>
 *   <li>a missing key is appended to the config file on first use (with the comment passed to
 *       {@link #define}) so the option is discoverable instead of "documented only in the log",
 *       matching {@code InfinityConfig#addMissingPerformanceKeys},</li>
 *   <li>when no config file can be resolved (unit tests, a JVM without Fabric Loader) every key
 *       resolves to its default, never throws.</li>
 * </ol>
 *
 * <h2>Ranges</h2>
 *
 * <p>{@link #integer} and {@link #decimal} take {@code min}/{@code max}. A pair of keys is the range
 * form the user asked for ({@code feature.count.min}/{@code feature.count.max}); the caller reads
 * both and orders them ({@code min <= max}) itself, because a semantic "min > max" repair belongs to
 * the area that owns the pair, not to a number parser.
 *
 * <h2>Testability</h2>
 *
 * <p>{@link #override} / {@link #clearOverrides} let a pure-JVM unit test pin a value without a
 * config file or a JVM-global system property; {@link #invalidate} drops one memoised value.
 */
public final class TuningSupport {

    /** System-property prefix: {@code -Dinfinity.guard.fallingBurstKill=false}. */
    public static final String PROPERTY_PREFIX = "infinity.";

    private static final Map<String, Object> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Object> OVERRIDES = new ConcurrentHashMap<>();
    /** key -> [defaultText, comment] registered by {@link #define}, for the file materialisation. */
    private static final Map<String, String[]> DEFINITIONS = new LinkedHashMap<>();
    /** Keys this JVM already appended to (or found in) the config file. */
    private static final java.util.Set<String> WRITTEN = ConcurrentHashMap.newKeySet();

    private TuningSupport() {}

    // ---------------------------------------------------------------------------------------
    // Registration (for the config-file materialisation only; reading works without it)
    // ---------------------------------------------------------------------------------------

    /**
     * Records the default text and the comment of a key so the key can be appended to
     * {@code config/infinity.properties} when it is first needed. Idempotent; a later definition of
     * the same key keeps the first comment.
     */
    public static void define(String key, String defaultValue, String comment) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("tuning key must not be blank");
        }
        synchronized (DEFINITIONS) {
            DEFINITIONS.computeIfAbsent(key, ignored -> new String[] {
                    defaultValue == null ? "" : defaultValue,
                    comment == null ? "" : comment});
        }
    }

    /**
     * Appends every registered key that the config file does not mention yet.
     *
     * <p><b>Incremental</b>: a first read can happen before every {@code *Tuning} class has loaded
     * (classes are loaded lazily), so this method may be called many times; each call appends only
     * the definitions that appeared since the last call, and a key already present in the file (or
     * already appended by this JVM) is never written twice. {@code InfinityMod#onServerStarted}
     * also calls it after force-loading every tuning class, so a production config lists all keys
     * even when a feature stays disabled and never reads one.
     *
     * <p>Best effort: a JVM without Fabric Loader (unit tests, a standalone tool) simply skips it.
     */
    public static synchronized void materialise() {
        Path file;
        try {
            file = net.jhjack.infinity.InfinityConfig.configFile();
        } catch (Throwable t) {
            return; // no Fabric Loader: nothing to write, defaults still apply
        }
        if (!Files.isRegularFile(file)) {
            // InfinityConfig writes its own default file lazily; do not create a competing file
            // before it had the chance to.
            return;
        }
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (Throwable t) {
            warn("could not read " + file + " to append the M39 tuning keys (" + t + ")");
            return;
        }
        StringBuilder block = new StringBuilder();
        StringBuilder added = new StringBuilder();
        List<String[]> definitions = new ArrayList<>();
        synchronized (DEFINITIONS) {
            for (Map.Entry<String, String[]> entry : DEFINITIONS.entrySet()) {
                definitions.add(new String[] {entry.getKey(), entry.getValue()[0], entry.getValue()[1]});
            }
        }
        for (String[] definition : definitions) {
            String key = definition[0];
            if (properties.containsKey(key) || !WRITTEN.add(key)) {
                continue;
            }
            String comment = definition[2];
            if (!comment.isEmpty()) {
                block.append("# ").append(key).append(": ").append(comment)
                        .append(System.lineSeparator());
            }
            block.append(key).append('=').append(definition[1]).append(System.lineSeparator());
            added.append(key).append(' ');
        }
        if (block.isEmpty()) {
            return;
        }
        try {
            Files.writeString(file, System.lineSeparator() + block, StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.APPEND);
            InfinityMod.LOGGER.info("[config] added the M39 tuning keys: {}", added.toString().strip());
        } catch (Throwable t) {
            warn("could not append the M39 tuning keys to " + file + " (" + t + ")");
        }
    }

    // ---------------------------------------------------------------------------------------
    // Readers
    // ---------------------------------------------------------------------------------------

    /** One boolean key; see the class javadoc for the resolution order. */
    public static boolean flag(String key, boolean defaultValue) {
        Object cached = resolved(key);
        if (cached instanceof Boolean value) {
            return value;
        }
        boolean value = parseBoolean(key, raw(key), defaultValue);
        CACHE.put(key, value);
        return value;
    }

    /** One integer key, clamped to {@code min..max}; see the class javadoc. */
    public static int integer(String key, int defaultValue, int min, int max) {
        Object cached = resolved(key);
        if (cached instanceof Integer value) {
            return value;
        }
        int value = clampInt(key, parseInteger(key, raw(key), defaultValue), min, max);
        CACHE.put(key, value);
        return value;
    }

    /** One floating point key, clamped to {@code min..max}; see the class javadoc. */
    public static double decimal(String key, double defaultValue, double min, double max) {
        Object cached = resolved(key);
        if (cached instanceof Double value) {
            return value;
        }
        double value = clampDouble(key, parseDouble(key, raw(key), defaultValue), min, max);
        CACHE.put(key, value);
        return value;
    }

    /** One string key (trimmed); empty/absent falls back to {@code defaultValue}. */
    public static String text(String key, String defaultValue) {
        Object cached = resolved(key);
        if (cached instanceof String value) {
            return value;
        }
        String value = parseText(key, raw(key), defaultValue);
        CACHE.put(key, value);
        return value;
    }

    /**
     * A {@code min}/{@code max} key pair, repaired to {@code min <= max}. The pair form the user
     * asked for ("取值范围") maps onto two of these calls at the owning area.
     */
    public static int[] integerRange(String minKey, int defaultMin, String maxKey, int defaultMax,
                                     int min, int max) {
        int low = integer(minKey, defaultMin, min, max);
        int high = integer(maxKey, defaultMax, min, max);
        if (low > high) {
            warn("range " + minKey + "=" + low + " > " + maxKey + "=" + high + "; swapping");
            CACHE.put(minKey, high);
            CACHE.put(maxKey, low);
            return new int[] {high, low};
        }
        return new int[] {low, high};
    }

    /** The same repair for a floating point pair. */
    public static double[] decimalRange(String minKey, double defaultMin, String maxKey,
                                        double defaultMax, double min, double max) {
        double low = decimal(minKey, defaultMin, min, max);
        double high = decimal(maxKey, defaultMax, min, max);
        if (low > high) {
            warn("range " + minKey + "=" + low + " > " + maxKey + "=" + high + "; swapping");
            CACHE.put(minKey, high);
            CACHE.put(maxKey, low);
            return new double[] {high, low};
        }
        return new double[] {low, high};
    }

    // ---------------------------------------------------------------------------------------
    // Raw resolution and parsing (no caching)
    // ---------------------------------------------------------------------------------------

    /** The raw text of one key: test override → system property → config file → {@code null}. */
    public static String raw(String key) {
        Object override = OVERRIDES.get(key);
        if (override != null) {
            return override.toString();
        }
        materialise();
        String fromProperty = System.getProperty(PROPERTY_PREFIX + key);
        if (fromProperty != null) {
            return fromProperty;
        }
        return fileValue(key);
    }

    /**
     * The value in {@code config/infinity.properties}, or {@code null}. Deliberately reads the file
     * once per call and only ever from a cold first resolution (the result is memoised by the
     * {@code flag}/{@code integer}/... readers).
     */
    public static String fileValue(String key) {
        try {
            Path file = net.jhjack.infinity.InfinityConfig.configFile();
            if (!Files.isRegularFile(file)) {
                return null;
            }
            Properties properties = new Properties();
            try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            return properties.getProperty(key);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object resolved(String key) {
        Object override = OVERRIDES.get(key);
        if (override != null) {
            return override;
        }
        return CACHE.get(key);
    }

    private static boolean parseBoolean(String key, String raw, boolean defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        String flat = raw.strip();
        if (flat.equalsIgnoreCase("true")) {
            return true;
        }
        if (flat.equalsIgnoreCase("false")) {
            return false;
        }
        warn("key " + key + " gave '" + flat + "' which is not a boolean; using " + defaultValue);
        return defaultValue;
    }

    private static int parseInteger(String key, String raw, int defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException e) {
            warn("key " + key + " gave '" + raw.strip() + "' which is not an integer; using "
                    + defaultValue);
            return defaultValue;
        }
    }

    private static double parseDouble(String key, String raw, double defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(raw.strip());
        } catch (NumberFormatException e) {
            warn("key " + key + " gave '" + raw.strip() + "' which is not a number; using "
                    + defaultValue);
            return defaultValue;
        }
    }

    private static String parseText(String key, String raw, String defaultValue) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        return raw.strip();
    }

    private static int clampInt(String key, int value, int min, int max) {
        if (value < min || value > max) {
            int clamped = Math.max(min, Math.min(max, value));
            warn("key " + key + "=" + value + " is outside " + min + ".." + max + "; using " + clamped);
            return clamped;
        }
        return value;
    }

    private static double clampDouble(String key, double value, double min, double max) {
        if (!Double.isFinite(value)) {
            warn("key " + key + " is not a finite number; using " + min);
            return min;
        }
        if (value < min || value > max) {
            double clamped = Math.max(min, Math.min(max, value));
            warn("key " + key + "=" + value + " is outside " + min + ".." + max + "; using " + clamped);
            return clamped;
        }
        return value;
    }

    private static void warn(String message) {
        try {
            InfinityMod.LOGGER.warn("[tuning] " + message);
        } catch (Throwable ignored) {
            // A unit test can initialise this class without a Fabric loader; a missing logger must
            // never turn a config problem into a failed test.
        }
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics / test hooks
    // ---------------------------------------------------------------------------------------

    /** How many keys a tuning class has registered (for the startup log / diagnostics). */
    public static int definedKeyCount() {
        synchronized (DEFINITIONS) {
            return DEFINITIONS.size();
        }
    }

    /** All keys that were read or defined in this JVM, with their resolved value, for diagnostics. */
    public static String describeAll() {
        List<String> lines = new ArrayList<>();
        Map<String, String> values = new LinkedHashMap<>();
        synchronized (DEFINITIONS) {
            definitionsCopy(values);
        }
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey();
            Object cached = resolved(key);
            lines.add(key + "=" + (cached == null ? entry.getValue() : cached));
        }
        for (Map.Entry<String, Object> entry : CACHE.entrySet()) {
            if (!values.containsKey(entry.getKey())) {
                lines.add(entry.getKey() + "=" + entry.getValue());
            }
        }
        return String.join("; ", lines);
    }

    private static void definitionsCopy(Map<String, String> into) {
        synchronized (DEFINITIONS) {
            for (Map.Entry<String, String[]> entry : DEFINITIONS.entrySet()) {
                into.put(entry.getKey(), entry.getValue()[0]);
            }
        }
    }

    /**
     * Unit-test hook: pin one key to a raw value without touching the config file.
     *
     * <p><b>Raw on purpose</b>: the value is stored verbatim, bypasses parsing, clamping and the
     * memoisation cache (so a test can change the value between reads without {@link #invalidate}),
     * and is meant only for test suites. Anything that must honour the documented semantics goes
     * through a system property instead, which is the real resolution path.
     */
    public static void override(String key, Object value) {
        OVERRIDES.put(key, value);
        CACHE.remove(key);
    }

    /** Unit-test hook: drop every override. */
    public static void clearOverrides() {
        OVERRIDES.clear();
        CACHE.clear();
    }

    /** Drops the memoised value of one key (the next read resolves again). */
    public static void invalidate(String key) {
        CACHE.remove(key);
    }
}
