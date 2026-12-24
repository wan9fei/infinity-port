package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.jhjack.infinity.server.WaterDiscovery;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(BucketItem.class)
abstract class BucketItemMixin {
    @ModifyExpressionValue(method = "emptyContents", require = 1, allow = 1,
            slice = @Slice(from = @At(value = "FIELD", target =
                    "Lnet/minecraft/world/attribute/EnvironmentAttributes;WATER_EVAPORATES:Lnet/minecraft/world/attribute/EnvironmentAttribute;")),
            at = @At(value = "INVOKE", target = "Ljava/lang/Boolean;booleanValue()Z", ordinal = 0))
    private boolean infinity$preserveWater(boolean evaporates, @Local(argsOnly = true) Level level) {
        return evaporates && !WaterDiscovery.wet(level);
    }
}
