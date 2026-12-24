package net.jhjack.infinity.mixin;

import net.jhjack.infinity.server.ManagedRespawn;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Store automatic entry ownership with the same player save as vanilla's respawn config. */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerRespawnMixin implements ManagedRespawn.Access {
    @Unique private @Nullable ManagedRespawn infinity$managedRespawn;

    @Override
    public @Nullable ManagedRespawn infinity$getManagedRespawn() {
        return infinity$managedRespawn;
    }

    @Override
    public void infinity$setManagedRespawn(@Nullable ManagedRespawn state) {
        infinity$managedRespawn = state;
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void infinity$readManagedRespawn(ValueInput input, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        infinity$managedRespawn = input.read(ManagedRespawn.KEY, ManagedRespawn.CODEC)
                .map(state -> state.rebindAfterLoad(player.getRespawnConfig())).orElse(null);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void infinity$saveManagedRespawn(ValueOutput output, CallbackInfo ci) {
        // A command followed immediately by logout may never reach the maintenance tick.
        output.storeNullable(ManagedRespawn.KEY, ManagedRespawn.CODEC,
                ManagedRespawn.get((ServerPlayer) (Object) this));
    }
}
