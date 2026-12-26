package net.jhjack.gameplay.tutorial.client;

import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.jhjack.gameplay.tutorial.GuidePacket;
import net.jhjack.gameplay.tutorial.Practice;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class FieldGuideClient implements ClientModInitializer {
    // Item components are bound after the client entrypoint in 26.3.
    private static final class Icons {
        static final List<ItemStack> ROW = List.of(new ItemStack(Items.OAK_LOG),
                new ItemStack(Items.CRAFTING_TABLE), new ItemStack(Items.WOODEN_PICKAXE),
                new ItemStack(Items.COBBLESTONE), new ItemStack(Items.FURNACE));
    }
    private static GuidePacket state;
    private static boolean pending;
    private static final Identifier WORLD = Identifier.fromNamespaceAndPath("infinity_gameplay", "tutorial_v1");

    static int stage() { return state == null ? GuidePacket.OUTSIDE : state.stage(); }

    @Override public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(GuidePacket.TYPE, (packet, ctx) -> {
            if (packet.stage() < GuidePacket.WAITING || packet.stage() > Practice.GOALS.size()) return;
            state = packet;
            pending |= packet.open();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
            state = null;
            pending = false;
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (pending && mc.player != null && mc.gui.screen() == null) {
                pending = false;
                mc.gui.setScreen(new FieldGuideScreen());
            }
        });
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("infinity_gameplay", "practice_row"), FieldGuideClient::draw);
    }

    private static void draw(GuiGraphicsExtractor g, DeltaTracker time) {
        var mc = Minecraft.getInstance();
        int n = stage();
        if (n < 0 || mc.level == null || !WORLD.equals(mc.level.dimension().identifier())
                || mc.gui.screen() != null) return;
        int cyan = 0xFF7BE4DB, gold = 0xFFFFD274;
        String header = state.seconds() > 0 ? "交接倒计时  " + state.seconds() + " 秒"
                : n == 5 ? "五格连线！  /tutorial leave 返回"
                : "练习  0" + (n + 1) + "   " + Practice.GOALS.get(n) + "   ·   右键对应材料";
        int half = Math.max(92, Math.max(mc.font.width(header), mc.font.width(Practice.STOCK.get(n))) / 2 + 8);
        // The Relay lobby timer occupies the last 105 units on narrow screens.
        int x = Math.max(half + 3, Math.min(g.guiWidth() / 2, g.guiWidth() - 110 - half));
        g.fill(x - half, 5, x + half, 58, 0xE2101D29);
        g.fill(x - half, 5, x + half, 6, n == 5 ? cyan : gold);
        g.centeredText(mc.font, header, x, 10, n == 5 ? cyan : gold);
        for (int i = 0; i < Practice.GOALS.size(); i++) {
            int left = x - 60 + i * 25;
            g.fill(left, 22, left + 20, 42, i < n ? 0xFF287C6E : 0xFF304157);
            if (i == n) g.outline(left - 1, 21, 22, 22, gold);
            g.fakeItem(Icons.ROW.get(i), left + 2, 24);
            if (i < n) g.fill(left, 42, left + 20, 43, cyan);
        }
        g.centeredText(mc.font, Practice.STOCK.get(n), x, 46, 0xFFC4E6EA);
    }
}
