package net.jhjack.gameplay.mixin.respawn;

import net.jhjack.gameplay.respawn.RespawnChunks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class LocalRespawnMixin {
    // Even immediate respawn goes through this method, before PERFORM_RESPAWN.
    // Read ClientChunkCache on its owning thread, without requesting any chunks.
    @Inject(method = "respawn", at = @At("HEAD"))
    private void gameplay$rememberLoadedChunks(CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        var player = (LocalPlayer) (Object) this;
        if (!client.isSameThread() || client.player != player || client.level == null) return;
        var server = client.getSingleplayerServer();
        if (server == null || !client.isLocalServer()) return;
        var cache = client.level.getChunkSource();
        RespawnChunks.remember(server, player.getUUID(), client.level.dimension(), player.chunkPosition(),
                client.options.getEffectiveRenderDistance(), pos -> cache.getChunkNow(pos.x(), pos.z()) != null);
    }
}
