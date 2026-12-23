package net.jhjack.gameplay.bingo;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.jhjack.gameplay.GameplayMod;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** The server owns the task settings. Never send a client a complete GameplayConfig. */
public final class BingoSettingsNetwork {
    private static final StreamCodec<ByteBuf, String> JSON = ByteBufCodecs.stringUtf8(1024);

    private BingoSettingsNetwork() {}

    public record Apply(String json) implements CustomPacketPayload {
        public static final Type<Apply> TYPE = new Type<>(
                Identifier.fromNamespaceAndPath(GameplayMod.MOD_ID, "bingo_settings_apply_v2"));
        static final StreamCodec<ByteBuf, Apply> CODEC = StreamCodec.composite(JSON, Apply::json, Apply::new);
        @Override public Type<Apply> type() { return TYPE; }
    }

    public record State(boolean reply, String json, String error) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(
                Identifier.fromNamespaceAndPath(GameplayMod.MOD_ID, "bingo_settings_v2"));
        static final StreamCodec<ByteBuf, State> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, State::reply, JSON, State::json,
                ByteBufCodecs.stringUtf8(512), State::error, State::new);
        @Override public Type<State> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Apply.TYPE, Apply.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Apply.TYPE, (request, context) -> {
            ServerPlayer player = context.player();
            if (!ServerPlayNetworking.canSend(player, State.TYPE)) return;
            if (!mayEdit(player)) {
                reject(player, "需要管理员权限才能修改 Bingo 任务");
                return;
            }
            // Recheck the revision and game phase at submission, even if the screen opened in pregame.
            try {
                String error = BingoSettingsService.save(context.server(), request.json());
                if (error != null) {
                    reject(player, error);
                    return;
                }
                ServerPlayNetworking.send(player, new State(true, BingoSettingsService.snapshot(), ""));
            } catch (RuntimeException ex) {
                GameplayMod.LOGGER.warn("[gameplay] 保存 Bingo 任务设置失败", ex);
                reject(player, "保存失败，请重新打开设置核对当前值");
            }
        });
    }

    private static boolean mayEdit(ServerPlayer player) {
        return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(player.createCommandSourceStack());
    }

    private static void reject(ServerPlayer player, String error) {
        ServerPlayNetworking.send(player, new State(true, "", error.substring(0, Math.min(512, error.length()))));
    }

    public static void open(ServerPlayer player) {
        if (!mayEdit(player)) {
            player.sendSystemMessage(Component.literal("需要管理员权限才能修改 Bingo 任务"));
        } else if (!ServerPlayNetworking.canSend(player, State.TYPE)) {
            player.sendSystemMessage(Component.literal("请更新客户端 Infinity 整合包后再打开 Bingo 任务设置"));
        } else {
            ServerPlayNetworking.send(player, new State(false, BingoSettingsService.snapshot(), ""));
        }
    }
}
