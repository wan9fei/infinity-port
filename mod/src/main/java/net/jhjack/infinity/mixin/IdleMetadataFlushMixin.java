package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.concurrent.CompletableFuture;
import net.jhjack.infinity.server.IdleRegionClose;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SavedDataStorage.class)
abstract class IdleMetadataFlushMixin {
    @Shadow private CompletableFuture<?> pendingWriteFuture;

    // The dirty tags have been serialized and submitted by vanilla. The I/O executor
    // writes those immutable snapshots. No world state is accessed from the close task.
    @WrapOperation(method = "saveAndJoin", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;"))
    private Object infinity$finishIdleWrites(CompletableFuture<?> flush, Operation<Object> original) {
        var storage = (SavedDataStorage) (Object) this;
        if (IdleRegionClose.deferMetadata(storage, flush, pendingWriteFuture)) return null;
        return original.call(flush);
    }
}
