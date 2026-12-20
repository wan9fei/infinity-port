package net.jhjack.gameplay.recipe.mixin;

import java.util.List;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Only the two verified infinity_gameplay recipes use this setter. */
@Mixin(ShapelessRecipe.class)
public interface ShapelessIngredientsAccess {
    @Accessor("ingredients")
    List<Ingredient> gameplay$ingredients();

    @Mutable
    @Accessor("ingredients")
    void gameplay$setIngredients(List<Ingredient> ingredients);
}
