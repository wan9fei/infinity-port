package net.jhjack.gameplay.speedrun.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.speedrun.Routes.Action;
import net.jhjack.gameplay.speedrun.RunItems;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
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
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** The current source owns the HUD indicator. Nearby sources only get outlines. */
public final class CollectionHighlight {
    public static final int GOLD = 0xFFFFDF49;
    private record Outlines(int percent, GizmoStyle visible, GizmoStyle occluded,
                            GizmoStyle nearby, GizmoStyle nearbyOccluded) {
        static Outlines of(int percent) {
            float scale = percent / 100f;
            return new Outlines(percent, GizmoStyle.strokeAndFill(GOLD, 4f * scale, 0x4AFFE255),
                    GizmoStyle.stroke(0xBBFFE36A, 2.5f * scale), GizmoStyle.stroke(GOLD, 2f * scale),
                    GizmoStyle.stroke(0xBBFFE36A, 1.25f * scale));
        }
    }
    private static Outlines outlines = Outlines.of(100);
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
        if (step.action() == Action.PROGRESS && step.subject().startsWith("$pair_")) return true;
        return step.action() == Action.PICK_UP || step.subject().startsWith("!") && switch (step.action()) {
            case KILL, HUNT, SHEAR, FILL, PROGRESS -> true;
            default -> false;
        };
    }

    static boolean visible(Frame frame, boolean spectator) {
        return !frame.restricted() && frame.current() != null && (!spectator || frame.watching());
    }

    private static boolean enabled(Minecraft mc) {
        return mc.level != null && !mc.gui.hud.isHidden() && mc.player != null && mc.player.isAlive()
                && visible(SpeedClient.frame(), mc.player.isSpectator());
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
        var frame = SpeedClient.frame();
        var mc = Minecraft.getInstance();
        if (!enabled(mc) || mc.level != level) return;
        int width = ClientPreferences.outlineWidth();
        if (outlines.percent() != width) outlines = Outlines.of(width);
        int left = ClientPreferences.nearbyLimit();
        for (var step : frame.nearby()) {
            if (step.action() == Action.PROGRESS) continue; // Partner of the primary breeding target.
            if (left-- <= 0) break;
            drawBlock(level, step, outlines.nearby(), outlines.nearbyOccluded());
        }
        drawBlock(level, frame.current(), outlines.visible(), outlines.occluded());
    }

    private static void drawBlock(ClientLevel level, Step step, GizmoStyle visible, GizmoStyle occluded) {
        if (!isBlock(step)) return;
        var box = blockBox(level, step);
        if (box != null) {
            Gizmos.cuboid(box, visible);
            Gizmos.cuboid(box, occluded).setAlwaysOnTop();
        }
    }

    private static boolean matches(Step step, Entity entity) {
        if (!entity.isAlive() || entity instanceof Player) return false;
        if (step.action() == Action.PICK_UP)
            return entity instanceof ItemEntity drop && !drop.getItem().isEmpty()
                    && step.subject().equals(RunItems.key(drop.getItem()));
        if (!(entity instanceof LivingEntity mob)) return false;
        String type = RunItems.key(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
        if (step.subject().startsWith("$pair_")) return !mob.isBaby() && step.subject().equals("$pair_" + type);
        return step.subject().equals("!" + type);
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

    static @Nullable Step entityStep(Frame frame, int entityId) {
        return entityStep(frame, entityId, ClientPreferences.nearbyLimit());
    }

    static @Nullable Step entityStep(Frame frame, int entityId, int limit) {
        var step = frame.current();
        if (step == null || entityId == 0) return null;
        if (id(step) == entityId && isEntity(step)) return step;
        for (var nearby : frame.nearby()) {
            // Both render passes spend the same quota in server order. A
            // breeding partner is part of the main task even at limit zero.
            if (nearby.action() != Action.PROGRESS && limit-- <= 0) continue;
            if (nearby.entityId() == entityId && isEntity(nearby)) return nearby;
        }
        return null;
    }

    /** Only changes an extracted render state, never entity flags or a scoreboard team. */
    public static boolean glow(Entity entity) {
        var step = entityStep(SpeedClient.frame(), entity.getId());
        if (step == null) return false;
        var mc = Minecraft.getInstance();
        return enabled(mc) && mc.level == entity.level() && matches(step, entity);
    }

    static @Nullable Vec3 position(ClientLevel level, Step step, float partialTick) {
        if (isBlock(step)) {
            var box = blockBox(level, step);
            return box == null ? null : box.getCenter();
        }
        if (!isEntity(step)) return null;
        int target = id(step);
        var entity = target == 0 ? null : level.getEntity(target);
        return entity != null && matches(step, entity)
                ? entity.getPosition(partialTick).add(0, entity.getBbHeight() * 0.5, 0) : null;
    }

    private static void indicator(GuiGraphicsExtractor graphics, DeltaTracker ticks) {
        var mc = Minecraft.getInstance();
        if (!enabled(mc) || mc.gui.screen() != null) return;
        var target = position(mc.level, SpeedClient.frame().current(), ticks.getGameTimeDeltaPartialTick(false));
        if (target != null) GuideArrow.draw(graphics, target);
    }
}
