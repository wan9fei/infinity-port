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
            assertTrue(left.x() < 30 && Math.cos(left.angle()) < -0.99);
            assertTrue(right.x() > 770 && Math.cos(right.angle()) > 0.99);
            assertEquals(225, right.y());
        }
        var behind = GuideArrow.edge(800, 450, 0, 0, -1);
        assertEquals(400, behind.x());
        assertTrue(behind.y() > 225 && Math.sin(behind.angle()) > 0.99);
    }

    @Test void invertClipYAndAllowForAspectRatioAndHotbar() {
        var up = GuideArrow.edge(800, 450, 0, 2, 1);
        assertTrue(up.y() < 30 && Math.sin(up.angle()) < -0.99);
        var down = GuideArrow.edge(800, 450, 0, -2, 1);
        assertTrue(down.y() > 350 && down.y() < 400);
        var diagonal = GuideArrow.edge(800, 400, 1, -2, 1);
        assertEquals(Math.PI * 0.25, diagonal.angle(), 0.001);
        assertTrue(diagonal.x() > 400 && diagonal.y() > 200);
    }

    @Test void markerStaysOnScreenAtSmallGuiSizes() {
        for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++) {
            var e = GuideArrow.edge(320, 180, dx, dy, -1);
            assertTrue(e.x() >= 22 && e.x() <= 298 && e.y() >= 22 && e.y() <= 158);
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
