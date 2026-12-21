package net.jhjack.gameplay.recipe.mixin;

import net.fabricmc.fabric.impl.recipe.sync.RecipeSyncImpl;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invoke only Fabric's negotiated recipe sender, never unrelated datapack listeners. */
@Mixin(value = RecipeSyncImpl.class, remap = false)
public interface RecipeSyncInvoker {
    @Invoker("sendRecipes")
    static void infinityGameplay$sendRecipes(ServerPlayer player, boolean joined) {
        throw new AssertionError("Recipe synchronization mixin missing");
    }
}
