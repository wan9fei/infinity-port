package net.jhjack.gameplay.mixin.respawn;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.jhjack.gameplay.respawn.RespawnChunks;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class RespawnListenerMixin {
    @Shadow public ServerPlayer player;

    // This runs on the server thread, after PacketUtils has dispatched the command.
    @Inject(method = "handleClientCommand", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/players/PlayerList;respawn(Lnet/minecraft/server/level/ServerPlayer;ZLnet/minecraft/world/entity/Entity$RemovalReason;)Lnet/minecraft/server/level/ServerPlayer;"))
    private void gameplay$beforeRespawn(ServerboundClientCommandPacket packet, CallbackInfo ci,
            @Share("loaded") LocalRef<RespawnChunks> loaded) {
        if (player.getHealth() <= 0) loaded.set(RespawnChunks.before(player));
    }

    @Inject(method = "handleClientCommand", at = @At("RETURN"))
    private void gameplay$afterRespawn(ServerboundClientCommandPacket packet, CallbackInfo ci,
            @Share("loaded") LocalRef<RespawnChunks> loaded) {
        if (loaded.get() != null) loaded.get().resume(player);
    }
}
