package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.jhjack.infinity.server.IdleRegionClose;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SimpleRegionStorage.class)
abstract class IdleRegionCloseMixin {
    @WrapOperation(method = "close", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/storage/IOWorker;close()V"))
    private void infinity$closeDetachedWorker(IOWorker worker, Operation<Void> original) {
        var storage = (SimpleRegionStorage) (Object) this;
        int id = DimensionManager.idFromKey(storage.storageInfo().dimension());
        if (!IdleRegionClose.defer(id, () -> original.call(worker))) original.call(worker);
    }
}
