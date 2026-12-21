package net.jhjack.infinity.world;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.worldgen.random.ResolvedPlan;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Persistence for the dimension ids the player has visited, plus the recency order of that set,
 * plus (M39) the resolved <b>world plan</b> of every dimension that was ever built.
 *
 * <p>File: {@code <world>/infinity/dimensions.json}
 *
 * <pre>{"version":3,"visited":[7,31,4242],"lastSeen":[31,7,4242],
 * "plans":[{"id":7,...},{"id":4242,...}]}</pre>
 *
 * <p>Only ids (v1/v2) and plans (v3) are stored; the {@link net.jhjack.infinity.core.DimensionSpec}
 * can always be recomputed from an id, so the save file never becomes inconsistent with the
 * algorithm. The format is deliberately tiny and hand-parsed to keep this class free of JSON
 * libraries (and of Minecraft's own codecs).
 *
 * <p>Why the id file exists at all: runtime {@code DimensionType} registrations are <b>not</b>
 * persisted by Minecraft. Without replaying them at startup, a dimension id visited in a previous
 * session would be unreachable after a restart (the level data is on disk, but the dimension type
 * is gone). See {@code DimensionManager#restoreVisited()}.
 *
 * <p><b>M39 plans ({@code |version 3|})</b>: a {@link ResolvedPlan} is recorded once, before the
 * first level build of an id, and from then on it is the authority for that dimension's kind,
 * preset, height and dimension type. A v1/v2 file has no {@code plans}; its visited ids are
 * resolved with the pre-M39 defaults ({@code ResolvedPlanResolver#legacyHistorical}) and then
 * recorded, so an old world keeps its terrain even when the config changed. Relative to the M39
 * report §4.2.2 the plan is stored as an <b>array of objects</b> (not an object keyed by id): the
 * hand-written parser already knows how to walk arrays, and the array keeps the file
 * byte-order-stable (id ascending) for diffing and tests.
 *
 * <h2>Recency (M2b)</h2>
 *
 * <p>{@code visited} keeps the first-visit order (it is what {@code /infinity list} shows), while
 * {@code lastSeen} keeps a monotonically growing access sequence. {@link #recent(int)} answers
 * "the last N dimensions this world touched", which {@code DimensionManager#restoreRecentLevels}
 * uses at boot to pre-build the {@code ServerLevel}s a returning player most likely needs.
 *
 * <p>Version 1 files (written by M1/M2a) have no {@code lastSeen} array; they still load, and the
 * {@code visited} order is used as the best available recency order.
 */
public final class InfinityStore {

    /** Current on-disk format version (3 adds {@code plans}; 1/2 files still load). */
    public static final int FORMAT_VERSION = 3;

    /** Oldest format version this build understands. */
    public static final int MIN_READABLE_VERSION = 1;

    private static final String FILE_NAME = "dimensions.json";
    private static final String VISITED_KEY = "visited";
    private static final String LAST_SEEN_KEY = "lastSeen";
    private static final String VERSION_KEY = "version";
    private static final String PLANS_KEY = "plans";

    private final Path file;
    private final Set<Integer> visited = new LinkedHashSet<>();

    /** id -> access sequence; the highest value is the most recently seen id. */
    private final Map<Integer, Long> lastSeen = new LinkedHashMap<>();

    /** M39: id -> resolved plan, recorded before an id's first level build. */
    private final Map<Integer, ResolvedPlan> plans = new LinkedHashMap<>();

    /** Format version of the file that {@link #load()} parsed (0 for "no file"); see {@link #legacyFile}. */
    private int loadedVersion;

    private long sequence;

    public InfinityStore(Path file) {
        this.file = file;
    }

    /** {@code <world>/infinity/dimensions.json} for the running server. */
    public static InfinityStore inWorld(MinecraftServer server) {
        Path worldRoot = server.getWorldPath(LevelResource.ROOT);
        return new InfinityStore(worldRoot.resolve("infinity").resolve(FILE_NAME));
    }

    public Path file() {
        return file;
    }

    /** Read-only, first-visit-ordered view of the visited ids. */
    public List<Integer> visited() {
        return List.copyOf(visited);
    }

    public boolean isEmpty() {
        return visited.isEmpty();
    }

    // ---------------------------------------------------------------------------------------
    // M39 plans
    // ---------------------------------------------------------------------------------------

    /**
     * The persisted plan of {@code id}, or {@code null} when the id was never planned.
     *
     * <p>Callers must {@link #load()} first (the dimension manager does). No file read here: this is
     * the in-memory snapshot the rest of the session uses.
     */
    public ResolvedPlan planOf(int id) {
        return plans.get(id);
    }

    /** Whether {@code id} has a persisted plan. */
    public boolean hasPlan(int id) {
        return plans.containsKey(id);
    }

    /** Read-only view of all persisted plans, for diagnostics. */
    public Map<Integer, ResolvedPlan> plans() {
        return java.util.Collections.unmodifiableMap(plans);
    }

    /**
     * Records {@code id}'s plan unless one is already present (CAS-like: never overwrites).
     *
     * <p>An existing, <b>different</b> plan is kept and logged once per id: the recorded plan is the
     * authority, and a second caller resolving the same id with a different config result means the
     * config changed mid-session (the old plan must still win).
     *
     * @return {@code true} when a plan was written
     */
    public boolean recordPlan(int id, ResolvedPlan plan) {
        if (plan == null) {
            return false;
        }
        ResolvedPlan existing = plans.get(id);
        if (existing != null) {
            if (!existing.equals(plan) && PLAN_CONFLICTS.add(id)) {
                InfinityMod.LOGGER.warn("[store] id {} already has plan {}; keeping it instead of {}",
                        id, existing.describe(), plan.describe());
            }
            return false;
        }
        plans.put(id, plan);
        return true;
    }

    /**
     * Replaces {@code id}'s plan (only used by the explicit {@code plan.forceRerollExisting=true}
     * escape hatch).
     */
    public void forceRecordPlan(int id, ResolvedPlan plan) {
        if (plan != null) {
            plans.put(id, plan);
        }
    }

    /** True when {@link #load()} parsed a v1/v2 file (no plans): visited ids need migration. */
    public boolean legacyFile() {
        return loadedVersion > 0 && loadedVersion < 3;
    }

    /** Format version parsed by the last {@link #load()}; {@code 0} when no file existed. */
    public int loadedVersion() {
        return loadedVersion;
    }

    /** Ids whose plan conflicts were already warned about (one WARN per id per JVM). */
    private static final Set<Integer> PLAN_CONFLICTS = new java.util.concurrent.ConcurrentHashMap<>()
            .newKeySet();

    /**
     * Records {@code id} as visited, giving it an access sequence when it has none yet.
     *
     * <p>Does <b>not</b> refresh the recency of an already visited id: that is what
     * {@link #markVisitedAndSave(int)} does. This distinction keeps a restart from rewriting the
     * recent order (the boot-time pre-build calls this path).
     *
     * @return {@code true} when the id was not present before
     */
    public boolean markVisited(int id) {
        boolean added = visited.add(id);
        if (!lastSeen.containsKey(id)) {
            lastSeen.put(id, ++sequence);
        }
        return added;
    }

    public boolean isVisited(int id) {
        return visited.contains(id);
    }

    /**
     * The {@code n} most recently seen ids, most recent first.
     *
     * <p>Returns an empty list for {@code n <= 0}; asking for more than there are returns them all.
     */
    public List<Integer> recent(int n) {
        if (n <= 0 || lastSeen.isEmpty()) {
            return List.of();
        }
        List<Integer> ids = new ArrayList<>(lastSeen.keySet());
        ids.sort(Comparator.comparingLong((Integer id) -> lastSeen.getOrDefault(id, 0L)).reversed());
        if (ids.size() > n) {
            ids = ids.subList(0, n);
        }
        return List.copyOf(ids);
    }

    /** Access sequence of {@code id}, or {@code -1}. Diagnostic only. */
    public long lastSeenOf(int id) {
        Long value = lastSeen.get(id);
        return value == null ? -1L : value;
    }

    /** Reads the file if it exists; a missing or malformed file yields an empty set. */
    public void load() {
        visited.clear();
        lastSeen.clear();
        plans.clear();
        loadedVersion = 0;
        sequence = 0L;
        if (!Files.isRegularFile(file)) {
            InfinityMod.LOGGER.info("[store] no {} yet; starting with an empty visited set", file);
            return;
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            parse(text);
            InfinityMod.LOGGER.info("[store] loaded {} visited id(s) and {} plan(s) from {}: {} "
                            + "(recent order: {})",
                    visited.size(), plans.size(), file, visited, recent(visited.size()));
        } catch (Exception e) {
            visited.clear();
            lastSeen.clear();
            plans.clear();
            loadedVersion = 0;
            sequence = 0L;
            InfinityMod.LOGGER.warn("[store] could not read {} ({}); continuing with an empty set",
                    file, e.toString());
        }
    }

    /** Writes the file, creating {@code <world>/infinity/} when needed. Never throws. */
    public boolean save() {
        String json = toJson();
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = parent == null
                    ? Path.of(file.getFileName() + ".tmp")
                    : parent.resolve(file.getFileName() + ".tmp");
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            InfinityMod.LOGGER.debug("[store] wrote {} ({})", file, json);
            return true;
        } catch (IOException e) {
            InfinityMod.LOGGER.error("[store] could not write {}: {}", file, e.toString());
            return false;
        }
    }

    /**
     * Records {@code id} as visited <b>and</b> as the most recently seen id, then persists.
     *
     * <p>Called after every level creation/arrival; the write is unconditional because a repeat
     * visit changes the {@code lastSeen} order even though the id set is unchanged.
     */
    public void markVisitedAndSave(int id) {
        boolean added = markVisited(id);
        if (!added) {
            // A brand-new id already received the highest sequence inside markVisited; an existing
            // one has to be bumped so it becomes the most recently seen id.
            lastSeen.put(id, ++sequence);
        }
        save();
    }

    /** Serialises the set, the recency order and the plans in the documented format. */
    public String toJson() {
        StringBuilder sb = new StringBuilder(96 + plans.size() * 160);
        sb.append("{\"version\":").append(FORMAT_VERSION).append(",\"").append(VISITED_KEY).append("\":[");
        boolean first = true;
        for (int id : visited) {
            if (!first) {
                sb.append(',');
            }
            sb.append(id);
            first = false;
        }
        sb.append("],\"").append(LAST_SEEN_KEY).append("\":[");
        first = true;
        // Oldest first: the file reads left-to-right as "visited this, then that", and index order is
        // independent of how many times an id was re-visited. `parse` replays it in this order.
        List<Integer> byAge = new ArrayList<>(lastSeen.keySet());
        byAge.sort(Comparator.comparingLong(id -> lastSeen.getOrDefault(id, 0L)));
        for (int id : byAge) {
            if (!first) {
                sb.append(',');
            }
            sb.append(id);
            first = false;
        }
        sb.append("],\"").append(PLANS_KEY).append("\":[");
        first = true;
        // Id ascending: a byte-stable file (tests, diffs, hand inspection).
        List<Integer> planned = new ArrayList<>(plans.keySet());
        planned.sort(Comparator.naturalOrder());
        for (int id : planned) {
            if (!first) {
                sb.append(',');
            }
            appendPlan(sb, id, plans.get(id));
            first = false;
        }
        sb.append("]}");
        return sb.toString();
    }

    private static void appendPlan(StringBuilder sb, int id, ResolvedPlan plan) {
        sb.append("{\"id\":").append(id)
                .append(",\"v\":").append(plan.planVersion())
                .append(",\"gen\":").append(plan.generatorType())
                .append(",\"noodle\":").append(plan.noodle())
                .append(",\"linePlane\":").append(plan.linePlane())
                .append(",\"void\":").append(plan.voidPreset())
                .append(",\"flat\":").append(plan.flatPreset())
                .append(",\"amp\":").append(plan.amplified())
                .append(",\"lush\":").append(plan.lush())
                .append(",\"single\":").append(plan.singleBiome())
                .append(",\"sky\":").append(plan.skyIslands())
                .append(",\"owShape\":").append(plan.overworldShape())
                .append(",\"ceiling\":").append(plan.caveCeiling())
                .append(",\"minY\":").append(plan.minY())
                .append(",\"height\":").append(plan.height())
                .append(",\"logical\":").append(plan.logicalHeight())
                .append(",\"sea\":").append(plan.surfaceSeaLevel())
                .append(",\"drop\":").append(plan.dropToMinY())
                .append(",\"biomeSize\":").append(plan.biomeSizeBlocks())
                .append(",\"featureCount\":").append(plan.featureCount())
                .append(",\"lpDecor\":").append(plan.linePlaneDecoration())
                .append(",\"lpMaterial\":").append(plan.linePlaneBiomeMaterials())
                .append(",\"modern\":").append(quoteArray(plan.modernFeatures()))
                .append(",\"modernBiomes\":").append(quoteArray(plan.modernBiomes()))
                // M40: noodle surface style. Written for every plan (harmless for non-noodle kinds)
                // so the record round-trips field for field; a plan from before M40 has no field and
                // parses as false (the pack's fixed overworld material rule, i.e. the old look).
                .append(",\"noodleSurface\":").append(plan.noodleRandomSurface())
                // M40: the packed-void kind. Written for every plan (harmless for the other kinds) so
                // the record round-trips field for field; a plan from before M40 has no fields and
                // parses as false/"" (the historical value).
                .append(",\"packed\":").append(plan.packedVoid())
                .append(",\"packedStructure\":\"").append(escapeJson(plan.packedStructureId()))
                .append("\",\"terrainVariant\":\"").append(escapeJson(plan.terrainVariant())).append('"');
        if (plan.randomizedDistricts()) sb.append(",\"randomizedDistricts\":true");
        sb.append('}');
    }

    private static String quoteArray(List<String> values) {
        StringBuilder sb = new StringBuilder(values.size() * 24 + 2);
        sb.append('[');
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(escapeJson(values.get(i))).append('"');
        }
        return sb.append(']').toString();
    }

    /** Minimal JSON string escaping (the curated ids are ASCII, but the parser must stay total). */
    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private void parse(String text) {
        String version = extractScalar(text, VERSION_KEY);
        int declared = FORMAT_VERSION;
        if (version != null) {
            try {
                declared = Integer.parseInt(version);
            } catch (NumberFormatException e) {
                declared = FORMAT_VERSION;
                InfinityMod.LOGGER.warn("[store] {} has a non-integer version '{}'; assuming {}",
                        file, version, FORMAT_VERSION);
            }
            if (declared < MIN_READABLE_VERSION || declared > FORMAT_VERSION) {
                InfinityMod.LOGGER.warn("[store] {} declares version {} but this build understands {}..{}",
                        file, declared, MIN_READABLE_VERSION, FORMAT_VERSION);
            }
        }
        loadedVersion = declared;
        String array = extractArray(text, VISITED_KEY);
        if (array == null) {
            InfinityMod.LOGGER.warn("[store] {} has no \"{}\" array; treating it as empty",
                    file, VISITED_KEY);
            return;
        }
        for (String element : array.split(",")) {
            String trimmed = element.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                visited.add(Integer.parseInt(trimmed));
            } catch (NumberFormatException e) {
                InfinityMod.LOGGER.warn("[store] ignoring non-integer visited entry '{}' in {}",
                        trimmed, file);
            }
        }

        // Version 2+: explicit recency order, oldest first.
        String recency = extractArray(text, LAST_SEEN_KEY);
        if (recency != null) {
            for (String element : recency.split(",")) {
                String trimmed = element.strip();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    int id = Integer.parseInt(trimmed);
                    if (!visited.contains(id)) {
                        InfinityMod.LOGGER.warn("[store] {} lists id {} in \"{}\" but not in \"{}\"; "
                                + "treating it as visited", file, id, LAST_SEEN_KEY, VISITED_KEY);
                        visited.add(id);
                    }
                    lastSeen.put(id, ++sequence);
                } catch (NumberFormatException e) {
                    InfinityMod.LOGGER.warn("[store] ignoring non-integer \"{}\" entry '{}' in {}",
                            LAST_SEEN_KEY, trimmed, file);
                }
            }
        } else if (declared < 2) {
            InfinityMod.LOGGER.info("[store] {} is a version 1 file: using the visited order as "
                    + "the recency order", file);
        }

        // Ids without an explicit sequence (legacy file, or a hand-edited file): first-visit order
        // is the best guess available.
        for (int id : visited) {
            if (!lastSeen.containsKey(id)) {
                lastSeen.put(id, ++sequence);
            }
        }

        // M39: version 3 plans. A v1/v2 file has none (all visited ids migrate at first touch); a
        // damaged or partial entry is dropped (never fatal), which falls the id back to migration.
        List<String> planObjects = extractObjectArray(text, PLANS_KEY);
        for (String object : planObjects) {
            try {
                ResolvedPlan plan = parsePlan(object);
                if (plan != null) {
                    plans.put(parsePlanId(object), plan);
                }
            } catch (RuntimeException e) {
                InfinityMod.LOGGER.warn("[store] ignoring a malformed plan entry in {} ({})",
                        file, e.toString());
            }
        }
        if (declared >= 3) {
            InfinityMod.LOGGER.debug("[store] {} carried {} persisted plan(s)", file, plans.size());
        }
    }

    /** The plan id of one {@code plans} array element. */
    private static int parsePlanId(String object) {
        String id = extractScalar(object, "id");
        if (id == null) {
            throw new IllegalArgumentException("plan entry without id");
        }
        return Integer.parseInt(id);
    }

    /**
     * Parses one {@code plans} array element; unknown/old fields fall back to the M39 identity
     * defaults, so an entry written by an older build (or a hand-trimmed file) still loads.
     */
    private static ResolvedPlan parsePlan(String object) {
        int planVersion = scalar(object, "v", ResolvedPlan.VERSION);
        int generatorType = scalar(object, "gen", 0);
        boolean noodle = bool(object, "noodle", false);
        boolean linePlane = bool(object, "linePlane", false);
        boolean voidPreset = bool(object, "void", false);
        boolean flatPreset = bool(object, "flat", false);
        boolean amplified = bool(object, "amp", false);
        boolean lush = bool(object, "lush", false);
        boolean singleBiome = bool(object, "single", false);
        boolean skyIslands = bool(object, "sky", false);
        boolean overworldShape = bool(object, "owShape", true);
        int ceiling = scalar(object, "ceiling", 128);
        int minY = scalar(object, "minY", -64);
        int height = scalar(object, "height", 384);
        int logical = scalar(object, "logical", height);
        int sea = scalar(object, "sea", -1);
        boolean drop = bool(object, "drop", false);
        int biomeSize = scalar(object, "biomeSize", 1024);
        int featureCount = scalar(object, "featureCount", 32);
        boolean lpDecor = bool(object, "lpDecor", false);
        boolean lpMaterial = bool(object, "lpMaterial", false);
        // M40: absent in every plan written before M40 (and in a hand-trimmed file) -> false, the
        // historical noodle look; a M40+ file carries the recorded value and round-trips it.
        boolean noodleSurface = bool(object, "noodleSurface", false);
        // M40: absent in every plan written before M40 (and in a hand-trimmed file) -> not packed,
        // no structure selected; a M40+ file carries both and round-trips them.
        boolean packed = bool(object, "packed", false);
        String packedStructure = string(object, "packedStructure", "");
        List<String> modern = extractStringArray(object, "modern");
        List<String> modernBiomes = extractStringArray(object, "modernBiomes");
        return new ResolvedPlan(planVersion, generatorType, noodle, linePlane, voidPreset,
                flatPreset, amplified, lush, singleBiome, skyIslands, overworldShape, ceiling, minY,
                height, logical, sea, drop, biomeSize, featureCount, lpDecor, lpMaterial, modern,
                modernBiomes, noodleSurface, packed, packedStructure, string(object, "terrainVariant", ""),
                bool(object, "randomizedDistricts", false));
    }

    private static int scalar(String object, String key, int fallback) {
        String value = extractScalar(object, key);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean bool(String object, String key, boolean fallback) {
        int at = object.indexOf('"' + key + '"');
        if (at < 0) {
            return fallback;
        }
        int colon = object.indexOf(':', at);
        if (colon < 0) {
            return fallback;
        }
        int start = colon + 1;
        while (start < object.length() && Character.isWhitespace(object.charAt(start))) {
            start++;
        }
        if (object.startsWith("true", start)) {
            return true;
        }
        if (object.startsWith("false", start)) {
            return false;
        }
        return fallback;
    }

    /**
     * Reads {@code "key":"value"} as the unescaped text (quotes stripped), or {@code fallback}.
     *
     * <p>Deliberately minimal and total, like {@link #bool}: an absent key, a non-string value
     * (number/bool/array/object), an unterminated string or a foreign escaped char all fall back
     * instead of throwing, so a hand-trimmed or corrupted plan entry can never fail the load. A
     * backslash escape is decoded ({@code \"} -> {@code "}, {@code \\} -> {@code \}) so the value
     * written by {@link #escapeJson} round-trips.
     */
    private static String string(String object, String key, String fallback) {
        int at = object.indexOf('"' + key + '"');
        if (at < 0) {
            return fallback;
        }
        int colon = object.indexOf(':', at);
        if (colon < 0) {
            return fallback;
        }
        int open = object.indexOf('"', colon + 1);
        if (open < 0) {
            return fallback;
        }
        StringBuilder value = new StringBuilder();
        boolean escape = false;
        for (int i = open + 1; i < object.length(); i++) {
            char c = object.charAt(i);
            if (escape) {
                value.append(c);
                escape = false;
            } else if (c == '\\') {
                escape = true;
            } else if (c == '"') {
                return value.toString();
            } else {
                value.append(c);
            }
        }
        return fallback;
    }

    /** Reads {@code "key":["a","b"]} as a list (empty when absent/malformed). */
    private static List<String> extractStringArray(String text, String key) {
        int at = text.indexOf('"' + key + '"');
        if (at < 0) {
            return List.of();
        }
        int open = text.indexOf('[', at);
        if (open < 0) {
            return List.of();
        }
        int close = text.indexOf(']', open);
        if (close < 0) {
            return List.of();
        }
        String body = text.substring(open + 1, close).strip();
        if (body.isEmpty()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (String element : body.split(",")) {
            String trimmed = element.strip();
            if (trimmed.length() >= 2 && trimmed.charAt(0) == '"'
                    && trimmed.charAt(trimmed.length() - 1) == '"') {
                trimmed = trimmed.substring(1, trimmed.length() - 1);
            }
            if (!trimmed.isEmpty()) {
                values.add(trimmed.replace("\\\"", "\"").replace("\\\\", "\\"));
            }
        }
        return List.copyOf(values);
    }

    /**
     * Reads the raw {@code {...}} bodies of {@code "key":[{...},{...}]}, or an empty list.
     *
     * <p>Brace-depth aware and string-aware (a value may contain a comma or a brace), so it also
     * survives a hand-edited file. Nested objects are not used by the format, so one level is
     * returned as-is.
     */
    private static List<String> extractObjectArray(String text, String key) {
        int at = text.indexOf('"' + key + '"');
        if (at < 0) {
            return List.of();
        }
        int open = text.indexOf('[', at);
        if (open < 0) {
            return List.of();
        }
        List<String> objects = new ArrayList<>();
        boolean inString = false;
        boolean escape = false;
        int depth = 0;
        int start = -1;
        for (int i = open + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (escape) {
                escape = false;
                continue;
            }
            if (c == '\\') {
                escape = true;
                continue;
            }
            if (c == '"') {
                inString = !inString;
                continue;
            }
            if (inString) {
                continue;
            }
            if (c == '{') {
                if (depth == 0) {
                    start = i;
                }
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    objects.add(text.substring(start, i + 1));
                    start = -1;
                }
            } else if (c == ']' && depth == 0) {
                break;
            }
        }
        return objects;
    }

    /** Reads {@code "key":<number>} as text, or {@code null} when absent. */
    private static String extractScalar(String text, String key) {
        int at = text.indexOf('"' + key + '"');
        if (at < 0) {
            return null;
        }
        int colon = text.indexOf(':', at);
        if (colon < 0) {
            return null;
        }
        int start = colon + 1;
        while (start < text.length() && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        int end = start;
        while (end < text.length() && (Character.isDigit(text.charAt(end)) || text.charAt(end) == '-')) {
            end++;
        }
        return end == start ? null : text.substring(start, end);
    }

    /** Reads the raw body of {@code "key":[...]} (without the brackets), or {@code null}. */
    private static String extractArray(String text, String key) {
        int at = text.indexOf('"' + key + '"');
        if (at < 0) {
            return null;
        }
        int open = text.indexOf('[', at);
        if (open < 0) {
            return null;
        }
        int close = text.indexOf(']', open);
        if (close < 0) {
            return null;
        }
        return text.substring(open + 1, close);
    }

    /** Convenience for diagnostics / commands. */
    public static String describe(Collection<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return "<none>";
        }
        List<String> parts = new ArrayList<>(ids.size());
        for (Integer id : ids) {
            parts.add(String.valueOf(id));
        }
        return String.join(", ", parts);
    }
}
