package net.jhjack.infinity.portal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.BlockUtil;
import org.junit.jupiter.api.Test;

/**
 * Geometry of {@link ArrivalPortal}'s "stand in front of the portal" rule.
 *
 * <p>{@link ArrivalPortal#standInFront} needs a {@code ServerLevel} (it reads the portal's
 * {@code HORIZONTAL_AXIS} and checks the two blocks at the feet), so the ordering that decides
 * <i>which</i> of the four possible spots is used was extracted into the pure
 * {@link ArrivalPortal#frontCandidates}. These tests pin that order down: the positive perpendicular
 * side first, both portal columns on each side, and the portal's own corner only as the last resort
 * (which is what {@code standInFront} returns when none of the candidates is standable).
 */
class ArrivalPortalTest {

    /** A portal plane whose {@code minCorner} is the origin of the frame, at y=70. */
    private static final BlockUtil.FoundRectangle RECTANGLE =
            new BlockUtil.FoundRectangle(new BlockPos(0, 70, 0), 2, 3);

    @Test
    void theSearchRadiiAreVanillas() {
        assertEquals(16, ArrivalPortal.SEARCH_RADIUS,
                "PortalForcer#createPortal spirals 16 blocks around the anchor");
        assertEquals(128, ArrivalPortal.REUSE_RADIUS,
                "findClosestPortalPosition(pos, isNether=false) searches 128 blocks, like 1.16's findPortal");
    }

    @Test
    void anXPlaneIsEnteredFromTheZSide() {
        // An x-axis portal spans x = 0..1, so the player stands at z = -1 or z = +1.
        List<BlockPos> candidates = ArrivalPortal.frontCandidates(RECTANGLE, Direction.Axis.X);
        assertEquals(List.of(
                new BlockPos(0, 70, 1),
                new BlockPos(1, 70, 1),
                new BlockPos(0, 70, -1),
                new BlockPos(1, 70, -1)), candidates);
    }

    @Test
    void aZPlaneIsEnteredFromTheXSide() {
        // A z-axis portal spans z = 0..1, so the player stands at x = -1 or x = +1.
        List<BlockPos> candidates = ArrivalPortal.frontCandidates(RECTANGLE, Direction.Axis.Z);
        assertEquals(List.of(
                new BlockPos(1, 70, 0),
                new BlockPos(1, 70, 1),
                new BlockPos(-1, 70, 0),
                new BlockPos(-1, 70, 1)), candidates);
    }

    @Test
    void aVerticalOrMissingAxisFallsBackToTheXPlane() {
        // A portal can never be vertical; Direction.Axis.Y must not produce a nonsense candidate set.
        assertEquals(ArrivalPortal.frontCandidates(RECTANGLE, Direction.Axis.X),
                ArrivalPortal.frontCandidates(RECTANGLE, Direction.Axis.Y));
    }

    @Test
    void theCandidatesFollowTheRectangleCorner() {
        BlockUtil.FoundRectangle shifted = new BlockUtil.FoundRectangle(new BlockPos(-5, 40, -9), 2, 3);
        List<BlockPos> candidates = ArrivalPortal.frontCandidates(shifted, Direction.Axis.X);
        assertEquals(new BlockPos(-5, 40, -8), candidates.get(0));
        assertEquals(new BlockPos(-4, 40, -8), candidates.get(1));
        assertEquals(new BlockPos(-5, 40, -10), candidates.get(2));
        assertEquals(new BlockPos(-4, 40, -10), candidates.get(3));
    }

    @Test
    void noCandidateIsInsideThePortalPlane() {
        for (Direction.Axis axis : new Direction.Axis[] {Direction.Axis.X, Direction.Axis.Z}) {
            for (BlockPos candidate : ArrivalPortal.frontCandidates(RECTANGLE, axis)) {
                assertFalse(candidate.equals(RECTANGLE.minCorner),
                        "standing inside the portal would teleport the player again (" + axis + ")");
                assertTrue(candidate.distSqr(RECTANGLE.minCorner) <= 2,
                        "every candidate is one block in front of the frame (" + axis + ")");
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Ranking of the arrival candidates (the "do not always land at the top" rule)
    // ---------------------------------------------------------------------------------------

    /** A candidate at {@code y} with the given frame fit and horizontal distance². */
    private static ArrivalPortal.Spot spot(int y, int delta, int frameLevel, int distanceSq) {
        return new ArrivalPortal.Spot(new BlockPos(0, y, 0), delta, frameLevel, distanceSq);
    }

    @Test
    void theSpotNearestTheTargetHeightWinsOverABetterFrame() {
        // The whole point of the change: a standable spot at the drawn target height must win over a
        // perfect frame 20 blocks away, otherwise a caves dimension collapses back onto the first
        // floor under the roof.
        ArrivalPortal.Spot atTarget = spot(100, 0, 0, 400);
        ArrivalPortal.Spot farFrame = spot(120, 20, 2, 1);
        assertTrue(ArrivalPortal.compareSpots(atTarget, farFrame) < 0);
        assertTrue(ArrivalPortal.compareSpots(farFrame, atTarget) > 0);
    }

    @Test
    void theFrameFitIsOnlyTheTieBreakAfterTheHeightDeviation() {
        ArrivalPortal.Spot full = spot(100, 4, 2, 900);
        ArrivalPortal.Spot partial = spot(100, 4, 1, 1);
        ArrivalPortal.Spot interior = spot(100, 4, 0, 1);
        assertTrue(ArrivalPortal.compareSpots(full, partial) < 0, "full beats partial");
        assertTrue(ArrivalPortal.compareSpots(partial, interior) < 0, "partial beats interior");
        // ... but a smaller deviation beats every frame level.
        ArrivalPortal.Spot closer = spot(99, 3, 0, 900);
        assertTrue(ArrivalPortal.compareSpots(closer, full) < 0);
    }

    @Test
    void theHorizontalDistanceIsTheLastTieBreak() {
        ArrivalPortal.Spot near = spot(100, 5, 1, 4);
        ArrivalPortal.Spot far = spot(100, 5, 1, 25);
        assertTrue(ArrivalPortal.compareSpots(near, far) < 0);
        assertEquals(0, ArrivalPortal.compareSpots(near, spot(100, 5, 1, 4)),
                "identical candidates compare equal");
    }

    @Test
    void theBestOfAWindowIsTheOneClosestToTheTarget() {
        java.util.List<ArrivalPortal.Spot> spots = new java.util.ArrayList<>(java.util.List.of(
                spot(240, 41, 2, 1),
                spot(120, 20, 0, 9),
                spot(101, 1, 0, 100),
                spot(140, 40, 2, 1),
                spot(139, 40, 0, 1)));
        spots.sort(ArrivalPortal::compareSpots);
        assertEquals(101, spots.get(0).pos().getY());
        assertEquals(120, spots.get(1).pos().getY());
        assertEquals(140, spots.get(2).pos().getY(), "equal deviation: the better frame wins");
        assertEquals(139, spots.get(3).pos().getY());
        assertEquals(240, spots.get(4).pos().getY());
    }
}
