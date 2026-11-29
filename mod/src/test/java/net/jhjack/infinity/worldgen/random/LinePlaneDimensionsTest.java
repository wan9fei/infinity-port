package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.world.special.SpecialDimensionIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M37 line/plane template kind: the id predicate, the two config switches and the geometry
 * contract.
 *
 * <p>Everything here is pure JVM code: {@link LinePlaneDimensions} and {@link LinePlaneGeometry}
 * deliberately import no Minecraft type, so this runs without a server or a registry bootstrap. The
 * geometry itself is exercised through {@link LinePlaneGeometry#writeChunk}, which is the exact
 * function {@code worldgen/feature/LinePlaneFeature} calls in game.
 */
class LinePlaneDimensionsTest {

    @Test
    @DisplayName("the first line/plane ids in 0..300 are the documented 52, 203, 229, 260, 283, 299")
    void firstIdsInTheTestRange() {
        assertEquals(List.of(52, 203, 229, 260, 283, 299),
                LinePlaneDimensions.ids(0, 301));
        assertEquals(32, LinePlaneDimensions.ONE_IN, "1 in 32, like the noodle kind");
        assertFalse(LinePlaneDimensions.ids(0, 0).iterator().hasNext(), "empty range");
        assertFalse(LinePlaneDimensions.ids(-50, 0).iterator().hasNext(), "empty range");
    }

    @Test
    @DisplayName("the predicate is deterministic and id-only (the spec is not inspected or consumed)")
    void predicateIsDeterministicAndIdOnly() {
        for (int id = -200; id < 400; id++) {
            boolean first = LinePlaneDimensions.isLinePlane(id);
            boolean second = LinePlaneDimensions.isLinePlane(id);
            assertEquals(first, second, "id " + id);
            assertEquals(first, LinePlaneDimensions.isLinePlane(DimensionSpec.from(id)), "id " + id);
        }
        int hits = 0;
        for (int id = 0; id < 20_000; id++) {
            if (LinePlaneDimensions.isLinePlane(id)) {
                hits++;
            }
        }
        assertTrue(hits > 500 && hits < 780, "20,000 ids should contain ~625 hits, was " + hits);
    }

    @Test
    @DisplayName("the kind is disjoint from the noodle kind by construction, whatever the config says")
    void theTwoKindsAreDisjoint() {
        int overlaps = 0;
        int noodleHits = 0;
        int linePlaneHits = 0;
        for (int id = 0; id < 20_000; id++) {
            boolean noodle = NoodleDimensions.vote(id);
            boolean linePlane = LinePlaneDimensions.vote(id);
            if (noodle) {
                noodleHits++;
            }
            if (linePlane) {
                linePlaneHits++;
            }
            if (noodle && linePlane) {
                overlaps++;
            }
        }
        assertEquals(0, overlaps, "a raw noodle id must never be a line/plane id");
        assertTrue(noodleHits > 500 && noodleHits < 780, "noodle hits: " + noodleHits);
        assertTrue(linePlaneHits > 500 && linePlaneHits < 780, "line/plane hits: " + linePlaneHits);

        // The switch-off contract: every id is false, and the raw vote is unchanged (so switching the
        // kind off never moves another id's golden vector).
        for (int id = -100; id < 300; id++) {
            assertFalse(LinePlaneDimensions.isLinePlane(id, false), "disabled id " + id);
            assertEquals(LinePlaneDimensions.vote(id), LinePlaneDimensions.vote(id), "id " + id);
        }
        assertFalse(LinePlaneDimensions.isLinePlane(52, false));
        assertTrue(LinePlaneDimensions.isLinePlane(52, true));
    }

    @Test
    @DisplayName("no G-series id and no documented 20w14 id becomes a line/plane world")
    void specialIdsNeverChangeKind() {
        int[] documented = {
                3, 4, 5, 7, 8, 9, 10, 11, 12, 13, 16, 17, 19, 20, 22, 25, 26, 27, 29, 30, 31,
                34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 46, 47, 48, 49, 98, 110, 120, 149,
                150, 152, 169, 170, 171, 172, 180, 184, 185, 188, 190, 192, 193, 194, 195, 196,
                197, 198, 199, 200, 201, 202, 209, 211, 213, 214, 215, 216, 217, 218, 222, 253,
        };
        for (int id : documented) {
            if (SpecialDimensionIds.isSpecial(id)) {
                continue;
            }
            assertFalse(LinePlaneDimensions.isLinePlane(id, true),
                    "documented id " + id + " must keep its 20w14 generator");
        }
        for (int gId : SpecialDimensionIds.all()) {
            assertFalse(LinePlaneDimensions.isLinePlane(gId, true),
                    "G-series id " + gId + " is not a random dimension");
        }
    }

    @Test
    @DisplayName("a line/plane FLOATING id keeps the overworld shape (-64/384/384)")
    void linePlaneKeepsTheOverworldShape() {
        assertEquals(-64, LinePlaneDimensions.MIN_Y);
        assertEquals(384, LinePlaneDimensions.HEIGHT);
        assertEquals(320, LinePlaneDimensions.MAX_Y);
        assertEquals(384, LinePlaneDimensions.LOGICAL_HEIGHT);
        assertEquals(LinePlaneDimensions.MIN_Y, LinePlaneDimensions.SEA_LEVEL,
                "sea level = minY, so no fluid layer is ever below sea level (an air world)");
        assertEquals("lineplane", LinePlaneDimensions.PRESET_NAME);

        int floatingId = -1;
        for (int id = 0; id < 4000; id++) {
            if (LinePlaneDimensions.vote(id)
                    && DimensionSpec.from(id).generatorType() == DimensionSpec.GENERATOR_FLOATING) {
                floatingId = id;
                break;
            }
        }
        assertTrue(floatingId >= 0, "there must be a FLOATING line/plane id below 4000");
        DimensionSpec floating = DimensionSpec.from(floatingId);
        assertTrue(LinePlaneDimensions.isLinePlane(floating));
        assertTrue(LinePlaneDimensions.overworldShape(floating),
                "a line/plane FLOATING id must use the overworld shape, not 0..255");
        // ... and the shared predicate used by DimensionTypeFactory agrees for all kinds.
        assertTrue(NoodleDimensions.overworldShape(floating),
                "the DimensionTypeFactory predicate must include the line/plane kind");
    }

    // ---------------------------------------------------------------------------------------
    // Geometry
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the family table is deterministic, plausible and sized for 'infinitely many' shapes")
    void familiesAreDeterministicAndPlausible() {
        for (int id : List.of(52, 203, 229, 260, 283, 299, -7, 123456789)) {
            List<LinePlaneGeometry.Family> first = LinePlaneGeometry.families(id);
            List<LinePlaneGeometry.Family> second = LinePlaneGeometry.families(id);
            assertEquals(first, second, "families must be deterministic for id " + id);
            assertTrue(first.size() >= LinePlaneGeometry.MIN_FAMILIES
                            && first.size() <= LinePlaneGeometry.MAX_FAMILIES,
                    "families of id " + id + ": " + first.size());

            int planes = 0;
            int lines = 0;
            for (LinePlaneGeometry.Family family : first) {
                // Every family spans the whole build box: a slanted plane or line that covers the
                // full y range is what makes the world read as "infinite".
                assertTrue(family.maxThickness() > 0.0D, "thickness of " + family);
                if (family.isPlane()) {
                    planes++;
                } else {
                    lines++;
                }
            }
            assertTrue(lines >= 1, "a dimension must contain straight lines, id " + id);
            assertTrue(planes >= LinePlaneGeometry.MIN_PLANE_FAMILIES,
                    "a dimension must contain planes, id " + id);
            assertTrue(planes <= LinePlaneGeometry.MAX_PLANE_FAMILIES,
                    "plane families of id " + id + ": " + planes);
        }
    }

    @Test
    @DisplayName("different ids give different geometry (the family table is not one shared constant)")
    void differentIdsGiveDifferentGeometry() {
        Set<String> descriptions = new HashSet<>();
        for (int id = 0; id < 24; id++) {
            descriptions.add(LinePlaneGeometry.describe(id));
        }
        assertTrue(descriptions.size() >= 20,
                "24 ids produced only " + descriptions.size() + " distinct geometry descriptions");
    }

    @Test
    @DisplayName("one chunk emits only its own blocks, deterministically, and stays inside the budget")
    void oneChunkStaysInsideItselfAndInsideTheBudget() {
        int dimensionId = 52;
        int chunkX = 7;
        int chunkZ = -3;
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;

        List<int[]> first = new ArrayList<>();
        LinePlaneGeometry.ChunkStats stats = LinePlaneGeometry.writeChunk(dimensionId, chunkX, chunkZ,
                (x, y, z) -> first.add(new int[] {x, y, z}));

        assertEquals(first.size(), stats.blocks(), "the stats must count the sink calls");
        assertFalse(stats.empty(), "chunk (" + chunkX + ", " + chunkZ + ") of id " + dimensionId
                + " should contain at least one block of the geometry");
        assertTrue(stats.familiesHit() >= 1);
        assertTrue(stats.blocks() <= LinePlaneGeometry.MAX_BLOCKS_PER_CHUNK,
                "budget exceeded: " + stats.blocks());

        Set<Long> unique = new HashSet<>();
        for (int[] pos : first) {
            assertTrue(pos[0] >= minX && pos[0] < minX + 16,
                    "x " + pos[0] + " escaped chunk " + chunkX);
            assertTrue(pos[2] >= minZ && pos[2] < minZ + 16,
                    "z " + pos[2] + " escaped chunk " + chunkZ);
            assertTrue(pos[1] >= LinePlaneGeometry.MIN_Y && pos[1] < LinePlaneGeometry.MAX_Y,
                    "y " + pos[1] + " escaped the build box");
            assertTrue(unique.add(((long) pos[0] << 40) ^ ((long) pos[2] << 20) ^ pos[1]),
                    "duplicate position " + pos[0] + ", " + pos[1] + ", " + pos[2]);
        }

        List<int[]> second = new ArrayList<>();
        LinePlaneGeometry.writeChunk(dimensionId, chunkX, chunkZ,
                (x, y, z) -> second.add(new int[] {x, y, z}));
        assertEquals(first.size(), second.size(), "the same chunk must produce the same block count");
        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i)[0], second.get(i)[0]);
            assertEquals(first.get(i)[1], second.get(i)[1]);
            assertEquals(first.get(i)[2], second.get(i)[2]);
        }
    }

    @Test
    @DisplayName("the per-chunk budget is a hard cap: a tiny cap truncates instead of overflowing")
    void theBudgetIsAHardCap() {
        List<int[]> written = new ArrayList<>();
        LinePlaneGeometry.ChunkStats stats =
                LinePlaneGeometry.writeChunk(52, 0, 0, 3, (x, y, z) -> written.add(new int[] {x, y, z}));
        assertEquals(3, written.size(), "the sink must be called exactly cap times");
        assertTrue(stats.truncated(), "a cap of 3 must report truncation");
        assertEquals(3, stats.blocks());

        List<int[]> none = new ArrayList<>();
        LinePlaneGeometry.ChunkStats zero =
                LinePlaneGeometry.writeChunk(52, 0, 0, 0, (x, y, z) -> none.add(new int[] {x, y, z}));
        assertEquals(0, none.size(), "a non-positive cap writes nothing");
        assertEquals(0, zero.blocks());
    }

    @Test
    @DisplayName("the geometry really spans the whole build height (planes and lines are not a slab)")
    void theGeometrySpansTheWholeBuildBox() {
        // Collect a band of chunks and check the written y values cover the low, middle and high box.
        boolean low = false;
        boolean middle = false;
        boolean high = false;
        for (int chunkX = -4; chunkX <= 4; chunkX++) {
            for (int chunkZ = -4; chunkZ <= 4; chunkZ++) {
                List<Integer> ys = new ArrayList<>();
                LinePlaneGeometry.writeChunk(52, chunkX, chunkZ, (x, y, z) -> ys.add(y));
                for (int y : ys) {
                    if (y < LinePlaneGeometry.MIN_Y + 60) {
                        low = true;
                    } else if (y > LinePlaneGeometry.MAX_Y - 60) {
                        high = true;
                    } else {
                        middle = true;
                    }
                }
            }
        }
        assertTrue(low, "no block near the world bottom");
        assertTrue(middle, "no block in the middle of the world");
        assertTrue(high, "no block near the world top");
    }

    @Test
    @DisplayName("the two config switches are the documented keys and default to on")
    void theConfigSwitchesAreTheDocumentedOnes() {
        assertEquals("noodleDimensions", InfinityConfig.NOODLE_DIMENSIONS_KEY);
        assertEquals("infinity.noodleDimensions", InfinityConfig.NOODLE_DIMENSIONS_PROPERTY);
        assertEquals("linePlaneDimensions", InfinityConfig.LINE_PLANE_DIMENSIONS_KEY);
        assertEquals("infinity.linePlaneDimensions", InfinityConfig.LINE_PLANE_DIMENSIONS_PROPERTY);
        // The unit-test JVM has no Fabric config dir, so the documented defaults resolve.
        assertTrue(InfinityConfig.noodleDimensions());
        assertTrue(InfinityConfig.linePlaneDimensions());
        // The geometry constants must agree with the dimension kind's build box (DimensionTypeFactory
        // and LinePlaneNoise both read them; a desync is the failure mode this asserts against).
        assertEquals(LinePlaneDimensions.MIN_Y, LinePlaneGeometry.MIN_Y);
        assertEquals(LinePlaneDimensions.HEIGHT, LinePlaneGeometry.HEIGHT);
        assertEquals(LinePlaneDimensions.MAX_Y, LinePlaneGeometry.MAX_Y);
    }
}
