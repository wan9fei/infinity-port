package net.jhjack.gameplay.speedrun.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.speedrun.SpeedWire;
import net.jhjack.gameplay.speedrun.SpeedWire.Frame;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

public final class SpeedClient implements ClientModInitializer {
    private static Frame state = Frame.EMPTY;
    private static int revision;

    public static Frame frame() { return state; }
    public static int revision() { return revision; }
    static void accept(Frame frame) {
        state = frame;
        revision++;
    }

    @Override public void onInitializeClient() {
        var key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.infinity_gameplay.speedrun",
                InputConstants.UNKNOWN.getValue(), KeyMapping.Category.GAMEPLAY));
        ClientPlayNetworking.registerGlobalReceiver(SpeedWire.State.TYPE, (packet, ctx) -> {
            var mc = ctx.client();
            try {
                var frame = packet.frame();
                if (frame == null || frame.tiles() == null || frame.tiles().size() > 25) return;
                accept(frame);
                if (packet.open() && !frame.tiles().isEmpty()) mc.gui.setScreen(new SpeedScreen(frame));
                else if (mc.gui.screen() instanceof SpeedScreen screen) {
                    if (frame.current() == null) mc.gui.setScreen(null);
                    else if (!frame.tiles().isEmpty()) screen.refresh(frame);
                }
            } catch (RuntimeException malformed) {
                GameplayMod.LOGGER.warn("[speedrun] 接收速通任务失败", malformed);
                accept(Frame.EMPTY);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> accept(Frame.EMPTY));
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((mc, level) -> accept(Frame.EMPTY));
        LevelExtractionEvents.AFTER_BLOCK_OUTLINE_EXTRACTION.register((ctx, hit) ->
                CollectionHighlight.draw(ctx.level(), state.current()));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (state.current() != null && state.current().located() && mc.player != null
                    && mc.player.tickCount % 5 == 0) revision++;
            while (key.consumeClick()) {
                if (mc.gui.screen() == null && mc.getConnection() != null && mc.player != null)
                    mc.getConnection().sendCommand("speedrun");
            }
        });
        if (!FabricLoader.getInstance().isModLoaded("relay_survival"))
            HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.fromNamespaceAndPath(GameplayMod.MOD_ID, "guide"), SpeedClient::standalone);
    }

    /** Without Relay, the same server hints work on their own. */
    private static void standalone(GuiGraphicsExtractor g, DeltaTracker ignored) {
        var mc = Minecraft.getInstance();
        var step = state.current();
        if (step == null || mc.player == null) return;
        int x = g.guiWidth() - 177;
        g.fill(x, 5, x + 172, 47, 0xDA101823);
        g.fill(x, 5, x + 172, 6, 0xFF78E3DD);
        var font = mc.font;
        var distance = SpeedText.distance(step);
        g.text(font, SpeedText.heading(state), x + 5, 11, 0xFF78E3DD, true);
        g.text(font, distance, x + 167 - font.width(distance), 11, 0xFF84E7AD, true);
        g.text(font, font.plainSubstrByWidth(SpeedText.describe(step, state.title()), 162), x + 5, 22, 0xFFF1F6FF, true);
        g.text(font, font.plainSubstrByWidth(SpeedText.detail(step), 162), x + 5, 33, 0xFFB8C8DA, true);
    }
}
