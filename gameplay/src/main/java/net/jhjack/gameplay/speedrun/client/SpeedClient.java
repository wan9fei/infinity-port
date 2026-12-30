package net.jhjack.gameplay.speedrun.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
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
    private static KeyMapping details;
    public static String detailsKey() {
        return details == null || details.isUnbound() ? "" : details.getTranslatedKeyMessage().getString();
    }
    private static boolean openSettings;
    private static SpeedPanel standalonePanel;
    private static net.minecraft.client.gui.Font standaloneFont;

    public static Frame frame() { return state; }
    public static boolean highlightsSlot(int slot) { return state.highlightsSlot(slot); }
    public static int revision() { return revision; }
    static void accept(Frame frame) {
        if (!frame.enhanced() || frame.watching() != state.watching()) ItemDetails.reset();
        GuideSounds.changed(state, frame);
        state = frame;
        standalonePanel = null;
        revision++;
    }

    @Override public void onInitializeClient() {
        ClientPreferences.load();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> {
            for (String command : new String[]{"speedconfig", "speedrunconfig"}) {
                dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal(command)
                        .executes(ctx -> {
                            // Wait until the chat screen has closed.
                            openSettings = true;
                            return 1;
                        }));
            }
        });
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("infinity_gameplay", "speedrun"));
        var key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.infinity_gameplay.speedrun",
                InputConstants.UNKNOWN.getValue(), category));
        details = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.infinity_gameplay.item_details",
                InputConstants.UNKNOWN.getValue(), category));
        ItemDetails.register(details);
        ClientPlayNetworking.registerGlobalReceiver(SpeedWire.TreeReply.TYPE,
                (packet, ctx) -> ItemDetails.receive(packet));
        ClientPlayNetworking.registerGlobalReceiver(SpeedWire.State.TYPE,
                (packet, ctx) -> receive(ctx.client(), packet));
        ClientPlayNetworking.registerGlobalReceiver(SpeedWire.Enhanced.TYPE,
                (packet, ctx) -> receive(ctx.client(), new SpeedWire.State(packet.open(), packet.content())));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> ClientPreferences.resetConnection());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
            openSettings = false;
            ClientPreferences.resetConnection();
            clear();
        });
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((mc, level) -> clear());
        CollectionHighlight.register();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            ClientPreferences.sync();
            if (openSettings && mc.gui.screen() == null && mc.player != null) {
                openSettings = false;
                mc.gui.setScreen(new SpeedSettingsScreen(null));
            }
            StorageHighlight.tick(mc);
            GuideSounds.tick(mc, state);
            if (state.current() != null && state.current().located() && mc.player != null
                    && mc.player.tickCount % 5 == 0) revision++;
            while (key.consumeClick()) {
                if (!state.watching() && !state.restricted() && mc.gui.screen() == null && mc.getConnection() != null && mc.player != null)
                    mc.getConnection().sendCommand("speedrun");
            }
        });
        if (!FabricLoader.getInstance().isModLoaded("relay_survival"))
            HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.fromNamespaceAndPath(GameplayMod.MOD_ID, "guide"), SpeedClient::standalone);
    }

    private static void clear() {
        ItemDetails.reset();
        accept(Frame.EMPTY);
        StorageHighlight.clear();
    }

    private static void receive(Minecraft mc, SpeedWire.State packet) {
        try {
            var frame = packet.frame().restored(state);
            if (frame.tiles() == null || frame.tiles().size() > 25 || frame.useful().size() > 512
                    || frame.nearby().size() > 8 || frame.reasons().size() > 512) {
                clear();
                return;
            }
            accept(frame);
            if (mc.gui.screen() instanceof SpeedScreen screen) {
                if (frame.watching() || frame.restricted() || frame.current() == null && frame.tiles().isEmpty() && frame.disabled() == 0)
                    mc.gui.setScreen(null);
                else if (!frame.tiles().isEmpty()) screen.refresh(frame);
            } else if (packet.open() && !frame.tiles().isEmpty()) mc.gui.setScreen(new SpeedScreen(frame));
        } catch (RuntimeException malformed) {
            GameplayMod.LOGGER.warn("[speedrun] 接收速通任务失败", malformed);
            clear();
        }
    }

    /** Without Relay, the same server hints work on their own. */
    private static void standalone(GuiGraphicsExtractor g, DeltaTracker ignored) {
        var mc = Minecraft.getInstance();
        var step = state.current();
        if (step == null || mc.player == null) return;
        var font = mc.font;
        if (standalonePanel == null || standaloneFont != font) {
            standalonePanel = new SpeedPanel(state, font);
            standaloneFont = font;
        }
        int x = g.guiWidth() - 173;
        int accent = state.focus() == 0 ? 0xFF78E3DD : 0xFFFFD46B;
        g.fill(x, 5, x + 168, 26 + SpeedPanel.LINE * standalonePanel.lines(), 0xDA101823);
        g.fill(x, 5, x + 168, 6, accent);
        var distance = SpeedText.distance(step);
        g.text(font, SpeedText.heading(state), x + 5, 10, accent, true);
        g.text(font, distance, x + 163 - font.width(distance), 10, 0xFF84E7AD, true);
        standalonePanel.draw(g, font, x + 5, 21);
    }
}
