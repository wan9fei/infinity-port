package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.jhjack.infinity.worldgen.ArrivalHeight.Band;
import net.jhjack.infinity.worldgen.ArrivalHeight.Kind;
import org.junit.jupiter.api.Test;

/**
 * The arrival-height arithmetic of {@link ArrivalHeight}: the per-preset bands and the deterministic
 * per-dimension draw.
 *
 * <p>The user-visible bug behind this class: a nether-like ({@code CAVES}) dimension always arrived
 * on the <b>first floor under its roof</b> (measured y=230 with the roof at 252, y=126 with the roof
 * at 188), i.e. at the very top of the cave volume, so entering it meant digging down. The band must
 * therefore never include the roof, and the draw must spread over the band instead of collapsing to
 * one end.
 */
class ArrivalHeightTest {

    /** The overworld-shaped build height every random dimension uses. */
    private static final int MIN_Y = -64;

    private static final int MAX_Y = 319;

    /** Top of a caves dimension's lava sea ({@code SpawnSearchMath.LAVA_SEA_TOP}). */
    private static final int LAVA_TOP = SpawnSearchMath.LAVA_SEA_TOP;

    // ---------------------------------------------------------------------------------------
    // Bands
    // ---------------------------------------------------------------------------------------

    @Test
    void theCavesBandNeverReachesTheRoofAndNeverDipsIntoTheLavaSea() {
        // The nether preset: the roof gate starts at 128, so the highest scan y is 124.
        Band band = ArrivalHeight.band(Kind.CAVES, MIN_Y, MAX_Y, 124, LAVA_TOP, 0);
        assertEquals(LAVA_TOP + ArrivalHeight.LAVA_CLEARANCE, band.low(),
                "the lowest target must stay clear of the lava sea");
        assertEquals(124 - ArrivalHeight.ROOF_CLEARANCE, band.high(),
                "the highest target must stay clear of the roof");
        assertTrue(band.high() < 124, "the band must not include the roof itself");
        assertTrue(band.low() < 124 - 60, "the band must reach deep into the cave volume");

        // A dimension whose roof is at 252 (measured dim_8): the old search always answered 230.
        Band high = ArrivalHeight.band(Kind.CAVES, MIN_Y, MAX_Y, 252, LAVA_TOP, 0);
        assertEquals(39, high.low());
        assertEquals(242, high.high());
        assertTrue(high.high() > 230, "the band must reach below the old first-floor answer");
    }

    @Test
    void aCavesBandUnderTheLavaSeaCollapsesToOneUsableHeight() {
        // A roof below the lava sea is degenerate: the band must not invert.
        Band band = ArrivalHeight.band(Kind.CAVES, MIN_Y, MAX_Y, 40, LAVA_TOP, 0);
        assertEquals(band.low(), band.high());
        assertEquals(LAVA_TOP + ArrivalHeight.LAVA_CLEARANCE, band.low());
    }

    @Test
    void floatingNoodleAndVoidUseTheWholeBuildHeight() {
        for (Kind kind : new Kind[] {Kind.FLOATING, Kind.NOODLE, Kind.VOID}) {
            Band band = ArrivalHeight.band(kind, 0, 255, 0, LAVA_TOP, 0);
            assertEquals(0 + ArrivalHeight.EDGE_MARGIN, band.low(), kind + " low");
            assertEquals(255 - ArrivalHeight.EDGE_MARGIN, band.high(), kind + " high");
            Band overworld = ArrivalHeight.band(kind, MIN_Y, MAX_Y, 0, LAVA_TOP, 0);
            assertEquals(MIN_Y + ArrivalHeight.EDGE_MARGIN, overworld.low(), kind + " low");
            assertEquals(MAX_Y - ArrivalHeight.EDGE_MARGIN, overworld.high(), kind + " high");
        }
    }

    @Test
    void theSurfaceBandHugsTheTerrain() {
        Band band = ArrivalHeight.band(Kind.SURFACE, MIN_Y, MAX_Y, 124, LAVA_TOP, 70);
        assertEquals(70 - ArrivalHeight.SURFACE_BELOW, band.low());
        assertEquals(70 + ArrivalHeight.SURFACE_ABOVE, band.high());
        // A surface near the world top is clamped into the writable box.
        Band top = ArrivalHeight.band(Kind.SURFACE, MIN_Y, MAX_Y, 124, LAVA_TOP, MAX_Y);
        assertEquals(MAX_Y - 2, top.high());
        // A surface under the world bottom is clamped the same way.
        Band bottom = ArrivalHeight.band(Kind.SURFACE, MIN_Y, MAX_Y, 124, LAVA_TOP, MIN_Y - 50);
        assertEquals(MIN_Y + 2, bottom.low());
    }

    // ---------------------------------------------------------------------------------------
    // The per-dimension draw
    // ---------------------------------------------------------------------------------------

    @Test
    void everyDrawnTargetIsInsideItsBand() {
        Band[] bands = {
                ArrivalHeight.band(Kind.CAVES, MIN_Y, MAX_Y, 124, LAVA_TOP, 0),
                ArrivalHeight.band(Kind.CAVES, MIN_Y, MAX_Y, 252, LAVA_TOP, 0),
                ArrivalHeight.band(Kind.FLOATING, 0, 255, 0, LAVA_TOP, 0),
                ArrivalHeight.band(Kind.VOID, MIN_Y, MAX_Y, 0, LAVA_TOP, 0),
                ArrivalHeight.band(Kind.SURFACE, MIN_Y, MAX_Y, 124, LAVA_TOP, 70),
        };
        for (Band band : bands) {
            for (int id = 0; id < 2_000; id++) {
                int y = ArrivalHeight.targetY(id, band);
                assertTrue(y >= band.low() && y <= band.high(),
                        "id " + id + " drew " + y + " outside [" + band.low() + ", " + band.high() + "]");
            }
        }
    }

    @Test
    void theDrawIsStableForOneDimensionId() {
        Band band = ArrivalHeight.band(Kind.CAVES, MIN_Y, MAX_Y, 252, LAVA_TOP, 0);
        int first = ArrivalHeight.targetY(7, band);
        for (int repeat = 0; repeat < 10; repeat++) {
            assertEquals(first, ArrivalHeight.targetY(7, band),
                    "the arrival height must not change between calls");
        }
    }

    @Test
    void differentIdsDrawDifferentHeights() {
        Band band = ArrivalHeight.band(Kind.CAVES, MIN_Y, MAX_Y, 252, LAVA_TOP, 0);
        Set<Integer> drawn = new HashSet<>();
        for (int id = 0; id < 100; id++) {
            drawn.add(ArrivalHeight.targetY(id, band));
        }
        assertTrue(drawn.size() >= 20,
                "100 ids should spread over the band, got " + drawn.size() + " distinct heights");
    }

    @Test
    void aThousandIdsCoverTheBandAndAreNotPiledUpAtOneEnd() {
        Band band = ArrivalHeight.band(Kind.CAVES, MIN_Y, MAX_Y, 252, LAVA_TOP, 0);
        int span = band.span();
        Map<Integer, Integer> histogram = new HashMap<>();
        double sum = 0.0D;
        double sumSquares = 0.0D;
        int count = 1_000;
        for (int id = 0; id < count; id++) {
            int y = ArrivalHeight.targetY(id, band);
            histogram.merge(y, 1, Integer::sum);
            sum += y;
            sumSquares += (double) y * y;
        }
        double coverage = histogram.size() / (double) span;
        assertTrue(coverage >= 0.60D,
                "expected at least 60% of the band, got " + coverage + " (" + histogram.size() + "/" + span + ")");
        double mean = sum / count;
        double variance = sumSquares / count - mean * mean;
        double deviation = Math.sqrt(Math.max(0.0D, variance));
        assertTrue(deviation > span / 6.0D,
                "the draw is piled up: deviation " + deviation + " vs span/6 " + (span / 6.0D));
        // And it is not "all at the top" either: the lower half of the band must be well populated.
        int lowerHalf = 0;
        for (Map.Entry<Integer, Integer> entry : histogram.entrySet()) {
            if (entry.getKey() < band.low() + span / 2) {
                lowerHalf += entry.getValue();
            }
        }
        assertTrue(lowerHalf > count / 3, "the lower half of the band is under-used: " + lowerHalf);
    }

    @Test
    void twoDimensionsDoNotShareTheSameHeightByAccident() {
        Band band = ArrivalHeight.band(Kind.FLOATING, 0, 255, 0, LAVA_TOP, 0);
        assertNotEquals(ArrivalHeight.targetY(1, band), ArrivalHeight.targetY(2, band));
    }
}
