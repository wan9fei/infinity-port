package net.jhjack.infinity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.testutil.MiniJson;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Golden test for {@link GeneratorSpec}: every one of the 209 ids recorded in
 * {@code docs/research/09-generator-vectors.jsonl} must reproduce {@code seaLevel}, {@code biomeSize},
 * {@code riverSize}, {@code ground} and {@code liquid}.
 *
 * <p><b>M65:</b> the loader default palette is now the full 26.3 pool, but these vectors are the
 * bit-faithful <b>1.16</b> replay. The class therefore pins {@code infinity.palette=116} and
 * {@code infinity.palette.safe=116} for its whole lifetime; {@code BlockPaletteTest} covers the new
 * default. The override is restored afterwards so no later test inherits it.
 *
 * <p>The vectors are produced by replaying the original 20w14inf {@code OverworldGeneratorSettings} /
 * {@code NetherGeneratorSettings} / {@code TheEndGeneratorSettings} constructors
 * ({@code tools/probe/GenProbe.java}) with {@link DimensionSpec#generatorSeed()}. An earlier revision
 * of the file had been generated with {@link DimensionSpec#genSeed()} (the <i>spec</i> stream seed)
 * and matched 0 of 209 vectors through this class; it has since been regenerated and the test now
 * pins the corrected data.
 *
 * <p>The test also pins the 1.16 {@code GROUND_BLOCKS} pool by comparing the shipped classpath
 * resource with the golden pool <b>element by element</b>: the RNG picks an index, so a reordered
 * resource would silently change every dimension's ground block even though the pool content is the
 * same.
 */
class GeneratorSpecGoldenTest {

    private static String previousPalette;
    private static String previousSafePalette;

    /** M65: the golden vectors were recorded with the bit-faithful 1.16 pools. */
    @BeforeAll
    static void pinThe116Palette() {
        previousPalette = System.getProperty(GeneratorSpec.PALETTE_PROPERTY);
        previousSafePalette = System.getProperty(GeneratorSpec.SAFE_PALETTE_PROPERTY);
        System.setProperty(GeneratorSpec.PALETTE_PROPERTY, GeneratorSpec.PALETTE_116);
        System.setProperty(GeneratorSpec.SAFE_PALETTE_PROPERTY, GeneratorSpec.PALETTE_116);
    }

    @AfterAll
    static void restorePalette() {
        restore(GeneratorSpec.PALETTE_PROPERTY, previousPalette);
        restore(GeneratorSpec.SAFE_PALETTE_PROPERTY, previousSafePalette);
    }

    private static void restore(String property, String value) {
        if (value == null) {
            System.clearProperty(property);
        } else {
            System.setProperty(property, value);
        }
    }

    /** Number of vectors in the golden file; asserted so a truncated file cannot pass. */
    private static final int EXPECTED_VECTOR_COUNT = 209;

    /** Number of distinct ids (id 7 is recorded twice); the test replays every line. */
    private static final int EXPECTED_DISTINCT_ID_COUNT = 208;

    /** The 1.16 {@code GROUND_BLOCKS} size recorded in {@code 10-block-pools-116.jsonl}. */
    private static final int EXPECTED_GROUND_POOL_SIZE = 252;

    private static final String GENERATOR_VECTORS = "09-generator-vectors.jsonl";
    private static final String BLOCK_POOLS = "10-block-pools-116.jsonl";

    @Test
    @DisplayName("09-generator-vectors.jsonl: all 209 ids reproduce seaLevel/biomeSize/riverSize/ground/liquid")
    void allGeneratorVectorsMatch() throws IOException {
        Path golden = resolveGoldenFile(GENERATOR_VECTORS, "infinity.generatorVectors");
        List<String> lines = readJsonLines(golden);
        assertEquals(EXPECTED_VECTOR_COUNT, lines.size(),
                () -> "golden vector file " + golden + " must hold " + EXPECTED_VECTOR_COUNT
                        + " lines but holds " + lines.size());

        List<String> problems = new ArrayList<>();
        Set<Integer> seenIds = new LinkedHashSet<>();
        int replayed = 0;
        int surfaceCount = 0;
        int solidLiquidCount = 0;

        for (int lineNo = 0; lineNo < lines.size(); lineNo++) {
            @SuppressWarnings("unchecked")
            Map<String, Object> expected = (Map<String, Object>) MiniJson.parse(lines.get(lineNo));
            int id = intField(expected, "id");
            int type = intField(expected, "type");
            seenIds.add(id);
            replayed++;

            String prefix = "id " + id + " (line " + (lineNo + 1) + "): ";
            DimensionSpec spec;
            GeneratorSpec actual;
            try {
                spec = DimensionSpec.from(id);
                actual = GeneratorSpec.from(spec);
            } catch (RuntimeException e) {
                problems.add(prefix + "derivation threw " + e);
                continue;
            }

            compareInt(expected, spec.generatorType(), "type", problems, prefix);
            compareString(expected, actual.groundBlock(), "ground", problems, prefix);
            compareString(expected, actual.liquidBlock(), "liquid", problems, prefix);

            if (type == DimensionSpec.GENERATOR_SURFACE) {
                surfaceCount++;
                compareInt(expected, actual.seaLevel(), "seaLevel", problems, prefix);
                compareInt(expected, actual.biomeSize(), "biomeSize", problems, prefix);
                compareInt(expected, actual.riverSize(), "riverSize", problems, prefix);
            } else {
                // No sea level for the nether/end settings: the vector omits the keys and the record
                // carries the vanilla defaults for documentation purposes only.
                for (String field : List.of("seaLevel", "biomeSize", "riverSize")) {
                    if (expected.containsKey(field)) {
                        problems.add(prefix + "non-surface vector unexpectedly carries '" + field + "'");
                    }
                }
                compareIntValue(GeneratorSpec.DEFAULT_SEA_LEVEL, actual.seaLevel(), "seaLevel", problems,
                        prefix);
                compareIntValue(GeneratorSpec.DEFAULT_BIOME_SIZE, actual.biomeSize(), "biomeSize",
                        problems, prefix);
                compareIntValue(GeneratorSpec.DEFAULT_RIVER_SIZE, actual.riverSize(), "riverSize",
                        problems, prefix);
            }

            String liquid = actual.liquidBlock();
            boolean expectedFluid = "water".equals(liquid) || "lava".equals(liquid);
            if (actual.liquidIsFluid() != expectedFluid) {
                problems.add(prefix + "liquidIsFluid expected " + expectedFluid + " for liquid '"
                        + liquid + "' but was " + actual.liquidIsFluid());
            }
            if (!expectedFluid) {
                solidLiquidCount++;
            }

            if (problems.size() > 40) {
                problems.add("... aborting after 40 mismatches");
                break;
            }
        }

        if (!problems.isEmpty()) {
            fail("generator golden vector mismatches (" + problems.size() + "):\n  "
                    + String.join("\n  ", problems));
        }
        System.out.println("GENERATOR_GOLDEN vectors=" + replayed + " mismatches=0 surface=" + surfaceCount
                + " solidLiquid=" + solidLiquidCount + " distinctIds=" + seenIds.size()
                + " groundPool=" + GeneratorSpec.groundPool().size());
        assertEquals(EXPECTED_VECTOR_COUNT, replayed, "every golden line must be replayed");
        assertEquals(EXPECTED_DISTINCT_ID_COUNT, seenIds.size(),
                "golden file must cover " + EXPECTED_DISTINCT_ID_COUNT + " distinct ids");
        assertEquals(67, surfaceCount, "the golden file must hold 67 surface (type 0) vectors");
        // 1/5 of the liquids are solid pool blocks; assert the interesting branch is covered so the
        // test cannot silently lose it.
        assertTrue(solidLiquidCount >= 20,
                "expected a healthy number of solid 'liquid' vectors, saw " + solidLiquidCount);
    }

    @Test
    @DisplayName("block_pool_116.json is the golden 1.16 GROUND_BLOCKS list, in order")
    void groundPoolMatchesGoldenOrder() throws IOException {
        Path golden = resolveGoldenFile(BLOCK_POOLS, "infinity.blockPools");
        List<String> lines = readJsonLines(golden);

        List<String> goldenGround = null;
        for (String line : lines) {
            @SuppressWarnings("unchecked")
            Map<String, Object> pool = (Map<String, Object>) MiniJson.parse(line);
            if ("ground".equals(pool.get("kind"))) {
                assertEquals(EXPECTED_GROUND_POOL_SIZE, intField(pool, "size"),
                        "10-block-pools-116.jsonl ground size");
                @SuppressWarnings("unchecked")
                List<Object> blocks = (List<Object>) pool.get("blocks");
                assertNotNull(blocks, "ground pool has no blocks array");
                goldenGround = new ArrayList<>(blocks.size());
                for (Object block : blocks) {
                    goldenGround.add(String.valueOf(block));
                }
            }
        }
        assertNotNull(goldenGround, "no 'ground' pool line in " + golden);

        List<String> actual = GeneratorSpec.groundPool();
        assertEquals(EXPECTED_GROUND_POOL_SIZE, actual.size(),
                "the shipped ground pool must hold " + EXPECTED_GROUND_POOL_SIZE + " blocks");
        assertEquals(goldenGround.size(), actual.size(), "pool sizes differ");

        List<String> problems = new ArrayList<>();
        for (int i = 0; i < goldenGround.size(); i++) {
            if (!goldenGround.get(i).equals(actual.get(i))) {
                problems.add("[" + i + "] golden " + goldenGround.get(i) + " but resource "
                        + actual.get(i));
            }
        }
        if (!problems.isEmpty()) {
            fail("the shipped GROUND_BLOCKS resource does not match the golden order (index picks the "
                    + "block, so order is part of the contract):\n  " + String.join("\n  ", problems));
        }
        System.out.println("GROUND_POOL names=" + actual.size() + " matched=" + goldenGround.size()
                + " order=identical");
    }

    @Test
    @DisplayName("spot checks: id 0 / 7 / 4242 / 2147483646 match the documented vectors")
    void spotChecks() {
        // type 2 (floating): no sea level draws at all.
        GeneratorSpec floating = GeneratorSpec.from(DimensionSpec.from(0));
        assertEquals(GeneratorSpec.DEFAULT_SEA_LEVEL, floating.seaLevel(), "id 0 seaLevel");
        assertEquals(GeneratorSpec.DEFAULT_BIOME_SIZE, floating.biomeSize(), "id 0 biomeSize");
        assertEquals(GeneratorSpec.DEFAULT_RIVER_SIZE, floating.riverSize(), "id 0 riverSize");
        assertEquals("light_blue_terracotta", floating.groundBlock(), "id 0 ground");
        assertEquals("lava", floating.liquidBlock(), "id 0 liquid");
        assertTrue(floating.liquidIsFluid(), "id 0 liquid is fluid");

        // type 1 (caves): still no sea level, but a solid "liquid".
        GeneratorSpec caves = GeneratorSpec.from(DimensionSpec.from(1));
        assertEquals("dead_fire_coral_block", caves.groundBlock(), "id 1 ground");
        assertEquals("mossy_stone_bricks", caves.liquidBlock(), "id 1 liquid");
        assertFalse(caves.liquidIsFluid(), "id 1 liquid is a solid block");
        assertEquals(GeneratorSpec.DEFAULT_SEA_LEVEL, caves.seaLevel(), "id 1 seaLevel");

        // type 1 again, the id used by the M1 G3 gate.
        GeneratorSpec id7 = GeneratorSpec.from(DimensionSpec.from(7));
        assertEquals("chiseled_stone_bricks", id7.groundBlock(), "id 7 ground");
        assertEquals("lava", id7.liquidBlock(), "id 7 liquid");

        // type 0 (surface): the only case that consumes seaLevel/biomeSize/riverSize.
        GeneratorSpec surface = GeneratorSpec.from(DimensionSpec.from(4242));
        assertEquals(103, surface.seaLevel(), "id 4242 seaLevel");
        assertEquals(4, surface.biomeSize(), "id 4242 biomeSize");
        assertEquals(1, surface.riverSize(), "id 4242 riverSize");
        assertEquals("mossy_stone_bricks", surface.groundBlock(), "id 4242 ground");
        assertEquals("lava", surface.liquidBlock(), "id 4242 liquid");

        GeneratorSpec last = GeneratorSpec.from(DimensionSpec.from(2147483646));
        assertEquals(125, last.seaLevel(), "id 2147483646 seaLevel");
        assertEquals(8, last.biomeSize(), "id 2147483646 biomeSize");
        assertEquals(5, last.riverSize(), "id 2147483646 riverSize");
        assertEquals("target", last.groundBlock(), "id 2147483646 ground");
        assertEquals("lava", last.liquidBlock(), "id 2147483646 liquid");
    }

    @Test
    @DisplayName("GeneratorSpec.from is a pure function: same id, same settings")
    void deterministic() {
        for (int id : new int[] {0, 1, 7, 31, 4242, 100000, 2147483646}) {
            assertEquals(GeneratorSpec.from(DimensionSpec.from(id)),
                    GeneratorSpec.from(DimensionSpec.from(id)), "id " + id);
        }
    }

    @Test
    @DisplayName("derive() clamps the generator types: only type 0 draws a sea level")
    void onlySurfaceDrawsSeaLevel() {
        for (int seed : new int[] {0, 1, -1, 123456789, Integer.MIN_VALUE}) {
            GeneratorSpec surface = GeneratorSpec.derive(seed, DimensionSpec.GENERATOR_SURFACE);
            assertTrue(surface.seaLevel() >= 0 && surface.seaLevel() <= 127,
                    "seaLevel out of range: " + surface.seaLevel());
            assertTrue(surface.biomeSize() >= 1 && surface.biomeSize() <= 8, "biomeSize out of range");
            assertTrue(surface.riverSize() >= 1 && surface.riverSize() <= 8, "riverSize out of range");

            for (int type : new int[] {DimensionSpec.GENERATOR_CAVES,
                    DimensionSpec.GENERATOR_FLOATING}) {
                GeneratorSpec other = GeneratorSpec.derive(seed, type);
                assertEquals(GeneratorSpec.DEFAULT_SEA_LEVEL, other.seaLevel(), "seaLevel, type " + type);
                assertEquals(GeneratorSpec.DEFAULT_BIOME_SIZE, other.biomeSize(), "biomeSize, type " + type);
                assertEquals(GeneratorSpec.DEFAULT_RIVER_SIZE, other.riverSize(), "riverSize, type " + type);
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Golden file location / parsing
    // ------------------------------------------------------------------------------------------

    private static List<String> readJsonLines(Path file) throws IOException {
        return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                .map(GeneratorSpecGoldenTest::stripBom)
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .toList();
    }

    /** The golden JSONL may start with a UTF-8 BOM; {@code Files.readAllLines} keeps it as U+FEFF. */
    private static String stripBom(String line) {
        return !line.isEmpty() && line.charAt(0) == '\uFEFF' ? line.substring(1) : line;
    }

    /**
     * Resolves a file in {@code docs/research/}, which lives one level above the Gradle project.
     *
     * <p>Several spellings are tried because the working directory differs between an IDE, a plain
     * {@code gradlew test} run and CI. An explicit override is available through a system property
     * (wired in {@code build.gradle} as {@code -PgeneratorVectors=...} / {@code -PblockPools=...}).
     */
    private static Path resolveGoldenFile(String fileName, String property) {
        List<String> tried = new ArrayList<>();

        String override = System.getProperty(property, "");
        if (!override.isBlank()) {
            Path path = Path.of(override);
            if (Files.isRegularFile(path)) {
                return path;
            }
            tried.add(override + " (from " + property + ")");
        }

        List<Path> candidates = List.of(
                Path.of("..", "docs", "research", fileName),
                Path.of("..", "..", "docs", "research", fileName),
                Path.of("docs", "research", fileName),
                Path.of(fileName));
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
            tried.add(candidate.toAbsolutePath().normalize().toString());
        }

        // Last resort: walk up from the working directory looking for the docs tree.
        Path cursor = Path.of("").toAbsolutePath();
        for (int depth = 0; depth < 6 && cursor != null; depth++) {
            Path path = cursor.resolve("docs/research/" + fileName);
            if (Files.isRegularFile(path)) {
                return path;
            }
            tried.add(path.toString());
            cursor = cursor.getParent();
        }

        Path cwd = Path.of("").toAbsolutePath();
        fail("cannot locate docs/research/" + fileName + " (cwd=" + cwd + "); tried:\n  "
                + String.join("\n  ", tried));
        return null; // unreachable
    }

    // ------------------------------------------------------------------------------------------
    // Field comparisons
    // ------------------------------------------------------------------------------------------

    private static void compareInt(Map<String, Object> expected, int actual, String field,
                                   List<String> problems, String prefix) {
        Object raw = expected.get(field);
        if (!(raw instanceof Double value)) {
            problems.add(prefix + "golden field '" + field + "' is not numeric: " + raw);
            return;
        }
        compareIntValue((int) Math.round(value), actual, field, problems, prefix);
    }

    private static void compareIntValue(int expected, int actual, String field, List<String> problems,
                                        String prefix) {
        if (expected != actual) {
            problems.add(prefix + field + " expected " + expected + " but was " + actual);
        }
    }

    private static void compareString(Map<String, Object> expected, String actual, String field,
                                      List<String> problems, String prefix) {
        Object raw = expected.get(field);
        if (!(raw instanceof String value)) {
            problems.add(prefix + "golden field '" + field + "' is not a string: " + raw);
            return;
        }
        if (!value.equals(actual)) {
            problems.add(prefix + field + " expected " + value + " but was " + actual);
        }
    }

    private static int intField(Map<String, Object> map, String field) {
        Object raw = map.get(field);
        assertTrue(raw instanceof Double, () -> "golden field '" + field + "' is not numeric: " + raw);
        return (int) Math.round((Double) raw);
    }
}
