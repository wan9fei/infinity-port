package net.jhjack.infinity.portal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.jhjack.infinity.core.DimHash;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the M3 portal conversion: page joining, the axis-aware flood fill search
 * and the 512-block cap. Deliberately touches no Minecraft registry or level, so it runs on a bare
 * JVM like the other unit tests.
 */
class PortalLogicTest {

    // -----------------------------------------------------------------------------------
    // Book text
    // -----------------------------------------------------------------------------------

    @Test
    void pagesAreJoinedWithNewlines() {
        assertEquals("line one\nline two",
                PortalLogic.joinPageTexts(List.of("line one", "line two")));
    }

    @Test
    void emptyPageListIsEmpty() {
        assertEquals("", PortalLogic.joinPageTexts(List.of()));
        assertEquals("", PortalLogic.joinPageTexts(null));
    }

    @Test
    void singleEmptyPageIsEmpty() {
        assertEquals("", PortalLogic.joinPageTexts(List.of("")));
    }

    @Test
    void twoBlankPagesStillProduceText() {
        // Collectors.joining("\n") over ["", ""] is "\n": non-empty, so the original converts.
        assertEquals("\n", PortalLogic.joinPageTexts(List.of("", "")));
        assertEquals(2, PortalLogic.joinPageTexts(List.of("", "", "")).length());
    }

    @Test
    void acceptanceTextHashesToTheDocumentedId() {
        assertEquals(1603202742, DimHash.hash("the hollow mountain"));
        assertEquals(1603202742, DimHash.hash(PortalLogic.joinPageTexts(
                List.of("the hollow mountain"))));
    }

    // -----------------------------------------------------------------------------------
    // Flood-fill search
    // -----------------------------------------------------------------------------------

    /** Full 3x3 square in the X/Y plane plus a reachable +X extension. */
    private static boolean inXPlane(int[] offset) {
        return Math.abs(offset[0]) <= 1 && Math.abs(offset[1]) <= 1 && offset[2] == 0
                || offset[0] == 2 && offset[1] == 0 && offset[2] == 0;
    }

    @Test
    void xAxisPlaneUsesXAndYNeighboursOnly() {
        List<int[]> plane = PortalLogic.collectPlane(512, true, PortalLogicTest::inXPlane);
        assertEquals(10, plane.size());
        assertEquals(0, countZOffsets(plane), "an axis=x portal plane must not step along Z");
        assertTrue(plane.stream().anyMatch(o -> Arrays.equals(o, new int[] {2, 0, 0})),
                "the +X extension is reachable inside the plane");
    }

    @Test
    void zAxisPlaneUsesZAndYNeighboursOnly() {
        Predicate<int[]> inZPlane = offset -> {
            // Returning false for any X step also proves the search never queries one.
            if (offset[0] != 0) {
                throw new AssertionError("axis=z search queried an X neighbour: "
                        + Arrays.toString(offset));
            }
            return Math.abs(offset[2]) <= 1 && Math.abs(offset[1]) <= 1;
        };
        List<int[]> plane = PortalLogic.collectPlane(512, false, inZPlane);
        assertEquals(9, plane.size());
        assertTrue(plane.stream().allMatch(o -> o[0] == 0), "no X offsets in an axis=z plane");
        assertTrue(plane.stream().anyMatch(o -> Arrays.equals(o, new int[] {0, 1, 0})));
        assertEquals(0, plane.stream().filter(o -> o[0] != 0).count());
    }

    @Test
    void floodFillStopsAtTheBlockCap() {
        Predicate<int[]> everything = offset ->
                Math.abs(offset[0]) <= 20 && Math.abs(offset[1]) <= 20 && offset[2] == 0;
        List<int[]> plane = PortalLogic.collectPlane(PortalLogic.MAX_PORTAL_BLOCKS, true, everything);
        assertEquals(PortalLogic.MAX_PORTAL_BLOCKS, plane.size());
        assertEquals(512, PortalLogic.MAX_PORTAL_BLOCKS);

        assertEquals(10, PortalLogic.collectPlane(10, true, everything).size());
    }

    @Test
    void missingOriginProducesNoBlocks() {
        assertTrue(PortalLogic.collectPlane(512, true, offset -> false).isEmpty());
        assertTrue(PortalLogic.collectPlane(0, true, offset -> true).isEmpty());
    }

    @Test
    void planeSearchVisitsEachCellOnce() {
        Predicate<int[]> everything = offset ->
                Math.abs(offset[0]) <= 3 && Math.abs(offset[1]) <= 3 && offset[2] == 0;
        List<int[]> plane = PortalLogic.collectPlane(512, true, everything);
        Set<String> unique = plane.stream()
                .map(o -> o[0] + "," + o[1] + "," + o[2])
                .collect(Collectors.toSet());
        assertEquals(49, plane.size());
        assertEquals(plane.size(), unique.size());
        assertTrue(Arrays.equals(plane.get(0), new int[] {0, 0, 0}), "origin is visited first");
    }

    private static long countZOffsets(List<int[]> offsets) {
        return offsets.stream().filter(o -> o[2] != 0).count();
    }
}
