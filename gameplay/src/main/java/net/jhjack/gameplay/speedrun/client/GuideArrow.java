package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/** Project the target with the active camera, including third person and zoom. */
final class GuideArrow {
    private static final int INSET = 24;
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
        // Reserve space for the hotbar, Bingo card and Relay timer.
        if (Math.abs(x - cx) < 103 && y > cy) y = Math.min(y, height - Math.min(78, cy * 0.72));
        if (y < cy && x < 132) y = Math.max(y, Math.min(144, cy * 0.8));
        if (y < cy && x > width - 162) y = Math.max(y, Math.min(104, cy * 0.8));
        return new Edge((int) Math.round(x), (int) Math.round(y), (float) Math.atan2(dy, dx));
    }

    static void draw(GuiGraphicsExtractor g, Step step, Vec3 target) {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        var relative = target.subtract(camera.position());
        if (relative.lengthSqr() < 0.001) return;
        var clip = new Vector4f(relative.toVector3f(), 1).mul(camera.getViewRotationProjectionMatrix(new Matrix4f()));
        var edge = edge(g.guiWidth(), g.guiHeight(), clip.x, clip.y, clip.w);
        if (edge == null) return;

        var stack = SpeedText.stack(step.subject());
        if (stack.isEmpty()) stack = SpeedText.stack(step.product());
        int x = edge.x(), y = edge.y();
        g.nextStratum();
        if (!stack.isEmpty()) {
            g.fill(x - 10, y - 10, x + 10, y + 10, SHADOW);
            g.outline(x - 10, y - 10, 20, 20, CollectionHighlight.GOLD);
            g.fakeItem(stack, x - 8, y - 8);
        }
        // Outward chevron with a dark rim, drawn in GUI units so it follows GUI scale.
        var pose = g.pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y).rotate(edge.angle()).translate(stack.isEmpty() ? 0 : 13, 0);
            for (int i = 0; i < 2; i++) {
                int pad = i == 0 ? 1 : 0;
                int color = i == 0 ? SHADOW : CollectionHighlight.GOLD;
                for (int row = -5; row <= 5; row++) {
                    int tip = 7 - Math.abs(row);
                    g.fill(tip - 4 - pad, row - pad, tip + pad, row + 1 + pad, color);
                }
            }
        } finally {
            pose.popMatrix();
        }
    }
}
