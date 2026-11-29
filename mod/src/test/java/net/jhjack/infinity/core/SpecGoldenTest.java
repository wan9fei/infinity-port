package net.jhjack.infinity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.testutil.MiniJson;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden test for {@link DimensionSpec}: every one of the 209 recorded ids must reproduce every
 * field of {@code docs/research/06-golden-vectors.jsonl}.
 *
 * <p>The golden file was produced by {@code tools/SpecDump.java} and cross-checked against the
 * executable 20w14 jar (208 ids / 3744 field checks / 0 differences), so a mismatch here means the
 * RNG call order or a formula was perturbed during the port.
 *
 * <p>Tolerances: floats use a 1e-6 relative comparison (the golden vectors store the exact
 * {@code float} values widened to {@code double}, so the comparison is effectively exact);
 * {@code customShade} is compared as a sorted multiset because the original applies it per face and
 * the recording order is not part of the contract; {@code tintVariants} is compared in order.
 */
class SpecGoldenTest {

    /** The number of vectors in the golden file; asserted so a truncated file cannot pass. */
    private static final int EXPECTED_VECTOR_COUNT = 209;

    /**
     * The number of <b>distinct</b> ids in the golden file. It is one less than the line count
     * because {@code id 7} is recorded twice (once from the manual seed list and once from the bulk
     * sweep); both rows must still match, so the test replays every line.
     */
    private static final int EXPECTED_DISTINCT_ID_COUNT = 208;

    private static final double RELATIVE_TOLERANCE = 1e-6;

    @Test
    @DisplayName("06-golden-vectors.jsonl: all 209 ids reproduce every field")
    void allGoldenVectorsMatch() throws IOException {
        Path golden = resolveGoldenFile();
        List<String> lines = Files.readAllLines(golden, StandardCharsets.UTF_8).stream()
                .map(SpecGoldenTest::stripBom)
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .toList();

        assertEquals(EXPECTED_VECTOR_COUNT, lines.size(),
                () -> "golden vector file " + golden + " must hold " + EXPECTED_VECTOR_COUNT
                        + " lines but holds " + lines.size());

        List<String> problems = new ArrayList<>();
        Set<Integer> seenIds = new LinkedHashSet<>();
        int replayed = 0;

        for (int lineNo = 0; lineNo < lines.size(); lineNo++) {
            @SuppressWarnings("unchecked")
            Map<String, Object> expected = (Map<String, Object>) MiniJson.parse(lines.get(lineNo));
            int id = intField(expected, "id");
            seenIds.add(id);
            replayed++;

            DimensionSpec actual;
            try {
                actual = DimensionSpec.from(id);
            } catch (RuntimeException e) {
                problems.add("id " + id + ": DimensionSpec.from threw " + e);
                continue;
            }

            String prefix = "id " + id + " (line " + (lineNo + 1) + "): ";
            compareInt(expected, actual.id(), "id", problems, prefix);
            compareInt(expected, actual.zoomer(), "zoomer", problems, prefix);
            compareBoolean(expected, actual.skyLight(), "skyLight", problems, prefix);
            compareInt(expected, actual.genSeed(), "genSeed", problems, prefix);
            compareFloat(expected, actual.brightnessMix(), "brightnessMix", problems, prefix);
            compareBoolean(expected, actual.ultraWarm(), "ultraWarm", problems, prefix);
            compareBoolean(expected, actual.hasCeiling(), "hasCeiling", problems, prefix);
            compareBoolean(expected, actual.fixedTime(), "fixedTime", problems, prefix);
            compareFloat(expected, actual.fixedTimeValue(), "fixedTimeValue", problems, prefix);
            compareBoolean(expected, actual.natural(), "natural", problems, prefix);
            compareBoolean(expected, actual.endSky(), "endSky", problems, prefix);
            compareDouble(expected, actual.ticksPerDay(), "ticksPerDay", problems, prefix);
            compareDoubleArray(expected, actual.fogA(), "fogA", true, problems, prefix);
            compareDoubleArray(expected, actual.fogB(), "fogB", true, problems, prefix);
            compareBoolean(expected, actual.foggy(), "foggy", problems, prefix);
            compareFloat(expected, actual.sunSize(), "sunSize", problems, prefix);
            compareFloat(expected, actual.moonSize(), "moonSize", problems, prefix);
            compareDoubleArray(expected, actual.sunTint(), "sunTint", true, problems, prefix);
            compareDoubleArray(expected, actual.moonTint(), "moonTint", true, problems, prefix);
            compareInt(expected, actual.cloudHeight(), "cloudHeight", problems, prefix);
            compareInt(expected, actual.biomeSettingsSeed(), "biomeSettingsSeed", problems, prefix);
            compareIntList(expected, actual.biomeIds(), "biomeIds", problems, prefix);
            compareInt(expected, actual.biomeCount(), "biomeCount", problems, prefix);
            compareInt(expected, actual.extraBiomes(), "extraBiomes", problems, prefix);
            compareDoubleArray(expected, actual.customShade(), "customShade", false, problems, prefix);
            compareBoolean(expected, actual.lightmapNoise(), "lightmapNoise", problems, prefix);
            compareDoubleArray(expected, actual.tintVariants(), "tintVariants", true, problems, prefix);
            compareInt(expected, actual.generatorSeed(), "generatorSeed", problems, prefix);
            compareInt(expected, actual.generatorType(), "generatorType", problems, prefix);

            if (problems.size() > 40) {
                problems.add("... aborting after 40 mismatches");
                break;
            }
        }

        if (!problems.isEmpty()) {
            fail("golden vector mismatches (" + problems.size() + "):\n  "
                    + String.join("\n  ", problems));
        }
        assertEquals(EXPECTED_VECTOR_COUNT, replayed, "every golden line must be replayed");
        assertEquals(EXPECTED_DISTINCT_ID_COUNT, seenIds.size(),
                "golden file must cover " + EXPECTED_DISTINCT_ID_COUNT + " distinct ids");
    }

    /** The golden JSONL starts with a UTF-8 BOM; {@code Files.readAllLines} keeps it as U+FEFF. */
    private static String stripBom(String line) {
        return !line.isEmpty() && line.charAt(0) == '\uFEFF' ? line.substring(1) : line;
    }

    @Test
    @DisplayName("DimensionSpec.from is a pure function: same id, same spec")
    void deterministic() {
        for (int id : new int[] {0, 7, 31, 4242, 100000, 2147483646}) {
            assertEquals(DimensionSpec.from(id), DimensionSpec.from(id), "id " + id);
        }
    }

    @Test
    @DisplayName("spot check: id 7 matches the documented golden vector")
    void spotCheckId7() {
        DimensionSpec spec = DimensionSpec.from(7);
        assertEquals(7, spec.id());
        assertEquals(1, spec.zoomer(), "zoomer");
        assertTrue(spec.skyLight(), "skyLight");
        assertEquals(-1077308326, spec.genSeed(), "genSeed");
        assertEquals(185, spec.cloudHeight(), "cloudHeight");
        assertEquals(9, spec.biomeCount(), "biomeCount");
        assertEquals(2, spec.extraBiomes(), "extraBiomes");
        assertEquals(1, spec.generatorType(), "generatorType");
        assertEquals(-1303495308, spec.generatorSeed(), "generatorSeed");
        assertTrue(spec.ultraWarm() && spec.hasCeiling() && spec.fixedTime(), "flags");
    }

    // ------------------------------------------------------------------------------------------
    // Golden file location
    // ------------------------------------------------------------------------------------------

    /**
     * Resolves {@code docs/research/06-golden-vectors.jsonl}, which lives outside the Gradle
     * project directory.
     *
     * <p>The documented location is {@code ../../docs/research/06-golden-vectors.jsonl} relative to
     * {@code mod/}; several spellings are tried because the test working directory differs between
     * an IDE, a plain {@code gradlew test} run and CI. An explicit override is available through the
     * {@code infinity.goldenVectors} system property (wired in {@code build.gradle} as
     * {@code -PgoldenVectors=...}).
     */
    private static Path resolveGoldenFile() {
        List<String> tried = new ArrayList<>();

        String override = System.getProperty("infinity.goldenVectors", "");
        if (!override.isBlank()) {
            Path path = Path.of(override);
            if (Files.isRegularFile(path)) {
                return path;
            }
            tried.add(override + " (from -PgoldenVectors)");
        }

        List<Path> candidates = List.of(
                Path.of("..", "..", "docs", "research", "06-golden-vectors.jsonl"),
                Path.of("..", "docs", "research", "06-golden-vectors.jsonl"),
                Path.of("docs", "research", "06-golden-vectors.jsonl"),
                Path.of("06-golden-vectors.jsonl"));
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
            tried.add(candidate.toAbsolutePath().normalize().toString());
        }

        // Last resort: walk up from the working directory looking for the docs tree.
        Path cursor = Path.of("").toAbsolutePath();
        for (int depth = 0; depth < 6 && cursor != null; depth++) {
            Path path = cursor.resolve("docs/research/06-golden-vectors.jsonl");
            if (Files.isRegularFile(path)) {
                return path;
            }
            tried.add(path.toString());
            cursor = cursor.getParent();
        }

        Path cwd = Path.of("").toAbsolutePath();
        fail("cannot locate docs/research/06-golden-vectors.jsonl (cwd=" + cwd + "); tried:\n  "
                + String.join("\n  ", tried));
        return null; // unreachable
    }

    // ------------------------------------------------------------------------------------------
    // Field comparisons
    // ------------------------------------------------------------------------------------------

    private static String describe(Object value) {
        return value == null ? "null" : value.getClass().getSimpleName() + "(" + value + ")";
    }

    private static void compareInt(Map<String, Object> expected, int actual, String field,
                                   List<String> problems, String prefix) {
        Object raw = expected.get(field);
        if (raw == null) {
            problems.add(prefix + "golden vector has no field '" + field + "'");
            return;
        }
        int expectedValue = (int) Math.round(asDouble(expected, field));
        if (expectedValue != actual) {
            problems.add(prefix + field + " expected " + expectedValue + " but was " + actual);
        }
    }

    private static void compareBoolean(Map<String, Object> expected, boolean actual, String field,
                                       List<String> problems, String prefix) {
        Object raw = expected.get(field);
        if (!(raw instanceof Boolean expectedValue)) {
            problems.add(prefix + "golden field '" + field + "' is not a boolean: " + describe(raw));
            return;
        }
        if (expectedValue != actual) {
            problems.add(prefix + field + " expected " + expectedValue + " but was " + actual);
        }
    }

    private static void compareFloat(Map<String, Object> expected, float actual, String field,
                                     List<String> problems, String prefix) {
        compareDoubleValue(expected, actual, field, problems, prefix);
    }

    private static void compareDouble(Map<String, Object> expected, double actual, String field,
                                      List<String> problems, String prefix) {
        compareDoubleValue(expected, actual, field, problems, prefix);
    }

    private static void compareDoubleValue(Map<String, Object> expected, double actual, String field,
                                           List<String> problems, String prefix) {
        Object raw = expected.get(field);
        if (!(raw instanceof Double expectedValue)) {
            problems.add(prefix + "golden field '" + field + "' is not numeric: " + describe(raw));
            return;
        }
        if (!closeEnough(expectedValue, actual)) {
            problems.add(prefix + field + " expected " + expectedValue + " but was " + actual
                    + " (delta " + (expectedValue - actual) + ")");
        }
    }

    /**
     * Compares a double array against the golden vector.
     *
     * @param inOrder when {@code true} the order is significant; when {@code false} both sides are
     *                sorted first (used by {@code customShade}, whose recording order is not part
     *                of the contract)
     */
    private static void compareDoubleArray(Map<String, Object> expected, double[] actual, String field,
                                           boolean inOrder, List<String> problems, String prefix) {
        Object raw = expected.get(field);
        if (raw == null) {
            // Both sides must agree that the array is absent (customShade / tintVariants are null
            // for the vast majority of ids).
            if (actual != null) {
                problems.add(prefix + field + " expected null but was " + Arrays.toString(actual));
            }
            return;
        }
        if (actual == null) {
            problems.add(prefix + field + " expected " + raw + " but was null");
            return;
        }
        if (!(raw instanceof List<?> list)) {
            problems.add(prefix + "golden field '" + field + "' is not an array: " + describe(raw));
            return;
        }
        double[] expectedValues = new double[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Object element = list.get(i);
            if (!(element instanceof Double d)) {
                problems.add(prefix + field + "[" + i + "] is not numeric: " + describe(element));
                return;
            }
            expectedValues[i] = d;
        }
        if (expectedValues.length != actual.length) {
            problems.add(prefix + field + " length expected " + expectedValues.length
                    + " but was " + actual.length);
            return;
        }
        double[] expectedCompare = expectedValues.clone();
        double[] actualCompare = actual.clone();
        if (!inOrder) {
            Arrays.sort(expectedCompare);
            Arrays.sort(actualCompare);
        }
        for (int i = 0; i < expectedCompare.length; i++) {
            if (!closeEnough(expectedCompare[i], actualCompare[i])) {
                problems.add(prefix + field + "[" + i + "] expected " + expectedCompare[i]
                        + " but was " + actualCompare[i]);
            }
        }
    }

    private static void compareIntList(Map<String, Object> expected, List<Integer> actual,
                                       String field, List<String> problems, String prefix) {
        Object raw = expected.get(field);
        if (!(raw instanceof List<?> list)) {
            problems.add(prefix + "golden field '" + field + "' is not an array: " + describe(raw));
            return;
        }
        if (list.size() != actual.size()) {
            problems.add(prefix + field + " length expected " + list.size()
                    + " but was " + actual.size() + " (" + actual + ")");
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            Object element = list.get(i);
            if (!(element instanceof Double d)) {
                problems.add(prefix + field + "[" + i + "] is not numeric: " + describe(element));
                return;
            }
            int expectedValue = (int) Math.round(d);
            if (expectedValue != actual.get(i)) {
                problems.add(prefix + field + "[" + i + "] expected " + expectedValue
                        + " but was " + actual.get(i));
            }
        }
    }

    private static int intField(Map<String, Object> map, String field) {
        return (int) Math.round(asDouble(map, field));
    }

    private static double asDouble(Map<String, Object> map, String field) {
        Object raw = map.get(field);
        assertNotNull(raw, () -> "golden vector is missing required field '" + field + "'");
        assertTrue(raw instanceof Double, () -> "golden field '" + field + "' is not numeric: "
                + describe(raw));
        return (Double) raw;
    }

    private static boolean closeEnough(double expected, double actual) {
        if (Double.compare(expected, actual) == 0) {
            return true;
        }
        if (Double.isNaN(expected) || Double.isNaN(actual)
                || Double.isInfinite(expected) || Double.isInfinite(actual)) {
            return false;
        }
        double scale = Math.max(1.0, Math.abs(expected));
        return Math.abs(expected - actual) <= RELATIVE_TOLERANCE * scale;
    }
}
