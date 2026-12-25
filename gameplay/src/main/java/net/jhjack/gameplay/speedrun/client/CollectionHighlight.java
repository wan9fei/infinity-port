package net.jhjack.gameplay.speedrun.client;

import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.RunItems;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Highlight only the source selected by the server for the current HUD step. */
final class CollectionHighlight {
    private static final GizmoStyle VISIBLE = GizmoStyle.strokeAndFill(0xFFFFDF49, 3.0F, 0x36FFE255);
    private static final GizmoStyle OCCLUDED = GizmoStyle.stroke(0x88FFE36A, 1.5F);

    private CollectionHighlight() {}

    static boolean isCollection(@Nullable Step step) {
        return step != null && step.located() && (step.action() == Action.COLLECT || step.action() == Action.MINE);
    }

    static void draw(ClientLevel level, @Nullable Step step) {
        if (!isCollection(step)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level || mc.gui.hud.isHidden() || mc.player == null || !mc.player.isAlive()
                || mc.player.isSpectator()) return;

        var chunk = level.getChunkSource().getChunkNow(step.x() >> 4, step.z() >> 4);
        if (chunk == null) return;
        BlockPos pos = new BlockPos(step.x(), step.y(), step.z());
        var state = chunk.getBlockState(pos);
        // Drops and card objectives can differ from the block (e.g. ore -> diamond -> pickaxe).
        if (state.isAir() || !RunItems.block(state.getBlock()).equals(step.subject())) return;

        var shape = state.getShape(level, pos);
        var box = (shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos)).inflate(0.005);
        Gizmos.cuboid(box, VISIBLE);
        Gizmos.cuboid(box, OCCLUDED).setAlwaysOnTop();
    }
}
