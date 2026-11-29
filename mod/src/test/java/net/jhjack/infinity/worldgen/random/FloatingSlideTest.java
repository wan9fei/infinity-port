package net.jhjack.infinity.worldgen.random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.core.DimensionSpec;
import net.jhjack.infinity.worldgen.BlendedTuning;
import org.junit.jupiter.api.Test;

/**
 * M39 floating-island slide maths (user item 4: let the island body reach below y=0).
 *
 * <p>Three invariants are pinned here, all on Minecraft-free arithmetic:
 *
 * <ol>
 *   <li><b>Top unchanged</b>: the re-based anchors resolve to the same <b>absolute</b> y the pre-M39
 *       presets used (sky 184/440, end 56/312), so raising the bottom ramp does not move the island
 *       tops;</li>
 *   <li><b>Bottom opened</b>: with {@code dropToMinY=true} and the default box (-64/384) the air ramp
 *       starts at minY+8 = -56 (above the -64..-60 bedrock floor) and full noise takes over at y=0, i.e.
 *       island bodies can appear at negative y;</li>
 *   <li><b>Old path identical</b>: {@code dropToMinY=false} keeps the pre-M39 values at every y
 *       (air below y=4, full noise above y=32), and every sampled value is finite (no NaN from
 *       zero-height gradients or custom boxes).</li>
 * </ol>
 */
class FloatingSlideTest {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    @Test
    void topAnchorsKeepThePreM39AbsoluteHeight() {
        for (BlendedTuning.Family family : new BlendedTuning.Family[] {
                BlendedTuning.Family.SKY, BlendedTuning.Family.END}) {
            BlendedTuning.Anchors anchors = BlendedTuning.floatingAnchors(family, MIN_Y, HEIGHT);
            int topAnchorAbs = MIN_Y + HEIGHT - anchors.topStartY();
            int topEndAbs = MIN_Y + HEIGHT - anchors.topEndY();
            int expectedStart = family == BlendedTuning.Family.SKY
                    ? BlendedTuning.SKY_TOP_ANCHOR_ABS : BlendedTuning.END_TOP_ANCHOR_ABS;
            int expectedEnd = family == BlendedTuning.Family.SKY
                    ? BlendedTuning.SKY_TOP_END_ABS : BlendedTuning.END_TOP_END_ABS;
            assertEquals(expectedStart, topAnchorAbs, "island top anchor moved for " + family);
            assertEquals(expectedEnd, topEndAbs, "island top end anchor moved for " + family);
        }
    }

    @Test
    void bottomRampSitsBelowTheWorldAndIslandsCanTouchMinY() {
        BlendedTuning.Anchors anchors =
                BlendedTuning.floatingAnchors(BlendedTuning.Family.SKY, MIN_Y, HEIGHT);
        // The air ramp is *below* the sampled box (-80..-64): at minY the noise already owns the
        // density, which is the only way an island body can exist at -64.
        assertEquals(MIN_Y - 16, MIN_Y + anchors.bottomStartY());
        assertEquals(MIN_Y, MIN_Y + anchors.bottomEndY());
        assertEquals(1.0F, bottomFactor(MIN_Y), 1e-6F,
                "the bottom target must not win at minY: island bodies have to be possible there");
        // The whole -64..-40 band is raw noise (no air attenuation anywhere in it).
        for (int y = MIN_Y; y <= -40; y++) {
            assertEquals(0.8F, BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, y, MIN_Y,
                    HEIGHT, 0.8F, true), "y=" + y + " must be raw noise, not the air target");
            assertEquals(-0.8F, BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, y, MIN_Y,
                    HEIGHT, -0.8F, true), "y=" + y + " must preserve negative (air) noise");
        }
        // A custom box shifts the ramp with minY: it is always minY-16..minY, never inside the box.
        for (int minY : new int[] {-256, -128, -64, -32, -16}) {
            for (int height : new int[] {256, 384, 512}) {
                BlendedTuning.Anchors custom =
                        BlendedTuning.floatingAnchors(BlendedTuning.Family.SKY, minY, height);
                assertEquals(minY - 16, minY + custom.bottomStartY(), "minY " + minY);
                assertEquals(minY, minY + custom.bottomEndY(), "minY " + minY);
            }
        }
        // And the surface-rule bedrock floor is skipped for exactly this branch.
        int floatingId = -1;
        int surfaceId = -1;
        for (int id = 0; id <= 400; id++) {
            DimensionSpec spec = DimensionSpec.from(id);
            if (floatingId < 0 && spec.generatorType() == DimensionSpec.GENERATOR_FLOATING
                    && !NoodleDimensions.isNoodle(spec) && !LinePlaneDimensions.isLinePlane(spec)) {
                floatingId = id;
            }
            if (surfaceId < 0 && spec.generatorType() == DimensionSpec.GENERATOR_SURFACE) {
                surfaceId = id;
            }
            if (floatingId >= 0 && surfaceId >= 0) {
                break;
            }
        }
        assertTrue(floatingId >= 0 && surfaceId >= 0, "sweep must contain both kinds");
        ResolvedPlan floating = ResolvedPlanResolver.legacy(DimensionSpec.from(floatingId));
        assertTrue(floating.dropToMinY(), "the M39 default floating plan drops");
        assertEquals(false, RandomWorldPlan.shouldPaintBedrockFloor(floating, true),
                "a dropping floating dimension must not paint the -64..-60 bedrock floor");
        assertEquals(true, RandomWorldPlan.shouldPaintBedrockFloor(floating, false),
                "non-floating kinds keep their floor");
        ResolvedPlan historical = ResolvedPlanResolver.legacyHistorical(DimensionSpec.from(floatingId));
        assertEquals(true, RandomWorldPlan.shouldPaintBedrockFloor(historical, true),
                "a pre-M39 floating plan keeps the floor and stays unchanged");
        ResolvedPlan surface = ResolvedPlanResolver.legacy(DimensionSpec.from(surfaceId));
        assertEquals(true, RandomWorldPlan.shouldPaintBedrockFloor(surface, false),
                "every other dimension keeps the pre-M39 bedrock floor");
    }

    /** The bottom slide factor at one y (pure mirror of the slide arithmetic). */
    private static float bottomFactor(int y) {
        BlendedTuning.Anchors anchors =
                BlendedTuning.floatingAnchors(BlendedTuning.Family.SKY, MIN_Y, HEIGHT);
        int from = MIN_Y + anchors.bottomStartY();
        int to = MIN_Y + anchors.bottomEndY();
        if (from == to) {
            return y < from ? 0.0F : 1.0F;
        }
        float t = (y - (float) from) / (to - (float) from);
        return Math.max(0.0F, Math.min(1.0F, t));
    }

    @Test
    void oldPathStillForcesAirBelowY4AndNoiseAboveY32() {
        // dropToMinY=false must reproduce the pre-M39 behaviour exactly: bottomTarget (-0.234375)
        // below y=4 and the raw noise from y=32 upward.
        assertEquals(BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, -60, MIN_Y, HEIGHT,
                        0.8F, false),
                BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, 0, MIN_Y, HEIGHT, 0.8F, false),
                "the pre-M39 sky graph ignores the box below its own y=4 anchor");
        assertEquals(-0.234375F,
                BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, 0, MIN_Y, HEIGHT, 0.8F, false),
                "air target below the bottom ramp");
        assertEquals(0.8F,
                BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, 100, MIN_Y, HEIGHT, 0.8F, false),
                "full noise above the bottom ramp and below the top ramp");
    }

    @Test
    void droppedPathHasIslandsAtMinYAndKeepsTheTop() {
        // At y=-40 and at the very bottom (y=-64) a positive noise value must NOT be forced to air,
        // which is exactly what the pre-M39 bottom ramp did.
        for (int y : new int[] {-64, -60, -48, -40}) {
            assertTrue(BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, y, MIN_Y, HEIGHT,
                    0.8F, true) > 0.0F,
                    "a positive noise value at y=" + y + " must survive (island body possible there)");
        }
        // Below the world bottom is outside the sampled box; the pure mirror still reports the air
        // target there, which documents where the ramp went.
        assertEquals(-0.234375F,
                BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, MIN_Y - 32, MIN_Y, HEIGHT,
                        0.8F, true),
                "the air ramp lives below minY");
        // At y=184 (where the top transition starts) both paths still pass the raw noise through; the
        // top target only wins from y=440 upward (outside the build box, exactly like pre-M39).
        assertEquals(0.8F,
                BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, 184, MIN_Y, HEIGHT, 0.8F, true));
        for (int y : new int[] {440, 460}) {
            assertEquals(-23.4375F,
                    BlendedTuning.slideValueAt(BlendedTuning.Family.SKY, y, MIN_Y, HEIGHT, 0.8F, true),
                    "the island top fade must stay anchored at its pre-M39 y, y=" + y);
        }
    }

    @Test
    void everyCustomBoxValueIsFinite() {
        for (int minY : new int[] {-512, -256, -128, -64, -32, -16, 0}) {
            for (int height : new int[] {128, 256, 384, 512, 1024}) {
                for (BlendedTuning.Family family : BlendedTuning.Family.values()) {
                    for (boolean drop : new boolean[] {true, false}) {
                        for (int y = minY - 32; y <= minY + height + 32; y += 16) {
                            float value = BlendedTuning.slideValueAt(family, y, minY, height, 0.75F, drop);
                            assertTrue(Float.isFinite(value),
                                    "non-finite slide value: family=" + family + " y=" + y
                                            + " box=(" + minY + "," + height + ") drop=" + drop);
                            assertTrue(value > -100.0F && value < 100.0F,
                                    "implausible slide value " + value);
                        }
                    }
                }
            }
        }
        // And the anchor arithmetic itself, including degenerate boxes, must never divide by zero.
        for (int minY : new int[] {-512, -64, -16, 0}) {
            for (int height : new int[] {128, 384}) {
                BlendedTuning.Anchors anchors =
                        BlendedTuning.floatingAnchors(BlendedTuning.Family.END, minY, height);
                assertFalse(anchors.bottomEndY() < anchors.bottomStartY(),
                        "bottom ramp must be ascending for minY=" + minY + " height=" + height);
            }
        }
    }

    @Test
    void defaultBoxAnchorsAreExactlyTheSnakeBoxAnchors() {
        // M39 default plan: minY=-64, height=384 (the same box every random dimension already had).
        BlendedTuning.Anchors sky =
                BlendedTuning.floatingAnchors(BlendedTuning.Family.SKY, MIN_Y, HEIGHT);
        assertEquals(136, sky.topStartY(), "320 - 184");
        assertEquals(-120, sky.topEndY(), "320 - 440");
        assertEquals(-16, sky.bottomStartY(), "the air ramp is below minY");
        assertEquals(0, sky.bottomEndY(), "full noise at minY");
    }
}
