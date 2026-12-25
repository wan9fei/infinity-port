package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GuideArrowTest {
    @Test void hiddenWhenInsideTheViewOrAtTheCamera() {
        assertNull(GuideArrow.edge(800, 450, -0.9f, 0.7f, 1));
        assertNull(GuideArrow.edge(800, 450, 5, 0, 5));
        assertNull(GuideArrow.edge(800, 450, 0, 0, 0));
        assertNull(GuideArrow.edge(800, 450, Float.NaN, 1, 2));
    }

    @Test void crossingBehindDoesNotMirrorTheLeftAndRightEdges() {
        for (float w : new float[]{1, 0, -1}) {
            var left = GuideArrow.edge(800, 450, -2, 0, w);
            var right = GuideArrow.edge(800, 450, 2, 0, w);
            assertEquals(5, left.x());
            assertEquals(795, right.x());
            assertTrue(Math.cos(left.angle()) < -0.99);
            assertTrue(Math.cos(right.angle()) > 0.99);
            assertEquals(225, right.y());
        }
        var behind = GuideArrow.edge(800, 450, 0, 0, -1);
        assertEquals(400, behind.x());
        assertTrue(behind.y() > 225 && Math.sin(behind.angle()) > 0.99);
    }

    @Test void invertClipYAndAllowForAspectRatio() {
        var up = GuideArrow.edge(800, 450, 0, 2, 1);
        assertEquals(5, up.y());
        assertTrue(Math.sin(up.angle()) < -0.99);
        var down = GuideArrow.edge(800, 450, 0, -2, 1);
        assertEquals(445, down.y());
        var diagonal = GuideArrow.edge(800, 400, 1, -2, 1);
        assertEquals(Math.PI * 0.25, diagonal.angle(), 0.001);
        assertTrue(diagonal.x() > 400 && diagonal.y() > 200);
    }

    @Test void markerStaysOnScreenAtSmallGuiSizes() {
        for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++) {
            var e = GuideArrow.edge(320, 180, dx, dy, -1);
            assertTrue(e.x() >= 5 && e.x() <= 315 && e.y() >= 5 && e.y() <= 175);
        }
    }

    @Test void everyDirectionStaysOnTheSameBorderEvenOverHudPanels() {
        for (int degree = 0; degree < 360; degree++) {
            double angle = Math.toRadians(degree);
            var edge = GuideArrow.edge(800, 450, (float) Math.cos(angle), (float) Math.sin(angle), -1);
            assertEquals(5, Math.min(Math.min(edge.x(), 800 - edge.x()), Math.min(edge.y(), 450 - edge.y())));
        }
    }

    @Test void enlargedArrowAndRimFitAtEveryCorner() {
        for (int degree = 0; degree < 360; degree++) {
            double angle = Math.toRadians(degree);
            var edge = GuideArrow.edge(320, 180, (float) Math.cos(angle), (float) Math.sin(angle), -1);
            double cos = Math.cos(edge.angle()), sin = Math.sin(edge.angle());
            // Corners of the 10 × 10 shape, including its one-unit dark rim.
            for (int x : new int[]{-11, 1}) for (int y : new int[]{-6, 6}) {
                double px = edge.x() + GuideArrow.SCALE * (x * cos - y * sin);
                double py = edge.y() + GuideArrow.SCALE * (x * sin + y * cos);
                assertTrue(px >= 0 && px <= 320 && py >= 0 && py <= 180);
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
