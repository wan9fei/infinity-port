package net.jhjack.infinity.mixin.batchd;

import net.jhjack.infinity.client.batchd.G14TintState;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps {@link G14TintState} in sync with the client's dimension.
 *
 * <p>26.3 replaces {@code Minecraft#level} on every join and every dimension change
 * ({@code ClientPacketListener#handleLogin}, {@code handleRespawn}); refreshing at the end of
 * {@code setLevel} and at the start of {@code tick} means the snapshot is correct before the first
 * frame of the new dimension, and self-heals if a level is installed through another path.
 * {@code require = 0}: if either method is renamed the tint simply never turns on instead of crashing
 * the client.
 */
@Environment(EnvType.CLIENT)
@Mixin(Minecraft.class)
public abstract class G14ClientStateMixin {

    @Inject(method = "setLevel", at = @At("TAIL"), require = 0)
    private void infinity$refreshG14OnLevelChange(ClientLevel level, CallbackInfo ci) {
        G14TintState.refresh(level);
    }

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void infinity$refreshG14EveryTick(CallbackInfo ci) {
        G14TintState.refresh(((Minecraft) (Object) this).level);
    }
}
