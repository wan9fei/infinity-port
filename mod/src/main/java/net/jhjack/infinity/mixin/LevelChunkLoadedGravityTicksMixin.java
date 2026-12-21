package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.GravityTickGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.ticks.LevelChunkTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Filter before the chunk adopts the block queue or installs a scheduling callback. */
@Mixin(LevelChunk.class)
abstract class LevelChunkLoadedGravityTicksMixin {
    @ModifyVariable(method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/ChunkPos;"
            + "Lnet/minecraft/world/level/chunk/UpgradeData;Lnet/minecraft/world/ticks/LevelChunkTicks;"
            + "Lnet/minecraft/world/ticks/LevelChunkTicks;J[Lnet/minecraft/world/level/chunk/LevelChunkSection;"
            + "Lnet/minecraft/world/level/chunk/LevelChunk$PostLoadProcessor;"
            + "Lnet/minecraft/world/level/levelgen/blending/BlendingData;)V",
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/chunk/LevelChunk;level:Lnet/minecraft/world/level/Level;",
                    ordinal = 0, shift = At.Shift.AFTER), argsOnly = true, ordinal = 0, require = 1)
    private LevelChunkTicks<Block> infinity$filterSavedBlockTicks(LevelChunkTicks<Block> pending) {
        var chunk = (LevelChunk) (Object) this;
        if (!(chunk.getLevel() instanceof ServerLevel server)) return pending;
        return GravityTickGuard.filterLoadedTicks(server, pending);
    }
}
