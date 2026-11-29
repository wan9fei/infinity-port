package net.jhjack.infinity.mixin.batchc;

import net.jhjack.infinity.client.batchc.BatchCState;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.jhjack.infinity.InfinityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the client level's dimension id for the batch-C positional tints.
 *
 * <p>{@code Minecraft#setLevel(ClientLevel)} is called by the join path and by
 * {@code ClientPacketListener#handleRespawn}, i.e. exactly when the client switches dimensions (both
 * call sites verified in 26.3's bytecode). Updating {@link BatchCState} here — before any section of
 * the new level can be meshed — is what keeps G08/G09/G11 geometry from being painted with the
 * previous dimension's multiplier.
 *
 * <p>{@link BatchCBlacklightMixin} refreshes the same state once per frame as a belt-and-braces
 * guard; this hook is the one that catches the very first frame after a dimension change.
 */
@Environment(EnvType.CLIENT)
@Mixin(Minecraft.class)
public abstract class BatchCLevelMixin {

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void infinity$batchCDimensionChanged(ClientLevel level, CallbackInfo ci) {
        BatchCState.setLevel(level);
        InfinityMod.LOGGER.info("[batch-c] client dimension -> {}", BatchCState.describe());
    }
}
