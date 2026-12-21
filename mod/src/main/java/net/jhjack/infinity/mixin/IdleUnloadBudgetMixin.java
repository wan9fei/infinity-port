package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.function.BooleanSupplier;
import net.jhjack.infinity.server.IdleTicketReleaser;
import net.jhjack.infinity.server.RandomDimensions;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Preserve queued work and the normal time check when a team leaves a whole view at once. */
@Mixin(ChunkMap.class)
abstract class IdleUnloadBudgetMixin {
    @Shadow @Final private ServerLevel level;

    // Only periodical unload processing receives a shorter slice. Explicit saves call
    // processUnloads directly and shutdown can drain normally. Vanilla owns every queue.
    @ModifyArg(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkMap;processUnloads(Ljava/util/function/BooleanSupplier;)V"),
            index = 0, require = 0)
    private BooleanSupplier infinity$timeForIdleUnloads(BooleanSupplier hasTime) {
        if (!level.players().isEmpty() || !level.getServer().isRunning() || !RandomDimensions.isRandomDimension(level)) {
            return hasTime;
        }
        long start = System.nanoTime();
        return () -> System.nanoTime() - start < 2_000_000L && hasTime.getAsBoolean();
    }

    // Vanilla forces queue size minus 2,000 saves before asking if the server has time.
    // saveAllChunks(true) supplies a constant true, so an explicit flush still drains the queue.
    @ModifyExpressionValue(method = "processUnloads", at = @At(value = "INVOKE",
            target = "Ljava/lang/Math;max(II)I", ordinal = 0), require = 0)
    private int infinity$limitForcedUnloads(int forced) {
        if (forced <= 0 || !level.players().isEmpty() || !level.getServer().isRunning()
                || !RandomDimensions.isRandomDimension(level)) return forced;
        return IdleTicketReleaser.forcedUnloads(forced);
    }
}
