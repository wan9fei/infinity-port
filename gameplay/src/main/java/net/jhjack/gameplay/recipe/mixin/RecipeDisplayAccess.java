package net.jhjack.gameplay.recipe.mixin;

import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeManager.ServerDisplayInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The two indices must agree on both the display and its parent for recipe-book placement. */
@Mixin(RecipeManager.class)
public interface RecipeDisplayAccess {
    @Accessor("allDisplays")
    List<ServerDisplayInfo> gameplay$displays();

    @Accessor("allDisplays")
    void gameplay$setDisplays(List<ServerDisplayInfo> displays);

    @Accessor("recipeToDisplay")
    Map<ResourceKey<Recipe<?>>, List<ServerDisplayInfo>> gameplay$byRecipe();

    @Accessor("recipeToDisplay")
    void gameplay$setByRecipe(Map<ResourceKey<Recipe<?>>, List<ServerDisplayInfo>> byRecipe);
}
