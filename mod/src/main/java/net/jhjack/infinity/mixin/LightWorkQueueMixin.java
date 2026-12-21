package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import net.jhjack.infinity.server.LightWorkQueue;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.world.special.SpecialDimensions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LightEngine.class)
abstract class LightWorkQueueMixin {
    // ServerLevel's chunk source is still under construction. Only the dimension key
    // and the supplied light source are available at this point. A replacement lighting
    // engine or custom queue can always retain its own storage.
    @ModifyExpressionValue(method = "<init>", at = @At(value = "NEW",
            target = "Lit/unimi/dsi/fastutil/longs/LongArrayFIFOQueue;"), require = 0)
    private LongArrayFIFOQueue infinity$reuseLightQueue(LongArrayFIFOQueue queue, LightChunkGetter source) {
        if (queue.getClass() != LongArrayFIFOQueue.class || !(source.getLevel() instanceof ServerLevel level)) {
            return queue;
        }
        int id = DimensionManager.idFromKey(level.dimension());
        return id != DimensionManager.NO_ID && !SpecialDimensions.isKnown(id) ? new LightWorkQueue() : queue;
    }
}
