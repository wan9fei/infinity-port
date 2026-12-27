package net.jhjack.gameplay.speedrun.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.RunItems;
import net.jhjack.gameplay.speedrun.SpeedWire.Step;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Highlight only the source selected by the server for the current HUD step. */
public final class CollectionHighlight {
    public static final int GOLD = 0xFFFFDF49;
    private static final GizmoStyle VISIBLE = GizmoStyle.strokeAndFill(GOLD, 4.0F, 0x4AFFE255);
    private static final GizmoStyle OCCLUDED = GizmoStyle.stroke(0xBBFFE36A, 2.5F);
    private static @Nullable Step fallbackStep;
    private static int fallbackId;

    private CollectionHighlight() {}

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(CollectionHighlight::fallback);
        LevelExtractionEvents.AFTER_BLOCK_OUTLINE_EXTRACTION.register((ctx, hit) -> draw(ctx.level()));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(GameplayMod.MOD_ID, "guide_arrow"),
                CollectionHighlight::indicator);
    }

    static boolean isCollection(@Nullable Step step) {
        return step != null && step.located() && (step.action() == Action.COLLECT || step.action() == Action.MINE);
    }

    static boolean isBlock(Step step) {
        if (!step.located() || step.subject().startsWith("!")) return false;
        return isCollection(step) || switch (step.action()) {
            case STRIP, WAX, SCRAPE, GROW, SHEAR, FILL, USE -> true;
            case TAKE -> step.subject().endsWith("shulker_box");
            default -> false;
        };
    }

    static boolean isEntity(Step step) {
        if (!step.located()) return false;
        return step.action() == Action.PICK_UP || step.subject().startsWith("!") && switch (step.action()) {
            case KILL, HUNT, SHEAR, FILL, PROGRESS -> true;
            default -> false;
        };
    }

    private static boolean enabled(Minecraft mc) {
        return !SpeedClient.frame().restricted() && mc.level != null && !mc.gui.hud.isHidden()
                && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator();
    }

    static @Nullable AABB blockBox(ClientLevel level, Step step) {
        var chunk = level.getChunkSource().getChunkNow(step.x() >> 4, step.z() >> 4);
        if (chunk == null) return null;
        BlockPos pos = new BlockPos(step.x(), step.y(), step.z());
        var state = chunk.getBlockState(pos);
        // Drops and card objectives can differ from the block (e.g. ore -> diamond -> pickaxe).
        if (state.isAir()) return null;
        if (step.subject().equals("bee_nest#full")) {
            if (!state.hasProperty(BlockStateProperties.LEVEL_HONEY)
                    || state.getValue(BlockStateProperties.LEVEL_HONEY) < 5) return null;
        } else if (!RunItems.block(state.getBlock()).equals(step.subject())) return null;
        var shape = state.getShape(level, pos);
        return (shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos)).inflate(0.005);
    }

    private static void draw(ClientLevel level) {
        var step = SpeedClient.frame().current();
        if (step == null || !isBlock(step)) return;
        var mc = Minecraft.getInstance();
        if (!enabled(mc) || mc.level != level) return;
        var box = blockBox(level, step);
        if (box != null) {
            Gizmos.cuboid(box, VISIBLE);
            Gizmos.cuboid(box, OCCLUDED).setAlwaysOnTop();
        }
    }

    private static boolean matches(Step step, Entity entity) {
        if (!entity.isAlive() || entity instanceof Player) return false;
        if (step.action() == Action.PICK_UP)
            return entity instanceof ItemEntity drop && !drop.getItem().isEmpty()
                    && step.subject().equals(RunItems.key(drop.getItem()));
        return entity instanceof LivingEntity
                && step.subject().equals("!" + RunItems.key(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())));
    }

    // Older servers only send a block position. Search a small area once per tick, never
    // once per rendered entity. A known ID must never silently jump to another target.
    private static void fallback(Minecraft mc) {
        fallbackStep = null;
        fallbackId = 0;
        var step = SpeedClient.frame().current();
        if (step == null || step.entityId() != 0 || !isEntity(step) || !enabled(mc)) return;
        var pos = new BlockPos(step.x(), step.y(), step.z());
        double nearest = 9;
        for (var candidate : mc.level.getEntities(mc.player, new AABB(pos).inflate(2))) {
            double distance = candidate.distanceToSqr(step.x() + 0.5, step.y() + 0.5, step.z() + 0.5);
            if (distance < nearest && matches(step, candidate)) {
                nearest = distance;
                fallbackId = candidate.getId();
                fallbackStep = step;
            }
        }
    }

    private static int id(Step step) {
        return step.entityId() != 0 ? step.entityId() : step == fallbackStep ? fallbackId : 0;
    }

    /** Only changes an extracted render state, never entity flags or a scoreboard team. */
    public static boolean glow(Entity entity) {
        var step = SpeedClient.frame().current();
        if (step == null || entity.getId() != id(step) || !isEntity(step)) return false;
        var mc = Minecraft.getInstance();
        return enabled(mc) && mc.level == entity.level() && matches(step, entity);
    }

    private static void indicator(GuiGraphicsExtractor graphics, DeltaTracker ticks) {
        var step = SpeedClient.frame().current();
        var mc = Minecraft.getInstance();
        if (step == null || !enabled(mc) || mc.gui.screen() != null) return;
        if (isBlock(step)) {
            var box = blockBox(mc.level, step);
            if (box != null) GuideArrow.draw(graphics, box.getCenter());
        } else if (isEntity(step)) {
            int target = id(step);
            var entity = target == 0 ? null : mc.level.getEntity(target);
            if (entity != null && matches(step, entity))
                GuideArrow.draw(graphics, entity.getPosition(ticks.getGameTimeDeltaPartialTick(false))
                        .add(0, entity.getBbHeight() * 0.5, 0));
        }
    }
}
