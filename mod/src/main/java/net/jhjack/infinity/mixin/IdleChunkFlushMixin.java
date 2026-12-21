package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.concurrent.CompletableFuture;
import net.jhjack.infinity.server.IdleRegionClose;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep the actual flush. Only move its final wait off the tick while retiring an idle level. */
@Mixin(ChunkMap.class)
abstract class IdleChunkFlushMixin {
    @WrapOperation(method = "saveAllChunks", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;"))
    private Object infinity$waitForIdleFlush(CompletableFuture<?> flush, Operation<Object> original) {
        var map = (ChunkMap) (Object) this;
        int id = DimensionManager.idFromKey(map.storageInfo().dimension());
        if (IdleRegionClose.defer(id, () -> original.call(flush))) return null;
        return original.call(flush);
    }
}
