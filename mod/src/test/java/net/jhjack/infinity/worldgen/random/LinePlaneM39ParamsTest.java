package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.jhjack.infinity.worldgen.ArrivalHeight;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * M39 geometry tests: the two user rules ("no infinitely extending horizontal planes, no y=0/horizontal
 * lines"), the density increase, determinism, the budget and the arrival pad.
 *
 * <p>Everything is a bare-JVM test: {@link LinePlaneGeometry}, {@link LinePlaneParams},
 * {@link LinePlaneTuning} and {@link ArrivalHeight} deliberately import no Minecraft type. The
 * pre-M39 geometry is pinned as {@link LinePlaneParams#legacy()} so the "before/after" density
 * comparison is exact and does not depend on the developer's config file.
 */
class LinePlaneM39ParamsTest {

    /** The M39 default geometry (no horizontal sheet/line, denser planes). */
    private static final LinePlaneParams M39 = LinePlaneParams.m39Defaults();

    /** The pre-M39 geometry, bit for bit (used only for the before/after comparison). */
    private static final LinePlaneParams LEGACY = LinePlaneParams.legacy();

    /** The overworld box every random dimension uses. */
    private static final int MIN_Y = LinePlaneDimensions.MIN_Y;

    private static final int MAX_Y = LinePlaneDimensions.MAX_Y;

    @BeforeEach
    void dropTuningOverrides() {
        // Another test class may have pinned a M39 key; the geometry tests must see real defaults.
        TuningSupport.clearOverrides();
    }

    /** A deterministic sample of line/plane ids large enough for statistical assertions. */
    private static List<Integer> sampleIds(int max) {
        List<Integer> ids = new ArrayList<>(LinePlaneDimensions.ids(0, 4000));
        return ids.size() <= max ? ids : ids.subList(0, max);
    }

    // ---------------------------------------------------------------------------------------
    // The two user rules
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("M39 defaults never generate a horizontal plane family (no infinite floor/ceiling)")
    void noHorizontalPlaneFamilyInTheM39Defaults() {
        List<Integer> ids = sampleIds(40);
        assertTrue(ids.size() >= 20, "the sample must span many line/plane ids, was " + ids.size());
        for (int id : ids) {
            for (LinePlaneGeometry.Family family : LinePlaneGeometry.families(id, M39)) {
                if (!family.isPlane()) {
                    continue;
                }
                assertFalse(family.isHorizontalPlane(),
                        "id " + id + " generated the horizontal floor family: " + family);
                assertTrue(Math.abs(family.y()) >= M39.minPlaneNy() - 1.0E-9D,
                        "id " + id + " plane normal is too flat: " + family);
                assertTrue(Math.abs(family.x()) > 1.0E-9D || Math.abs(family.z()) > 1.0E-9D,
                        "id " + id + " plane normal has no horizontal component (a horizontal "
                                + "plane): " + family);
            }
        }
        // And the switch itself really is off by default.
        assertFalse(LinePlaneTuning.params().horizontalPlanes(),
                "linePlane.horizontalPlanes must default to false");
        assertFalse(LinePlaneTuning.params().hasHorizontalPlanes());
    }

    @Test
    @DisplayName("M39 defaults never generate a horizontal line (no infinitely extending y=0 line)")
    void noHorizontalLineInTheM39Defaults() {
        List<Integer> ids = sampleIds(40);
        assertTrue(ids.size() >= 20, "the sample must span many line/plane ids, was " + ids.size());
        double minimum = 1.0D;
        for (int id : ids) {
            for (LinePlaneGeometry.Family family : LinePlaneGeometry.families(id, M39)) {
                if (!family.isLine()) {
                    continue;
                }
                minimum = Math.min(minimum, Math.abs(family.y()));
                assertFalse(family.isHorizontalLine(),
                        "id " + id + " generated the horizontal line family: " + family);
                assertTrue(Math.abs(family.y()) >= M39.lineMinDy() - 1.0E-6D,
                        "id " + id + " line direction is too horizontal (" + family.y() + "): "
                                + family);
            }
        }
        assertTrue(minimum >= M39.lineMinDy() - 1.0E-6D, "observed min |dy| " + minimum);
        assertTrue(minimum < 0.5D, "the rule must not distort every line direction: " + minimum);
        assertFalse(LinePlaneTuning.params().horizontalLines(),
                "linePlane.horizontalLines must default to false");
        assertEquals(0.05D, LinePlaneTuning.params().lineMinDy(), 1.0E-9D);
    }

    @Test
    @DisplayName("horizontalPlanes=true restores the M37 infinite floor family (family 0)")
    void horizontalPlanesOptInRestoresTheM37FloorFamily() {
        LinePlaneParams optedIn = new LinePlaneParams(
                M39.familiesMin(), M39.familiesMax(), M39.planeFamiliesMin(),
                M39.planeFamiliesMax(), true, M39.horizontalLines(), M39.lineMinDy(),
                M39.floorSpacingMin(), M39.floorSpacingMax(),
                M39.planeSpacingMin(), M39.planeSpacingMax(),
                M39.lineSpacingMin(), M39.lineSpacingMax(),
                M39.planeThicknessMin(), M39.planeThicknessMax(), M39.minPlaneNy(),
                M39.lineRadiusMinFactor(), M39.lineRadiusMaxFactor(),
                M39.lineRadiusSmall(), M39.lineRadiusLarge(), M39.lineRadiusLargeChance(),
                M39.blocksPerChunk());
        for (int id : sampleIds(16)) {
            List<LinePlaneGeometry.Family> families = LinePlaneGeometry.families(id, optedIn);
            assertFalse(families.isEmpty());
            LinePlaneGeometry.Family family0 = families.get(0);
            assertTrue(family0.isPlane());
            assertTrue(family0.isHorizontalPlane(),
                    "id " + id + ": family 0 must be the horizontal floor family when opted in: "
                            + family0);
            assertEquals(1.0D, family0.y(), "a horizontal plane has the normal (0,1,0)");
            assertTrue(family0.spacing() >= optedIn.floorSpacingMin()
                            && family0.spacing() <= optedIn.floorSpacingMax(),
                    "the floor family must use the floorSpacing band: " + family0);
        }
    }

    @Test
    @DisplayName("horizontalLines=true restores the uniform-sphere directions (horizontal lines may occur)")
    void horizontalLinesOptInRestoresTheUniformSphereDirections() {
        // The pre-M39 directions are a uniform sphere, so ~2 % of the line families are flatter
        // than |dy| = 0.02. This proves the M39 default actually filters something.
        boolean legacyHasFlatLine = false;
        boolean m39HasFlatLine = false;
        for (int id : sampleIds(40)) {
            for (LinePlaneGeometry.Family family : LinePlaneGeometry.families(id, LEGACY)) {
                if (family.isLine() && Math.abs(family.y()) < 0.02D) {
                    legacyHasFlatLine = true;
                }
            }
            for (LinePlaneGeometry.Family family : LinePlaneGeometry.families(id, M39)) {
                if (family.isLine() && Math.abs(family.y()) < M39.lineMinDy() - 1.0E-6D) {
                    m39HasFlatLine = true;
                }
            }
        }
        assertTrue(legacyHasFlatLine,
                "the pre-M39 uniform-sphere directions must be able to produce a near-horizontal "
                        + "line, otherwise the M39 rule would be untestable");
        assertFalse(m39HasFlatLine,
                "the M39 defaults must never produce a horizontal line");
    }

    // ---------------------------------------------------------------------------------------
    // Density (user request: "increase the density of plane generation")
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("M39 defaults are measurably denser than the pre-M39 geometry (blocks/chunk)")
    void newDefaultsAreDenserThanThePreM39Geometry() {
        List<Integer> ids = sampleIds(16);
        double legacy = averageBlocks(ids, LEGACY);
        double m39 = averageBlocks(ids, M39);
        assertTrue(legacy > 1000.0D, "the baseline must be a real geometry, was " + legacy);
        assertTrue(m39 > legacy * 1.15D,
                "M39 defaults must be at least 15 % denser per chunk: legacy=" + legacy
                        + " m39=" + m39);
        assertTrue(m39 <= M39.blocksPerChunk(),
                "the per-chunk budget must bound the average: " + m39);
    }

    @Test
    @DisplayName("M39 doubles the number of plane surfaces crossing a vertical column")
    void planeLayerDensityIsRoughlyDoubled() {
        List<Integer> ids = sampleIds(16);
        double legacyLayers = averagePlaneLayers(ids, LEGACY);
        double m39Layers = averagePlaneLayers(ids, M39);
        assertTrue(legacyLayers > 2.0D, "baseline layers: " + legacyLayers);
        assertTrue(m39Layers >= legacyLayers * 1.7D,
                "the M39 default must at least 1.7x the plane layers: legacy=" + legacyLayers
                        + " m39=" + m39Layers);
        // The removal of the horizontal sheet does not mean "fewer planes": the tilted families
        // alone must beat the whole pre-M39 plane count.
        assertTrue(m39Layers > legacyLayers,
                "removing the floor family must not lower the plane density: " + m39Layers);
    }

    @Test
    @DisplayName("the density increase stays inside the per-chunk budget (deterministic truncation)")
    void densityStaysInsideTheBudget() {
        List<Integer> ids = sampleIds(16);
        int chunks = 0;
        int truncated = 0;
        for (int id : ids) {
            for (int chunkX = 0; chunkX < 4; chunkX++) {
                for (int chunkZ = 0; chunkZ < 4; chunkZ++) {
                    LinePlaneGeometry.ChunkStats stats = LinePlaneGeometry.writeChunk(
                            id, chunkX, chunkZ, M39, M39.blocksPerChunk(),
                            (familyIndex, objectKey, x, y, z) -> { });
                    chunks++;
                    assertTrue(stats.blocks() <= M39.blocksPerChunk(),
                            "chunk " + chunkX + "/" + chunkZ + " wrote " + stats.blocks());
                    if (stats.truncated()) {
                        truncated++;
                    }
                }
            }
        }
        assertTrue(truncated <= chunks / 4,
                "too many chunks truncate (" + truncated + "/" + chunks
                        + "); the defaults would lose too much of the tail families");
    }

    // ---------------------------------------------------------------------------------------
    // Determinism and params contract
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("writeChunk is a pure function of (id, chunk, params) and different ids differ")
    void writeChunkIsDeterministic() {
        int id = 52;
        LinePlaneParams params = M39;
        List<long[]> first = new ArrayList<>();
        List<long[]> second = new ArrayList<>();
        LinePlaneGeometry.writeChunk(id, 3, -2, params, params.blocksPerChunk(),
                (familyIndex, objectKey, x, y, z) -> first.add(new long[] {familyIndex, objectKey, x, y, z}));
        LinePlaneGeometry.writeChunk(id, 3, -2, params, params.blocksPerChunk(),
                (familyIndex, objectKey, x, y, z) -> second.add(new long[] {familyIndex, objectKey, x, y, z}));
        assertEquals(first.size(), second.size());
        for (int i = 0; i < first.size(); i++) {
            for (int field = 0; field < 5; field++) {
                assertEquals(first.get(i)[field], second.get(i)[field],
                        "block " + i + " field " + field);
            }
        }
        // The family/object identity handed to the material selector is part of the contract.
        assertTrue(first.stream().anyMatch(row -> row[0] >= 0));
        assertTrue(first.stream().anyMatch(row -> row[1] != 0));

        // Two different ids do not produce the same geometry.
        Set<String> signatures = new HashSet<>();
        for (int candidate : new int[] {52, 203, 229, 260}) {
            List<long[]> blocks = new ArrayList<>();
            LinePlaneGeometry.writeChunk(candidate, 3, -2, params, params.blocksPerChunk(),
                    (familyIndex, objectKey, x, y, z) -> blocks.add(new long[] {x, y, z}));
            signatures.add(LinePlaneGeometry.describe(candidate, params) + ":" + blocks.size());
        }
        assertTrue(signatures.size() >= 3, "ids produced only " + signatures.size()
                + " distinct descriptions");
    }

    @Test
    @DisplayName("the family table obeys the configured bands and the params clamp malformed values")
    void familyTableObeysTheConfiguredBands() {
        for (int id : sampleIds(16)) {
            List<LinePlaneGeometry.Family> families = LinePlaneGeometry.families(id, M39);
            assertTrue(families.size() >= M39.familiesMin() && families.size() <= M39.familiesMax(),
                    "id " + id + " families=" + families.size());
            int planes = 0;
            for (LinePlaneGeometry.Family family : families) {
                if (family.isPlane()) {
                    planes++;
                }
            }
            assertTrue(planes >= M39.planeFamiliesMin() && planes <= M39.planeFamiliesMax(),
                    "id " + id + " planes=" + planes);
            assertTrue(families.size() - planes >= 1, "id " + id + " must still contain lines");
        }
        // A malformed parameter record must be repaired, not produce a degenerate geometry
        // ("min" wins over "max", zero spacings/thickness/radius fall back to their legal floors).
        LinePlaneParams broken = new LinePlaneParams(
                24, 8, 6, 3, false, false, 0.0D,
                0, 0, 0, 0, 0, 0,
                0, 0,
                0.0D, 0.0D, 0.0D, -1.0D, -1.0D, 2.0D,
                0);
        assertEquals(24, broken.familiesMin());
        assertEquals(24, broken.familiesMax());
        assertEquals(6, broken.planeFamiliesMin());
        assertEquals(6, broken.planeFamiliesMax());
        assertEquals(LinePlaneParams.MIN_LINE_DY_FLOOR, broken.lineMinDy(), 1.0E-12D);
        assertEquals(LinePlaneParams.MIN_PLANE_NY_FLOOR, broken.minPlaneNy(), 1.0E-12D);
        assertTrue(broken.lineRadiusMinFactor() > 0.0D);
        assertTrue(broken.lineRadiusMaxFactor() >= broken.lineRadiusMinFactor());
        assertEquals(1, broken.planeThicknessMin());
        assertEquals(1, broken.blocksPerChunk());
    }

    @Test
    @DisplayName("the per-chunk cap is a hard limit and truncation is reported, never exceeded")
    void theBudgetIsAHardLimit() {
        List<long[]> written = new ArrayList<>();
        LinePlaneGeometry.ChunkStats stats = LinePlaneGeometry.writeChunk(
                52, 0, 0, M39, 5, (familyIndex, objectKey, x, y, z) -> written.add(new long[] {x, y, z}));
        assertEquals(5, written.size());
        assertTrue(stats.truncated());
        assertEquals(5, stats.blocks());
        LinePlaneGeometry.ChunkStats zero = LinePlaneGeometry.writeChunk(
                52, 0, 0, M39, 0, (familyIndex, objectKey, x, y, z) -> { });
        assertEquals(0, zero.blocks());
        assertTrue(zero.truncated());
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("describe() reports the M39 rules, the parameters and an average blocks/chunk")
    void describeReportsTheM39Rules() {
        String text = LinePlaneGeometry.describe(52);
        assertTrue(text.contains("preset=lineplane"), text);
        assertTrue(text.contains("horizontalPlaneFamily=false"), text);
        assertTrue(text.contains("horizontalLineFamily=false"), text);
        assertTrue(text.contains("blocksPerChunk=" + M39.blocksPerChunk()), text);
        assertTrue(text.contains("avgBlocksPerChunk="), text);
        assertNotEquals(LinePlaneGeometry.describe(52), LinePlaneGeometry.describe(203));
        String tuning = LinePlaneTuning.describe();
        assertTrue(tuning.contains("horizontalPlanes=false"), tuning);
        assertTrue(tuning.contains("horizontalLines=false"), tuning);
        assertTrue(tuning.contains("materialMode=perFamily"), tuning);
    }

    // ---------------------------------------------------------------------------------------
    // Arrival pad
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the line/plane arrival pad y is deterministic, inside the box and follows the band")
    void arrivalPadYIsDeterministicAndInsideTheBuildBox() {
        ArrivalHeight.Band band = ArrivalHeight.band(ArrivalHeight.Kind.LINE_PLANE, MIN_Y,
                MAX_Y, MAX_Y - 2, MIN_Y, MIN_Y);
        for (int id : sampleIds(16)) {
            int padY = ArrivalHeight.linePlanePadY(id, MIN_Y, MAX_Y);
            assertEquals(padY, ArrivalHeight.linePlanePadY(id, MIN_Y, MAX_Y),
                    "id " + id + " pad y must be deterministic");
            assertEquals(ArrivalHeight.targetY(id, band), padY,
                    "id " + id + " pad y must be the line/plane arrival target");
            assertTrue(padY >= MIN_Y + 2 && padY <= MAX_Y - 3,
                    "id " + id + " pad y " + padY + " must leave room for the pad and the player");
            assertTrue(padY >= band.low() && padY <= band.high(), "id " + id + " pad y outside band");
        }
        // Different ids spread over the whole band instead of clustering (the same id-draw as
        // the arrival height, so the pad is exactly where the arrival search aims).
        Set<Integer> ys = new HashSet<>();
        for (int id : sampleIds(16)) {
            ys.add(ArrivalHeight.linePlanePadY(id, MIN_Y, MAX_Y));
        }
        assertTrue(ys.size() >= 8, "16 ids produced only " + ys.size() + " distinct pad heights");
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /** Average blocks per chunk of a sample of ids over a 4x4 chunk square (deterministic). */
    private static double averageBlocks(List<Integer> ids, LinePlaneParams params) {
        double total = 0.0D;
        for (int id : ids) {
            total += LinePlaneGeometry.averageBlocksPerChunk(id, params, 4);
        }
        return ids.isEmpty() ? 0.0D : total / ids.size();
    }

    /** Average number of plane surfaces crossing a 384-block vertical column. */
    private static double averagePlaneLayers(List<Integer> ids, LinePlaneParams params) {
        double layers = 0.0D;
        for (int id : ids) {
            for (LinePlaneGeometry.Family family : LinePlaneGeometry.families(id, params)) {
                if (family.isPlane()) {
                    layers += LinePlaneGeometry.HEIGHT / family.spacing();
                }
            }
        }
        return ids.isEmpty() ? 0.0D : layers / ids.size();
    }
}
