package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.jhjack.infinity.worldgen.spawn.Herds;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Wolves have a separate grass-tag test. Both paths also run on WorldGenRegion workers. */
@Mixin({Animal.class, Wolf.class})
public abstract class AnimalSpawnRulesMixin {
    @ModifyReturnValue(method = {"checkAnimalSpawnRules", "checkWolfSpawnRules"},
            at = @At("RETURN"), require = 1)
    private static boolean infinity$animalsAnyGround(boolean vanilla, EntityType<?> type,
            LevelAccessor level, EntitySpawnReason reason, BlockPos pos) {
        if (!Herds.enabled(level, reason)) return vanilla;
        if (Herds.common(type)) {
            return Herds.underRoof(level, pos) && (vanilla || Herds.safeFloor(level, pos));
        }
        return vanilla || ((EntitySpawnReason.ignoresLightRequirements(reason)
                || level.getRawBrightness(pos, 0) > 8) && Herds.safeFloor(level, pos));
    }
}
