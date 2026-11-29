package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.GravityTickGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drops the gravity-block ticks a chunk brings into a random dimension before it starts ticking
 * (M36.8).
 *
 * <p>{@code ServerLevel#startTickingChunk} calls {@code LevelChunk#unpackTicks(gameTime)}, which
 * converts the chunk's pending tick list (generation-scheduled ticks plus the {@code block_ticks}
 * persisted in the save) into live ticks. In a sand/gravel/concrete-powder dimension that list is the
 * M36.7 bomb: 60,075 block ticks became one avalanche the moment the player's chunks reached
 * BLOCK_TICKING, and the resulting 28,559 {@code FallingBlockEntity}s tripped the 60 s watchdog
 * ({@code crash-2026-11-21_21.26.36-server.txt}).
 *
 * <p>This hook runs for every dimension but returns on the first line unless
 * {@link net.jhjack.infinity.InfinityConfig#gravityBlocksFreezeOnWorldgen()} is on and the chunk
 * belongs to a random {@code infinity:dim_<id>} level; only then does it ask
 * {@link GravityTickGuard} to empty the pending {@code Fallable} ticks. Fluid ticks are not touched
 * (the M27 {@code worldgenSilentFluidTicks} policy owns those, and a cave spring must still flow).
 *
 * <p>{@code unpackTicks} is called exactly once per chunk activation on the server thread, so the
 * cost is bounded by the chunk's pending tick count.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkLoadedGravityTicksMixin {

    @Inject(method = "unpackTicks", at = @At("HEAD"), require = 1)
    private void infinity$dropLoadedGravityTicks(long currentTick, CallbackInfo ci) {
        LevelChunk chunk = (LevelChunk) (Object) this;
        if (!(chunk.getLevel() instanceof ServerLevel level)) {
            return;
        }
        GravityTickGuard.dropLoadedTicks(level, chunk.getBlockTicks());
    }
}
