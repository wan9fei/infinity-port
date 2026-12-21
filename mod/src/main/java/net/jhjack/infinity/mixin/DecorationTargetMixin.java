package net.jhjack.infinity.mixin;

import net.jhjack.infinity.worldgen.feature.DecorationTargetTest;
import net.jhjack.infinity.worldgen.random.RandomNoiseChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Random coral branches can consist of ordinary stone. SimpleBlockFeature checks
 * survival of the new block, not whether the previous inventory may be replaced.
 * Check after the provider draw so rejected writes consume their usual palette draw.
 */
@Mixin(SimpleBlockFeature.class)
abstract class DecorationTargetMixin {
    @Inject(method = "place", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"))
    private void infinity$preserveExistingBlocks(WorldGenLevel level, ChunkGenerator generator, RandomSource random,
                                                  BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (generator instanceof RandomNoiseChunkGenerator
                && (level.isOutsideBuildHeight(pos.getY()) || !level.ensureCanWrite(pos)
                    || !DecorationTargetTest.canReplace(level.getBlockState(pos)))) {
            cir.setReturnValue(false);
        }
    }
}
