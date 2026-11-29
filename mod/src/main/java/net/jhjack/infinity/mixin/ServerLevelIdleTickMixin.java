package net.jhjack.infinity.mixin;

import net.jhjack.infinity.InfinityConfig;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Freezes the per-chunk and per-entity ticks of a random dimension with no players (M36.10).
 *
 * <p>Companion to {@link LevelBlockEntityTickMixin}: a no-player random dimension also stops random
 * block/fluid ticks ({@code ServerLevel#tickChunk}) and entity ticks ({@code ServerLevel#tickNonPassenger}).
 * This is what keeps the leftover cactus item entities (and any mob) from costing anything while the
 * players are back in the overworld. Chunk unloading is not affected.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelIdleTickMixin {

    @Inject(method = "tickChunk", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$skipIdleChunkTick(LevelChunk chunk, int tickSpeed, CallbackInfo ci) {
        if (skip((ServerLevel) (Object) this)) {
            ci.cancel();
        }
    }

    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true, require = 1)
    private void infinity$skipIdleEntityTick(Entity entity, CallbackInfo ci) {
        if (skip((ServerLevel) (Object) this)) {
            ci.cancel();
        }
    }

    private static boolean skip(ServerLevel level) {
        return InfinityConfig.idleRandomDimensionFreeze()
                && RandomDimensions.isRandomDimension(level)
                && level.players().isEmpty();
    }
}
