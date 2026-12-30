package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GuideArrowTest {
    @Test void dotTracksTheProjectionEvenAtTheCrosshairAndOddResolutions() {
        var centre = GuideArrow.project(801, 451, 0, 0, 1);
        assertEquals(400.5f, centre.x());
        assertEquals(225.5f, centre.y());
        assertEquals(0, centre.arrow());
        assertEquals(3.5f, centre.scale() * 10, 0.001f);
        var dot = GuideArrow.project(800, 450, -0.9f, 0.7f, 1);
        assertEquals(40, dot.x(), 0.001f);
        assertEquals(67.5, dot.y(), 0.001f);
        assertEquals(0, dot.arrow());
        assertEquals(dot, GuideArrow.project(800, 450, -1.8f, 1.4f, 2));
        assertNull(GuideArrow.project(800, 450, 0, 0, 0));
        assertNull(GuideArrow.project(800, 450, Float.NaN, 1, 2));
        assertNull(GuideArrow.project(800, 450, 0, 1, Float.POSITIVE_INFINITY));
        assertNull(GuideArrow.project(10, 450, 0, 1, 2));
    }

    @Test void facingTheBorderMorphsInPlaceWithNoGapOrSnap() {
        // Sweep from 30 GUI units inside to 10 outside, including corners.
        for (int sx = -1; sx <= 1; sx++) for (int sy = -1; sy <= 1; sy++) {
            if (sx == 0 && sy == 0) continue;
            GuideArrow.Marker previous = null;
            for (int i = 0; i <= 400; i++) {
                float margin = 30 - i * 0.1f;
                var p = GuideArrow.project(800, 450, sx * (1 - margin / 400), sy * (1 - margin / 225), 1);
                assertNotNull(p);
                if (i == 0) assertEquals(0, p.arrow());
                if (i == 180) assertEquals(0.5f, p.arrow(), 0.001f);
                if (margin <= 0) assertEquals(1, p.arrow());
                if (previous != null) {
                    assertTrue(p.arrow() >= previous.arrow() && p.arrow() - previous.arrow() < 0.012f);
                    assertTrue(p.scale() >= previous.scale());
                    assertTrue(Math.hypot(p.x() - previous.x(), p.y() - previous.y()) < 0.16);
                }
                previous = p;
            }
        }
    }

    @Test void crossingBehindDoesNotMirrorTheLeftAndRightEdges() {
        for (float w : new float[]{1, 0, -1}) {
            var left = GuideArrow.project(800, 450, -2, 0, w);
            var right = GuideArrow.project(800, 450, 2, 0, w);
            assertEquals(1, left.arrow());
            assertEquals(1, right.arrow());
            assertEquals(5, left.x());
            assertEquals(795, right.x());
            assertTrue(Math.cos(left.angle()) < -0.99);
            assertTrue(Math.cos(right.angle()) > 0.99);
            assertEquals(225, right.y());
        }
        var behind = GuideArrow.project(800, 450, 0, 0, -1);
        assertEquals(400, behind.x());
        assertTrue(behind.y() > 225 && Math.sin(behind.angle()) > 0.99);
    }

    @Test void invertClipYAndAllowForAspectRatio() {
        var up = GuideArrow.project(800, 450, 0, 2, 1);
        assertEquals(5, up.y());
        assertTrue(Math.sin(up.angle()) < -0.99);
        var down = GuideArrow.project(800, 450, 0, -2, 1);
        assertEquals(445, down.y());
        var diagonal = GuideArrow.project(800, 400, 1, -2, 1);
        assertEquals(Math.PI * 0.25, diagonal.angle(), 0.001);
        assertTrue(diagonal.x() > 400 && diagonal.y() > 200);
    }

    @Test void markerStaysOnScreenAtSmallGuiSizes() {
        for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++) {
            var e = GuideArrow.project(320, 180, dx, dy, -1);
            assertTrue(e.x() >= 5 && e.x() <= 315 && e.y() >= 5 && e.y() <= 175);
        }
    }

    @Test void everyDirectionStaysOnTheSameBorderEvenOverHudPanels() {
        for (int degree = 0; degree < 360; degree++) {
            double angle = Math.toRadians(degree);
            var edge = GuideArrow.project(800, 450, (float) Math.cos(angle), (float) Math.sin(angle), -1);
            assertEquals(5, Math.min(Math.min(edge.x(), 800 - edge.x()), Math.min(edge.y(), 450 - edge.y())));
        }
    }

    @Test void enlargedArrowAndRimFitAtEveryCorner() {
        for (int degree = 0; degree < 360; degree++) {
            double angle = Math.toRadians(degree);
            var edge = GuideArrow.project(320, 180, (float) Math.cos(angle), (float) Math.sin(angle), -1);
            assertEquals(6.5f, edge.scale() * 10, 0.001f);
            double cos = Math.cos(edge.angle()), sin = Math.sin(edge.angle());
            // Corners of the 10 × 10 shape, including its one-unit dark rim.
            for (int x : new int[]{-11, 1}) for (int y : new int[]{-6, 6}) {
                double px = edge.x() + GuideArrow.SCALE * (x * cos - y * sin);
                double py = edge.y() + GuideArrow.SCALE * (x * sin + y * cos);
                assertTrue(px >= 0 && px <= 320 && py >= 0 && py <= 180);
            }
        }
    }

    @Test void independentlySizedMarkersKeepOneContinuousProjection() {
        for (int arrow : new int[]{50, 100, 200}) for (int dot : new int[]{50, 100, 200}) {
            var mid = GuideArrow.project(320, 180, 0, 0, 1, arrow, dot);
            var right = GuideArrow.project(320, 180, 2, 0, 1, arrow, dot);
            assertEquals(.35f * dot / 100, mid.scale(), .0001f);
            assertEquals(.65f * arrow / 100, right.scale(), .0001f);
            var blend = GuideArrow.project(320, 180, 148f / 160f, 0, 1, arrow, dot);
            assertEquals(.5f, blend.arrow(), .0001f);
            assertEquals((mid.scale() + right.scale()) / 2, blend.scale(), .0001f);
        }
    }

    @Test void maximumArrowFitsOnScreenAtAllAnglesAndAspectRatios() {
        for (int width : new int[]{320, 720, 1600}) for (int degree = 0; degree < 360; degree++) {
            double angle = Math.toRadians(degree);
            var p = GuideArrow.project(width, 180, (float) Math.cos(angle), (float) Math.sin(angle), -1, 200, 50);
            double cos = Math.cos(p.angle()), sin = Math.sin(p.angle());
            // Check both ends of each arrow pixel row, including its projected shadow.
            for (int row = 0; row < 5; row++) {
                for (int x : new int[]{-8 - row / 2, -2 * row}) for (int y : new int[]{-1 - row, 1 + row}) {
                    double px = p.x() + p.scale() * (x * cos - y * sin);
                    double py = p.y() + p.scale() * (x * sin + y * cos);
                    double rim = GuideArrow.SCALE * (Math.abs(cos) + Math.abs(sin));
                    assertTrue(px >= rim && px <= width - rim && py >= rim && py <= 180 - rim);
                }
            }
        }
    }

    @Test void realBlockInteractionsAndMobInteractionsAreDistinct() {
        for (Action a : new Action[]{Action.STRIP, Action.SCRAPE, Action.WAX, Action.GROW, Action.USE, Action.SHEAR, Action.FILL}) {
            assertTrue(CollectionHighlight.isBlock(step(a, "oak_log", true)));
            assertFalse(CollectionHighlight.isBlock(step(a, "oak_log", false)));
        }
        for (Action a : new Action[]{Action.KILL, Action.HUNT, Action.SHEAR, Action.FILL}) {
            assertTrue(CollectionHighlight.isEntity(step(a, "!sheep", true)));
            assertFalse(CollectionHighlight.isBlock(step(a, "!sheep", true)));
        }
        assertTrue(CollectionHighlight.isEntity(step(Action.PICK_UP, "diamond", true)));
        assertFalse(CollectionHighlight.isEntity(step(Action.PICK_UP, "diamond", false)));
        assertFalse(CollectionHighlight.isBlock(step(Action.PICK_UP, "diamond", true)));
        assertFalse(CollectionHighlight.isBlock(step(Action.CRAFT, "oak_log", true)));
    }

    private static Step step(Action action, String source, boolean located) {
        return new Step(9, "target", action, source, "product", 3, "", located, -7, 14, 18);
    }
}
