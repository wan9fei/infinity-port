package net.jhjack.infinity.mixin;

import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes {@link Mob#persistenceRequired} so natural {@code ElderGuardian} spawns in random
 * dimensions can opt out of forced persistence and participate in vanilla mob-cap accounting and
 * despawning.
 */
@Mixin(Mob.class)
public interface MobPersistenceAccessorMixin {

    @Accessor("persistenceRequired")
    void infinity$setPersistenceRequired(boolean persistenceRequired);
}
