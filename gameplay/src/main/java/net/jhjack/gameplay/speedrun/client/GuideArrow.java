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
    private static final int TRANSITION = 14;
    private static final float DOT_SCALE = 0.35f;
    static final float SCALE = 0.65f;
    private static final int SHADOW = 0xED181D27;
    private static final int[] DOT_RADII = {5, 5, 4, 4, 2};
    private static final int GRID = 32;

    private GuideArrow() {}

    /** The same anchor is the centre of the dot and the tip of the arrow. */
    record Marker(float x, float y, float angle, float arrow) {
        float scale() { return DOT_SCALE + arrow * (SCALE - DOT_SCALE); }
    }

    static @Nullable Marker project(int width, int height, float clipX, float clipY, float w) {
        if (width <= 2 * INSET || height <= 2 * INSET || !Float.isFinite(clipX)
                || !Float.isFinite(clipY) || !Float.isFinite(w)) return null;
        double cx = width * 0.5, cy = height * 0.5;
        double dx = clipX * cx, dy = -clipY * cy;
        if (dx == 0 && dy == 0) {
            if (w == 0) return null;
            if (w < 0) dy = 1; // directly behind
        }
        // Clamp along the projection ray. The positive border divisor also
        // preserves left/right when the target crosses behind the camera.
        double border = Math.max(Math.abs(dx) / (cx - INSET), Math.abs(dy) / (cy - INSET));
        double divisor = Math.max(w, border);
        double x = dx / divisor, y = dy / divisor;
        double margin = Math.min(cx - Math.abs(x), cy - Math.abs(y)) - INSET;
        // Smoothstep in GUI units, independent of frame rate, zoom and HUD scale.
        float t = Math.clamp(1f - (float) margin / TRANSITION, 0f, 1f);
        return new Marker((float) (cx + x), (float) (cy + y), (float) Math.atan2(dy, dx), t * t * (3 - 2 * t));
    }

    static void draw(GuiGraphicsExtractor g, Vec3 target) {
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        var relative = target.subtract(camera.position());
        if (relative.lengthSqr() < 0.001) return;
        var clip = new Vector4f(relative.toVector3f(), 1).mul(camera.getViewRotationProjectionMatrix(new Matrix4f()));
        var marker = project(g.guiWidth(), g.guiHeight(), clip.x, clip.y, clip.w);
        if (marker == null) return;

        g.nextStratum();
        var pose = g.pose();
        pose.pushMatrix();
        try {
            // Draw one silhouette, with a fine local grid for subpixel morphing.
            pose.translate(marker.x(), marker.y()).rotate(marker.angle()).scale(marker.scale() / GRID);
            shape(g, marker.arrow(), Math.round(SCALE * GRID / marker.scale()), SHADOW);
            shape(g, marker.arrow(), 0, CollectionHighlight.GOLD);
        } finally {
            pose.popMatrix();
        }
    }

    private static void shape(GuiGraphicsExtractor g, float arrow, int pad, int color) {
        for (int row = -5; row < 5; row++) {
            int distance = row < 0 ? -1 - row : row;
            int radius = DOT_RADII[distance];
            int left = Math.round(GRID * (-radius + arrow * (radius - 8 - distance / 2)));
            int right = Math.round(GRID * (radius - arrow * (radius + 2 * distance)));
            g.fill(left - pad, row * GRID - pad, right + pad, (row + 1) * GRID + pad, color);
        }
    }
}
