package net.jhjack.gameplay.recipe.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.fabricmc.fabric.impl.recipe.sync.RecipeSyncImpl;
import net.jhjack.gameplay.recipe.JeiRecipeSync;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = RecipeSyncImpl.class, remap = false)
abstract class FabricRecipeSyncMixin {
    @ModifyExpressionValue(method = "sendRecipes", at = @At(value = "INVOKE",
            target = "Lnet/fabricmc/fabric/impl/recipe/sync/SyncedSerializerAwarePreparedRecipe;"
                    + "fabric_getRecipesBySyncedSerializer(Lnet/minecraft/world/item/crafting/RecipeSerializer;)Ljava/util/List;"))
    private static List<RecipeHolder<?>> infinityGameplay$runtimeRecipes(List<RecipeHolder<?>> original,
            @Local RecipeSerializer<?> serializer) {
        return JeiRecipeSync.withFallback(serializer, original);
    }
}
