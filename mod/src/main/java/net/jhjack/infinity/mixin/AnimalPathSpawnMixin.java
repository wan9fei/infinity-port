package net.jhjack.infinity.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.jhjack.infinity.worldgen.spawn.Herds;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The instance-level walk score rejects dark ground a second time. Leave all pathfinding intact. */
@Mixin(PathfinderMob.class)
abstract class AnimalPathSpawnMixin {
    @ModifyReturnValue(method = "checkSpawnRules", at = @At("RETURN"), require = 1)
    private boolean infinity$darkFloor(boolean original, LevelAccessor level, EntitySpawnReason reason) {
        if (original || !((Object) this instanceof Animal animal) || !Herds.common(animal.getType())
                || !Herds.enabled(level, reason)) return original;
        return Herds.underRoof(level, animal.blockPosition()) && Herds.safeFloor(level, animal.blockPosition());
    }
}
