package net.jhjack.gameplay.speedrun.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/** Project the target with the active camera, including third person and zoom. */
final class GuideArrow {
    private static final int INSET = 5;
    private static final int SHADOW = 0xED181D27;

    private GuideArrow() {}

    record Edge(int x, int y, float angle) {}

    static @Nullable Edge edge(int width, int height, float clipX, float clipY, float w) {
        if (width <= 2 * INSET || height <= 2 * INSET || !Float.isFinite(clipX)
                || !Float.isFinite(clipY) || !Float.isFinite(w)) return null;
        if (w > 0 && Math.abs(clipX) <= w && Math.abs(clipY) <= w) return null;
        // Dividing by a negative w would mirror a target behind the camera.
        double cx = width * 0.5, cy = height * 0.5;
        double dx = clipX * cx, dy = -clipY * cy;
        if (Math.abs(dx) + Math.abs(dy) < 0.001) {
            if (w >= 0) return null;
            dy = 1;
        }
        double t = Math.min((cx - INSET) / Math.abs(dx), (cy - INSET) / Math.abs(dy));
        double x = cx + dx * t, y = cy + dy * t;
        return new Edge((int) Math.round(x), (int) Math.round(y), (float) Math.atan2(dy, dx));
    }

    static void draw(GuiGraphicsExtractor g, Vec3 target) {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        var relative = target.subtract(camera.position());
        if (relative.lengthSqr() < 0.001) return;
        var clip = new Vector4f(relative.toVector3f(), 1).mul(camera.getViewRotationProjectionMatrix(new Matrix4f()));
        var edge = edge(g.guiWidth(), g.guiHeight(), clip.x, clip.y, clip.w);
        if (edge == null) return;

        g.nextStratum();
        // Match Ping Wheel's default 10 × 10 arrow at quarter scale. Anchor the tip
        // at the safe edge and keep a thin rim for contrast against bright skies.
        var pose = g.pose();
        pose.pushMatrix();
        try {
            pose.translate(edge.x(), edge.y()).rotate(edge.angle()).scale(0.25f);
            arrow(g, 1, SHADOW);
            arrow(g, 0, CollectionHighlight.GOLD);
        } finally {
            pose.popMatrix();
        }
    }

    private static void arrow(GuiGraphicsExtractor g, int pad, int color) {
        for (int row = -5; row < 5; row++) {
            int distance = row < 0 ? -1 - row : row;
            g.fill(-8 - distance / 2 - pad, row - pad, -2 * distance + pad, row + 1 + pad, color);
        }
    }
}
