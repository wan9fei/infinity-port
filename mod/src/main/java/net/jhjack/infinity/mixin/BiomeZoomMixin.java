package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The biome zoom computes three offsets for each of eight corners. For its 1024-value
 * range the ten low bits are exactly floorMod, even for a negative shifted seed.
 * Keep the vanilla distance calculations, ties, order and live biome lookup.
 */
@Mixin(BiomeManager.class)
abstract class BiomeZoomMixin {
    @WrapOperation(method = "getFiddle(J)D", require = 0,
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;floorMod(JI)I"))
    private static int infinity$offset(long value, int range, Operation<Integer> original) {
        return range == 1024 ? (int) value & 1023 : original.call(value, range);
    }
}
