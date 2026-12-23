package net.jhjack.gameplay.bingo.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.jhjack.gameplay.GameplayMod;
import net.jhjack.gameplay.bingo.BingoSettingsNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class BingoSettingsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(BingoSettingsNetwork.State.TYPE, (packet, context) -> {
            Minecraft client = context.client();
            Screen screen = client.gui.screen();
            try {
                if (packet.reply()) {
                    // Never reopen a closed editor on a late acknowledgement.
                    if (screen instanceof BingoSettingsScreen editor) editor.saved(packet);
                    return;
                }
                Screen parent = screen != null && screen.getClass().getName()
                        .equals("com.jhjack.relay.client.RelaySetupScreen") ? screen : null;
                client.gui.setScreen(new BingoSettingsScreen(parent, BingoSettingsDraft.parse(packet.json())));
            } catch (RuntimeException badSettings) {
                GameplayMod.LOGGER.warn("[gameplay] 读取服务端 Bingo 任务设置失败", badSettings);
                context.player().sendSystemMessage(Component.literal("无法读取 Bingo 任务设置，请检查客户端与服务端版本"));
            }
        });
    }
}
